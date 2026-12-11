package com.kennyb1201.kbstream.data.reporting

import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The `heroLane:` line (spec 2026-12-11, F2).
 *
 * The 6898 paste could only say `missed=33` beside `n=9` switches: the lane
 * existed but four call sites ever asked it, and none of them was named. This
 * pins the line that makes the fix checkable - which pass stood aside, for how
 * long, and which gave up and went anyway.
 */
class HeroLaneWorkTraceTest {

    @Before
    fun setUp() = HeroLaneWorkTrace.reset()

    @After
    fun tearDown() = HeroLaneWorkTrace.reset()

    @Test
    fun `nothing asked means no line at all`() {
        assertNull(
            "a paste must not read a zeroed line as a lane nobody used",
            HeroLaneWorkTrace.line()
        )
    }

    @Test
    fun `a wait names the pass and the time it spent`() {
        HeroLaneWorkTrace.noteWait("reconcile", 240L)
        HeroLaneWorkTrace.noteWait("rail-tiles", 0L)

        val line = HeroLaneWorkTrace.line()!!
        assertTrue("the line names itself: $line", line.startsWith("heroLane "))
        assertTrue("the total it stood aside: $line", line.contains("waitedMs=240"))
        assertTrue("two asks: $line", line.contains("waits=2"))
        assertTrue(
            "and each pass by name, with its own wait: $line",
            line.contains("reconcile:1/240ms") && line.contains("rail-tiles:1/0ms")
        )
    }

    @Test
    fun `a pass that gave up says so, apart from one that waited`() {
        HeroLaneWorkTrace.noteWait("catalog-refine", 1_800L)
        HeroLaneWorkTrace.noteBypass("catalog-refine")

        val line = HeroLaneWorkTrace.line()!!
        assertTrue(
            "the bypassed set is its own field: $line",
            line.contains("bypassed=catalog-refine")
        )
    }

    @Test
    fun `the repeat ask adds up instead of replacing`() {
        HeroLaneWorkTrace.noteWait("reconcile", 10L)
        HeroLaneWorkTrace.noteWait("reconcile", 30L)

        val line = HeroLaneWorkTrace.line()!!
        assertTrue("two waits: $line", line.contains("waits=2"))
        assertTrue("and both waits counted: $line", line.contains("reconcile:2/40ms"))
    }
}
