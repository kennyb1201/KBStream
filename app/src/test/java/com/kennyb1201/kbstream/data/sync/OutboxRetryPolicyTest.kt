package com.kennyb1201.kbstream.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The outbox's give-up rules (spec 2026-12-08, F1).
 *
 * The 18:36 paste read `sync flush loop: alive, last flush 2h ago, 0 rows of 1
 * (no progress)` beside `flush: 200 attempted, 0 uploaded (no progress)` and
 * `pending=0`: one row was refused two hundred times, unnamed, while the loop
 * woke every minute to spend it again. These tests hold the three answers that
 * replace it - the reason code, the backoff, and the parked state - plus the
 * durable encoding that lets the next process still name the row.
 */
class OutboxRetryPolicyTest {

    @Test
    fun `a rejected row gets one honest retry and is then parked with its reason`() {
        val first = OutboxRetryPolicy.onFailure(
            previous = null,
            nowMs = 1_000L,
            failure = OutboxRetryPolicy.Failure.REJECTED,
            reason = "rejected:403"
        )
        assertEquals("one attempt spent", 1, first.attempts)
        assertFalse("a 4xx can be a stale token being restored; retried once", first.quarantined)
        assertEquals("waits the first backoff", 61_000L, first.nextAttemptAtMs)
        assertEquals("and carries the reason", "rejected:403", first.reason)

        val second = OutboxRetryPolicy.onFailure(
            previous = first,
            nowMs = 61_000L,
            failure = OutboxRetryPolicy.Failure.REJECTED,
            reason = "rejected:403"
        )
        assertTrue("the server will never take this row: parked", second.quarantined)
        assertEquals("two tries, the spec's bound", 2, second.attempts)
        assertEquals("the reason survives the park", "rejected:403", second.reason)
        assertFalse("a parked row is never due again", OutboxRetryPolicy.isDue(second, 10_000_000_000L))
        assertFalse("and is not uploadable", second.uploadable)
    }

    @Test
    fun `an offline row backs off forever and is never parked`() {
        var state: OutboxRetryPolicy.RowState? = null
        var now = 0L
        val waits = mutableListOf<Long>()

        repeat(10) {
            val next = OutboxRetryPolicy.onFailure(
                previous = state,
                nowMs = now,
                failure = OutboxRetryPolicy.Failure.OFFLINE,
                reason = "offline:IOException"
            )
            waits += next.nextAttemptAtMs - now
            assertFalse("an offline write must still land later", next.quarantined)
            state = next
            now = next.nextAttemptAtMs
        }

        assertEquals("1m, 2m, 4m, 8m, then the 15m cap", listOf(
            60_000L, 120_000L, 240_000L, 480_000L,
            900_000L, 900_000L, 900_000L, 900_000L, 900_000L, 900_000L
        ), waits)
        assertEquals("ten failures, still retrying", 10, state!!.attempts)
    }

    @Test
    fun `a row is due only after its own wait, and never when parked`() {
        assertTrue("a row that never failed is due", OutboxRetryPolicy.isDue(null, 0L))

        val waiting = OutboxRetryPolicy.RowState(
            attempts = 1,
            nextAttemptAtMs = 60_000L,
            quarantined = false,
            reason = "offline:IOException"
        )
        assertFalse("not yet", OutboxRetryPolicy.isDue(waiting, 59_999L))
        assertTrue("exactly then", OutboxRetryPolicy.isDue(waiting, 60_000L))
        assertTrue("and after", OutboxRetryPolicy.isDue(waiting, 61_000L))
        assertTrue("waiting rows are uploadable once due", waiting.uploadable)
    }

    @Test
    fun `the loop sleeps past the backoff instead of waking on nothing`() {
        val now = 1_000_000L
        assertEquals(
            "an empty set sleeps the whole idle window",
            15 * 60_000L,
            OutboxRetryPolicy.idleDelayMs(emptyList(), now)
        )
        val parked = OutboxRetryPolicy.RowState(2, 0L, quarantined = true, reason = "rejected:403")
        assertEquals(
            "a parked set has no work in it either",
            15 * 60_000L,
            OutboxRetryPolicy.idleDelayMs(listOf(parked), now)
        )
        val waiting = OutboxRetryPolicy.RowState(1, now + 240_000L, false, "offline:IOException")
        assertEquals(
            "a waiting row sets the wake",
            240_000L,
            OutboxRetryPolicy.idleDelayMs(listOf(waiting), now)
        )
        assertEquals(
            "an overdue row wakes at the floor, not at zero",
            60_000L,
            OutboxRetryPolicy.idleDelayMs(listOf(waiting), now + 300_000L)
        )
    }

    @Test
    fun `a refusal is classified from its exception alone`() {
        fun classify(message: String, error: Throwable = RuntimeException(message)) =
            OutboxRetryPolicy.Failure.of(error)

        assertEquals("a bare 403 is a rejection", "rejected:403", classify("HTTP 403").second)
        assertEquals(
            "an RLS violation with no code is one too",
            OutboxRetryPolicy.Failure.REJECTED,
            classify("new row violates row-level security policy").first
        )
        assertEquals("429 is a wait, not a rejection", "rate-limited:429", classify("429 Too Many Requests").second)
        assertEquals("413 is a size problem", OutboxRetryPolicy.Failure.TOO_LARGE, classify("HTTP 413").first)
        assertEquals(
            "a socket failure is offline",
            OutboxRetryPolicy.Failure.OFFLINE,
            classify("", java.io.IOException("unexpected end of stream")).first
        )
        assertEquals(
            "an unknown throw is paced like a transient one, not parked",
            OutboxRetryPolicy.Failure.UNKNOWN,
            classify("something odd").first
        )
        assertFalse("wait", OutboxRetryPolicy.Failure.RATE_LIMITED.permanent)
        assertTrue("wait no", OutboxRetryPolicy.Failure.REJECTED.permanent)
    }

    @Test
    fun `the verdicts survive a restart`() {
        val states = mapOf(
            "sync_prefs|p:1:watch:42|42" to OutboxRetryPolicy.RowState(2, 0L, true, "rejected:403"),
            "sync_watch_history|item_id|tt1" to OutboxRetryPolicy.RowState(3, 99L, false, "offline:IOException")
        )
        val decoded = OutboxRetryPolicy.decode(OutboxRetryPolicy.encode(states))
        assertEquals("both rows come back", 2, decoded.size)
        assertEquals(states["sync_prefs|p:1:watch:42|42"], decoded["sync_prefs|p:1:watch:42|42"])
        assertEquals(states["sync_watch_history|item_id|tt1"], decoded["sync_watch_history|item_id|tt1"])

        assertTrue("no record reads as no verdicts", OutboxRetryPolicy.decode(null).isEmpty())
        assertEquals(
            "a junk line is skipped, not thrown",
            1,
            OutboxRetryPolicy.decode("good\t1\t2\t0\toffline:IOException\njunk").size
        )
    }

    @Test
    fun `parked rows are counted for the pending line`() {
        val parked = OutboxRetryPolicy.RowState(2, 0L, true, "rejected:403")
        val waiting = OutboxRetryPolicy.RowState(1, 5_000L, false, "offline:IOException")
        assertEquals(1, OutboxRetryPolicy.parkedCount(listOf(parked, waiting)))
        assertEquals(0, OutboxRetryPolicy.parkedCount(listOf(waiting)))
    }
}
