package com.kennyb1201.kbstream.ui.player

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.Screen
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.addon.StreamDrm
import com.kennyb1201.kbstream.data.addon.StreamProxyHeaders
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.data.player.STREAM_LANE_BITRATE_BPS
import com.kennyb1201.kbstream.data.player.STREAM_LANES
import com.kennyb1201.kbstream.data.player.fetchLanesFor
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Actor-return ticket (spec 2026-12-22, Batch A).
 *
 * The old ticket deliberately dropped the ranked source list. Returning from a
 * person page then rebuilt a session on one implicit source: one fetch lane for
 * a heavy file, no recovery ladder, and an empty source picker. These pin the
 * carried session state, its bounded persisted window, tolerant decode, and both
 * engines' call sites.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = ActorReturnSessionContractTest.NoopApplication::class, sdk = [35])
class ActorReturnSessionContractTest {

    class NoopApplication : Application()

    private fun stream(index: Int, badges: Boolean = false) = Stream(
        name = "Addon $index",
        title = "Release $index",
        description = "Row $index",
        url = "https://cdn.example.test/source-$index.mkv",
        audioUrl = "https://cdn.example.test/source-$index.audio.m4a",
        infoHash = "hash$index",
        fileIdx = index,
        behaviorHints = StreamBehaviorHints(
            bingeGroup = "group-$index",
            filename = "release-$index.mkv",
            videoSize = 1_000_000_000L + index,
            proxyHeaders = StreamProxyHeaders(
                request = mapOf("Referer" to "https://example.test/$index")
            )
        ),
        drm = StreamDrm(
            type = "widevine",
            licenseUrl = "https://drm.example.test/$index",
            headers = mapOf("Authorization" to "Bearer $index")
        ),
        headers = mapOf("User-Agent" to "agent-$index"),
        badges = if (badges) listOf(StreamBadge(name = "Cached")) else emptyList()
    )

    private fun pending(
        sources: List<Stream> = listOf(stream(0, badges = true), stream(1), stream(2)),
        addons: List<String?> = listOf("Addon 0", "Addon 1", "Addon 2"),
        currentSourceIndex: Int = 1
    ) = ActorHandoff.PendingActor(
        personId = 287,
        resumePositionMs = 1_845_000L,
        url = "https://cdn.example.test/source-1.mkv",
        parentId = "tt1234567",
        parentType = "series",
        season = 2,
        episode = 11,
        itemName = "The Show",
        sources = sources,
        sourceAddons = addons,
        selectedAddon = "Addon 1",
        pickedFromStreams = true,
        linkCacheKey = "played-key",
        currentSourceIndex = currentSourceIndex,
        streamBitrate = 28_000_000
    )

    @Test
    fun `a full source list round trips with every player-read field`() {
        val original = stream(0, badges = true)
        val decoded = ActorHandoff.decode(
            ActorHandoff.encode(
                pending(sources = listOf(original, stream(1)), addons = listOf("A", null))
            )
        )
        assertNotNull(decoded)
        decoded ?: return
        assertEquals(2, decoded.sources.size)
        assertEquals(
            "every field the player reads survives, but client badges are recomputed",
            original.copy(badges = emptyList()),
            decoded.sources[0]
        )
        assertEquals(
            "headers, behaviorHints and drm travel with the row",
            original.requestHeaders,
            decoded.sources[0].requestHeaders
        )
        assertEquals(original.behaviorHints, decoded.sources[0].behaviorHints)
        assertEquals(original.drm, decoded.sources[0].drm)
        assertEquals(listOf("A", null), decoded.sourceAddons)
        assertEquals("Addon 1", decoded.selectedAddon)
        assertTrue(decoded.pickedFromStreams)
        assertEquals("played-key", decoded.linkCacheKey)
        assertEquals(1, decoded.currentSourceIndex)
        assertEquals(28_000_000, decoded.streamBitrate)
        assertFalse(decoded.sourcesWindowed)
    }

    @Test
    fun `persisted copy caps a long list around the current row and remaps the index`() {
        val sources = List(40) { stream(it) }
        val addons = List(40) { "addon-$it" }
        val decoded = ActorHandoff.decode(
            ActorHandoff.encode(pending(sources = sources, addons = addons, currentSourceIndex = 20))
        )
        assertNotNull(decoded)
        decoded ?: return
        assertEquals(ActorHandoff.PERSISTED_SOURCE_WINDOW, decoded.sources.size)
        assertEquals("https://cdn.example.test/source-12.mkv", decoded.sources.first().url)
        assertEquals("https://cdn.example.test/source-35.mkv", decoded.sources.last().url)
        assertEquals(8, decoded.currentSourceIndex)
        assertEquals("https://cdn.example.test/source-20.mkv", decoded.sources[8].url)
        assertEquals((12..35).map { "addon-$it" }, decoded.sourceAddons)
        assertTrue("the persisted copy marks that it is a window", decoded.sourcesWindowed)
        assertTrue(
            "the current row and rows below it are non-negotiable",
            decoded.sources.any { it.url == sources[20].url } &&
                decoded.sources.any { it.url == sources[21].url } &&
                decoded.sources.any { it.url == sources[35].url }
        )
    }

    @Test
    fun `window slides near the end so below-current rows stay in it`() {
        val sources = List(40) { stream(it) }
        val window = sourceWindowForPersistence(sources, emptyList(), currentSourceIndex = 38)
        assertEquals(ActorHandoff.PERSISTED_SOURCE_WINDOW, window.sources.size)
        assertEquals("https://cdn.example.test/source-16.mkv", window.sources.first().url)
        assertEquals("https://cdn.example.test/source-39.mkv", window.sources.last().url)
        assertEquals(22, window.currentSourceIndex)
        assertTrue(window.sources.any { it.url == sources[39].url })
    }

    @Test
    fun `an old ticket decodes to today's empty-sources behavior`() {
        val old = """{"personId":287,"resumePositionMs":1845000,"url":"https://cdn.example.test/a.mkv","parentId":"tt1","parentType":"movie","itemName":"Film"}"""
        val decoded = ActorHandoff.decode(old)
        assertNotNull(decoded)
        decoded ?: return
        assertEquals(287, decoded.personId)
        assertEquals("https://cdn.example.test/a.mkv", decoded.url)
        assertTrue(decoded.sources.isEmpty())
        assertTrue(decoded.sourceAddons.isEmpty())
        assertNull(decoded.selectedAddon)
        assertFalse(decoded.pickedFromStreams)
        assertNull(decoded.linkCacheKey)
        assertEquals(-1, decoded.currentSourceIndex)
        assertEquals(0, decoded.streamBitrate)
    }

    @Test
    fun `a corrupt sources array degrades to empty sources without losing the ticket`() {
        val itemName = "Film"
        val badType = """{"personId":287,"url":"https://cdn.example.test/a.mkv","itemName":"$itemName","sources":"broken"}"""
        val badRows = """{"personId":287,"url":"https://cdn.example.test/a.mkv","itemName":"$itemName","sources":[{"url":"https://cdn.example.test/a.mkv"},"not-an-object"]}"""
        listOf(badType, badRows).forEach { raw ->
            val decoded = ActorHandoff.decode(raw)
            assertNotNull("a corrupt list must not eat the person page", decoded)
            decoded ?: return@forEach
            assertEquals(287, decoded.personId)
            assertEquals(itemName, decoded.itemName)
            assertTrue(decoded.sources.isEmpty())
            assertTrue(decoded.sourceAddons.isEmpty())
        }
    }

    @Test
    fun `toPlayer forwards every session field into Screen Player`() {
        val ticket = pending()
        val returnTo = Screen.Home
        val player = ticket.toPlayer(returnTo = returnTo)
        assertEquals(ticket.sources, player.sources)
        assertEquals(ticket.sourceAddons, player.sourceAddons)
        assertEquals(ticket.selectedAddon, player.selectedAddon)
        assertEquals(ticket.pickedFromStreams, player.pickedFromStreams)
        assertEquals(ticket.linkCacheKey, player.linkCacheKey)
        assertEquals(ticket.currentSourceIndex, player.currentSourceIndex)
        assertEquals(ticket.streamBitrate, player.streamBitrate)
        assertEquals(ticket.sourcesWindowed, player.sourcesWindowed)
        assertEquals(ticket.resumePositionMs, player.startPositionMs)
        assertTrue(player.fromActorReturn)
        assertEquals(returnTo, player.returnTo)
    }

    @Test
    fun `both engines populate every carried field at their navigateToActor call site`() {
        val fields = listOf(
            "sources = sources,",
            "sourceAddons = sourceAddons,",
            "selectedAddon = selectedAddon,",
            "pickedFromStreams = sourceOrigin == AudioLanguageGuard.MANUAL,",
            "linkCacheKey = intent.getStringExtra(\"played_link_key\"),",
            "currentSourceIndex = currentSourceIndex.takeIf { it in sources.indices } " +
                "?: sources.indexOfFirst { it.url == currentUrl },",
            "streamBitrate = streamBitrate,",
            "sourcesWindowed = sourcesWindowed"
        )
        listOf(NATIVE, MPV).forEach { relative ->
            val normalized = source(relative).replace(Regex("\\s+"), " ")
            val body = normalized.substringAfter("private fun navigateToActor(")
                .substringBefore("setResult(")
            fields.forEach { field ->
                assertTrue(
                    "$relative navigateToActor must carry `$field`",
                    body.contains(field)
                )
            }
        }
    }

    @Test
    fun `restored index wins over duplicate URLs and URL match is only the fallback`() {
        val first = stream(0).copy(url = "https://cdn.example.test/same.mkv", audioUrl = "a")
        val second = stream(1).copy(url = "https://cdn.example.test/same.mkv", audioUrl = "a")
        val third = stream(2)
        val sources = listOf(first, second, third)
        assertEquals(
            "carried index is authoritative for duplicate URLs",
            1,
            restoredSourceIndex(sources, 1, second.url.orEmpty(), second.audioUrl)
        )
        assertEquals(
            "stale index falls back to URL matching",
            2,
            restoredSourceIndex(sources, 99, third.url.orEmpty(), third.audioUrl)
        )
    }

    @Test
    fun `lane decision inputs on return equal the original session for UHD and non-UHD rows`() {
        val uhd = stream(0).copy(
            name = "4K 2160p Remux",
            title = "2160p HEVC",
            description = "2160p"
        )
        val hd = stream(1).copy(
            name = "1080p Web",
            title = "1080p",
            description = "1080p"
        )
        listOf(
            uhd to 0,
            hd to 0,
            hd to 12_000_000
        ).forEachIndexed { index, (row, bitrate) ->
            val originalLanes = fetchLanesFor(
                declaredBitrateBps = bitrate,
                claimsUhd = StreamRanker.resolutionRank(row) >= 5
            )
            val ticket = pending(
                sources = listOf(row),
                addons = listOf("Addon"),
                currentSourceIndex = 0
            ).copy(streamBitrate = bitrate, url = row.url.orEmpty(), audioUrl = row.audioUrl)
            val restored = ticket.toPlayer(returnTo = Screen.Home)
            val restoredRow = restored.sources.getOrNull(restored.currentSourceIndex)
            assertNotNull("return session must carry the playing row", restoredRow)
            val restoredLanes = fetchLanesFor(
                declaredBitrateBps = restored.streamBitrate,
                claimsUhd = restoredRow != null && StreamRanker.resolutionRank(restoredRow) >= 5
            )
            assertEquals("return lane count matches original for row $index", originalLanes, restoredLanes)
        }
        assertEquals(STREAM_LANES, fetchLanesFor(0, claimsUhd = true))
        assertEquals(STREAM_LANES, fetchLanesFor(STREAM_LANE_BITRATE_BPS, claimsUhd = false))
        assertEquals(1, fetchLanesFor(12_000_000, claimsUhd = false))
    }

    @Test
    fun `return session restores the same picker rows, order, index and addon tab`() {
        val originalSources = listOf(stream(0), stream(1), stream(2))
        val originalAddons = listOf("A", null, "C")
        val ticket = pending(
            sources = originalSources,
            addons = originalAddons,
            currentSourceIndex = 2
        )
        val restored = ticket.toPlayer(returnTo = Screen.Home)
        assertEquals(originalSources, restored.sources)
        assertEquals(originalAddons, restored.sourceAddons)
        assertEquals(2, restored.currentSourceIndex)
        assertEquals(originalSources[2], restored.sources[restored.currentSourceIndex])
        assertEquals(ticket.selectedAddon, restored.selectedAddon)
        assertFalse(restored.sourceAddons.isEmpty())
    }

    @Test
    fun `launch puts and engine readers carry index, bitrate and window flag`() {
        val main = source("com/kennyb1201/kbstream/MainActivity.kt")
            .replace(Regex("\\s+"), " ")
        assertTrue(main.contains("putExtra(\"current_source_index\", current.currentSourceIndex)"))
        assertTrue(main.contains("putExtra(\"stream_bitrate\", current.streamBitrate)"))
        assertTrue(main.contains("putExtra(\"sources_windowed\", current.sourcesWindowed)"))

        val native = source(NATIVE).replace(Regex("\\s+"), " ")
        assertTrue(native.contains("restoredSourceIndex( sources = sources, restoredIndex = intent.getIntExtra(\"current_source_index\", -1)"))
        assertTrue(native.contains("streamBitrate = intent.getIntExtra(\"stream_bitrate\", 0).coerceAtLeast(0)"))
        assertTrue(native.contains("sourcesWindowed = intent.getBooleanExtra(\"sources_windowed\", false)"))
        assertTrue(native.contains("actor return: engine=exo sources="))

        val mpv = source(MPV).replace(Regex("\\s+"), " ")
        assertTrue(mpv.contains("restoredIndex = intent.getIntExtra(\"current_source_index\", -1)"))
        assertTrue(mpv.contains("streamBitrate = intent.getIntExtra(\"stream_bitrate\", 0).coerceAtLeast(0)"))
        assertTrue(mpv.contains("sourcesWindowed = intent.getBooleanExtra(\"sources_windowed\", false)"))
        assertTrue(mpv.contains("actor return: engine=mpv sources="))
    }

    @Test
    fun `person navigation saves and pauses before finish on both engines`() {
        listOf(NATIVE to "scrobbleSimkl(\"pause\")", MPV to "scrobble(\"pause\")").forEach {
            (relative, pauseCall) ->
            val normalized = source(relative).replace(Regex("\\s+"), " ")
            val navigate = normalized.substringAfter("private fun navigateToActor(")
            assertTrue(
                "$relative must file the actor save explicitly",
                navigate.contains("saveProgress( reason = \"actor\"")
            )
            assertTrue(
                "$relative must pause-scrobble, not stop on person navigation",
                navigate.contains(pauseCall)
            )
            val finishIndex = navigate.indexOf("finish()")
            val saveIndex = navigate.indexOf("saveProgress( reason = \"actor\"")
            assertTrue(
                "$relative must save before finish",
                saveIndex >= 0 && finishIndex > saveIndex
            )
        }
        assertTrue(
            "Exo onStop must skip the stop save/scrobble after actor navigation",
            source(NATIVE).replace(Regex("\\s+"), " ").contains(
                "!mpvHandoffStarted && !externalHandoffStarted && !nextEpisodeHandoffStarted && !actorHandoffStarted"
            )
        )
        assertTrue(
            "MPV onStop must skip the stop save/scrobble after actor navigation",
            source(MPV).replace(Regex("\\s+"), " ").contains(
                "!playerSwitchStarted && !nextEpisodeHandoffStarted && !actorHandoffStarted"
            )
        )
    }

    @Test
    fun `actor and exit saves refresh Continue Watching after the write lands`() {
        listOf(NATIVE, MPV).forEach { relative ->
            val raw = source(relative)
            val normalized = raw.replace(Regex("\\s+"), " ")
            val save = raw.substringAfter("private fun saveProgress(")
                .substringBefore("private fun isAnnouncedSave(")
            val writeIndex = save.indexOf("PlaybackHistoryWriter.write(")
            assertTrue("$relative saveProgress must write history", writeIndex >= 0)
            val afterWrite = save.substring(writeIndex)
            assertTrue(
                "$relative refresh must be requested after the write completes",
                afterWrite.contains("ContinueWatchingRefreshBus.requestRefresh()")
            )
            assertTrue(
                "$relative must announce actor and ordinary exit saves",
                normalized.contains("reason == \"actor\" || reason == \"stop\" || reason == \"exit\"")
            )
            assertTrue(
                "$relative must trace save verdicts and refresh timing",
                normalized.contains("verdict=bailed bail=") &&
                    normalized.contains("writtenAtMs=") &&
                    normalized.contains("deltaMs=")
            )
            assertTrue(
                "$relative credits-tail refresh is still present",
                normalized.contains(
                    "isCreditsTail(pos, dur)) { ContinueWatchingRefreshBus.requestRefresh() }"
                ) ||
                    normalized.contains(
                        "isCreditsTail(position, duration)) { " +
                            "ContinueWatchingRefreshBus.requestRefresh() }"
                    )
            )
            assertTrue(
                "$relative paused return exit files the ticket fallback position",
                save.contains("fallbackPositionMs") &&
                    normalized.contains("if (fromActorReturn)") &&
                    normalized.contains("fallbackPositionMs =")
            )
        }
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val NATIVE = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
    }
}
