package com.kennyb1201.kbstream.data.tvdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * TVDB artwork gap-fill rules (spec 2026-12-14, F4).
 *
 * Pure JVM pins: TVDB is used only when TMDB and Fanart both miss; language
 * preference ranks its artwork; a kids profile drops foreign-language art and
 * prefers clean (textless) art.
 */
class TvdbArtworkTest {

    @Test
    fun `existing sources win and TVDB is the last rung`() {
        assertEquals("tmdb", tvdbArtFallback("tmdb", "fanart", "tvdb"))
        assertEquals("fanart", tvdbArtFallback(null, "fanart", "tvdb"))
        assertEquals("fanart", tvdbArtFallback("  ", "fanart", "tvdb"))
        assertEquals("tvdb", tvdbArtFallback(null, null, "tvdb"))
        assertNull(tvdbArtFallback(null, null, null))
    }

    @Test
    fun `preferred language ranks first, then textless, then English, then other`() {
        val artworks = listOf(
            TvdbArtwork(image = "ger.jpg", language = "ger", type = TVDB_ART_POSTER, score = 10),
            TvdbArtwork(image = "eng.jpg", language = "eng", type = TVDB_ART_POSTER, score = 9),
            TvdbArtwork(image = "none.jpg", language = null, type = TVDB_ART_POSTER, score = 8),
            TvdbArtwork(image = "spa.jpg", language = "spa", type = TVDB_ART_POSTER, score = 7)
        )
        assertEquals(
            "spa.jpg",
            pickTvdbArtwork(artworks, TVDB_ART_POSTER, preferred = "spa")
        )
    }

    @Test
    fun `textless beats English when no preferred language artwork exists`() {
        val artworks = listOf(
            TvdbArtwork(image = "eng.jpg", language = "eng", type = TVDB_ART_BACKGROUND, score = 100),
            TvdbArtwork(image = "none.jpg", language = null, type = TVDB_ART_BACKGROUND, score = 1)
        )
        assertEquals(
            "none.jpg",
            pickTvdbArtwork(artworks, TVDB_ART_BACKGROUND, preferred = "jpn")
        )
    }

    @Test
    fun `a kids profile drops foreign-language art`() {
        val artworks = listOf(
            TvdbArtwork(image = "spa.jpg", language = "spa", type = TVDB_ART_POSTER, score = 100),
            TvdbArtwork(image = "ger.jpg", language = "ger", type = TVDB_ART_POSTER, score = 1)
        )
        // Kids with an English app: only foreign art exists, so nothing is shown.
        assertEquals(
            null,
            pickTvdbArtwork(artworks, TVDB_ART_POSTER, preferred = "eng", kidsProfile = true)
        )
        // A non-kids profile may use the higher-scored foreign artwork.
        assertEquals(
            "spa.jpg",
            pickTvdbArtwork(artworks, TVDB_ART_POSTER, preferred = "eng", kidsProfile = false)
        )
    }

    @Test
    fun `a kids profile prefers textless art over text-bearing art`() {
        val artworks = listOf(
            TvdbArtwork(
                image = "text.jpg",
                language = "eng",
                type = TVDB_ART_BACKGROUND,
                score = 100,
                includesText = true
            ),
            TvdbArtwork(
                image = "clean.jpg",
                language = "eng",
                type = TVDB_ART_BACKGROUND,
                score = 1,
                includesText = false
            )
        )
        assertEquals(
            "clean.jpg",
            pickTvdbArtwork(artworks, TVDB_ART_BACKGROUND, preferred = "eng", kidsProfile = true)
        )
    }

    @Test
    fun `the three series kinds are picked from one artwork list`() {
        val artworks = listOf(
            TvdbArtwork(image = "poster.jpg", type = TVDB_ART_POSTER, language = "eng"),
            TvdbArtwork(image = "banner.jpg", type = TVDB_ART_BANNER, language = "eng"),
            TvdbArtwork(image = "background.jpg", type = TVDB_ART_BACKGROUND, language = "eng"),
            TvdbArtwork(image = "movie-poster.jpg", type = 14, language = "eng")
        )
        val art = pickTvdbArt(artworks, preferred = "eng")
        assertEquals("poster.jpg", art.poster)
        assertEquals("banner.jpg", art.banner)
        assertEquals("background.jpg", art.background)
    }

    @Test
    fun `app language tags map to TVDB three-letter codes`() {
        assertEquals("eng", tvdbArtLanguage("en"))
        assertEquals("eng", tvdbArtLanguage("en-US"))
        assertEquals("spa", tvdbArtLanguage("es"))
        assertEquals("jpn", tvdbArtLanguage("ja"))
        assertEquals("eng", tvdbArtLanguage("eng"))
        assertNull(tvdbArtLanguage(""))
    }
}
