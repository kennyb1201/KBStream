package com.kennyb1201.kbstream.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeroSpeculationCadenceTest {

    @Test
    fun `settled steps derive a cadence that beats the next step`() {
        val cadence = HeroSpeculationCadence()
        cadence.onFocus(1_000L)
        val decision = cadence.onFocus(1_120L) // 120ms settled step
        assertFalse(decision.continuousGlide)
        assertEquals(120L, decision.stepIntervalMs)
        assertTrue(
            "cadence must start before the next settled step",
            decision.cadenceMs in 1 until decision.stepIntervalMs
        )
        assertTrue(decision.cadenceMs <= 32L)
        assertFalse(cadence.shouldCountSkippedWalk())
    }

    @Test
    fun `continuous glide is the only phase that counts skipped walks`() {
        val cadence = HeroSpeculationCadence()
        cadence.onFocus(0L)
        val glide = cadence.onFocus(30L)
        assertTrue(glide.continuousGlide)
        assertTrue(cadence.shouldCountSkippedWalk())
        assertTrue(glide.cadenceMs >= 60L)
    }

    @Test
    fun `settled step walk lookahead hits a majority fixture`() {
        val cadence = HeroSpeculationCadence()
        var hits = 0
        var misses = 0
        var skippedWalk = 0
        var now = 0L
        cadence.onFocus(now)
        repeat(10) {
            now += 120L
            val decision = cadence.onFocus(now)
            // Speculation starts at the cadence and the decode finishes inside
            // the step when the cadence beats the step interval.
            val warmAt = now + decision.cadenceMs
            val nextStepAt = now + 120L
            if (warmAt < nextStepAt) hits += 1 else misses += 1
        }
        assertEquals(10, hits)
        assertEquals(0, misses)
        assertEquals(0, skippedWalk)
        assertTrue("settled lookahead must hit more than it misses", hits > misses)
    }

    @Test
    fun `continuous glide fixture counts skipped walks only in the glide`() {
        val cadence = HeroSpeculationCadence()
        var skippedWalk = 0
        var now = 0L
        cadence.onFocus(now)
        repeat(8) {
            now += 30L
            val decision = cadence.onFocus(now)
            // The next glide step arrives before the glide cadence fires, so
            // the pending warm is cancelled and counted as a skipped walk.
            if (decision.cadenceMs > 30L) skippedWalk += 1
        }
        assertTrue(skippedWalk > 0)
        assertTrue(cadence.isContinuousGlide())
        assertTrue(cadence.shouldCountSkippedWalk())
        // Return to a settled walk: cancels no longer count as skipped.
        now += 140L
        val settled = cadence.onFocus(now)
        assertFalse(settled.continuousGlide)
        assertFalse(cadence.shouldCountSkippedWalk())
    }
}
