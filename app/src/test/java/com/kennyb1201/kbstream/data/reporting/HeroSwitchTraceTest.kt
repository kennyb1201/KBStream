package com.kennyb1201.kbstream.data.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The hero switch's arithmetic (2026-12-10, spec F1).
 *
 * The line exists to judge one promise - "the hero switches as soon as it can" -
 * against two budgets: a warm hit under 250 ms p50, a cold decode under 700 ms.
 * Both are read off these samples, so the pairing (one settle, one draw, one
 * clock) is pinned here.
 */
class HeroSwitchTraceTest {

    private fun ms(n: Long) = n * 1_000_000L

    @Test
    fun `no switch means no lines`() {
        HeroSwitchTrace.reset()
        assertTrue(HeroSwitchTrace.lines().isEmpty())
    }

    @Test
    fun `a warm hit is a cached sample`() {
        HeroSwitchTrace.reset()
        HeroSwitchTrace.settled("tt1:movie", ms(1_000))
        HeroSwitchTrace.drawn("tt1:movie", memoryCached = true, nowNs = ms(1_180))
        assertEquals(
            listOf("hero.switch n=1 cached=1 p50=180ms p95=180ms max=180ms missed=0"),
            HeroSwitchTrace.lines()
        )
    }

    @Test
    fun `a cold decode is its own lane`() {
        HeroSwitchTrace.reset()
        HeroSwitchTrace.settled("tt2:movie", ms(2_000))
        HeroSwitchTrace.drawn("tt2:movie", memoryCached = false, nowNs = ms(2_520))
        assertEquals(
            listOf("hero.switch uncached n=1 p50=520ms p95=520ms max=520ms"),
            HeroSwitchTrace.lines()
        )
    }

    @Test
    fun `both lanes print, cached first`() {
        HeroSwitchTrace.reset()
        HeroSwitchTrace.settled("a:movie", ms(1_000))
        HeroSwitchTrace.drawn("a:movie", true, ms(1_100))
        HeroSwitchTrace.settled("b:movie", ms(2_000))
        HeroSwitchTrace.drawn("b:movie", false, ms(2_600))
        val lines = HeroSwitchTrace.lines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith("hero.switch n=1 cached=1"))
        assertTrue(lines[1].startsWith("hero.switch uncached n=1"))
    }

    @Test
    fun `a draw for another title is not this switch`() {
        HeroSwitchTrace.reset()
        HeroSwitchTrace.settled("a:movie", ms(1_000))
        // The old title's art still on screen, or a draw that belongs to a
        // resolve the viewer has already left.
        HeroSwitchTrace.drawn("z:movie", true, ms(1_050))
        assertTrue(HeroSwitchTrace.lines().isEmpty())
        // ...and the pending settle is still the one that will be measured.
        HeroSwitchTrace.drawn("a:movie", true, ms(1_200))
        assertEquals(
            listOf("hero.switch n=1 cached=1 p50=200ms p95=200ms max=200ms missed=0"),
            HeroSwitchTrace.lines()
        )
    }

    @Test
    fun `an abandoned settle is counted, not charged to the next`() {
        HeroSwitchTrace.reset()
        // Focus stopped on a title whose art never landed.
        HeroSwitchTrace.settled("a:movie", ms(1_000))
        HeroSwitchTrace.settled("b:movie", ms(5_000))
        HeroSwitchTrace.drawn("b:movie", true, ms(5_120))
        assertEquals(
            listOf("hero.switch n=1 cached=1 p50=120ms p95=120ms max=120ms missed=1"),
            HeroSwitchTrace.lines()
        )
    }

    @Test
    fun `an impossible delta is dropped`() {
        HeroSwitchTrace.reset()
        HeroSwitchTrace.settled("a:movie", ms(1_000))
        HeroSwitchTrace.drawn("a:movie", true, ms(900))
        assertTrue(HeroSwitchTrace.lines().isEmpty())
        HeroSwitchTrace.settled("b:movie", ms(1_000))
        HeroSwitchTrace.drawn("b:movie", true, ms(40_000))
        assertTrue(HeroSwitchTrace.lines().isEmpty())
    }

    @Test
    fun `percentiles over the cached lane`() {
        HeroSwitchTrace.reset()
        for (i in 1..20) {
            HeroSwitchTrace.settled("t$i:movie", ms(1_000))
            HeroSwitchTrace.drawn("t$i:movie", true, ms(1_000L + i * 10))
        }
        // 10..200ms: p50 at the 10th value (100), p95 at the 19th (190).
        assertEquals(
            listOf("hero.switch n=20 cached=20 p50=100ms p95=190ms max=200ms missed=0"),
            HeroSwitchTrace.lines()
        )
    }

    // ── the stage split (2026-12-11, F1 of the 6880 report) ───────────────

    @Test
    fun `a switch names the stage that owned it`() {
        HeroSwitchTrace.reset()
        HeroSwitchTrace.settled("a:movie", ms(1_000))
        // URL published 300 ms in, bitmap ready 480 ms in, painted 40 ms later.
        HeroSwitchTrace.ready("a:movie", ms(1_480))
        HeroSwitchTrace.resolved("a:movie", ms(1_300))
        HeroSwitchTrace.drawn("a:movie", true, ms(1_520))
        val line = HeroSwitchTrace.lines().single()
        assertTrue(
            "resolve is settle -> URL published: $line",
            line.contains("resolveP50=300ms")
        )
        assertTrue(
            "ready is settle -> bitmap in the draw's memory entry: $line",
            line.contains("readyP50=480ms")
        )
        assertTrue(
            "draw is ready -> painted, so the three stages are attributable: $line",
            line.contains("drawP50=40ms")
        )
        assertTrue("and the total is still the number that was there: $line", line.contains("p50=520ms"))
    }

    @Test
    fun `a stage with no sample prints no field, so older lines stay comparable`() {
        HeroSwitchTrace.reset()
        HeroSwitchTrace.settled("a:movie", ms(1_000))
        HeroSwitchTrace.drawn("a:movie", true, ms(1_100))
        assertEquals(
            listOf("hero.switch n=1 cached=1 p50=100ms p95=100ms max=100ms missed=0"),
            HeroSwitchTrace.lines()
        )
    }

    @Test
    fun `a stage for another title is not this switch`() {
        HeroSwitchTrace.reset()
        HeroSwitchTrace.settled("a:movie", ms(1_000))
        HeroSwitchTrace.resolved("z:movie", ms(1_200))
        HeroSwitchTrace.ready("z:movie", ms(1_300))
        HeroSwitchTrace.drawn("a:movie", true, ms(1_100))
        assertEquals(
            listOf("hero.switch n=1 cached=1 p50=100ms p95=100ms max=100ms missed=0"),
            HeroSwitchTrace.lines()
        )
    }

    @Test
    fun `the ring keeps the newest samples`() {
        HeroSwitchTrace.reset()
        repeat(40) {
            HeroSwitchTrace.settled("t:movie", ms(1_000))
            HeroSwitchTrace.drawn("t:movie", true, ms(1_050))
        }
        assertTrue(HeroSwitchTrace.lines().single().startsWith("hero.switch n=32 cached=32"))
    }
}
