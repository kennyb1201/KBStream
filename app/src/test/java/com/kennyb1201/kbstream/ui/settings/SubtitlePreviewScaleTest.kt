package com.kennyb1201.kbstream.ui.settings

import com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitlePreviewScaleTest {

    private val tvFrame = 200f
    private val phoneFrame = 160f

    @Test
    fun `default preview size is the player's relative frame fraction`() {
        val tv = subtitlePreviewFontSizeSp(
            size = SubtitleOverlayStyle.DEFAULT_SIZE,
            sizeIsDefault = true,
            frameHeightDp = tvFrame,
            screenHeightDp = 540f,
            fontScale = 1f
        )
        assertEquals(tvFrame * SubtitleOverlayStyle.DEFAULT_TEXT_SIZE_FRACTION, tv, 0.001f)
        val phone = subtitlePreviewFontSizeSp(
            size = SubtitleOverlayStyle.DEFAULT_SIZE,
            sizeIsDefault = true,
            frameHeightDp = phoneFrame,
            screenHeightDp = 640f,
            fontScale = 1f
        )
        assertEquals(phoneFrame * SubtitleOverlayStyle.DEFAULT_TEXT_SIZE_FRACTION, phone, 0.001f)
        assertEquals(
            "the relative default is the same fraction on both frames",
            tv / tvFrame,
            phone / phoneFrame,
            0.0001f
        )
    }

    @Test
    fun `explicit preview size scales with the preview frame instead of staying screen sp`() {
        val size = SubtitleOverlayStyle.SIZE_XL
        val explicitSp = SubtitleOverlayStyle.exoTextSp(size)
        val tv = subtitlePreviewFontSizeSp(
            size = size,
            sizeIsDefault = false,
            frameHeightDp = tvFrame,
            screenHeightDp = 540f,
            fontScale = 1f
        )
        val smaller = subtitlePreviewFontSizeSp(
            size = size,
            sizeIsDefault = false,
            frameHeightDp = phoneFrame,
            screenHeightDp = 540f,
            fontScale = 1f
        )
        assertEquals(explicitSp * tvFrame / 540f, tv, 0.001f)
        assertTrue("an explicit choice is not drawn at raw screen sp any more", tv < explicitSp)
        assertTrue("a shorter preview frame draws a proportionally smaller sample", smaller < tv)
        assertEquals(
            "the explicit fraction tracks the player surface",
            explicitSp / 540f,
            tv / tvFrame,
            0.0001f
        )
        val steps = listOf(
            SubtitleOverlayStyle.SIZE_SMALL,
            SubtitleOverlayStyle.SIZE_NEUTRAL,
            SubtitleOverlayStyle.SIZE_LARGE,
            SubtitleOverlayStyle.SIZE_XL
        ).map { sizeIndex ->
            subtitlePreviewFontSizeSp(
                size = sizeIndex,
                sizeIsDefault = false,
                frameHeightDp = tvFrame,
                screenHeightDp = 540f,
                fontScale = 1f
            )
        }
        assertEquals("explicit steps stay ordered", steps.sorted(), steps)
    }

    @Test
    fun `unmeasured frames and zero font scale fall back to the shared explicit steps`() {
        assertEquals(
            SubtitleOverlayStyle.exoTextSp(SubtitleOverlayStyle.SIZE_LARGE),
            subtitlePreviewFontSizeSp(
                size = SubtitleOverlayStyle.SIZE_LARGE,
                sizeIsDefault = false,
                frameHeightDp = 0f,
                screenHeightDp = 0f,
                fontScale = 1f
            ),
            0.001f
        )
        assertEquals(
            SubtitleOverlayStyle.exoTextSp(SubtitleOverlayStyle.SIZE_NEUTRAL),
            subtitlePreviewFontSizeSp(
                size = SubtitleOverlayStyle.SIZE_NEUTRAL,
                sizeIsDefault = true,
                frameHeightDp = tvFrame,
                screenHeightDp = 540f,
                fontScale = 0f
            ),
            0.001f
        )
    }
}
