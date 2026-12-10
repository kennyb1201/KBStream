package com.kennyb1201.kbstream.ui.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The distance one D-pad press scrolls the hub when there is nothing to focus.
 *
 * This is the rule behind "it won't scroll down into the games": a section of
 * cards the playlist cannot carry has no focus target in it, so the press has
 * to become a scroll instead. The distance is the part worth pinning - too
 * small and the press reads as broken, too large and a card is skipped that was
 * never on screen to be focused.
 */
class SportsScrollRulesTest {

    @Test
    fun `a press moves by the row it is reading`() {
        // The normal case: the last visible item is a row of cards.
        assertEquals(200, sportsScrollStep(rowHeight = 200, viewportHeight = 640))
    }

    @Test
    fun `a press never moves less than a quarter of the screen`() {
        // The last visible item can be a section heading, and 40dp of a 640dp
        // list is a press that looks like it did nothing at all.
        assertEquals(160, sportsScrollStep(rowHeight = 40, viewportHeight = 640))
    }

    @Test
    fun `a press never skips more than the screen holds`() {
        // A tournament card can be taller than the list; scrolling by it whole
        // would put its own middle past the viewport.
        assertEquals(640, sportsScrollStep(rowHeight = 1_200, viewportHeight = 640))
    }

    @Test
    fun `an unknown row height scrolls a screenful`() {
        // Before the first layout pass reports an item, the only honest step is
        // the viewport itself.
        assertEquals(640, sportsScrollStep(rowHeight = 0, viewportHeight = 640))
        assertEquals(640, sportsScrollStep(rowHeight = -5, viewportHeight = 640))
    }

    @Test
    fun `a viewport too small to measure has no step`() {
        assertEquals(0, sportsScrollStep(rowHeight = 200, viewportHeight = 0))
        assertEquals(0, sportsScrollStep(rowHeight = 200, viewportHeight = -10))
    }

    // ── the league tab row's reveal (spec 2026-12-10) ──────────────────────

    @Test
    fun `a tab the row is already showing is not scrolled to`() {
        // The reported feel: pressing OK on a chip slid that chip to the row's
        // left edge, so the chips either side jumped under the ring.
        assertFalse(leagueTabNeedsReveal(2, listOf(0, 1, 2, 3, 4)))
        assertFalse(leagueTabNeedsReveal(0, listOf(0, 1, 2)))
    }

    @Test
    fun `a tab outside the viewport is revealed`() {
        assertTrue(leagueTabNeedsReveal(7, listOf(0, 1, 2, 3)))
        // Before the first layout pass nothing is showing, which is the case a
        // restored selection deep in the row depends on.
        assertTrue(leagueTabNeedsReveal(12, emptyList()))
    }

    @Test
    fun `no selection has nothing to reveal`() {
        assertFalse(leagueTabNeedsReveal(-1, emptyList()))
        assertFalse(leagueTabNeedsReveal(-1, listOf(0, 1)))
    }

    @Test
    fun `the bounds hold at every viewport the rule can see`() {
        // coerceIn throws if its range is inverted, so the quarter-floor and the
        // viewport-ceiling have to stay ordered for every input - including the
        // single-pixel viewport a collapsing layout reports.
        for (viewport in 1..2_000) {
            for (row in listOf(-1, 0, 1, 40, viewport / 2, viewport, viewport + 500)) {
                val step = sportsScrollStep(rowHeight = row, viewportHeight = viewport)
                assertTrue(
                    "step $step out of bounds for row=$row viewport=$viewport",
                    step in 1..viewport
                )
            }
        }
    }
}
