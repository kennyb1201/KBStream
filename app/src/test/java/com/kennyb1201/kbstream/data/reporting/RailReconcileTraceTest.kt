package com.kennyb1201.kbstream.data.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rail pass's split into wait and work (2026-12-10).
 *
 * `homeRailReconcile=7885ms` reads as eight seconds of reconciling. It is a
 * 2.5 s settle, a stand-aside for the viewer's walk and a few reads, and only
 * the last of those is work. Pinned here so the line cannot turn a deliberate
 * wait into a cost, or the reverse.
 */
class RailReconcileTraceTest {

    @Test
    fun `no pass means no line`() {
        RailReconcileTrace.reset()
        assertNull(RailReconcileTrace.line())
    }

    @Test
    fun `the waits come out of the total and the rest is work`() {
        RailReconcileTrace.reset()
        RailReconcileTrace.record(
            RailReconcileTrace.of(
                settleMs = 2_500L,
                stoodAsideMs = 5_000L,
                totalMs = 7_885L,
                sources = 2,
                pruned = false
            )
        )
        assertEquals(
            "railReconcile: total=7885ms settle=2500ms stoodAside=5000ms " +
                "work=385ms sources=2 pruned=no",
            RailReconcileTrace.line()
        )
    }

    @Test
    fun `a pass that pruned says so`() {
        RailReconcileTrace.reset()
        RailReconcileTrace.record(
            RailReconcileTrace.of(2_500L, 0L, 2_600L, 1, pruned = true)
        )
        assertTrue(RailReconcileTrace.line()!!.endsWith("pruned=yes"))
    }

    @Test
    fun `a total measured short of its waits cannot report negative work`() {
        RailReconcileTrace.reset()
        // The total is stamped a moment after the last wait returns; a pass
        // read in that window must not print a pass that did less than nothing.
        RailReconcileTrace.record(
            RailReconcileTrace.of(settleMs = 2_500L, stoodAsideMs = 500L, totalMs = 2_000L, sources = 1, pruned = false)
        )
        assertTrue(RailReconcileTrace.line()!!.contains("work=0ms"))
    }

    @Test
    fun `the last pass is the one printed`() {
        RailReconcileTrace.reset()
        RailReconcileTrace.record(RailReconcileTrace.of(1L, 1L, 10L, 1, pruned = false))
        RailReconcileTrace.record(RailReconcileTrace.of(2L, 3L, 20L, 2, pruned = false))
        assertEquals(
            "railReconcile: total=20ms settle=2ms stoodAside=3ms work=15ms sources=2 pruned=no",
            RailReconcileTrace.line()
        )
    }
}
