package com.kennyb1201.kbstream.data.tvdb

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.player.EpisodeSchemeStore
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository

/**
 * User-key headroom prefetch for Continue Watching shows (spec 2026-12-14, F6).
 *
 * Runs ONLY with a verified user key: the built-in key is never prefetched -
 * its reads stay lazy on Detail open, as today. Bounded to a handful of CW
 * shows per round, cancellable because it runs in a WorkManager job, and it
 * yields to any foreground TVDB call through [TvdbForegroundGate].
 */
internal object TvdbPrefetchRepository {

    private const val TAG = "TvdbPrefetch"

    /** At most this many Continue Watching shows per round. */
    internal const val MAX_SHOWS = TvdbRefreshRules.PREFETCH_MAX_SHOWS

    /**
     * Prefetch is allowed only for a verified user key. Built-in key (or an
     * unchecked/rejected user key) answers false (spec 2026-12-14, F6).
     */
    internal fun prefetchAllowed(isUser: Boolean, status: TvdbVerifyStatus): Boolean =
        TvdbRefreshRules.prefetchAllowed(isUser, status)

    fun prefetchEligible(context: Context): Boolean {
        val creds = TvdbConfig.credentials(context)
        if (creds.apiKey.isBlank()) return false
        val status = AppPreferences.tvdbVerifyStatus(context, creds.fingerprint)
        return prefetchAllowed(creds.isUser, status)
    }

    internal data class Summary(val shows: Int = 0, val prefetched: Int = 0)

    /**
     * Prefetches seasonTypes and, where a chosen order exists, the catalogue
     * for Continue Watching shows. Cache hits cost nothing, so repeated rounds
     * are cheap. Stops between shows when a foreground call is active.
     */
    suspend fun prefetchContinueWatching(
        context: Context,
        maxShows: Int = MAX_SHOWS
    ): Summary {
        val app = context.applicationContext
        if (!prefetchEligible(app)) return Summary()
        if (TvdbConfig.credentials(app).leg != TvdbKeyLeg.USER) return Summary()

        val db = runCatching { WatchHistoryDatabase.getInstanceScoped(app) }.getOrNull()
            ?: return Summary()
        val parents = runCatchingCancellable {
            db.watchHistoryDao().getContinueWatchingParentsSnapshot()
        }.getOrNull().orEmpty()
            .filter { it.type.equals("series", ignoreCase = true) || it.type.equals("tv", ignoreCase = true) }
            .map { it.parentId }
            .filter { it.isNotBlank() }
            .distinct()
            .take(maxShows.coerceAtLeast(0))
        if (parents.isEmpty()) return Summary()

        val tmdb = TmdbRepository.getInstance(app)
        var prefetched = 0
        for (parentId in parents) {
            if (TvdbForegroundGate.busy()) break
            val detail = runCatchingCancellable {
                tmdb.fetchEnrichedMetaCached(parentId, "series", full = true)
            }.getOrNull() ?: continue
            val tmdbId = detail.id.takeIf { it > 0 } ?: continue
            val tvdbId = runCatchingCancellable {
                tmdb.resolveTvdbId(tmdbId, "series")
            }.getOrNull()?.takeIf { it > 0 } ?: continue
            val stable = EpisodeSchemeStore.stableShowId(parentId, tmdbId) ?: "tmdb:$tmdbId"
            val seasons = detail.seasons.map { it.seasonNumber }.filter { it >= 0 }.distinct()
            val ok = TvdbOrderRepository.prefetch(
                context = app,
                stableShowId = stable,
                tvdbId = tvdbId,
                tmdbId = tmdbId,
                seasons = seasons,
                background = true
            )
            if (ok) prefetched++
        }
        Log.i(TAG, "tvdb.prefetch shows=${parents.size} prefetched=$prefetched")
        return Summary(shows = parents.size, prefetched = prefetched)
    }
}
