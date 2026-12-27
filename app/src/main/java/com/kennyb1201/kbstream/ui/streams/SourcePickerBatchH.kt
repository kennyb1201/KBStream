package com.kennyb1201.kbstream.ui.streams

import android.content.Context
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppLanguage
import java.text.NumberFormat
import java.util.Locale

/**
 * SourcePicker Batch H: shared formatting for the picker surfaces.
 *
 * Bidi isolation keeps a mixed-direction release name from reordering the
 * chips and counts painted next to it. Counts and episode numbers use the
 * profile locale's NumberFormat so grouping and two-digit padding are
 * locale-correct, never raw `String.format`.
 */
internal fun bidiIsolate(value: String?): String {
    val text = value.orEmpty()
    return if (text.isEmpty()) "" else "\u2068$text\u2069"
}

internal fun pickerLocalizedContext(context: Context): Context =
    AppLanguage.localizedContext(context)

internal fun pickerCount(context: Context, value: Int): String =
    NumberFormat.getIntegerInstance(AppLanguage.displayLocale(context)).format(value)

internal fun pickerPaddedNumber(context: Context, value: Int): String {
    val format = NumberFormat.getIntegerInstance(AppLanguage.displayLocale(context))
    format.isGroupingUsed = false
    format.minimumIntegerDigits = 2
    format.maximumFractionDigits = 0
    return format.format(value)
}

internal fun pickerLanguageName(context: Context, code: String?): String {
    val normalized = code?.trim()?.lowercase().orEmpty().ifBlank { "en" }
    val locale = AppLanguage.displayLocale(context)
    val name = runCatching {
        Locale.forLanguageTag(normalized).getDisplayLanguage(locale)
    }.getOrNull().orEmpty()
    return name.ifBlank { AppLanguage.filterLanguageName(normalized) }
}

internal fun pickerCountDetail(context: Context, shown: Int, hidden: Int): String? {
    if (hidden <= 0) return null
    val total = shown + hidden
    return pickerLocalizedContext(context).getString(
        R.string.streams_count_detail,
        pickerCount(context, shown),
        pickerCount(context, total),
        pickerCount(context, hidden)
    )
}

internal fun pickerSeedersLabel(context: Context, count: Int): String =
    pickerLocalizedContext(context).getString(
        R.string.streams_seeders_badge,
        pickerCount(context, count)
    )

internal fun pickerEpisodeShort(context: Context, season: Int, episode: Int): String =
    pickerLocalizedContext(context).getString(
        R.string.streams_episode_short,
        pickerPaddedNumber(context, season),
        pickerPaddedNumber(context, episode)
    )

internal fun pickerDeclaredLabel(context: Context, stream: com.kennyb1201.kbstream.data.addon.Stream): String? {
    val declared = com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch.declared(stream) ?: return null
    val localized = pickerLocalizedContext(context)
    val episode = pickerPaddedNumber(context, declared.episode)
    return if (declared.season == null) {
        localized.getString(R.string.streams_declared_episode_only, episode)
    } else {
        localized.getString(
            R.string.streams_declared_episode,
            pickerPaddedNumber(context, declared.season),
            episode
        )
    }
}

internal fun pickerCoversLabel(
    context: Context,
    episodes: List<Int>,
    season: Int
): String {
    if (episodes.isEmpty()) return ""
    val localized = pickerLocalizedContext(context)
    return if (episodes.size == 1) {
        localized.getString(
            R.string.streams_covers_episode,
            pickerPaddedNumber(context, season),
            pickerPaddedNumber(context, episodes.first())
        )
    } else {
        localized.getString(
            R.string.streams_covers_range,
            pickerPaddedNumber(context, season),
            pickerPaddedNumber(context, episodes.first()),
            pickerPaddedNumber(context, season),
            pickerPaddedNumber(context, episodes.last())
        )
    }
}
