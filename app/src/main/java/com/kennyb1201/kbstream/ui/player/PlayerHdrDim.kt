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
 * The level is fixed and deliberately not too dim: [CHROME_ALPHA] is above
 * [MIN_ALPHA], the floor the focus ring needs to stay visible on a dark TV at
 * ten feet. Dimmed is not invisible.
 *
 * Whether it happens at ALL is now the viewer's setting (spec 2026-12-08, F7
 * follow-up, "Make it a setting, off by default"): F7 shipped the dim always
 * on, and the field said "i dont think i like the player overlay getting
 * dimmed". [shouldDim] takes that switch as [dimEnabled], so OFF is the
 * identity - the chrome draws exactly as it does on SDR - and no engine can
 * reach the dim around it.
 *
 * Pure so the decision is testable without a display; the activities supply the
 * transfer from the decoder, the types from `Display.hdrCapabilities`, and the
 * switch from [com.kennyb1201.kbstream.data.settings.AppPreferences.getHdrChromeDim].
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

    /** Text-subtitle opacity while HDR is engaged (Batch I2). */
    const val SUBTITLE_ALPHA = 0.82f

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
     * Whether the chrome should be dimmed: the viewer's switch is on, the
     * content is HDR, and the display reports HDR support. An empty or missing
     * type list is an SDR display (or a device that will not say), and neither
     * dims. [dimEnabled] comes first because it is the last word: with the
     * setting off, no HDR state can put a dim on the controls.
     */
    fun shouldDim(
        contentHdr: Boolean,
        displayHdrTypes: IntArray?,
        dimEnabled: Boolean
    ): Boolean = dimEnabled && contentHdr && displayHdrTypes != null && displayHdrTypes.isNotEmpty()

    /** The alpha to apply: [CHROME_ALPHA] dimmed, fully opaque otherwise. */
    fun chromeAlpha(dimmed: Boolean): Float = if (dimmed) CHROME_ALPHA else 1f

    /**
     * Text subtitles follow the same HDR overlay dimming switch (Batch I2):
     * a white caption at full brightness blooms as hard as a white control bar.
     * Off remains the identity, so SDR and an untouched setting are unchanged.
     */
    fun subtitleAlpha(dimmed: Boolean): Float = if (dimmed) SUBTITLE_ALPHA else 1f

    /** Applies [subtitleAlpha] to an ARGB text colour. */
    fun dimSubtitleColor(color: Int, dimmed: Boolean): Int {
        if (!dimmed) return color
        val base = (color ushr 24) and 0xFF
        val alpha = (base * SUBTITLE_ALPHA).toInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (alpha shl 24)
    }
}
