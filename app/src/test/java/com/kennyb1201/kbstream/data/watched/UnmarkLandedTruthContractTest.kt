package com.kennyb1201.kbstream.data.watched

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Remove-landed truth wire pins: counts decide landing, only LANDED discharges
 * the parked entry, BingeCat purges covered adds, the drain is profile-scoped,
 * tombstones fail closed, and a stale anime settlement cannot delete an unmark.
 */
class UnmarkLandedTruthContractTest {

    private val watched = source("com/kennyb1201/kbstream/data/watched/WatchedStatusRepository.kt")
    private val drain = source("com/kennyb1201/kbstream/data/trackers/PendingTrackerRemovesDrain.kt")
    private val store = source("com/kennyb1201/kbstream/data/trackers/PendingTrackerRemovesStore.kt")
    private val bingecat = source("com/kennyb1201/kbstream/data/bingecat/BingeCatRepository.kt")
    private val bingecatWrites = source("com/kennyb1201/kbstream/data/bingecat/BingeCatHistoryWrites.kt")
    private val simkl = source("com/kennyb1201/kbstream/data/simkl/SimklHistoryWrites.kt")
    private val mdblist = source("com/kennyb1201/kbstream/data/mdblist/MdbListClient.kt")
    private val trakt = source("com/kennyb1201/kbstream/data/trakt/TraktRepository.kt")
    private val supabase = source("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
    private val queue = source("com/kennyb1201/kbstream/data/library/TasteRatingQueue.kt")
    private val submission = source("com/kennyb1201/kbstream/data/library/TasteRatingSubmission.kt")

    @Test
    fun `bingecat remove lands only on zero unresolved and invalidates only then`() {
        val remove = bingecat.substringAfter("private suspend fun submitRemoveOutcome(")
            .substringBefore("internal suspend fun purgePendingHistoryForRemove(")
        assertTrue(remove.contains("TrackerRemoveResponseRules.resultFromCounts(deletedTotal, unresolved)"))
        assertTrue(remove.contains("if (result.isLanded)"))
        val landed = remove.substringAfter("if (result.isLanded) {").substringBefore("} else {")
        assertTrue(landed.contains("forgetSnapshot()"))
        assertTrue(landed.contains("forgetWatchedHistory()"))
        assertFalse(
            "an unresolved remove must not force the fresh read that re-ticks",
            remove.substringAfter("} else {").contains("forgetWatchedHistory()") ||
                remove.substringAfter("} else {").contains("forgetSnapshot()")
        )
        assertTrue(remove.contains("TrackerRemoveOutcome.NOT_CONFIGURED"))
        assertTrue(remove.contains("TrackerRemoveOutcome.REFUSED"))
        assertTrue(remove.contains("TrackerRemoveOutcome.FAILED"))
    }

    @Test
    fun `bingecat purges covered queued adds at issue time for every remove verb`() {
        val purgeCalls = Regex("purgePendingHistoryForRemove\\(").findAll(bingecatWrites).count()
        assertTrue("every BingeCat remove verb purges covered adds", purgeCalls >= 4)
        assertTrue(bingecat.contains("pendingHistory.purgeCovered("))
        assertTrue(watched.contains("bingeCat.purgePendingHistoryForRemove("))
        assertTrue(watched.contains("bingecat.purgePendingHistoryForRemove("))
        assertTrue(watched.contains("binge.purgePendingHistoryForRemove("))
    }

    @Test
    fun `every leg parses counts and only landed discharges parked entries`() {
        listOf(simkl, mdblist, trakt).forEach { leg ->
            assertTrue(leg.contains("TrackerRemoveResponseRules.resultFromBody("))
            assertTrue(leg.contains("trackerRemoveHttpFailure("))
        }
        assertTrue(drain.contains("TrackerRemoveOutcome.LANDED -> {"))
        assertTrue(drain.contains("PendingTrackerRemovesStore.removeEntry(app, entry)"))
        assertTrue(watched.contains("TrackerRemoveOutcome.LANDED -> {"))
        assertTrue(watched.contains("PendingTrackerRemovesStore.removeEntry(context, parked)"))
        val landedDrain = drain.substringAfter("TrackerRemoveOutcome.LANDED -> {")
            .substringBefore("TrackerRemoveOutcome.FAILED -> {")
        assertTrue(landedDrain.contains("clearStampIfSettled(app, entry)"))
        val failedDrain = drain.substringAfter("TrackerRemoveOutcome.FAILED -> {")
            .substringBefore("TrackerRemoveOutcome.UNRESOLVED -> {")
        assertFalse(failedDrain.contains("clearStampIfSettled"))
    }

    @Test
    fun `unresolved keeps the entry on slow retry and give-up retains diagnostics`() {
        val unresolved = drain.substringAfter("TrackerRemoveOutcome.UNRESOLVED -> {")
            .substringBefore("TrackerRemoveOutcome.NOT_CONFIGURED -> {")
        assertTrue(unresolved.contains("PendingTrackerRemovesStore.markUnresolved"))
        val spent = drain.substringAfter("if (PendingTrackerRemoveRules.isSpent(entry)) {")
            .substringBefore("val transientHold")
        assertTrue(spent.contains("PendingTrackerRemovesStore.giveUp(app, entry, now"))
        assertFalse("give-up must not lift the explicit-unmark stamp", spent.contains("clearStampIfSettled"))
        assertTrue(store.contains("abandoned"))
        assertTrue(store.contains("tracker-removes-gaveup"))
        assertTrue(store.contains("stamp=retained"))
        assertTrue(store.contains("outcome="))
        assertTrue(store.contains("detail="))
    }

    @Test
    fun `drain and stamp settling are scoped to the entry profile`() {
        assertTrue(drain.contains("if (entry.profileId != profileAtStart) continue"))
        assertTrue(drain.contains("val transientHold = entry.holdUntil > now"))
        assertTrue(bingecat.contains("val readyForWrites = isConfigured() && hasToken()"))
        val stamp = drain.substringAfter("private fun clearStampIfSettled(")
            .substringBefore("private suspend fun send(")
        assertTrue(stamp.contains("other.profileId == entry.profileId"))
        assertTrue(stamp.contains("!other.isReadd"))
    }

    @Test
    fun `history tombstone read fails closed while signed out stays empty`() {
        assertTrue(supabase.contains("Map<String, Long>?"))
        assertTrue(supabase.contains("cloudHistoryTombstones(pid) ?: return false"))
        assertTrue(supabase.contains("if (client == null) return emptyMap()"))
        val tombstones = supabase.substringAfter("private suspend fun cloudHistoryTombstones(")
            .substringBefore("private suspend fun pushWatched(")
        assertFalse(tombstones.contains("safe fallback"))
        assertTrue(supabase.contains("Fail closed"))
        assertTrue("marker LWW stays unchanged in this relay", supabase.contains("WatchedMarkerRules.shouldPush"))
    }

    @Test
    fun `a stale in-flight anime answer settles only the exact sent row`() {
        assertTrue(queue.contains("current.pending.filterNot { sameQueuedVersion(it, entry) }"))
        assertTrue(queue.contains("if (sameQueuedVersion(it, entry)) updated else it"))
        assertFalse(
            "settlement must not match a newer coalesced unmark by target",
            queue.contains("current.pending.filterNot { it.sameTargetAs(entry) }")
        )
        assertTrue(submission.contains("drainAgain.set(true)"))
        assertTrue(submission.contains("} while (drainAgain.get())"))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
