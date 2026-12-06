package com.kennyb1201.kbstream.data.seriesgraph

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * SeriesGraph's episode scores, filed by TMDB numbering (2026-12-06).
 *
 * Two figures per row, and the rules are about refusing to file something the
 * cards would draw wrongly: a score under a season the viewer is not looking at,
 * a 0.0 chip, a MAL score on a live-action episode, or an episode number from
 * SeriesGraph's own numbering when TMDB's is present.
 */
class SeriesGraphRatingsTest {

    private fun episode(
        season: Int? = null,
        number: Int? = null,
        tmdbSeason: Int? = null,
        tmdbEpisode: Int? = null,
        vote: Double? = null,
        mal: Double? = null
    ) = SeriesGraphEpisode(
        seasonNumber = season,
        episodeNumber = number,
        tmdbSeasonNumber = tmdbSeason,
        tmdbEpisodeNumber = tmdbEpisode,
        voteAverage = vote,
        malScore = mal
    )

    private fun season(number: Int, vararg episodes: SeriesGraphEpisode) =
        SeriesGraphSeason(seasonNumber = number, episodes = episodes.toList())

    @Test
    fun `tmdb numbering wins over seriesgraph's own`() {
        // An absolute-numbered listing: SeriesGraph says season 1 episode 40,
        // TMDB says season 3 episode 1. The card is showing TMDB's season 3.
        val scores = seriesGraphScoresBySeason(
            listOf(season(1, episode(season = 1, number = 40, tmdbSeason = 3, tmdbEpisode = 1, vote = 8.2)))
        )
        assertEquals(mapOf(3 to mapOf(1 to 8.2)), scores.imdb)
    }

    @Test
    fun `seriesgraph's own numbering is the fallback when tmdb's is absent`() {
        val scores = seriesGraphScoresBySeason(
            listOf(season(2, episode(season = 2, number = 5, vote = 7.7)))
        )
        assertEquals(mapOf(2 to mapOf(5 to 7.7)), scores.imdb)
    }

    @Test
    fun `the season's own number is the last fallback`() {
        val scores = seriesGraphScoresBySeason(
            listOf(season(4, episode(number = 3, vote = 6.5)))
        )
        assertEquals(mapOf(4 to mapOf(3 to 6.5)), scores.imdb)
    }

    @Test
    fun `specials are filed, a negative season is not`() {
        val scores = seriesGraphScoresBySeason(
            listOf(
                season(0, episode(season = 0, number = 1, vote = 7.1)),
                season(-1, episode(season = -1, number = 1, vote = 7.1))
            )
        )
        assertEquals(mapOf(0 to mapOf(1 to 7.1)), scores.imdb)
    }

    @Test
    fun `a missing or impossible score is no entry`() {
        val scores = seriesGraphScoresBySeason(
            listOf(
                season(
                    1,
                    episode(number = 1, vote = null),
                    episode(number = 2, vote = 0.0),
                    episode(number = 3, vote = 79.0),
                    episode(number = 4, vote = -1.0),
                    episode(number = 0, vote = 8.0),
                    episode(number = null, vote = 8.0)
                )
            )
        )
        assertEquals(emptyMap<Int, Map<Int, Double>>(), scores.imdb)
        assertEquals(emptyMap<Int, Map<Int, Double>>(), scores.mal)
    }

    @Test
    fun `a repeated pair keeps the first score`() {
        val scores = seriesGraphScoresBySeason(
            listOf(
                season(
                    1,
                    episode(number = 1, vote = 9.0),
                    episode(number = 1, vote = 5.0)
                )
            )
        )
        assertEquals(mapOf(1 to mapOf(1 to 9.0)), scores.imdb)
    }

    @Test
    fun `a null or empty payload is an empty answer`() {
        assertEquals(SeriesGraphScores(emptyMap(), emptyMap()), seriesGraphScoresBySeason(null))
        assertEquals(
            SeriesGraphScores(emptyMap(), emptyMap()),
            seriesGraphScoresBySeason(emptyList())
        )
        assertEquals(
            SeriesGraphScores(emptyMap(), emptyMap()),
            seriesGraphScoresBySeason(listOf(SeriesGraphSeason(seasonNumber = 1, episodes = null)))
        )
    }

    @Test
    fun `an anime row files both scores`() {
        val scores = seriesGraphScoresBySeason(
            listOf(season(1, episode(number = 1, tmdbSeason = 1, tmdbEpisode = 1, vote = 7.6, mal = 4.4)))
        )
        assertEquals(mapOf(1 to mapOf(1 to 7.6)), scores.imdb)
        assertEquals(mapOf(1 to mapOf(1 to 4.4)), scores.mal)
    }

    @Test
    fun `a live-action row files no mal score`() {
        // Every non-anime episode carries mal_score = null; a MAL plate there
        // would be a claim SeriesGraph never made.
        val scores = seriesGraphScoresBySeason(
            listOf(season(1, episode(number = 1, vote = 9.1, mal = null)))
        )
        assertEquals(mapOf(1 to mapOf(1 to 9.1)), scores.imdb)
        assertEquals(emptyMap<Int, Map<Int, Double>>(), scores.mal)
    }

    @Test
    fun `mal follows the same numbering and range rules`() {
        val scores = seriesGraphScoresBySeason(
            listOf(
                season(
                    1,
                    episode(season = 1, number = 9, tmdbSeason = 2, tmdbEpisode = 3, mal = 4.1),
                    episode(number = 4, mal = 0.0),
                    episode(number = 5, mal = 11.0),
                    episode(number = 6, mal = -2.0)
                )
            )
        )
        assertEquals(mapOf(2 to mapOf(3 to 4.1)), scores.mal)
    }

    @Test
    fun `a mal score alone is still a filed row`() {
        // SeriesGraph can carry MAL without an IMDb figure for an episode; the
        // IMDb map stays absent, but the MAL map still answers.
        val scores = seriesGraphScoresBySeason(
            listOf(season(1, episode(number = 2, vote = null, mal = 4.7)))
        )
        assertEquals(emptyMap<Int, Map<Int, Double>>(), scores.imdb)
        assertEquals(mapOf(1 to mapOf(2 to 4.7)), scores.mal)
    }
}
