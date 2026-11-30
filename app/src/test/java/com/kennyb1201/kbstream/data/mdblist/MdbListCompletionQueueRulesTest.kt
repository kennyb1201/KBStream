package com.kennyb1201.kbstream.data.mdblist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The MDBList completion queue's identity and retry arithmetic (spec 2026-11-29,
 * audit G10 F2).
 *
 * The same three rules the Trakt queue is pinned by, plus the batch shape
 * MDBList's own episode write has: a season mark is ONE entry carrying several
 * episodes, and the order they were listed in is not part of its identity.
 */
class MdbListCompletionQueueRulesTest {

    private fun episodes(
        imdbId: String = "tt7678620",
        season: Int = 3,
        episodes: List<Int> = listOf(40),
        attempts: Int = 0,
        lastAttemptAt: Long = 0L
    ) = MdbListCompletionEntry(
        kind = MdbListCompletionKind.PUSH_EPISODES.name,
        imdbId = imdbId,
        tmdbId = 1234,
        season = season,
        episodes = episodes,
        attempts = attempts,
        lastAttemptAt = lastAttemptAt
    )

    private fun movie(imdbId: String = "tt1234567") = MdbListCompletionEntry(
        kind = MdbListCompletionKind.PUSH_MOVIE.name,
        imdbId = imdbId,
        tmdbId = 42
    )

    @Test
    fun `the same episode queued twice is one write, kept where it was`() {
        var pending = MdbListCompletionQueueRules.coalesce(emptyList(), episodes(episodes = listOf(40)))
        pending = MdbListCompletionQueueRules.coalesce(pending, episodes(episodes = listOf(39)))
        pending = MdbListCompletionQueueRules.coalesce(pending, episodes(episodes = listOf(40)))

        assertEquals("the re-post must not become a third entry", 2, pending.size)
        assertEquals(40, pending.first().episodes.first())
    }

    @Test
    fun `a season batch is one entry and ignores its order`() {
        val ascending = episodes(episodes = listOf(1, 2, 3))
        val shuffled = ascending.copy(episodes = listOf(3, 1, 2))

        assertEquals(ascending.targetKey, shuffled.targetKey)
        assertEquals(
            "one batch, not three entries",
            1,
            MdbListCompletionQueueRules.coalesce(emptyList(), ascending).size
        )
    }

    @Test
    fun `a re-queued write carries its attempt count forward`() {
        val failing = episodes(attempts = 3, lastAttemptAt = 1_000L)

        val pending = MdbListCompletionQueueRules.coalesce(listOf(failing), episodes())

        assertEquals(3, pending.single().attempts)
    }

    @Test
    fun `movies, shows and episode batches are different writes`() {
        val keys = setOf(
            movie().targetKey,
            MdbListCompletionEntry(kind = MdbListCompletionKind.PUSH_SHOW.name, imdbId = "tt1")
                .targetKey,
            episodes(imdbId = "tt1").targetKey,
            episodes(imdbId = "tt1", season = 2).targetKey
        )

        assertEquals(4, keys.size)
    }

    @Test
    fun `the backoff follows the Simkl schedule and caps out at five`() {
        assertEquals(60_000L, MdbListCompletionQueueRules.backoffFor(1))
        assertEquals(5 * 60_000L, MdbListCompletionQueueRules.backoffFor(2))
        assertEquals(30 * 60_000L, MdbListCompletionQueueRules.backoffFor(3))
        assertEquals(120 * 60_000L, MdbListCompletionQueueRules.backoffFor(4))
        assertEquals(720 * 60_000L, MdbListCompletionQueueRules.backoffFor(5))
    }

    @Test
    fun `a never-tried entry is due immediately, a failed one after its wait`() {
        assertTrue(MdbListCompletionQueueRules.isDue(episodes(), 0L))

        val failed = episodes(attempts = 1, lastAttemptAt = 10_000L)
        assertFalse(MdbListCompletionQueueRules.isDue(failed, 10_000L + 59_999L))
        assertTrue(MdbListCompletionQueueRules.isDue(failed, 10_000L + 60_000L))
    }

    @Test
    fun `an entry is dropped rather than tried a sixth time`() {
        val fifth =
            MdbListCompletionQueueRules.afterFailure(episodes(attempts = 4), 5_000L, "no answer")

        assertEquals(5, fifth?.attempts)
        assertTrue(MdbListCompletionQueueRules.isSpent(fifth!!))
        assertNull(MdbListCompletionQueueRules.afterFailure(fifth, 6_000L, "no answer"))
    }

    @Test
    fun `an entry without an id is never queued`() {
        assertFalse(MdbListCompletionEntry(kind = MdbListCompletionKind.PUSH_MOVIE.name).hasId)
        assertTrue(movie().hasId)
        assertNull(
            MdbListCompletionEntry(kind = "PUSH_SOMETHING", imdbId = "tt1").kindOrNull
        )
    }

    @Test
    fun `unmarking one episode takes back the batches covering it only`() {
        val queued = episodes(season = 3, episodes = listOf(39, 40))

        assertTrue(
            MdbListCompletionQueueRules.covers(
                queued,
                MdbListCompletionKind.PUSH_EPISODES,
                season = 3,
                episodes = listOf(40)
            )
        )
        assertFalse(
            "an episode the batch does not cover is not this write",
            MdbListCompletionQueueRules.covers(
                queued,
                MdbListCompletionKind.PUSH_EPISODES,
                season = 3,
                episodes = listOf(41)
            )
        )
        assertFalse(
            MdbListCompletionQueueRules.covers(
                queued,
                MdbListCompletionKind.PUSH_EPISODES,
                season = 2,
                episodes = listOf(40)
            )
        )
    }

    @Test
    fun `unmarking a whole show takes back its push and its episodes, not a movie`() {
        val showEpisode = episodes(imdbId = "tt1")
        val sameIdMovie = MdbListCompletionEntry(
            kind = MdbListCompletionKind.PUSH_MOVIE.name,
            imdbId = "tt1"
        )

        assertTrue(
            MdbListCompletionQueueRules.covers(
                showEpisode,
                MdbListCompletionKind.PUSH_SHOW,
                0,
                emptyList()
            )
        )
        assertFalse(
            MdbListCompletionQueueRules.covers(
                sameIdMovie,
                MdbListCompletionKind.PUSH_SHOW,
                0,
                emptyList()
            )
        )
    }
}
