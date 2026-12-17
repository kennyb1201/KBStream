package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Smoothness round 3 follow-up, Batch A (spec 2026-12-17). */
class LandscapeBannerChainTest {

    private val thumb = "https://assets.fanart.tv/fanart/movies/603/moviethumb/t.jpg"
    private val banner = "https://assets.fanart.tv/fanart/movies/603/moviebanner/b.jpg"
    private val tmdb = "https://image.tmdb.org/t/p/w780/backdrop.jpg"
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

    private fun resolve(
        tmdbArt: Pair<String?, String?>,
        fanartThumb: String? = null,
        fanartBanner: String? = null,
        request: LandscapeArtRequest
    ): Pair<String?, String?> = landscapeArtEntry(
        tmdbArt = mergeFanartLandscapeArt(tmdbArt, fanartThumb, fanartBanner, request),
        request = request
    )

    @Test
    fun `the chain ranks thumb then TMDB then banner then add-on`() {
        assertEquals(
            "thumb wins over backdrop and banner",
            thumb to null,
            resolve(tmdb to logo, fanartThumb = thumb, fanartBanner = banner, request = request())
        )
        assertEquals(
            "backdrop wins when there is no thumb",
            tmdb to logo,
            resolve(tmdb to logo, fanartBanner = banner, request = request())
        )
        assertEquals(
            "banner is last resort before add-on",
            banner to null,
            resolve(null to null, fanartBanner = banner, request = request())
        )
        assertEquals(
            "banner still beats the add-on background",
            banner to null,
            resolve(
                null to null,
                fanartBanner = banner,
                request = request(addonBackdrop = "https://addon/backdrop.jpg")
            )
        )
        assertEquals(
            "nothing falls back to the add-on background",
            "https://addon/backdrop.jpg" to null,
            resolve(null to null, request = request(addonBackdrop = "https://addon/backdrop.jpg"))
        )
    }

    @Test
    fun `pinned rails keep blank markers and collections leave TMDB untouched`() {
        assertEquals(
            "" to "",
            resolve(
                null to null,
                fanartThumb = thumb,
                fanartBanner = banner,
                request = request(tmdbOnly = true)
            )
        )
        assertEquals(
            tmdb to logo,
            mergeFanartLandscapeArt(
                tmdbArt = tmdb to logo,
                fanartThumb = thumb,
                fanartBanner = banner,
                request = request(type = ART_TYPE_COLLECTION)
            )
        )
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
    fun `the disk prefix is v2 so v1 banner rows are never read`() {
        assertEquals("landscape_art_v2:", LANDSCAPE_ART_DISK_PREFIX)
        assertTrue(landscapeArtDiskKey("movie:tt1").startsWith("landscape_art_v2:"))
        assertFalse(landscapeArtDiskKey("movie:tt1").startsWith("landscape_art_v1:"))
    }

    @Test
    fun `both cards fit only banners and keep baked-title logo suppression`() {
        listOf(
            "com/kennyb1201/kbstream/ui/components/LandscapeCard.kt",
            "com/kennyb1201/kbstream/ui/components/touch/TouchLandscapeCard.kt"
        ).forEach { path ->
            val source = source(path)
            assertTrue(source.contains("val bakedTitle = artHasBakedTitle || isFanartArtworkUrl(backdropUrl)"))
            assertTrue(source.contains("val fitBanner = isFanartBannerUrl(backdropUrl)"))
            assertTrue(
                source.contains("contentScale = if (fitBanner) ContentScale.Fit else ContentScale.Crop")
            )
            assertTrue(source.contains("val showLogo = !bakedTitle && logo != null && !logoFailed"))
        }
    }

    @Test
    fun `no resolver returns a banner above a non-blank TMDB backdrop`() {
        val art = source("com/kennyb1201/kbstream/ui/components/LandscapeArt.kt")
        val global = source("com/kennyb1201/kbstream/ui/components/GlobalLandscapeArt.kt")
        assertTrue(art.contains("mergeFanartLandscapeArt("))
        assertTrue(global.contains("mergeFanartLandscapeArt("))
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
