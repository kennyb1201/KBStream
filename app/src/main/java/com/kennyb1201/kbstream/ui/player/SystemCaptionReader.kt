package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.provider.Settings
import android.view.accessibility.CaptioningManager
import com.kennyb1201.kbstream.data.player.SystemCaptionRules
import java.util.Locale

/**
 * Reads the platform captioning preferences continuously (Batch I3).
 *
 * Follow-system is no longer a seed-once-if-enabled capture: every getter
 * reads the current manager, so size/background/mode, foreground/edge/window
 * colours, typeface and locale move with the system without an app restart.
 * Manual-style settings never call this path, so they ignore system changes.
 */
object SystemCaptionReader {
    data class Snapshot(
        val enabled: Boolean,
        val fontScale: Float,
        val edgeType: Int,
        val edgeColor: Int,
        val foregroundColor: Int,
        val backgroundColor: Int,
        val windowColor: Int,
        val hasExplicitStyle: Boolean,
        val hasForegroundColor: Boolean,
        val hasBackgroundColor: Boolean,
        val typeface: Int,
        val localeTag: String
    )

    fun read(context: Context): Snapshot {
        val manager = runCatching {
            context.getSystemService(Context.CAPTIONING_SERVICE) as? CaptioningManager
        }.getOrNull()
        val style = manager?.userStyle
        val localeTag = runCatching {
            context.resources.configuration.locales[0].toLanguageTag()
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: Locale.getDefault().toLanguageTag()
        val typefaceValue = runCatching {
            Settings.Secure.getInt(
                context.contentResolver,
                "accessibility_captioning_typeface",
                0
            )
        }.getOrDefault(0)
        return if (manager == null) {
            Snapshot(
                enabled = false,
                fontScale = 1f,
                edgeType = 0,
                edgeColor = 0xFF000000.toInt(),
                foregroundColor = SubtitleOverlayStyle.COLOR_WHITE,
                backgroundColor = 0xFF000000.toInt(),
                windowColor = 0x00000000,
                hasExplicitStyle = false,
                hasForegroundColor = false,
                hasBackgroundColor = false,
                typeface = 0,
                localeTag = localeTag
            )
        } else {
            Snapshot(
                enabled = manager.isEnabled,
                fontScale = manager.fontScale,
                edgeType = style?.edgeType ?: 0,
                edgeColor = style?.edgeColor ?: 0xFF000000.toInt(),
                foregroundColor = style?.foregroundColor ?: SubtitleOverlayStyle.COLOR_WHITE,
                backgroundColor = style?.backgroundColor ?: 0xFF000000.toInt(),
                windowColor = style?.windowColor ?: 0x00000000,
                hasExplicitStyle = style?.hasBackgroundColor() == true ||
                    style?.hasForegroundColor() == true,
                hasForegroundColor = style?.hasForegroundColor() == true,
                hasBackgroundColor = style?.hasBackgroundColor() == true,
                typeface = SystemCaptionRules.typefaceIndexFor(typefaceValue),
                localeTag = localeTag
            )
        }
    }

    /** The app's subtitle-size index from the current system font scale. */
    fun subtitleSizeIndex(context: Context): Int =
        SystemCaptionRules.sizeIndexFor(read(context).fontScale)

    /** The app's edge index from the current system edge type. */
    fun subtitleEdgeIndex(context: Context): Int =
        SystemCaptionRules.edgeIndexFor(read(context).edgeType)

    /** The app's background index from the current system style, edge fallback. */
    fun subtitleBackgroundIndex(context: Context): Int {
        val snapshot = read(context)
        if (snapshot.hasBackgroundColor) {
            val alpha = (snapshot.backgroundColor ushr 24) and 0xFF
            return when {
                alpha == 0 -> 0
                alpha < 160 -> 1
                alpha < 210 -> 3
                else -> 2
            }
        }
        return SystemCaptionRules.backgroundIndexFor(snapshot.edgeType)
    }

    /** Locale language from the current configuration, for follow-system. */
    fun subtitleLocaleLanguage(context: Context): String {
        val tag = read(context).localeTag
        val language = runCatching { Locale.forLanguageTag(tag).language }.getOrNull()
        if (language.isNullOrBlank()) return tag
        return com.kennyb1201.kbstream.data.settings.LanguageCodes
            .canonicalCode(language) ?: language
    }

    /** Foreground colour from the current system style, white when unset. */
    fun subtitleColor(context: Context): Int {
        val snapshot = read(context)
        return if (snapshot.hasForegroundColor) {
            snapshot.foregroundColor or 0xFF000000.toInt()
        } else {
            SubtitleOverlayStyle.COLOR_WHITE
        }
    }

    /** Foreground alpha mapped to 0..100 opacity. */
    fun subtitleOpacityPercent(context: Context): Int {
        val snapshot = read(context)
        if (!snapshot.hasForegroundColor) return 100
        val alpha = (snapshot.foregroundColor ushr 24) and 0xFF
        return ((alpha * 100) / 255).coerceIn(0, 100)
    }

    /** Typeface preset from the current system captioning typeface setting. */
    fun subtitleTypefaceIndex(context: Context): Int = read(context).typeface
}
