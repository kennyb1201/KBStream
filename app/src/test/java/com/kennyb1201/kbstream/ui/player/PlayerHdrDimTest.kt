package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The HDR chrome dim (spec 2026-12-08, F7).
 *
 * Three facts have to agree before the controls go dim: the viewer turned the
 * setting on, the decoder says the picture is HDR, and the display says it can
 * show HDR. "A dvhe file" is not either of the last two on its own - a DV title
 * stripped to SDR, or an SDR panel tone-mapping an HDR stream, must keep today's
 * chrome exactly - and the setting is OFF by default (F7 follow-up), so an
 * install that never touched it comes up undimmed on HDR too.
 */
class PlayerHdrDimTest {

    private val sdrDisplay = intArrayOf()
    private val hdrDisplay = intArrayOf(2, 3) // HDR10 + HLG, as Android reports them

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
    fun `hdr content on an hdr display is the only dimming case`() {
        assertTrue(
            PlayerHdrDim.shouldDim(
                contentHdr = true,
                displayHdrTypes = hdrDisplay,
                dimEnabled = true
            )
        )
        assertFalse(
            "HDR content on an SDR panel: tone-mapped, no bloom to fight",
            PlayerHdrDim.shouldDim(
                contentHdr = true,
                displayHdrTypes = sdrDisplay,
                dimEnabled = true
            )
        )
        assertFalse(
            "an HDR panel showing SDR is the ordinary picture",
            PlayerHdrDim.shouldDim(
                contentHdr = false,
                displayHdrTypes = hdrDisplay,
                dimEnabled = true
            )
        )
        assertFalse(
            "a device that will not say is not dimmed",
            PlayerHdrDim.shouldDim(contentHdr = true, displayHdrTypes = null, dimEnabled = true)
        )
    }

    @Test
    fun `the setting off means no dim, whatever hdr is engaged`() {
        // The whole point of the follow-up: OFF is the identity. Every state
        // that would dim with the setting on must draw the chrome at full
        // brightness with it off.
        assertFalse(
            "HDR content on an HDR display, setting off",
            PlayerHdrDim.shouldDim(
                contentHdr = true,
                displayHdrTypes = hdrDisplay,
                dimEnabled = false
            )
        )
        assertFalse(
            "and the same on an SDR panel",
            PlayerHdrDim.shouldDim(
                contentHdr = true,
                displayHdrTypes = sdrDisplay,
                dimEnabled = false
            )
        )
        assertFalse(
            "a device that will not say, setting off",
            PlayerHdrDim.shouldDim(contentHdr = true, displayHdrTypes = null, dimEnabled = false)
        )
    }

    @Test
    fun `the level is fixed, dimmer but still readable`() {
        assertEquals(1f, PlayerHdrDim.chromeAlpha(dimmed = false), 0f)
        val dim = PlayerHdrDim.chromeAlpha(dimmed = true)
        assertEquals(PlayerHdrDim.CHROME_ALPHA, dim, 0f)
        assertTrue("dimmed is not invisible", dim >= PlayerHdrDim.MIN_ALPHA)
        assertTrue("and it is visibly dimmer", dim < 0.85f)
    }
}
