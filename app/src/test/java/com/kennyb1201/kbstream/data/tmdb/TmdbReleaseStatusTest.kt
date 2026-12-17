package com.kennyb1201.kbstream.data.tmdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure matrix for the one shared year/range and status formatter
 * (spec 2026-12-17, F1).
 */
class TmdbReleaseStatusTest {

    private fun series(
        status: String? = "Returning Series",
        firstAirDate: String? = "2024-01-15",
        lastAirDate: String? = "2024-03-15"
    ) = TmdbDetail(
        id = 1,
        name = "Fixture Show",
        status = status,
        firstAirDate = firstAirDate,
        lastEpisodeToAir = lastAirDate?.let { TmdbEpisodeAirInfo(airDate = it) }
    )

    @Test
    fun `running statuses leave the range open with an en dash`() {
        assertEquals("2024\u2013", series(status = "Returning Series").seriesYearRange())
        assertEquals("Ongoing", series(status = "Returning Series").seriesStatusLabel())
        assertEquals("2024\u2013", series(status = "In Production").seriesYearRange())
        assertEquals("In Production", series(status = "In Production").seriesStatusLabel())
        assertEquals("2024\u2013", series(status = "Planned").seriesYearRange())
        assertEquals("Planned", series(status = "Planned").seriesStatusLabel())
        assertEquals("2024\u2013", series(status = "Pilot").seriesYearRange())
        assertEquals("Pilot", series(status = "Pilot").seriesStatusLabel())
    }

    @Test
    fun `ended series close on the last aired year only when it differs`() {
        val ended =
            series(status = "Ended", firstAirDate = "2024-01-15", lastAirDate = "2026-05-01")
        assertEquals("2024\u20132026", ended.seriesYearRange())
        assertEquals("Ended", ended.seriesStatusLabel())

        val sameYear =
            series(status = "Ended", firstAirDate = "2024-01-15", lastAirDate = "2024-09-01")
        assertEquals("2024", sameYear.seriesYearRange())

        val canceled =
            series(status = "Canceled", firstAirDate = "2024-01-15", lastAirDate = "2024-04-01")
        assertEquals("2024", canceled.seriesYearRange())
        assertEquals("Canceled", canceled.seriesStatusLabel())

        val cancelled =
            series(
                status = "Cancelled",
                firstAirDate = "2024-01-15",
                lastAirDate = "2024-04-01"
            )
        assertEquals("2024", cancelled.seriesYearRange())
        assertEquals("Canceled", cancelled.seriesStatusLabel())
    }

    @Test
    fun `ended or canceled with no end date is a single year, never a guessed range`() {
        assertEquals(
            "2024",
            series(status = "Ended", firstAirDate = "2024-01-15", lastAirDate = null)
                .seriesYearRange()
        )
        assertEquals(
            "2024",
            series(status = "Canceled", firstAirDate = "2024-01-15", lastAirDate = null)
                .seriesYearRange()
        )
    }

    @Test
    fun `unknown or absent status prints the year alone and no label`() {
        val unknown = series(status = "Something New")
        assertEquals("2024", unknown.seriesYearRange())
        assertNull(unknown.seriesStatusLabel())

        val absent = series(status = null)
        assertEquals("2024", absent.seriesYearRange())
        assertNull(absent.seriesStatusLabel())
    }

    @Test
    fun `missing first air date returns null so the caller can use its fallback`() {
        assertNull(series(firstAirDate = null).seriesYearRange())
        assertNull(series(firstAirDate = "soon").seriesYearRange())
    }

    @Test
    fun `movie year and status stay the existing movie rules`() {
        val movie = TmdbDetail(
            id = 2,
            title = "Fixture Film",
            releaseDate = "2026-03-06",
            status = "Released"
        )
        assertEquals("2026", movie.movieYear())
        assertEquals(movie.movieStatusTag(), movie.statusLabelFor("movie"))
        assertEquals("2026", movie.yearRangeFor("movie"))
        assertEquals(movie.movieStatusTag(), movie.statusLabelFor("movie"))
    }

    @Test
    fun `typed helpers route movies and series to their own rules`() {
        val show = series(status = "Returning Series", firstAirDate = "2024-01-15")
        assertEquals("2024\u2013", show.yearRangeFor("series"))
        assertEquals("Ongoing", show.statusLabelFor("series"))
    }
}
