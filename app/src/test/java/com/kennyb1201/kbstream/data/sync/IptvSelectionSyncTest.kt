package com.kennyb1201.kbstream.data.sync

import org.junit.Assert.assertEquals
import org.junit.Test

/** H2: per-item merge rules for favorites, hidden channels and hidden groups. */
class IptvSelectionSyncTest {

    @Test
    fun `concurrent adds on two devices both survive`() {
        val merged = IptvSelectionSync.mergeSet(
            localSet = setOf("phone-add"),
            localTimes = mapOf("phone-add" to 200L),
            remoteSet = setOf("tv-add"),
            remoteTimes = mapOf("tv-add" to 200L),
            remoteStamp = 200L
        )
        assertEquals(setOf("phone-add", "tv-add"), merged)
    }

    @Test
    fun `a local removal is not resurrected by a stale remote list`() {
        val merged = IptvSelectionSync.mergeSet(
            localSet = emptySet(),
            localTimes = mapOf("removed" to 300L),
            remoteSet = setOf("removed"),
            remoteTimes = mapOf("removed" to 100L),
            remoteStamp = 200L
        )
        assertEquals(emptySet<String>(), merged)
    }

    @Test
    fun `a newer remote removal wins over an older local add`() {
        val merged = IptvSelectionSync.mergeSet(
            localSet = setOf("item"),
            localTimes = mapOf("item" to 100L),
            remoteSet = emptySet(),
            remoteTimes = mapOf("item" to 300L),
            remoteStamp = 300L
        )
        assertEquals(emptySet<String>(), merged)
    }

    @Test
    fun `merged timestamps keep the newest tombstone on each side`() {
        val merged = IptvSelectionSync.mergeTimes(
            localTimes = mapOf("a" to 300L, "b" to 50L),
            remoteTimes = mapOf("a" to 100L, "b" to 200L, "c" to 200L)
        )
        assertEquals(mapOf("a" to 300L, "b" to 200L, "c" to 200L), merged)
    }
}
