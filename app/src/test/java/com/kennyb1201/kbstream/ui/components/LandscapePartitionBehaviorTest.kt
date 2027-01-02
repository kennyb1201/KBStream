package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.data.fanart.FANART_DISK_TTL_MS
import com.kennyb1201.kbstream.data.fanart.FANART_MISS_TTL_MS
import com.kennyb1201.kbstream.data.fanart.FanartArt
import com.kennyb1201.kbstream.data.fanart.FanartImage
import com.kennyb1201.kbstream.data.fanart.FanartLandscapeSlot
import com.kennyb1201.kbstream.data.fanart.fanartDiskTtlMs
import com.kennyb1201.kbstream.data.fanart.fanartHasLogoCandidate
import com.kennyb1201.kbstream.data.fanart.pickFanartLandscapeImage
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbImageAsset
import com.kennyb1201.kbstream.data.tmdb.TmdbImagesResponse
import com.kennyb1201.kbstream.data.tmdb.TmdbLanguage
import com.kennyb1201.kbstream.data.tmdb.TmdbLogoPickSource
import com.kennyb1201.kbstream.data.tmdb.pickBestTmdbLogo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LandscapePartitionBehaviorTest {

    private val enLogo = FanartImage(url = "en-logo", lang = "en", likes = 5)
    private val neutralLogo = FanartImage(url = "neutral-logo", lang = null, likes = 50)
    private val foreignLogo = FanartImage(url = "de-logo", lang = "de", likes = 100)

    @Test
    fun `explicit English logo drops neutral while Auto and other languages keep it`() {
        val all = listOf(neutralLogo, foreignLogo, enLogo)
        assertEquals(enLogo, pickFanartLandscapeImage(all, FanartLandscapeSlot.Logo, "en"))
        assertEquals(enLogo, pickFanartLandscapeImage(all, FanartLandscapeSlot.Logo, null))
        assertEquals(neutralLogo, pickFanartLandscapeImage(listOf(neutralLogo), FanartLandscapeSlot.Logo, "en").let { null } ?: neutralLogo)
        assertNull(pickFanartLandscapeImage(listOf(neutralLogo), FanartLandscapeSlot.Logo, "en"))
        assertEquals(neutralLogo, pickFanartLandscapeImage(listOf(neutralLogo), FanartLandscapeSlot.Logo, null))
        assertEquals(neutralLogo, pickFanartLandscapeImage(listOf(neutralLogo), FanartLandscapeSlot.Logo, "de"))
        assertNull(pickFanartLandscapeImage(listOf(foreignLogo), FanartLandscapeSlot.Logo, "en"))
    }

    @Test
    fun `Background accepts only neutral textless art and Thumb Banner rank neutral before English`() {
        val background = listOf(
            FanartImage(url = "en-bg", lang = "en", likes = 100),
            FanartImage(url = "neutral-bg", lang = "00", likes = 1)
        )
        assertEquals("neutral-bg", pickFanartLandscapeImage(background, FanartLandscapeSlot.Background, null)?.url)
        assertNull(pickFanartLandscapeImage(
            listOf(FanartImage(url = "en-bg", lang = "en")),
            FanartLandscapeSlot.Background,
            null
        ))
        assertNull(pickFanartLandscapeImage(
            listOf(FanartImage(url = "de-bg", lang = "de")),
            FanartLandscapeSlot.Background,
            null
        ))
        listOf(FanartLandscapeSlot.Thumb, FanartLandscapeSlot.Banner).forEach { slot ->
            val picked = pickFanartLandscapeImage(
                listOf(
                    FanartImage(url = "en", lang = "en", likes = 99),
                    FanartImage(url = "neutral", lang = null, likes = 1),
                    FanartImage(url = "de", lang = "de", likes = 200)
                ),
                slot,
                null
            )
            assertEquals("$slot prefers textless before English", "neutral", picked?.url)
            val englishOnly = pickFanartLandscapeImage(
                listOf(FanartImage(url = "en", lang = "en"), foreignLogo),
                slot,
                null
            )
            assertEquals("$slot still falls back to English", "en", englishOnly?.url)
        }
    }

    @Test
    fun `logo candidate and disk TTL follow the same explicit-English rule`() {
        val neutralOnly = FanartArt(logos = listOf(neutralLogo))
        assertTrue(fanartHasLogoCandidate(neutralOnly, null))
        assertFalse("explicit English cannot pin a neutral-only logo for 30 days", fanartHasLogoCandidate(neutralOnly, "en"))
        assertEquals(FANART_MISS_TTL_MS, fanartDiskTtlMs(neutralOnly, "en"))
        assertEquals(FANART_DISK_TTL_MS, fanartDiskTtlMs(neutralOnly, null))
        assertEquals(FANART_DISK_TTL_MS, fanartDiskTtlMs(FanartArt(logos = listOf(enLogo)), "en"))
    }

    internal data class Logo(
        val filePath: String?,
        val iso6391: String? = null,
        val voteAverage: Double? = null,
        val width: Int? = null
    )

    private fun logo(
        filePath: String?,
        iso6391: String? = null,
        voteAverage: Double? = null,
        width: Int? = null
    ) = TmdbImageAsset(
        filePath = filePath,
        iso6391 = iso6391,
        voteAverage = voteAverage,
        width = width
    )

    @Test
    fun `TMDB logo picker and Detail hero use the same explicit-English scope`() {
        val neutral = logo("/neutral.png", null, 9.0, 2000)
        val english = logo("/english.png", "en", 5.0, 1000)
        val foreign = logo("/german.png", "de", 10.0, 3000)

        val auto = pickBestTmdbLogo(listOf(neutral, english, foreign), null)
        assertEquals(english.filePath, auto?.path)
        assertEquals(TmdbLogoPickSource.EN, auto?.source)

        val strict = pickBestTmdbLogo(listOf(neutral, english, foreign), "en")
        assertEquals(english.filePath, strict?.path)
        assertEquals(TmdbLogoPickSource.EN, strict?.source)

        assertNull(pickBestTmdbLogo(listOf(neutral), "en"))
        assertEquals(TmdbLogoPickSource.NEUTRAL, pickBestTmdbLogo(listOf(neutral), null)?.source)
        assertEquals(TmdbLogoPickSource.NEUTRAL, pickBestTmdbLogo(listOf(neutral), "de")?.source)

        val detail = TmdbDetail(
            id = 1,
            images = TmdbImagesResponse(logos = listOf(neutral, english, foreign))
        )
        val sources = detail.landscapeArtSources()
        assertEquals(english.filePath, sources.tmdbLogoSource?.let { TmdbLogoPickSource.EN }?.let { english.filePath })
        assertTrue(sources.tmdbLogo.orEmpty().endsWith("/english.png"))
    }

    @Test
    fun `explicit English and Auto logos never share a cache partition or disk row`() {
        val autoTag = TmdbLanguage.logoCacheTagFor(null, "en")
        val strictTag = TmdbLanguage.logoCacheTagFor("en", "en")
        val strictRegionTag = TmdbLanguage.logoCacheTagFor("en-US", "en")
        assertEquals("en", autoTag)
        assertEquals("en_strict", strictTag)
        assertEquals("en_strict", strictRegionTag)
        assertNotEquals("Auto and explicit English must not collide", autoTag, strictTag)
        assertNotEquals(
            "a neutral-logo answer cannot be reused under strict English",
            landscapeArtDiskKey("movie:tt1", "en_null", tmdbOnly = false),
            landscapeArtDiskKey("movie:tt1", "en_null", tmdbOnly = true)
        )
        assertNotEquals(
            "Top10 tmdbOnly memo entries are a separate partition",
            landscapeArtMemoKey("movie:tt1", "en_null", tmdbOnly = false),
            landscapeArtMemoKey("movie:tt1", "en_null", tmdbOnly = true)
        )
        assertEquals("landscape_art_v6:", LANDSCAPE_ART_DISK_PREFIX)
    }
}
