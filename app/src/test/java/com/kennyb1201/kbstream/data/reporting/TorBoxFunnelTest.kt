package com.kennyb1201.kbstream.data.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The Instant funnel, counted (spec F4, F7).
 *
 * The chip is a per-row fact, and "Instant never works for me" could not be
 * answered from a paste: a list with four hash rows and a list whose key was
 * rejected looked the same. These counters say which it was, and they say it in
 * numbers only - no hash, id or key has a place in this line.
 */
class TorBoxFunnelTest {

    @Before
    fun reset() {
        TorBoxFunnel.reset()
    }

    @Test
    fun `a report with no TorBox traffic says nothing`() {
        assertNull(TorBoxFunnel.line())
    }

    @Test
    fun `every stage of the funnel is named`() {
        TorBoxFunnel.seenRows(8)
        TorBoxFunnel.seenDistinct(5)
        TorBoxFunnel.checked(5)
        TorBoxFunnel.cached(2)
        TorBoxFunnel.resolved()
        TorBoxFunnel.played()
        assertEquals(
            "rows=8 distinct=5 checked=5 cached=2 resolved=1 played=1",
            TorBoxFunnel.line()
        )
    }

    @Test
    fun `counts accumulate across lists`() {
        TorBoxFunnel.seenRows(4)
        TorBoxFunnel.seenRows(6)
        TorBoxFunnel.played()
        TorBoxFunnel.played()
        assertTrue(TorBoxFunnel.line()!!.startsWith("rows=10"))
        assertTrue(TorBoxFunnel.line()!!.endsWith("played=2"))
    }

    @Test
    fun `a non-positive count never moves a counter`() {
        TorBoxFunnel.seenRows(0)
        TorBoxFunnel.cached(-1)
        assertNull(TorBoxFunnel.line())
    }

    @Test
    fun `reset clears every counter`() {
        TorBoxFunnel.seenRows(3)
        TorBoxFunnel.reset()
        assertNull(TorBoxFunnel.line())
    }
}
