package com.kennyb1201.kbstream.data.backup.setup

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One code, one generation, one import (release blocker spec 2026-12-11, F2).
 *
 * The concurrency case is the one that mattered in the field bug: two peers can
 * push at the same moment, and both used to pass the WAITING check. The CAS in
 * [SetupSessionRegistry.consume] is what makes the second one a named refusal.
 */
class SetupSessionTest {

    private val code = "K7QM-3XPD"
    private val device = "kb-4f19c2"

    private fun registry(): SetupSessionRegistry =
        SetupSessionRegistry(newGeneration = { java.util.UUID.randomUUID().toString() })

    @Test
    fun `parallel consume attempts yield exactly one winner`() {
        val sessions = registry()
        val begun = sessions.begin(code, device, System.currentTimeMillis())
        val attempts = 16
        val start = CountDownLatch(1)
        val wins = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(attempts)
        val results = java.util.Collections.synchronizedList(ArrayList<Any?>())
        repeat(attempts) {
            pool.submit {
                start.await()
                val result = sessions.consume(device, begun.generation, code)
                results += result
                if (result == null) wins.incrementAndGet()
            }
        }
        start.countDown()
        pool.shutdown()
        assertTrue("the pool finished", pool.awaitTermination(10, TimeUnit.SECONDS))
        assertEquals("exactly one caller claims the code", 1, wins.get())
        assertEquals(
            "everyone else is refused rather than crashed",
            attempts - 1,
            results.count { it == SetupPairingRules.Failure.REFUSED }
        )
        assertEquals(SetupSession.Phase.CLAIMED, sessions.current()?.phase)
    }

    @Test
    fun `an expired code never revives and a second use is refused`() {
        val sessions = registry()
        val begun = sessions.begin(code, device, 1_000L)
        assertEquals(
            "expired is named, not refused-as-wrong",
            SetupPairingRules.Failure.EXPIRED,
            sessions.consume(device, begun.generation, code, 1_000L + SetupPairingRules.TTL_MS)
        )
        assertEquals(
            "and it cannot be claimed afterwards",
            SetupPairingRules.Failure.EXPIRED,
            sessions.consume(device, begun.generation, code, 1_000L + SetupPairingRules.TTL_MS + 1L)
        )
        assertFalse(sessions.current()?.phase == SetupSession.Phase.CLAIMED)
    }

    @Test
    fun `regenerating invalidates the old generation`() {
        val sessions = registry()
        val first = sessions.begin(code, device, System.currentTimeMillis())
        val second = sessions.begin("ABCD-EFGH", device, System.currentTimeMillis())

        assertEquals(
            "the old code cannot be claimed after a new one is shown",
            SetupPairingRules.Failure.REFUSED,
            sessions.consume(device, first.generation, code)
        )
        assertNull(sessions.consume(device, second.generation, "ABCD-EFGH"))
        assertTrue(
            "a stale handler cannot land into the new session",
            run {
                sessions.landed(device, first.generation, "stale summary")
                sessions.current()?.summary.isNullOrEmpty()
            }
        )
        assertTrue(
            "nor fail it",
            run {
                sessions.failed(device, first.generation, SetupPairingRules.Failure.UNREADABLE)
                sessions.current()?.failure == null
            }
        )
    }

    @Test
    fun `five failed proofs burn the code`() {
        val sessions = registry()
        val begun = sessions.begin(code, device, System.currentTimeMillis())
        repeat(SetupWire.MAX_PROOF_FAILURES - 1) {
            sessions.recordFailedProof(device, begun.generation)
        }
        assertEquals(
            "four wrong proofs leave the code alive",
            SetupSession.Phase.WAITING,
            sessions.current()?.phase
        )
        sessions.recordFailedProof(device, begun.generation)
        assertEquals(
            "the fifth burns it",
            SetupSession.Phase.FAILED,
            sessions.current()?.phase
        )
        assertEquals(
            SetupPairingRules.Failure.TOO_MANY_ATTEMPTS,
            sessions.current()?.failure
        )
        assertEquals(
            "and a burned code cannot be claimed",
            SetupPairingRules.Failure.REFUSED,
            sessions.consume(device, begun.generation, code)
        )
    }

    @Test
    fun `the confirmation belongs to the claiming generation only`() {
        val sessions = registry()
        val begun = sessions.begin(code, device, System.currentTimeMillis())
        val confirm = SetupConfirm(
            senderName = "Pixel",
            fingerprint = "123456",
            profileName = "Dad",
            profileKids = false,
            scope = "profile",
            counts = SetupPairingRules.Counts(addons = 1),
            mismatch = null
        )
        assertNull(sessions.consume(device, begun.generation, code))
        assertTrue(sessions.markConfirm(device, begun.generation, confirm))
        assertEquals(SetupSession.Phase.CONFIRM, sessions.current()?.phase)
        assertEquals("123456", sessions.current()?.confirm?.fingerprint)

        sessions.landed(device, begun.generation, "Profile setup restored — 1 title.")
        assertEquals(SetupSession.Phase.DONE, sessions.current()?.phase)
        assertNull("the confirmation is cleared once applied", sessions.current()?.confirm)

        val newer = sessions.begin("ABCD-EFGH", device, System.currentTimeMillis())
        assertNotNull(sessions.current()?.generation)
        assertFalse(
            "a stale landed cannot rewrite a regenerated session",
            run {
                sessions.landed(device, begun.generation, "stale")
                sessions.current()?.summary == "stale"
            }
        )
        assertTrue(sessions.current()?.generation == newer.generation)
    }
}
