package com.kennyb1201.kbstream.data.reporting

/**
 * Batch C (spec 2026-12-19): one bounded `detail.ratings:` line describing the
 * last Ratings tab view. Counts and S/E only - never episode or show titles.
 */
internal data class DetailRatingsSnapshot(
    val source: String,
    val seasons: Int,
    val cells: Int,
    val scored: Int,
    val focusedSeason: Int,
    val focusedEpisode: Int
)

private val RATINGS_SOURCES = setOf("imdb", "mal")

private fun ratingsCount(value: Int): Int = value.coerceIn(0, 999_999)

private fun ratingsFocus(snapshot: DetailRatingsSnapshot): String =
    if (snapshot.focusedSeason >= 0 && snapshot.focusedEpisode > 0) {
        "S${snapshot.focusedSeason.coerceIn(0, 99)}" +
            "E${snapshot.focusedEpisode.coerceIn(0, 9999)}"
    } else {
        "none"
    }

/** Formats the one bounded, single-line diagnostics record. No titles. */
internal fun formatDetailRatingsLine(snapshot: DetailRatingsSnapshot): String {
    val cells = ratingsCount(snapshot.cells)
    val source = snapshot.source.trim().lowercase()
        .takeIf { it in RATINGS_SOURCES } ?: "none"
    return "detail.ratings: source=$source" +
        " seasons=${ratingsCount(snapshot.seasons)}" +
        " cells=$cells" +
        " scored=${ratingsCount(snapshot.scored).coerceAtMost(cells)}" +
        " focused=${ratingsFocus(snapshot)}"
}

/**
 * The latest Ratings tab view. Process-wide and overwritten on tab entry and
 * source resolution (not per focus move), so a paste taken from Settings after
 * leaving Detail still describes the last tab the viewer opened.
 */
internal object DetailRatingsDiagnostics {

    private val lock = Any()

    private var last: DetailRatingsSnapshot? = null

    fun record(snapshot: DetailRatingsSnapshot) {
        synchronized(lock) { last = snapshot }
    }

    /** The formatted line, or null before the Ratings tab has been opened. */
    fun line(): String? {
        val snapshot = synchronized(lock) { last } ?: return null
        return formatDetailRatingsLine(snapshot)
    }

    /** Clears the record (tests). */
    fun reset() {
        synchronized(lock) { last = null }
    }
}
