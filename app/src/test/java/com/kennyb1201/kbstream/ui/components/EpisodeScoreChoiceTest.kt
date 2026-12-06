package com.kennyb1201.kbstream.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The episode score rule the two screens share (2026-12-06).
 *
 * The cards used to draw TMDB-then-fallback as one plate and MAL as a second on
 * anime. That made an anime episode state two scores, and on the phone it
 * pushed the air date off the row. MAL now owns the plate whenever it has a
 * score; the TMDB and fallback legs answer only when it does not.
 */
class EpisodeScoreChoiceTest {

    @Test
    fun `mal wins on an anime episode, even when tmdb has a score`() {
        assertEquals(
            EpisodeScore(value = 4.28, source = EpisodeScoreSource.MAL),
            episodeScorePlate(tmdbVote = 8.4, imdbFallback = 9.1, malScore = 4.28)
        )
    }

    @Test
    fun `tmdb answers where mal has none`() {
        assertEquals(
            EpisodeScore(value = 8.4, source = EpisodeScoreSource.TMDB),
            episodeScorePlate(tmdbVote = 8.4, imdbFallback = 9.1, malScore = null)
        )
        assertEquals(
            EpisodeScore(value = 8.4, source = EpisodeScoreSource.TMDB),
            episodeScorePlate(tmdbVote = 8.4, imdbFallback = 9.1, malScore = 0.0)
        )
    }

    @Test
    fun `the fallback source answers only where tmdb and mal have none`() {
        assertEquals(
            EpisodeScore(value = 9.1, source = EpisodeScoreSource.IMDB),
            episodeScorePlate(tmdbVote = null, imdbFallback = 9.1, malScore = null)
        )
        assertEquals(
            EpisodeScore(value = 9.1, source = EpisodeScoreSource.IMDB),
            episodeScorePlate(tmdbVote = 0.0, imdbFallback = 9.1, malScore = -1.0)
        )
    }

    @Test
    fun `no score anywhere is no plate`() {
        assertNull(episodeScorePlate(tmdbVote = null, imdbFallback = null, malScore = null))
        assertNull(episodeScorePlate(tmdbVote = 0.0, imdbFallback = 0.0, malScore = 0.0))
    }

    @Test
    fun `the plate names the source the number came from`() {
        assertEquals(
            "MAL",
            episodeScorePlate(tmdbVote = 8.4, imdbFallback = 9.1, malScore = 4.28)?.label
        )
        assertEquals(
            "TMDB",
            episodeScorePlate(tmdbVote = 8.4, imdbFallback = 9.1, malScore = null)?.label
        )
        assertEquals(
            "IMDB",
            episodeScorePlate(tmdbVote = null, imdbFallback = 9.1, malScore = null)?.label
        )
    }
}
