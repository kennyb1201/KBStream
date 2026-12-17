package com.kennyb1201.kbstream.ui.home

/**
 * The fallback year from an add-on's raw releaseInfo: the TV hero's existing
 * four-digit rule, shared so a full air date never prints raw on the billboard
 * or in Spotlight before TMDB detail lands.
 */
internal fun sanitizedYear(releaseInfo: String?): String? =
    releaseInfo
        ?.let { Regex("""\b(?:19|20)\d{2}\b""").find(it)?.value }

/**
 * One-line billboard/Spotlight meta segments, in the pinned order:
 * year/range · status · ★ rating · type. Blank parts are skipped, never joined.
 */
internal fun heroMetaLineParts(
    year: String?,
    status: String?,
    rating: String?,
    type: String?
): String =
    listOfNotNull(
        year?.trim()?.takeIf { it.isNotEmpty() },
        status?.trim()?.takeIf { it.isNotEmpty() },
        rating?.trim()?.takeIf { it.isNotEmpty() }?.let { "\u2605 $it" },
        type?.trim()?.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }
    ).joinToString("  \u00b7  ")
