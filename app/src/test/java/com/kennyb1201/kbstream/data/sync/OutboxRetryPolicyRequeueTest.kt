package com.kennyb1201.kbstream.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two facts a parked outbox row has to get right (2026-12-13 paste).
 *
 * `sync parked: … tmdb:248583:1:5 reason=rejected:cx8 tries=2 (kept locally, not
 * retried)` named three problems in one line, and these are the two the policy
 * owns:
 *
 *  - `cx8` is an R8-minified CLASS NAME. The reason fallback read
 *    `Throwable::class.java.simpleName`, which is meaningless in a release
 *    build, so the row's cause could not be named from the paste at all.
 *  - a row parked by a build that judged it wrongly was parked forever. A new
 *    build now gets one fresh try, because the code that refused it is not the
 *    code that is running.
 */
class OutboxRetryPolicyRequeueTest {

    private val now = 1_766_900_000_000L

    // ── the reason code names a cause, never a class ───────────────────────

    @Test
    fun `a status code is still the reason`() {
        val (failure, reason) = OutboxRetryPolicy.Failure.of(
            IllegalStateException("POST /rest/v1/watch_history failed: 403 Forbidden")
        )
        assertEquals(OutboxRetryPolicy.Failure.REJECTED, failure)
        assertEquals("rejected:403", reason)
    }

    @Test
    fun `a failure without a code carries its message, not its class name`() {
        val (_, reason) = OutboxRetryPolicy.Failure.of(
            RuntimeException("Row-level security policy violated")
        )
        assertFalse("a minified class name says nothing to a reader", reason.endsWith("RuntimeException"))
        assertTrue(reason, reason.startsWith("rejected:"))
        assertTrue(reason, reason.contains("security") || reason.contains("violated"))
    }

    @Test
    fun `a message that quotes a URL is reduced to a token`() {
        val detail = OutboxRetryPolicy.messageDetail(
            "call to https://project.supabase.co/rest/v1/rpc/x?apikey=abc failed"
        )
        assertEquals(OutboxRetryPolicy.TRANSPORT, detail)
        assertFalse("a signed URL is a credential, not a diagnostic", detail.contains("apikey"))
    }

    @Test
    fun `an unreadable message still yields a stable token`() {
        assertEquals(OutboxRetryPolicy.NO_MESSAGE, OutboxRetryPolicy.messageDetail(""))
        assertEquals(
            "and the fragment is capped, so one line stays one line",
            48,
            OutboxRetryPolicy.messageDetail("x".repeat(200)).length
        )
    }

    // ── a new build lifts a quarantine once ────────────────────────────────

    @Test
    fun `a row parked by another build is offered again`() {
        val parked = OutboxRetryPolicy.RowState(
            attempts = 2,
            quarantined = true,
            reason = "rejected:cx8",
            build = 7100
        )
        val lifted = OutboxRetryPolicy.requeuedOnNewBuild(parked, currentBuild = 7103)
        assertFalse("the new build may try it once", lifted.quarantined)
        assertEquals("from a clean count, so it gets its two strikes again", 0, lifted.attempts)
        assertTrue(OutboxRetryPolicy.isDue(lifted, now))
        assertEquals(7103, lifted.build)
    }

    @Test
    fun `a row this build parked stays parked`() {
        val parked = OutboxRetryPolicy.RowState(
            attempts = 2,
            quarantined = true,
            reason = "rejected:403",
            build = 7103
        )
        assertEquals(parked, OutboxRetryPolicy.requeuedOnNewBuild(parked, currentBuild = 7103))
        assertFalse(OutboxRetryPolicy.isDue(parked, now))
    }

    @Test
    fun `an unparked row is untouched`() {
        val backingOff = OutboxRetryPolicy.RowState(
            attempts = 1,
            nextAttemptAtMs = now + 60_000L,
            reason = "offline:transport",
            build = 7000
        )
        assertEquals(backingOff, OutboxRetryPolicy.requeuedOnNewBuild(backingOff, currentBuild = 7103))
    }

    // ── the durable form keeps both shapes readable ────────────────────────

    @Test
    fun `the build survives a round trip and a legacy line still reads`() {
        val state = OutboxRetryPolicy.RowState(
            attempts = 2,
            quarantined = true,
            reason = "rejected:no-message",
            build = 7103
        )
        val decoded = OutboxRetryPolicy.decode(
            OutboxRetryPolicy.encode(mapOf("sync_watch_history|p:x|1:5" to state))
        )
        assertEquals(state, decoded["sync_watch_history|p:x|1:5"])

        // The five-field line an older build wrote: no build, and its reason
        // must survive so the paste can still name the old cause.
        val legacy = OutboxRetryPolicy.decode("row_id\t2\t0\t1\trejected:cx8")
        val old = legacy["row_id"]
        assertTrue("a legacy parked row reads back", old != null && old.quarantined)
        assertEquals("rejected:cx8", old?.reason)
        assertEquals("and no build, which is what a requeue keys on", 0, old?.build)
    }
}
