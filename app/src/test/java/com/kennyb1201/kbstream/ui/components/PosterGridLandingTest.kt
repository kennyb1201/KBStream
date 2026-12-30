package com.kennyb1201.kbstream.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The landing arithmetic for poster grids with captions under the poster.
 *
 * The focused node is the poster card, so the reported rect stops at the poster
 * bottom unless the spec carries the caption block as trailing overhang. These
 * cases pin that a row scrolled to from below lands with the caption fully on
 * screen, and that a tile which fits the viewport keeps both drawn edges inside
 * it.
 */
class PosterGridLandingTest {

    private val inset = 16f
    private val glow = 12f
    private val scale = 1.015f

    private fun spec(trailing: Float, container: Float = 500f) =
        PosterGridLandingSpec(
            insetPx = inset,
            glowPx = glow,
            focusedScale = scale,
            trailingExtraPx = trailing
        )

    @Test
    fun `a row below the viewport clears the caption block as well as the poster`() {
        val posterOnly = PosterGridLandingSpec(
            insetPx = inset,
            glowPx = glow,
            focusedScale = scale
        ).calculateScrollDistance(offset = 420f, size = 186f, containerSize = 500f)
        val withCaptions = spec(trailing = 73f)
            .calculateScrollDistance(offset = 420f, size = 186f, containerSize = 500f)
        assertTrue("captions extend the trailing edge", withCaptions > posterOnly)
        // bottom = 420 + 186 + overhang + 73; lands on container - margin.
        assertEquals(208.4f, withCaptions, 0.1f)
    }

    @Test
    fun `a tile already inside the margins asks for no scroll`() {
        assertEquals(
            0f,
            spec(trailing = 73f).calculateScrollDistance(offset = 50f, size = 186f, containerSize = 500f),
            0f
        )
    }

    @Test
    fun `a tile that fits the viewport keeps both drawn edges inside it`() {
        // 186 poster + 26.8 cue overhang + 20 captions = 232.8 in a 240 viewport:
        // the margins cannot both fit, but the whole tile can.
        val distance = spec(trailing = 20f, container = 240f)
            .calculateScrollDistance(offset = 100f, size = 186f, containerSize = 240f)
        assertEquals(86.6f, distance, 0.1f)
        val top = 100f - (12f + (scale - 1f) * 186f / 2f)
        val bottom = 100f + 186f + (12f + (scale - 1f) * 186f / 2f) + 20f
        assertTrue("top stays inside after scrolling", top - distance >= -0.01f)
        assertTrue("caption bottom stays inside after scrolling", bottom - distance <= 240.01f)
    }

    @Test
    fun `a tile taller than the viewport keeps its trailing caption edge visible`() {
        val distance = spec(trailing = 100f, container = 200f)
            .calculateScrollDistance(offset = 100f, size = 186f, containerSize = 200f)
        val bottom = 100f + 186f + (12f + (scale - 1f) * 186f / 2f) + 100f
        assertEquals(bottom - 200f, distance, 0.01f)
        assertEquals(200f, bottom - distance, 0.01f)
    }

    @Test
    fun `an unmeasured node asks for nothing`() {
        assertEquals(0f, spec(trailing = 73f).calculateScrollDistance(0f, 0f, 500f), 0f)
        assertEquals(0f, spec(trailing = 73f).calculateScrollDistance(0f, 186f, 0f), 0f)
    }
}
