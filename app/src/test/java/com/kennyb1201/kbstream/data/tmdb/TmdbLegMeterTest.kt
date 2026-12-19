package com.kennyb1201.kbstream.data.tmdb

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * TMDB's per-leg request counter (spec 2026-11-30, F0).
 *
 * The attribution rule is the part worth pinning: the whole point of the line is
 * that a saving can be read off it, so a discover page must never be counted as
 * a detail read, and the hero's `/images` path must land in `heroImages` rather
 * than disappearing - it is the path a Retrofit-only counter would miss.
 */
class TmdbLegMeterTest {

    @Before
    fun setUp() {
        TmdbLegMeter.resetForTest()
    }

    @After
    fun tearDown() {
        TmdbLegMeter.resetForTest()
    }

    @Test
    fun `each request path is attributed to its own leg`() {
        val expected = mapOf(
            "/3/movie/550" to TmdbLegMeter.DETAIL,
            "/3/tv/1399" to TmdbLegMeter.DETAIL,
            "/3/tv/1399/season/1" to TmdbLegMeter.SEASON,
            "/3/discover/movie" to TmdbLegMeter.DISCOVER,
            "/3/discover/tv" to TmdbLegMeter.DISCOVER,
            // The hero's own path, NOT a detail read: detail's images arrive
            // appended to the detail response.
            "/3/movie/550/images" to TmdbLegMeter.HERO_IMAGES,
            "/3/tv/1399/images" to TmdbLegMeter.HERO_IMAGES,
            "/3/trending/movie/day" to TmdbLegMeter.TRENDING,
            "/3/search/multi" to TmdbLegMeter.SEARCH,
            "/3/find/tt1160419" to TmdbLegMeter.FIND,
            // An external-id read is the id lookup the audit filed under `find`.
            "/3/movie/550/external_ids" to TmdbLegMeter.FIND,
            // Everything else is `other` - including the sub-resources of a
            // title, which are not detail reads.
            "/3/movie/550/reviews" to TmdbLegMeter.OTHER,
            "/3/tv/1399/videos" to TmdbLegMeter.OTHER,
            "/3/person/287" to TmdbLegMeter.OTHER,
            "/3/collection/10" to TmdbLegMeter.OTHER,
            "/3/genre/movie/list" to TmdbLegMeter.OTHER,
            "/3/watch/providers/movie" to TmdbLegMeter.OTHER
        )

        expected.forEach { (path, leg) ->
            assertEquals("$path is a $leg request", leg, TmdbLegMeter.legForPath(path))
        }
    }

    @Test
    fun `an absolute URL and a bare path attribute the same`() {
        assertEquals(
            "the factory passes encodedPath, a test may pass the whole URL",
            TmdbLegMeter.DISCOVER,
            TmdbLegMeter.legForPath("https://api.themoviedb.org/3/discover/movie")
        )
        assertEquals(
            "a path with no version segment still works",
            TmdbLegMeter.DETAIL,
            TmdbLegMeter.legForPath("/movie/550")
        )
        assertEquals(TmdbLegMeter.OTHER, TmdbLegMeter.legForPath(""))
        assertEquals(TmdbLegMeter.OTHER, TmdbLegMeter.legForPath("/"))
    }

    @Test
    fun `recording a request counts the leg its path names`() {
        TmdbLegMeter.recordRequest("/3/movie/550")
        TmdbLegMeter.recordRequest("/3/discover/movie")
        TmdbLegMeter.recordRequest("/3/discover/movie")

        assertEquals(1, TmdbLegMeter.countOf(TmdbLegMeter.DETAIL))
        assertEquals(2, TmdbLegMeter.countOf(TmdbLegMeter.DISCOVER))
        assertEquals(0, TmdbLegMeter.countOf(TmdbLegMeter.HERO_IMAGES))
    }

    @Test
    fun `canonical join timeouts are traced beside joins`() {
        TmdbLegMeter.recordJoin("detailTmdb")
        TmdbLegMeter.recordJoinTimeout("detailTmdb")
        val line = TmdbLegMeter.line()

        assertTrue("joins are still counted", line.contains(" joins=detailTmdb:1"))
        assertTrue(
            "the timeout count is named by kind beside joins",
            line.contains(" joinTimeouts=detailTmdb:1")
        )
        assertEquals(1, TmdbLegMeter.joinTimeoutCountForTest("detailTmdb"))
    }

    @Test
    fun `the diagnostics line names every leg and renders beside calls`() {
        TmdbLegMeter.recordRequest("/3/tv/1399/season/1")
        val line = TmdbLegMeter.line()

        assertTrue("the line names itself", line.startsWith("calls-tmdb-legs: "))
        listOf(
            "detail=0",
            "season=1",
            "discover=0",
            "heroImages=0",
            "trending=0",
            "search=0",
            "find=0",
            "other=0"
        ).forEach { column ->
            assertTrue("missing $column in: $line", line.contains(column))
        }
    }
}
