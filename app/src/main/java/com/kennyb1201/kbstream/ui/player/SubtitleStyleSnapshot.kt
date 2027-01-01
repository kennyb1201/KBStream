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
    val size: Int = SubtitleOverlayStyle.DEFAULT_SIZE,
    val background: Int = SubtitleOverlayStyle.DEFAULT_BACKGROUND,
    val position: Int = SubtitleOverlayStyle.DEFAULT_POSITION,
    val color: Int = SubtitleOverlayStyle.DEFAULT_COLOR,
    val edge: Int = SubtitleOverlayStyle.DEFAULT_EDGE,
    val opacity: Int = SubtitleOverlayStyle.DEFAULT_OPACITY,
    val typeface: Int = SubtitleOverlayStyle.DEFAULT_TYPEFACE,
    /** True only while no viewer size override is stored (clean default look). */
    val sizeIsDefault: Boolean = true
) {
    fun sameRenderStyle(other: SubtitleStyleSnapshot): Boolean =
        size == other.size && background == other.background &&
            position == other.position && color == other.color &&
            edge == other.edge && opacity == other.opacity &&
            typeface == other.typeface && sizeIsDefault == other.sizeIsDefault
}

internal fun readSubtitleStyleSnapshot(context: Context): SubtitleStyleSnapshot =
    SubtitleStyleSnapshot(
        size = AppPreferences.getDefaultSubtitleSize(context),
        background = AppPreferences.getDefaultSubtitleBackground(context),
        position = AppPreferences.getDefaultSubtitlePosition(context),
        color = AppPreferences.getDefaultSubtitleColor(context),
        edge = AppPreferences.getDefaultSubtitleEdge(context),
        opacity = AppPreferences.getDefaultSubtitleOpacity(context),
        typeface = AppPreferences.getDefaultSubtitleTypeface(context),
        sizeIsDefault = !AppPreferences.hasExplicitSubtitleSize(context)
    )
