package com.kennyb1201.kbstream.data.anime

/**
 * How a Kitsu library read pages, and when its answer is COMPLETE (spec
 * 2026-11-29, audit G14).
 *
 * The audit finding: `readKitsu` walked two pages of 20 and then the callers
 * filtered by status, so a Kitsu library over 40 entries lost every COMPLETED
 * anime past position 40 from Upcoming/Calendar and every IN_PROGRESS one past
 * position 40 from Continue Watching - while the AniList leg (one response, no
 * page cap) and Simkl (uncapped at source) kept theirs. The cap was bounding the
 * UNFILTERED feed instead of the filtered result, which is what the downstream
 * `.take(...)` caps exist for.
 *
 * Two budgets replace it, and neither is a silent cut:
 *
 *  - [FAST_MAX_PAGES] is the first-paint budget. Two pages of 20 still paint the
 *    rail immediately; the 1s request spacing is why a bigger crawl was kept off
 *    the Home-load critical path in the first place, and that reasoning stands.
 *  - [COMPLETE_MAX_PAGES] is the completion budget for one STATUS-FILTERED
 *    slice: ten pages, 200 entries of that status. The filtered read is what
 *    makes the budget meaningfully larger than 40 - the server now returns only
 *    the rows the caller will keep (verified against the live API: the
 *    `filter[status]` library-entries filter applies server-side and `meta.count`
 *    reports the filtered total).
 *
 * A read only ever caches/announces a COMPLETE answer, the same
 * truncated-is-not-complete discipline `BingeCatRepository.watchedHistorySnapshot`
 * already applies to its paged walk: a slice whose pages stopped at the budget
 * is not the slice, it is the first part of it.
 *
 * No Android and no network, so all of it is pinned by a plain JVM test.
 */
internal object KitsuSliceRules {

    /** The first-paint budget, in pages of [KitsuClient.PAGE_LIMIT]. */
    const val FAST_MAX_PAGES = 2

    /** The completion budget for one filtered slice: 10 pages, 200 entries. */
    const val COMPLETE_MAX_PAGES = 10

    /**
     * How long one completion pass for a slice is held off after an attempt.
     *
     * The pass is several requests at one a second, and it is retried by every
     * Home refresh while the slice is still truncated: a failed pass must not
     * become a request storm, so one attempt per slice per window.
     */
    const val COMPLETION_RETRY_MS = 5L * 60_000L

    /** The page's offset for a zero-based [page]. */
    fun pageOffset(page: Int, pageLimit: Int): Int = page.coerceAtLeast(0) * pageLimit

    /**
     * True when this page closes the answer.
     *
     * [total] is Kitsu's `meta.count` for the FILTERED request, which is the
     * precise answer when the server sends it; a short page is the same statement
     * when it does not. An empty page is complete whatever the total says - a
     * library can shrink while it is being paged.
     */
    fun isComplete(rowsOnPage: Int, pageLimit: Int, offset: Int, total: Int?): Boolean {
        if (rowsOnPage <= 0) return true
        if (total != null && total >= 0) return offset + rowsOnPage >= total
        return rowsOnPage < pageLimit
    }

    /**
     * True when a completion pass for a truncated slice is due.
     *
     * [lastAttemptAtMs] is the previous attempt's clock for the same slice, or
     * null when there has been none. A complete read never needs one: that is the
     * difference between "there is more" and "this is all there is".
     */
    fun shouldRequestCompletion(
        complete: Boolean,
        lastAttemptAtMs: Long?,
        nowMs: Long
    ): Boolean {
        if (complete) return false
        val last = lastAttemptAtMs ?: return true
        return nowMs - last >= COMPLETION_RETRY_MS
    }
}

/**
 * Which slice of a Kitsu library a read asks for.
 *
 * The wire values are the Kitsu library-entries `filter[status]` vocabulary, and
 * [expectedStatus] is the same statement in the app's own vocabulary - what a
 * returned row must say. That pair is what makes a server that ignores the filter
 * detectable instead of silently wrong: a filtered read that comes back with
 * rows of another status is a FAILED read, never a complete answer.
 *
 * [ALL] sends no filter: the Library list groups by the entry's own five
 * statuses (including any Kitsu adds later), so no single slice describes it.
 */
internal enum class KitsuSlice(
    /** The `filter[status]` value, or null to send no filter. */
    val wire: String?,
    /** What every returned entry must say, or null when the read is unfiltered. */
    val expectedStatus: AnimeTrackerStatus?
) {
    ALL(null, null),
    COMPLETED("completed", AnimeTrackerStatus.COMPLETED),
    CURRENT("current", AnimeTrackerStatus.IN_PROGRESS)
}
