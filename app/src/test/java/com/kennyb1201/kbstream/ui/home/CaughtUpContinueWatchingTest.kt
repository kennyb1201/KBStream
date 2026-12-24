package com.kennyb1201.kbstream.ui.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A show with nothing left to watch gets no Continue Watching card.
 *
 * Reported bug: a completely finished show still sat on the rail as "Next up",
 * and an episode watched the day before came back as the show's next episode -
 * while the detail page said "caught up". The series resolver's fall-through
 * returned the position it had STARTED from (the last watched episode) with
 * `episodesRemaining = 0`, and every caller reads a non-null target as "there
 * is something here".
 *
 * [hasNothingLeftToWatch] is the guard that turns that fall-through into a
 * null - i.e. "no next episode" - and these cases pin down where it must and
 * must not fire. The two exclusions matter as much as the rule: a show we
 * could not walk (offline) must not be hidden, and a tracker's queued next
 * episode outranks our own aired count.
 */
class CaughtUpContinueWatchingTest {

    @Test
    fun `every aired episode watched means nothing left to watch`() {
        assertTrue(
            hasNothingLeftToWatch(
                simklSeason = null,
                simklEpisode = null,
                watchedAiredEpisodes = 26,
                totalAiredEpisodes = 26
            )
        )
    }

    @Test
    fun `a stale tally above the total still counts as caught up`() {
        assertTrue(
            hasNothingLeftToWatch(
                simklSeason = null,
                simklEpisode = null,
                watchedAiredEpisodes = 27,
                totalAiredEpisodes = 26
            )
        )
    }

    @Test
    fun `an unwatched aired episode keeps the show on the rail`() {
        assertFalse(
            hasNothingLeftToWatch(
                simklSeason = null,
                simklEpisode = null,
                watchedAiredEpisodes = 25,
                totalAiredEpisodes = 26
            )
        )
    }

    @Test
    fun `a show that was never watched is untouched`() {
        assertFalse(
            hasNothingLeftToWatch(
                simklSeason = null,
                simklEpisode = null,
                watchedAiredEpisodes = 0,
                totalAiredEpisodes = 26
            )
        )
    }

    @Test
    fun `a tracker's queued next episode outranks the aired count`() {
        // Simkl can queue an episode TMDB has not aired or listed yet, and the
        // feed deliberately keeps such a show on the rail.
        assertFalse(
            hasNothingLeftToWatch(
                simklSeason = 3,
                simklEpisode = 1,
                watchedAiredEpisodes = 26,
                totalAiredEpisodes = 26
            )
        )

        // A half-hint is still a hint: the caller named where to start.
        assertFalse(
            hasNothingLeftToWatch(
                simklSeason = 3,
                simklEpisode = null,
                watchedAiredEpisodes = 26,
                totalAiredEpisodes = 26
            )
        )
    }

    @Test
    fun `an unwalked show is never hidden`() {
        // Every season lookup failed: an offline device cannot prove the
        // viewer is caught up, so the old behavior stands.
        assertFalse(
            hasNothingLeftToWatch(
                simklSeason = null,
                simklEpisode = null,
                watchedAiredEpisodes = 0,
                totalAiredEpisodes = null
            )
        )

        assertFalse(
            hasNothingLeftToWatch(
                simklSeason = null,
                simklEpisode = null,
                watchedAiredEpisodes = 0,
                totalAiredEpisodes = 0
            )
        )
    }

    // ── Spec 2026-12-21: placeholder frontier and frontier-season proof ──

    @Test
    fun `ted placeholder past a watched aired frontier is caught up`() {
        assertTrue(
            "S1E9 undated beyond watched S1E8, with 8 of 8 aired watched",
            isPlaceholderFrontierCaughtUp(
                firstUnwatchedSeason = 1,
                firstUnwatchedEpisode = 9,
                firstUnwatchedAirDate = null,
                lastAiredSeason = 1,
                lastAiredEpisode = 8,
                lastAiredWatched = true,
                countedFromWalk = true,
                seasonReadFailed = false,
                watchedAiredEpisodes = 8,
                totalAiredEpisodes = 8
            )
        )
    }

    @Test
    fun `placeholder frontier holds without positive evidence`() {
        fun rule(
            episode: Int = 9,
            airDate: String? = null,
            frontierEpisode: Int = 8,
            frontierWatched: Boolean = true,
            counted: Boolean = true,
            readFailed: Boolean = false,
            watched: Int = 8,
            total: Int = 8
        ) = isPlaceholderFrontierCaughtUp(
            firstUnwatchedSeason = 1,
            firstUnwatchedEpisode = episode,
            firstUnwatchedAirDate = airDate,
            lastAiredSeason = 1,
            lastAiredEpisode = frontierEpisode,
            lastAiredWatched = frontierWatched,
            countedFromWalk = counted,
            seasonReadFailed = readFailed,
            watchedAiredEpisodes = watched,
            totalAiredEpisodes = total
        )

        assertFalse("mid-season undated episode before the frontier", rule(episode = 5))
        assertFalse("frontier unwatched", rule(frontierWatched = false))
        assertFalse("near pass did not count", rule(counted = false))
        assertFalse("season read failed", rule(readFailed = true))
        assertFalse("aired totals not proven", rule(watched = 7))
        assertFalse("no aired episodes counted", rule(total = 0))
        assertFalse("a dated future episode is handled by the future gate", rule(airDate = "2027-01-01"))
    }

    @Test
    fun `frontier walk is strictly season-major beyond the watched frontier`() {
        assertTrue(isBeyondWatchedFrontier(1, 9, 1, 8, lastAiredWatched = true))
        assertTrue(isBeyondWatchedFrontier(2, 1, 1, 8, lastAiredWatched = true))
        assertFalse(isBeyondWatchedFrontier(1, 8, 1, 8, lastAiredWatched = true))
        assertFalse(isBeyondWatchedFrontier(1, 9, 1, 8, lastAiredWatched = false))
        assertFalse(isBeyondWatchedFrontier(1, 9, null, null, lastAiredWatched = true))
    }

    @Test
    fun `local history measures per-season coverage and the frontier to last aired`() {
        assertTrue(
            "Ted: S1E8 complete, frontier S1E8, declared S1=16",
            localHistoryProvesCaughtUp(
                completedEpisodes = setOf(1 to 8),
                lastAiredSeason = 1,
                lastAiredEpisode = 8,
                declaredSeasons = listOf(CwSeasonDecl(1, 16))
            )
        )
        assertTrue(
            "declared seasons beyond the frontier are ignored",
            localHistoryProvesCaughtUp(
                completedEpisodes = setOf(1 to 8),
                lastAiredSeason = 1,
                lastAiredEpisode = 8,
                declaredSeasons = listOf(CwSeasonDecl(1, 16), CwSeasonDecl(2, 10))
            )
        )
        assertFalse(
            "earlier-season gap is not weakened",
            localHistoryProvesCaughtUp(
                completedEpisodes = setOf(2 to 3),
                lastAiredSeason = 2,
                lastAiredEpisode = 3,
                declaredSeasons = listOf(CwSeasonDecl(1, 10), CwSeasonDecl(2, 3))
            )
        )
        assertFalse(
            "frontier episode still unwatched holds",
            localHistoryProvesCaughtUp(
                completedEpisodes = setOf(1 to 7),
                lastAiredSeason = 1,
                lastAiredEpisode = 8,
                declaredSeasons = listOf(CwSeasonDecl(1, 16))
            )
        )
        assertFalse(
            "missing declared earlier season holds",
            localHistoryProvesCaughtUp(
                completedEpisodes = setOf(2 to 3),
                lastAiredSeason = 2,
                lastAiredEpisode = 3,
                declaredSeasons = listOf(CwSeasonDecl(2, 3))
            )
        )
    }

    @Test
    fun `Stick S2E9 with all of S1 complete proves caught up`() {
        val fullS1 = (1..10).map { 1 to it }.toSet()
        assertTrue(
            "Stick: S1 10/10, S2E9 complete, last aired S2E9",
            localHistoryProvesCaughtUp(
                completedEpisodes = fullS1 + (2 to 9),
                lastAiredSeason = 2,
                lastAiredEpisode = 9,
                declaredSeasons = listOf(CwSeasonDecl(1, 10), CwSeasonDecl(2, 10))
            )
        )
        assertFalse(
            "missing one S1 episode holds the show",
            localHistoryProvesCaughtUp(
                completedEpisodes = fullS1 - (1 to 10) + (2 to 9),
                lastAiredSeason = 2,
                lastAiredEpisode = 9,
                declaredSeasons = listOf(CwSeasonDecl(1, 10), CwSeasonDecl(2, 10))
            )
        )
    }

    @Test
    fun `fallback floor at watched aired frontier completes the show`() {
        assertTrue(floorReachedWatchedAiredFrontier(2, 9, 2, 9, lastAiredWatched = true))
        assertTrue(floorReachedWatchedAiredFrontier(3, 0, 2, 9, lastAiredWatched = true))
        assertFalse(floorReachedWatchedAiredFrontier(2, 8, 2, 9, lastAiredWatched = true))
        assertFalse(floorReachedWatchedAiredFrontier(2, 9, 2, 9, lastAiredWatched = false))
    }

    @Test
    fun `an undated hold target carries aired totals for tracker legs`() {
        assertTrue(
            ResolvedHomeSeriesTarget(
                season = 1,
                episode = 9,
                episodesWatched = 8,
                episodesTotal = 8
            ).isCaughtUpByTotals()
        )
    }
}
