package com.kennyb1201.kbstream.data.tvdb

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `tvdb season posters with a proven language draw and foreign ones drop`() {
        val images = mapOf(1 to "https://tvdb/s1.png")
        val ids = mapOf(1 to 501)
        val allowed = listOf(
            TvdbArtwork(
                image = "https://tvdb/s1-eng.png",
                language = "eng",
                type = TVDB_ART_SEASON_POSTER,
                seasonId = 501
            )
        )
        assertEquals(
            mapOf(1 to "https://tvdb/s1-eng.png"),
            allowedTvdbSeasonPosters(images, allowed, preferred = "eng", seasonIds = ids)
        )
        val foreign = listOf(
            TvdbArtwork(
                image = "https://tvdb/s1-ger.png",
                language = "ger",
                type = TVDB_ART_SEASON_POSTER,
                seasonId = 501
            )
        )
        assertTrue(
            "foreign TVDB season art drops even for a non-kids profile",
            allowedTvdbSeasonPosters(images, foreign, preferred = "eng", seasonIds = ids)
                .isEmpty()
        )
        val ranked = listOf(
            TvdbArtwork("https://tvdb/ger.png", language = "ger", type = TVDB_ART_SEASON_POSTER, seasonId = 501),
            TvdbArtwork("https://tvdb/eng.png", language = "eng", type = TVDB_ART_SEASON_POSTER, seasonId = 501),
            TvdbArtwork("https://tvdb/none.png", language = null, type = TVDB_ART_SEASON_POSTER, seasonId = 501),
            TvdbArtwork("https://tvdb/spa.png", language = "spa", type = TVDB_ART_SEASON_POSTER, seasonId = 501)
        )
        assertEquals(
            mapOf(1 to "https://tvdb/spa.png"),
            allowedTvdbSeasonPosters(images, ranked, preferred = "spa", seasonIds = ids)
        )
        assertTrue(
            "an empty artwork list proves nothing, so every season drops",
            allowedTvdbSeasonPosters(images, emptyList(), preferred = "eng").isEmpty()
        )
    }

    @Test
    fun `tvdb season image url join proves allowed art and drops foreign or unmatched`() {
        val images = mapOf(
            0 to "https://tvdb/s0.png",
            1 to "https://tvdb/s1.png",
            2 to "https://tvdb/s2.png",
            3 to "https://tvdb/s3.png"
        )
        val artworks = listOf(
            TvdbArtwork("https://tvdb/s0.png", language = "eng", type = TVDB_ART_SEASON_POSTER),
            TvdbArtwork("https://tvdb/s1.png", language = "ger", type = TVDB_ART_SEASON_POSTER),
            TvdbArtwork("https://tvdb/s3.png", language = null, type = TVDB_ART_SEASON_POSTER),
            TvdbArtwork("https://tvdb/other.png", language = "eng", type = TVDB_ART_SEASON_POSTER)
        )
        val allowed = allowedTvdbSeasonPosters(images, artworks, preferred = "eng")
        assertEquals(mapOf(0 to "https://tvdb/s0.png", 3 to "https://tvdb/s3.png"), allowed)
        assertTrue("foreign match drops", !allowed.containsKey(1))
        assertTrue("unmatched season image drops", !allowed.containsKey(2))
        assertTrue(
            "foreign art drops even at season 0",
            allowedTvdbSeasonPosters(
                mapOf(0 to "https://tvdb/s0.png"),
                listOf(TvdbArtwork("https://tvdb/s0.png", language = "ger", type = TVDB_ART_SEASON_POSTER)),
                preferred = "eng"
            ).isEmpty()
        )
    }

    @Test
    fun `season artwork JSON carries season ids and numbers into the filter`() {
        val data = JSONObject(
            """
            {
              "id": 100,
              "seasons": [
                {"id": 501, "number": 0, "image": "https://tvdb/s0.png"},
                {"id": 502, "number": 1, "image": "https://tvdb/s1.png"}
              ],
              "artworks": [
                {"image": "https://tvdb/s0.png", "language": "eng", "type": 7, "seasonId": 501},
                {"image": "https://tvdb/s1.png", "language": "ger", "type": 7, "seasonId": 502}
              ]
            }
            """
        )
        val extras = parseTvdbSeriesExtras(data, "series") ?: error("extras missing")
        assertEquals(mapOf(0 to 501, 1 to 502), extras.seasonIds)
        assertEquals(501, extras.artworks.first().seasonId)
        assertEquals(
            mapOf(0 to "https://tvdb/s0.png"),
            allowedTvdbSeasonPosters(
                seasonImages = extras.seasonImages,
                artworks = extras.artworks,
                preferred = "eng",
                seasonIds = extras.seasonIds
            )
        )
        val direct = parseTvdbArtworks(
            JSONObject(
                """{"artworks":[{"image":"https://tvdb/s2.png","language":"eng","type":7,"seasonNumber":2}]}"""
            )
        )
        assertEquals(2, direct.first().seasonNumber)
    }

    @Test
    fun `season poster filter is applied once in the view model and adds no TVDB call`() {
        val detailVm = source("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt")
        assertTrue(detailVm.contains("import com.kennyb1201.kbstream.data.tvdb.allowedTvdbSeasonPosters"))
        assertTrue(detailVm.contains("_tvdbSeasonPosters.value = allowedTvdbSeasonPosters("))
        assertTrue(detailVm.contains("preferred = tvdbArtLanguage(language)"))
        assertTrue(detailVm.contains("seasonIds = extras.seasonIds"))
        val client = source("com/kennyb1201/kbstream/data/tvdb/TvdbApiClient.kt")
        assertTrue(
            "no per-season extended artwork request was added",
            !client.contains("\"/seasons/\$id/extended\"") &&
                !client.contains("/seasons/\$id/extended")
        )
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
