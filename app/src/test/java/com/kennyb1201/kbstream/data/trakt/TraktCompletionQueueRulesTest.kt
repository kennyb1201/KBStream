package com.kennyb1201.kbstream.data.trakt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Trakt completion queue's identity and retry arithmetic (spec 2026-11-29,
 * audit G10 F1).
 *
 * The rules a drained queue depends on: the same episode queued twice is ONE
 * write, a 429 is not an attempt, a write that keeps failing is dropped after
 * five tries, and an unmark takes back exactly the writes it undoes.
 */
class TraktCompletionQueueRulesTest {

    private fun episode(
        imdbId: String = "tt7678620",
        season: Int = 3,
        episode: Int = 40,
        attempts: Int = 0,
        lastAttemptAt: Long = 0L
    ) = TraktCompletionEntry(
        kind = TraktCompletionKind.PUSH_EPISODE.name,
        imdbId = imdbId,
        tmdbId = 1234,
        season = season,
        episodes = listOf(episode),
        attempts = attempts,
        lastAttemptAt = lastAttemptAt
    )

    private fun movie(imdbId: String = "tt1234567") = TraktCompletionEntry(
        kind = TraktCompletionKind.PUSH_MOVIE.name,
        imdbId = imdbId,
        tmdbId = 42
    )

    @Test
    fun `the same episode queued twice is one write, kept where it was`() {
        val first = episode(episode = 40)
        val second = episode(episode = 39)

        var pending = TraktCompletionQueueRules.coalesce(emptyList(), first)
        pending = TraktCompletionQueueRules.coalesce(pending, second)
        pending = TraktCompletionQueueRules.coalesce(pending, episode(episode = 40))

        assertEquals("the re-post must not become a third entry", 2, pending.size)
        assertEquals(
            "and it keeps its FIFO place, not behind 39",
            40,
            pending.first().episodes.first()
        )
    }

    @Test
    fun `a re-queued write carries its attempt count forward`() {
        val failing = episode(attempts = 3, lastAttemptAt = 1_000L)

        val pending = TraktCompletionQueueRules.coalesce(listOf(failing), episode())

        assertEquals(
            "a re-queue proves the viewer re-watched it, not that Trakt accepts it",
            3,
            pending.single().attempts
        )
    }

    @Test
    fun `movies, shows and episodes are different writes`() {
        val keys = setOf(
            movie().targetKey,
            TraktCompletionEntry(kind = TraktCompletionKind.PUSH_SHOW.name, imdbId = "tt1")
                .targetKey,
            episode(imdbId = "tt1").targetKey,
            episode(imdbId = "tt1", season = 2).targetKey
        )

        assertEquals("four distinct writes must be four entries", 4, keys.size)
    }

    @Test
    fun `the backoff follows the Simkl schedule and caps out at five`() {
        assertEquals(60_000L, TraktCompletionQueueRules.backoffFor(1))
        assertEquals(5 * 60_000L, TraktCompletionQueueRules.backoffFor(2))
        assertEquals(30 * 60_000L, TraktCompletionQueueRules.backoffFor(3))
        assertEquals(120 * 60_000L, TraktCompletionQueueRules.backoffFor(4))
        assertEquals(720 * 60_000L, TraktCompletionQueueRules.backoffFor(5))
    }

    @Test
    fun `a never-tried entry is due immediately, a failed one after its wait`() {
        assertTrue(TraktCompletionQueueRules.isDue(episode(), 0L))

        val failed = episode(attempts = 1, lastAttemptAt = 10_000L)
        assertFalse(
            "one failed attempt waits a minute",
            TraktCompletionQueueRules.isDue(failed, 10_000L + 59_999L)
        )
        assertTrue(TraktCompletionQueueRules.isDue(failed, 10_000L + 60_000L))
    }

    @Test
    fun `an entry is dropped rather than tried a sixth time`() {
        val fourthFailure = episode(attempts = 4)

        val fifth = TraktCompletionQueueRules.afterFailure(fourthFailure, 5_000L, "no answer")

        assertEquals(5, fifth?.attempts)
        assertTrue(TraktCompletionQueueRules.isSpent(fifth!!))
        assertNull(
            "the cap drops it instead of recording a sixth",
            TraktCompletionQueueRules.afterFailure(fifth, 6_000L, "no answer")
        )
    }

    @Test
    fun `an entry without an id is never queued`() {
        assertFalse(TraktCompletionEntry(kind = TraktCompletionKind.PUSH_MOVIE.name).hasId)
        assertTrue(movie().hasId)
        assertTrue(
            "a tmdb-only write is a write Trakt accepts",
            TraktCompletionEntry(
                kind = TraktCompletionKind.PUSH_MOVIE.name,
                tmdbId = 42
            ).hasId
        )
        assertNull(
            "a kind this build does not know is not queued",
            TraktCompletionEntry(kind = "PUSH_SOMETHING", imdbId = "tt1").kindOrNull
        )
    }

    @Test
    fun `unmarking a movie takes back only that movie's push`() {
        val queued = movie(imdbId = "tt1")

        assertTrue(
            TraktCompletionQueueRules.covers(queued, TraktCompletionKind.PUSH_MOVIE, 0, emptyList())
        )
        assertFalse(
            "an episode unmark does not touch a movie",
            TraktCompletionQueueRules.covers(
                queued,
                TraktCompletionKind.PUSH_EPISODE,
                season = 0,
                episodes = listOf(1)
            )
        )
    }

    @Test
    fun `unmarking one episode takes back that episode's queued push only`() {
        val queued = episode(season = 3, episode = 40)

        assertTrue(
            TraktCompletionQueueRules.covers(
                queued,
                TraktCompletionKind.PUSH_EPISODE,
                season = 3,
                episodes = listOf(40)
            )
        )
        assertFalse(
            "another episode of the same season is a different write",
            TraktCompletionQueueRules.covers(
                queued,
                TraktCompletionKind.PUSH_EPISODE,
                season = 3,
                episodes = listOf(39)
            )
        )
        assertFalse(
            "the same number in another season is not this episode",
            TraktCompletionQueueRules.covers(
                queued,
                TraktCompletionKind.PUSH_EPISODE,
                season = 2,
                episodes = listOf(40)
            )
        )
    }

    @Test
    fun `unmarking a whole show takes back its push and its episodes, not a movie`() {
        val showPush = TraktCompletionEntry(
            kind = TraktCompletionKind.PUSH_SHOW.name,
            imdbId = "tt1"
        )
        val showEpisode = episode(imdbId = "tt1")
        val sameIdMovie = TraktCompletionEntry(
            kind = TraktCompletionKind.PUSH_MOVIE.name,
            imdbId = "tt1"
        )

        assertTrue(
            "a show unmark cancels its own push",
            TraktCompletionQueueRules.covers(showPush, TraktCompletionKind.PUSH_SHOW, 0, emptyList())
        )
        assertTrue(
            "and every queued episode of it",
            TraktCompletionQueueRules.covers(
                showEpisode,
                TraktCompletionKind.PUSH_SHOW,
                0,
                emptyList()
            )
        )
        assertFalse(
            "but never a movie that shares a numeric id",
            TraktCompletionQueueRules.covers(
                sameIdMovie,
                TraktCompletionKind.PUSH_SHOW,
                0,
                emptyList()
            )
        )
    }
}
