package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.format.DateFormats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What Playlist Setup says about guide freshness.
 *
 * §3.6's requirement is that a guide going stale is visible where the viewer
 * goes to press IMPORT GUIDE - not in logcat. That makes two strings
 * load-bearing: which source last landed (and when), and whether the background
 * refresh has given up. Both are formatted here so the TV form and the phone
 * form cannot word them differently.
 */
class GuideRefreshStatusTest {

    private val importedAt = 1_700_000_000_000L

    @Test
    fun `a profile with no guide sources says nothing`() {
        assertEquals("", GuideRefreshStatus().lastGoodLabel(use24Hour = false))
        assertEquals(
            "even when a stale stamp exists from a source that was removed",
            "",
            GuideRefreshStatus(lastGoodSource = "https://host/gone.xml", lastGoodAtMs = importedAt)
                .lastGoodLabel(use24Hour = false)
        )
    }

    @Test
    fun `a device that never imported says so`() {
        assertEquals(
            "Guide not imported on this device yet",
            GuideRefreshStatus(sourceCount = 2).lastGoodLabel(use24Hour = false)
        )
        assertEquals(
            "a zero stamp is 'never', not the epoch",
            "Guide not imported on this device yet",
            GuideRefreshStatus(sourceCount = 1, lastGoodSource = "https://host/g.xml", lastGoodAtMs = 0L)
                .lastGoodLabel(use24Hour = false)
        )
    }

    @Test
    fun `the last good line names the source and the time`() {
        val label = GuideRefreshStatus(
            sourceCount = 2,
            lastGoodSource = "https://epg.kanya.io/us/guide.xml.gz",
            lastGoodAtMs = importedAt
        ).lastGoodLabel(use24Hour = false)

        assertTrue(
            "the source it came from, host only (A1): $label",
            label.contains("epg.kanya.io") && !label.contains("/us/")
        )
        assertTrue(
            "and when: $label",
            label.contains(
                DateFormats.time(importedAt, DateFormats.MONTH_DAY_CLOCK_12H)
            )
        )
        assertTrue("and what the line is about: $label", label.startsWith("Guide last imported from"))
    }

    @Test
    fun `a source label is the host only, never credentials`() {
        // A1: Xtream-style providers put credentials in the path or query; the
        // host is the one safe label every setup paint reuses.
        assertEquals(
            "host",
            GuideRefreshStatus.sourceLabel("https://host/guide.xml.gz?username=a&password=b")
        )
        assertEquals(
            "host",
            GuideRefreshStatus.sourceLabel("http://user:pass@host/g.xml")
        )
        assertEquals(
            "live.example",
            GuideRefreshStatus.sourceLabel("http://live.example/live/alice/s3cret/1.ts")
        )
        assertEquals(
            "",
            GuideRefreshStatus.sourceLabel("")
        )
        assertEquals(
            "a label is capped so the date cannot be pushed off the row",
            GuideRefreshStatus.SOURCE_LABEL_MAX_CHARS,
            GuideRefreshStatus.sourceLabel("https://" + "a".repeat(200) + "/g.xml").length
        )
    }

    @Test
    fun `the failing line points at the button that fixes it`() {
        assertTrue(
            "the recovery is the button on this screen, so the line has to name it",
            GuideRefreshStatus.FAILING_LABEL.contains("IMPORT GUIDE")
        )
        assertTrue(
            "and it has to say what is wrong",
            GuideRefreshStatus.FAILING_LABEL.contains("failing")
        )
    }
}
