package com.kennyb1201.kbstream.data.tmdb

/** Per-page wait cap on the kids pinned cert/discover leg (spec 2026-12-18, B5). */
const val KIDS_PINNED_PAGE_TIMEOUT_MS = 20_000L

/**
 * What one kids pinned discover page actually did (spec 2026-12-18,
 * kids-rails self-heal, A1).
 *
 * The distinction the old path could not make is [certFailed] versus
 * [certUnknown]: a missing detail and a detail with no US certification both
 * returned a null gate, so an outage looked exactly like a legitimately empty
 * rail.
 */
data class KidsPageStats(
    val raw: Int = 0,
    val kept: Int = 0,
    val certChecked: Int = 0,
    val certUnknown: Int = 0,
    val certFailed: Int = 0,
    val parked: Boolean = false,
    val fetchFailed: Boolean = false,
    val timedOut: Boolean = false,
    val pages: Int = 0
) {
    operator fun plus(other: KidsPageStats): KidsPageStats =
        KidsPageStats(
            raw = raw + other.raw,
            kept = kept + other.kept,
            certChecked = certChecked + other.certChecked,
            certUnknown = certUnknown + other.certUnknown,
            certFailed = certFailed + other.certFailed,
            parked = parked || other.parked,
            fetchFailed = fetchFailed || other.fetchFailed,
            timedOut = timedOut || other.timedOut,
            pages = pages + other.pages
        )
}

/** One page of a kids pinned discover read, with its outcome counters. */
data class KidsPinnedPage(
    val items: List<TmdbDiscoverItem> = emptyList(),
    val stats: KidsPageStats = KidsPageStats()
)

/** One item's answer inside a kids pinned page; detail-null is certFailed. */
internal data class PinnedItemAnswer(
    val item: TmdbDiscoverItem?,
    val certChecked: Boolean,
    val certUnknown: Boolean,
    val certFailed: Boolean,
    val timedOut: Boolean
)
