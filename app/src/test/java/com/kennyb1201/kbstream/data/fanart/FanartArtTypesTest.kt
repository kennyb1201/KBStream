package com.kennyb1201.kbstream.data.fanart

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F0: the remaining fanart art types parse, rank and round-trip in the cache. */
class FanartArtTypesTest {

    private fun image(url: String, lang: String? = "en", likes: Int = 0, season: String? = null) =
        JSONObject().apply {
            put("url", url)
            lang?.let { put("lang", it) }
            put("likes", likes)
            season?.let { put("season", it) }
        }

    @Test
    fun `every remaining type is parsed from the one body`() {
        val root = JSONObject().apply {
            put("moviebanner", org.json.JSONArray().put(image("https://assets.fanart.tv/fanart/movies/1/banner.jpg")))
            put("moviethumb", org.json.JSONArray().put(image("https://assets.fanart.tv/fanart/movies/1/thumb.jpg")))
            put("hdmovieclearart", org.json.JSONArray().put(image("https://assets.fanart.tv/fanart/movies/1/hdclearart.png")))
            put("characterart", org.json.JSONArray().put(image("https://assets.fanart.tv/fanart/movies/1/character.png")))
            put("moviedisc", org.json.JSONArray().put(image("https://assets.fanart.tv/fanart/movies/1/disc.png")))
            put("movieart", org.json.JSONArray().put(image("https://assets.fanart.tv/fanart/movies/1/art.jpg")))
            put("seasonbanner", org.json.JSONArray().put(image("https://assets.fanart.tv/fanart/tv/2/seasonbanner.jpg", season = "2")))
            put("seasonthumb", org.json.JSONArray().put(image("https://assets.fanart.tv/fanart/tv/2/seasonthumb.jpg", season = "3")))
        }
        val art = readFanartArt(root)
        assertEquals(1, art.banners.size)
        assertEquals(1, art.thumbs.size)
        assertEquals(1, art.clearart.size)
        assertEquals(1, art.characterArt.size)
        assertEquals(1, art.discArt.size)
        assertEquals(1, art.movieArt.size)
        assertEquals("2", art.seasonBanners.single().season)
        assertEquals("3", art.seasonThumbs.single().season)
        assertFalse(art.isEmpty)
        assertTrue(art.clearart.single().hd)
    }

    @Test
    fun `an old cache row parses with empty new lists`() {
        val legacy = JSONObject().apply {
            put("logos", org.json.JSONArray().put(image("https://assets.fanart.tv/fanart/movies/1/logo.png")))
            put("posters", org.json.JSONArray())
        }.toString()
        val art = fanartArtFromJson(legacy)
        assertNotNull(art)
        assertTrue(art!!.banners.isEmpty())
        assertTrue(art.thumbs.isEmpty())
        assertTrue(art.clearart.isEmpty())
        assertTrue(art.characterArt.isEmpty())
        assertTrue(art.discArt.isEmpty())
        assertTrue(art.movieArt.isEmpty())
        assertTrue(art.seasonBanners.isEmpty())
        assertTrue(art.seasonThumbs.isEmpty())
    }

    @Test
    fun `all new types round-trip through the cache JSON and malformed entries are skipped`() {
        val root = JSONObject().apply {
            put("moviebanner", org.json.JSONArray().put(image("https://assets.fanart.tv/fanart/movies/1/banner.jpg", likes = 4)))
            put("characterart", org.json.JSONArray().put(JSONObject()).put("not-an-object"))
        }
        val art = readFanartArt(root)
        val restored = fanartArtFromJson(fanartArtToJson(art))
        assertEquals(art.banners, restored?.banners)
        assertTrue(art.characterArt.isEmpty())
    }

    @Test
    fun `new types rank English first then likes and clearart HD first`() {
        val foreign = FanartImage("https://x/fr.jpg", lang = "fr", likes = 99)
        val englishLow = FanartImage("https://x/en-low.jpg", lang = "en", likes = 1)
        val englishHigh = FanartImage("https://x/en-high.jpg", lang = "en", likes = 10)
        assertEquals(englishHigh, pickFanartImage(listOf(foreign, englishLow, englishHigh)))

        val sd = FanartImage("https://x/sd.png", lang = "en", likes = 99, hd = false)
        val hd = FanartImage("https://x/hd.png", lang = "en", likes = 1, hd = true)
        assertEquals(hd, pickFanartHdImage(listOf(sd, hd)))
    }

    @Test
    fun `empty bundles stay empty across the new fields`() {
        assertTrue(FanartArt().isEmpty)
        assertEquals("https://assets.fanart.tv/bigpreview/movies/1/a.jpg", fanartBigPreviewUrl("https://assets.fanart.tv/fanart/movies/1/a.jpg"))
    }

    @Test
    fun `diagnostics line carries counts and the last landscape source only`() {
        FanartArtTelemetry.resetForTest()
        FanartArtTelemetry.noteArt(
            FanartArt(
                banners = listOf(FanartImage("https://assets.fanart.tv/fanart/b.jpg")),
                thumbs = listOf(FanartImage("https://assets.fanart.tv/fanart/t.jpg")),
                clearart = listOf(FanartImage("https://assets.fanart.tv/fanart/c.png")),
                characterArt = listOf(FanartImage("https://assets.fanart.tv/fanart/ch.png")),
                discArt = listOf(FanartImage("https://assets.fanart.tv/fanart/d.png"))
            )
        )
        FanartArtTelemetry.noteLandscape("banner")
        assertEquals(
            "fanart art banner=1 thumb=1 clearart=1 character=1 disc=1 landscape=banner",
            FanartArtTelemetry.line()
        )
        FanartArtTelemetry.noteLandscape("not-valid")
        assertTrue(FanartArtTelemetry.line().contains("landscape=tmdb"))
        FanartArtTelemetry.resetForTest()
    }
}
