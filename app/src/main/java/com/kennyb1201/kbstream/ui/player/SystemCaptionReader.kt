package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.view.accessibility.CaptioningManager
import com.kennyb1201.kbstream.data.player.SystemCaptionRules

/**
 * Reads the platform captioning preferences once for the player's default
 * seed (Batch M). In-app explicit settings still win through AppPreferences.
 */
object SystemCaptionReader {
    data class Snapshot(
        val enabled: Boolean,
        val fontScale: Float,
        val edgeType: Int,
        val hasExplicitStyle: Boolean
    )

    fun read(context: Context): Snapshot {
        val manager = runCatching {
            context.getSystemService(Context.CAPTIONING_SERVICE) as? CaptioningManager
        }.getOrNull()
        val style = manager?.userStyle
        return if (manager == null) {
            Snapshot(false, 1f, 0, false)
        } else {
            Snapshot(
                enabled = manager.isEnabled,
                fontScale = manager.fontScale,
                edgeType = style?.edgeType ?: 0,
                hasExplicitStyle = style?.hasBackgroundColor() == true ||
                    style?.hasForegroundColor() == true
            )
        }
    }

    /** The app's subtitle-size index seeded from the system font scale. */
    fun subtitleSizeIndex(context: Context): Int =
        SystemCaptionRules.sizeIndexFor(read(context).fontScale)

    /** The app's subtitle background index seeded from the system edge type. */
    fun subtitleBackgroundIndex(context: Context): Int =
        SystemCaptionRules.backgroundIndexFor(read(context).edgeType)
}
