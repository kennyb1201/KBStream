package com.kennyb1201.kbstream.data.tmdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The season cache's two new rules (spec 2026-12-08, F3).
 *
 * The paste this answers: `calls-tmdb-legs: season=5645` of 6,005 TMDB calls in
 * one session, with `seasonSrc=mem:10881 disk:1957 net:5150`. Two of those 5,150
 * network calls had nothing to learn:
 *
 *  - a season that has finished airing cannot change, so its cached list is
 *    served past the 12h TTL instead of being re-asked;
 *  - a season that just answered nothing, or just failed, is not asked again
 *    inside the short negative window - that is one build re-asking for the
 *    season another leg had already found empty.
 *
 * Both rules are pure so they can be pinned without a repository, a network or
 * a clock.
 */
class SeasonCacheRulesTest {

    private fun episode(number: Int, airDate: String?) = ResolvedEpisode(
        streamId = "tt1:$number:1",
        episodeNumber = number,
        name = "Episode $number",
        overview = null,
        thumbnail = null,
        runtimeMinutes = 24,
        airDate = airDate,
        voteAverage = 7.0
    )

    /** 2026-12-08, midday UTC. */
    private val today = 1_797_000_000_000L

    @Test
    fun `a season that has finished airing cannot change`() {
        assertTrue(
            "every episode aired before today",
            seasonFullyAired(
                listOf(episode(1, "2026-12-01"), episode(2, "2026-12-08")),
                today
            )
        )
        assertFalse(
            "one episode still to come is a season that can change",
            seasonFullyAired(
                listOf(episode(1, "2026-12-01"), episode(2, "2026-12-15")),
                today
            )
        )
        assertFalse(
            "an episode with no date cannot be vouched for, so the TTL stays",
            seasonFullyAired(listOf(episode(1, null)), today)
        )
        assertFalse("an empty list is not a finished season", seasonFullyAired(emptyList(), today))
        assertFalse("nor is a missing one", seasonFullyAired(null, today))
    }

    @Test
    fun `a failed season is held only for the short window`() {
        assertFalse("no entry is not a held one", seasonNegativeStillHeld(0L, today))
        assertTrue(
            "just now",
            seasonNegativeStillHeld(today - 1_000L, today)
        )
        assertTrue(
            "and up to the window",
            seasonNegativeStillHeld(today - (SEASON_NEGATIVE_TTL_MS - 1L), today)
        )
        assertFalse(
            "past it, the lookup is allowed again - an episode may have landed",
            seasonNegativeStillHeld(today - SEASON_NEGATIVE_TTL_MS, today)
        )
        assertEquals(
            "the window is short by design, not a TTL in disguise",
            90_000L,
            SEASON_NEGATIVE_TTL_MS
        )
    }
}
