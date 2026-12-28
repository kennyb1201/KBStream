package com.kennyb1201.kbstream.ui.player

import android.content.Context
import com.kennyb1201.kbstream.data.settings.AppPreferences

/**
 * One immutable read of the viewer's subtitle style (Batch I1/I2/I7).
 *
 * Both renderers read this snapshot instead of asking AppPreferences on every
 * cue or ASS frame. A style control invalidates it explicitly, so the cue path
 * and the ASS tick never touch SharedPreferences.
 */
internal data class SubtitleStyleSnapshot(
    val size: Int = SubtitleOverlayStyle.SIZE_NEUTRAL,
    val background: Int = 0,
    val position: Int = SubtitleOverlayStyle.POSITION_LOW,
    val color: Int = SubtitleOverlayStyle.COLOR_WHITE,
    val edge: Int = SubtitleOverlayStyle.EDGE_SHADOW,
    val opacity: Int = 100,
    val typeface: Int = 0
) {
    fun sameRenderStyle(other: SubtitleStyleSnapshot): Boolean =
        size == other.size && background == other.background &&
            position == other.position && color == other.color &&
            edge == other.edge && opacity == other.opacity &&
            typeface == other.typeface
}

internal fun readSubtitleStyleSnapshot(context: Context): SubtitleStyleSnapshot =
    SubtitleStyleSnapshot(
        size = AppPreferences.getDefaultSubtitleSize(context),
        background = AppPreferences.getDefaultSubtitleBackground(context),
        position = AppPreferences.getDefaultSubtitlePosition(context),
        color = AppPreferences.getDefaultSubtitleColor(context),
        edge = AppPreferences.getDefaultSubtitleEdge(context),
        opacity = AppPreferences.getDefaultSubtitleOpacity(context),
        typeface = AppPreferences.getDefaultSubtitleTypeface(context)
    )
