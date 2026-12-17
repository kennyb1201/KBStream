package com.kennyb1201.kbstream.data.tmdb

/**
 * Shared year/status wording for the billboard, hero, Spotlight and Detail
 * (spec 2026-12-17, F1).
 *
 * The old inline copies disagreed on the dash glyph, guessed an open range when
 * an ended show had no end year, and missed Canceled/Pilot. One formatter here
 * keeps every surface on the same glyph and the same rules.
 */

private fun releaseYearOf(date: String?): String? =
    date?.trim()?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }

/**
 * `2024–` while a series runs, `2024–2026` once ended with a later end year,
 * `2024` otherwise. No start year -> null (caller keeps its existing fallback),
 * and an ended/canceled show with no end date never guesses an open range.
 */
fun TmdbDetail.seriesYearRange(): String? {
    val startYear = releaseYearOf(firstAirDate) ?: return null
    return when (status?.trim()?.lowercase()) {
        "returning series", "in production", "planned", "pilot" -> "$startYear\u2013"
        "ended", "canceled", "cancelled" -> {
            val endYear = releaseYearOf(lastEpisodeToAir?.airDate)
            if (endYear != null && endYear != startYear) "$startYear\u2013$endYear" else startYear
        }
        else -> startYear
    }
}

/** Title-case series lifecycle label; unknown/absent status -> null. */
fun TmdbDetail.seriesStatusLabel(): String? =
    when (status?.trim()?.lowercase()) {
        "returning series" -> "Ongoing"
        "ended" -> "Ended"
        "canceled", "cancelled" -> "Canceled"
        "in production" -> "In Production"
        "planned" -> "Planned"
        "pilot" -> "Pilot"
        else -> null
    }

/** A film's year is the existing release-year rule, unchanged. */
fun TmdbDetail.movieYear(): String? = releaseYear()

/** The display year/range for a title, by the route's own type string. */
fun TmdbDetail.yearRangeFor(type: String?): String? =
    if (type.equals("movie", ignoreCase = true)) movieYear() else seriesYearRange()

/** The display status label for a title, by the route's own type string. */
fun TmdbDetail.statusLabelFor(type: String?): String? =
    if (type.equals("movie", ignoreCase = true)) movieStatusTag() else seriesStatusLabel()
