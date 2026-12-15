package com.kennyb1201.kbstream.data.tvdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bounds for the TVDB updates refresh and prefetch gating (spec 2026-12-14,
 * F5/F6): daily user-key updates, conservative weekly built-in updates that
 * never start at app start, and prefetch only for a verified user key.
 */
class TvdbRefreshRulesTest {

    private val hour = 60L * 60L * 1000L
    private val day = 24L * hour

    @Test
    fun `a user key runs at most daily and may run at app start`() {
        val now = 10L * day
        assertTrue(TvdbRefreshRules.updatesDue(now - 25 * hour, now, TvdbKeyLeg.USER, fromAppStart = true))
        assertFalse(TvdbRefreshRules.updatesDue(now - hour, now, TvdbKeyLeg.USER, fromAppStart = true))
    }

    @Test
    fun `the built-in key is weekly and never runs from app start`() {
        val now = 30L * day
        assertFalse(
            "built-in never starts on app start, even when due",
            TvdbRefreshRules.updatesDue(0L, now, TvdbKeyLeg.BUILTIN, fromAppStart = true)
        )
        assertFalse(
            "built-in waits a week",
            TvdbRefreshRules.updatesDue(now - 3 * day, now, TvdbKeyLeg.BUILTIN, fromAppStart = false)
        )
        assertTrue(
            "built-in runs after a week in the daily worker",
            TvdbRefreshRules.updatesDue(now - 8 * day, now, TvdbKeyLeg.BUILTIN, fromAppStart = false)
        )
    }

    @Test
    fun `the since timestamp is clamped inside TVDB's 90-day limit`() {
        val now = 100L * 24L * 60L * 60L * 1000L
        val ancient = TvdbRefreshRules.updatesSinceSeconds(1L, now)
        val nowSec = now / 1000L
        assertTrue("since is within 90 days", nowSec - ancient <= 90L * 24L * 60L * 60L)
        assertTrue("since is not in the future", ancient < nowSec)
        val recent = TvdbRefreshRules.updatesSinceSeconds(now - hour, now)
        assertEquals((now - hour) / 1000L, recent)
    }

    @Test
    fun `prefetch is only for a verified user key, never built-in or unchecked`() {
        assertTrue(TvdbRefreshRules.prefetchAllowed(true, TvdbVerifyStatus.WORKING))
        assertFalse(TvdbRefreshRules.prefetchAllowed(false, TvdbVerifyStatus.WORKING))
        assertFalse(TvdbRefreshRules.prefetchAllowed(true, TvdbVerifyStatus.UNCHECKED))
        assertFalse(TvdbRefreshRules.prefetchAllowed(true, TvdbVerifyStatus.REJECTED))
        assertTrue(TvdbRefreshRules.PREFETCH_MAX_SHOWS in 1..20)
        assertTrue(TvdbRefreshRules.UPDATES_MAX_PAGES in 1..10)
    }
}
