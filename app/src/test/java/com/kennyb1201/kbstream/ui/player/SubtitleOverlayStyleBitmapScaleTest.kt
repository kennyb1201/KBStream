package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bitmap path's size rule (spec 2026-11-30, F1): one authored bitmap line
 * renders at the height of one TEXT line for the same size setting, computed in
 * the fraction space the painter draws in.
 *
 * The bug this replaces: the old rule estimated a line count with
 * `round(bitmapHeight / (frame * 0.045))`, so a 72px bitmap on a 1080 frame read
 * as one line and rendered 28px while a 74px one read as two and rendered 56px -
 * "bitmap subtitles change size scene by scene". It also read the live VIDEO
 * height, so an adaptive rendition switch resized identical subtitles.
 *
 * The assertions that matter here are the RENDERED heights: `authored px *
 * scale`, which is what `cue.bitmapHeight * viewHeight * scale` works out to
 * when the bitmap was authored on a plane as tall as the view.
 */
class SubtitleOverlayStyleBitmapScaleTest {

    private fun scale(
        sizeIndex: Int,
        viewHeightPx: Int = 1080,
        scaledDensity: Float = 2f
    ): Float = SubtitleOverlayStyle.bitmapScaleForSize(
        sizeIndex = sizeIndex,
        viewHeightPx = viewHeightPx,
        scaledDensity = scaledDensity
    )

    @Test
    fun `the three size steps are the pinned fractions of a 1080 view`() {
        // 22 / 1080 / 0.045, 28 / 1080 / 0.045, 36 / 1080 / 0.045.
        assertEquals(0.453f, scale(SubtitleOverlayStyle.SIZE_SMALL), 0.001f)
        assertEquals(0.576f, scale(SubtitleOverlayStyle.SIZE_NEUTRAL), 0.001f)
        assertEquals(0.741f, scale(SubtitleOverlayStyle.SIZE_LARGE), 0.001f)
    }

    @Test
    fun `the 72px and 74px events render within 5 percent, not 2x apart`() {
        // The old cliff: 72px -> one line -> 28px rendered, 74px -> two lines ->
        // 56px rendered. Both are now proportional to their authored height.
        val normal = scale(SubtitleOverlayStyle.SIZE_NEUTRAL)
        val at72 = 72f * normal
        val at74 = 74f * normal

        assertEquals(41.5f, at72, 0.2f)
        assertEquals(42.6f, at74, 0.2f)
        assertTrue(
            "a 2px difference in authored height must be about 3%, not a doubling " +
                "(rendered $at72 vs $at74)",
            kotlin.math.abs(at74 - at72) / at72 < 0.05f
        )
    }

    @Test
    fun `one authored line renders at one text line and two lines at two`() {
        val normal = scale(SubtitleOverlayStyle.SIZE_NEUTRAL)
        val target = 28f

        // 0.045 of 1080 = 48.6px is the line fraction, so a 48px block is one line.
        assertEquals(target, 48f * normal, 0.6f)
        // ...and a 96px block is two, rendered as two text lines rather than one.
        assertEquals(2 * target, 96f * normal, 1.2f)
    }

    @Test
    fun `a bitmap authored on a smaller plane renders at text parity`() {
        // A 720p-plane PGS in a 1080p file: the painter draws the cue at
        // viewHeight * (32 / 720), so the 32px bitmap arrives 1.5x as tall and
        // must still land on the text target, not on the old 42px.
        val planeToView = 1080f / 720f
        val rendered = 32f * planeToView * scale(SubtitleOverlayStyle.SIZE_NEUTRAL)
        assertEquals(27.7f, rendered, 0.3f)
    }

    @Test
    fun `a two-line bitmap authored on a 2160 plane is no longer halved`() {
        // The old rule's 145.8px cliff sat right here: 194px on a 2160 plane is
        // 0.09 of the plane - two lines - and renders two text lines.
        val planeToView = 1080f / 2160f
        val rendered = 194f * planeToView * scale(SubtitleOverlayStyle.SIZE_NEUTRAL)
        assertEquals(55.9f, rendered, 0.5f)
    }

    @Test
    fun `a tall block renders proportionally instead of being capped at three lines`() {
        // 200px on a 1080 view at Normal: 200 * 0.576 = 115px, and a 4-line
        // authored block is simply four lines tall.
        assertEquals(115f, 200f * scale(SubtitleOverlayStyle.SIZE_NEUTRAL), 0.5f)
    }

    @Test
    fun `the floor still catches a view tall enough to make a line vanish`() {
        // 22 / 4000 / 0.045 = 0.12, floored.
        assertEquals(
            SubtitleOverlayStyle.BITMAP_SCALE_MIN,
            scale(SubtitleOverlayStyle.SIZE_SMALL, viewHeightPx = 4000),
            0.0001f
        )
        listOf(720, 1080, 1440, 2160).forEach { height ->
            assertTrue(
                "a $height view must never be scaled below the floor",
                scale(SubtitleOverlayStyle.SIZE_SMALL, viewHeightPx = height) >=
                    SubtitleOverlayStyle.BITMAP_SCALE_MIN
            )
        }
    }

    @Test
    fun `the scale only ever shrinks the authored picture`() {
        listOf(
            SubtitleOverlayStyle.SIZE_SMALL,
            SubtitleOverlayStyle.SIZE_NEUTRAL,
            SubtitleOverlayStyle.SIZE_LARGE
        ).forEach { index ->
            assertTrue(
                "size index $index must not upscale an authored bitmap",
                scale(index) <= 1f
            )
        }
    }

    @Test
    fun `a bigger size setting always means a bigger scale`() {
        val small = scale(SubtitleOverlayStyle.SIZE_SMALL)
        val normal = scale(SubtitleOverlayStyle.SIZE_NEUTRAL)
        val large = scale(SubtitleOverlayStyle.SIZE_LARGE)
        assertTrue("small < normal < large: $small / $normal / $large", small < normal && normal < large)
    }

    @Test
    fun `an out-of-range size index is neutral, matching exoTextSp`() {
        assertEquals(scale(SubtitleOverlayStyle.SIZE_NEUTRAL), scale(9), 0.0001f)
        assertEquals(0.576f, scale(9), 0.001f)
    }

    @Test
    fun `unknown inputs answer the authored size instead of a guess`() {
        assertEquals(1f, scale(SubtitleOverlayStyle.SIZE_LARGE, viewHeightPx = 0), 0.0001f)
        assertEquals(1f, scale(SubtitleOverlayStyle.SIZE_LARGE, viewHeightPx = -1), 0.0001f)
        assertEquals(
            1f,
            scale(SubtitleOverlayStyle.SIZE_LARGE, scaledDensity = 0f),
            0.0001f
        )
    }

    @Test
    fun `the rule takes no bitmap height and no video height`() {
        // A signature-level guarantee of the two fixes: no authored height can
        // step the scale, and no rendition switch can move it, because neither
        // is an argument any more.
        val rules = SubtitleOverlayStyle::class.java.declaredMethods
            .filter { it.name == "bitmapScaleForSize" }
        assertEquals("one overload, not the old four-argument one", 1, rules.size)
        assertEquals(
            "size index, view height, density - in that order",
            listOf(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Float::class.javaPrimitiveType),
            rules[0].parameterTypes.toList()
        )
    }

    @Test
    fun `the ass overlay's own scale is untouched`() {
        assertEquals(0.85f, SubtitleOverlayStyle.scaleForSize(SubtitleOverlayStyle.SIZE_SMALL), 0f)
        assertEquals(1f, SubtitleOverlayStyle.scaleForSize(SubtitleOverlayStyle.SIZE_NEUTRAL), 0f)
        assertEquals(1.2f, SubtitleOverlayStyle.scaleForSize(SubtitleOverlayStyle.SIZE_LARGE), 0f)
    }
}
