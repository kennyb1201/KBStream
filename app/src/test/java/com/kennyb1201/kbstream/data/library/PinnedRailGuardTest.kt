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
    fun `exactly half is held until a second read agrees`() {
        // CHANGED by spec 2026-12-11, F4: "exactly half is not a collapse" was
        // the old floor, and it is the ratchet's own doorway - 100 -> 51 passes
        // it, then 51 -> 26 passes it, and the rails are gone in three reads.
        // Any answer below the baseline is now held until the same-or-worse
        // count is confirmed, while the half rule below still reads as before.
        val verdict = guardPinnedRailPrune(
            pinsForSource = 2,
            liveCount = 3,
            state = state(count = 6),
            nowMs = 5L
        )
        assertFalse("half of the lists is still below what was accepted", verdict.allow)
        assertEquals(PINNED_RAIL_GUARD_RATCHET_WAIT, verdict.guard)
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
    fun `a first reconcile on a fresh install cannot prune from one of ten`() {
        // No guard history at all: the baseline comes from the PINS, so a read
        // that answers one list while ten are pinned is a hold, not a prune.
        val verdict = guardPinnedRailPrune(
            pinsForSource = 10,
            liveCount = 1,
            state = PinnedRailGuardState(source = "BINGECAT_LIST"),
            nowMs = 1_000L
        )
        assertFalse("1 of 10 is not a shrink", verdict.allow)
        assertEquals(PINNED_RAIL_GUARD_RATCHET_WAIT, verdict.guard)
        assertEquals(1, verdict.state.pendingLowerCount)
    }

    @Test
    fun `a ratchet of lower counts never confirms`() {
        // The reported 100 -> 51 -> 26 sequence, one hour apart. None of these
        // is a confirmation of the previous one, because each read is lower
        // than the count under confirmation and the count then REPLACES the
        // pending claim.
        var cursor = PinnedRailGuardState(source = "BINGECAT_LIST", lastGoodCount = 100)
        var now = 0L
        listOf(51, 26, 14, 7).forEach { live ->
            now += PINNED_RAIL_RATCHET_CONFIRM_MS
            val verdict = guardPinnedRailPrune(
                pinsForSource = 100,
                liveCount = live,
                state = cursor,
                nowMs = now
            )
            assertFalse("a ratchet step ($live) is never a prune", verdict.allow)
            cursor = verdict.state
        }
    }

    @Test
    fun `the same-or-worse count one window later does prune`() {
        // A genuine deletion: the read agrees with itself an hour apart, so the
        // smaller set is the truth and the pins go.
        val first = guardPinnedRailPrune(
            pinsForSource = 10,
            liveCount = 4,
            state = PinnedRailGuardState(source = "BINGECAT_LIST", lastGoodCount = 10),
            nowMs = 1_000L
        )
        assertFalse(first.allow)
        val second = guardPinnedRailPrune(
            pinsForSource = 10,
            liveCount = 4,
            state = first.state,
            nowMs = 1_000L + PINNED_RAIL_RATCHET_CONFIRM_MS
        )
        assertTrue("two agreeing complete reads are a statement", second.allow)
        assertEquals(PINNED_RAIL_GUARD_PRUNE, second.guard)
        assertEquals(4, second.state.lastGoodCount)
        assertEquals(0, second.state.pendingLowerCount)
    }

    @Test
    fun `a partial drop inside the ratchet window never confirms`() {
        var cursor = PinnedRailGuardState(source = "BINGECAT_LIST", lastGoodCount = 10)
        repeat(10) { index ->
            val verdict = guardPinnedRailPrune(
                pinsForSource = 10,
                liveCount = 4,
                state = cursor,
                nowMs = 1_000L + index * 60_000L
            )
            assertFalse("read ${index + 1} is inside the hour", verdict.allow)
            cursor = verdict.state
        }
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
