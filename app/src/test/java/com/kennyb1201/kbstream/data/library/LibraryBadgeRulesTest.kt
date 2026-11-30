package com.kennyb1201.kbstream.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The BingeCat Library badge's aired-run verdict (spec 2026-11-29, audit G9 F2).
 *
 * Before it, BingeCat was title-level presence: a series with ANY remote history
 * entry took the checkmark, so a half-watched show and a finished one looked the
 * same while the same show on Simkl/Trakt showed the eye. The rule here is the
 * caught-up rails' own
 * ([com.kennyb1201.kbstream.data.watched.LocalSeriesProgress.isCaughtUp]) with
 * one addition - a third answer - because "cannot tell" and "not finished" must
 * not be confused: guessing an eye would take a badge away from a title the
 * viewer did finish.
 */
class LibraryBadgeRulesTest {

    private fun completeRun(vararg counts: Pair<Int, Int>) =
        counts.flatMap { (season, episodes) -> (1..episodes).map { season to it } }.toSet()

    @Test
    fun `a series watched through the last aired episode is covered`() {
        assertEquals(
            true,
            bingeCatAiredRunCoverage(
                watchedEpisodes = completeRun(1 to 8, 2 to 10),
                seasonEpisodeCounts = mapOf(1 to 8, 2 to 10),
                lastAiredSeason = 2,
                lastAiredEpisode = 10,
                lastAiredIsAired = true
            )
        )
    }

    @Test
    fun `a backlog is not covered, so the series takes the eye`() {
        assertEquals(
            false,
            bingeCatAiredRunCoverage(
                watchedEpisodes = completeRun(1 to 8, 2 to 9),
                seasonEpisodeCounts = mapOf(1 to 8, 2 to 10),
                lastAiredSeason = 2,
                lastAiredEpisode = 10,
                lastAiredIsAired = true
            )
        )
    }

    @Test
    fun `an airing season only has to be watched up to its aired frontier`() {
        // TMDB declares 16 episodes for the running season; three have aired.
        // Judging the declared count would leave every airing show on the eye.
        assertEquals(
            true,
            bingeCatAiredRunCoverage(
                watchedEpisodes = completeRun(1 to 8, 2 to 3),
                seasonEpisodeCounts = mapOf(1 to 8, 2 to 16),
                lastAiredSeason = 2,
                lastAiredEpisode = 3,
                lastAiredIsAired = true
            )
        )
    }

    @Test
    fun `specials neither help nor hurt`() {
        // Season 0 is not part of an absolute episode count, and the rule counts
        // from season 1: a special in the watched set changes nothing either way.
        assertEquals(
            true,
            bingeCatAiredRunCoverage(
                watchedEpisodes = completeRun(1 to 8) + (0 to 1),
                seasonEpisodeCounts = mapOf(0 to 2, 1 to 8),
                lastAiredSeason = 1,
                lastAiredEpisode = 8,
                lastAiredIsAired = true
            )
        )
    }

    @Test
    fun `no evidence answers cannot tell, never the eye`() {
        assertNull(
            "no BingeCat pairs for this title: the snapshot keys shows IMDb-first, " +
                "so a row carrying only the other id form resolves nothing",
            bingeCatAiredRunCoverage(
                watchedEpisodes = emptySet(),
                seasonEpisodeCounts = mapOf(1 to 8),
                lastAiredSeason = 1,
                lastAiredEpisode = 8,
                lastAiredIsAired = true
            )
        )
        assertNull(
            "no TMDB frontier",
            bingeCatAiredRunCoverage(
                watchedEpisodes = setOf(1 to 1),
                seasonEpisodeCounts = mapOf(1 to 8),
                lastAiredSeason = null,
                lastAiredEpisode = null,
                lastAiredIsAired = true
            )
        )
        assertNull(
            "no season counts at all",
            bingeCatAiredRunCoverage(
                watchedEpisodes = setOf(1 to 1),
                seasonEpisodeCounts = emptyMap(),
                lastAiredSeason = 1,
                lastAiredEpisode = 1,
                lastAiredIsAired = true
            )
        )
        assertNull(
            "a premiere still in the future is not an aired run",
            bingeCatAiredRunCoverage(
                watchedEpisodes = setOf(1 to 1),
                seasonEpisodeCounts = mapOf(1 to 8),
                lastAiredSeason = 1,
                lastAiredEpisode = 8,
                lastAiredIsAired = false
            )
        )
    }

    @Test
    fun `a finished season with no declared count cannot be proved complete`() {
        // The walk would answer `false` for "cannot count", and `false` here
        // means "take the eye" - a badge claimed on missing data. So an unknown
        // count for an earlier season is no verdict, and the checkmark stands.
        assertNull(
            bingeCatAiredRunCoverage(
                watchedEpisodes = completeRun(1 to 8, 2 to 3),
                seasonEpisodeCounts = mapOf(2 to 3),
                lastAiredSeason = 2,
                lastAiredEpisode = 3,
                lastAiredIsAired = true
            )
        )
    }

    @Test
    fun `a title only the walked timeline proves is watched and covered`() {
        // The shape Library uses for a play older than the one-page hint: the
        // title is not in `watched`, but its pairs are in the walked snapshot.
        val pairs = setOf(1 to 1, 1 to 2)

        assertEquals(
            true,
            bingeCatAiredRunCoverage(
                watchedEpisodes = pairs,
                seasonEpisodeCounts = mapOf(1 to 2),
                lastAiredSeason = 1,
                lastAiredEpisode = 2,
                lastAiredIsAired = true
            )
        )
    }
}
