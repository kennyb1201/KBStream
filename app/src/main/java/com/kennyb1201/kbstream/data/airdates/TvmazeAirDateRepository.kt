package com.kennyb1201.kbstream.data.airdates

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheDao
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheEntity
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.memory.evictOldest
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.ConcurrentHashMap
import com.kennyb1201.kbstream.data.runCatchingCancellable

/**
 * Episode air dates from TVmaze, used to correct TMDB's (see
 * [AirDateCorrection] for the rule and the reason).
 *
 * Chosen as the second source because it needs no key and no account - two
 * GETs per show - and because one `shows/{id}/episodes` response covers a
 * show's entire run, so a season premiere is available without a request per
 * season. Lookup is by IMDB id, which the app already resolves for its stream
 * ids (`tmdbRepository.resolveImdbId`), so no new mapping table is needed.
 *
 * Fail-open by construction: every failure path answers an empty map, and an
 * empty map leaves the UI exactly as it is today. A user with no network, a
 * show TVmaze has never heard of, or a TVmaze outage can never make the Detail
 * screen worse than TMDB alone.
 *
 * Constructed by the graph, not fetched from a static accessor: this was one of
 * the first two legacy singletons whose `getInstance` companion could be
 * deleted, because Detail, Home and the calendar all took the repository as a
 * constructor parameter already. The `@Singleton` provider keeps the one-instance
 * guarantee the companion used to make (one memory map, one disk cache, one
 * failure backoff).
 */
class TvmazeAirDateRepository(context: Context) {

    private val moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private val api: TvmazeApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(BaseHttpClient.get())
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(TvmazeApiService::class.java)
    }

    private val database by lazy { WatchHistoryDatabase.getInstance(context) }
    private val cacheDao: TmdbJsonCacheDao by lazy { database.tmdbJsonCacheDao() }

    private val datesJsonAdapter: JsonAdapter<Map<String, String>> by lazy {
        moshi.adapter(
            Types.newParameterizedType(
                Map::class.java,
                String::class.java,
                String::class.java
            )
        )
    }

    // imdb id -> (fetchedAt, dates). ConcurrentHashMap: several Detail screens
    // and the Home enrichment path can ask for different shows at once.
    // Capped: the Upcoming rail fans out over every show in Continue Watching,
    // and the process is long-lived, so an unbounded map would hold a run of
    // air dates for every title ever browsed. Same eviction rule as the TMDB
    // caches (data.memory.evictOldest), oldest-fetched dropped first.
    private val memoryCache =
        ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()

    /**
     * Caps in-flight requests across every caller. The Upcoming rail fans out
     * over all of its shows at once and each show costs two calls, so without
     * this a full rail could trip the source's per-IP rate limit and turn a
     * correction into a pile of failed lookups.
     */
    private val limiter = Semaphore(permits = MAX_CONCURRENT_REQUESTS)

    /** Background revalidation scope (F3.1, smoothness round 2). */
    private val revalidateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Shows whose stale answer is being revalidated right now. */
    private val revalidating = ConcurrentHashMap.newKeySet<String>()

    /** IMDb id -> TVmaze show id, persisted so a cold start skips /lookup. */
    private val showIdMemory = ConcurrentHashMap<String, Int>()

    /** IMDb id -> negative verdict (no match / ended null-air) with its stamp. */
    private val negativeMemory = ConcurrentHashMap<String, Pair<Long, String>>()

    /** Single-flight per IMDb id: tt/tmdb twins share one fetch. */
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Map<String, String>>>()

    private val _updates = MutableSharedFlow<String>(extraBufferCapacity = 64)

    /** Emits an IMDB id when a background revalidation changed its dates. */
    val updates = _updates.asSharedFlow()

    /**
     * When the last fetch failed, or 0 (2026-11-21, rule 3).
     *
     * The Upcoming rail asks for every show in Continue Watching, and a screen
     * that redraws asks again: without this a network fault was re-paid by every
     * caller, once per show, for as long as it lasted. In-memory on purpose -
     * the failure is this process's, and a new process is entitled to try once.
     */
    @Volatile
    private var lastFailureAtMs = 0L

    /**
     * Every episode air date this source knows for [imdbId], keyed
     * `"season:episode"` -> `yyyy-MM-dd` (see [AirDateCorrection.episodeKey]).
     *
     * Returns an empty map when the show is unknown to the source, when
     * [imdbId] isn't an IMDB id - and when the network fails AND nothing was ever
     * read for the show. A failure with a last known answer serves that answer
     * instead (rule 2, 2026-11-21).
     */
    suspend fun episodeAirDates(imdbId: String): Map<String, String> =
        withContext(Dispatchers.IO) {
            val id = imdbId.trim()
            // Lookup is by IMDB id only; a "tmdb:1413"-style parent id has to
            // be resolved by the caller.
            if (!id.startsWith("tt", ignoreCase = true)) return@withContext emptyMap()

            val now = System.currentTimeMillis()

            // The last good answer, kept even when it is past its TTL: rule 2
            // (2026-11-21) is that a failed refresh serves it instead of
            // nothing. Before this, a stale-then-offline screen drew a show's
            // episodes with no corrections at all while the answer it had read
            // an hour earlier sat in the same cache.
            var lastKnown: Map<String, String>? = null
            var staleToServe: Map<String, String>? = null

            memoryCache[id]?.let { (fetchedAt, dates) ->
                lastKnown = dates
                // A miss is cached too, but far more briefly: a show TVmaze is
                // missing today can be added tomorrow, and the negative answer
                // is only there to stop a stuck screen retrying in a loop.
                val ttl = if (dates.isEmpty()) MISS_TTL_MS else TTL_MS
                if (now - fetchedAt < ttl) return@withContext dates
                staleToServe = dates
            }

            val diskKey = DISK_KEY_PREFIX + id
            runCatchingCancellable { cacheDao.getByKey(diskKey) }.getOrNull()?.let { row ->
                runCatching { datesJsonAdapter.fromJson(row.json) }
                    .getOrNull()
                    ?.let { dates ->
                        if (lastKnown == null) lastKnown = dates
                        if (now - row.updatedAt < diskTtlFor(id)) {
                            memoryCache[id] = now to dates
                            evictOldest(memoryCache, { it.first }, MAX_MEMORY_ENTRIES)
                            return@withContext dates
                        }
                        if (staleToServe == null) staleToServe = dates
                    }
            }

            // F3.1 (smoothness round 2): a stale answer is served at once and
            // revalidated in the background, paced by the limiter. The next
            // caller sees the fresh answer; [updates] tells a screen to repaint.
            staleToServe?.let { stale ->
                scheduleRevalidation(id)
                return@withContext stale
            }

            // F3.2 (smoothness round 2): a persisted negative verdict skips the
            // network until its TTL expires.
            negativeMemory[id]?.let { (at, kind) ->
                if (now - at < negativeTtlFor(kind)) return@withContext emptyMap()
                negativeMemory.remove(id)
            }
            runCatchingCancellable { cacheDao.getByKey(NEGATIVE_KEY_PREFIX + id) }
                .getOrNull()
                ?.let { row ->
                    val kind = row.json.trim()
                    if (now - row.updatedAt < negativeTtlFor(kind)) {
                        negativeMemory[id] = row.updatedAt to kind
                        return@withContext emptyMap()
                    }
                }

            // Rule 3: a failed read backs off (minutes), so a screen that keeps
            // asking does not re-fire the same fan-out. The park is TVmaze's own
            // instruction; this clock is ours, for the failures that carry no
            // instruction at all (a timeout, a 5xx).
            val failedAgo = now - lastFailureAtMs
            if (lastFailureAtMs > 0L && failedAgo < FAILURE_BACKOFF_MS) {
                return@withContext lastKnown ?: emptyMap()
            }

            // Single-flight by IMDb id: concurrent callers (including tt/tmdb
            // twins that resolved to the same id) share one fetch.
            inFlight[id]?.let { pending -> return@withContext pending.await() }
            val deferred = CompletableDeferred<Map<String, String>>()
            inFlight.putIfAbsent(id, deferred)?.let { pending ->
                return@withContext pending.await()
            }

            val outcome = try {
                runCatchingCancellable { limiter.withPermit { fetch(id) } }
                    .onFailure { error ->
                        Log.i(
                            "KBStream",
                            "tvmaze air dates unavailable for $id: ${error.message}"
                        )
                    }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                inFlight.remove(id)
                deferred.complete(emptyMap())
                throw cancellation
            }
            // Memory follows the same rule the DISK half below already spells
            // out: a FAILED fetch is not a show with no air dates, and caching it
            // as one cost that show its date corrections for the full miss TTL.
            // Only an ANSWERED empty map is a genuine miss.
            if (outcome.isFailure) {
                lastFailureAtMs = now
                inFlight.remove(id)
                deferred.complete(lastKnown ?: emptyMap())
                return@withContext lastKnown ?: emptyMap()
            }
            lastFailureAtMs = 0L
            val fetched = outcome.getOrDefault(emptyMap())

            memoryCache[id] = now to fetched
            evictOldest(memoryCache, { it.first }, MAX_MEMORY_ENTRIES)

            // Only real data is written to disk. Persisting an empty answer for
            // a week would pin a missing show as "no dates" long after it
            // appeared.
            if (fetched.isNotEmpty()) {
                runCatchingCancellable {
                    cacheDao.upsert(
                        TmdbJsonCacheEntity(
                            key = diskKey,
                            json = datesJsonAdapter.toJson(fetched),
                            updatedAt = now
                        )
                    )
                }
            }

            inFlight.remove(id)
            deferred.complete(fetched)
            fetched
        }

    /**
     * Revalidates one stale show in the background. Single-flight per show;
     * the shared limiter paces the requests and a per-row jittered expiry
     * spreads the herd across days.
     */
    private fun scheduleRevalidation(id: String) {
        if (!revalidating.add(id)) return
        revalidateScope.launch {
            try {
                val now = System.currentTimeMillis()
                val failedAgo = now - lastFailureAtMs
                if (lastFailureAtMs > 0L && failedAgo < FAILURE_BACKOFF_MS) return@launch
                val outcome = runCatchingCancellable { limiter.withPermit { fetch(id) } }
                if (outcome.isFailure) {
                    lastFailureAtMs = System.currentTimeMillis()
                    return@launch
                }
                lastFailureAtMs = 0L
                val fetched = outcome.getOrDefault(emptyMap())
                val previous = memoryCache[id]?.second
                val at = System.currentTimeMillis()
                memoryCache[id] = at to fetched
                evictOldest(memoryCache, { it.first }, MAX_MEMORY_ENTRIES)
                if (fetched.isNotEmpty()) {
                    runCatchingCancellable {
                        cacheDao.upsert(
                            TmdbJsonCacheEntity(
                                key = DISK_KEY_PREFIX + id,
                                json = datesJsonAdapter.toJson(fetched),
                                updatedAt = at
                            )
                        )
                    }
                }
                if (fetched != previous) _updates.tryEmit(id)
            } finally {
                revalidating.remove(id)
            }
        }
    }

    /** Per-row jittered disk expiry so revalidation does not thunder-herd. */
    private fun diskTtlFor(id: String): Long {
        val hash = id.hashCode().toLong() and 0x7fffffffL
        return DISK_TTL_MS + (hash % DISK_TTL_JITTER_MS)
    }

    private suspend fun fetch(imdbId: String): Map<String, String> {
        val showId = resolveShowId(imdbId)
        if (showId == null) {
            recordNegative(imdbId, NEGATIVE_NO_MATCH)
            return emptyMap()
        }

        val episodes = api.episodes(showId)
        val dates = HashMap<String, String>()
        for (episode in episodes) {
            val season = episode.season ?: continue
            val number = episode.number ?: continue
            val airDate = episode.airDate?.trim().orEmpty()
            if (airDate.isEmpty()) continue
            dates[AirDateCorrection.episodeKey(season, number)] = airDate
        }
        if (dates.isEmpty()) {
            // Ended / null-air show: skip it until the TTL or a new signal.
            recordNegative(imdbId, NEGATIVE_ENDED_NULL_AIR)
        }
        return dates
    }

    /** Persisted IMDb -> TVmaze show id, with a lookup only on a miss. */
    private suspend fun resolveShowId(imdbId: String): Int? {
        showIdMemory[imdbId]?.let { return it }
        val key = SHOW_ID_KEY_PREFIX + imdbId
        runCatchingCancellable { cacheDao.getByKey(key) }.getOrNull()?.let { row ->
            val cached = row.json.trim().toIntOrNull()
            if (cached != null && cached > 0) {
                showIdMemory[imdbId] = cached
                return cached
            }
        }
        val lookedUp = api.lookupShow(imdbId).id ?: return null
        showIdMemory[imdbId] = lookedUp
        runCatchingCancellable {
            cacheDao.upsert(
                TmdbJsonCacheEntity(
                    key = key,
                    json = lookedUp.toString(),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        return lookedUp
    }

    private suspend fun recordNegative(imdbId: String, kind: String) {
        val at = System.currentTimeMillis()
        negativeMemory[imdbId] = at to kind
        runCatchingCancellable {
            cacheDao.upsert(
                TmdbJsonCacheEntity(
                    key = NEGATIVE_KEY_PREFIX + imdbId,
                    json = kind,
                    updatedAt = at
                )
            )
        }
    }

    private fun negativeTtlFor(kind: String): Long =
        if (kind == NEGATIVE_ENDED_NULL_AIR) ENDED_NULL_AIR_TTL_MS else NO_MATCH_TTL_MS

    companion object {

        // No key: TVmaze's read API is open to anyone.
        private const val BASE_URL = "https://api.tvmaze.com/"

        private const val DISK_KEY_PREFIX = "tvmaze:eps:"
        private const val SHOW_ID_KEY_PREFIX = "tvmaze:showid:"
        private const val NEGATIVE_KEY_PREFIX = "tvmaze:neg:"
        private const val NEGATIVE_NO_MATCH = "no-match"
        private const val NEGATIVE_ENDED_NULL_AIR = "ended-null-air"
        private const val NO_MATCH_TTL_MS = 24L * 60L * 60L * 1000L
        private const val ENDED_NULL_AIR_TTL_MS = 7L * 24L * 60L * 60L * 1000L

        /** In-flight request cap (each show costs two calls). */
        private const val MAX_CONCURRENT_REQUESTS = 3

        /**
         * How long a failed read keeps the next caller away (2026-11-21).
         *
         * Longer than a screen redraw, far shorter than the TTL: a fault costs
         * one fetch per show per window rather than one per caller.
         */
        private const val FAILURE_BACKOFF_MS = 5L * 60L * 1000L

        /**
         * How long a fetched run may be trusted. Air dates for episodes that
         * have already aired do not change, so this only governs how quickly a
         * NEWLY announced date shows up - hours, not days.
         */
        private const val TTL_MS = 6L * 60L * 60L * 1000L

        private const val DISK_TTL_MS = 7L * 24L * 60L * 60L * 1000L

        /** Extra per-row expiry spread (F3.1): up to two days of jitter. */
        private const val DISK_TTL_JITTER_MS = 2L * 24L * 60L * 60L * 1000L

        private const val MISS_TTL_MS = 30L * 60L * 1000L

        /** Bound so a long browsing session cannot grow the map without end. */
        private const val MAX_MEMORY_ENTRIES = 512
    }
}
