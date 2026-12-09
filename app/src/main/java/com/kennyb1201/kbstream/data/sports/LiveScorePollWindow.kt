package com.kennyb1201.kbstream.data.sports

/**
 * How long the guide's live-score poll may sleep before its next pass (spec
 * 2026-12-08: polling only while visible).
 *
 * The loop used to sleep a flat 30 seconds for as long as the grid was open, so
 * a guide left up on a slate of finished games - or on a slate that does not
 * start for hours - re-read every league forty times an hour for a score that
 * could not move. Nothing about that is a freshness win: a score that is final
 * stays final, and a game that has not started has nothing to draw.
 *
 * So the wait is computed from the slate the last pass returned:
 *
 *  - something is in play: the normal beat, because that is the only state where
 *    a score does move between two ticks;
 *  - nothing in play, and a start inside [KICKOFF_ARM_MS]: the normal beat, so
 *    the grid catches the kickoff the same way the Sports Hub's arm does;
 *  - nothing in play and no start near: sleep until that start is inside the arm
 *    window, capped at [IDLE_RECHECK_MS] so a slate that changes underneath (a
 *    game added, a feed corrected) is still noticed;
 *  - no start at all: the same cap.
 *
 * A failed pass never reaches this: [LiveScoreFeed] keeps its beat when the
 * fetch answered nothing, because "the network is down" must not become "sleep
 * for fifteen minutes".
 */
internal object LiveScorePollWindow {

    /**
     * How far ahead of a start the poll must already be awake. The same five
     * minutes the Sports Hub arms its own tick with (see SportsLivePollRules):
     * a handful of beats before the first snap, which is the point at which the
     * card should flip from UPCOMING to LIVE on its own.
     */
    const val KICKOFF_ARM_MS = 5 * 60_000L

    /**
     * The longest the poll will sleep with nothing in play. A slate is a
     * snapshot of today's board, and a long sleep must not outlast a change to
     * it that nobody could have predicted.
     */
    const val IDLE_RECHECK_MS = 15 * 60_000L

    /**
     * The wait before the next pass, in millis.
     *
     * [games] is the whole slate the last pass answered with (upcoming, live and
     * final), not the live-only list the grid draws: the arm needs the starts
     * that have not happened yet.
     */
    fun nextDelayMs(
        games: List<SportsGame>,
        nowMs: Long,
        intervalMs: Long
    ): Long {
        if (games.any { it.state == GameState.LIVE }) return intervalMs
        val nextStart = games
            .filter { it.state == GameState.UPCOMING && it.dateMs > nowMs }
            .minOfOrNull { it.dateMs }
            ?: return IDLE_RECHECK_MS
        val untilArm = nextStart - KICKOFF_ARM_MS - nowMs
        if (untilArm <= 0L) return intervalMs
        return untilArm.coerceIn(intervalMs, IDLE_RECHECK_MS)
    }
}
