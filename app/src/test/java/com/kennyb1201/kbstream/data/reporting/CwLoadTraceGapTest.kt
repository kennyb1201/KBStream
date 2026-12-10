package com.kennyb1201.kbstream.data.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The mark that names a stall inside one Continue Watching load (audit
 * 2026-12-10).
 *
 * The 0.9.753 paste published the rail at `t=+45s` and again at `t=+75s`, and
 * nothing on those lines said where the first 45 seconds went - the answer was a
 * subtraction between two lines the reader has to pair up, and the paint arrives
 * from the composition while the publishes arrive from the ViewModel, so the
 * pair is not always the adjacent pair.
 *
 * Each test uses its own build id: the object keeps the previous line's build
 * and offset across calls, which is exactly what the mark is made from.
 */
class CwLoadTraceGapTest {

    private fun notesOf(buildId: Long): List<String> =
        CwLoadTrace.lines().filter { it.startsWith("build=$buildId ") }

    @Test
    fun `a long span inside one build is named on the line that follows it`() {
        val build = 9_000_001L
        CwLoadTrace.note(build, 1_200L, "seed profile=abc rows=41")
        CwLoadTrace.note(build, 46_200L, "publish cards=106 art=98")

        val lines = notesOf(build)
        assertEquals(2, lines.size)
        assertEquals("build=$build t=+1200ms seed profile=abc rows=41", lines[0])
        assertEquals(
            "build=$build t=+46200ms publish cards=106 art=98 (gap +45000ms)",
            lines[1]
        )
    }

    @Test
    fun `a normal hand-off carries no mark`() {
        val build = 9_000_002L
        CwLoadTrace.note(build, 0L, "seed profile=abc rows=41")
        CwLoadTrace.note(build, 4_999L, "walk cached cards=12")
        CwLoadTrace.note(build, 6_000L, "publish cards=53 art=53")

        assertTrue("a sub-threshold span is not a stall: ${notesOf(build)}", notesOf(build).none {
            it.contains("gap ")
        })
    }

    @Test
    fun `the first line of a build carries no mark, however long the wait`() {
        val build = 9_000_003L
        // A quiet minute before this build's first line: the wait belongs to
        // whatever ran before the load, not to the load.
        CwLoadTrace.note(build, 3_600_000L, "seed profile=abc rows=41")

        assertTrue(notesOf(build).single().endsWith("seed profile=abc rows=41"))
    }

    @Test
    fun `a clock that went backwards carries no mark`() {
        val build = 9_000_004L
        // The rail reports from the composition and the ViewModel from its own
        // coroutine: a line can land after one whose offset is larger.
        CwLoadTrace.note(build, 30_000L, "firstPaint cards=41 art=41")
        CwLoadTrace.note(build, 1_000L, "publish cards=53 art=53")

        assertTrue(
            "an out-of-order line is not a 29s stall: ${notesOf(build)}",
            notesOf(build).none { it.contains("gap ") }
        )
    }

    @Test
    fun `the mark rides the line, it does not add one`() {
        val build = 9_000_005L
        CwLoadTrace.note(build, 0L, "seed profile=abc rows=41")
        CwLoadTrace.note(build, 10_000L, "publish cards=106 art=98")
        CwLoadTrace.note(build, 20_000L, "firstPaint cards=106 art=106")

        // The window is 24 lines and it is what carries the publish lines: a
        // separate gap line would evict one of them on a long load.
        assertEquals(3, notesOf(build).size)
        assertTrue(notesOf(build)[1].contains("(gap +10000ms)"))
    }
}
