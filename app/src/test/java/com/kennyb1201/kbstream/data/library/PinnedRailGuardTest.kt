package com.kennyb1201.kbstream.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The floor under a pin prune (spec 2026-12-10, F1).
 *
 * The reported loss is "my BingeCat lists are gone from Home again", and the
 * paste proves the connection was healthy while no rail drew. A prune is the one
 * path that makes that permanent: it writes the smaller set and publishes it to
 * the account. So a source that answers with nothing - or with less than half of
 * what it last answered - is not believed on the first read.
 */
class PinnedRailGuardTest {

    private fun state(count: Int = 0, seenAt: Long = 0L) =
        PinnedRailGuardState(source = "BINGECAT_LIST", lastGoodCount = count, collapseSeenAtMs = seenAt)

    @Test
    fun `an empty answer with pins prunes nothing on the first read`() {
        val verdict = guardPinnedRailPrune(
            pinsForSource = 2,
            liveCount = 0,
            state = state(count = 2),
            nowMs = 1_000L
        )
        assertFalse("one empty read must not delete a rail", verdict.allow)
        assertEquals(PINNED_RAIL_GUARD_COLLAPSE, verdict.guard)
        assertEquals("the first collapse is stamped", 1_000L, verdict.state.collapseSeenAtMs)
    }

    @Test
    fun `the same empty answer is believed a TTL later, so a real deletion converges`() {
        val first = guardPinnedRailPrune(
            pinsForSource = 2,
            liveCount = 0,
            state = state(count = 2),
            nowMs = 1_000L
        )
        val second = guardPinnedRailPrune(
            pinsForSource = 2,
            liveCount = 0,
            state = first.state,
            nowMs = 1_000L + PINNED_RAIL_COLLAPSE_REPEAT_MS
        )
        assertTrue("a repeated answer is a statement", second.allow)
        assertEquals(PINNED_RAIL_GUARD_SECOND_READ, second.guard)
        assertEquals("and the stamp clears", 0L, second.state.collapseSeenAtMs)
    }

    @Test
    fun `a read every launch inside the window never confirms`() {
        var cursor = state(count = 5)
        repeat(6) { index ->
            val verdict = guardPinnedRailPrune(
                pinsForSource = 3,
                liveCount = 0,
                state = cursor,
                nowMs = 1_000L + index * 60_000L
            )
            assertFalse("read ${index + 1} is still inside the window", verdict.allow)
            // The FIRST stamp survives: overwriting it would mean a device that
            // is broken every morning never converges either.
            assertEquals(1_000L, verdict.state.collapseSeenAtMs)
            cursor = verdict.state
        }
    }

    @Test
    fun `a drop by more than half is a collapse`() {
        val verdict = guardPinnedRailPrune(
            pinsForSource = 2,
            liveCount = 2,
            state = state(count = 6),
            nowMs = 5L
        )
        assertFalse("6 -> 2 is a collapse, not a shrink", verdict.allow)
    }

    @Test
    fun `exactly half is not a collapse`() {
        val verdict = guardPinnedRailPrune(
            pinsForSource = 2,
            liveCount = 3,
            state = state(count = 6),
            nowMs = 5L
        )
        assertTrue("half of the lists is a plausible account", verdict.allow)
        assertEquals(PINNED_RAIL_GUARD_NONE, verdict.guard)
    }

    @Test
    fun `a well-formed answer clears the collapse stamp and becomes the good count`() {
        val verdict = guardPinnedRailPrune(
            pinsForSource = 1,
            liveCount = 4,
            state = state(count = 4, seenAt = 500L),
            nowMs = 900L
        )
        assertTrue(verdict.allow)
        assertEquals(0L, verdict.state.collapseSeenAtMs)
        assertEquals(4, verdict.state.lastGoodCount)
    }

    @Test
    fun `no pins under a source means nothing to collapse`() {
        val verdict = guardPinnedRailPrune(
            pinsForSource = 0,
            liveCount = 0,
            state = state(count = 0),
            nowMs = 1L
        )
        assertTrue(verdict.allow)
    }
}
