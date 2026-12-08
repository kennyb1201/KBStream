package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ASS render scale (spec 2026-12-08, F6).
 *
 * The glyphs are the frame budget on a weak box, so a low-RAM device renders the
 * overlay at 720p and lets the view scale it; everything else keeps the 1080p
 * cap the overlay has always had. No setting - the tier comes from the platform.
 */
class AssRenderScaleTest {

    @Test
    fun `the weak tier is smaller and still HD`() {
        assertEquals(1280 to 720, AssRenderScale.capFor(lowRamDevice = true))
        assertEquals(1920 to 1080, AssRenderScale.capFor(lowRamDevice = false))
        assertTrue(
            "the weak cap must actually be smaller than the full one",
            AssRenderScale.WEAK_TIER.first < AssRenderScale.FULL_TIER.first &&
                AssRenderScale.WEAK_TIER.second < AssRenderScale.FULL_TIER.second
        )
    }

    @Test
    fun `the viewport helper clamps to the tier without upscaling`() {
        // A 720p stream on a weak box stays 720p (never upscaled for render).
        assertEquals(
            intArrayOf(1280, 720).toList(),
            AssSubtitleSource.viewport(1280, 720, maxWidth = 1280, maxHeight = 720).toList()
        )
        // A 4K stream on a weak box is reduced to the cap, keeping the aspect.
        assertEquals(
            intArrayOf(1280, 720).toList(),
            AssSubtitleSource.viewport(3840, 2160, maxWidth = 1280, maxHeight = 720).toList()
        )
        // And a 1080p stream on an ordinary box is untouched.
        assertEquals(
            intArrayOf(1920, 1080).toList(),
            AssSubtitleSource.viewport(1920, 1080, maxWidth = 1920, maxHeight = 1080).toList()
        )
    }
}
