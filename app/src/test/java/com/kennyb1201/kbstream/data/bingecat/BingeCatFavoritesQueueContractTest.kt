package com.kennyb1201.kbstream.data.bingecat

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The favorites queue as WIRING (spec 2026-11-29, audit G11).
 *
 * The failure this closes is invisible by construction: the thumb paints the local
 * signal whether BingeCat answered or not, so a failed add or remove left no trace
 * anywhere the viewer could see. The queue makes it durable, and this pins the
 * parts a JVM test cannot run - what queues a write, what does not, that a replay is
 * gated and bounded, that a 429 spends no attempt, that disconnect empties it, and
 * that the doors are the app's own busy moments rather than a poll.
 *
 * [BingeCatFavoritesQueueRulesTest] covers the arithmetic.
 */
class BingeCatFavoritesQueueContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private val repository
        get() = source("com/kennyb1201/kbstream/data/bingecat/BingeCatRepository.kt")
    private val queue
        get() = source("com/kennyb1201/kbstream/data/bingecat/BingeCatFavoritesQueue.kt")
    private val rules
        get() = source("com/kennyb1201/kbstream/data/bingecat/BingeCatFavoritesQueueRules.kt")
    private val tasteAdds
        get() = source("com/kennyb1201/kbstream/ui/components/TasteAdds.kt")
    private val worker
        get() = source("com/kennyb1201/kbstream/work/BingeCatFavoritesDrainWorker.kt")
    private val app
        get() = source("com/kennyb1201/kbstream/MainApplication.kt")
    private val home
        get() = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
    private val diagnostics
        get() = source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")

    // ── what queues a write ─────────────────────────────────────────────

    @Test
    fun `the thumbs' leg queues only an ATTEMPTED failure`() {
        assertTrue(
            "the Boolean is captured, not thrown away",
            tasteAdds.contains("val landed = when (leg) {") &&
                tasteAdds.contains("if (!landed) enqueueFailedFavoritesLeg(")
        )
        assertTrue(
            "and a landed write, or one the gate skipped, queues nothing",
            tasteAdds.contains("Leg.NONE -> true")
        )
        assertTrue(
            "the queued entry names the mapped profile read at queue time",
            tasteAdds.contains("val mapped = repository.mappedProfileId() ?: return") &&
                tasteAdds.contains("mappedProfileId = mapped")
        )
        assertTrue(
            "and the press asks for a drain, so an offline thumb retries soon",
            tasteAdds.contains("BingeCatFavoritesQueue.requestDrain(context)")
        )
    }

    @Test
    fun `the local signal path is untouched`() {
        assertTrue(
            "the store write still happens first and is what the thumb paints",
            tasteAdds.contains("val stored = if (next == null)") &&
                tasteAdds.contains("if (stored) launchFavoritesLeg(")
        )
        assertFalse(
            "no pending marker, no third thumb state",
            tasteAdds.contains("isPending") || tasteAdds.contains("pendingFavorite")
        )
        assertTrue(
            "and the paint still re-reads membership after a leg",
            tasteAdds.contains("revision += 1")
        )
    }

    // ── the drain ───────────────────────────────────────────────────────

    @Test
    fun `the drain re-checks every gate before it sends anything`() {
        val pass = repository.substringAfter("private suspend fun flushPendingFavoritesOnce()")
            .substringBefore("fun schedulePendingFavoritesFlush()")
        assertTrue("legacy door absent", repository.contains("fun schedulePendingFavoritesFlush()"))
        assertTrue("ready/mapped/scope", pass.contains("if (!canFavorite()) return 0"))
        assertTrue("mapped", pass.contains("val mapped = mappedProfileId() ?: return 0"))
        assertTrue("park", pass.contains("if (bingeCatWriteParkMs() > 0L) return 0"))
        assertTrue(
            "oldest first, and only this mapping's entries",
            pass.contains("BingeCatFavoritesQueue.usable(")
        )
    }

    @Test
    fun `membership is re-read, which is what makes a replayed REMOVE safe`() {
        val pass = repository.substringAfter("private suspend fun flushPendingFavoritesOnce()")
        assertTrue(
            "the account is asked before the write",
            pass.contains("favoritesMembership(")
        )
        assertTrue(
            "an add that is already there drops",
            pass.contains("direction == BingeCatFavoriteDirection.ADD && membership == true")
        )
        assertTrue(
            "and a remove whose title is already gone drops",
            pass.contains("direction == BingeCatFavoriteDirection.REMOVE && membership == false")
        )
        val membership = repository.substringAfter("private fun favoritesMembership(")
            .substringBefore("fun isReady()")
        assertTrue(
            "only a REAL snapshot for this profile and mapping answers - a cold cache is UNKNOWN",
            membership.contains("val snapshot = cached ?: return null") &&
                membership.contains("if (snapshot.mappedId != mapped) return null") &&
                membership.contains("if (snapshot.profileId != active) return null")
        )
    }

    @Test
    fun `a 429 park spends no attempt, and one failure ends the pass`() {
        val pass = repository.substringAfter("private suspend fun flushPendingFavoritesOnce()")
            .substringBefore("fun schedulePendingFavoritesFlush()")
        val parkIndex = pass.indexOf("val parkMs = bingeCatWriteParkMs()")
        assertTrue("the park is re-read after a false", parkIndex >= 0)
        val afterFailureAnswers = pass.substring(parkIndex)
        val parkBranch = afterFailureAnswers.indexOf("if (parkMs > 0L)")
        val attemptInFailureBranch = afterFailureAnswers.indexOf("BingeCatFavoritesQueue.markAttempt(")
        assertTrue("the park branch exists", parkBranch >= 0)
        assertTrue(
            "the attempt is counted only after the park says no",
            attemptInFailureBranch > parkBranch
        )
        assertTrue(
            "parked: no attempt, and a wake for the remaining park",
            afterFailureAnswers.contains("wakeAtMs = minOf(wakeAtMs, now + parkMs)") &&
                afterFailureAnswers.substring(parkBranch, attemptInFailureBranch).contains("break")
        )
        assertTrue(
            "one failure ends the pass rather than hammering the leg",
            afterFailureAnswers.substring(attemptInFailureBranch).contains("break")
        )
        assertTrue(
            "the cap drops with its reason recorded",
            queue.contains("gave up after") && queue.contains("failure = Failure(")
        )
    }

    @Test
    fun `a landed write drops its entry, and the cache is dropped with it`() {
        val pass = repository.substringAfter("private suspend fun flushPendingFavoritesOnce()")
        assertTrue(
            "the entry goes",
            pass.contains("BingeCatFavoritesQueue.removeEntry(app, entry)")
        )
        assertTrue(
            "and the snapshot the membership read used is dropped by the write itself" +
                " (submitListWrite's success path), so the next paint re-reads",
            repository.contains("if (add) savedAddLanded(result.body) else true") &&
                repository.contains("forgetCache()")
        )
    }

    @Test
    fun `the wake is a one-shot worker, never a poll`() {
        assertTrue(
            "unique name, REPLACE, network-gated, one shot",
            worker.contains("const val WORK_NAME = \"bingecat_favorites_drain\"") &&
                worker.contains("ExistingWorkPolicy.REPLACE") &&
                worker.contains("NetworkType.CONNECTED")
        )
        assertFalse(
            "never retry(): a retry loops straight back into a park",
            worker.contains("return Result.retry()") || worker.contains("Result.retry() }")
        )
        assertTrue(
            "and it answers success on failure, so the queue - not WorkManager - decides",
            worker.contains("Result.success()")
        )
        assertTrue(
            "and it only runs the ordinary drain, whose gates decide",
            worker.contains("flushPendingFavorites()")
        )
        assertFalse(
            "no polling anywhere in the queue",
            queue.contains("while (true)") || queue.contains("Timer(") || queue.contains("scheduleAtFixedRate")
        )
    }

    // ── the doors ───────────────────────────────────────────────────────

    @Test
    fun `the four doors and the reconnect drain are wired`() {
        assertTrue(
            "app start",
            app.contains("schedulePendingFavoritesFlush()")
        )
        assertTrue(
            "Home resume - NOT refreshAllHomeData, which has no production caller",
            home.substringAfter("fun onHomeResumed()").substringBefore("loadRails(")
                .contains("schedulePendingFavoritesFlush()")
        )
        assertTrue(
            "profile switch: the switch observer drains AFTER the switch has landed",
            home.substringAfter("// And BingeCat's favorites queue")
                .substringBefore("private fun observeAddonChanges")
                .contains("schedulePendingFavoritesFlush()")
        )
        assertTrue(
            "a fresh grant (re)connecting drains ...",
            repository.substringAfter("store.save(token)")
                .substringBefore("BingeCatPollResult(BingeCatDeviceFlowRules.Poll.APPROVED)")
                .contains("schedulePendingFavoritesFlush()")
        )
        assertTrue(
            "... and so does storing a mapping, which is what makes a write addressable",
            repository.substringAfter("fun setMappedProfile(")
                .substringBefore("fun disconnect(")
                .contains("schedulePendingFavoritesFlush()")
        )
    }

    @Test
    fun `disconnect empties the queue`() {
        val disconnect = repository.substringAfter("suspend fun disconnect()")
            .substringBefore("suspend fun ")
        assertTrue(
            "the grant is gone, so the queued writes go with it",
            disconnect.contains("BingeCatFavoritesQueue.clearAll(")
        )
        assertTrue(
            "and clearing is the whole operation: the queue is single-tracker",
            queue.contains("fun clearAll(context: Context): Int") &&
                queue.contains("write(app, current.copy(pending = emptyList()))")
        )
    }

    @Test
    fun `diagnostics can see depth and the last give-up`() {
        assertTrue(
            "one line, next to the completion queues",
            diagnostics.contains("BingeCatFavoritesQueue.statusLine(app)")
        )
        assertTrue(
            "with the park, the depth and the recorded cause",
            queue.contains("queued=") && queue.contains("last drain error")
        )
    }

    // ── the storage shape ───────────────────────────────────────────────

    @Test
    fun `storage is the house blob, per profile, refusing to write over a broken one`() {
        assertTrue(
            "the spec's own names",
            queue.contains("kbstream_bingecat_favorites_queue") &&
                queue.contains("bingecat_favorites_queue_v1")
        )
        assertTrue(
            "profile-namespaced",
            queue.contains("ProfileStorage.prefsName(")
        )
        assertTrue(
            "corrupt blob: serve the last good copy, refuse the write",
            queue.contains("lastGood[") && queue.contains("readOrNull(") &&
                queue.contains("refusing to write")
        )
    }

    @Test
    fun `the entry carries only what a replay needs`() {
        listOf(
            "mappedProfileId",
            "direction",
            "mediaType",
            "isMovie",
            "imdbId",
            "tmdbId",
            "queuedAtMs",
            "attempts",
            "lastAttemptAt",
            "lastError"
        ).forEach { field ->
            assertTrue(
                "BingeCatPendingFavorite must carry $field",
                rules.contains("val $field:")
            )
        }
        assertEquals(
            "and the key is the spec's: mediaType|imdbId|tmdbId",
            1,
            rules.split("fun key(mediaType: String, imdbId: String?, tmdbId: Int?): String")
                .size - 1
        )
    }
}
