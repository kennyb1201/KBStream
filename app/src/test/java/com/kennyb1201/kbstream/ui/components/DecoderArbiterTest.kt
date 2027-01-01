package com.kennyb1201.kbstream.ui.components

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DecoderArbiterTest {

    @Test
    fun `the hero slot stays free while a background decode is running`() = runBlocking {
        val arbiter = DecoderArbiter(totalSlots = 2, reservedHeroSlots = 1)
        val releaseLower = CompletableDeferred<Unit>()
        val lowerStarted = CompletableDeferred<Unit>()
        val lower =
            launch(start = CoroutineStart.UNDISPATCHED) {
                decodeLower(arbiter, "rail", DecodePriority.RAIL) {
                    lowerStarted.complete(Unit)
                    releaseLower.await()
                }
            }
        lowerStarted.await()
        // One lower slot is busy; another lower request must wait...
        val secondLower = CompletableDeferred<Unit>()
        val waitingLower =
            launch(start = CoroutineStart.UNDISPATCHED) {
                decodeLower(arbiter, "prefetch", DecodePriority.PREFETCH) {
                    secondLower.complete(Unit)
                }
            }
        assertEquals(1, arbiter.waitingCountForTest())
        assertTrue("lower work is capped at one slot", !secondLower.isCompleted)

        // ...while the hero takes the reserved slot immediately.
        val heroRan = CompletableDeferred<Unit>()
        decodeLower(arbiter, "hero", DecodePriority.HERO) { heroRan.complete(Unit) }
        assertTrue("hero runs beside a lower decode", heroRan.isCompleted)

        releaseLower.complete(Unit)
        lower.join()
        withTimeout(1_000L) { waitingLower.join() }
        assertTrue(secondLower.isCompleted)
    }

    @Test
    fun `hero demand preempts lower work when every slot is busy`() = runBlocking {
        val arbiter = DecoderArbiter(totalSlots = 2, reservedHeroSlots = 1)
        val releaseLower = CompletableDeferred<Unit>()
        val lowerStarted = CompletableDeferred<Unit>()
        val lower =
            launch(start = CoroutineStart.UNDISPATCHED) {
                decodeLower(arbiter, "rail", DecodePriority.RAIL) {
                    lowerStarted.complete(Unit)
                    releaseLower.await()
                }
            }
        lowerStarted.await()
        // Fill the second slot with a hero, then ask for another hero.
        val heroOneRelease = CompletableDeferred<Unit>()
        val heroOneStarted = CompletableDeferred<Unit>()
        val heroOne =
            launch(start = CoroutineStart.UNDISPATCHED) {
                decodeLower(arbiter, "hero-draw", DecodePriority.HERO) {
                    heroOneStarted.complete(Unit)
                    heroOneRelease.await()
                }
            }
        heroOneStarted.await()
        val heroTwoRan = CompletableDeferred<Unit>()
        val heroTwo =
            launch(start = CoroutineStart.UNDISPATCHED) {
                decodeLower(arbiter, "hero-warm", DecodePriority.HERO) {
                    heroTwoRan.complete(Unit)
                }
            }
        withTimeout(1_000L) { lower.join() }
        assertTrue("lower decode was cancelled", lower.isCancelled)
        withTimeout(1_000L) { heroTwo.join() }
        assertTrue(heroTwoRan.isCompleted)
        assertEquals(1L, arbiter.preemptionsForTest())
        heroOneRelease.complete(Unit)
        heroOne.join()
        assertEquals(0, arbiter.activeCountForTest())
    }

    @Test
    fun `slot frees only when the cancelled decode has actually stopped`() = runBlocking {
        val arbiter = DecoderArbiter(totalSlots = 2, reservedHeroSlots = 1)
        val lowerStarted = CompletableDeferred<Unit>()
        val stopLower = CompletableDeferred<Unit>()
        val lower =
            launch(start = CoroutineStart.UNDISPATCHED) {
                decodeLower(arbiter, "rail", DecodePriority.RAIL) {
                    try {
                        lowerStarted.complete(Unit)
                        awaitCancellation()
                    } finally {
                        // A decode that is slow to stop after cancellation.
                        withContext(NonCancellable) { stopLower.await() }
                    }
                }
            }
        lowerStarted.await()
        val heroWaiting =
            launch(start = CoroutineStart.UNDISPATCHED) {
                decodeLower(arbiter, "hero", DecodePriority.HERO) {
                    // Hero could take the second slot; to force preemption
                    // occupy it with another non-hero first is impossible
                    // (lower cap 1), so just verify the step below.
                }
            }
        heroWaiting.join()

        // Step cancellation requests the stop...
        arbiter.beginStep("test-step")
        kotlinx.coroutines.yield()
        assertTrue("cancellation was requested", lower.isCancelled || lower.isCompleted)
        assertTrue(
            "the lower slot is still held while its finally has not unwound",
            arbiter.activeCountForTest() >= 1
        )
        stopLower.complete(Unit)
        withTimeout(1_000L) { lower.join() }
        assertEquals("slot is free only after the decode stopped", 0, arbiter.activeCountForTest())
        assertTrue(arbiter.stepCancelsForTest() >= 1L)
    }

    @Test
    fun `step cancellation covers rail and prefetch work only`() = runBlocking {
        val arbiter = DecoderArbiter(totalSlots = 2, reservedHeroSlots = 1)
        val releaseHero = CompletableDeferred<Unit>()
        val releasePrefetch = CompletableDeferred<Unit>()
        val heroStarted = CompletableDeferred<Unit>()
        val prefetchStarted = CompletableDeferred<Unit>()
        val hero =
            launch(start = CoroutineStart.UNDISPATCHED) {
                decodeLower(arbiter, "hero-draw", DecodePriority.HERO) {
                    heroStarted.complete(Unit)
                    releaseHero.await()
                }
            }
        val prefetch =
            launch(start = CoroutineStart.UNDISPATCHED) {
                decodeLower(arbiter, "episode-stills", DecodePriority.PREFETCH) {
                    prefetchStarted.complete(Unit)
                    releasePrefetch.await()
                }
            }
        heroStarted.await()
        prefetchStarted.await()
        arbiter.beginStep("test-step")
        withTimeout(1_000L) { prefetch.join() }
        assertTrue("prefetch child was cancelled by the step", prefetch.isCancelled)
        assertTrue("hero draw is not cancelled by the step", !hero.isCancelled)
        releaseHero.complete(Unit)
        hero.join()
        assertTrue(releasePrefetch.isCompleted || prefetch.isCancelled)
        assertEquals(0, arbiter.activeCountForTest())
    }

    private suspend fun decodeLower(
        arbiter: DecoderArbiter,
        producer: String,
        priority: DecodePriority,
        block: suspend () -> Unit
    ) {
        arbiter.withSlot(producer, priority, block)
    }
}
