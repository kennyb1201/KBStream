package com.kennyb1201.kbstream.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch A2: the confirm-then-undo window is 8 s, inclusive at the edge. */
class IptvUndoRulesTest {

    @Test
    fun `the undo window is eight seconds`() {
        assertEquals(8_000L, IptvUndoRules.WINDOW_MS)
        assertTrue(IptvUndoRules.withinWindow(takenAtMs = 1_000L, nowMs = 9_000L))
        assertTrue(IptvUndoRules.withinWindow(takenAtMs = 1_000L, nowMs = 8_500L))
        assertFalse(IptvUndoRules.withinWindow(takenAtMs = 1_000L, nowMs = 9_001L))
        assertFalse(IptvUndoRules.withinWindow(takenAtMs = 1_000L, nowMs = 999L))
    }
}
