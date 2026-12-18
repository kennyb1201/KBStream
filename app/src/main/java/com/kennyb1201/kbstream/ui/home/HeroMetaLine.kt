package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.ui.components.buildMetaLine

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
 * rating · year/range · status · runtime · genre · type. One separator, one
 * rating format; blank parts are skipped, never joined.
 */
internal fun heroMetaLineParts(
    year: String?,
    status: String?,
    rating: String?,
    type: String?,
    runtime: String? = null,
    genre: String? = null,
    maxChars: Int = 64
): String = buildMetaLine(
    rating = rating,
    year = year,
    status = status,
    runtime = runtime,
    genre = genre,
    trailing = type?.trim()?.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() },
    maxChars = maxChars
)
