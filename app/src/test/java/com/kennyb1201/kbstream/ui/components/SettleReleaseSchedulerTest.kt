package com.kennyb1201.kbstream.ui.components

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettleReleaseSchedulerTest {

    @Test
    fun `hero releases first and lower work follows in priority order`() = runBlocking {
        val scheduler =
            SettleReleaseScheduler(frameMs = { 4L }, workUnitMs = 4L)
        val order = java.util.Collections.synchronizedList(mutableListOf<String>())
        val jobs =
            listOf(
                async(start = CoroutineStart.UNDISPATCHED) {
                    scheduler.await("rail", SettlePriority.RAIL)
                    order += "rail"
                },
                async(start = CoroutineStart.UNDISPATCHED) {
                    scheduler.await("background", SettlePriority.BACKGROUND)
                    order += "background"
                },
                async(start = CoroutineStart.UNDISPATCHED) {
                    scheduler.await("visible", SettlePriority.VISIBLE)
                    order += "visible"
                },
                async(start = CoroutineStart.UNDISPATCHED) {
                    scheduler.await("hero", SettlePriority.HERO)
                    order += "hero"
                }
            )
        jobs.awaitAll()
        assertEquals("hero", order.first())
        assertEquals(4L, scheduler.releasedForTest())
        assertTrue("hero releases then visible/rails", order.indexOf("hero") < order.indexOf("visible"))
        assertTrue(order.indexOf("visible") < order.indexOf("rail"))
        assertTrue(order.indexOf("rail") < order.indexOf("background"))
    }

    @Test
    fun `a burst is staggered across ticks rather than released in one herd`() = runBlocking {
        val scheduler =
            SettleReleaseScheduler(frameMs = { 4L }, workUnitMs = 4L)
        val jobs =
            (1..8).map { i ->
                async(start = CoroutineStart.UNDISPATCHED) {
                    scheduler.await("pass-$i", SettlePriority.RAIL)
                }
            }
        jobs.awaitAll()
        assertTrue(
            "all deferred work completes idle",
            scheduler.releasedForTest() == 8L
        )
        assertTrue(
            "eight deferred passes take more than one release tick",
            scheduler.staggerTicksForTest() > 1L
        )
        assertEquals(
            "frame 4ms / work unit 4ms = one release per tick",
            1,
            scheduler.budgetPerTick()
        )
    }

    @Test
    fun `budget grows with frame time and never drops below one`() {
        val sixteen = SettleReleaseScheduler(frameMs = { 16L }, workUnitMs = 4L)
        val slow = SettleReleaseScheduler(frameMs = { 33L }, workUnitMs = 4L)
        val tiny = SettleReleaseScheduler(frameMs = { 1L }, workUnitMs = 4L)
        assertEquals(4, sixteen.budgetPerTick())
        assertEquals(9, slow.budgetPerTick())
        assertEquals(1, tiny.budgetPerTick())
    }

    @Test
    fun `lower work cannot starve behind an endless hero stream`() = runBlocking {
        val scheduler =
            SettleReleaseScheduler(
                frameMs = { 1L },
                workUnitMs = 1L,
                nowMs = { System.nanoTime() / 1_000_000L }
            )
        val released = java.util.concurrent.atomic.AtomicBoolean(false)
        val rail =
            async(start = CoroutineStart.UNDISPATCHED) {
                scheduler.await("starving-rail", SettlePriority.RAIL)
                released.set(true)
            }
        // Keep a stream of hero work queued; aging must still let the rail out.
        val heroes =
            (1..6).map {
                async(start = CoroutineStart.UNDISPATCHED) {
                    scheduler.await("hero-$it", SettlePriority.HERO)
                }
            }
        rail.await()
        heroes.awaitAll()
        assertTrue("rail released behind hero hero stream", released.get())
    }
}
