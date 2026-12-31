package com.kennyb1201.kbstream.data.tmdb

import android.content.Context
import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheDao
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheEntity
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.memory.evictOldest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import okhttp3.Request

/**
 * Resolves transparent TMDB logos and clean title-free backdrops for the Home Hero.
 * Results are cached in memory (session) and on disk (shared tmdb_json_cache Room
 * table), so re-showing an item in the hero is instant and never re-hits the
 * network. The blocking OkHttp call is dispatched to Dispatchers.IO.
 *
 * Resolves are independent of each other: the cache lock is never held across a
 * fetch, so a background rail prefetch cannot serialize — and therefore delay —
 * the foreground hero that a just-opened screen is waiting on. Duplicate
 * concurrent resolves of the same title share one request.
 */
class TmdbHeroArtworkRepository @Inject constructor(
    @ApplicationContext context: Context
) {
    // Heavyweight and deliberately lazy: this repository is constructed during
    // the first composition (HomeViewModel), so building Moshi inline put its
    // reflection setup in front of the first frame. warmUpReflectionStack()
    // forces it on IO instead — the same pattern, for the same reason, as
    // TmdbRepository.
    private val moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    /**
     * The process-wide, per-host-cap-raised TMDB client (shared with
     * TmdbRepository), behind the SAME gate the repository's Retrofit service
     * goes through (F1, spec 2026-11-30).
     *
     * Reusing that client matters here too: a hero-artwork fetch after ANY other
     * TMDB call (rails, detail, prefetch) rides an already-warm TLS session
     * instead of paying its own cold handshake on a private client, and it is
     * not stuck in the base client's 5-per-host queue behind the rails prefetch.
     *
     * This path builds its request by hand, so it was the one route a
     * Retrofit-level rule could miss - and the one the spec calls out. Routing
     * `newCall` through [tmdbCallFactory] means a parked bucket refuses here
     * too, and the `/images` request is counted as `heroImages` rather than
     * being invisible to the leg line.
     */
    private val gatedCallFactory get() = tmdbCallFactory

    private val imagesAdapter by lazy {
        moshi.adapter(TmdbImagesResponse::class.java)
    }
    private val artworkAdapter by lazy {
        moshi.adapter(HeroArtwork::class.java)
    }

    private val tmdbJsonCacheDao: TmdbJsonCacheDao? by lazy {
        WatchHistoryDatabase.getInstance(context.applicationContext).tmdbJsonCacheDao()
    }

    init {
        TmdbLanguage.configure(context)
        warmUpReflectionStack()
    }

    /**
     * Forces this class's heavyweight lazies (Moshi's reflection setup, the two
     * adapters and the Room DAO) off the main thread.
     *
     * Lazy alone would have moved this work rather than removed it from the
     * cold-start path: "first use" is the Home hero asking for artwork while
     * the screen is being composed, so the stack would still have been built on
     * the main thread — just later. Priming on IO is what actually gets it off
     * the frame.
     *
     * A main-thread caller that beats this still blocks on a lazy's lock for
     * the remainder of the work — exactly what it would have paid inline — so
     * the change can never be worse, only usually much better.
     */
    private fun warmUpReflectionStack() {
        BackgroundWork.launch {
            runCatching {
                // Passing each lazy to listOf() is what forces it; the result
                // is discarded, which is why it is not assigned to anything.
                listOf(
                    moshi,
                    imagesAdapter,
                    artworkAdapter,
                    tmdbJsonCacheDao
                )
            }
        }
    }

    // Guards the caches and [inFlight] only — never the network call. See
    // resolve() for why that distinction matters.
    private val mutex = Mutex()

    // In-flight fetches, keyed the same way as the caches: a second resolve
    // for a key already being fetched awaits this deferred instead of firing a
    // duplicate request.
    private val inFlight = HashMap<String, CompletableDeferred<HeroArtwork?>>()

    // Caps concurrent artwork fetches. Enough that a prefetch plus the hero's
    // own resolve never queue behind each other, small enough that warming a
    // rail cannot flood TMDB.
    private val fetchSemaphore = Semaphore(permits = MAX_CONCURRENT_FETCHES)

    /**
     * Every answer this process has given, keyed like the caches, for a reader
     * with no time to wait (spec 2026-12-11, F1).
     *
     * [resolve] is the right call and a suspend one: at a hero switch its
     * cache read still travels through the mutex, the disk DAO and the resolve
     * chain the switch is waiting for. The hero needs the URL it could already
     * know on the settle frame, so every answer is also filed here - a plain
     * concurrent map, no lock, no I/O - and [peek] is that read. A miss is
     * simply "resolve as usual".
     */
    private val publishedArt = ConcurrentHashMap<String, HeroArtwork>()

    // fetchedAt -> artwork, keyed by "<mediaType>:<tmdbId>". Capped: an
    // evening of browsing resolves hundreds of heroes, and an unbounded
    // map kept every one of them alive for the whole process. Over the cap
    // we drop expired entries first, then the oldest-fetched remainder.
    private val memoryCache = HashMap<String, Pair<Long, HeroArtwork>>()

    suspend fun resolve(
        id: String,
        type: String,
        tmdbId: Int?
    ): HeroArtwork? {
        if (BuildConfig.TMDB_API_KEY.isBlank()) return null

        // Read BEFORE the id: a resolve that bails out on a missing id still has
        // a media type, and the diagnostics line for it is the one that says the
        // request never happened (see HeroArtTrace).
        val mediaType = heroMediaType(type)

        val resolvedTmdbId = tmdbId ?: when {
            id.startsWith("tmdb:", ignoreCase = true) ->
                id.substringAfter(":").toIntOrNull()
            else -> null
        }
        if (resolvedTmdbId == null) {
            HeroArtTrace.record(
                tmdbId = null,
                mediaType = mediaType,
                logo = false,
                layer = HeroArtTrace.Layer.NONE
            )
            return null
        }

        val key = "${TmdbLanguage.cacheTag()}:$mediaType:$resolvedTmdbId"
        val now = System.currentTimeMillis()
        // F1.2 (spec 2026-11-30): while TMDB has told us to wait, a cached
        // answer serves however old it is - a hero must not go text-only because
        // the leg is parked. The fetch below is refused by the gate, so a miss
        // still answers null.
        val parked = tmdbReadParked(now)

        // Cache reads and in-flight registration run under the lock; the
        // network fetch runs OUTSIDE it. Holding the mutex across
        // fetchFromNetwork (the previous shape) serialized every hero-artwork
        // lookup in the process: the rails prefetch queues up to 120 of them,
        // so the hero on a freshly opened screen had to wait for the whole
        // queue to drain before its own one-line fetch could even start. That
        // is what made Detail and other screens feel slow right after Home.
        var inFlightResult: CompletableDeferred<HeroArtwork?>? = null
        var fetchDeferred: CompletableDeferred<HeroArtwork?>? = null

        mutex.withLock {
            // In-memory cache (fast path for the current session).
            memoryCache[key]?.let { (fetchedAt, artwork) ->
                if (parked || now - fetchedAt < MEMORY_CACHE_TTL_MS) {
                    HeroArtTrace.record(
                        tmdbId = resolvedTmdbId,
                        mediaType = mediaType,
                        logo = !artwork.logoUrl.isNullOrBlank(),
                        layer = HeroArtTrace.Layer.MEMORY
                    )
                    return published(key, artwork)
                }
                memoryCache.remove(key)
            }

            // Artwork Detail already fetched rides ahead of the disk row: it is
            // newer than a persisted answer, and reading it here is what turns
            // "open Detail, then focus it" into no `/images` call at all.
            seededArtwork[key]?.let { (seededAt, artwork) ->
                if (parked || now - seededAt < MEMORY_CACHE_TTL_MS) {
                    seededArtwork.remove(key)
                    memoryCache[key] = now to artwork
                    HeroArtTrace.record(
                        tmdbId = resolvedTmdbId,
                        mediaType = mediaType,
                        logo = !artwork.logoUrl.isNullOrBlank(),
                        layer = HeroArtTrace.Layer.MEMORY
                    )
                    return published(key, artwork)
                }
                seededArtwork.remove(key)
            }

            // Disk cache so resolved artwork survives restarts.
            val diskCached = runCatchingCancellable {
                tmdbJsonCacheDao?.getByKey(DISK_KEY_PREFIX + key)
            }.getOrNull()

            // A backdrop-only answer may not pin the LOGO question for a month.
            //
            // The entry is a resolved artwork, not a response, so a resolve that
            // raced an empty or slow images payload used to stand as the title's
            // permanent answer - Detail showed the logo the whole time, because
            // Detail never reads this cache (Kenny's MobLand case, 2026-10-23).
            // The backdrop is still worth the full month, so a logo-less entry
            // is kept and served for its backdrop inside a short negative TTL,
            // and then re-asked: 24 hours is long enough to cost one request a
            // day and short enough that a bad resolve cannot outlive the night.
            if (diskCached != null) {
                val ageMs = now - diskCached.updatedAt
                if (parked || ageMs < DISK_CACHE_TTL_MS) {
                    val parsed = runCatching {
                        artworkAdapter.fromJson(diskCached.json)
                    }.getOrNull()

                    if (parsed != null) {
                        val hasLogo = !parsed.logoUrl.isNullOrBlank()
                        val ttl = if (hasLogo) DISK_CACHE_TTL_MS else LOGO_MISS_TTL_MS
                        if (parked || ageMs < ttl) {
                            memoryCache[key] = now to parsed
                            HeroArtTrace.record(
                                tmdbId = resolvedTmdbId,
                                mediaType = mediaType,
                                logo = hasLogo,
                                layer = HeroArtTrace.Layer.DISK
                            )
                            return published(key, parsed)
                        }
                    }
                }
            }

            // Parked, and no cached answer: the gate would refuse the request,
            // so answer null here rather than register an in-flight fetch that
            // cannot fetch (F1.2: a parked miss performs zero network calls).
            if (parked) {
                HeroArtTrace.record(
                    tmdbId = resolvedTmdbId,
                    mediaType = mediaType,
                    logo = false,
                    layer = HeroArtTrace.Layer.NONE
                )
                return null
            }

            // Another caller is already fetching this exact key: share its
            // result instead of firing a duplicate request.
            inFlight[key]?.let { pending ->
                inFlightResult = pending
                return@withLock
            }

            val deferredToRegister = CompletableDeferred<HeroArtwork?>()
            fetchDeferred = deferredToRegister
            inFlight[key] = deferredToRegister
        }

        inFlightResult?.let { pending -> return pending.await() }

        val deferred = requireNotNull(fetchDeferred)

        val artwork = try {
            // Blocking OkHttp, so off the main thread; bounded by a semaphore
            // so a background prefetch cannot starve the foreground resolve.
            withContext(Dispatchers.IO) {
                fetchSemaphore.withPermit {
                    runCatching {
                        fetchFromNetwork(mediaType, resolvedTmdbId)
                    }.getOrNull()
                }
            }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            abandonFetch(key, deferred)
            throw cancellation
        }

        val fetchedAt = System.currentTimeMillis()
        try {
            mutex.withLock {
                if (artwork != null) {
                    memoryCache[key] = fetchedAt to artwork
                    pruneMemoryCache(fetchedAt)
                }
                // Complete before dropping the in-flight marker, so a resolve that
                // arrives between the two sees the cache and never double-fetches.
                deferred.complete(artwork)
                inFlight.remove(key)
            }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            // Cancelled while WAITING for the lock (the fetch is already done):
            // without this the registered deferred was never completed and its
            // inFlight entry never removed, so every later resolve for this key
            // awaited it forever.
            abandonFetch(key, deferred)
            throw cancellation
        }

        HeroArtTrace.record(
            tmdbId = resolvedTmdbId,
            mediaType = mediaType,
            logo = !artwork?.logoUrl.isNullOrBlank(),
            layer = HeroArtTrace.Layer.NETWORK
        )

        if (artwork != null) {
            published(key, artwork)
            runCatchingCancellable {
                tmdbJsonCacheDao?.upsert(
                    TmdbJsonCacheEntity(
                        key = DISK_KEY_PREFIX + key,
                        json = artworkAdapter.toJson(artwork),
                        updatedAt = fetchedAt
                    )
                )
            }
        }

        return artwork
    }

    /**
     * The URL this process already resolved for this title, with no suspend and
     * no I/O (spec 2026-12-11, F1). Null when it has never answered.
     */
    fun peek(type: String, tmdbId: Int?): HeroArtwork? {
        val id = tmdbId ?: return null
        if (id <= 0) return null
        return publishedArt["${TmdbLanguage.cacheTag()}:${heroMediaType(type)}:$id"]
    }

    /** Files an answer for [peek]; see [publishedArt]. */
    private fun published(key: String, artwork: HeroArtwork?): HeroArtwork? {
        if (artwork != null &&
            (!artwork.backdropUrl.isNullOrBlank() || !artwork.logoUrl.isNullOrBlank())
        ) {
            if (publishedArt.size >= PUBLISHED_MAX_ENTRIES) publishedArt.clear()
            publishedArt[key] = artwork
        }
        return artwork
    }

    /**
     * Releases an abandoned fetch's slot, un-cancellably.
     *
     * The cleanup itself suspends on the same mutex, and this runs from a
     * CANCELLATION handler - where a plain withLock would throw at once and
     * leave the map entry and the deferred exactly as they were.
     */
    private suspend fun abandonFetch(
        key: String,
        deferred: CompletableDeferred<HeroArtwork?>
    ) {
        withContext(kotlinx.coroutines.NonCancellable) {
            mutex.withLock { inFlight.remove(key) }
            // Unblock anyone sharing this fetch with a miss rather than a
            // cancellation they did not ask for.
            deferred.complete(null)
        }
    }

    private fun fetchFromNetwork(
        mediaType: String,
        tmdbId: Int
    ): HeroArtwork? {

        // English + untagged images only. The hero is the largest art on screen,
        // so non-English art cannot be missed: before the filter the backdrop
        // was just the first entry in TMDB's list -- often a foreign release's
        // artwork with its own title burned in.
        //
        // `null` is kept in the REQUEST only for BACKDROPS: for those it means
        // "no language set", which is what 99% of backdrops are, and a textless
        // backdrop is exactly what the hero wants under its clearlogo. It is
        // NOT kept for LOGOS below -- see the logo pick for why a `null` logo is
        // an unset-language wordmark and not a safe English one.
        val url = "https://api.themoviedb.org/3/$mediaType/$tmdbId/images" +
            "?api_key=${BuildConfig.TMDB_API_KEY}" +
            "&include_image_language=${TmdbLanguage.imageLanguage()}"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        return runCatching {
            gatedCallFactory.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null

                val json = response.body?.string().orEmpty()
                val images = imagesAdapter.fromJson(json) ?: return@use null
                heroArtworkFromImages(images)
            }
        }.getOrNull()
    }

    // internal, not private: Moshi's generator refuses to emit an adapter for
    // a private type (the generated adapter is a separate file and has to be
    // able to name it), and these two are the only wire models in the app
    // that were declared private.
    @JsonClass(generateAdapter = true)
    internal data class TmdbImagesResponse(
        val backdrops: List<TmdbImage> = emptyList(),
        val logos: List<TmdbImage> = emptyList()
    )

    @JsonClass(generateAdapter = true)
    internal data class TmdbImage(
        @Json(name = "file_path") val filePath: String? = null,
        @Json(name = "iso_639_1") val iso6391: String? = null,
        @Json(name = "vote_average") val voteAverage: Double? = null,
        val width: Int? = null
    )

    companion object {
        private const val MEMORY_CACHE_TTL_MS = 12L * 60L * 60L * 1000L
        private const val DISK_CACHE_TTL_MS = 30L * 24L * 60L * 60L * 1000L

        /**
         * How long an entry with NO logo may answer for its backdrop only.
         *
         * This cache stores the RESOLVED artwork, so a resolve that raced an
         * empty or slow images payload used to be this title's answer for a
         * month: the hero fell back to plain text on every visit while Detail -
         * which does not read this cache - showed the wordmark TMDB plainly has.
         * A day is the compromise: the backdrop it did fetch stays useful, and
         * the logo question is asked again while the viewer still remembers the
         * title.
         */
        private const val LOGO_MISS_TTL_MS = 24L * 60L * 60L * 1000L

        // Bumped from "hero_artwork:" when the language filter landed, again to
        // "hero_artwork_enlogo:" when the logo pick stopped falling back to
        // TMDB's `null` (unset-language) wordmarks, and now to
        // "hero_artwork_logo2:" because that second version still PERSISTED
        // logo-less answers for 30 days - so every title whose resolve raced an
        // empty logos payload was pinned wordmark-free until the month turned.
        // This cache stores the RESOLVED URL and is keyed BY prefix, so a bump
        // drops every standing entry at once; the short negative TTL above is
        // what stops the next bad resolve from doing the same thing again.
        private const val DISK_KEY_PREFIX = "hero_artwork_logo2:"
        private const val MEMORY_CACHE_MAX_ENTRIES = 128

        /** Files [peek] may hold; a clear is cheap and never wrong. */
        private const val PUBLISHED_MAX_ENTRIES = 256

        /** Concurrent artwork fetches (prefetch + foreground hero together). */
        private const val MAX_CONCURRENT_FETCHES = 6

        /**
         * Artwork a detail response already carried, waiting for a hero resolve.
         *
         * Detail's `images` append and the hero's `/images` request ask TMDB the
         * same question; without this, opening a title and then showing it in
         * the hero paid for that answer twice. Process-wide because Detail and
         * the hero own different repository instances. Bounded like the instance
         * cache; a stale seed is simply dropped and the network path answers.
         */
        private val seededArtwork = ConcurrentHashMap<String, Pair<Long, HeroArtwork>>()
        private const val SEEDED_ARTWORK_MAX_ENTRIES = 128

        /** The hero's media-type spelling, shared by seeded and live resolves. */
        private fun heroMediaType(type: String): String = when (type.lowercase()) {
            "series", "show", "tv" -> "tv"
            else -> "movie"
        }

        /** Textless backdrop + English wordmark, from either wire model. */
        private fun heroArtworkFromImages(images: TmdbImagesResponse): HeroArtwork {
            val backdrop = images.backdrops
                .filter { !it.filePath.isNullOrBlank() }
                .sortedWith(
                    compareByDescending<TmdbImage> { it.iso6391 == null }
                        .thenByDescending { it.iso6391 == "en" }
                        .thenByDescending { it.voteAverage ?: 0.0 }
                        .thenByDescending { it.width ?: 0 }
                )
                .firstOrNull()
                ?.filePath
                ?.let { TmdbRepository.BACKDROP_BASE + it }

            // The English wordmark, and NOTHING else: no `null` fallback.
            // TMDB's `null` means "language not set" (the default value it
            // assigns on upload), so a `null` logo is an untagged wordmark -
            // frequently the title's ORIGINAL-language mark. Preferring
            // English and then falling through to that is what put a foreign
            // clearlogo in the hero whenever a title had no English mark.
            // With no English mark the hero shows no logo and falls to its
            // next rung (the add-on/item logo, then the plain title), which
            // is correct for an English-only app.
            val logo = images.logos
                .filter { !it.filePath.isNullOrBlank() && it.iso6391 == "en" }
                .sortedWith(
                    compareByDescending<TmdbImage> { it.voteAverage ?: 0.0 }
                        .thenByDescending { it.width ?: 0 }
                )
                .firstOrNull()
                ?.filePath
                ?.let { TmdbRepository.LOGO_BASE + it }

            return HeroArtwork(
                backdropUrl = backdrop,
                logoUrl = logo
            )
        }

        /**
         * Files a detail response's images where the next hero resolve can see
         * them. No request, no disk write: the hero cache's normal path still
         * persists the artwork when it reads the seed.
         */
        internal fun seedFromDetail(
            type: String,
            tmdbId: Int,
            images: com.kennyb1201.kbstream.data.tmdb.TmdbImagesResponse?
        ) {
            if (tmdbId <= 0 || images == null) return
            com.kennyb1201.kbstream.data.reporting.PerfTrace.recordCount(
                "home.heroImagesAvoided",
                1
            )
            val nested = TmdbImagesResponse(
                backdrops = images.backdrops.map(::toHeroImage),
                logos = images.logos.map(::toHeroImage)
            )
            val artwork = heroArtworkFromImages(nested)
            if (artwork.backdropUrl == null && artwork.logoUrl == null) return
            val key = "${TmdbLanguage.cacheTag()}:${heroMediaType(type)}:$tmdbId"
            val now = System.currentTimeMillis()
            seededArtwork[key] = now to artwork
            evictOldest(seededArtwork, { it.first }, SEEDED_ARTWORK_MAX_ENTRIES)
        }

        private fun toHeroImage(
            image: com.kennyb1201.kbstream.data.tmdb.TmdbImageAsset
        ): TmdbImage = TmdbImage(
            filePath = image.filePath,
            iso6391 = image.iso6391,
            voteAverage = image.voteAverage,
            width = image.width
        )
    }

    /**
     * Keeps [memoryCache] bounded: expired entries go first, then the
     * oldest-fetched remainder. Called with the mutex held.
     */
    private fun pruneMemoryCache(now: Long) {
        if (memoryCache.size <= MEMORY_CACHE_MAX_ENTRIES) return
        memoryCache.entries.removeAll { now - it.value.first >= MEMORY_CACHE_TTL_MS }
        if (memoryCache.size <= MEMORY_CACHE_MAX_ENTRIES) return
        memoryCache.entries
            .sortedBy { it.value.first }
            .take(memoryCache.size - MEMORY_CACHE_MAX_ENTRIES)
            .forEach { memoryCache.remove(it.key) }
    }
}

/**
 * Persisted for 30 days through the disk cache (see artworkAdapter), so it needs
 * the same generated adapter its siblings in this file were widened for - an
 * unannotated model here is adapted reflectively, which is the shape that can
 * fail inside the read's swallowing catch in a release build and leave the
 * artwork silently re-resolving on every cold start.
 */
@JsonClass(generateAdapter = true)
data class HeroArtwork(
    val backdropUrl: String?,
    val logoUrl: String?
)
