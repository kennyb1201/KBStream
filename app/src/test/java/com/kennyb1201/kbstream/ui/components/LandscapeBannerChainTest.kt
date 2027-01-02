package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** House style 2026-12-30: clean + corner clearlogo, baked-only suppress. */
class LandscapeBannerChainTest {

    private val thumb = "https://assets.fanart.tv/fanart/movies/603/moviethumb/t.jpg"
    private val banner = "https://assets.fanart.tv/fanart/movies/603/moviebanner/b.jpg"
    private val background = "https://assets.fanart.tv/fanart/movies/603/moviebackground/c.jpg"
    private val fanartLogo = "https://assets.fanart.tv/fanart/movies/603/movie/logo.png"
    private val tmdb = "https://image.tmdb.org/t/p/w780/backdrop.jpg"
    private val tmdbFallback = "https://image.tmdb.org/t/p/w780/english.jpg"
    private val logo = "https://image.tmdb.org/t/p/w500/logo.png"

    private fun request(
        addonBackdrop: String? = null,
        tmdbOnly: Boolean = false,
        type: String = "movie"
    ) = LandscapeArtRequest(
        id = "tt1",
        type = type,
        addonBackdrop = addonBackdrop,
        tmdbOnly = tmdbOnly
    )

    private fun decision(
        clean: String? = tmdb,
        fallback: String? = null,
        tmdbLogo: String? = logo,
        fanartBackground: String? = null,
        fanartLogo: String? = null,
        fanartThumb: String? = null,
        fanartBanner: String? = null,
        request: LandscapeArtRequest = request()
    ) = decideLandscapeArt(
        LandscapeArtSources(
            tmdbClean = clean,
            tmdbFallback = fallback,
            tmdbLogo = tmdbLogo,
            fanartBackground = fanartBackground,
            fanartLogo = fanartLogo,
            fanartThumb = fanartThumb,
            fanartBanner = fanartBanner
        ),
        request
    )

    @Test
    fun `clean TMDB plus corner logo beats every baked fanart candidate`() {
        val art = decision(
            fanartThumb = thumb,
            fanartBanner = banner,
            fanartBackground = background,
            fanartLogo = fanartLogo
        )
        assertEquals(tmdb, art.backdropUrl)
        assertEquals(logo, art.logoUrl)
        assertFalse("clean art keeps the corner", art.baked)
        assertEquals(LandscapeArtSource.TMDB_CLEAN, art.source)
    }

    @Test
    fun `fanart clean background joins the chain and pairs with a corner logo`() {
        val art = decision(
            clean = null,
            tmdbLogo = null,
            fanartBackground = background,
            fanartLogo = fanartLogo,
            fanartThumb = thumb
        )
        assertEquals(background, art.backdropUrl)
        assertEquals(fanartLogo, art.logoUrl)
        assertFalse(art.baked)
        assertEquals(LandscapeArtSource.FANART_CLEAN, art.source)
    }

    @Test
    fun `baked TMDB fallback suppresses the corner even when a logo is known`() {
        val art = decision(clean = null, fallback = tmdbFallback, tmdbLogo = logo)
        assertEquals(tmdbFallback, art.backdropUrl)
        assertEquals(null, art.logoUrl)
        assertTrue("never rescue a baked backdrop with a second logo", art.baked)
        assertEquals(LandscapeArtSource.TMDB_BAKED, art.source)
    }

    @Test
    fun `fanart thumb ranks above TMDB fallback and banner stays last`() {
        val art = decision(
            clean = null,
            fallback = tmdbFallback,
            tmdbLogo = logo,
            fanartThumb = thumb,
            fanartBanner = banner
        )
        assertEquals(thumb, art.backdropUrl)
        assertEquals(null, art.logoUrl)
        assertTrue(art.baked)
        assertEquals(LandscapeArtSource.FANART_THUMB, art.source)
    }

    @Test
    fun `en TMDB backdrop without a known logo stays baked and suppressed`() {
        val art = decision(clean = null, fallback = tmdbFallback, tmdbLogo = null)
        assertEquals(tmdbFallback, art.backdropUrl)
        assertEquals(null, art.logoUrl)
        assertTrue(art.baked)
        assertEquals(LandscapeArtSource.TMDB_BAKED, art.source)
        assertEquals("tmdb-baked", art.suppressedBy)
    }

    @Test
    fun `fanart clean background ranks ahead of the en TMDB rescue`() {
        val art = decision(
            clean = null,
            fallback = tmdbFallback,
            tmdbLogo = logo,
            fanartBackground = background
        )
        assertEquals(background, art.backdropUrl)
        assertEquals(logo, art.logoUrl)
        assertFalse(art.baked)
        assertEquals(LandscapeArtSource.FANART_CLEAN, art.source)
    }

    @Test
    fun `thumb and banner are baked-only fallbacks and suppress the corner`() {
        val withThumb = decision(clean = null, tmdbLogo = logo, fanartThumb = thumb)
        assertEquals(thumb, withThumb.backdropUrl)
        assertEquals(null, withThumb.logoUrl)
        assertTrue(withThumb.baked)

        val withBanner = decision(
            clean = null,
            tmdbLogo = logo,
            fanartBanner = banner,
            request = request(addonBackdrop = "https://addon/backdrop.jpg")
        )
        assertEquals(banner, withBanner.backdropUrl)
        assertEquals(null, withBanner.logoUrl)
        assertTrue(withBanner.baked)
    }

    @Test
    fun `addon fallback is baked and never draws a logo or title pair`() {
        val art = decision(
            clean = null,
            tmdbLogo = logo,
            request = request(addonBackdrop = "https://addon/backdrop.jpg")
        )
        assertEquals("https://addon/backdrop.jpg", art.backdropUrl)
        assertEquals(null, art.logoUrl)
        assertTrue(art.baked)
        assertEquals("addon", art.suppressedBy)
    }

    @Test
    fun `top ten tmdbOnly keeps its legacy pair and logo treatment`() {
        val art = decision(
            clean = null,
            fallback = tmdbFallback,
            tmdbLogo = logo,
            fanartThumb = thumb,
            fanartBanner = banner,
            request = request(tmdbOnly = true)
        )
        assertEquals(tmdbFallback, art.backdropUrl)
        assertEquals(logo, art.logoUrl)
        assertFalse("fenced Top 10 cards keep the corner treatment", art.baked)
    }

    @Test
    fun `fanart banner and thumb urls are told apart by path segment`() {
        assertTrue(isFanartBannerUrl("https://assets.fanart.tv/bigpreview/movies/603/moviebanner/b.jpg"))
        assertTrue(isFanartBannerUrl("https://assets.fanart.tv/fanart/movies/603/banner.jpg"))
        assertFalse(isFanartBannerUrl(thumb))
        assertFalse(isFanartBannerUrl(tmdb))
        assertFalse(isFanartBannerUrl(null))
    }

    @Test
    fun `the disk prefix is v5 with a language segment`() {
        assertEquals("landscape_art_v6:", LANDSCAPE_ART_DISK_PREFIX)
        assertTrue(landscapeArtDiskKey("movie:tt1").startsWith("landscape_art_v6:"))
        assertFalse(landscapeArtDiskKey("movie:tt1").startsWith("landscape_art_v2:"))
        assertTrue(landscapeArtDiskKey("movie:tt1", "de") != landscapeArtDiskKey("movie:tt1", "en,null"))
    }

    @Test
    fun `both cards consume the baked verdict and never re-derive it from a URL`() {
        listOf(
            "com/kennyb1201/kbstream/ui/components/LandscapeCard.kt",
            "com/kennyb1201/kbstream/ui/components/touch/TouchLandscapeCard.kt"
        ).forEach { path ->
            val source = source(path)
            assertFalse(source.contains("artHasBakedTitle || isFanartArtworkUrl(backdropUrl)"))
            assertFalse(source.contains("val bakedTitle = artHasBakedTitle"))
            assertTrue(source.contains("bakedTitle: Boolean = false"))
            assertTrue(source.contains("val fitBanner = isFanartBannerUrl(backdropUrl)"))
            assertTrue(
                source.contains("contentScale = if (fitBanner) ContentScale.Fit else ContentScale.Crop")
            )
            assertTrue(source.contains("val showLogo = !bakedTitle && logo != null && !logoFailed"))
        }
    }

    @Test
    fun `the resolver carries provenance and never lets a banner beat clean art`() {
        val art = source("com/kennyb1201/kbstream/ui/components/LandscapeArt.kt")
        val global = source("com/kennyb1201/kbstream/ui/components/GlobalLandscapeArt.kt")
        assertTrue(art.contains("internal fun decideLandscapeArt("))
        assertTrue(art.contains("LandscapeArtSources("))
        assertTrue(art.contains("baked = true"))
        assertTrue(global.contains("landscapeArtCandidatesAnswer("))
        assertTrue(global.contains("decideLandscapeArt("))
        assertFalse(art.contains("if (!fanartUrl.isNullOrBlank()) return fanartUrl to null"))
    }

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
