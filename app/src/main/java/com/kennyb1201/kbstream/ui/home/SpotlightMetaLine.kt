package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.ui.components.buildMetaLine

/**
 * The expanded card's meta line through the shared builder (U1):
 * rating · year/range · status · length · runtime · genre. One separator, one
 * rating format; blank parts are skipped, never joined.
 *
 * Pure strings on purpose: the line's order and blank-part rule are pinned
 * without a Composable, a `Meta` or a device.
 */
internal fun spotlightMetaLineParts(
    year: String?,
    status: String? = null,
    length: String? = null,
    runtime: String? = null,
    rating: String? = null,
    genre: String? = null,
    maxChars: Int = 84
): String = buildMetaLine(
    rating = rating,
    year = year,
    status = status,
    length = length,
    runtime = runtime,
    genre = genre,
    maxChars = maxChars
)
