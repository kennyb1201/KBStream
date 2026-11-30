package com.kennyb1201.kbstream.data.mdblist

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MDBList's history pushes queue what they could not deliver, the queue waits out
 * the 429 park, and an unmark takes back what it undoes (spec 2026-11-29, audit
 * G10 F2/F3/F4).
 *
 * The audit finding these pin: `pushWatched/pushWatchedShow/pushWatchedEpisodes`
 * returned the POST's `isSuccessful` with nothing durable behind it, so a
 * completion written while MDBList was offline or parked was lost with the
 * session. The queue had to distinguish "MDBList refused this" from "this never
 * reached MDBList" - that distinction is [MdbListWriteOutcome], and a push that
 * collapses it back to a boolean is the defect returning.
 */
class MdbListCompletionQueueContractTest {

    private companion object {
        const val CLIENT = "com/kennyb1201/kbstream/data/mdblist/MdbListClient.kt"
        const val QUEUE = "com/kennyb1201/kbstream/data/mdblist/MdbListCompletionQueue.kt"
        const val RULES = "com/kennyb1201/kbstream/data/mdblist/MdbListCompletionQueueRules.kt"
        const val DIAGNOSTICS = "com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"
        const val APPLICATION = "com/kennyb1201/kbstream/MainApplication.kt"
        const val HOME = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
    }

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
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

    private fun occurrences(haystack: String, needle: String): Int {
        var count = 0
        var index = haystack.indexOf(needle)
        while (index >= 0) {
            count++
            index = haystack.indexOf(needle, index + needle.length)
        }
        return count
    }

    /** The text from [start] to the end of the file. */
    private fun tail(text: String, start: String): String {
        val from = text.indexOf(start)
        assertTrue("marker missing: $start", from >= 0)
        return text.substring(from)
    }

    private fun region(text: String, start: String, end: String): String {
        val from = text.indexOf(start)
        assertTrue("marker missing: $start", from >= 0)
        val to = text.indexOf(end, from + start.length)
        assertTrue("marker missing after $start: $end", to >= 0)
        return text.substring(from, to)
    }

    @Test
    fun `all three episode and movie pushes queue a write that did not land`() {
        val client = source(CLIENT)
        val push = region(client, "suspend fun pushWatched(\n", "suspend fun pushWatchedShow(")
        val show = region(client, "suspend fun pushWatchedShow(", "suspend fun pushWatchedEpisodes(")
        val episodes =
            region(client, "suspend fun pushWatchedEpisodes(", "suspend fun removeWatchedEpisodes(")

        assertTrue("an episode/movie push must queue", push.contains("queueCompletion("))
        assertTrue("a whole-show push must queue", show.contains("queueCompletion("))
        assertTrue("a batch push must queue", episodes.contains("queueCompletion("))
        assertTrue(
            "every push must be able to switch queueing off for a replay",
            push.contains("queueWhenRetryable: Boolean = true") &&
                show.contains("queueWhenRetryable: Boolean = true") &&
                episodes.contains("queueWhenRetryable: Boolean = true")
        )
    }

    @Test
    fun `a push answers what happened, not just whether it landed`() {
        val client = source(CLIENT)
        val outcome = region(client, "private suspend fun postSyncOutcome(", "/**")

        assertTrue(
            "MDBList's own no is not a failure",
            outcome.contains("MdbListWriteOutcome.REFUSED")
        )
        assertTrue(
            "a 429 (and the interceptor's own budget refusal) is a park, so retryable",
            outcome.contains("code == 429") && outcome.contains("MDBLIST_LOCAL_BUDGET_CODE")
        )
        assertTrue("a 5xx is retryable", outcome.contains("code >= 500"))
        assertTrue(
            "a transport failure is an exception, and it is retryable",
            outcome.contains("getOrDefault(MdbListWriteOutcome.RETRYABLE)")
        )
        assertTrue(
            "the old boolean form still answers for every other caller",
            client.contains("): Boolean = postSyncOutcome(")
        )
        assertFalse(
            "the movie/episode push must go through it, not its own OkHttp call",
            region(client, "suspend fun pushWatched(\n", "suspend fun pushWatchedShow(")
                .contains("newCall")
        )
    }

    @Test
    fun `an unmark cancels its queued pushes and is never queued itself`() {
        val client = source(CLIENT)
        val removeEpisodes =
            region(client, "suspend fun removeWatchedEpisodes(", "suspend fun removeWatched(")
        val remove = region(client, "suspend fun removeWatched(", "suspend fun removeWatchedShow(")
        val removeShow = tail(client, "suspend fun removeWatchedShow(")

        assertTrue(removeEpisodes.contains("kind = MdbListCompletionKind.PUSH_EPISODES"))
        assertTrue(remove.contains("MdbListCompletionKind.PUSH_MOVIE"))
        assertTrue(removeShow.contains("kind = MdbListCompletionKind.PUSH_SHOW"))

        assertFalse("a removal must never be queued", removeEpisodes.contains("queueCompletion("))
        assertFalse("a removal must never be queued", remove.contains("queueCompletion("))
        assertFalse("a removal must never be queued", removeShow.contains("queueCompletion("))
    }

    @Test
    fun `the drain waits out the park and replays through the push`() {
        val queue = source(QUEUE)

        assertTrue(
            "the 429 park is read before the pass and again after a 429",
            occurrences(queue, "localPauseMs(") >= 2
        )
        assertTrue(
            "the replay goes through the impl, so the budget guard applies",
            queue.contains("MdbListClient.replayQueuedCompletion")
        )
        assertEquals(
            "each kind replays with queueing off",
            3,
            occurrences(source(CLIENT), "queueWhenRetryable = false")
        )
        assertTrue(
            "a parked day waits, it does not spend attempts",
            queue.contains("drain held: MDBList parked")
        )
        assertTrue(
            "a spent daily allowance is waited out too, not walked into",
            queue.contains("isLocalBudgetSpent")
        )
    }

    @Test
    fun `the queue is drained on app start and on Home load`() {
        assertTrue(source(APPLICATION).contains("MdbListCompletionQueue"))
        assertTrue(source(HOME).contains("MdbListCompletionQueue"))
    }

    @Test
    fun `the paste reports the queue's depth and newest failure`() {
        assertTrue(source(DIAGNOSTICS).contains("MdbListCompletionQueue.statusLine(app)"))

        val queue = source(QUEUE)
        assertTrue(queue.contains("queued="))
        assertTrue(queue.contains("last drain error"))
        assertTrue("the paste can say how long MDBList is parked", queue.contains("parked"))
    }

    @Test
    fun `the queue is durable, profile-scoped and never writes local history`() {
        val queue = source(QUEUE)

        assertTrue(queue.contains("ProfileStorage.prefsName"))
        assertTrue(queue.contains("mdblist_completion_queue_v1"))
        assertTrue(
            "an unreadable blob is never overwritten with emptiness",
            queue.contains("refusing to write")
        )
        assertFalse(
            "the queue never writes local rows",
            queue.contains("WatchedStatusRepository") || queue.contains("recordWatched")
        )
        assertTrue(
            "the kind set is the three pushes",
            source(RULES).contains("PUSH_MOVIE") &&
                source(RULES).contains("PUSH_SHOW") &&
                source(RULES).contains("PUSH_EPISODES")
        )
        assertFalse(
            "there is no REMOVE kind: a removal is never queued",
            source(RULES).contains("\n    REMOVE")
        )
    }
}
