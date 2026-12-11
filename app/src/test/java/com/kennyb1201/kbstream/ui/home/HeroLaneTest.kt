package com.kennyb1201.kbstream.ui.home

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The lane a hero resolve holds (2026-12-11, F1 of the 6880 report).
 *
 * The 6880 paste put the hero's own switch behind a 23 s Continue Watching walk
 * and a 15.5 s Upcoming leg. Nothing in the hero is slow by itself; what it loses
 * is the box while that bulk work runs. The gate is the whole rule, so it is
 * tested here without Android: pending is a depth, a wait is bounded, and a
 * resolve that never ends stops holding the lane.
 */
class HeroLaneTest {

    @Test
    fun `an idle lane is free`() {
        val gate = HeroLaneGate()
        assertFalse(gate.isPending())
        gate.begin()
        assertTrue("a resolve holds it", gate.isPending())
        gate.end()
        assertFalse("and releases it when it is done", gate.isPending())
    }

    @Test
    fun `two hosts share one lane, which frees only when both are done`() {
        val gate = HeroLaneGate()
        gate.begin()
        gate.begin()
        gate.end()
        assertTrue(
            "the TV hero and the panel can each hold a resolve; one ending is not both",
            gate.isPending()
        )
        gate.end()
        assertFalse(gate.isPending())
    }

    @Test
    fun `an extra end cannot wedge the lane below zero`() {
        val gate = HeroLaneGate()
        gate.end()
        gate.end()
        assertFalse(gate.isPending())
        gate.begin()
        assertTrue("the next resolve still holds it", gate.isPending())
        gate.end()
        assertFalse(gate.isPending())
    }

    @Test
    fun `a wedged resolve stops holding the lane after the stale window`() {
        var now = 0L
        val gate = HeroLaneGate(nowMs = { now }, staleMs = 100L)
        gate.begin()
        now = 50L
        assertTrue("inside the window it is a real resolve", gate.isPending())
        now = 150L
        assertFalse(
            "a job that never ends is that job's bug; the bulk passes must not be " +
                "its hostage",
            gate.isPending()
        )
        gate.end()
    }

    @Test
    fun `a pass stands aside until the hero clears, then carries on`() = runBlocking {
        val gate = HeroLaneGate(stepMs = 2L)
        gate.begin()
        launch {
            delay(40L)
            gate.end()
        }
        val startedAt = System.nanoTime()
        gate.awaitIdle(maxWaitMs = 2_000L)
        val waitedMs = (System.nanoTime() - startedAt) / 1_000_000L
        assertTrue("the pass waited for the hero: ${waitedMs}ms", waitedMs >= 25L)
        assertFalse("and the hero had cleared", gate.isPending())
    }

    @Test
    fun `the wait is bounded, so a stuck hero cannot park the build`() = runBlocking {
        val gate = HeroLaneGate(stepMs = 2L)
        gate.begin()
        val startedAt = System.nanoTime()
        gate.awaitIdle(maxWaitMs = 20L)
        val waitedMs = (System.nanoTime() - startedAt) / 1_000_000L
        assertTrue(
            "the pass proceeded after its own cap: ${waitedMs}ms",
            waitedMs >= 15L && waitedMs < 500L
        )
        assertTrue("the hero is still resolving", gate.isPending())
        gate.end()
    }
}
