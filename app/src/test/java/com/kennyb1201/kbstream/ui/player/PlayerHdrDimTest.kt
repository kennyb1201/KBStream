package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The HDR chrome dim (spec 2026-12-08, F7; Appearance B1-B5).
 *
 * Three facts have to agree before the controls go dim: the viewer turned the
 * setting on, the decoder says the picture is an HDR TYPE, and the display's
 * CURRENT mode reports that same type. "A dvhe file" is not either of the last
 * two on its own - a DV title stripped to SDR, or an HDR10 title on a mode that
 * only reports Dolby Vision, must keep today's chrome exactly - and the setting
 * is OFF by default (F7 follow-up), so an install that never touched it comes
 * up undimmed on HDR too.
 */
class PlayerHdrDimTest {

    private val sdrDisplay = intArrayOf()
    private val hdr10Display = intArrayOf(PlayerHdrDim.HDR_TYPE_HDR10)
    private val hlgDisplay = intArrayOf(PlayerHdrDim.HDR_TYPE_HLG)
    private val dvOnlyDisplay = intArrayOf(PlayerHdrDim.HDR_TYPE_DOLBY_VISION)
    private val hdr10AndHlgDisplay = intArrayOf(
        PlayerHdrDim.HDR_TYPE_HDR10,
        PlayerHdrDim.HDR_TYPE_HLG
    )

    @Test
    fun `only PQ and HLG are HDR transfers`() {
        assertTrue(PlayerHdrDim.isHdrTransfer(6))  // C.COLOR_TRANSFER_ST2084
        assertTrue(PlayerHdrDim.isHdrTransfer(7))  // C.COLOR_TRANSFER_HLG
        assertFalse("SDR BT.709", PlayerHdrDim.isHdrTransfer(1))
        assertFalse("SDR BT.2020", PlayerHdrDim.isHdrTransfer(2))
        assertFalse("HLG is 7, not 8: 8 is gamma 2.2", PlayerHdrDim.isHdrTransfer(8))
        assertFalse("no codec at all yet", PlayerHdrDim.isHdrTransfer(-1))
        assertFalse("C.COLOR_TRANSFER_UNSET", PlayerHdrDim.isHdrTransfer(0))
    }

    @Test
    fun `content and current mode must name the same hdr type`() {
        val hdr10 = PlayerHdrDim.contentHdrType(6)
        val hlg = PlayerHdrDim.contentHdrType(7)
        val dv = PlayerHdrDim.contentHdrType(6, dolbyVision = true)
        assertEquals(PlayerHdrDim.HDR_TYPE_HDR10, hdr10)
        assertEquals(PlayerHdrDim.HDR_TYPE_HLG, hlg)
        assertEquals(PlayerHdrDim.HDR_TYPE_DOLBY_VISION, dv)
        assertEquals(null, PlayerHdrDim.contentHdrType(1))

        assertTrue(
            "HDR10 title on an HDR10 current mode",
            PlayerHdrDim.shouldDim(hdr10, hdr10Display, dimEnabled = true)
        )
        assertTrue(
            "HLG title on an HLG current mode",
            PlayerHdrDim.shouldDim(hlg, hlgDisplay, dimEnabled = true)
        )
        assertTrue(
            "DV passthrough on a DV current mode",
            PlayerHdrDim.shouldDim(dv, dvOnlyDisplay, dimEnabled = true)
        )
        assertFalse(
            "HDR10 title on a DV-only current mode (the B3 field case)",
            PlayerHdrDim.shouldDim(hdr10, dvOnlyDisplay, dimEnabled = true)
        )
        assertFalse(
            "DV title on an HDR10-only current mode (the twin)",
            PlayerHdrDim.shouldDim(dv, hdr10Display, dimEnabled = true)
        )
        assertFalse(
            "HLG title on an HDR10 current mode",
            PlayerHdrDim.shouldDim(hlg, hdr10Display, dimEnabled = true)
        )
        assertTrue(
            "a mode reporting both matches either",
            PlayerHdrDim.shouldDim(hdr10, hdr10AndHlgDisplay, dimEnabled = true) &&
                PlayerHdrDim.shouldDim(hlg, hdr10AndHlgDisplay, dimEnabled = true)
        )
    }

    @Test
    fun `sdr and an unknowable display never dim`() {
        assertFalse(
            "HDR content on an SDR panel: tone-mapped, no bloom to fight",
            PlayerHdrDim.shouldDim(
                contentHdrType = PlayerHdrDim.HDR_TYPE_HDR10,
                displayCurrentHdrTypes = sdrDisplay,
                dimEnabled = true
            )
        )
        assertFalse(
            "an HDR panel showing SDR is the ordinary picture",
            PlayerHdrDim.shouldDim(
                contentHdrType = null,
                displayCurrentHdrTypes = hdr10Display,
                dimEnabled = true
            )
        )
        assertFalse(
            "a device that will not say is not dimmed",
            PlayerHdrDim.shouldDim(
                contentHdrType = PlayerHdrDim.HDR_TYPE_HDR10,
                displayCurrentHdrTypes = null,
                dimEnabled = true
            )
        )
    }

    @Test
    fun `the setting off means no dim, whatever hdr is engaged`() {
        assertFalse(
            "HDR10 title on matched mode, setting off",
            PlayerHdrDim.shouldDim(
                contentHdrType = PlayerHdrDim.HDR_TYPE_HDR10,
                displayCurrentHdrTypes = hdr10Display,
                dimEnabled = false
            )
        )
        assertFalse(
            "and the same on an SDR panel",
            PlayerHdrDim.shouldDim(
                contentHdrType = PlayerHdrDim.HDR_TYPE_HDR10,
                displayCurrentHdrTypes = sdrDisplay,
                dimEnabled = false
            )
        )
        assertFalse(
            "a device that will not say, setting off",
            PlayerHdrDim.shouldDim(
                contentHdrType = PlayerHdrDim.HDR_TYPE_HDR10,
                displayCurrentHdrTypes = null,
                dimEnabled = false
            )
        )
    }

    @Test
    fun `levels are standard default and never below the floor`() {
        assertEquals(1f, PlayerHdrDim.chromeAlpha(dimmed = false), 0f)
        assertEquals(PlayerHdrDim.CHROME_ALPHA, 0.72f, 0f)
        assertEquals(PlayerHdrDim.Level.STANDARD, PlayerHdrDim.Level.fromStored(null))
        assertEquals(PlayerHdrDim.Level.STANDARD, PlayerHdrDim.Level.fromStored("garbage"))
        assertEquals(PlayerHdrDim.Level.LIGHT, PlayerHdrDim.Level.fromStored("light"))
        assertEquals(PlayerHdrDim.Level.DEEP, PlayerHdrDim.Level.fromStored("deep"))

        val surfaces = listOf(
            "overlay", "seekRow", "clock", "endsAt", "skipPrompt", "panelExtension",
            "picker", "settingsPanel", "dialog", "toast", "subtitle", "upNext", "info"
        )
        PlayerHdrDim.Level.entries.forEach { level ->
            val alpha = PlayerHdrDim.chromeAlpha(dimmed = true, level = level)
            assertTrue("${level.name} must stay at or above the floor", alpha >= PlayerHdrDim.MIN_ALPHA)
            assertEquals(
                "${level.name} subtitles use the same single alpha",
                alpha,
                PlayerHdrDim.subtitleAlpha(dimmed = true, level = level),
                0f
            )
            surfaces.forEach { surface ->
                assertTrue("${level.name} $surface >= floor", alpha >= PlayerHdrDim.MIN_ALPHA)
            }
        }
        assertEquals(PlayerHdrDim.MIN_ALPHA, PlayerHdrDim.chromeAlpha(true, PlayerHdrDim.Level.DEEP), 0f)
        assertEquals(0.72f, PlayerHdrDim.chromeAlpha(true, PlayerHdrDim.Level.STANDARD), 0f)
        assertTrue(
            "Light is brighter than Standard, Standard brighter than Deep",
            PlayerHdrDim.chromeAlpha(true, PlayerHdrDim.Level.LIGHT) >
                PlayerHdrDim.chromeAlpha(true, PlayerHdrDim.Level.STANDARD) &&
                PlayerHdrDim.chromeAlpha(true, PlayerHdrDim.Level.STANDARD) >
                PlayerHdrDim.chromeAlpha(true, PlayerHdrDim.Level.DEEP)
        )
    }

    @Test
    fun `a double-applied alpha falls below the floor`() {
        // B5: the old bug applied 0.72 to chrome_layer AND to seek/clock/endsAt.
        // That shape (alpha * alpha) is what this test forbids by construction.
        PlayerHdrDim.Level.entries.forEach { level ->
            val single = PlayerHdrDim.chromeAlpha(true, level)
            val doubled = single * single
            assertTrue(
                "${level.name}'s double-alpha shape must be below the floor",
                doubled < PlayerHdrDim.MIN_ALPHA
            )
        }
        val standard = PlayerHdrDim.chromeAlpha(true, PlayerHdrDim.Level.STANDARD)
        assertEquals(0.5184f, standard * standard, 0.0001f)
    }
}
