package com.kennyb1201.kbstream.ui.components

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The walk-quiet window (2026-12-06): how long a press keeps the app's bulk work
 * standing aside, and what one yield is allowed to cost.
 *
 * A fake clock, because the whole rule is arithmetic on `now`: the field failure
 * this prevents is a walk that waits for work, not a number that is hard to
 * compute. The wiring (who arms it, who asks) is pinned by
 * [WalkQuietWiringContractTest].
 */
class WalkQuietGateTest {

    private var now = 5_000_000L

    private val gate = WalkQuietGate(nowMs = { now })

    @Test
    fun `a press opens the window for its whole length`() {
        gate.noteMotion()

        assertEquals(WALK_QUIET_WINDOW_MS, gate.remainingMs())
        assertTrue(gate.isQuiet())

        now += WALK_QUIET_WINDOW_MS - 1
        assertTrue("the window is still open one ms before its end", gate.isQuiet())
        assertEquals(1L, gate.remainingMs())

        now += 1
        assertFalse("and closed at its end", gate.isQuiet())
        assertEquals(0L, gate.remainingMs())
    }

    @Test
    fun `a second press extends the window rather than overlapping it`() {
        gate.noteMotion()
        now += WALK_QUIET_WINDOW_MS / 2
        gate.noteMotion()

        // The second press restarts the window: a walk is one continuous stand
        // aside, not a series of windows that expire mid-walk.
        assertEquals(WALK_QUIET_WINDOW_MS, gate.remainingMs())

        now += WALK_QUIET_WINDOW_MS
        assertFalse(gate.isQuiet())
    }

    @Test
    fun `a still viewer asks for nothing`() {
        assertEquals(0L, gate.waitMs())
        gate.noteMotion()
        now += WALK_QUIET_WINDOW_MS
        assertEquals(0L, gate.waitMs())
    }

    @Test
    fun `one yield waits at most its cap`() {
        gate.noteMotion()
        assertEquals(WALK_QUIET_WINDOW_MS, gate.waitMs())

        // A pass that has more work asks again on its next item, so this is the
        // throttle's unit, never the whole walk.
        assertEquals(50L, gate.waitMs(capMs = 50L))
    }

    @Test
    fun `an expired window never reads as negative`() {
        // The window starts at 0 (nothing has been pressed) and has to read as
        // closed, not as a window that ends in 60 years - the sentinel version
        // of this underflowed and read as quietly forever.
        assertFalse(gate.isQuiet())
        assertEquals(0L, gate.remainingMs())

        gate.noteMotion()
        now += WALK_QUIET_WINDOW_MS * 10
        assertEquals(0L, gate.remainingMs())
        assertEquals(0L, gate.waitMs())
    }

    @Test(timeout = 5_000)
    fun `a yield waits for the window and returns when it ends`() = runBlocking {
        // A real clock and a short window: the rule is "wait until the viewer
        // stops", and the only way to see it is to let one end.
        val real = WalkQuietGate(
            nowMs = { System.nanoTime() / 1_000_000L },
            windowMs = 80L
        )
        real.noteMotion()
        val startedNs = System.nanoTime()
        real.awaitQuiet(maxWaitMs = 1_000L)
        val waitedMs = (System.nanoTime() - startedNs) / 1_000_000L

        assertTrue("the yield covered the window, waited ${waitedMs}ms", waitedMs >= 70L)
        assertTrue("and returned once it was over", waitedMs < 600L)
        assertFalse(real.isQuiet())
        assertEquals("one stand-aside, counted once", 1L, real.yieldCount)
        assertTrue("with the time it actually waited", real.totalWaitedMs >= 70L)
    }

    @Test(timeout = 5_000)
    fun `a yield is bounded, so a lost release cannot park a pass forever`() = runBlocking {
        val real = WalkQuietGate(
            nowMs = { System.nanoTime() / 1_000_000L },
            windowMs = 10_000L
        )
        real.noteMotion()
        val startedNs = System.nanoTime()
        real.awaitQuiet(maxWaitMs = 80L)
        val waitedMs = (System.nanoTime() - startedNs) / 1_000_000L

        assertTrue("capped at its own budget, waited ${waitedMs}ms", waitedMs < 1_000L)
        assertTrue("and it did stand aside", waitedMs >= 60L)
        assertTrue("the window itself is still open", real.isQuiet())
        assertEquals(1L, real.yieldCount)
    }

    @Test
    fun `a yield on a still viewer returns immediately`() = runBlocking {
        gate.awaitQuiet()
        assertEquals(0L, gate.yieldCount)
        assertEquals(0L, gate.totalWaitedMs)
    }

    @Test
    fun `the counters are what the paste prints`() {
        gate.noteYield(120L)
        gate.noteYield(80L)

        assertEquals(2L, gate.yieldCount)
        assertEquals(200L, gate.totalWaitedMs)
        assertEquals("walkQuiet: yields=2 waited=200ms", gate.line())
    }

    @Test
    fun `a fresh gate reports nothing`() {
        assertEquals("walkQuiet: yields=0 waited=0ms", gate.line())
        assertEquals(0L, gate.yieldCount)
        assertEquals(0L, gate.totalWaitedMs)
    }
}
