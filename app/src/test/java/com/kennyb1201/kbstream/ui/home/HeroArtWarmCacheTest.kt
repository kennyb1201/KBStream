package com.kennyb1201.kbstream.ui.home

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * What a hero switch can publish before any leg answers (spec 2026-12-11, F1).
 *
 * The 6898 paste: `resolveP50=596ms drawP50=29ms` - the switch is the artwork
 * URL resolve, not the decode, and the lookahead had already resolved that URL
 * for most of the cards walked over. These pin the two questions the settle
 * asks: which known URL to publish, and whether the card's own art is already
 * known at all.
 */
class HeroArtWarmCacheTest {

    @Before
    fun setUp() = HeroArtWarmCache.reset()

    @After
    fun tearDown() = HeroArtWarmCache.reset()

    @Test
    fun `the first backdrop is the first known URL, in the order the fix names`() {
        assertEquals(
            "what the lookahead warmed is this card's own art, so it wins",
            "warm",
            heroFirstBackdrop("warm", "cache", "detail", "card")
        )
        assertEquals(
            "then the artwork repository's answer",
            "cache",
            heroFirstBackdrop(null, "cache", "detail", "card")
        )
        assertEquals(
            "then the detail's backdrop",
            "detail",
            heroFirstBackdrop(null, "", "detail", "card")
        )
        assertEquals(
            "and the card's own background is the last thing that cannot be wrong",
            "card",
            heroFirstBackdrop(null, null, null, "card")
        )
    }

    @Test
    fun `a blank rung is not an answer`() {
        assertEquals(
            "an empty string is a miss, not a URL",
            "card",
            heroFirstBackdrop("", "  ", null, "card")
        )
        assertNull("nothing known is nothing known", heroFirstBackdrop(null, "", null, null))
    }

    @Test
    fun `the logo has no card rung`() {
        assertEquals("warm logo", "logo", heroFirstLogo("logo", "cached-logo"))
        assertEquals("cached logo", "cached-logo", heroFirstLogo(null, "cached-logo"))
        assertNull(
            "a title has no background-logo fallback, so nothing is the answer",
            heroFirstLogo(null, " ")
        )
    }

    @Test
    fun `the warm cache is keyed by the card, and carries its tmdb id`() {
        HeroArtWarmCache.put(
            id = "tt1234",
            type = "movie",
            known = HeroArtWarmCache.Known(
                backdropUrl = "https://image/back.jpg",
                logoUrl = null,
                tmdbId = 42
            )
        )

        val known = HeroArtWarmCache.peek("tt1234", "movie")
        assertEquals("https://image/back.jpg", known?.backdropUrl)
        assertEquals("the tmdb id is what lets a tt card skip the detail", 42, known?.tmdbId)
        assertNull(
            "the key is the card's own type and id - no title, no position",
            HeroArtWarmCache.peek("tt1234", "series")
        )
        assertNull("and an unvisited card is absent", HeroArtWarmCache.peek("tt99", "movie"))
    }

    @Test
    fun `a known answer with no art is not filed`() {
        HeroArtWarmCache.put("tt1", "movie", HeroArtWarmCache.Known())
        assertNull(
            "an empty answer is not a known URL, and filing it would hide the real one",
            HeroArtWarmCache.peek("tt1", "movie")
        )
    }
}
