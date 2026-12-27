package com.kennyb1201.kbstream.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D5: per-group order merge (newest wins, tombstones, convergence). */
class IptvGroupOrderSyncTest {

    @Test
    fun `order becomes per-group ranks and applies deterministically`() {
        val state = IptvGroupOrderSync.fromOrder(
            listOf("Sports", "News", "  SPORTS ", "Movies"),
            at = 100L
        )
        assertEquals(listOf("sports", "news", "movies"), state.entries.keys.toList())
        assertEquals(listOf("sports", "news", "movies"), IptvGroupOrderSync.applyOrder(state))
        assertEquals(100L, state.entries.getValue("sports").at)
        assertEquals(0, state.entries.getValue("sports").rank)
        assertEquals(2, state.entries.getValue("movies").rank)
    }

    @Test
    fun `two device concurrent reorders converge`() {
        val base = IptvGroupOrderSync.fromOrder(
            listOf("Sports", "News", "Movies", "Kids"),
            at = 100L
        )
        // Device A moves Sports below News at t=200.
        val deviceA = IptvGroupOrderSync.fromOrder(
            listOf("News", "Sports", "Movies", "Kids"),
            at = 200L,
            previous = base
        )
        // Device B moves Movies above Sports at t=300.
        val deviceB = IptvGroupOrderSync.fromOrder(
            listOf("Movies", "Sports", "News", "Kids"),
            at = 300L,
            previous = base
        )
        val onA = IptvGroupOrderSync.merge(deviceA, deviceB)
        val onB = IptvGroupOrderSync.merge(deviceB, deviceA)
        assertEquals(onA, onB)
        assertEquals(
            listOf("movies", "sports", "news", "kids"),
            IptvGroupOrderSync.applyOrder(onA)
        )
    }

    @Test
    fun `removal tombstone is not resurrected by an older present entry`() {
        val older = IptvGroupOrderSync.fromOrder(listOf("Sports", "News"), at = 100L)
        // Device B removed Sports at t=200 and kept only News.
        val newer = IptvGroupOrderSync.fromOrder(listOf("News"), at = 200L, previous = older)
        val removed = newer.entries.getValue("sports")
        assertTrue(removed.removed)
        assertFalse(IptvGroupOrderSync.applyOrder(newer).contains("sports"))

        val merged = IptvGroupOrderSync.merge(newer, older)
        assertTrue(merged.entries.getValue("sports").removed)
        assertEquals(listOf("news"), IptvGroupOrderSync.applyOrder(merged))

        val reverse = IptvGroupOrderSync.merge(older, newer)
        assertTrue(reverse.entries.getValue("sports").removed)
        assertEquals(listOf("news"), IptvGroupOrderSync.applyOrder(reverse))
    }

    @Test
    fun `equal stamps prefer tombstone then lower rank`() {
        val present = IptvGroupOrderSync.State(
            mapOf("sports" to IptvGroupOrderSync.Entry(rank = 0, at = 50L, removed = false))
        )
        val gone = IptvGroupOrderSync.State(
            mapOf("sports" to IptvGroupOrderSync.Entry(rank = Int.MAX_VALUE, at = 50L, removed = true))
        )
        assertTrue(IptvGroupOrderSync.merge(present, gone).entries.getValue("sports").removed)
        assertTrue(IptvGroupOrderSync.merge(gone, present).entries.getValue("sports").removed)

        val rankZero = IptvGroupOrderSync.State(
            mapOf("a" to IptvGroupOrderSync.Entry(rank = 0, at = 50L))
        )
        val rankTwo = IptvGroupOrderSync.State(
            mapOf("a" to IptvGroupOrderSync.Entry(rank = 2, at = 50L))
        )
        assertEquals(0, IptvGroupOrderSync.merge(rankZero, rankTwo).entries.getValue("a").rank)
        assertEquals(0, IptvGroupOrderSync.merge(rankTwo, rankZero).entries.getValue("a").rank)
    }

    @Test
    fun `state round trips through json and legacy order`() {
        val state = IptvGroupOrderSync.fromOrder(listOf("News", "Sports", "", "News"), at = 9L)
        val decoded = IptvGroupOrderSync.decode(IptvGroupOrderSync.encode(state))
        assertNotNull(decoded)
        val decodedState = decoded!!
        assertEquals(state, decodedState)
        assertEquals("ungrouped", decodedState.entries.keys.first { it == "ungrouped" })
        assertEquals(
            listOf("news", "sports", "ungrouped"),
            IptvGroupOrderSync.applyOrder(decodedState)
        )
        val legacy = IptvGroupOrderSync.stateFromLegacy(
            IptvGroupOrderSync.encodeLegacyOrder(listOf("Sports", "News"))
        )
        assertEquals(listOf("sports", "news"), IptvGroupOrderSync.applyOrder(legacy))
        assertEquals(0L, legacy.newestAt)
    }
}
