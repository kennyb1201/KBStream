package com.kennyb1201.kbstream.data.tvdb

/**
 * Pure rules for the TVDB updates refresh and prefetch gating (spec 2026-12-14,
 * F5/F6). No Android types, so a JVM test pins the bounds without a device.
 */
internal object TvdbRefreshRules {

    /** At most this many update-feed pages in one round. */
    const val UPDATES_MAX_PAGES = 4

    /** User key: at most daily. */
    const val UPDATES_USER_INTERVAL_MS = 24L * 60L * 60L * 1000L

    /** Built-in key: conservative, weekly. */
    const val UPDATES_BUILTIN_INTERVAL_MS = 7L * 24L * 60L * 60L * 1000L

    /** TVDB rejects `since` older than 90 days; clamp well inside that. */
    const val MAX_SINCE_AGE_SECONDS = 89L * 24L * 60L * 60L

    /** The minimum interval between updates rounds for one credential leg. */
    fun updatesIntervalMs(leg: TvdbKeyLeg): Long =
        if (leg == TvdbKeyLeg.USER) UPDATES_USER_INTERVAL_MS else UPDATES_BUILTIN_INTERVAL_MS

    /**
     * Whether an updates round is due. A built-in-key round is never started
     * from app start; only the daily worker may run it, and only after its
     * weekly interval.
     */
    fun updatesDue(
        lastCheckMs: Long,
        nowMs: Long,
        leg: TvdbKeyLeg,
        fromAppStart: Boolean
    ): Boolean {
        if (fromAppStart && leg != TvdbKeyLeg.USER) return false
        if (lastCheckMs <= 0L) return true
        return nowMs - lastCheckMs >= updatesIntervalMs(leg)
    }

    /** The `since` parameter in Unix seconds, clamped to TVDB's legal window. */
    fun updatesSinceSeconds(lastCheckMs: Long, nowMs: Long): Long {
        val earliest = (nowMs / 1000L) - MAX_SINCE_AGE_SECONDS
        val raw = if (lastCheckMs > 0L) lastCheckMs / 1000L else (nowMs / 1000L) - 24L * 60L * 60L
        val latest = (nowMs / 1000L) - 300L
        return raw.coerceAtLeast(earliest).coerceAtMost(latest.coerceAtLeast(earliest))
    }

    /**
     * Prefetch is allowed only for a verified user key (F6): the built-in key
     * never prefetches, and neither does an unchecked or rejected user pair.
     */
    fun prefetchAllowed(isUser: Boolean, status: TvdbVerifyStatus): Boolean =
        isUser && status == TvdbVerifyStatus.WORKING

    /** Maximum Continue Watching shows one prefetch round warms. */
    const val PREFETCH_MAX_SHOWS = 8
}
