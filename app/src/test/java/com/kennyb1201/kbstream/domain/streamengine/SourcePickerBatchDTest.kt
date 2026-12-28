package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.AddonIdentity
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamDrm
import com.kennyb1201.kbstream.data.badges.BadgePackCompiler
import com.kennyb1201.kbstream.data.badges.OverlayBadgeRules
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.data.debrid.CloudMatch
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedBadges
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedFile
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedOnly
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudPicker
import com.kennyb1201.kbstream.ui.streams.CachedOnlyVisible
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SourcePicker Batch D: cached truth, dedupe survivor and cloud ranking. */
class SourcePickerBatchDTest {

    private val hash = "0123456789abcdef0123456789abcdef01234567"
    private val base32 = "aerukz4jvpg66ajdivtytk6n54asgrlh"

    @Test
    fun `D1 the cached chip is file-level truth and demotes on press failure`() {
        val row = Stream(
            name = "AIOStreams",
            title = "Show S01E01 1080p",
            infoHash = hash,
            fileIdx = 0
        )
        val absent = mapOf(hash to listOf(TorBoxCachedFile(id = 1, name = "Show.S01E02.mkv")))
        assertTrue(
            "hash-level cached with the requested file absent wears no chip",
            TorBoxCachedBadges.mark(listOf(row), setOf(hash), absent).single().badges.isEmpty()
        )
        val present = mapOf(hash to listOf(TorBoxCachedFile(id = 0, name = "Show.S01E01.mkv")))
        val marked = TorBoxCachedBadges.mark(listOf(row), setOf(hash), present).single()
        assertTrue(marked.badges.any { it.name == TorBoxCachedBadges.BADGE_NAME && it.proven })

        try {
            TorBoxCachedBadges.notePressFailure(row)
            assertFalse(
                "a failed press removes the claim for the session",
                TorBoxCachedBadges.mark(listOf(marked), setOf(hash), present)
                    .single().badges.any { it.name == TorBoxCachedBadges.BADGE_NAME }
            )
        } finally {
            TorBoxCachedBadges.clearSessionDemotions()
        }
    }

    @Test
    fun `D2 a badge pack cannot mint or suppress Cached`() {
        val compiled = BadgePackCompiler.compile(
            """{"filters":[{"name":"Cached","pattern":"cached"},{"name":"4K","pattern":"4k"}]}"""
        )
        assertEquals(listOf("4K"), compiled.filters.map { it.badge.name })

        val proven = StreamBadge(name = TorBoxCachedBadges.BADGE_NAME, proven = true)
        val forged = StreamBadge(name = "Cached")
        assertFalse(OverlayBadgeRules.isCached(forged))
        assertTrue(OverlayBadgeRules.isCached(proven))
        val merged = OverlayBadgeRules.mergeWithCached(listOf(forged), listOf(proven))
        assertEquals("the proven chip survives a pack chip with the same name", listOf(proven), merged)
    }

    @Test
    fun `D3 cached-only keeps proven rows only and names fail-open`() {
        val proven = Stream(name = "A", title = "1080p", infoHash = hash)
        val direct = Stream(name = "B", title = "1080p", url = "https://cdn.example/f.mkv")
        assertTrue(TorBoxCachedOnly.keeps(proven, setOf(hash)))
        assertFalse(TorBoxCachedOnly.keeps(direct, setOf(hash)))
        assertTrue(CachedOnlyVisible.failsOpen(streamCount = 2, keptCount = 0))
    }

    @Test
    fun `D4 instant and debrid claims require proof shape`() {
        assertFalse(StreamRanker.hasInstantHint("Some Film 1080p not cached"))
        assertFalse(StreamRanker.hasInstantHint("Some Film 1080p [XX+]"))
        assertFalse(StreamRanker.hasInstantHint("Some Film 1080p \u26a1"))
        assertTrue(StreamRanker.hasInstantHint("Some Film 1080p cached"))
        assertTrue(StreamRanker.hasInstantHint("Some Film 1080p Instant"))

        assertFalse(StreamRanker.isDebridHostName("faketorbox.example"))
        assertFalse(StreamRanker.isDebridHostName("notdebrid.example"))
        assertTrue(StreamRanker.isDebridHostName("store-9.torbox.app"))
        assertTrue(StreamRanker.isDebridHostName("real-debrid.com"))

        val tagged = Stream(name = "A", title = "Some Film 2024 1080p WEB-DL [RD+]", url = "https://host/rd.mkv")
        val plain4k = Stream(name = "B", title = "Some Film 2024 2160p REMUX", url = "https://host/4k.mkv")
        assertEquals(listOf(plain4k, tagged), StreamRanker.rank(listOf(tagged, plain4k), preferredLanguage = "en"))

        val manifest = "https://aiostreams.elfhosted.com/manifest.json"
        val key = AddonIdentity.keyOf(manifest)
        assertFalse(StreamRanker.isDebridBackedByAddon("AIOStreams", setOf(key)))
        assertTrue(StreamRanker.isDebridBackedByAddon(manifest, setOf(key)))

        val cachedUrl = Stream(name = "A", title = "Some Film 2024 1080p", url = "https://host/c.mkv", infoHash = hash)
        val hoster4k = Stream(name = "B", title = "Some Film 2024 2160p", url = "https://host/u.mkv")
        assertEquals(
            "a proven-cached hash+URL row ranks as proven",
            cachedUrl,
            StreamRanker.rank(listOf(hoster4k, cachedUrl), cachedHashes = setOf(hash), preferredLanguage = "en").first()
        )
    }

    @Test
    fun `D5 the dedupe survivor merges twin facts and separates file identities`() {
        val survivor = Stream(name = "AIOStreams", title = "Show S01E01 1080p", infoHash = hash)
        val twin = Stream(
            name = "Comet",
            title = "Show S01E01 1080p",
            infoHash = hash,
            url = "https://store-9.torbox.app/download/a.mkv",
            headers = mapOf("Referer" to "https://example.test/"),
            audioUrl = "https://cdn.example/audio.m4a",
            drm = StreamDrm(type = "widevine", licenseUrl = "https://lic.example/"),
            description = "cached"
        )
        val merged = StreamDedup.collapse(listOf(survivor, twin)).single()
        assertEquals("https://store-9.torbox.app/download/a.mkv", merged.url)
        assertEquals("https://example.test/", merged.headers?.get("Referer"))
        assertEquals("https://cdn.example/audio.m4a", merged.audioUrl)
        assertTrue(merged.drm != null)
        assertTrue(merged.instantHint != null)

        val nullIdx = Stream(name = "A", title = "Show", infoHash = hash, fileIdx = null)
        val zeroIdx = Stream(name = "B", title = "Show", infoHash = hash, fileIdx = 0)
        assertEquals(2, StreamDedup.collapse(listOf(nullIdx, zeroIdx)).size)

        val hexRow = Stream(name = "A", title = "Show", infoHash = hash)
        val base32Row = Stream(name = "B", title = "Show", infoHash = base32)
        assertEquals(1, StreamDedup.collapse(listOf(hexRow, base32Row)).size)

        val url = "https://cdn.example/same.mkv"
        val rows = listOf(
            Stream(name = "AIOStreams", url = url),
            Stream(name = "Comet", url = url),
            Stream(name = "Torrentio", url = url)
        )
        val one = StreamDedup.collapse(rows).single()
        assertEquals(setOf("AIOStreams", "Comet", "Torrentio"), one.addonNames.toSet())
    }

    @Test
    fun `D6 cloud rows rank under the same rules and carry size and year`() {
        val cloud = TorBoxCloudPicker.rowStream(
            CloudMatch(
                torrentId = 7,
                fileId = 3,
                torrentName = "Some Film 1984 1080p",
                fileName = "Some.Film.1984.1080p.mkv",
                size = 4_000_000_000L,
                year = 1984,
                torrentHash = hash
            )
        )
        assertEquals(1984, cloud.releaseYear)
        assertEquals(4_000_000_000L, cloud.behaviorHints?.videoSize)
        assertEquals(3, cloud.fileIdx)
        assertEquals(hash, cloud.infoHash)

        val addonDuplicate = Stream(title = "Some.Film.1984.1080p.mkv", infoHash = hash, fileIdx = 3)
        assertTrue(TorBoxCloudPicker.dedupeAgainstAddonRows(listOf(addonDuplicate), listOf(cloud)).isEmpty())

        val torrent = TorBoxClient.CloudTorrent(
            id = 1,
            name = "Some Film 1984 1080p",
            hash = hash,
            complete = true,
            files = listOf(TorBoxClient.CloudFile(0, "Some.Film.1984.1080p.mkv", 4_000_000_000L))
        )
        assertTrue(
            "a remake-year mismatch never matches",
            TorBoxCloudPicker.matches(listOf(torrent), "movie", "Some Film", 2021, null, null).isEmpty()
        )
        assertEquals(
            1,
            TorBoxCloudPicker.matches(listOf(torrent), "movie", "Some Film", 1984, null, null).size
        )

        val camCloud = TorBoxCloudPicker.rowStream(
            CloudMatch(2, 0, "Some Film 2024 1080p CAM", "Some.Film.2024.1080p.CAM.mkv", 1L)
        )
        val honest = Stream(name = "Hoster", title = "Some Film 2024 1080p WEB-DL", url = "https://host/film.mkv")
        assertEquals(
            "a CAM cloud row never heads an honest add-on row",
            honest,
            StreamRanker.rank(listOf(camCloud, honest), preferredLanguage = "en").first()
        )
        assertTrue(
            "a cloud reference is cleared before the player hand-off",
            TorBoxCloudPicker.forPlayer(listOf(cloud)).single().url == null
        )
    }
}
