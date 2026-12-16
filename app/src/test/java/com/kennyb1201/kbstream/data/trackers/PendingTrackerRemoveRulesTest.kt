package com.kennyb1201.kbstream.data.trackers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The parked-remove arithmetic (see [PendingTrackerRemoveRules]).
 *
 * Layer 2 of the CW unmark spec: the 0.9.888 paste still ticks the cleared
 * episodes because a leg that had not accepted the remove was never asked
 * again. These cases pin what "parked" means - the same season/episode set is
 * one entry, a failure backs off instead of spinning, an unresolved selector
 * spends no attempts, and the cap still ends.
 */
class PendingTrackerRemoveRulesTest {

    private fun entry(
        leg: TrackerRemoveLeg = TrackerRemoveLeg.BINGECAT,
        episodes: List<Int> = listOf(3, 4, 5),
        attempts: Int = 0,
        lastAttemptAt: Long = 0L,
        unresolved: Int = 0,
        holdUntil: Long = 0L
    ) = PendingTrackerRemove(
        leg = leg.name,
        showId = "tt1234567",
        season = 1,
        episodes = episodes,
        attempts = attempts,
        lastAttemptAt = lastAttemptAt,
        unresolved = unresolved,
        holdUntil = holdUntil
    )

    @Test
    fun `the same season and episodes are one parked request`() {
        val first = entry(episodes = listOf(3, 4))
        val second = entry(episodes = listOf(4, 5))
        val merged = PendingTrackerRemoveRules.coalesce(listOf(first), second)

        assertEquals(1, merged.size)
        assertEquals(listOf(3, 4, 5), merged.single().episodes)
    }

    @Test
    fun `a re-queue keeps the attempts it already spent`() {
        val spent = entry(attempts = 2, lastAttemptAt = 1_000L)
        val merged =
            PendingTrackerRemoveRules.coalesce(listOf(spent), entry(episodes = listOf(6)))

        assertEquals(2, merged.single().attempts)
    }

    @Test
    fun `a fresh entry is due at once and a failed one waits its backoff`() {
        val now = 10_000_000L
        assertTrue(PendingTrackerRemoveRules.isDue(entry(), now))

        val failed = entry(attempts = 1, lastAttemptAt = now)
        assertEquals(now + 60_000L, PendingTrackerRemoveRules.dueAt(failed))
        assertFalse(PendingTrackerRemoveRules.isDue(failed, now + 1_000L))
    }

    @Test
    fun `an unresolved selector spends no attempt and waits the longest backoff`() {
        val now = 5_000_000L
        val parked = PendingTrackerRemoveRules.afterUnresolved(entry(), now)

        assertEquals(0, parked.attempts)
        assertEquals("unresolved_selector", parked.lastError)
        assertEquals(
            now + PendingTrackerRemoveRules.BACKOFF_MS.last(),
            PendingTrackerRemoveRules.dueAt(parked)
        )
    }

    @Test
    fun `the cap ends a request that never lands`() {
        val spent = entry(attempts = PendingTrackerRemoveRules.MAX_ATTEMPTS - 1)
        val next = PendingTrackerRemoveRules.afterFailure(spent, 1_000L, "false")

        assertNotNull(next)
        assertTrue(PendingTrackerRemoveRules.isSpent(next!!))
        assertNull(PendingTrackerRemoveRules.afterFailure(next, 2_000L, "false"))
    }

    @Test
    fun `a hold keeps every attempt off until it lifts`() {
        val held = PendingTrackerRemoveRules.heldUntil(entry(), 9_000_000L)
        assertFalse(PendingTrackerRemoveRules.isDue(held, 8_999_999L))
        assertTrue(PendingTrackerRemoveRules.isDue(held, 9_000_000L))
    }

    @Test
    fun `a whole title remove is season zero with no episodes`() {
        val whole = entry(episodes = emptyList()).copy(season = 0, mediaType = "movie")
        assertTrue(whole.isWholeTitle)
        assertFalse(entry().isWholeTitle)
        assertTrue(PendingTrackerRemoveRules.masksWholeTitle(whole, listOf("tt1234567")))
        assertTrue(PendingTrackerRemoveRules.masksEpisode(whole, listOf("tt1234567"), 4, 9))
    }

    @Test
    fun `a parked entry matches every id form resolved at park time`() {
        val parked = entry(episodes = listOf(3)).copy(
            showId = "tt1234567",
            altIds = listOf("tt1234567", "tmdb:99")
        )
        assertTrue(PendingTrackerRemoveRules.matchesShow(parked, listOf("tmdb:99")))
        assertTrue(PendingTrackerRemoveRules.masksEpisode(parked, listOf("tmdb:99"), 1, 3))
        assertFalse(PendingTrackerRemoveRules.masksEpisode(parked, listOf("tmdb:99"), 1, 4))
    }

    @Test
    fun `a readd never coalesces into a remove and never masks a tick`() {
        val remove = entry(episodes = listOf(3))
        val readd = entry(episodes = listOf(3)).copy(kind = PendingTrackerRemove.KIND_READD)
        assertTrue(remove.targetKey != readd.targetKey)
        assertEquals(2, PendingTrackerRemoveRules.coalesce(listOf(remove), readd).size)
        assertFalse(PendingTrackerRemoveRules.matchesShow(readd, listOf("tt1234567")))
    }

    @Test
    fun `the key names the leg, the show and the season, not the episode set`() {
        val key = entry(episodes = listOf(5, 3)).targetKey
        assertEquals("BINGECAT|tt1234567|1", key)
        // Two unmarks of one season are ONE request, so they must share a key.
        assertEquals(key, entry(episodes = listOf(9)).targetKey)
    }
}
