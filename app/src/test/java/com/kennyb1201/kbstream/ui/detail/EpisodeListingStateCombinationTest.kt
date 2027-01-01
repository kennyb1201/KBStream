package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * State-combination coverage for the Detail episode load owner (CW empty fix).
 *
 * These use the real pure [EpisodeLoadOwner] the ViewModel delegates to, so
 * the race/duplicate/retry rules are checked by behaviour rather than by
 * source substrings.
 */
class EpisodeListingStateCombinationTest {

    private val detailId = "tmdb:3634822" // Hello Kitty: Super Style! fixture
    private val key5 = EpisodeLoadKey(detailId, 5)

    @Test
    fun `CW entry Hello Kitty S5 waits for detail then loads S5 without a terminal error`() {
        val owner = EpisodeLoadOwner()
        val pending = owner.request(
            detailId = null,
            season = 5,
            trigger = EpisodeLoadTrigger.DETAIL_ARRIVAL
        )
        assertEquals(EpisodeLoadStart.AWAITING_DETAIL, pending.start)
        assertEquals(5, owner.currentRequestedSeason)
        assertEquals(5, owner.currentPendingSeason)
        assertTrue(owner.isWaitingForDetail)

        // Detail arrives: the pending S5 request starts, still no missing-detail error.
        val start = owner.request(detailId, 5, EpisodeLoadTrigger.DETAIL_ARRIVAL)
        assertEquals(EpisodeLoadStart.STARTED, start.start)
        assertEquals(key5, start.key)

        // A duplicate signal while S5 is in flight is coalesced to one read.
        val duplicate = owner.request(detailId, 5, EpisodeLoadTrigger.EPISODES_TAB)
        assertEquals(EpisodeLoadStart.DEDUPED_IN_FLIGHT, duplicate.start)

        // One publish only; a repeated completion is stale.
        assertTrue(owner.complete(start.generation, key5, EpisodeListingState.ANSWERED, true))
        assertFalse(owner.complete(start.generation, key5, EpisodeListingState.ANSWERED, true))

        // A later focus/click after success does not refetch.
        val later = owner.request(detailId, 5, EpisodeLoadTrigger.FOCUS_RETRY)
        assertEquals(EpisodeLoadStart.ALREADY_ANSWERED, later.start)
    }

    @Test
    fun `browse entry fallback season is requested and then deduped after it answers`() {
        val owner = EpisodeLoadOwner()
        val fallback = owner.request(detailId, 1, EpisodeLoadTrigger.AUTO)
        assertEquals(EpisodeLoadStart.STARTED, fallback.start)
        assertEquals(1, fallback.key?.season)
        assertTrue(owner.complete(fallback.generation, fallback.key!!, EpisodeListingState.ANSWERED, true))

        val tabEntry = owner.request(detailId, 1, EpisodeLoadTrigger.EPISODES_TAB)
        assertEquals(EpisodeLoadStart.ALREADY_ANSWERED, tabEntry.start)
    }

    @Test
    fun `duplicate slow failure for an abandoned season never overwrites newer success`() {
        val owner = EpisodeLoadOwner()
        val first = owner.request(detailId, 1, EpisodeLoadTrigger.SEASON_CHANGE)
        val second = owner.request(detailId, 2, EpisodeLoadTrigger.SEASON_CHANGE)
        assertTrue(second.cancelInFlight)
        assertTrue(second.generation != first.generation)

        // Season 2 succeeds first.
        assertTrue(owner.complete(second.generation, second.key!!, EpisodeListingState.ANSWERED, true))

        // Season 1's slow failure arrives later and is ignored.
        assertFalse(owner.complete(first.generation, first.key!!, EpisodeListingState.FAILED, false))
        assertTrue(owner.isCurrentGeneration(second.generation))
    }

    @Test
    fun `typed empties have distinct copy and every empty state can retry`() {
        val readParked = episodeListingMessageRes(EpisodeListingState.READ_PARKED)
        val negative = episodeListingMessageRes(EpisodeListingState.NEGATIVE_CACHE)
        val zeroNamed = episodeListingMessageRes(EpisodeListingState.ZERO_NAMED)
        assertNotEquals(readParked, negative)
        assertNotEquals(readParked, zeroNamed)
        assertNotEquals(negative, zeroNamed)
        assertEquals(R.string.detail_episodes_read_paused, readParked)
        assertEquals(R.string.detail_episodes_try_again_shortly, negative)
        assertEquals(R.string.detail_no_episodes_found_for_this_season, zeroNamed)

        listOf(
            EpisodeListingState.READ_PARKED,
            EpisodeListingState.NEGATIVE_CACHE,
            EpisodeListingState.ZERO_NAMED,
            EpisodeListingState.SYNTHETIC_EMPTY,
            EpisodeListingState.FAILED
        ).forEach { state ->
            val owner = EpisodeLoadOwner()
            val first = owner.request(detailId, 3, EpisodeLoadTrigger.AUTO)
            assertTrue(owner.complete(first.generation, first.key!!, state, false))

            // Same-season retry/tab-entry starts a fresh generation, bypassing
            // the repository's negative window.
            val retry = owner.request(detailId, 3, EpisodeLoadTrigger.RETRY, force = true)
            assertEquals(EpisodeLoadStart.STARTED, retry.start)
            assertTrue(retry.forceRepository)
            assertTrue(retry.generation > first.generation)
        }
    }

    @Test
    fun `parked and negative answers schedule a timed re-ask after expiry`() {
        listOf(
            EpisodeListingState.READ_PARKED,
            EpisodeListingState.NEGATIVE_CACHE
        ).forEach { state ->
            val owner = EpisodeLoadOwner()
            val first = owner.request(detailId, 4, EpisodeLoadTrigger.SEASON_CHANGE)
            assertTrue(owner.complete(first.generation, first.key!!, state, false))

            val timer = owner.request(detailId, 4, EpisodeLoadTrigger.TIMER, force = true)
            assertEquals(EpisodeLoadStart.STARTED, timer.start)
            assertTrue(timer.forceRepository)
            assertTrue(timer.generation > first.generation)
        }
    }

    @Test
    fun `same-season retry recovers a failed listing but a settled success dedupes`() {
        val owner = EpisodeLoadOwner()
        val failed = owner.request(detailId, 5, EpisodeLoadTrigger.SEASON_CHANGE)
        assertTrue(owner.complete(failed.generation, key5, EpisodeListingState.FAILED, false))

        // A re-press or focus dwell retry starts again.
        val retry = owner.request(detailId, 5, EpisodeLoadTrigger.FOCUS_RETRY)
        assertEquals(EpisodeLoadStart.STARTED, retry.start)
        assertTrue(retry.forceRepository)

        assertTrue(owner.complete(retry.generation, key5, EpisodeListingState.ANSWERED, true))
        val duplicate = owner.request(detailId, 5, EpisodeLoadTrigger.SEASON_CHANGE)
        assertEquals(EpisodeLoadStart.ALREADY_ANSWERED, duplicate.start)
    }

    @Test
    fun `typed empty passive auto retry does not loop but explicit tab entry can retry`() {
        val owner = EpisodeLoadOwner()
        val first = owner.request(detailId, 1, EpisodeLoadTrigger.DETAIL_ARRIVAL)
        assertTrue(owner.complete(first.generation, first.key!!, EpisodeListingState.ZERO_NAMED, false))

        val passive = owner.request(detailId, 1, EpisodeLoadTrigger.AUTO)
        assertEquals(EpisodeLoadStart.ALREADY_ANSWERED, passive.start)

        val explicit = owner.request(detailId, 1, EpisodeLoadTrigger.EPISODES_TAB)
        assertEquals(EpisodeLoadStart.STARTED, explicit.start)
    }

    @Test
    fun `one error producer never duplicates Couldn't load episodes`() {
        assertEquals("Couldn't load episodes", episodeErrorText("Couldn't load episodes", null))
        assertEquals(
            "Couldn't load episodes",
            episodeErrorText("Couldn't load episodes", "Couldn't load episodes")
        )
        assertEquals(
            "Couldn't load episodes: timeout",
            episodeErrorText("Couldn't load episodes", "timeout")
        )
    }

    @Test
    fun `C1 paste line names shape season trigger loaded and effective season`() {
        val line = episodeListingDiagnosticLine(
            state = EpisodeListingState.READ_PARKED,
            season = 5,
            trigger = EpisodeLoadTrigger.DETAIL_ARRIVAL,
            loadedSeason = null,
            effectiveSeason = 5,
            count = 0
        )
        assertEquals(
            "episodes shape=read-parked season=5 trigger=detail-arrival " +
                "loadedSeason=- effective=5 count=0",
            line
        )
    }
}
