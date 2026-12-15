package com.kennyb1201.kbstream.data.tvdb

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.reporting.TvdbTrace

/**
 * Cheap refresh through TVDB's updates feed (spec 2026-12-14, F5).
 *
 * Instead of re-reading every tracked show when the 7-day cache TTL expires,
 * one bounded `/updates?since=...&type=series` read names the changed series;
 * only those have their catalogue, seasonTypes and gap cache invalidated. The
 * viewer's chosen order is kept, and the next Detail open rebuilds its join.
 *
 * Bounded and conservative: at most daily for a verified user key, weekly for
 * the built-in key (which is also never started from app start), only shows
 * this profile already tracks (chosen order / cached catalogue / cached
 * seasonTypes), at most [UPDATES_MAX_PAGES] pages, since clamped under TVDB's
 * 90-day limit. No key, PIN or value is ever logged.
 */
internal object TvdbUpdatesRepository {

    private const val TAG = "TvdbUpdates"

    internal const val UPDATES_MAX_PAGES = TvdbRefreshRules.UPDATES_MAX_PAGES

    /** The minimum interval between updates rounds for one credential leg. */
    internal fun tvdbUpdatesIntervalMs(leg: TvdbKeyLeg): Long =
        TvdbRefreshRules.updatesIntervalMs(leg)

    /** Whether an updates round is due (see [TvdbRefreshRules.updatesDue]). */
    internal fun tvdbUpdatesDue(
        lastCheckMs: Long,
        nowMs: Long,
        leg: TvdbKeyLeg,
        fromAppStart: Boolean
    ): Boolean = TvdbRefreshRules.updatesDue(lastCheckMs, nowMs, leg, fromAppStart)

    /** The `since` parameter in Unix seconds, clamped to TVDB's legal window. */
    internal fun tvdbUpdatesSinceSeconds(lastCheckMs: Long, nowMs: Long): Long =
        TvdbRefreshRules.updatesSinceSeconds(lastCheckMs, nowMs)

    /** What one round did, for logging and tests. */
    internal data class Summary(
        val tracked: Int = 0,
        val changed: Int = 0,
        val invalidated: Int = 0,
        val ran: Boolean = false
    )

    /**
     * Runs one updates round when due. [fromAppStart] is true only for the
     * launch-time check, which is allowed for a verified user key alone.
     */
    suspend fun refreshIfDue(
        context: Context,
        fromAppStart: Boolean = false,
        background: Boolean = true
    ): Summary {
        val app = context.applicationContext
        val creds = TvdbConfig.credentials(app)
        if (creds.apiKey.isBlank()) return Summary()
        val last = TvdbOrderStore.lastUpdatesCheckMs(app)
        val now = System.currentTimeMillis()
        if (!tvdbUpdatesDue(last, now, creds.leg, fromAppStart)) return Summary()

        val tracked = TvdbOrderStore.trackedShows(app)
        if (tracked.isEmpty()) return Summary()
        if (TvdbApiClient.isParked()) return Summary(tracked = tracked.size)

        val since = tvdbUpdatesSinceSeconds(last, now)
        val changedIds = HashSet<Int>()
        var page = 0
        var fetchedPages = 0
        while (page < UPDATES_MAX_PAGES) {
            if (TvdbForegroundGate.busy()) break
            val answer = TvdbApiClient.updates(app, since, page, background) ?: break
            fetchedPages++
            changedIds += answer.seriesIds
            if (!answer.hasNext) break
            page++
        }
        if (fetchedPages == 0) return Summary(tracked = tracked.size)

        var invalidated = 0
        tracked.forEach { (showKey, tvdbId) ->
            if (tvdbId in changedIds) {
                TvdbOrderStore.invalidateShow(app, showKey)
                invalidated++
            }
        }
        TvdbOrderStore.setLastUpdatesCheckMs(app, now)
        val line = "tvdb.updates tracked=${tracked.size} changed=${changedIds.size} " +
            "invalidated=$invalidated"
        Log.i(TAG, line)
        TvdbTrace.note(line)
        return Summary(
            tracked = tracked.size,
            changed = changedIds.size,
            invalidated = invalidated,
            ran = true
        )
    }
}
