package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The grid's axis move, as a reveal.
 *
 * Field 2026-12-07 (TCL Smart TV, 0.9.689): "scrolling through the guide cells
 * is still a little wonky". The paste shows the shape of it - one leftward walk
 * logs five `grid handoff cell-left` lines and, around them, five
 * `grid focus-reclaim ... home=cell direct=true` signals, two of them on the SAME
 * cell with no press between. The reclaim was covering a focus loss per press,
 * not a lost press.
 *
 * The cause is one line of geometry: a cell handoff put the target cell's left
 * edge flush with the viewport's left edge, every time, whether or not the cell
 * was already on screen. At 8dp a minute (the scale at the time) a half-hour cell
 * was 240dp and an hour 480dp, so a single D-pad step slid the whole 6-hour
 * schedule a quarter to half
 * a screen under a viewer who asked for one programme sideways. The scroll's
 * animation is also what disposes cells under the focus, which is what the header
 * then takes and the reclaim hands back.
 *
 * The rule is a reveal: move only when the cell is outside the window, and then
 * by the least amount that brings it in. Null - the common answer - means the
 * axis does not move at all.
 *
 * The rule is pure, so these are behaviour tests; the wiring is pinned from the
 * source at the end, because the grid itself is Compose and this module has no
 * test harness for it.
 */
class GuideGridRevealScrollTest {

    @Test
    fun `a cell already on screen does not move the axis`() {
        assertNull(
            "the whole point: a step between two visible cells is a D-pad move, " +
                "not a scroll of the entire guide",
            revealScrollTargetPx(
                cellStartPx = 400,
                cellEndPx = 640,
                scrollPx = 300,
                viewportPx = 960,
                maxScrollPx = 5_000
            )
        )
        assertNull(
            "and a cell that exactly fills the window, already aligned, is the same case",
            revealScrollTargetPx(
                cellStartPx = 300,
                cellEndPx = 1_260,
                scrollPx = 300,
                viewportPx = 960,
                maxScrollPx = 5_000
            )
        )
    }

    @Test
    fun `a cell off the left comes in by its start`() {
        assertEquals(
            "the leftward step: the earlier cell's beginning is what was being " +
                "walked towards, so it lands at the window's edge",
            200,
            revealScrollTargetPx(
                cellStartPx = 200,
                cellEndPx = 440,
                scrollPx = 300,
                viewportPx = 960,
                maxScrollPx = 5_000
            )
        )
    }

    @Test
    fun `a cell off the right comes in by its end, which is as little as it can move`() {
        assertEquals(
            "revealing the far end, not anchoring the near one: 1440 is the cell's " +
                "end, so 480 puts that end at the window's right edge",
            480,
            revealScrollTargetPx(
                cellStartPx = 1_200,
                cellEndPx = 1_440,
                scrollPx = 300,
                viewportPx = 960,
                maxScrollPx = 5_000
            )
        )
    }

    @Test
    fun `a cell wider than the window shows its start`() {
        assertEquals(
            "no offset can show all of a two-hour programme in a 500px window; " +
                "its start is the part that says what it is",
            100,
            revealScrollTargetPx(
                cellStartPx = 100,
                cellEndPx = 1_060,
                scrollPx = 900,
                viewportPx = 500,
                maxScrollPx = 5_000
            )
        )
    }

    @Test
    fun `a reveal stops at the axis end, and one clamped onto the offset is no move`() {
        assertEquals(
            "the window ends at 1_000, so the reveal it wanted (1_040) is 1_000",
            1_000,
            revealScrollTargetPx(
                cellStartPx = 1_200,
                cellEndPx = 1_440,
                scrollPx = 900,
                viewportPx = 400,
                maxScrollPx = 1_000
            )
        )
        assertNull(
            "and once the axis is already there the clamp is not a reason to animate",
            revealScrollTargetPx(
                cellStartPx = 1_200,
                cellEndPx = 1_440,
                scrollPx = 1_000,
                viewportPx = 400,
                maxScrollPx = 1_000
            )
        )
    }

    @Test
    fun `an unmeasured axis is never moved`() {
        assertNull(
            "viewportSize is 0 until the guide has laid out, and a scroll to a " +
                "guess is a scroll to zero under the viewer",
            revealScrollTargetPx(
                cellStartPx = 400,
                cellEndPx = 640,
                scrollPx = 0,
                viewportPx = 0,
                maxScrollPx = 0
            )
        )
    }

    @Test
    fun `the handoff asks the rule instead of anchoring the cell`() {
        val grid = read("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
        val move = grid
            .substringAfter("suspend fun scrollTimeTo(")
            .substringBefore("// F3e: the per-cell requester map")
        assertTrue(
            "the axis offset comes from the reveal rule, fed with the axis' own " +
                "window - that is what makes it a reveal rather than an anchor",
            move.contains("revealScrollTargetPx(") &&
                move.contains("scrollPx = timeScroll.value") &&
                move.contains("viewportPx = timeScroll.viewportSize") &&
                move.contains("maxScrollPx = timeScroll.maxValue")
        )
        assertTrue(
            "and no move means no scroll at all",
            move.contains(") ?: return")
        )
        assertFalse(
            "the left-edge anchor is what the field felt; it must not be back",
            move.contains("offsetPx.coerceIn(0, timeScroll.maxValue)")
        )
    }

    private fun read(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
