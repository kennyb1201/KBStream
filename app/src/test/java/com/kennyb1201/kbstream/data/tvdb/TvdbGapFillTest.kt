package com.kennyb1201.kbstream.data.tvdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TVDB episode gap-fill rules (spec 2026-12-14, F2).
 *
 * Pure JVM pins: TVDB fills only missing TMDB fields and never overwrites
 * present ones; a chosen alternate order's numbering is respected in mapping;
 * specials are detected separately.
 */
class TvdbGapFillTest {

    @Test
    fun `a chosen alternate order maps the TVDB record to the TMDB episode it is`() {
        val catalogue = TvdbCatalogue(
            seasonType = "dvd",
            builtAtMs = 1L,
            episodes = listOf(
                TvdbOrderEpisode(
                    orderSeason = 2,
                    orderEpisode = 5,
                    tmdbSeason = 1,
                    tmdbEpisode = 1,
                    airDate = "2002-09-20"
                )
            )
        )
        val tvdb = listOf(
            TvdbEpisodeRecord(season = 2, number = 5, name = "Order name"),
            TvdbEpisodeRecord(season = 1, number = 1, name = "Default name")
        )
        val matches = matchTvdbEpisodes(
            tvdb = tvdb,
            season = 1,
            catalogue = catalogue,
            tmdbEpisodes = listOf(TvdbTmdbEpisode(season = 1, episode = 1, airDate = "2002-09-20"))
        )
        assertEquals(1, matches.size)
        assertEquals("Order name", matches.first().tvdb.name)
        assertEquals(1, matches.first().tmdbEpisode)
    }

    @Test
    fun `without a chosen order the aired season and number match directly`() {
        val tvdb = listOf(
            TvdbEpisodeRecord(season = 1, number = 2, name = "Second"),
            TvdbEpisodeRecord(season = 1, number = 1, name = "First")
        )
        val matches = matchTvdbEpisodes(
            tvdb = tvdb,
            season = 1,
            catalogue = null,
            tmdbEpisodes = listOf(
                TvdbTmdbEpisode(season = 1, episode = 1),
                TvdbTmdbEpisode(season = 1, episode = 2)
            )
        ).associateBy { it.tmdbEpisode }
        assertEquals("First", matches[1]?.tvdb?.name)
        assertEquals("Second", matches[2]?.tvdb?.name)
    }

    @Test
    fun `an exact air date matches a record whose number differs`() {
        val tvdb = listOf(
            TvdbEpisodeRecord(season = 9, number = 9, name = "Special pilot", airDate = "2002-09-20")
        )
        val matches = matchTvdbEpisodes(
            tvdb = tvdb,
            season = 1,
            catalogue = null,
            tmdbEpisodes = listOf(TvdbTmdbEpisode(season = 1, episode = 1, airDate = "2002-09-20"))
        )
        assertEquals(1, matches.size)
        assertEquals("Special pilot", matches.first().tvdb.name)
    }

    @Test
    fun `TMDB-present fields are untouched and only missing ones are filled`() {
        val fill = TvdbEpisodeFill(
            name = "TVDB name",
            overview = "TVDB overview",
            airDate = "2002-09-20",
            runtimeMinutes = 42,
            image = "https://artworks.thetvdb.com/still.jpg"
        )
        // TMDB has name, air date, runtime and image; only overview is missing.
        val out = tvdbGapFill(
            tmdbName = "TMDB name",
            tmdbOverview = null,
            tmdbAirDate = "2002-09-21",
            tmdbRuntimeMinutes = 45,
            tmdbImage = "https://image.tmdb.org/t/p/w780/x.jpg",
            fill = fill
        )
        assertNotNull(out)
        assertEquals(null, out?.name)
        assertEquals(null, out?.airDate)
        assertEquals(null, out?.runtimeMinutes)
        assertEquals(null, out?.image)
        assertEquals("TVDB overview", out?.overview)
    }

    @Test
    fun `a fully populated TMDB episode gets no fill at all`() {
        val fill = TvdbEpisodeFill(
            name = "TVDB name",
            overview = "TVDB overview",
            airDate = "2002-09-20",
            runtimeMinutes = 42,
            image = "https://artworks.thetvdb.com/still.jpg"
        )
        val out = tvdbGapFill(
            tmdbName = "TMDB name",
            tmdbOverview = "TMDB overview",
            tmdbAirDate = "2002-09-21",
            tmdbRuntimeMinutes = 45,
            tmdbImage = "https://image.tmdb.org/t/p/w780/x.jpg",
            fill = fill
        )
        assertNull(out)
    }

    @Test
    fun `blank and non-positive TMDB values are gaps and take the TVDB value`() {
        val out = tvdbGapFill(
            tmdbName = "   ",
            tmdbOverview = "",
            tmdbAirDate = null,
            tmdbRuntimeMinutes = 0,
            tmdbImage = null,
            fill = TvdbEpisodeFill(
                name = "TVDB name",
                overview = "TVDB overview",
                airDate = "2002-09-20",
                runtimeMinutes = 42,
                image = "https://artworks.thetvdb.com/still.jpg"
            )
        )
        assertEquals("TVDB name", out?.name)
        assertEquals("TVDB overview", out?.overview)
        assertEquals("2002-09-20", out?.airDate)
        assertEquals(42, out?.runtimeMinutes)
        assertEquals("https://artworks.thetvdb.com/still.jpg", out?.image)
    }

    @Test
    fun `blank TVDB values never count as a fill`() {
        val fill = tvdbEpisodeFill(
            TvdbEpisodeRecord(
                season = 1,
                number = 1,
                name = " ",
                airDate = "",
                runtimeMinutes = 0,
                overview = null,
                image = ""
            )
        )
        assertTrue(fill.isEmpty)
        assertNull(
            tvdbGapFill(
                tmdbName = null,
                tmdbOverview = null,
                tmdbAirDate = null,
                tmdbRuntimeMinutes = null,
                tmdbImage = null,
                fill = fill
            )
        )
    }

    @Test
    fun `specials are season zero and their presence is reported`() {
        val records = listOf(
            TvdbEpisodeRecord(season = 1, number = 1, name = "Pilot"),
            TvdbEpisodeRecord(season = 0, number = 2, name = "Second special"),
            TvdbEpisodeRecord(season = 0, number = 1, name = "First special")
        )
        assertTrue(hasTvdbSpecials(records))
        val specials = tvdbSpecials(records)
        assertEquals(listOf(1, 2), specials.map { it.number })
        assertFalse(hasTvdbSpecials(records.filter { it.season != 0 }))
    }
}
