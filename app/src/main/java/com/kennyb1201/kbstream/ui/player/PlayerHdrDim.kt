package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.R

/**
 * Keeping the chrome out of HDR's way (spec 2026-12-08, F7; Appearance B1-B5).
 *
 * On an OLED in HDR or Dolby Vision the panel tone-maps the picture and bloom
 * follows bright areas. A full-white control bar sitting on top of that fights
 * both: the controls look harsh and the glow around them shifts the picture the
 * viewer is judging. Dimming the chrome while HDR is actually ENGAGED keeps the
 * picture the point of the screen.
 *
 * Two conditions, and both are needed:
 *
 *  - the CONTENT is an HDR type (the decoder's own color transfer, not a
 *    filename or a codec string: a dvhe label on an SDR fallback must not dim
 *    anything);
 *  - the DISPLAY'S CURRENT MODE reports that same HDR type. A display that
 *    merely supports HDR somewhere in its capability list is not the same as
 *    the mode it is in now: an HDR10 title on a mode that only reports Dolby
 *    Vision is not matched, and an SDR display never dims.
 *
 * The level is chosen by the viewer (Appearance B4): Light, Standard (today's
 * 0.72 single alpha), or Deep. Every level is clamped to [MIN_ALPHA], the floor
 * the focus ring needs to stay visible on a dark TV at ten feet. Dimmed is not
 * invisible.
 *
 * Whether it happens at ALL is the viewer's setting: OFF by default. [shouldDim]
 * takes that switch as [dimEnabled], so OFF is the identity - the chrome draws
 * exactly as it does on SDR - and no engine can reach the dim around it.
 *
 * Pure so the decision is testable without a display; the activities supply the
 * content type from the decoder, the current mode's types from the display, and
 * the switch/level from
 * [com.kennyb1201.kbstream.data.settings.AppPreferences.getHdrChromeDim] and
 * [com.kennyb1201.kbstream.data.settings.AppPreferences.getHdrChromeDimLevel].
 */
internal object PlayerHdrDim {

    /**
     * Media3's transfer values, duplicated as plain ints so this file stays
     * Android-free: [androidx.media3.common.C.COLOR_TRANSFER_ST2084] (PQ) and
     * [androidx.media3.common.C.COLOR_TRANSFER_HLG].
     */
    private const val TRANSFER_ST2084 = 6
    private const val TRANSFER_HLG = 7

    /** `Display.HdrCapabilities` type ids, duplicated for the same reason. */
    const val HDR_TYPE_DOLBY_VISION = 1
    const val HDR_TYPE_HDR10 = 2
    const val HDR_TYPE_HLG = 3

    /** Chrome opacity at Standard while HDR is engaged (today's 0.72). */
    const val CHROME_ALPHA = 0.72f

    /** Text-subtitle opacity while HDR is engaged (kept as the Standard alias). */
    const val SUBTITLE_ALPHA = CHROME_ALPHA

    /** Light level: dimmer than full, brighter than Standard (square < floor). */
    const val LIGHT_ALPHA = 0.80f

    /**
     * The floor a dimmed chrome may never go below. Pinned by a test: below
     * roughly two-thirds, the focused control stops reading against a dark HDR
     * scene, and an invisible focus ring is worse than a bright one.
     */
    const val MIN_ALPHA = 0.66f

    /** Deep level: bounded by the legibility floor. */
    const val DEEP_ALPHA = MIN_ALPHA

    /**
     * The three dim levels. [stored] is the synced pref value; [alpha] is the
     * ONE opacity applied to every chrome surface (never multiplied twice).
     */
    enum class Level(val stored: String, val alpha: Float) {
        LIGHT("light", LIGHT_ALPHA),
        STANDARD("standard", CHROME_ALPHA),
        DEEP("deep", DEEP_ALPHA);

        /** Batch H4: the localized display name; [stored] stays the pref key. */
        val labelRes: Int
            get() = when (this) {
                LIGHT -> R.string.settings_hdr_dim_level_light
                STANDARD -> R.string.settings_hdr_dim_level_standard
                DEEP -> R.string.settings_hdr_dim_level_deep
            }

        companion object {
            /** A missing, corrupt, or unknown stored value falls back to Standard. */
            fun fromStored(raw: String?): Level =
                entries.firstOrNull { it.stored == raw?.trim()?.lowercase() } ?: STANDARD
        }
    }

    /** Whether a decoder-reported color transfer is an HDR one (PQ or HLG). */
    fun isHdrTransfer(colorTransfer: Int): Boolean =
        colorTransfer == TRANSFER_ST2084 || colorTransfer == TRANSFER_HLG

    /**
     * The HDR type of the decoded content, or null for SDR/unknown. PQ is
     * HDR10; HLG is HLG; a session that actually passes Dolby Vision through to
     * the sink is Dolby Vision. A DV file stripped to its HDR10 base reports its
     * decoded PQ transfer and is therefore HDR10, not DV.
     */
    fun contentHdrType(colorTransfer: Int, dolbyVision: Boolean = false): Int? = when {
        dolbyVision -> HDR_TYPE_DOLBY_VISION
        colorTransfer == TRANSFER_ST2084 -> HDR_TYPE_HDR10
        colorTransfer == TRANSFER_HLG -> HDR_TYPE_HLG
        else -> null
    }

    /** mpv's gamma-string form of [contentHdrType] (it converts DV to HDR10). */
    fun contentHdrTypeFromGamma(gamma: String?): Int? =
        when (gamma?.trim()?.lowercase()) {
            "pq" -> HDR_TYPE_HDR10
            "hlg" -> HDR_TYPE_HLG
            else -> null
        }

    /**
     * Whether the chrome should be dimmed: the viewer's switch is on, the
     * content's HDR type matches an HDR type of the display's CURRENT mode,
     * and the mode reports at least one type. An empty or missing list is an
     * SDR display (or a device that will not say), and neither dims.
     * [dimEnabled] is first because it is the last word: with the setting off,
     * no HDR state can put a dim on the controls.
     */
    fun shouldDim(
        contentHdrType: Int?,
        displayCurrentHdrTypes: IntArray?,
        dimEnabled: Boolean
    ): Boolean = dimEnabled &&
        contentHdrType != null &&
        displayCurrentHdrTypes != null &&
        displayCurrentHdrTypes.contains(contentHdrType)

    /** The ONE alpha to apply: the level's alpha dimmed, clamped to the floor. */
    fun chromeAlpha(dimmed: Boolean, level: Level = Level.STANDARD): Float =
        if (dimmed) level.alpha.coerceIn(MIN_ALPHA, 1f) else 1f

    /** Subtitles use the same single alpha (Appearance B1/B2), never a second multiply. */
    fun subtitleAlpha(dimmed: Boolean, level: Level = Level.STANDARD): Float =
        chromeAlpha(dimmed, level)

    /** Applies [chromeAlpha] once to an ARGB text colour. */
    fun dimSubtitleColor(
        color: Int,
        dimmed: Boolean,
        level: Level = Level.STANDARD
    ): Int {
        if (!dimmed) return color
        val base = (color ushr 24) and 0xFF
        val alpha = (base * chromeAlpha(true, level)).toInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (alpha shl 24)
    }
}
