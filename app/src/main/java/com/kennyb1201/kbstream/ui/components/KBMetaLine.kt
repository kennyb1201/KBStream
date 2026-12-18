package com.kennyb1201.kbstream.ui.components

import java.util.Locale

/** One rating spelling everywhere: a star and one Locale.US decimal. */
fun formatMetaRating(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val number = value.toDoubleOrNull()
    val formatted = if (number != null) {
        String.format(Locale.US, "%.1f", number)
    } else {
        value
    }
    return "\u2605 $formatted"
}

/** Rating formatter for a numeric rating (shared by TV and phone captions). */
fun formatMetaRating(rating: Double?): String? =
    rating?.takeIf { it > 0.0 }
        ?.let { formatMetaRating(String.format(Locale.US, "%.1f", it)) }

/**
 * One hero meta line, assembled once for every hero surface (modernize third
 * sweep, U1): rating · year/range · cert-or-status · runtime · genre.
 *
 * One separator (` · `), one rating format, blank parts skipped. The line is
 * never ellipsis-cut: if it is longer than [maxChars], the builder drops the
 * genre first, then the runtime, then the season/episode length; rating, year
 * and status never drop.
 */
fun buildMetaLine(
    rating: String? = null,
    year: String? = null,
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
