package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.fanart.FanartArt
import com.kennyb1201.kbstream.data.fanart.FanartImage
import com.kennyb1201.kbstream.data.images.ImageOverrides
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F3: the new Fanart Media pages, their tabs, order and view flags. */
class DetailMediaFanartTypesTest {

    private fun img(name: String, lang: String = "en", likes: Int = 0, season: String? = null) =
        FanartImage(
            url = "https://assets.fanart.tv/fanart/movies/1/$name",
            lang = lang,
            likes = likes,
            season = season
        )

    private val bundle = FanartArt(
        banners = listOf(img("banner-fr.jpg", lang = "fr", likes = 50), img("banner-en.jpg", likes = 1)),
        movieArt = listOf(img("movieart.jpg")),
        seasonBanners = listOf(img("season-banner.jpg", season = "2")),
        thumbs = listOf(img("thumb.jpg")),
        seasonThumbs = listOf(img("season-thumb.jpg", season = "3")),
        clearart = listOf(img("clearart.png")),
        characterArt = listOf(img("character.png")),
        discArt = listOf(img("disc.png"))
    )

    @Test
    fun `new tabs appear in the required order and only when art exists`() {
        val tabs = DetailMediaRow.tabs(
            videoCount = 0,
            backdropCount = 1,
            posterCount = 1,
            themeCount = 1,
            bannerCount = 1,
            thumbCount = 1,
            clearartCount = 1,
            characterCount = 1,
            discCount = 1
        )
        assertEquals(
            listOf(
                MediaTab.BACKDROPS, MediaTab.POSTERS,
                MediaTab.BANNERS, MediaTab.THUMBS, MediaTab.CLEARART,
                MediaTab.CHARACTER_ART, MediaTab.DISC_ART, MediaTab.THEMES
            ),
            tabs
        )
        assertEquals(
            listOf(MediaTab.BACKDROPS, MediaTab.POSTERS),
            DetailMediaRow.tabs(0, 1, 1, 0, 0, 0, 0, 0, 0)
        )
    }

    @Test
    fun `banners fold movie and season art with English first and a season label`() {
        val cards = DetailMediaArt.banners(bundle)
        assertEquals("banner-en.jpg", cards[0].id.substringAfterLast('/'))
        assertTrue(cards.any { it.title.contains("Season 2") })
        assertTrue(cards.any { it.fullImageUrl?.endsWith("movieart.jpg") == true })
        assertTrue(cards.all { it.fitContained && !it.portrait })
        assertTrue(cards.all { it.remoteUrl != null && it.imagePath == null })
        assertTrue(cards.all { it.artSource == ImageOverrides.SOURCE_FANART })
    }

    @Test
    fun `thumbs fold season thumbs and rank by likes within English`() {
        val cards = DetailMediaArt.thumbs(bundle)
        assertEquals(2, cards.size)
        assertTrue(cards.any { it.title.contains("Season 3") })
        assertTrue(cards.all { it.imageUrl?.contains("/bigpreview/") == true })
    }

    @Test
    fun `transparent pages are marked transparent and fit contained`() {
        listOf(
            DetailMediaArt.clearart(bundle),
            DetailMediaArt.characterArt(bundle),
            DetailMediaArt.discArt(bundle)
        ).forEach { cards ->
            assertEquals(1, cards.size)
            assertTrue(cards.single().transparent)
            assertTrue(cards.single().fitContained)
            assertFalse(cards.single().portrait)
        }
        assertTrue(DetailMediaArt.banners(FanartArt()).isEmpty())
        assertTrue(DetailMediaArt.thumbs(null).isEmpty())
        assertTrue(DetailMediaArt.clearart(null).isEmpty())
        assertTrue(DetailMediaArt.characterArt(null).isEmpty())
        assertTrue(DetailMediaArt.discArt(null).isEmpty())
    }

    @Test
    fun `existing fanart backdrop and poster cards now carry an override source`() {
        val fanart = FanartArt(
            backgrounds = listOf(img("backdrop.jpg")),
            posters = listOf(img("poster.jpg"))
        )
        val backdrop = DetailMediaArt.backdrops(emptyList(), fanart).single()
        val poster = DetailMediaArt.posters(emptyList(), fanart).single()
        assertEquals(ImageOverrides.SOURCE_FANART, backdrop.artSource)
        assertEquals(ImageOverrides.SOURCE_FANART, poster.artSource)
        assertEquals(backdrop.fullImageUrl, backdrop.remoteUrl)
    }
}
