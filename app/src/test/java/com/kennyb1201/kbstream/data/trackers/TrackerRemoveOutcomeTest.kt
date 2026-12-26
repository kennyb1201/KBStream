package com.kennyb1201.kbstream.data.trackers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Remove-landed truth: the shared outcome and its body-count parsing. */
class TrackerRemoveOutcomeTest {

    @Test
    fun `bingecat unresolved body stays unresolved and carries counts`() {
        val result = TrackerRemoveResponseRules.resultFromBody(
            """{"deleted":{"movies":0,"shows":0,"seasons":0,"episodes":0},
               "not_found":{"movies":[],"shows":[],"seasons":[],
               "episodes":[{"season":1,"episode":3}]}}"""
        )
        assertEquals(TrackerRemoveOutcome.UNRESOLVED, result.outcome)
        assertEquals("deleted=0 unresolved=1", result.detail)
        assertFalse(result.isLanded)
    }

    @Test
    fun `a delete or an already-absent body lands`() {
        val deleted = TrackerRemoveResponseRules.resultFromBody(
            """{"deleted":{"episodes":2},"not_found":{"episodes":[]}}"""
        )
        assertEquals(TrackerRemoveOutcome.LANDED, deleted.outcome)
        assertEquals("deleted=2 unresolved=0", deleted.detail)

        val alreadyAbsent = TrackerRemoveResponseRules.resultFromBody(
            """{"deleted":{},"not_found":{}}"""
        )
        assertEquals(TrackerRemoveOutcome.LANDED, alreadyAbsent.outcome)
        assertEquals("deleted=0 unresolved=0", alreadyAbsent.detail)
    }

    @Test
    fun `a leg with no count body stays landed without invented counts`() {
        assertNull(TrackerRemoveResponseRules.parseCounts(""))
        assertNull(TrackerRemoveResponseRules.parseCounts("{}"))
        val result = TrackerRemoveResponseRules.resultFromBody("")
        assertEquals(TrackerRemoveOutcome.LANDED, result.outcome)
        assertNull(result.detail)
    }

    @Test
    fun `401 and 403 are refused while 5xx and transport-like codes fail`() {
        assertEquals(TrackerRemoveOutcome.REFUSED, trackerRemoveHttpFailure(401).outcome)
        assertEquals(TrackerRemoveOutcome.REFUSED, trackerRemoveHttpFailure(403).outcome)
        assertEquals(TrackerRemoveOutcome.FAILED, trackerRemoveHttpFailure(429).outcome)
        assertEquals(TrackerRemoveOutcome.FAILED, trackerRemoveHttpFailure(500).outcome)
    }

    @Test
    fun `unresolved spends no attempt and never becomes spent`() {
        val entry = PendingTrackerRemove(
            leg = TrackerRemoveLeg.BINGECAT.name,
            showId = "tt1234567",
            season = 1,
            episodes = listOf(3)
        )
        var parked = entry
        repeat(PendingTrackerRemoveRules.MAX_ATTEMPTS + 2) {
            parked = PendingTrackerRemoveRules.afterUnresolved(
                parked,
                1_000L + it,
                "deleted=0 unresolved=1"
            )
        }
        assertEquals(0, parked.attempts)
        assertFalse(PendingTrackerRemoveRules.isSpent(parked))
        assertEquals(TrackerRemoveOutcome.UNRESOLVED.label, parked.lastOutcome)
        assertEquals("deleted=0 unresolved=1", parked.lastDetail)
    }

    @Test
    fun `failed and held outcomes keep their diagnostics detail`() {
        val entry = PendingTrackerRemove(
            leg = TrackerRemoveLeg.SIMKL.name,
            showId = "tt1234567",
            season = 1,
            episodes = listOf(3)
        )
        val failed = PendingTrackerRemoveRules.afterFailure(entry, 2_000L, "http=500", "http=500")
        assertEquals(TrackerRemoveOutcome.FAILED.label, failed?.lastOutcome)
        assertEquals("http=500", failed?.lastDetail)
        val held = PendingTrackerRemoveRules.heldUntil(
            entry,
            9_000L,
            TrackerRemoveOutcome.REFUSED,
            "http=403"
        )
        assertEquals(TrackerRemoveOutcome.REFUSED.label, held.lastOutcome)
        assertEquals("http=403", held.lastDetail)
        assertTrue(held.holdUntil == 9_000L)
    }
}
