package com.kennyb1201.kbstream.ui.home

/**
 * The expanded card's meta line through the shared Home builder (Batch B):
 * rating · year/range · certification · status · length · runtime · genre ·
 * type. One order, one cap for every Home surface; blank parts are skipped,
 * never joined.
 */
internal fun spotlightMetaLineParts(
    year: String?,
    certification: String? = null,
    status: String? = null,
    length: String? = null,
    runtime: String? = null,
    rating: String? = null,
    genre: String? = null,
    type: String? = null,
    maxChars: Int = HOME_META_MAX_CHARS
): String = heroMetaLineParts(
    rating = rating,
    year = year,
    certification = certification,
    status = status,
    type = type,
    length = length,
    runtime = runtime,
    genre = genre,
    maxChars = maxChars
)
