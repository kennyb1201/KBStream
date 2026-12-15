package com.kennyb1201.kbstream.data.tvdb

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Resolves a `tvdb:<id>` add-on row to a TMDB id through TVDB's own series
 * record (spec 2026-12-14, F3).
 *
 * Flow: `GET /series/{id}/extended` -> `remoteIds` (TMDB id when TVDB carries
 * one, else IMDb id) -> the existing external-id bridge (TMDB `/find`).
 * Positive answers are cached long (30 days), negative answers short (6 hours),
 * and concurrent lookups of one id share a single flight so opening a rail of
 * rows cannot storm TVDB. Any failure returns null: callers keep today's
 * behaviour.
 */
internal object TvdbIdResolver {

    private const val TAG = "TvdbIdResolver"
    private const val PREFS = "kbstream_tvdb_ids"

    /** Positive resolution is long-lived: a show's external ids rarely move. */
    internal const val POSITIVE_TTL_MS = 30L * 24L * 60L * 60L * 1000L

    /** Negative resolution is short, so a metadata fix is picked up the same day. */
    internal const val NEGATIVE_TTL_MS = 6L * 60L * 60L * 1000L

    private val flights = ConcurrentHashMap<String, Mutex>()

    private fun prefs(context: Context) =
        Prefs.file(context.applicationContext, ProfileStorage.prefsName(context.applicationContext, PREFS))

    private fun cachedPositive(context: Context, key: String, nowMs: Long): Int? {
        val store = prefs(context)
        val id = runCatching { store.getInt("pos_$key", 0) }.getOrDefault(0)
        val at = runCatching { store.getLong("pos_at_$key", 0L) }.getOrDefault(0L)
        if (id <= 0 || at <= 0L || nowMs - at >= POSITIVE_TTL_MS) return null
        return id
    }

    private fun cachedNegative(context: Context, key: String, nowMs: Long): Boolean {
        val at = runCatching { prefs(context).getLong("neg_at_$key", 0L) }.getOrDefault(0L)
        return at > 0L && nowMs - at < NEGATIVE_TTL_MS
    }

    private fun rememberPositive(context: Context, key: String, tmdbId: Int, nowMs: Long) {
        runCatching {
            prefs(context).edit()
                .putInt("pos_$key", tmdbId)
                .putLong("pos_at_$key", nowMs)
                .remove("neg_at_$key")
                .apply()
        }
    }

    private fun rememberNegative(context: Context, key: String, nowMs: Long) {
        runCatching {
            prefs(context).edit().putLong("neg_at_$key", nowMs).apply()
        }
    }

    /**
     * The TMDB id for [tvdbId] via TVDB's remote ids, or null when TVDB has no
     * mapping or could not be asked. [type] is "series" or "movie" (F17 adds
     * movies through the same remote-id bridge); anything else answers null.
     */
    suspend fun resolveTvdbIdToTmdb(
        context: Context,
        tvdbId: String,
        type: String
    ): Int? {
        val id = tvdbId.trim()
        if (id.isEmpty() || !id.all { it.isDigit() }) return null
        val normalizedType = TmdbRepository.normalizeMediaType(type)
        if (normalizedType != "series" && normalizedType != "movie") return null
        val numeric = id.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val key = "$normalizedType:$numeric"
        val now = System.currentTimeMillis()
        cachedPositive(context, key, now)?.let { return it }
        if (cachedNegative(context, key, now)) return null

        val mutex = flights.getOrPut(key) { Mutex() }
        return mutex.withLock {
            val lockedNow = System.currentTimeMillis()
            cachedPositive(context, key, lockedNow)?.let { return@withLock it }
            if (cachedNegative(context, key, lockedNow)) return@withLock null

            val remote: TvdbRemoteIds? = if (normalizedType == "movie") {
                runCatching {
                    TvdbApiClient.movieExtrasRaw(context, numeric, background = false)
                }.getOrNull()?.let { data ->
                    parseTvdbSeriesExtras(data, "movie", numeric)?.let { extras ->
                        TvdbRemoteIds(imdbId = extras.remoteImdbId, tmdbId = extras.remoteTmdbId)
                    }
                }
            } else {
                runCatching {
                    TvdbApiClient.seriesRemoteIds(context, numeric, background = false)
                }.getOrNull()
            }

            var tmdbId = remote?.tmdbId?.takeIf { it > 0 }
            if (tmdbId == null) {
                val imdbId = remote?.imdbId?.trim()?.takeIf { it.startsWith("tt") }
                if (!imdbId.isNullOrEmpty()) {
                    tmdbId = runCatching {
                        TmdbRepository.getInstance(context).resolveTmdbId(imdbId, normalizedType)
                    }.getOrNull()?.takeIf { it > 0 }
                }
            }
            if (tmdbId != null) {
                rememberPositive(context, key, tmdbId, lockedNow)
                Log.i(TAG, "tvdb id resolved tvdbId=$numeric tmdbId=$tmdbId")
            } else if (remote != null) {
                rememberNegative(context, key, lockedNow)
            }
            tmdbId
        }
    }
}
