package com.kennyb1201.kbstream.data.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** B5: a timed-out lane waiter returns its permit and does not cancel the owner. */
class PriorityLaneGateTimeoutTest {

    @Test
    fun `timed out waiter leaks no permit and owner fetch is not cancelled`() {
        runBlocking {
            val gate = PriorityLaneGate(permits = 1)
            val acquired = CompletableDeferred<Unit>()
            val releaseOwner = CompletableDeferred<Unit>()
            var ownerFinished = false
            val owner = launch {
                gate.withPermit(TmdbLane.ON_SCREEN) {
                    acquired.complete(Unit)
                    releaseOwner.await()
                    ownerFinished = true
                }
            }
            acquired.await()
            val waitResult = withTimeoutOrNull(40L) {
                gate.withPermit(TmdbLane.PINNED) { 1 }
            }
            assertNull("waiter times out instead of waiting forever", waitResult)
            assertFalse(ownerFinished)
            releaseOwner.complete(Unit)
            owner.join()
            assertTrue(ownerFinished)
            val next = withTimeout(1_000L) {
                gate.withPermit(TmdbLane.PINNED) { 2 }
            }
            assertEquals(2, next)
        }
    }

    @Test
    fun `cancelled queued waiter hands nothing away`() {
        runBlocking {
            val gate = PriorityLaneGate(permits = 1)
            val acquired = CompletableDeferred<Unit>()
            val releaseOwner = CompletableDeferred<Unit>()
            val owner = launch {
                gate.withPermit(TmdbLane.ON_SCREEN) {
                    acquired.complete(Unit)
                    releaseOwner.await()
                }
            }
            acquired.await()
            val waiter = launch {
                gate.withPermit(TmdbLane.BACKGROUND) { 99 }
            }
            yield()
            waiter.cancel()
            yield()
            releaseOwner.complete(Unit)
            owner.join()
            val next = withTimeout(1_000L) {
                gate.withPermit(TmdbLane.PINNED) { 3 }
            }
            assertEquals(3, next)
        }
    }
}
