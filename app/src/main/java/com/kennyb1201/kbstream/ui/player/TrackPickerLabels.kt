package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.os.Build
import android.widget.TextView
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.player.LanguageMatch
import com.kennyb1201.kbstream.data.settings.AppLanguage
import java.util.Locale

/**
 * Batch H: the shared text rules for the audio/subtitle picker rows.
 *
 * Track names paint the language's autonym and the app-language name together
 * ("Español · Spanish" under English UI), never a raw code alone. Unknown or
 * undetermined tags paint the honest Unknown language label; raw UND/UNKNOWN
 * never reaches a row. Duplicate rows get an ordinal so byte-identical rows are
 * still distinguishable in paint and in TalkBack.
 */
internal fun trackLanguageName(context: Context, tag: String?): String {
    val localized = AppLanguage.localizedContext(context)
    return trackLanguageName(
        tag = tag,
        uiLocale = AppLanguage.displayLocale(context),
        unknownLabel = localized.getString(R.string.player_picker_unknown_language)
    )
}

internal fun trackLanguageName(
    tag: String?,
    uiLocale: Locale,
    unknownLabel: String
): String {
    val canonical = LanguageMatch.canonical(tag) ?: return unknownLabel
    val raw = tag?.trim()?.replace('_', '-').orEmpty()
    val script = raw.split('-').drop(1).firstOrNull { part ->
        part.length == 4 && part.all(Char::isLetter)
    }
    val displayTag = if (script.isNullOrBlank()) canonical else "$canonical-$script"
    val locale = runCatching { Locale.forLanguageTag(displayTag) }.getOrNull() ?: return unknownLabel
    val autonymRaw = AppLanguage.OPTIONS.firstOrNull { option ->
        option.code.isNotBlank() && LanguageMatch.canonical(option.code) == canonical
    }?.label ?: runCatching { locale.getDisplayLanguage(locale) }.getOrNull()
    val localizedRaw = runCatching { locale.getDisplayLanguage(uiLocale) }.getOrNull()
    val autonym = cleanLanguageName(autonymRaw, displayTag, uiLocale)
    val localized = cleanLanguageName(localizedRaw, displayTag, uiLocale)
    return when {
        autonym == null && localized == null -> unknownLabel
        autonym == null -> localized!!
        localized == null -> autonym
        autonym.equals(localized, ignoreCase = true) -> autonym
        else -> "$autonym \u00b7 $localized"
    }
}

private fun cleanLanguageName(value: String?, tag: String, locale: Locale): String? {
    val trimmed = value?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    if (trimmed.equals(tag, ignoreCase = true)) return null
    if (trimmed.equals(tag.substringBefore('-'), ignoreCase = true)) return null
    return trimmed.replaceFirstChar { ch -> ch.titlecase(locale) }
}

/**
 * A title is useful when it says more than the language/kind/format already in
 * the row. Addon labels ("English - Addon") and authored track names stay; a
 * bare "English" or "SDH" does not repeat.
 */
internal fun pickerTitleExtra(
    title: String?,
    languageLabel: String,
    kind: String?,
    format: String?
): String? {
    val value = title?.trim().orEmpty()
    if (value.isEmpty()) return null
    val lower = value.lowercase(Locale.ROOT)
    if (lower in setOf("und", "unknown", "mul", "zxx")) return null
    if (value.length <= 4 && value.none { it.isLowerCase() } &&
        LanguageMatch.canonical(value) != null
    ) {
        return null
    }
    val ignored = listOfNotNull(languageLabel, kind, format)
        .flatMap { it.split(" \u00b7 ") }
        .map { it.trim().lowercase(Locale.ROOT) }
        .filter { it.isNotEmpty() }
    return value.takeUnless { token -> token.lowercase(Locale.ROOT) in ignored }
}

/**
 * Appends the localized ordinal to every row when any labels collide (or one is
 * blank), so duplicate rows are distinguishable in paint and TalkBack.
 */
internal fun distinctTrackRowLabels(
    labels: List<String>,
    ordinalLabel: (Int) -> String
): List<String> {
    val counts = labels.groupingBy { it.trim().lowercase(Locale.ROOT) }.eachCount()
    val needsOrdinal = labels.indices.any { index ->
        val label = labels[index].trim()
        label.isEmpty() || (counts[label.lowercase(Locale.ROOT)] ?: 0) > 1
    }
    return labels.mapIndexed { index, raw ->
        val label = raw.trim()
        if (!needsOrdinal) label
        else listOfNotNull(label.takeIf { it.isNotEmpty() }, ordinalLabel(index + 1))
            .joinToString(" \u00b7 ")
    }
}

internal fun pickerTrackHeading(context: Context, base: String, count: Int): String =
    AppLanguage.localizedContext(context).getString(
        R.string.player_picker_heading_count,
        base,
        count
    )

internal fun pickerTrackOrdinal(context: Context, ordinal: Int): String =
    AppLanguage.localizedContext(context).getString(
        R.string.player_picker_track_ordinal,
        ordinal
    )

internal fun pickerAutoLabel(context: Context, audio: Boolean): String =
    AppLanguage.localizedContext(context).getString(
        if (audio) R.string.player_default else R.string.player_buffer_auto
    )

internal fun pickerHeadingNumber(title: TextView?, count: Int, base: String) {
    if (title == null) return
    title.text = pickerTrackHeading(title.context, base, count)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        title.isAccessibilityHeading = true
    }
}

internal fun announcePickerHeading(title: TextView?) {
    title?.post { title.announceForAccessibility(title.text) }
}

internal fun trackSwitchMessage(
    context: Context,
    success: Boolean,
    label: String,
    audio: Boolean
): String = if (success) {
    context.getString(
        if (audio) R.string.player_toast_audio_switched else R.string.player_toast_subtitles_named,
        label
    )
} else {
    context.getString(R.string.player_toast_track_switch_failed, label)
}

