package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The retention half of F1 (spec 2026-11-30, F1.3): the handler re-applies the
 * SAME scale when the viewer changes the size mid-cue - `refreshStyle` runs
 * without a cue group in hand - and it no longer retains any height to do it.
 *
 * The handler itself needs a player and a surface, so what is pinned here is the
 * state it delegates to: a shown flag (nothing else survives a cue group), the
 * scale recomputed from the view's own height, and that clearing drops it so a
 * text line (or a track switch) never inherits the picture's geometry.
 */
class BitmapCueGeometryTest {

    private val small = SubtitleOverlayStyle.SIZE_SMALL
    private val large = SubtitleOverlayStyle.SIZE_LARGE
    private val neutral = SubtitleOverlayStyle.SIZE_NEUTRAL

    @Test
    fun `a size change mid-cue re-applies the same scale rule`() {
        val geometry = BitmapCueGeometry()
        geometry.markBitmapShown()

        // What showBitmapCues applies...
        val atDraw = geometry.scaleFor(neutral, scaledDensity = 2f, viewHeightPx = 1080)
        // ...and what refreshStyle applies with no cue group in hand - the same
        // inputs, so the same number, with no height carried between the two.
        val afterRepaint = geometry.scaleFor(neutral, scaledDensity = 2f, viewHeightPx = 1080)

        assertEquals(0.576f, atDraw, 0.001f)
        assertEquals(atDraw, afterRepaint, 0f)
    }

    @Test
    fun `the size setting moves the retained bitmaps scale`() {
        val geometry = BitmapCueGeometry()
        geometry.markBitmapShown()

        assertEquals(0.453f, geometry.scaleFor(small, 2f, 1080), 0.001f)
        assertEquals(0.741f, geometry.scaleFor(large, 2f, 1080), 0.001f)
    }

    @Test
    fun `clearing drops the retained scale`() {
        val geometry = BitmapCueGeometry()
        geometry.markBitmapShown()
        assertTrue(geometry.shown)

        geometry.clear()

        assertFalse(geometry.shown)
        assertEquals(
            "with no bitmap on screen the view keeps the authored size",
            1f,
            geometry.scaleFor(large, scaledDensity = 2f, viewHeightPx = 1080),
            0f
        )
    }

    @Test
    fun `nothing is scaled before a bitmap has been drawn`() {
        val geometry = BitmapCueGeometry()
        assertEquals(1f, geometry.scaleFor(large, 2f, 1080), 0f)
    }

    @Test
    fun `an unmeasured view leaves the authored size`() {
        val geometry = BitmapCueGeometry()
        geometry.markBitmapShown()
        assertEquals(
            "the surface has not been measured, so there is nothing to size against",
            1f,
            geometry.scaleFor(large, 2f, 0),
            0f
        )
    }

    @Test
    fun `no authored or frame height survives a cue group`() {
        val names = BitmapCueGeometry::class.java.declaredMethods.map { it.name }
        assertFalse("remember(heights) must be gone: the scale needs neither", "remember" in names)
        assertTrue("the shown flag is what replaces it", "markBitmapShown" in names)
        assertEquals(
            "and scaleFor is fed the view's height and default-size flag, not a retained height",
            listOf(
                Int::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType
            ),
            BitmapCueGeometry::class.java.declaredMethods
                .first { it.name == "scaleFor" }
                .parameterTypes
                .toList()
        )
    }
}
