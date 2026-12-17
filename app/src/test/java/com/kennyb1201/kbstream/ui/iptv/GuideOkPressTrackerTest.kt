package com.kennyb1201.kbstream.ui.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Amended F1 (2026-12-16): single/double OK timing for the guide grid. */
class GuideOkPressTrackerTest {

    @Test
    fun `the first press is a single and arms the window`() {
        val tracker = GuideOkPressTracker()
        assertFalse(tracker.isDoublePress("cell:a:1", 1_000L))
    }

    @Test
    fun `a second press on the same target within 450ms is a double`() {
        val tracker = GuideOkPressTracker()
        assertFalse(tracker.isDoublePress("cell:a:1", 1_000L))
        assertTrue(tracker.isDoublePress("cell:a:1", 1_450L))
    }

    @Test
    fun `after 450ms the same target starts a new single`() {
        val tracker = GuideOkPressTracker()
        assertFalse(tracker.isDoublePress("channel:a", 1_000L))
        assertFalse(tracker.isDoublePress("channel:a", 1_451L))
        // The out-of-window press armed a fresh window for itself.
        assertTrue(tracker.isDoublePress("channel:a", 1_900L))
    }

    @Test
    fun `a different target is never a double`() {
        val tracker = GuideOkPressTracker()
        assertFalse(tracker.isDoublePress("cell:a:1", 1_000L))
        assertFalse(tracker.isDoublePress("cell:b:1", 1_100L))
        assertTrue(tracker.isDoublePress("cell:b:1", 1_300L))
    }

    @Test
    fun `a double resets so a third press starts a new single`() {
        val tracker = GuideOkPressTracker()
        assertFalse(tracker.isDoublePress("cell:a:1", 1_000L))
        assertTrue(tracker.isDoublePress("cell:a:1", 1_200L))
        assertFalse(tracker.isDoublePress("cell:a:1", 1_300L))
    }

    @Test
    fun `reset clears an armed window`() {
        val tracker = GuideOkPressTracker()
        assertFalse(tracker.isDoublePress("channel:a", 1_000L))
        tracker.reset()
        assertFalse(tracker.isDoublePress("channel:a", 1_100L))
    }

    @Test
    fun `the default window is 450ms`() {
        assertEquals(450L, GUIDE_DOUBLE_OK_WINDOW_MS)
    }
}
