package com.kennyb1201.kbstream.data.debrid

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One resolve per key at a time (spec F1).
 *
 * The pre-mint and the walk ask for the same hash seconds apart, so the second
 * ask must join the first. This pins both halves of that: one caller runs the
 * block while the others wait for its answer, and an ABANDONED run (its owner
 * was cancelled) is not mistaken for a failed resolve by a caller that is still
 * alive.
 */
class TorBoxSingleFlightTest {

    @Test
    fun `a second caller joins the run instead of starting one`() = runBlocking {
        val flight = TorBoxSingleFlight<String>()
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        var runs = 0
        val first = async {
            flight.run("hash") { runs++; started.complete(Unit); gate.await(); "link" }
        }
        // The first caller owns the key before the second asks for it.
        started.await()
        val second = async { flight.run("hash") { runs++; "second" } }
        gate.complete(Unit)
        val a = first.await()
        val b = second.await()
        assertEquals("link", a.value)
        assertFalse("the first caller ran the block", a.joined)
        assertEquals("link", b.value)
        assertTrue("the second caller reused the answer", b.joined)
        assertEquals("one resolve, not two", 1, runs)
    }

    @Test
    fun `a finished run leaves nothing behind for the next caller`() = runBlocking {
        val flight = TorBoxSingleFlight<String>()
        val first = flight.run("hash") { "link" }
        assertFalse(first.joined)
        val second = flight.run("hash") { "again" }
        assertFalse("a completed run is not an in-flight one", second.joined)
        assertEquals("again", second.value)
    }

    @Test
    fun `a failure is the answer both callers get`() = runBlocking {
        val flight = TorBoxSingleFlight<String>()
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        var runs = 0
        val first = async {
            runCatching { flight.run("hash") { runs++; started.complete(Unit); gate.await(); error("boom") } }
        }
        started.await()
        val second = async {
            runCatching { flight.run("hash") { runs++; "second" } }
        }
        gate.complete(Unit)
        assertTrue(first.await().isFailure)
        assertTrue(second.await().isFailure)
        assertEquals("the failure was not retried inside the same flight", 1, runs)
    }

    @Test
    fun `an abandoned run lets the next caller take the key`() = runBlocking {
        val flight = TorBoxSingleFlight<String>()
        val started = CompletableDeferred<Unit>()
        val owner = launch {
            flight.run("hash") { started.complete(Unit); CompletableDeferred<String>().await() }
        }
        started.await()
        val joiner = async {
            flight.run("hash") { "second" }
        }
        owner.cancelAndJoin()
        val answer = joiner.await()
        assertEquals("the abandoned pre-mint is not a failed source", "second", answer.value)
        assertFalse(answer.joined)
    }
}
