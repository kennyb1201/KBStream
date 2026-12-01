package com.kennyb1201.kbstream.data.simkl

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The movies pair's failed-at window (spec 2026-12-01, F3), on the rule itself.
 *
 * The park gate covers a 429; a throw (timeout, offline, 500) does not park, so
 * without this window every preload re-attempts the pair - the 23:50 storm one
 * size smaller. The boundary matters both ways: too eager and an outage is
 * re-asked on every preload, too long and a recovered pair stays stale for no
 * reason.
 */
class SimklMoviesPairGateTest {

    @Test
    fun `a pair that never failed is not held`() {
        assertFalse(
            "0 is the 'never failed' stamp - it must not read as a fresh failure",
            SimklMoviesPairGate.isHeldAfterFailure(failedAtMs = 0L, nowMs = NOW)
        )
    }

    @Test
    fun `a pair that failed just now is held`() {
        assertTrue(SimklMoviesPairGate.isHeldAfterFailure(failedAtMs = NOW, nowMs = NOW))
    }

    @Test
    fun `a pair is held for the whole five minutes, not a millisecond less`() {
        assertTrue(
            SimklMoviesPairGate.isHeldAfterFailure(
                failedAtMs = NOW,
                nowMs = NOW + SimklMoviesPairGate.FAILED_RETRY_WINDOW_MS - 1
            )
        )
        assertFalse(
            "at exactly five minutes the next preload may ask again - a transient " +
                "outage must recover without a restart",
            SimklMoviesPairGate.isHeldAfterFailure(
                failedAtMs = NOW,
                nowMs = NOW + SimklMoviesPairGate.FAILED_RETRY_WINDOW_MS
            )
        )
    }

    @Test
    fun `the window is shorter than the pair's own TTL`() {
        assertTrue(
            "a failed pair is not a fresh answer: the retry window must not outlive " +
                "the 15-minute TTL that a SUCCESS would start",
            SimklMoviesPairGate.FAILED_RETRY_WINDOW_MS < 15L * 60L * 1_000L
        )
    }

    private companion object {
        const val NOW = 1_798_000_000_000L
    }
}
