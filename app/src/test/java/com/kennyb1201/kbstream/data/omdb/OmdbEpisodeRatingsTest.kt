package com.kennyb1201.kbstream.data.omdb

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * OMDb's `Season=<n>` episode scores (2026-12-06).
 *
 * The fallback for the episode cards TMDB left blank. Every shape here has to
 * degrade to "no score" rather than to a chip reading 0.0, NaN, or an IMDb
 * score that does not exist - OMDb sends `"N/A"` for an unscored episode and a
 * free-tier quota error as `Response: "False"`.
 */
class OmdbEpisodeRatingsTest {

    private fun episode(number: String?, rating: String?) =
        OmdbSeasonEpisode(episode = number, imdbRating = rating)

    private fun season(vararg episodes: OmdbSeasonEpisode) =
        OmdbSeasonResponse(season = "1", episodes = episodes.toList(), response = "True")

    @Test
    fun `scores are keyed by the episode number OMDb sent`() {
        val ratings = omdbEpisodeRatingsOrEmpty(
            season(episode("1", "8.9"), episode("2", "7.5"))
        )
        assertEquals(mapOf(1 to 8.9, 2 to 7.5), ratings)
    }

    @Test
    fun `an unscored episode is absent rather than zero`() {
        val ratings = omdbEpisodeRatingsOrEmpty(
            season(episode("1", "N/A"), episode("2", ""), episode("3", null), episode("4", "7.0"))
        )
        assertEquals(mapOf(4 to 7.0), ratings)
    }

    @Test
    fun `an unusable episode number is not filed under zero`() {
        val ratings = omdbEpisodeRatingsOrEmpty(
            season(episode(null, "8.0"), episode("", "8.0"), episode("zero", "8.0"), episode("0", "8.0"))
        )
        assertEquals(emptyMap<Int, Double>(), ratings)
    }

    @Test
    fun `an out-of-range score is not printed`() {
        // A parse that produced 79 from "7.9" must not reach the card.
        val ratings = omdbEpisodeRatingsOrEmpty(
            season(episode("1", "79"), episode("2", "0"), episode("3", "-1"), episode("4", "10"))
        )
        assertEquals(mapOf(4 to 10.0), ratings)
    }

    @Test
    fun `a failed lookup is an empty answer, not an error`() {
        assertEquals(
            emptyMap<Int, Double>(),
            omdbEpisodeRatingsOrEmpty(
                OmdbSeasonResponse(
                    episodes = listOf(episode("1", "8.9")),
                    response = "False"
                )
            )
        )
        assertEquals(emptyMap<Int, Double>(), omdbEpisodeRatingsOrEmpty(null))
        assertEquals(emptyMap<Int, Double>(), omdbEpisodeRatingsOrEmpty(OmdbSeasonResponse()))
    }

    @Test
    fun `a repeated episode number keeps the first score`() {
        val ratings = omdbEpisodeRatingsOrEmpty(
            season(episode("1", "8.9"), episode("1", "6.0"))
        )
        assertEquals(mapOf(1 to 8.9), ratings)
    }
}
