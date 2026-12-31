package com.kennyb1201.kbstream.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.MetaLines
import com.kennyb1201.kbstream.ui.components.buildMetaLine
import com.kennyb1201.kbstream.ui.components.buildMetaLines

/**
 * The fallback year from an add-on's raw releaseInfo: the TV hero's existing
 * four-digit rule, shared so a full air date never prints raw on the billboard
 * or in Spotlight before TMDB detail lands.
 */
internal fun sanitizedYear(releaseInfo: String?): String? =
    releaseInfo
        ?.let { Regex("""\b(?:19|20)\d{2}\b""").find(it)?.value }

/**
 * One-line billboard/hero meta line through the shared builder (U1):
 * rating · year/range · certification · status · length · runtime · genre ·
 * type. One separator, one rating format; blank parts are skipped, never joined.
 */
/** Legacy single-line cap (Spotlight's exempt one-line panel, Batch B). */
internal const val HOME_META_MAX_CHARS = 84

/** Measured per-line capacities for the two-line hero split (Batch B). */
internal const val HOME_META_LINE1_MAX_CHARS = 55
internal const val HOME_META_LINE2_MAX_CHARS = 55

/**
 * Two-line hero/billboard meta (Batch B): line 1 is rating · year/range ·
 * certification · status; line 2 is length · runtime · genre · type.
 */
internal fun heroMetaLineTwoLines(
    year: String?,
    certification: String? = null,
    status: String? = null,
    rating: String? = null,
    type: String? = null,
    length: String? = null,
    runtime: String? = null,
    genre: String? = null,
    maxLine1: Int = HOME_META_LINE1_MAX_CHARS,
    maxLine2: Int = HOME_META_LINE2_MAX_CHARS
): MetaLines = buildMetaLines(
    rating = rating,
    year = year,
    certification = certification,
    status = status,
    length = length,
    runtime = runtime,
    genre = genre,
    trailing = type?.trim()?.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() },
    maxLine1 = maxLine1,
    maxLine2 = maxLine2
)

internal fun heroMetaLineParts(
    year: String?,
    certification: String? = null,
    status: String? = null,
    rating: String? = null,
    type: String? = null,
    length: String? = null,
    runtime: String? = null,
    genre: String? = null,
    maxChars: Int = HOME_META_MAX_CHARS
): String = buildMetaLine(
    rating = rating,
    year = year,
    certification = certification,
    status = status,
    length = length,
    runtime = runtime,
    genre = genre,
    trailing = type?.trim()?.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() },
    maxChars = maxChars
)

/** Maps TMDB's English lifecycle words to resources for hero/billboard paint. */
@Composable
internal fun localizedHomeStatus(label: String?): String? = when (label?.trim()) {
    null, "" -> null
    "Ongoing" -> stringResource(R.string.hero_status_ongoing)
    "Ended" -> stringResource(R.string.hero_status_ended)
    "Canceled" -> stringResource(R.string.hero_status_canceled)
    "In Production" -> stringResource(R.string.hero_status_in_production)
    "Post Production" -> stringResource(R.string.hero_status_post_production)
    "Planned" -> stringResource(R.string.hero_status_planned)
    "Pilot" -> stringResource(R.string.hero_status_pilot)
    "Rumored" -> stringResource(R.string.hero_status_rumored)
    "In Theaters" -> stringResource(R.string.hero_status_in_theaters)
    "On Digital Today" -> stringResource(R.string.hero_status_on_digital_today)
    "On Digital" -> stringResource(R.string.hero_status_on_digital)
    "Streaming" -> stringResource(R.string.hero_status_streaming)
    "On Physical" -> stringResource(R.string.hero_status_on_physical)
    "Coming Soon" -> stringResource(R.string.hero_status_coming_soon)
    else -> label
}
