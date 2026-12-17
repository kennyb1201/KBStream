package com.kennyb1201.kbstream.data.watched

import com.kennyb1201.kbstream.data.cache.WatchedStatusEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The marker cold-start fence (spec 2026-12-16): no-answer never erases
 * proof, stale proof beats blank, and only an answered newer clear persists.
 */
class MarkerLegGateTest {

    private fun clear(type: String = "movie"): WatchedStatusEntity =
        WatchedStatusEntity(
            key = "$type::tt1",
            imdbId = "tt1",
            mediaType = type,
            isWatched = false,
            isPartiallyWatched = false,
            updatedAt = 1000L
        )

    private fun positive(type: String = "movie"): WatchedStatusEntity =
        WatchedStatusEntity(
            key = "$type::tt1",
            imdbId = "tt1",
            mediaType = type,
            isWatched = true,
            isPartiallyWatched = false,
            updatedAt = 1000L
        )

    private fun legs(
        simkl: MarkerLegAnswer,
        mdb: MarkerLegAnswer,
        trakt: MarkerLegAnswer
    ) = listOf(simkl, mdb, trakt)

    @Test
    fun `not-answered leg holds a clear and leaves the positive untouched`() {
        val legs = legs(
            MarkerLegAnswer.notAnswered(MarkerLeg.SIMKL_MOVIES, "failure"),
            MarkerLegAnswer.answered(MarkerLeg.MDBLIST, 5000L),
            MarkerLegAnswer.unconfigured(MarkerLeg.TRAKT)
        )

        assertFalse(MarkerLegGate.shouldPersist(clear(), existingPositiveAtMs = 4000L, legs = legs))
        assertTrue(MarkerLegGate.shouldPersist(positive(), existingPositiveAtMs = 0L, legs = legs))
    }

    @Test
    fun `unconfigured leg is no leg and no prior proof means nothing blocks healing`() {
        val legs = legs(
            MarkerLegAnswer.unconfigured(MarkerLeg.SIMKL_MOVIES),
            MarkerLegAnswer.answered(MarkerLeg.MDBLIST, 5000L),
            MarkerLegAnswer.answered(MarkerLeg.TRAKT, 5000L)
        )

        assertTrue(MarkerLegGate.shouldPersist(clear(), existingPositiveAtMs = 0L, legs = legs))
    }

    @Test
    fun `all configured legs answered newer than the proof may clear`() {
        val legs = legs(
            MarkerLegAnswer.answered(MarkerLeg.SIMKL_MOVIES, 6000L),
            MarkerLegAnswer.answered(MarkerLeg.MDBLIST, 6000L),
            MarkerLegAnswer.answered(MarkerLeg.TRAKT, 6000L)
        )

        assertTrue(MarkerLegGate.shouldPersist(clear(), existingPositiveAtMs = 4000L, legs = legs))
    }

    @Test
    fun `stale answered clear older than a positive does not erase it`() {
        val legs = legs(
            MarkerLegAnswer.answered(MarkerLeg.SIMKL_MOVIES, 3000L, stale = true),
            MarkerLegAnswer.answered(MarkerLeg.MDBLIST, 3000L, stale = true),
            MarkerLegAnswer.answered(MarkerLeg.TRAKT, 3000L, stale = true)
        )

        assertFalse(MarkerLegGate.shouldPersist(clear(), existingPositiveAtMs = 4000L, legs = legs))
    }

    @Test
    fun `movie and series legs are kept apart`() {
        val legs = legs(
            MarkerLegAnswer.notAnswered(MarkerLeg.SIMKL_MOVIES, "failure"),
            MarkerLegAnswer.answered(MarkerLeg.MDBLIST, 6000L),
            MarkerLegAnswer.answered(MarkerLeg.TRAKT, 6000L)
        )

        assertFalse(MarkerLegGate.shouldPersist(clear("movie"), existingPositiveAtMs = 4000L, legs = legs))
        assertTrue(MarkerLegGate.shouldPersist(clear("series"), existingPositiveAtMs = 4000L, legs = legs))
    }

    @Test
    fun `stale positive is still a positive`() {
        assertTrue(MarkerLegGate.isPositive(isWatched = true, isPartiallyWatched = false))
        assertTrue(MarkerLegGate.isPositive(isWatched = false, isPartiallyWatched = true))
        assertFalse(MarkerLegGate.isPositive(isWatched = false, isPartiallyWatched = false))
    }
}
