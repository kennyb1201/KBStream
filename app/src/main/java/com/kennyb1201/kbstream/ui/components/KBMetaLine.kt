package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.data.settings.AppLanguage

/** One rating spelling everywhere: a star and one display decimal (US under Auto/English). */
fun formatMetaRating(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val number = value.toDoubleOrNull()
    val formatted = if (number != null) {
        String.format(AppLanguage.currentDisplayLocale(), "%.1f", number)
    } else {
        value
    }
    return "\u2605 $formatted"
}

/** Rating formatter for a numeric rating (shared by TV and phone captions). */
fun formatMetaRating(rating: Double?): String? =
    rating?.takeIf { it > 0.0 }
        ?.let { formatMetaRating(String.format(AppLanguage.currentDisplayLocale(), "%.1f", it)) }

/**
 * One hero meta line, assembled once for every hero surface (modernize third
 * sweep, U1): rating · year/range · certification · status · length · runtime ·
 * genre · type.
 *
 * One separator (` · `), one rating format, blank parts skipped. The line is
 * never ellipsis-cut: if it is longer than [maxChars], the builder drops the
 * genre first, then the runtime, then the season/episode length; rating, year,
 * certification and status never drop.
 */
fun buildMetaLine(
    rating: String? = null,
    year: String? = null,
    certification: String? = null,
    status: String? = null,
    length: String? = null,
    runtime: String? = null,
    genre: String? = null,
    trailing: String? = null,
    maxChars: Int = Int.MAX_VALUE
): String {
    fun clean(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }
    var lengthPart = clean(length)
    var runtimePart = clean(runtime)
    var genrePart = clean(genre)
    val fixed = listOfNotNull(
        formatMetaRating(rating),
        clean(year),
        clean(certification),
        clean(status)
    )
    val tail = clean(trailing)
    fun assemble(): String = (fixed + listOfNotNull(lengthPart, runtimePart, genrePart, tail))
        .joinToString(" \u00b7 ")
    var line = assemble()
    if (line.length > maxChars) {
        genrePart = null
        line = assemble()
    }
    if (line.length > maxChars) {
        runtimePart = null
        line = assemble()
    }
    if (line.length > maxChars) {
        lengthPart = null
        line = assemble()
    }
    return line
}
