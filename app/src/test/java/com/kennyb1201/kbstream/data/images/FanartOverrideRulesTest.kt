package com.kennyb1201.kbstream.data.images

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.ImageOverrideRowRules
import com.kennyb1201.kbstream.ui.components.imageOverrideBackdropUrl
import com.kennyb1201.kbstream.ui.components.imageOverrideCardBackdropUrl
import com.kennyb1201.kbstream.ui.components.imageOverridePosterUrl
import com.kennyb1201.kbstream.ui.components.imageOverrideLogoUrl
import com.kennyb1201.kbstream.ui.detail.DetailMediaRow
import com.kennyb1201.kbstream.ui.detail.MediaTab
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F4: Fanart override rows, sync compatibility, the logo slot and view-only disc art. */
class FanartOverrideRulesTest {

    private val fanart = "https://assets.fanart.tv/fanart/movies/603/banner.jpg"

    @Test
    fun `fanart row round-trips through the sync payload and old tmdb rows default to tmdb`() {
        val row = ImageOverrideEntity(
            key = ImageOverrides.key(603, ImageOverrides.TYPE_BACKDROP, ImageOverrides.SCREEN_LANDSCAPE_CARD),
            tmdbId = 603,
            type = ImageOverrides.TYPE_BACKDROP,
            screen = ImageOverrides.SCREEN_LANDSCAPE_CARD,
            imagePath = "",
            source = ImageOverrides.SOURCE_FANART,
            remoteUrl = fanart
        )
        val payload = ImageOverrideRowRules.payload(row, 42L)
        assertEquals("", payload["imagePath"]?.toString()?.trim('"'))
        assertEquals("fanart", payload["source"]?.toString()?.trim('"'))
        val restored = ImageOverrideRowRules.entity(row.key, payload)
        assertEquals(fanart, restored?.remoteUrl)
        assertEquals(ImageOverrides.SOURCE_FANART, restored?.source)

        val legacy = buildJsonObject {
            put("key", row.key)
            put("tmdbId", 603)
            put("type", ImageOverrides.TYPE_BACKDROP)
            put("screen", ImageOverrides.SCREEN_DETAIL)
            put("imagePath", "/legacy.jpg")
        }
        val old = ImageOverrideRowRules.entity(row.key, legacy)
        assertEquals(ImageOverrides.SOURCE_TMDB, old?.source)
        assertEquals("/legacy.jpg", old?.imagePath)
    }

    @Test
    fun `an unknown source is skipped safely rather than painted`() {
        val payload = buildJsonObject {
            put("key", "603:backdrop:detail")
            put("tmdbId", 603)
            put("type", "backdrop")
            put("screen", "detail")
            put("imagePath", "")
            put("source", "future-source")
        }
        assertNull(ImageOverrideRowRules.entity("603:backdrop:detail", payload))
    }

    @Test
    fun `a fanart landscape override resolves to bigpreview and a logo override resolves original`() {
        val mirror = mapOf(
            "603:backdrop:landscape_card" to ImageOverrides.FANART_PREFIX + fanart,
            "603:logo:logo" to ImageOverrides.FANART_PREFIX + fanart
        )
        assertEquals(
            "https://assets.fanart.tv/bigpreview/movies/603/banner.jpg",
            imageOverrideCardBackdropUrl(mirror, "tmdb:603", fallbackUrl = "tmdb")
        )
        assertEquals(fanart, imageOverrideLogoUrl(mirror, 603, fallbackUrl = "tmdb-logo"))
        assertTrue(ImageOverrides.isFanartValue(mirror.values.first()))
    }

    @Test
    fun `a chosen still is downgraded to the surface rung after the override`() {
        val hero = mapOf(
            ImageOverrides.key(603, ImageOverrides.TYPE_BACKDROP, ImageOverrides.SCREEN_HOME_HERO)
                to "/chosen.jpg"
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/chosen.jpg",
            imageOverrideBackdropUrl(
                hero,
                tmdbId = 603,
                screen = ImageOverrides.SCREEN_HOME_HERO,
                fallbackUrl = "https://image.tmdb.org/t/p/w1280/fallback.jpg"
            )
        )
        assertEquals(
            "https://image.tmdb.org/t/p/original/chosen.jpg",
            imageOverrideBackdropUrl(
                hero,
                tmdbId = 603,
                screen = ImageOverrides.SCREEN_HOME_HERO,
                fallbackUrl = null,
                base = com.kennyb1201.kbstream.data.tmdb.TmdbRepository.BACKDROP_BASE_FULL
            )
        )
        val card = mapOf(
            ImageOverrides.key(603, ImageOverrides.TYPE_BACKDROP, ImageOverrides.SCREEN_LANDSCAPE_CARD)
                to "/chosen.jpg"
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w780/chosen.jpg",
            imageOverrideCardBackdropUrl(card, "tmdb:603", fallbackUrl = null)
        )
        val poster = mapOf(
            ImageOverrides.key(603, ImageOverrides.TYPE_POSTER, ImageOverrides.SCREEN_POSTER)
                to "/chosen.jpg"
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w342/chosen.jpg",
            imageOverridePosterUrl(poster, "tmdb:603", fallbackUrl = null, requestWidthPx = 248)
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w500/chosen.jpg",
            imageOverridePosterUrl(poster, "tmdb:603", fallbackUrl = null, requestWidthPx = 372)
        )
    }

    @Test
    fun `the logo slot has a reset and character art explains why it is not a backdrop`() {
        val key = ImageOverrides.key(603, ImageOverrides.TYPE_LOGO, ImageOverrides.SCREEN_LOGO)
        assertTrue(
            ImageOverrides.hasOverride(mapOf(key to ImageOverrides.FANART_PREFIX + fanart), 603, ImageOverrides.TYPE_LOGO)
        )
        val rows = DetailMediaRow.overrideRows(MediaTab.CLEARART, hasOverride = true)
        assertEquals(
            listOf(R.string.detail_override_set_as_logo, R.string.detail_override_reset),
            rows.map { it.labelRes }
        )
        assertEquals(ImageOverrides.SCREEN_LOGO, rows.first().screen)
        val character = DetailMediaRow.overrideRows(MediaTab.CHARACTER_ART, hasOverride = false)
        assertEquals(R.string.detail_override_set_as_character_desc, character.single().descriptionRes)
    }

    @Test
    fun `disc art opens an explainer instead of silence`() {
        val rows = DetailMediaRow.overrideRows(MediaTab.DISC_ART, hasOverride = false)
        assertEquals(R.string.detail_override_no_disc_surface, rows.single().labelRes)
        assertFalse(rows.single().isEnabled)
    }
}
