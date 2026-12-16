package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The compact live-TV guide OSD's pure rules (spec 2026-12-15, F1/F2). */
class LiveOsdRulesTest {
    @Test
    fun `the live marker is shown only inside the programme window`() {
        assertTrue(LiveOsdRules.isLive(1_000L, 0L, 2_000L))
        assertFalse(LiveOsdRules.isLive(0L, 0L, 0L))
        assertFalse(LiveOsdRules.isLive(2_000L, 0L, 2_000L))
    }

    @Test
    fun `progress clamps to the programme span`() {
        assertEquals(0, LiveOsdRules.progress(0L, 0L, 1_000L))
        assertEquals(500, LiveOsdRules.progress(500L, 0L, 1_000L))
        assertEquals(1000, LiveOsdRules.progress(2_000L, 0L, 1_000L))
        assertEquals(0, LiveOsdRules.progress(500L, 1_000L, 1_000L))
    }

    @Test
    fun `remaining minutes round up and show the minute label`() {
        assertEquals(13, LiveOsdRules.remainingMinutes(0L, 12 * 60_000L + 1L))
        assertEquals(12, LiveOsdRules.remainingMinutes(0L, 12 * 60_000L))
        assertEquals(0, LiveOsdRules.remainingMinutes(2_000L, 1_000L))
        assertEquals("12 min", LiveOsdRules.remainingLabel(12))
    }

    @Test
    fun `the block formats the time range and the next line`() {
        assertEquals("06:00 \u2013 06:30 PM", LiveOsdRules.timeRange("06:00", "06:30 PM"))
        assertEquals(
            "06:30 \u2013 07:00 PM  Nightly News",
            LiveOsdRules.nextLine("06:30", "07:00 PM", " Nightly News ")
        )
        assertEquals("", LiveOsdRules.nextLine("06:30", "07:00 PM", "  "))
    }

    @Test
    fun `the width cap is about half the screen on TV`() {
        assertEquals(960, LiveOsdRules.maxWidthPx(1920, isTv = true))
        assertTrue(LiveOsdRules.maxWidthPx(1920, isTv = false) > 960)
        assertEquals(0, LiveOsdRules.maxWidthPx(0, isTv = true))
    }
}
