package com.kennyb1201.kbstream.data.trakt

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Trakt's history pushes queue what they could not deliver, the queue is drained
 * at the same two doors as the other trackers', and an unmark takes back what it
 * undoes (spec 2026-11-29, audit G10 F1/F3/F4).
 *
 * The audit finding these pin: `pushWatchedMovie/Show/Episode` answered `false`
 * on a transport failure, a 5xx or a 429 park with nothing durable behind them,
 * so the players' single in-session latch was the only retry. A Trakt-only viewer
 * whose session ended while Trakt was failing lost the completion that a
 * Simkl-only or BingeCat-only viewer would have kept. This test is that rule in
 * executable form: a write impl returning `false` on a retryable answer without a
 * queue behind it is the defect returning.
 */
class TraktCompletionQueueContractTest {

    private companion object {
        const val REPOSITORY = "com/kennyb1201/kbstream/data/trakt/TraktRepository.kt"
        const val QUEUE = "com/kennyb1201/kbstream/data/trakt/TraktCompletionQueue.kt"
        const val RULES = "com/kennyb1201/kbstream/data/trakt/TraktCompletionQueueRules.kt"
        const val GUARD = "com/kennyb1201/kbstream/data/trakt/TraktRateGuard.kt"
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

    /** The text from [start] up to (not including) [end]. */
    private fun region(text: String, start: String, end: String): String {
        val from = text.indexOf(start)
        assertTrue("marker missing: $start", from >= 0)
        val to = text.indexOf(end, from + start.length)
        assertTrue("marker missing after $start: $end", to >= 0)
        return text.substring(from, to)
    }

    @Test
    fun `all three history pushes queue a write that did not land`() {
        val repo = source(REPOSITORY)
        val movie = region(repo, "suspend fun pushWatchedMovie(", "suspend fun removeWatchedMovie(")
        val show = region(repo, "suspend fun pushWatchedShow(", "private suspend fun postShowHistory(")
        val episode = region(repo, "suspend fun pushWatchedEpisode(", "suspend fun watchedSnapshot(")

        assertTrue("a movie push must queue", movie.contains("queueCompletion("))
        assertTrue("a whole-show push must queue", show.contains("queueWhenRetryable = queueWhenRetryable"))
        assertTrue("an episode push must queue", episode.contains("queueCompletion("))
        assertTrue(
            "a drain replay must be able to switch queueing off",
            occurrences(repo, "queueWhenRetryable: Boolean = true") >= 3
        )
    }

    @Test
    fun `only a retryable answer is queued, and refusals still answer false`() {
        val repo = source(REPOSITORY)

        assertEquals(
            "every retryable history answer (429 / 5xx) must be classified",
            5,
            occurrences(repo, "TraktScrobbleQueueRules.isRetryable(response.code())")
        )
        val movie = region(repo, "suspend fun pushWatchedMovie(", "suspend fun removeWatchedMovie(")
        assertTrue(
            "the ids are resolved before the guard so a guard refusal can queue",
            movie.indexOf("if (ids.imdb == null && ids.tmdb == null) return false") <
                movie.indexOf("queueCompletion(")
        )
        assertTrue(
            "no token is a refusal, not a failure",
            movie.indexOf("validAccessToken()") < movie.indexOf("queueCompletion(")
        )
    }

    @Test
    fun `a queued write answers true to its caller`() {
        val repo = source(REPOSITORY)

        assertTrue(
            "the queue's answer IS the push's answer (the Simkl F2 contract)",
            repo.contains("return queueCompletion(") || repo.contains("-> queueCompletion(")
        )
        assertEquals(
            "a replay of each kind must never re-queue",
            3,
            occurrences(repo, "queueWhenRetryable = false")
        )
    }

    @Test
    fun `an unmark cancels its queued pushes and is never queued itself`() {
        val repo = source(REPOSITORY)
        val removeMovie = region(repo, "suspend fun removeWatchedMovie(", "suspend fun removeWatchedShow(")
        val postShow = region(repo, "private suspend fun postShowHistory(", "suspend fun removeWatchedEpisode(")
        val removeEpisode = region(repo, "suspend fun removeWatchedEpisode(", "suspend fun pushWatchedEpisode(")

        assertTrue(removeMovie.contains("cancelQueuedCompletion(ids, TraktCompletionKind.PUSH_MOVIE)"))
        assertTrue(postShow.contains("cancelQueuedCompletion(ids, TraktCompletionKind.PUSH_SHOW)"))
        assertTrue(removeEpisode.contains("kind = TraktCompletionKind.PUSH_EPISODE"))

        assertFalse("a removal must never be queued", removeMovie.contains("queueCompletion("))
        assertFalse("a removal must never be queued", removeEpisode.contains("queueCompletion("))
        assertTrue(
            "the whole-show removal leg is gated on !add, not queued",
            postShow.contains("if (!add) return false")
        )
    }

    @Test
    fun `the queue is drained on app start and on Home load, never into a park`() {
        assertTrue(source(APPLICATION).contains("TraktCompletionQueue"))
        assertTrue(source(HOME).contains("TraktCompletionQueue"))
        assertTrue(
            "app start must ask for the drain",
            occurrences(source(APPLICATION), "TraktCompletionQueue") >= 1
        )

        val queue = source(QUEUE)
        assertTrue(
            "a drain checks the park before the pass and again after a 429",
            occurrences(queue, "rateParkRemainingMs()") >= 2
        )
        assertTrue(
            "the park accessor comes from the guard the writes already gate on",
            source(GUARD).contains("fun parkRemainingMs()")
        )
    }

    @Test
    fun `the paste reports the queue's depth and newest failure`() {
        assertTrue(source(DIAGNOSTICS).contains("TraktCompletionQueue.statusLine(app)"))
        val queue = source(QUEUE)
        assertTrue(queue.contains("queued="))
        assertTrue(
            "a clean queue stays a short line, a failure is named",
            queue.contains("last drain error")
        )
        assertTrue("the paste can say how long Trakt is held", queue.contains("parked"))
    }

    @Test
    fun `the queue is durable, profile-scoped and never writes local history`() {
        val queue = source(QUEUE)

        assertTrue(
            "profile-scoped storage, the same namespace the other queues use",
            queue.contains("ProfileStorage.prefsName")
        )
        assertTrue("its own key", queue.contains("trakt_completion_queue_v1"))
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
                source(RULES).contains("PUSH_EPISODE")
        )
        assertFalse(
            "there is no REMOVE kind: a removal is never queued",
            source(RULES).contains("\n    REMOVE")
        )
    }
}
