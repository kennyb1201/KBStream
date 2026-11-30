package com.kennyb1201.kbstream.data.anime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Kitsu paging arithmetic (spec 2026-11-29, audit G14).
 *
 * The defect this replaces: two pages of 20 were read UNFILTERED and the status
 * filter ran downstream on those 40 rows, so a library over 40 entries lost the
 * anime past position 40 - while AniList (one response) and Simkl (uncapped at
 * source) kept theirs. So the rules here are about the two facts that make the
 * bounded read honest: whether a page closes the answer, and whether a truncated
 * slice still owes a completion pass.
 */
class KitsuSliceRulesTest {

    // ── the budgets ──────────────────────────────────────────────────────

    @Test
    fun `the fast budget is the old paint budget and the completion budget is bigger`() {
        assertEquals("the old two-page cut, now only the first paint", 2, KitsuSliceRules.FAST_MAX_PAGES)
        assertTrue(
            "a completion pass must reach past 40 entries, or it fixes nothing",
            KitsuSliceRules.COMPLETE_MAX_PAGES * KitsuClient.PAGE_LIMIT > 40
        )
        assertEquals(200, KitsuSliceRules.COMPLETE_MAX_PAGES * KitsuClient.PAGE_LIMIT)
        assertTrue(
            "one completion pass per slice per window: the crawl is spaced requests",
            KitsuSliceRules.COMPLETION_RETRY_MS >= 60_000L
        )
    }

    @Test
    fun `page offsets are dense pages of the server's limit`() {
        assertEquals(0, KitsuSliceRules.pageOffset(0, 20))
        assertEquals(20, KitsuSliceRules.pageOffset(1, 20))
        assertEquals(180, KitsuSliceRules.pageOffset(9, 20))
        assertEquals("a negative page is page zero, not a negative offset", 0, KitsuSliceRules.pageOffset(-3, 20))
    }

    // ── when a page closes the answer ────────────────────────────────────

    @Test
    fun `a short page is the end, and an empty page is the end whatever the total says`() {
        assertFalse(
            "a full page says there is more",
            KitsuSliceRules.isComplete(rowsOnPage = 20, pageLimit = 20, offset = 0, total = null)
        )
        assertTrue(
            "a short page says this was the last one",
            KitsuSliceRules.isComplete(rowsOnPage = 15, pageLimit = 20, offset = 80, total = null)
        )
        assertTrue(
            "a library that shrank mid-crawl ends the walk",
            KitsuSliceRules.isComplete(rowsOnPage = 0, pageLimit = 20, offset = 60, total = 95)
        )
    }

    @Test
    fun `the server's filtered count proves completeness even on a full page`() {
        assertTrue(
            "offset + rows reaching meta.count is the whole slice",
            KitsuSliceRules.isComplete(rowsOnPage = 15, pageLimit = 20, offset = 80, total = 95)
        )
        assertFalse(
            "one row short of the total is not complete",
            KitsuSliceRules.isComplete(rowsOnPage = 19, pageLimit = 20, offset = 40, total = 60)
        )
        assertFalse(
            "a full page below the total keeps walking",
            KitsuSliceRules.isComplete(rowsOnPage = 20, pageLimit = 20, offset = 20, total = 95)
        )
        assertTrue(
            "a full final page ends on the count, not on a short page that never comes",
            KitsuSliceRules.isComplete(rowsOnPage = 20, pageLimit = 20, offset = 40, total = 60)
        )
    }

    // ── when a completion pass is due ────────────────────────────────────

    @Test
    fun `a complete read never asks for a completion pass`() {
        assertFalse(
            "complete is the answer: there is nothing behind it",
            KitsuSliceRules.shouldRequestCompletion(complete = true, lastAttemptAtMs = null, nowMs = 0L)
        )
        assertFalse(
            "even long after an attempt",
            KitsuSliceRules.shouldRequestCompletion(
                complete = true,
                lastAttemptAtMs = 0L,
                nowMs = KitsuSliceRules.COMPLETION_RETRY_MS * 10
            )
        )
    }

    @Test
    fun `a truncated slice asks once per window, not once per refresh`() {
        assertTrue(
            "never attempted: due now",
            KitsuSliceRules.shouldRequestCompletion(
                complete = false,
                lastAttemptAtMs = null,
                nowMs = 5_000L
            )
        )
        assertFalse(
            "a pass that just started is not retried by the next refresh",
            KitsuSliceRules.shouldRequestCompletion(
                complete = false,
                lastAttemptAtMs = 5_000L,
                nowMs = 5_000L + KitsuSliceRules.COMPLETION_RETRY_MS - 1
            )
        )
        assertTrue(
            "and is retried once the window has passed, since the slice is still truncated",
            KitsuSliceRules.shouldRequestCompletion(
                complete = false,
                lastAttemptAtMs = 5_000L,
                nowMs = 5_000L + KitsuSliceRules.COMPLETION_RETRY_MS
            )
        )
    }

    // ── the slices ──────────────────────────────────────────────────────

    @Test
    fun `each slice is the server filter and the status it must come back with`() {
        assertEquals("completed", KitsuSlice.COMPLETED.wire)
        assertEquals(AnimeTrackerStatus.COMPLETED, KitsuSlice.COMPLETED.expectedStatus)
        assertEquals("current", KitsuSlice.CURRENT.wire)
        assertEquals(AnimeTrackerStatus.IN_PROGRESS, KitsuSlice.CURRENT.expectedStatus)
        assertNull("the Library list draws every status, so it sends no filter", KitsuSlice.ALL.wire)
        assertNull("and accepts every status back", KitsuSlice.ALL.expectedStatus)
        assertEquals(3, KitsuSlice.entries.size)
    }
}
