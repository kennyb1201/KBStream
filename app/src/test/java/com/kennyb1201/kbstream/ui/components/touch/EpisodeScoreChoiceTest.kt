package com.kennyb1201.kbstream.ui.components.touch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The phone's episode score rule (2026-12-06).
 *
 * The TV card has drawn TMDB-then-fallback since OMDb was wired; the phone row
 * and rail drew TMDB's score only, so an episode TMDB left blank showed nothing
 * even when the page had already fetched a score. One pure rule now answers
 * both, and the plate follows it.
 */
class EpisodeScoreChoiceTest {

    @Test
    fun `tmdb's score wins when it has one`() {
        assertEquals(
            TouchEpisodeScore(value = 8.4, fromImdb = false),
            touchEpisodeScore(tmdbVote = 8.4, imdbFallback = 9.1)
        )
    }

    @Test
    fun `the fallback is used exactly when tmdb has none`() {
        assertEquals(
            TouchEpisodeScore(value = 9.1, fromImdb = true),
            touchEpisodeScore(tmdbVote = null, imdbFallback = 9.1)
        )
        assertEquals(
            TouchEpisodeScore(value = 9.1, fromImdb = true),
            touchEpisodeScore(tmdbVote = 0.0, imdbFallback = 9.1)
        )
    }

    @Test
    fun `no score on either side is no chip`() {
        assertNull(touchEpisodeScore(tmdbVote = null, imdbFallback = null))
        assertNull(touchEpisodeScore(tmdbVote = 0.0, imdbFallback = 0.0))
        assertNull(touchEpisodeScore(tmdbVote = -1.0, imdbFallback = -2.0))
    }

    @Test
    fun `a zero on one side does not hide the other's score`() {
        // A future episode's early-vote 0.0 must not become a plate, and must
        // not stop a real score from the other source.
        assertEquals(
            TouchEpisodeScore(value = 7.2, fromImdb = true),
            touchEpisodeScore(tmdbVote = 0.0, imdbFallback = 7.2)
        )
    }
}
