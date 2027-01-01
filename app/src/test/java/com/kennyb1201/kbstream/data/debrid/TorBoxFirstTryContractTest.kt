package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.reporting.ResolveStory
import com.kennyb1201.kbstream.domain.streamengine.AutoplayWalk
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kenny ruling 2027-01-01 — TorBox first-try press create-first (Batches A-E).
 *
 * Source pins for the wiring that cannot run without Android/network, plus
 * pure checks for the guard softening, TTL demotion, walk interleave and
 * diagnostics outcome counts.
 */
class TorBoxFirstTryContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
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

    @Test
    fun `add_only_if_cached invariant - automatic create never adds uncached`() {
        val resolver = source(RESOLVER)
        val client = source(CLIENT)
        assertTrue(
            resolver.contains(".addFormDataPart(\"add_only_if_cached\", \"true\")")
        )
        assertFalse(
            "no automatic create path may pass add_only_if_cached=false",
            resolver.contains("add_only_if_cached\", \"false\"")
        )
        assertTrue(
            "the validated client create keeps the same invariant",
            client.contains("builder.addFormDataPart(\"add_only_if_cached\", \"true\")")
        )
        val known = resolver.substringAfter("private suspend fun knownTorrent(")
            .substringBefore("/**\n     * Cached-only create-first")
        assertFalse(
            "no mylist walk happens on the press path",
            known.contains("findInAccount(apiKey, hash)")
        )
    }

    @Test
    fun `Batch A manual press uses first-try create-first parity on TV and phone`() {
        listOf(TV_SCREEN, PHONE_SCREEN).forEach { path ->
            val screen = source(path)
            assertTrue(
                "$path manual press passes approvedCreate = true",
                screen.contains("approvedCreate = true")
            )
            assertFalse(
                "$path must not gate manual press with approvedCreate = false",
                screen.contains("approvedCreate = false")
            )
        }
        val resolver = source(RESOLVER)
        assertTrue(
            "offer is only for uncached true add or setting off",
            resolver.contains("val missing = story.outcome == \"not-cached\" || story.outcome == \"not-in-account\"") &&
                resolver.contains("story.outcome == \"not-cached\" || !createSettingOn")
        )
    }

    @Test
    fun `Batch B resolve has no checkcached pre-gate and Unavailable is not unplayable`() {
        val resolver = source(RESOLVER)
        val hashBody = resolver.substringAfter("private suspend fun resolveHash(")
            .substringBefore("private suspend fun resolve(")
        assertFalse(
            "create answers cached/not; checkcached stays badges/ranking only",
            hashBody.contains("TorBoxClient.checkCached(context, listOf(hash))")
        )
        assertFalse(
            "Unavailable is not an unplayable verdict",
            hashBody.contains("uncached-unknown") || hashBody.contains("TorBoxCachedAnswer.Unavailable")
        )
        assertTrue(
            "create-first is the only cached answer",
            hashBody.contains("resolve(context, apiKey, stream, hash, story, premint, request)")
        )
    }

    @Test
    fun `Batch C premint allows cached-only create, top3 parallel, raised rate, warm top row`() {
        val resolver = source(RESOLVER)
        assertTrue(
            "premint runs create-first instead of the may-create veto",
            resolver.contains("prepare(context, stream, request, premint = true, approvedCreate = true)") ||
                resolver.contains("prepare(context, stream, request, premint = true, approvedCreate = true).stream")
        )
        val rules = source(INSTANT_RULES)
        assertTrue(TorBoxInstantRules.shouldPremint(
            Stream(title = "Movie 1080p English WEB-DL", infoHash = ONE),
            mayCreate = { true }
        ))
        assertTrue(
            TorBoxInstantRules.canRace(
                Stream(title = "Movie 1080p English WEB-DL", infoHash = ONE),
                Stream(title = "Movie 1080p English WEB-DL", infoHash = TWO),
                setOf(ONE, TWO),
                "en",
                mayCreate = { true }
            )
        )
        assertFalse("no vetoed-create line remains", resolver.contains("vetoed-create"))
        assertTrue(rules.contains("fun shouldPremint(head: Stream?): Boolean"))
        assertTrue(rules.contains("fun canRace("))
        val preparer = source(PREPARER)
        assertEquals(3, TorBoxPreparer.MAX_TOP_CANDIDATES)
        assertTrue(TorBoxPreparer.PER_MINUTE > 6 && TorBoxPreparer.PER_HOUR > 30)
        assertTrue(preparer.contains("async {") && preparer.contains("awaitAll()"))
        assertTrue(preparer.contains("fun warmTopRow("))
        val vm = source(STREAMS_VM)
        assertTrue(vm.contains("TorBoxInstantRules.shouldPremint(goodHead)"))
        listOf(TV_SCREEN, PHONE_SCREEN).forEach { path ->
            assertTrue(source(path).contains("TorBoxPreparer.prepareTop("))
        }
    }

    @Test
    fun `Batch D ambiguous largest fallback succeeds while confident DIFFERENT is refused`() {
        val request = TorBoxResolve.TorBoxRequest(season = 1, episode = 2)
        val unlabeled = listOf(
            TorBoxResolve.TorrentFile(1, "1.mkv", 1_000L),
            TorBoxResolve.TorrentFile(2, "2.mkv", 9_000L)
        )
        val picked = TorBoxResolve.pickFileResult(
            unlabeled, fileIdx = null, filename = null, request = request
        )
        assertNotNull("an ambiguous pack falls back to the largest video", picked)
        assertEquals(2, picked?.file?.id)
        assertEquals("ambiguous", picked?.verdict)

        val wrongEpisode = listOf(
            TorBoxResolve.TorrentFile(1, "Show.S01E05.mkv", 9_000L),
            TorBoxResolve.TorrentFile(2, "Show.S01E06.mkv", 5_000L)
        )
        assertNull(
            "confidently declared wrong episodes are still refused",
            TorBoxResolve.pickFileResult(
                wrongEpisode, fileIdx = null, filename = null, request = request
            )
        )
        assertEquals(
            EpisodeMatch.Verdict.DIFFERENT,
            EpisodeMatch.verdict(Stream(title = "Show.S01E05.mkv"), 1, 2)
        )

        val stream = Stream(title = "Show", infoHash = ONE, fileIdx = 0)
        TorBoxCachedBadges.clearSessionDemotions()
        TorBoxCachedBadges.notePressFailure(stream, nowMs = 1_000L)
        assertTrue(TorBoxCachedBadges.isDemoted(stream, nowMs = 1_000L + TorBoxCachedBadges.DEMOTION_TTL_MS - 1))
        assertFalse(TorBoxCachedBadges.isDemoted(stream, nowMs = 1_000L + TorBoxCachedBadges.DEMOTION_TTL_MS))
        TorBoxCachedBadges.clearSessionDemotions()
    }

    @Test
    fun `Batch E walk slices, interleaves HTTP after TorBox failure, remints once, and counts outcomes`() {
        val walk = source(WALK)
        assertTrue(walk.contains("const val CANDIDATE_SLICE_MS = 7_000L"))
        assertTrue(walk.contains("val sliceMs = minOf(leftMs, candidateSliceMs)"))
        assertTrue(walk.contains("pickHttpFallback(remaining)"))
        runBlocking {
            val slow = Stream(title = "slow", infoHash = "hash-slow")
            val free = Stream(title = "free", url = "https://cdn/free.mkv")
            val timed = AutoplayWalk.start(
                candidates = listOf(slow, free),
                pick = { it.firstOrNull() },
                resolve = { kotlinx.coroutines.delay(500); null },
                candidateSliceMs = 50
            )
            assertEquals("a hung candidate is cut at its own slice", free, timed?.stream)
        }
        runBlocking {
            val first = Stream(title = "hash1", infoHash = "hash-one")
            val second = Stream(title = "hash2", infoHash = "hash-two")
            val free = Stream(title = "free", url = "https://cdn/free.mkv")
            val tried = mutableListOf<Stream>()
            val start = AutoplayWalk.start(
                candidates = listOf(first, second, free),
                pick = { it.firstOrNull() },
                resolve = { tried += it; null }
            )
            assertEquals(listOf(first), tried)
            assertEquals(free, start?.stream)
        }
        val resolver = source(RESOLVER)
        assertTrue(resolver.contains("probeCdnLink("))
        assertTrue(resolver.contains("cached CDN link failed probe, re-minting once fresh link"))
        assertTrue(resolver.contains("suspend fun remintAfterOpenFailure("))
        listOf(NATIVE_PLAYER, MPV_PLAYER).forEach { path ->
            val player = source(path)
            assertTrue("$path re-mints once on CDN open failure", player.contains("tryTorBoxRemintOnOpenFailure"))
            assertTrue(player.contains("remintAfterOpenFailure"))
            assertTrue(player.contains("torBoxOpenRemintTried"))
        }
        ResolveStory.resetOutcomeCounts()
        ResolveStory(outcome = "played").line()
        ResolveStory(outcome = "not-cached").line()
        val counts = ResolveStory.outcomeCounts()
        assertEquals(1L, counts["played"])
        assertEquals(1L, counts["not-cached"])
        assertTrue(ResolveStory.outcomeCountsLine().contains("played=1"))
        ResolveStory.resetOutcomeCounts()
        assertTrue(source(DIAGNOSTICS).contains("ResolveStory.outcomeCountsLine()"))
    }

    private companion object {
        const val ONE = "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"
        const val TWO = "b1b2c3d4e5f60718293a4b5c6d7e8f9012345678"
        const val RESOLVER = "com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt"
        const val CLIENT = "com/kennyb1201/kbstream/data/debrid/TorBoxClient.kt"
        const val INSTANT_RULES = "com/kennyb1201/kbstream/data/debrid/TorBoxInstantRules.kt"
        const val PREPARER = "com/kennyb1201/kbstream/data/debrid/TorBoxPreparer.kt"
        const val STREAMS_VM = "com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt"
        const val TV_SCREEN = "com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt"
        const val PHONE_SCREEN = "com/kennyb1201/kbstream/ui/mobile/StreamsScreenMobile.kt"
        const val WALK = "com/kennyb1201/kbstream/domain/streamengine/AutoplayWalk.kt"
        const val NATIVE_PLAYER = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV_PLAYER = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val DIAGNOSTICS = "com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"
    }
}
