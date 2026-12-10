package com.kennyb1201.kbstream.ui.sports

/**
 * How far one D-pad press scrolls the hub when there is nothing to focus in
 * that direction.
 *
 * The case it exists for: a D-pad press in a direction with nothing focusable in
 * it - focus is still up on the tab row, the list ends in a section heading, or
 * the body below the last row is simply empty - has to move the viewer rather
 * than do nothing. The press becomes a scroll instead, and this is its distance.
 *
 * It is NOT a workaround for unplayable cards: every game card is focusable and
 * clickable whatever the playlist holds (see GameCard, which opens the sheet
 * either way). The fallback is about a press that has nowhere to go, not about a
 * press that has nothing to play.
 *
 * Roughly the height of the last row on screen, because a row is the unit the
 * viewer is reading: scrolling by one puts the next row where the last one was.
 * The bounds matter as much as the size:
 *
 *  - never less than a quarter of the viewport, because the last visible item
 *    can be a section heading, and a press that scrolls 40dp of a 640dp list
 *    reads as a press that did nothing at all;
 *  - never more than the viewport, because a page larger than the screen skips
 *    content outright - a card that was never on screen to be focused.
 *
 * A non-positive viewport (before the first layout pass) has no step: the
 * caller has nothing to scroll yet.
 */
internal fun sportsScrollStep(rowHeight: Int, viewportHeight: Int): Int {
    if (viewportHeight <= 0) return 0
    val row = if (rowHeight > 0) rowHeight else viewportHeight
    return row.coerceIn(viewportHeight / 4, viewportHeight)
}

/**
 * Whether a selected league tab has to be scrolled into view (spec 2026-12-10).
 *
 * The hub put the selection on screen with an UNCONDITIONAL `scrollToItem(\n * selectedIndex)` on every selection change, and that is what made the league
 * chips feel wrong: a press on a chip in the middle of the strip slid that chip
 * to the row's left edge, so the neighbouring chips jumped under the D-pad and
 * the chip to the left disappeared for a press the viewer read as "choose this
 * one". The row had also just been scrolled by the focus system to show the
 * chip they pressed, so the two did a visible half-step against each other.
 *
 * A reveal is only a reveal when the tab is NOT already showing. [showing] is
 * the row's own laid-out indices, so the first composition - where nothing is
 * laid out yet and a restored selection deep in a long row has to exist before
 * it can be focused (audit C10) - still scrolls; every press on a tab the
 * viewer can already see does not.
 */
internal fun leagueTabNeedsReveal(index: Int, showing: Iterable<Int>): Boolean =
    index >= 0 && index !in showing
