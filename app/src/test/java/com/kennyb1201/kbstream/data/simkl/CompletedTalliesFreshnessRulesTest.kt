package com.kennyb1201.kbstream.data.simkl

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The completed-shows tallies survive a watched write for a few minutes
 * (2026-12-06, the request cut).
 *
 * The walk they answer is the whole completed library, 1-10 paged reads, and it
 * was re-walked for every episode a binge marked. What this pins is that the
 * grace only ever SHORTENS a cache's life - never lengthens one - so a stale
 * answer can never outlive the TTL it would have had without a write behind it.
 */
class CompletedTalliesFreshnessRulesTest {

    private val ttl = 12L * 60L * 60L * 1_000L

    @Test
    fun `a cache with no write behind it follows its own TTL`() {
        assertTrue(
            CompletedTalliesFreshnessRules.mayServeCached(
                staleSinceMs = 0L,
                fetchedAtMs = NOW - 60_000L,
                nowMs = NOW,
                ttlMs = ttl
            )
        )
        assertFalse(
            "past the TTL nothing is served, write or no write",
            CompletedTalliesFreshnessRules.mayServeCached(
                staleSinceMs = 0L,
                fetchedAtMs = NOW - ttl - 1L,
                nowMs = NOW,
                ttlMs = ttl
            )
        )
    }

    @Test
    fun `a write keeps the old answer for the grace, then asks again`() {
        val wroteAt = NOW - 60_000L
        assertTrue(
            "a minute after an episode mark, the walk is not repeated",
            CompletedTalliesFreshnessRules.mayServeCached(
                staleSinceMs = wroteAt,
                fetchedAtMs = wroteAt - 3_600_000L,
                nowMs = NOW,
                ttlMs = ttl
            )
        )
        assertFalse(
            "and past the grace the walk happens, because a finished show has to land",
            CompletedTalliesFreshnessRules.mayServeCached(
                staleSinceMs = NOW - CompletedTalliesFreshnessRules.WRITE_GRACE_MS,
                fetchedAtMs = NOW - 3_600_000L,
                nowMs = NOW,
                ttlMs = ttl
            )
        )
    }

    @Test
    fun `a write never brings an expired answer back`() {
        // The grace is a reprieve for an answer the TTL would still allow, not a
        // second life: a cache older than the TTL stays dead even if a write just
        // touched the ledger.
        assertFalse(
            CompletedTalliesFreshnessRules.mayServeCached(
                staleSinceMs = NOW - 1_000L,
                fetchedAtMs = NOW - ttl - 1L,
                nowMs = NOW,
                ttlMs = ttl
            )
        )
    }

    @Test
    fun `the grace is minutes, not hours`() {
        assertTrue(
            "a binge's marks must collapse into one walk, not into a half-day-old list",
            CompletedTalliesFreshnessRules.WRITE_GRACE_MS in
                (60_000L..(10L * 60L * 1_000L))
        )
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
