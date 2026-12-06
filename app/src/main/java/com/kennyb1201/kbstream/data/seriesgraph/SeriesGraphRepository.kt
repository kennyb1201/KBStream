package com.kennyb1201.kbstream.data.seriesgraph

import android.app.Application
import android.util.Log
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheDao
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheEntity
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.memory.evictOldest
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * SeriesGraph's episode scores for a show: every season in one answer.
 *
 * Two figures per episode - IMDb's score and MyAnimeList's - so the Detail
 * page gets its fallback where TMDB's `vote_average` is null (a special, a
 * brand-new episode, some anime) and anime episodes get the MAL score the
 * title-level strip cannot provide per episode. It is preferred over
 * [com.kennyb1201.kbstream.data.omdb.OmdbRepository] because it needs no key
 * the viewer has to supply, it is per episode rather than per awards string,
 * and one request covers the whole show - but it is an unofficial endpoint, so
 * it is cached and bounded exactly like the other metadata reads:
 *
 *  - **It never throws.** No TMDB id, no network, a 4xx/5xx, a changed payload
 *    or an empty show all answer an empty map. Empty is always a no-op: the
 *    cards show what TMDB gave them, and the OMDb leg still gets its turn.
 *  - **One request per show, cached in memory and on disk.** The payload is the
 *    whole show, so a season walk costs nothing extra; the disk row lives in the
 *    shared `tmdb_json_cache` table under `seriesgraph:show:` and keeps
 *    SeriesGraph's own JSON, so the parse stays in
 *    [seriesGraphScoresBySeason].
 *  - **A failed refresh serves the last known scores** and backs off for five
 *    minutes, so an offline screen does not hammer a third party for every
 *    season chip pressed.
 */
class SeriesGraphRepository internal constructor(
    private val apiProvider: () -> SeriesGraphApi,
    private val cacheProvider: () -> TmdbJsonCacheDao,
) {

    /**
     * Production entry point. Providers rather than instances so the Retrofit
     * stack is built on first use inside [scoresForShow]'s IO dispatcher, not
     * on the main thread that constructs the ViewModel.
     */
    @Inject constructor(app: Application) : this(
        apiProvider = { sharedApi },
        cacheProvider = { WatchHistoryDatabase.getInstance(app).tmdbJsonCacheDao() },
    )

    // "<tmdb id>" -> (fetchedAt, both score maps). Bounded like every other
    // cache in the data layer, oldest-fetched dropped first.
    private val memoryCache = ConcurrentHashMap<String, Pair<Long, SeriesGraphScores>>()

    /** When the last request failed, or 0 (same rule as the OMDb cache). */
    @Volatile
    private var lastFailureAtMs = 0L

    /**
     * Every episode score SeriesGraph has for [tmdbId], filed by TMDB season and
     * episode number (see [SeriesGraphScores]). Never throws; an empty result is
     * the ordinary "nothing to add" answer.
     */
    suspend fun scoresForShow(tmdbId: Int): SeriesGraphScores =
        withContext(Dispatchers.IO) {
            if (tmdbId <= 0) return@withContext EMPTY

            val now = System.currentTimeMillis()
            val cacheKey = tmdbId.toString()

            var lastKnown: SeriesGraphScores = EMPTY

            memoryCache[cacheKey]?.let { (fetchedAt, scores) ->
                lastKnown = scores
                if (now - fetchedAt < TTL_MS) return@withContext scores
            }

            val diskKey = DISK_KEY_PREFIX + cacheKey
            runCatchingCancellable { cacheProvider().getByKey(diskKey) }.getOrNull()?.let { row ->
                val cached = runCatching { payloadAdapter.fromJson(row.json) }
                    .getOrNull()
                    ?.let(::seriesGraphScoresBySeason)
                    ?: EMPTY
                if (lastKnown.isEmpty) lastKnown = cached
                if (now - row.updatedAt < TTL_MS) {
                    memoryCache[cacheKey] = row.updatedAt to cached
                    evictOldest(memoryCache, { it.first }, MAX_MEMORY_ENTRIES)
                    return@withContext cached
                }
            }

            if (lastFailureAtMs > 0L && now - lastFailureAtMs < FAILURE_BACKOFF_MS) {
                return@withContext lastKnown
            }

            val outcome = runCatchingCancellable {
                val payload = apiProvider().getSeasonRatings(tmdbId)
                payloadAdapter.toJson(payload) to seriesGraphScoresBySeason(payload)
            }
                .onFailure { error ->
                    // Worth a line: an unofficial endpoint changing shape would
                    // otherwise be invisible, and this read has no UI of its own.
                    Log.i(
                        "KBStream",
                        "seriesgraph ratings unavailable for tmdb=$tmdbId: ${error.message}"
                    )
                }

            if (outcome.isFailure) {
                lastFailureAtMs = now
                return@withContext lastKnown
            }

            lastFailureAtMs = 0L
            val (json, scores) = outcome.getOrThrow()

            memoryCache[cacheKey] = now to scores
            evictOldest(memoryCache, { it.first }, MAX_MEMORY_ENTRIES)

            // A show with no scores is not written to disk: it would spend a row
            // to remember a non-answer. It IS remembered in memory for this
            // session, so a season walk does not re-ask.
            if (!scores.isEmpty) {
                runCatchingCancellable {
                    cacheProvider().upsert(
                        TmdbJsonCacheEntity(key = diskKey, json = json, updatedAt = now)
                    )
                }
            }

            scores
        }

    companion object {

        /** What a show with no answers at all resolves to. */
        private val EMPTY = SeriesGraphScores(emptyMap(), emptyMap())

        /** Namespaces this cache inside the shared `tmdb_json_cache` table. */
        private const val DISK_KEY_PREFIX = "seriesgraph:show:"

        /**
         * How long an answer may be trusted. Shorter than the OMDb awards TTL:
         * an airing season gains episodes while it is still being watched, and
         * six hours is long enough that a season walk spends one request while
         * short enough that tonight's episode is scored by tomorrow's opening.
         */
        private const val TTL_MS = 6L * 60L * 60L * 1000L

        /** Bound so a long browsing session cannot grow the map without end. */
        private const val MAX_MEMORY_ENTRIES = 64

        /** How long a failed request keeps the next caller away. */
        private const val FAILURE_BACKOFF_MS = 5L * 60L * 1000L

        /**
         * Reads and writes SeriesGraph's own JSON for the disk cache, so a
         * payload change reaches [seriesGraphScoresBySeason] rather than a
         * second wire model.
         */
        private val payloadAdapter: JsonAdapter<List<SeriesGraphSeason>> by lazy {
            Moshi.Builder()
                .addLast(KotlinJsonAdapterFactory())
                .build()
                .adapter(
                    Types.newParameterizedType(List::class.java, SeriesGraphSeason::class.java)
                )
        }

        // Built on first use, shared by every instance: one Retrofit stack for
        // the process. The client installs no logging interceptor.
        private val sharedApi: SeriesGraphApi by lazy {
            seriesGraphRetrofitApi(BaseHttpClient.get())
        }
    }
}
