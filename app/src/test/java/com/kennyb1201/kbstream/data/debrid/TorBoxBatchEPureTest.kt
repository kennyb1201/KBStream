package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.data.addon.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch E pure behavior: ref binding, matcher identity, samples/files, confidence. */
class TorBoxBatchEPureTest {

    private fun torrent(
        id: Long,
        name: String,
        hash: String = "",
        vararg files: Pair<String, Long>
    ) = TorBoxClient.CloudTorrent(
        id = id,
        name = name,
        hash = hash,
        complete = true,
        files = files.mapIndexed { index, (fileName, size) ->
            TorBoxClient.CloudFile(id = index, name = fileName, size = size)
        }
    )

    @Test
    fun `E1 an addon row carrying a valid cloud id is not an issued app row`() {
        val addon = Stream(
            name = "Addon",
            title = "Dune.2021.1080p.mkv",
            url = TorBoxCloudPicker.refUrl(42, 0)
        )
        assertTrue(
            "the scheme still parses as a cloud reference",
            TorBoxCloudPicker.isCloudRow(addon)
        )
        assertFalse(
            "only a row painted by the app is issued",
            TorBoxCloudPicker.isIssuedRef(addon.url)
        )
        assertFalse(TorBoxCloudPicker.isIssuedRow(addon))

        val match = CloudMatch(
            torrentId = 42,
            fileId = 0,
            torrentName = "Dune.2021.1080p",
            fileName = "Dune.2021.1080p.mkv",
            size = 1_000,
            year = 2021,
            confidence = CloudMatchConfidence.EXACT
        )
        val row = TorBoxCloudPicker.rowStream(match)
        assertTrue(TorBoxCloudPicker.isIssuedRef(row.url))
        assertTrue(TorBoxCloudPicker.isIssuedRow(row))
        // Changing the painted filename breaks the row identity.
        assertFalse(TorBoxCloudPicker.isIssuedRow(row.copy(title = "Other.mkv")))
    }

    @Test
    fun `E4 a remake never matches the other year and complete is not a series`() {
        val remake = torrent(
            1,
            "Dune.2021.1080p.WEB-DL",
            files = arrayOf("Dune.2021.1080p.WEB-DL.mkv" to 5_000L)
        )
        val right = torrent(
            2,
            "Dune.1984.1080p.BluRay",
            files = arrayOf("Dune.1984.1080p.BluRay.mkv" to 4_000L)
        )
        assertTrue(
            TorBoxCloudPicker.matches(
                torrents = listOf(remake),
                mediaType = "movie",
                title = "Dune",
                year = 1984,
                season = null,
                episode = null
            ).isEmpty()
        )
        val matched = TorBoxCloudPicker.matches(
            torrents = listOf(remake, right),
            mediaType = "movie",
            title = "Dune",
            year = 1984,
            season = null,
            episode = null
        )
        assertEquals(listOf(2L), matched.map { it.torrentId })
        assertFalse(
            "a film with COMPLETE in its release name is not a series",
            TorBoxCloudRules.looksLikeSeries("Dune.2021.COMPLETE.1080p")
        )
        assertTrue(TorBoxCloudRules.looksLikeSeries("Show.S01.COMPLETE.1080p"))
    }

    @Test
    fun `E5 samples never match and bare E10 never covers another season`() {
        val pack = torrent(
            1,
            "Show.S01.1080p.WEB-DL",
            files = arrayOf(
                "Show.S01E10.mkv" to 9_000L,
                "Show.S01E10.sample.mkv" to 8_000L
            )
        )
        val seasonTwo = torrent(
            2,
            "Show.S02.1080p.WEB-DL",
            files = arrayOf("Show.S02E10.mkv" to 7_000L)
        )
        val rows = TorBoxCloudPicker.matches(
            torrents = listOf(pack, seasonTwo),
            mediaType = "series",
            title = "Show",
            year = 2020,
            season = 2,
            episode = 10
        )
        assertEquals(listOf("Show.S02E10.mkv"), rows.map { it.fileName })
        assertFalse(
            TorBoxCloudRules.spanCovers(
                TorBoxCloudRules.EpisodeSpan(season = null, start = 10, end = 10),
                season = 2,
                episode = 10
            )
        )
        assertNull(
            "a no-marker file does not inherit the pack span",
            TorBoxCloudRules.fileSpan("Show.S01.1080p", "Show.mkv")
        )
        assertTrue(TorBoxCloudRules.isSampleOrExtra("Show.S01E10.sample.mkv"))
        assertFalse(
            "a title containing the letters extra is not an extra",
            TorBoxCloudRules.isSampleOrExtra("Extraction.2023.1080p.mkv")
        )
    }

    @Test
    fun `E5 movie match picks a video never the largest rar or nfo`() {
        val movie = torrent(
            5,
            "Dune.1984.1080p.BluRay",
            files = arrayOf(
                "Dune.1984.1080p.BluRay.mkv" to 2_000L,
                "Dune.1984.1080p.BluRay.rar" to 9_000L,
                "Dune.1984.nfo" to 8_000L
            )
        )
        val rows = TorBoxCloudPicker.matches(
            torrents = listOf(movie),
            mediaType = "movie",
            title = "Dune",
            year = 1984,
            season = null,
            episode = null
        )
        assertEquals(listOf("Dune.1984.1080p.BluRay.mkv"), rows.map { it.fileName })
    }

    @Test
    fun `E6 title-only and low-confidence matches confirm but exact identity plays direct`() {
        val episode = torrent(
            1,
            "Landman.S01E10.1080p.WEB-DL",
            files = arrayOf("Landman.S01E10.1080p.WEB-DL.mkv" to 3_000L)
        )
        val exact = TorBoxCloudPicker.matches(
            torrents = listOf(episode),
            mediaType = "series",
            title = "Landman S1 E10",
            year = 2024,
            season = 1,
            episode = 10
        ).single()
        assertEquals(CloudMatchConfidence.EXACT, exact.confidence)
        val exactRow = TorBoxCloudPicker.rowStream(exact)
        assertFalse(TorBoxCloudPicker.needsConfirm(exactRow))
        assertFalse(TorBoxCloudPicker.needsConfirm(exact))

        val titleOnly = exact.copy(confidence = CloudMatchConfidence.TITLE_ONLY)
        val titleRow = TorBoxCloudPicker.rowStream(titleOnly)
        assertTrue(TorBoxCloudPicker.needsConfirm(titleRow))
        assertTrue(TorBoxCloudPicker.needsConfirm(titleOnly))
        assertNotNull(TorBoxCloudPicker.issuedMatch(titleRow.url))
    }
}
