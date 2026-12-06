package com.kennyb1201.kbstream.ui.player

/**
 * The quick-seek ladder behind repeated LEFT/RIGHT presses (2026-12-06, after
 * Kodi's skip steps).
 *
 * One press seeks one short step, and every further press inside
 * [BURST_WINDOW_MS] of the previous one climbs the ladder, ending at a
 * ten-minute jump. The first press stays the short step the viewer already had:
 * a single tap means "a little", and only a run of presses means "get me
 * somewhere". A press after a pause starts over, so landing somewhere never
 * leaves the next tap carrying the last burst's distance.
 *
 * Presses in both directions share one ladder, because the viewer is repeating
 * one gesture - walk to the spot, overshoot, walk back - not running two
 * independent ladders.
 *
 * Pure, so the rule is unit-tested on a plain JVM: the players pass a monotonic
 * clock reading in and act on the step that comes back (see
 * [SeekStepLadderTest]).
 */
internal object SeekStepLadder {

    /** The burst's steps, in press order: 10 s, 30 s, 1 min, 3 min, 10 min. */
    val STEPS_MS = longArrayOf(10_000L, 30_000L, 60_000L, 180_000L, 600_000L)

    /**
     * How long after a press the next one still counts as part of the same
     * burst. Long enough to press twice slowly, short enough that two separate
     * one-off nudges do not chain into a minute jump.
     */
    const val BURST_WINDOW_MS = 1_200L

    /** Where a burst stands: the step it last used, and when it was pressed. */
    data class State(val index: Int, val atMs: Long)

    /**
     * The step for a press at [nowMs], given the previous press of this burst.
     *
     * A missing previous press, a press after the window, and a clock that went
     * backwards all start a new burst at the short step; only a press inside the
     * window climbs, and the ladder stops at its last step rather than wrapping.
     */
    fun next(previous: State?, nowMs: Long): State {
        val index = when {
            previous == null -> 0
            nowMs < previous.atMs -> 0
            nowMs - previous.atMs > BURST_WINDOW_MS -> 0
            else -> (previous.index + 1).coerceAtMost(STEPS_MS.lastIndex)
        }
        return State(index, nowMs)
    }

    /** The distance one press moves, in milliseconds (always positive). */
    fun stepMs(state: State): Long = STEPS_MS[state.index]
}
