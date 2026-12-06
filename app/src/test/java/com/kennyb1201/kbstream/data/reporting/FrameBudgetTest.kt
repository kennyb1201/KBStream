package com.kennyb1201.kbstream.data.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The frame gate's arithmetic (2026-12-06).
 *
 * The thresholds are the whole point of this class: if they drift, every paste
 * reads against a different bar. The verdict is pinned here, and the PR check's
 * unit suite is what makes the pin a gate.
 */
class FrameBudgetTest {

    private fun stats(
        p50: Int,
        p95: Int,
        over33: Int,
        frames: Int = 100
    ) = FrameStats(
        frames = frames,
        p50Ms = p50,
        p95Ms = p95,
        maxMs = maxOf(p95, p50),
        over16Ms = frames,
        over33Ms = over33
    )

    @Test
    fun `a clean 60 Hz walk passes`() {
        val walk = stats(p50 = 16, p95 = 17, over33 = 0)
        assertFalse(FrameBudget.isOver(walk))
        assertEquals(" budget=ok", FrameBudget.suffix(walk))
    }

    @Test
    fun `the field walk that started this is over`() {
        // `frame: home-walk frames=456 p50=33ms p95=83ms >33=111` - the paste
        // every judgement in the report was made against by hand.
        val walk = stats(p50 = 33, p95 = 83, over33 = 111, frames = 456)
        assertTrue(FrameBudget.isOver(walk))
        assertEquals(" budget=over", FrameBudget.suffix(walk))
    }

    @Test
    fun `a median over budget alone is a miss`() {
        assertTrue(FrameBudget.isOver(stats(p50 = 21, p95 = 30, over33 = 0)))
    }

    @Test
    fun `a visible tail alone is a miss`() {
        assertTrue(FrameBudget.isOver(stats(p50 = 16, p95 = 51, over33 = 0)))
    }

    @Test
    fun `a broad hitch share alone is a miss`() {
        // Percentiles pass, but more than one frame in ten is a visible hitch.
        assertTrue(FrameBudget.isOver(stats(p50 = 16, p95 = 33, over33 = 11)))
    }

    @Test
    fun `exactly at the thresholds is not over`() {
        // A gate that reds the boundary is one that reds a working box: these
        // are the limits themselves, not the last passing value.
        assertFalse(FrameBudget.isOver(stats(p50 = 20, p95 = 50, over33 = 10)))
        assertEquals(" budget=ok", FrameBudget.suffix(stats(p50 = 20, p95 = 50, over33 = 10)))
    }

    @Test
    fun `a sample with no frames cannot divide by zero`() {
        val empty = stats(p50 = 0, p95 = 0, over33 = 0, frames = 0)
        assertFalse(FrameBudget.isOver(empty))
    }

    @Test
    fun `no sample means no suffix`() {
        assertEquals("", FrameBudget.suffix(null))
    }
}
