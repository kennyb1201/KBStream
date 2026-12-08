package com.kennyb1201.kbstream.ui.player

/**
 * Keeping the chrome out of HDR's way (spec 2026-12-08, F7).
 *
 * On an OLED in HDR or Dolby Vision the panel tone-maps the picture and bloom
 * follows bright areas. A full-white control bar sitting on top of that fights
 * both: the controls look harsh and the glow around them shifts the picture the
 * viewer is judging. Dimming the chrome while HDR is actually ENGAGED keeps the
 * picture the point of the screen.
 *
 * Two conditions, and both are needed:
 *
 *  - the CONTENT is HDR (the decoder's own color transfer, not a filename or a
 *    codec string: a dvhe label on an SDR fallback must not dim anything);
 *  - the DISPLAY is in HDR (its `hdrCapabilities` name at least one type). That
 *    is what "engaged" means here: an SDR TV showing tonemapped HDR has no
 *    bloom to fight, and `hdrCapabilities` is empty exactly then.
 *
 * The level is fixed - no setting (the spec's non-goal) - and deliberately not
 * too dim: [CHROME_ALPHA] is above [MIN_ALPHA], the floor the focus ring needs
 * to stay visible on a dark TV at ten feet. Dimmed is not invisible.
 *
 * Pure so the decision is testable without a display; the activities supply the
 * transfer from the decoder and the types from `Display.hdrCapabilities`.
 */
internal object PlayerHdrDim {

    /**
     * Media3's transfer values, duplicated as plain ints so this file stays
     * Android-free: [androidx.media3.common.C.COLOR_TRANSFER_ST2084] (PQ) and
     * [androidx.media3.common.C.COLOR_TRANSFER_HLG].
     */
    private const val TRANSFER_ST2084 = 6
    private const val TRANSFER_HLG = 7

    /** Chrome opacity while HDR is engaged. */
    const val CHROME_ALPHA = 0.72f

    /**
     * The floor a dimmed chrome may never go below. Pinned by a test: below
     * roughly two-thirds, the focused control stops reading against a dark HDR
     * scene, and an invisible focus ring is worse than a bright one.
     */
    const val MIN_ALPHA = 0.66f

    /** Whether a decoder-reported color transfer is an HDR one (PQ or HLG). */
    fun isHdrTransfer(colorTransfer: Int): Boolean =
        colorTransfer == TRANSFER_ST2084 || colorTransfer == TRANSFER_HLG

    /**
     * Whether the chrome should be dimmed: HDR content on a display that
     * reports HDR support. An empty or missing type list is an SDR display (or
     * a device that will not say), and neither dims.
     */
    fun shouldDim(contentHdr: Boolean, displayHdrTypes: IntArray?): Boolean =
        contentHdr && displayHdrTypes != null && displayHdrTypes.isNotEmpty()

    /** The alpha to apply: [CHROME_ALPHA] dimmed, fully opaque otherwise. */
    fun chromeAlpha(dimmed: Boolean): Float = if (dimmed) CHROME_ALPHA else 1f
}
