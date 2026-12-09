package com.kennyb1201.kbstream.data.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the guide's live-score poll may sleep (spec 2026-12-08: polling only
 * while visible).
 *
 * The loop slept a flat 30 seconds for as long as the grid was open, so a guide
 * left on a slate of finished games re-read every league forty times an hour
 * for a score that cannot move. The rule is pure so the two states the viewer
 * feels - a live score keeps moving, a final one stops being fetched - can be
 * pinned without a network or a clock.
 */
class LiveScorePollWindowTest {

    private val now = 1_700_000_000_000L
    private val beat = 30_000L

    private fun game(state: GameState, startsInMs: Long) = SportsGame(
        id = "g-${state.name}-$startsInMs",
        league = "basketball/nba",
        name = "Lakers at Celtics",
        dateMs = now + startsInMs,
        state = state,
        statusDetail = "",
        away = SportsTeam(
            abbreviation = "LAL",
            displayName = "Lakers",
            logoUrl = null,
            score = null,
            isHome = false,
            record = null
        ),
        home = SportsTeam(
            abbreviation = "BOS",
            displayName = "Celtics",
            logoUrl = null,
            score = null,
            isHome = true,
            record = null
        ),
        broadcastNames = emptyList()
    )

    @Test
    fun `a game in play keeps the normal beat`() {
        assertEquals(
            beat,
            LiveScorePollWindow.nextDelayMs(
                listOf(game(GameState.LIVE, -1_000L), game(GameState.FINAL, -7_200_000L)),
                now,
                beat
            )
        )
    }

    @Test
    fun `a slate of finals is not re-read every thirty seconds`() {
        val delay = LiveScorePollWindow.nextDelayMs(
            listOf(game(GameState.FINAL, -7_200_000L), game(GameState.FINAL, -3_600_000L)),
            now,
            beat
        )
        assertEquals(
            "no start to arm for, so the cap is the wait",
            LiveScorePollWindow.IDLE_RECHECK_MS,
            delay
        )
        assertTrue("and it is far less often than the beat", delay > beat * 10)
    }

    @Test
    fun `a start inside the arm window polls at the beat`() {
        assertEquals(
            "kickoff is four minutes away: already inside the five-minute arm",
            beat,
            LiveScorePollWindow.nextDelayMs(
                listOf(game(GameState.UPCOMING, 4 * 60_000L)),
                now,
                beat
            )
        )
    }

    @Test
    fun `a start a few minutes away waits until the arm, not the beat`() {
        val twelveMinutes = 12 * 60_000L
        val delay = LiveScorePollWindow.nextDelayMs(
            listOf(game(GameState.UPCOMING, twelveMinutes)),
            now,
            beat
        )
        assertEquals(
            "sleep until that start is inside the arm window, then poll",
            twelveMinutes - LiveScorePollWindow.KICKOFF_ARM_MS,
            delay
        )
        assertTrue("which is longer than the beat", delay > beat)
    }

    @Test
    fun `a start a day away still wakes for a change to the slate`() {
        val delay = LiveScorePollWindow.nextDelayMs(
            listOf(game(GameState.UPCOMING, 24 * 3_600_000L)),
            now,
            beat
        )
        assertEquals(
            "the cap, so a slate that changes underneath is noticed",
            LiveScorePollWindow.IDLE_RECHECK_MS,
            delay
        )
    }

    @Test
    fun `an empty slate is the cap, and a past start does not arm`() {
        assertEquals(
            LiveScorePollWindow.IDLE_RECHECK_MS,
            LiveScorePollWindow.nextDelayMs(emptyList(), now, beat)
        )
        assertEquals(
            "a start already behind us is not a start to wait for",
            LiveScorePollWindow.IDLE_RECHECK_MS,
            LiveScorePollWindow.nextDelayMs(listOf(game(GameState.UPCOMING, -60_000L)), now, beat)
        )
    }

    @Test
    fun `the wait never drops below the beat`() {
        assertEquals(
            beat,
            LiveScorePollWindow.nextDelayMs(
                listOf(game(GameState.UPCOMING, LiveScorePollWindow.KICKOFF_ARM_MS + 5_000L)),
                now,
                beat
            )
        )
    }
}
