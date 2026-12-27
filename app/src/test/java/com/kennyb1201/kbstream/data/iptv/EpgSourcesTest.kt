package com.kennyb1201.kbstream.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch B3/B5: guide-source rows, removal, and orphan-key identification. */
class EpgSourcesTest {

    @Test
    fun `rows list the primary then extras, host only, with the managed Xumo source last`() {
        val rows = EpgSources.rows(
            epgUrl = "https://user:pass@guide.example.com/live/epg.xml",
            extraEpgUrls = "http://other.example.org/a.xml\nhttp://other.example.org/a.xml",
            xumoApplied = true
        )
        assertEquals(3, rows.size)
        assertEquals("guide.example.com", rows[0].label)
        assertTrue(rows[0].isPrimary)
        assertEquals("other.example.org", rows[1].label)
        assertEquals(FreeLineup.NAME, rows[2].label)
        assertTrue(rows[2].isManaged)
        assertTrue(rows.none { it.label.contains("user:pass") })
    }

    @Test
    fun `removeEntry strips one extra and keeps the blob separator`() {
        val blob = "https://a.example/epg.xml;https://b.example/epg.xml"
        assertEquals(
            "https://b.example/epg.xml",
            EpgSources.removeEntry(blob, "https://a.example/epg.xml")
        )
        val lines = "https://a.example/epg.xml\nhttps://b.example/epg.xml"
        assertEquals(
            "https://b.example/epg.xml",
            EpgSources.removeEntry(lines, "https://a.example/epg.xml")
        )
        assertEquals(blob, EpgSources.removeEntry(blob, "https://missing.example/epg.xml"))
    }

    @Test
    fun `orphan key prefixes identify the embedded URL`() {
        listOf(
            "guide_etag_https://a.example/epg.xml",
            "guide_last_modified_https://a.example/epg.xml",
            "epg_import_checkpoint_https://a.example/epg.xml",
            "epg_import_last_run_https://a.example/epg.xml",
            "guide_import_stamp_https://a.example/epg.xml"
        ).forEach { key ->
            assertEquals(
                "https://a.example/epg.xml",
                GuideOrphanCleanup.guideUrlInKey(key)
            )
        }
        assertEquals(null, GuideOrphanCleanup.guideUrlInKey("playlist_url"))
    }

    @Test
    fun `per-source status reuses the not-imported copy until a stamp exists`() {
        val notImported = GuideRefreshStatus(
            sourceCount = 1,
            lastGoodSource = "https://a.example/epg.xml"
        ).lastGoodLabel(use24Hour = true)
        val stamped = GuideRefreshStatus(
            sourceStamps = mapOf("https://a.example/epg.xml" to 1_700_000_000_000L)
        ).sourceStatusLabel("https://a.example/epg.xml", use24Hour = true)
        assertTrue(notImported.contains("not imported"))
        assertTrue(stamped.startsWith("Guide last imported from a.example"))
    }
}
