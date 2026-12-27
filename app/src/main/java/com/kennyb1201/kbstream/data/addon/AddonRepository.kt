package com.kennyb1201.kbstream.data.addon

import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.cache.DiskSweep
import com.kennyb1201.kbstream.data.memory.MemoryPressure
import com.kennyb1201.kbstream.data.memory.ReleaseTier
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.reporting.NetworkTraceInterceptor
import com.kennyb1201.kbstream.data.reporting.PerfTrace
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Dispatcher
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Application context handed over by MainApplication.onCreate so file-scope
 * singletons (the shared OkHttp client and its disk cache) can resolve
 * cache storage without leaking an Activity context.
 */
object AppContextHolder {

    @Volatile
    var appContext: android.content.Context? = null
}

// One process-wide OkHttp client for Stremio add-on traffic: every
// AddonRepository instance used to build its own, so Search, Detail,
// Streams, Home and the subtitle fetcher each paid fresh TCP+TLS
// handshakes to every add-on host instead of reusing pooled connections.
private val sharedAddonLogging =
    HttpLoggingInterceptor().apply {
        // BASIC logs the full request URL, and self-hosted addons can
        // carry an auth token baked into the path - never log that in
        // a release build.
        level = if (BuildConfig.DEBUG) {
            HttpLoggingInterceptor.Level.BASIC
        } else {
            HttpLoggingInterceptor.Level.NONE
        }
    }

/**
 * Concurrent requests this client allows per add-on host.
 *
 * This is the transport budget Home's rail build draws on, so an app-side gate
 * that sits below it (see HomeViewModel.MAX_CONCURRENT_CATALOG_REQUESTS) is
 * the queue rather than the network, and raising this number alone buys
 * nothing. Named so the two cannot drift apart.
 */
internal const val ADDON_MAX_REQUESTS_PER_HOST = 12

/** Cap on manual manifest redirect hops, including a confirmed downgrade. */
private const val MAX_MANIFEST_REDIRECTS = 5

/**
 * Add-on hosts that answered a catalog request with 429, and until when they are
 * not asked again.
 *
 * Every other rate-limited service in this app already answers a 429 by parking
 * its leg for the window the server named (Trakt, Simkl, MAL, Kitsu, AniList,
 * MDBList, TVDB, TheSportsDB). Add-on hosts were the exception, and the 10:35
 * paste shows the cost: 32 catalog requests to one host in a cold start, `429`
 * recorded against it, and the blocked requests sitting on Home's catalog
 * permits while the first row waited (`pinnedTopToday=4030ms` against 122ms of
 * actual fetch).
 *
 * Catalog-scoped on purpose. A 429 on catalogs is a statement about the burst the
 * screen makes; it must not park the meta or stream calls a viewer needs to open
 * a title.
 */
internal object AddonHostRateLimit {

    /** The park when a 429 names no usable `Retry-After`. */
    internal const val DEFAULT_PARK_MS = 60_000L

    /** The longest a `Retry-After` may park a host, however large it is. */
    internal const val MAX_PARK_MS = 15L * 60_000L

    private val parkedUntilMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Whether [host] is still inside a 429's window. */
    fun isParked(
        host: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val until = parkedUntilMs[host] ?: return false
        if (until <= nowMs) {
            parkedUntilMs.remove(host, until)
            return false
        }
        return true
    }

    /**
     * Parks [host] for its `Retry-After` (seconds), or [DEFAULT_PARK_MS].
     *
     * The value is capped at [MAX_PARK_MS]: a header is server input, and one
     * that says "a day" must not take an add-on out of Home for a day.
     */
    fun noteRateLimited(
        host: String,
        retryAfterSeconds: Long?,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val parkMs =
            retryAfterSeconds
                ?.takeIf { seconds -> seconds > 0L }
                ?.times(1_000L)
                ?.coerceAtMost(MAX_PARK_MS)
                ?: DEFAULT_PARK_MS
        parkedUntilMs[host] = nowMs + parkMs
    }

    /** Clears every park (tests). */
    fun clear() {
        parkedUntilMs.clear()
    }
}

private val sharedAddonClient: OkHttpClient by lazy {
    BaseHttpClient.derived {
        dispatcher(
            Dispatcher().apply {
                // Catalog-only addons like AIOMetadata expose ~12 search
                // catalogs that are probed in parallel; the default 5
                // requests-per-host cap would queue them into 3 waves.
                maxRequestsPerHost = ADDON_MAX_REQUESTS_PER_HOST
            }
        )
        // HTTP disk cache: catalog responses survive app restarts, so a warm
        // Home can paint from disk instantly instead of refetching every
        // catalog over the network on a cold start (the in-memory catalog
        // cache above only lives for the current process). Skipped when the
        // app context isn't attached yet (unit tests) — caching is purely an
        // optimization, never a startup dependency.
        cache(
            AppContextHolder.appContext?.let { appContext ->
                okhttp3.Cache(
                    java.io.File(appContext.cacheDir, "addon_http_cache"),
                    20L * 1024 * 1024
                )
            }
        )
        connectTimeout(
            10,
            TimeUnit.SECONDS
        )
        readTimeout(
            20,
            TimeUnit.SECONDS
        )
        writeTimeout(
            20,
            TimeUnit.SECONDS
        )
        callTimeout(
            25,
            TimeUnit.SECONDS
        )
        addInterceptor(sharedAddonLogging)
        // Batch G item 2: bounded response size (streaming peek up to cap+1).
        addInterceptor { chain ->
            val response = chain.proceed(chain.request())
            val body = response.body
            if (body != null) {
                val cap = AddonRepository.MAX_ADDON_RESPONSE_BYTES
                val peeked = runCatching { response.peekBody(cap + 1) }.getOrNull()
                if (peeked != null && peeked.contentLength() > cap) {
                    runCatching { response.close() }
                    throw java.io.IOException("add-on response exceeds size cap")
                }
            }
            response
        }
        // Batch H item 1: profile App Language reaches add-ons as Accept-Language.
        // Auto adds nothing, keeping today's bytes identical.
        addInterceptor { chain ->
            val context = AppContextHolder.appContext
            val language = context?.let {
                com.kennyb1201.kbstream.data.settings.AppPreferences.getAppLanguage(it)
            }.orEmpty()
            val request = if (language.isBlank()) {
                chain.request()
            } else {
                chain.request().newBuilder()
                    .header("Accept-Language", language)
                    .build()
            }
            chain.proceed(request)
        }
        // Per-service request timing for the diagnostics perf block. Read-only
        // (it only inspects the host), so it cannot change behavior.
        //
        // The resolver is what makes an addon identifiable: a self-hosted addon
        // is often reached by bare address, and the host-derived label for that
        // ("http.132") says nothing about which addon spent the time. Resolved
        // per call rather than captured, so re-adding or renaming an addon is
        // picked up without rebuilding this file-scope client — and null-safe,
        // because a client can be built before an app context is attached
        // (unit tests), where the host label is the right answer anyway.
        addInterceptor(
            NetworkTraceInterceptor(
                addonNameForHost = { host ->
                    AppContextHolder.appContext?.let { appContext ->
                        AddonManager.getInstance(appContext).addonNameForHost(host)
                    }
                }
            )
        )
    }
}

class AddonRepository private constructor() : MemoryPressure.Releasable {

    private data class CachedCatalog(
        val metas: List<MetaPreview>,
        val cachedAtMs: Long
    )

    private data class CachedMeta(
        val meta: Meta?,
        val cachedAtMs: Long
    )

    private data class CachedStreams(
        val streams: List<Stream>,
        val cachedAtMs: Long,
        /**
         * How long THIS entry may be handed out, from [cachedAtMs].
         *
         * Usually [STREAMS_CACHE_TTL_MS]: a resolved link can rotate, so an
         * ordinary re-open gets the short window. A prewarmed answer (see
         * [prewarmStreams]) is fetched FOR a playback that is still minutes
         * away, so it carries its own, longer window - otherwise the entry
         * would expire while the viewer is still watching the episode it is
         * for, and the handoff would pay the full resolve it was meant to
         * avoid.
         */
        val ttlMs: Long = STREAMS_CACHE_TTL_MS
    )

    // Lazy: Hilt injects this repository into the Application before onCreate,
    // so building Moshi and four Retrofit stacks in the constructor was startup
    // work before the first frame. Nothing pays for them until the first addon
    // request.
    private val moshi by lazy {
        Moshi.Builder()
            .add(ManifestResourcesAdapterFactory)
            // MetaPreview.year can be a number or a string on the wire (see
            // [ScalarString]); without this the catalog and search adapters
            // fail to construct at all.
            .add(ScalarStringAdapterFactory)
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    // Shared, file-scope instances (declared above): all repository
    // instances reuse one connection pool per add-on host.
    private val client by lazy { sharedAddonClient }

    private val api: StremioApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://example.com/")
            .client(client)
            .addConverterFactory(
                MoshiConverterFactory.create(moshi)
            )
            .build()
            .create(StremioApiService::class.java)
    }

    // Catalog pages get their own, more generous timeouts than the shared
    // client's 25s callTimeout. A catalog backed by a resolver or an indexer
    // can take tens of seconds on a cold path; a field report had one add-on's
    // first page at ~22s, sitting right against that ceiling, and a request
    // that crossed it was dropped - rail and all. Progressive publication means
    // only this add-on's own rail is late, never the others', so waiting longer
    // for a slow-but-working add-on costs nothing else on Home.
    private val catalogClient by lazy {
        client.newBuilder()
            .readTimeout(
                40,
                TimeUnit.SECONDS
            )
            .callTimeout(
                45,
                TimeUnit.SECONDS
            )
            .build()
    }

    private val catalogApi: StremioApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://example.com/")
            .client(catalogClient)
            .addConverterFactory(
                MoshiConverterFactory.create(moshi)
            )
            .build()
            .create(StremioApiService::class.java)
    }

    // Stream-resolving addons routinely take longer than a plain catalog or
    // meta lookup, so this call gets its own, more generous timeouts rather
    // than loosening them for every other request too.
    private val manifestClient by lazy {
        client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private val streamsClient by lazy {
        client.newBuilder()
            .readTimeout(
                40,
                TimeUnit.SECONDS
            )
            .callTimeout(
                45,
                TimeUnit.SECONDS
            )
            .build()
    }

    private val streamsApi: StremioApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://example.com/")
            .client(streamsClient)
            .addConverterFactory(
                MoshiConverterFactory.create(moshi)
            )
            .build()
            .create(StremioApiService::class.java)
    }

    // Search-catalog probes outlive normal catalog calls when the catalog is
    // backed by an LLM (AIOMetadata "AI Search"). Same generous timeouts as
    // stream resolution — a slow AI search must return its rail, not a
    // silently swallowed timeout.
    private val searchClient by lazy {
        client.newBuilder()
            .readTimeout(
                40,
                TimeUnit.SECONDS
            )
            .callTimeout(
                45,
                TimeUnit.SECONDS
            )
            .build()
    }

    /** Batch H: caches are per profile + App Language, so neither crosses over. */
    private fun cacheNamespace(): String {
        val context = AppContextHolder.appContext ?: return "default|auto"
        val profile = com.kennyb1201.kbstream.data.sync.ProfileStorage
            .activeProfileId(context) ?: "default"
        val language = com.kennyb1201.kbstream.data.settings.AppPreferences
            .getAppLanguage(context)
            .ifBlank { "auto" }
        return "$profile|$language"
    }

    private val searchCatalogCache =
        mutableMapOf<String, Pair<Long, List<MetaPreview>>>()

    private val searchProbeSemaphore = kotlinx.coroutines.sync.Semaphore(6)

    private val searchApi: StremioApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://example.com/")
            .client(searchClient)
            .addConverterFactory(
                MoshiConverterFactory.create(moshi)
            )
            .build()
            .create(StremioApiService::class.java)
    }

    private val catalogCache =
        mutableMapOf<String, CachedCatalog>()

    /** Batch C item 4: consecutive definitive empty answers per catalog page. */
    private val emptyCatalogAnswers =
        mutableMapOf<String, Int>()

    private var lastCatalogCleanupMs = 0L

    private val pendingCatalogRequests =
        mutableMapOf<String, CompletableDeferred<List<MetaPreview>>>()

    private val catalogMutex =
        Mutex()

    private val metaCache =
        mutableMapOf<String, CachedMeta>()

    private val pendingMetaRequests =
        mutableMapOf<String, CompletableDeferred<Meta?>>()

    private val metaMutex =
        Mutex()

    private val streamsCache =
        mutableMapOf<String, CachedStreams>()

    private val pendingStreamsRequests =
        mutableMapOf<String, CompletableDeferred<List<Stream>>>()

    private val streamsMutex =
        Mutex()

    init {
        MemoryPressure.register(this)
    }

    /**
     * Releasable for memory pressure (spec 2026-12-16, F6).
     *
     * CRITICAL clears only catalog pages, which are cheap to refetch. Meta and
     * streams stay: [streamsCache] is the prewarm handoff for playback in
     * progress. LOW_MEMORY clears all three caches. The trim thread cannot
     * suspend, so each cache takes its mutex with tryLock and a contended cache
     * is skipped for the next trim to retry.
     */
    override fun releaseCaches() {
        releaseCaches(ReleaseTier.LOW_MEMORY)
    }

    override fun releaseCaches(tier: ReleaseTier) {
        clearCatalogCacheUnderLock()
        if (tier == ReleaseTier.CRITICAL) return
        clearMetaCacheUnderLock()
        clearStreamsCacheUnderLock()
    }

    private fun clearCatalogCacheUnderLock() {
        if (catalogMutex.tryLock()) {
            try {
                catalogCache.clear()
            } finally {
                catalogMutex.unlock()
            }
        }
    }

    private fun clearMetaCacheUnderLock() {
        if (metaMutex.tryLock()) {
            try {
                metaCache.clear()
            } finally {
                metaMutex.unlock()
            }
        }
    }

    private fun clearStreamsCacheUnderLock() {
        if (streamsMutex.tryLock()) {
            try {
                streamsCache.clear()
            } finally {
                streamsMutex.unlock()
            }
        }
    }

    override fun cacheStats(): String =
        "addon: catalog=${catalogCache.size} meta=${metaCache.size}" +
            " streams=${streamsCache.size}"

    suspend fun fetchManifest(
        manifestUrl: String,
        allowDowngrade: Boolean = false
    ): AddonManifest {
        val adapter = moshi.adapter(AddonManifest::class.java)
        var current = manifestUrl
        var hops = 0
        while (hops <= MAX_MANIFEST_REDIRECTS) {
            val step = withContext(Dispatchers.IO) {
                val request = okhttp3.Request.Builder()
                    .url(current)
                    .header("Cache-Control", "no-cache")
                    .build()
                manifestClient.newCall(request).execute().use { response ->
                    if (response.code in 300..399) {
                        val location = response.header("Location")
                        val target = location?.let { loc ->
                            current.toHttpUrlOrNull()?.resolve(loc)?.toString()
                        } ?: throw java.io.IOException("manifest redirect without location")
                        return@use Pair(target, null as String?)
                    }
                    if (!response.isSuccessful) {
                        throw java.io.IOException("manifest HTTP ${response.code}")
                    }
                    Pair(null, response.body?.string().orEmpty())
                }
            }
            val redirectTarget = step.first
            if (redirectTarget != null) {
                if (!allowDowngrade &&
                    AddonUrlPolicy.isDowngrade(current, redirectTarget)
                ) {
                    throw AddonDowngradeRedirectException(redirectTarget)
                }
                current = redirectTarget
                hops++
                continue
            }
            val body = step.second.orEmpty()
            return adapter.fromJson(body)
                ?: throw java.io.IOException("empty manifest")
        }
        throw java.io.IOException("too many manifest redirects")
    }

    /**
     * Loads one catalog page.
     *
     * [skip] is the number of items already shown for this catalog. A value of
     * zero loads the first page; use the current item count to request the
     * following page. The request is cached and duplicate in-flight calls for
     * the same page share one HTTP request.
     *
     * [forceRefresh] drops the cached page first, so the caller is answered
     * from the add-on rather than from a snapshot. The search screen's
     * ignored-query probe needs that: it compares a live `search=` page against
     * this one, and a rank list that has rotated since the snapshot was written
     * would otherwise read as a page that honoured the query.
     */
    suspend fun getCatalog(
        baseUrl: String,
        type: String,
        catalogId: String,
        skip: Int = 0,
        forceRefresh: Boolean = false
    ): List<MetaPreview> = PerfTrace.timedSuspend("addon.catalog") {
        getCatalogInternal(baseUrl, type, catalogId, skip, forceRefresh)
    }

    private suspend fun getCatalogInternal(
        baseUrl: String,
        type: String,
        catalogId: String,
        skip: Int = 0,
        forceRefresh: Boolean = false
    ): List<MetaPreview> {
        val base =
            normalizeBaseUrl(
                baseUrl
            )

        val normalizedSkip =
            skip.coerceAtLeast(0)

        val cacheKey =
            "$base|$type|$catalogId|skip=$normalizedSkip|ns=${cacheNamespace()}"

        // A cold process has nothing in memory; paint from the previous
        // launch's snapshot rather than waiting on the add-on. Best effort - an
        // absent or unreadable store is a miss, not an error. Batch D1: an
        // explicit force-refresh never re-seeds the stale snapshot.
        if (!forceRefresh) {
            seedCatalogCacheFromDisk(cacheKey)
        }

        val now =
            System.currentTimeMillis()

        var requestToAwait:
            CompletableDeferred<List<MetaPreview>>? = null

        var requestToPerform:
            CompletableDeferred<List<MetaPreview>>? = null

        var staleToReturn:
            List<MetaPreview>? = null

        catalogMutex.withLock {
            cleanupExpiredCatalogCacheLocked(
                now
            )

            if (forceRefresh) {
                // Both the in-memory page and the disk snapshot it may have
                // just been seeded from are stale by definition here; dropping
                // the entry sends the caller down the fetch-and-wait path
                // below (or behind an already-in-flight refresh, which is
                // live).
                catalogCache.remove(cacheKey)
            }

            val cached =
                catalogCache[cacheKey]

            if (
                cached != null &&
                now - cached.cachedAtMs <
                CATALOG_CACHE_TTL_MS
            ) {
                return cached.metas
            }

            val pending =
                pendingCatalogRequests[cacheKey]

            when {
                // A refresh is already in flight: hand back the stale page
                // rather than queue this caller behind the network.
                pending != null -> {
                    if (cached != null) {
                        staleToReturn = cached.metas
                    } else {
                        requestToAwait =
                            pending
                    }
                }

                // Stale, and nothing in flight: return what we have and
                // refresh in the background.
                cached != null -> {
                    staleToReturn = cached.metas

                    val refresh =
                        CompletableDeferred<List<MetaPreview>>()

                    pendingCatalogRequests[cacheKey] =
                        refresh

                    requestToPerform =
                        refresh
                }

                // Nothing cached at all: fetch and wait, as before.
                else -> {
                    val request =
                        CompletableDeferred<List<MetaPreview>>()

                    pendingCatalogRequests[cacheKey] =
                        request

                    requestToPerform =
                        request
                }
            }
        }

        requestToAwait?.let { pending ->
            return pending.await()
        }

        staleToReturn?.let { stale ->
            val refresh =
                requestToPerform

            if (refresh != null) {
                val refreshBase = base
                val refreshType = type
                val refreshCatalogId = catalogId
                val refreshSkip = normalizedSkip
                val refreshKey = cacheKey

                BackgroundWork.launch {
                    runCatchingCancellable {
                        performCatalogRequest(
                            cacheKey = refreshKey,
                            base = refreshBase,
                            type = refreshType,
                            catalogId = refreshCatalogId,
                            skip = refreshSkip,
                            request = refresh
                        )
                    }
                }
            }

            return stale
        }

        val request =
            requireNotNull(
                requestToPerform
            )

        // Batch C item 3: the shared fetch runs in a background job, so
        // cancelling ONE waiter does not kill the request for the others.
        BackgroundWork.launch {
            runCatchingCancellable {
                performCatalogRequest(
                    cacheKey = cacheKey,
                    base = base,
                    type = type,
                    catalogId = catalogId,
                    skip = normalizedSkip,
                    request = request
                )
            }
        }
        return request.await()
    }

    /**
     * Seeds [catalogCache] from the on-disk snapshot for [cacheKey] when this
     * process has not seen the page yet.
     *
     * The disk read happens OUTSIDE [catalogMutex] so a slow file never stalls a
     * concurrent catalog call, and the insert re-checks under the lock so a
     * fetch that landed while the file was being read is never clobbered by
     * older bytes.
     */
    private suspend fun seedCatalogCacheFromDisk(
        cacheKey: String
    ) {
        val alreadyKnown =
            catalogMutex.withLock {
                catalogCache.containsKey(cacheKey)
            }

        if (alreadyKnown) {
            return
        }

        val snapshot =
            withContext(Dispatchers.IO) {
                AddonCatalogSnapshotStore.load(cacheKey)
            } ?: return

        catalogMutex.withLock {
            if (!catalogCache.containsKey(cacheKey)) {
                catalogCache[cacheKey] =
                    CachedCatalog(
                        metas = snapshot.metas,
                        cachedAtMs = snapshot.cachedAtMs
                    )
            }
        }
    }

    /**
     * Performs one catalog GET and publishes the result to the in-memory cache,
     * the on-disk snapshot and [request].
     *
     * Shared by both paths through a stale-while-revalidate hit: the background
     * path runs it unawaited (a failure is still recorded on [request], which
     * nothing is waiting on), the cold path awaits it.
     */
    private suspend fun performCatalogRequest(
        cacheKey: String,
        base: String,
        type: String,
        catalogId: String,
        skip: Int,
        request: CompletableDeferred<List<MetaPreview>>
    ): List<MetaPreview> {
        val host =
            runCatching { java.net.URI(base).host }
                .getOrNull()
                ?.lowercase()
                .orEmpty()

        // A host inside a 429's window is not asked again (see
        // [AddonHostRateLimit]): the request it would spend is one Home's
        // permits wait on, and the add-on would only say no again.
        if (host.isNotEmpty() && AddonHostRateLimit.isParked(host)) {
            val parked =
                java.io.IOException("add-on host parked after a 429: $host")
            catalogMutex.withLock {
                pendingCatalogRequests.remove(
                    cacheKey
                )
            }
            request.completeExceptionally(parked)
            throw parked
        }

        try {
            val url =
                buildCatalogUrl(
                    base = base,
                    type = type,
                    catalogId = catalogId,
                    skip = skip
                )

            val metas =
                catalogApi.getCatalog(
                    url
                ).metas

            val stampedAt =
                System.currentTimeMillis()

            // A 200 carrying no metas is NOT a statement that this catalog is
            // empty: the Stremio model defaults `metas` to emptyList(), so a
            // glitching add-on answering `{}` or an error payload looks exactly
            // like a catalog with nothing in it. Filing that overwrote a good
            // in-memory page AND destroyed the cold-start snapshot, so the next
            // launch had nothing to paint either - and one bad round blanked the
            // rail for the session. TMDB's cachedRailPage stores only non-empty
            // pages for the same reason.
            val previous = catalogMutex.withLock { catalogCache[cacheKey]?.metas }
            // An empty answer is only fileable when there is nothing to protect:
            // no page in memory and no snapshot on disk.
            val snapshot = if (metas.isEmpty() && previous == null) {
                withContext(Dispatchers.IO) { AddonCatalogSnapshotStore.load(cacheKey)?.metas }
            } else {
                null
            }
            val emptyStreak = if (metas.isEmpty()) {
                (emptyCatalogAnswers[cacheKey] ?: 0) + 1
            } else {
                0
            }
            if (metas.isEmpty()) {
                emptyCatalogAnswers[cacheKey] = emptyStreak
            } else {
                emptyCatalogAnswers.remove(cacheKey)
            }
            // One transient empty keeps the last good rail; repeated definitive
            // empties eventually clear it honestly (Batch C item 4).
            val definitiveEmpty = metas.isEmpty() && emptyStreak >= 2
            val worthFiling = metas.isNotEmpty() || (previous == null && snapshot == null)
            val filed = when {
                metas.isNotEmpty() -> metas
                definitiveEmpty -> emptyList()
                else -> previous ?: snapshot ?: metas
            }

            catalogMutex.withLock {
                if (definitiveEmpty) {
                    catalogCache.remove(cacheKey)
                } else {
                    catalogCache[cacheKey] =
                        CachedCatalog(
                            metas = filed,
                            cachedAtMs = stampedAt
                        )
                }

                pendingCatalogRequests.remove(
                    cacheKey
                )

                // Batch H3: throttled so a cache insert is not O(n) per get.
                if (stampedAt - lastCatalogCleanupMs >= CATALOG_CLEANUP_INTERVAL_MS) {
                    lastCatalogCleanupMs = stampedAt
                    cleanupExpiredCatalogCacheLocked(stampedAt)
                }
            }

            request.complete(
                filed
            )

            if (definitiveEmpty) {
                withContext(Dispatchers.IO) {
                    AddonCatalogSnapshotStore.delete(cacheKey)
                }
            } else if (worthFiling) {
                withContext(Dispatchers.IO) {
                    AddonCatalogSnapshotStore.save(
                        cacheKey = cacheKey,
                        metas = metas,
                        cachedAtMs = stampedAt
                    )
                }
            }

            return filed
        } catch (throwable: Throwable) {
            // A 429 is the host's instruction, not a plain failure: park it for
            // the window it named so the rest of the fan-out does not spend its
            // permits re-earning the same answer.
            if (host.isNotEmpty() && throwable is HttpException && throwable.code() == 429) {
                AddonHostRateLimit.noteRateLimited(
                    host = host,
                    retryAfterSeconds = throwable.response()
                        ?.headers()
                        ?.get("Retry-After")
                        ?.trim()
                        ?.toLongOrNull()
                )
            }

            catalogMutex.withLock {
                pendingCatalogRequests.remove(
                    cacheKey
                )
            }

            request.completeExceptionally(
                throwable
            )

            throw throwable
        }
    }

    /**
     * Fetches subtitle offers from one addon's "subtitles" resource
     * (`/subtitles/{type}/{videoId}.json` per the Stremio spec).
     *
     * Deliberately uncached and unpaged: the list is small, addons generate
     * it per video, and the player only calls it when the subtitle picker
     * opens. A failed addon just yields an empty list — the picker merges
     * results across addons, so one dead addon must not sink the rest.
     */
    suspend fun getSubtitles(
        baseUrl: String,
        type: String,
        videoId: String
    ): List<SubtitleEntry> {
        val base =
            normalizeBaseUrl(
                baseUrl
            )

        return api.getSubtitles(
            "$base/subtitles/$type/$videoId.json"
        ).subtitles
    }

    suspend fun searchCatalog(
        baseUrl: String,
        type: String,
        catalogId: String,
        query: String
    ): List<MetaPreview> {
        val base =
            normalizeBaseUrl(
                baseUrl
            )

        val encoded =
            URLEncoder.encode(
                query,
                "UTF-8"
            )

        // Batch C: results cached per query + profile + language, with one
        // global semaphore across all add-ons so one heavy add-on cannot
        // starve the rest.
        val cacheKey = "$base|$type|$catalogId|$query|ns=${cacheNamespace()}"
        val now = System.currentTimeMillis()
        searchCatalogCache[cacheKey]?.let { (at, cached) ->
            if (now - at < CATALOG_CACHE_TTL_MS) return cached
        }
        // Search-catalog probes get their own client with a generous
        // call timeout: some catalogs are backed by an LLM (AIOMetadata's
        // "AI Search" / gemini.search routinely takes 10-30s to answer)
        // and the shared 25s client was silently killing those requests
        // before they could return their rail.
        val metas = searchProbeSemaphore.withPermit {
            searchApi.getCatalog(
                "$base/catalog/$type/$catalogId/search=$encoded.json"
            ).metas
        }
        if (metas.isNotEmpty()) {
            searchCatalogCache[cacheKey] = System.currentTimeMillis() to metas
            if (searchCatalogCache.size > MAX_CATALOG_CACHE_ENTRIES) {
                searchCatalogCache.keys.take(searchCatalogCache.size - MAX_CATALOG_CACHE_ENTRIES)
                    .forEach { searchCatalogCache.remove(it) }
            }
        }
        return metas
    }

    suspend fun search(
        baseUrl: String,
        type: String,
        query: String
    ): List<MetaPreview> {
        val base =
            normalizeBaseUrl(
                baseUrl
            )

        val encoded =
            URLEncoder.encode(
                query,
                "UTF-8"
            )

        return api.getSearch(
            "$base/search/$type/$encoded.json"
        ).metas
    }

    suspend fun getMeta(
        baseUrl: String,
        type: String,
        id: String
    ): Meta? {
        val base =
            normalizeBaseUrl(
                baseUrl
            )

        val cacheKey =
            "$base|$type|$id|ns=${cacheNamespace()}"

        val now =
            System.currentTimeMillis()

        var requestToAwait:
            CompletableDeferred<Meta?>? = null

        var requestToPerform:
            CompletableDeferred<Meta?>? = null

        metaMutex.withLock {
            cleanupExpiredMetaCacheLocked(
                now
            )

            val cached =
                metaCache[cacheKey]

            if (
                cached != null &&
                now - cached.cachedAtMs <
                META_CACHE_TTL_MS
            ) {
                return cached.meta
            }

            val pending =
                pendingMetaRequests[cacheKey]

            if (pending != null) {
                requestToAwait =
                    pending
            } else {
                requestToPerform =
                    CompletableDeferred()

                pendingMetaRequests[cacheKey] =
                    requireNotNull(requestToPerform)
            }
        }

        requestToAwait?.let { pending ->
            return pending.await()
        }

        val request =
            requireNotNull(
                requestToPerform
            )

        try {
            val url =
                "$base/meta/$type/$id.json"

            val meta =
                api.getMeta(
                    url
                ).meta

            metaMutex.withLock {
                // A NULL meta is not cached: the model's `meta` is absent from a
                // 200 that carries nothing, and one add-on hiccup would then
                // pin "no metadata" for this title/add-on pair for the whole
                // TTL. The TMDB detail paths in this tree already never cache a
                // miss for the same reason.
                if (meta != null) {
                    metaCache[cacheKey] =
                        CachedMeta(
                            meta = meta,
                            cachedAtMs =
                                System.currentTimeMillis()
                        )
                }

                pendingMetaRequests.remove(
                    cacheKey
                )

                cleanupExpiredMetaCacheLocked(
                    System.currentTimeMillis()
                )
            }

            request.complete(
                meta
            )

            return meta
        } catch (throwable: Throwable) {
            metaMutex.withLock {
                pendingMetaRequests.remove(
                    cacheKey
                )
            }

            request.completeExceptionally(
                throwable
            )

            throw throwable
        }
    }

    suspend fun getStreams(
        baseUrl: String,
        type: String,
        id: String,
        forceRefresh: Boolean = false,
        cacheTtlMs: Long = STREAMS_CACHE_TTL_MS
    ): List<Stream> {
        val base =
            normalizeBaseUrl(
                baseUrl
            )

        // The number a source is asked for is the number the viewer sees. Inside
        // a show whose alternate episode order is chosen, an id carrying TMDB's
        // S/E is translated to the order's S/E HERE and nowhere else: watched
        // state, resume points, history rows and tracker writes keep the id they
        // were given (spec 2026-11-13, F3). The cache key follows the translated
        // id, so two orders never share a stream list.
        val queryId =
            orderTranslatedId(
                id
            )

        val cacheKey =
            "$base|$type|$queryId|ns=${cacheNamespace()}"

        val now =
            System.currentTimeMillis()

        var requestToAwait:
            CompletableDeferred<List<Stream>>? = null

        var requestToPerform:
            CompletableDeferred<List<Stream>>? = null

        streamsMutex.withLock {
            cleanupExpiredStreamsCacheLocked(
                now
            )

            if (forceRefresh) {
                streamsCache.remove(cacheKey)
            } else {
                val cached =
                    streamsCache[cacheKey]

                if (
                    cached != null &&
                    now - cached.cachedAtMs <
                    cached.ttlMs
                ) {
                    return cached.streams
                }
            }

            val pending =
                pendingStreamsRequests[cacheKey]

            if (pending != null && !forceRefresh) {
                requestToAwait =
                    pending
            } else {
                requestToPerform =
                    CompletableDeferred()

                pendingStreamsRequests[cacheKey] =
                    requireNotNull(requestToPerform)
            }
        }

        requestToAwait?.let { pending ->
            return pending.await()
        }

        val request =
            requireNotNull(
                requestToPerform
            )

        try {
            val url =
                "$base/stream/$type/$queryId.json"

            val streams =
                fetchStreamsWithRetry(
                    url
                )

            streamsMutex.withLock {
                // Only while THIS request still owns the slot. A forced refresh
                // replaces the entry with its own deferred; an older performer
                // used to remove it by key (deleting the NEWER entry, so a
                // third caller started a duplicate fetch) and to write its
                // result unconditionally - so a slow pre-refresh fetch finishing
                // last overwrote the fresh answer for the whole cache TTL.
                if (pendingStreamsRequests[cacheKey] === request) {
                    // Batch C item 4: an empty stream answer is not cached into
                    // the prewarm handoff.
                    if (streams.isNotEmpty() || cacheTtlMs != PREWARM_TTL_MS) {
                        // SourcePicker Batch I1: the repository cache obeys the
                        // same per-title cap the publisher paints (top ranked
                        // rows), while the caller still receives the full
                        // current answer for its own ranking pass.
                        streamsCache[cacheKey] =
                            CachedStreams(
                                streams = streams.take(STREAM_CACHE_MAX_ROWS),
                                cachedAtMs =
                                    System.currentTimeMillis(),
                                ttlMs = cacheTtlMs
                            )
                    }

                    pendingStreamsRequests.remove(
                        cacheKey
                    )
                }

                cleanupExpiredStreamsCacheLocked(
                    System.currentTimeMillis()
                )
            }

            request.complete(
                streams
            )

            return streams
        } catch (throwable: Throwable) {
            streamsMutex.withLock {
                // Same ownership rule: a superseded request must not clear the
                // newer one's slot.
                if (pendingStreamsRequests[cacheKey] === request) {
                    pendingStreamsRequests.remove(
                        cacheKey
                    )
                }
            }

            request.completeExceptionally(
                throwable
            )

            throw throwable
        }
    }

    /**
     * Asks one add-on for a target whose playback is still minutes away, and
     * keeps the answer long enough to be there when it arrives (2026-12-06,
     * the optional next-episode preload).
     *
     * Deliberately [forceRefresh]: the point is a FRESH link, because the
     * alternative - handing over whatever an older entry held - is the dead
     * link the walk then has to recover from, which costs more than the fetch
     * this exists to save. A failure is swallowed: the handoff resolves the
     * episode itself exactly as it did before this existed, so a preload that
     * cannot run must never be visible.
     *
     * The entry carries [PREWARM_TTL_MS] rather than the ordinary two minutes,
     * because the credits card is raised before the episode ends - the entry has
     * to outlive the tail of this episode, not just a quick re-open.
     *
     * Returns what landed, empty on failure: the caller does not need the list to
     * benefit from the warm, but the head-start prefetch does - it needs a URL to
     * start reading (see [com.kennyb1201.kbstream.data.player.NextEpisodeHeadStart]).
     */
    suspend fun prewarmStreams(
        baseUrl: String,
        type: String,
        id: String
    ): List<Stream> =
        runCatchingCancellable {
            getStreams(
                baseUrl = baseUrl,
                type = type,
                id = id,
                forceRefresh = true,
                cacheTtlMs = PREWARM_TTL_MS
            )
        }.getOrElse { emptyList() }

    /**
     * Drops a warmed answer whose link turned out to be dead (2026-12-06).
     *
     * The head-start probe is the only thing that ever tests a prewarmed link
     * before the handoff uses it, and a handoff that reuses a 404 would spend the
     * first seconds of the next episode in the recovery walk. Removing the entry
     * makes the handoff resolve that add-on again exactly as it did before the
     * preload existed - a fresh list, on the critical path, but the right one.
     */
    suspend fun invalidateStreams(
        baseUrl: String,
        type: String,
        id: String
    ) {
        val cacheKey =
            "${normalizeBaseUrl(baseUrl)}|$type|${orderTranslatedId(id)}|ns=${cacheNamespace()}"
        streamsMutex.withLock {
            streamsCache.remove(cacheKey)
        }
    }

    /**
     * A timeout or a 5xx is usually transient (an addon's resolver waking
     * up, a flaky upstream) and worth a couple of quick retries. A 4xx
     * means the addon rejected the request outright, so retrying it would
     * just waste time - that fails immediately instead.
     */
    private suspend fun fetchStreamsWithRetry(
        url: String
    ): List<Stream> {
        var lastError: Throwable? = null

        repeat(STREAMS_MAX_ATTEMPTS) { attempt ->
            try {
                return streamsApi.getStreams(
                    url
                ).streams
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Cancellation is never a retryable failure (Batch C item 3).
                throw e
            } catch (e: HttpException) {
                if (e.code() in 400..499) {
                    throw e
                }
                lastError = e
            } catch (e: Exception) {
                lastError = e
            }

            if (attempt < STREAMS_MAX_ATTEMPTS - 1) {
                delay(
                    STREAMS_RETRY_BACKOFF_MS * (attempt + 1)
                )
            }
        }

        throw requireNotNull(lastError)
    }

    suspend fun clearCatalogCache() {
        catalogMutex.withLock {
            catalogCache.clear()
        }
    }

    private fun buildCatalogUrl(
        base: String,
        type: String,
        catalogId: String,
        skip: Int
    ): String {
        val extra =
            if (skip > 0) {
                "/skip=$skip"
            } else {
                ""
            }

        return "$base/catalog/$type/$catalogId$extra.json"
    }

    private fun cleanupExpiredCatalogCacheLocked(
        nowMs: Long
    ) {
        // Evict on the SNAPSHOT store's horizon, not the freshness TTL.
        // CATALOG_CACHE_TTL_MS decides "fresh vs stale" - a stale page is still
        // SERVED while it revalidates behind the caller (see the stale branch
        // in the catalog read) - and evicting at that same 10 minutes deleted
        // every disk-seeded snapshot the instant [seedCatalogCacheFromDisk]
        // loaded it (this cleanup runs on the next line, with `now`), so the
        // cold-Home paint-from-disk path could never fire. Keeping entries to
        // the disk store's own max age matches the design; the map is still
        // bounded by MAX_CATALOG_CACHE_ENTRIES.
        catalogCache.entries.removeAll { entry ->
            nowMs - entry.value.cachedAtMs >=
                CATALOG_CACHE_EVICT_TTL_MS
        }

        if (
            catalogCache.size <=
            MAX_CATALOG_CACHE_ENTRIES
        ) {
            return
        }

        val keysToRemove =
            catalogCache.entries
                .sortedBy {
                    it.value.cachedAtMs
                }
                .take(
                    catalogCache.size -
                        MAX_CATALOG_CACHE_ENTRIES
                )
                .map {
                    it.key
                }

        keysToRemove.forEach { key ->
            catalogCache.remove(
                key
            )
        }
    }

    private fun cleanupExpiredMetaCacheLocked(
        nowMs: Long
    ) {
        metaCache.entries.removeAll { entry ->
            nowMs - entry.value.cachedAtMs >=
                META_CACHE_TTL_MS
        }

        if (
            metaCache.size <=
            MAX_META_CACHE_ENTRIES
        ) {
            return
        }

        val keysToRemove =
            metaCache.entries
                .sortedBy {
                    it.value.cachedAtMs
                }
                .take(
                    metaCache.size -
                        MAX_META_CACHE_ENTRIES
                )
                .map {
                    it.key
                }

        keysToRemove.forEach { key ->
            metaCache.remove(
                key
            )
        }
    }

    private fun cleanupExpiredStreamsCacheLocked(
        nowMs: Long
    ) {
        streamsCache.entries.removeAll { entry ->
            nowMs - entry.value.cachedAtMs >=
                entry.value.ttlMs
        }

        if (
            streamsCache.size <=
            MAX_STREAMS_CACHE_ENTRIES
        ) {
            return
        }

        val keysToRemove =
            streamsCache.entries
                .sortedBy {
                    it.value.cachedAtMs
                }
                .take(
                    streamsCache.size -
                        MAX_STREAMS_CACHE_ENTRIES
                )
                .map {
                    it.key
                }

        keysToRemove.forEach { key ->
            streamsCache.remove(
                key
            )
        }
    }

    private fun normalizeBaseUrl(
        url: String
    ): String {
        val cleanUrl =
            url.trim()
                .removeSuffix("/")

        val manifestIndex =
            cleanUrl.indexOf(
                "/manifest.json"
            )

        return if (manifestIndex >= 0) {
            cleanUrl.substring(
                0,
                manifestIndex
            )
        } else {
            cleanUrl.substringBefore(
                "?"
            )
        }
    }

    /**
     * [id] as the show's chosen episode order spells it, or [id] unchanged.
     *
     * Only an episodic id (`<root>:<season>:<episode>`) with an IMDb root can
     * carry a stored order, because that is the key the order store is filed
     * under (see EpisodeSchemeStore.stableShowId). No order, no catalogue, an id
     * that does not parse and a failed lookup all answer the input untouched -
     * the translation is never a reason for a source lookup to behave differently
     * than it did before this feature.
     */
    private fun orderTranslatedId(id: String): String {
        val parts =
            id.split(
                ':'
            )

        if (parts.size != 3) return id

        val context =
            AppContextHolder.appContext ?: return id

        val stableShowId =
            com.kennyb1201.kbstream.data.player.EpisodeSchemeStore
                .stableShowId(parts[0], null)
                ?: return id

        val catalogue =
            runCatching {
                com.kennyb1201.kbstream.data.tvdb.TvdbOrderStore.catalogue(
                    context,
                    stableShowId
                )
            }.getOrNull()
                ?: return id

        return com.kennyb1201.kbstream.data.tvdb.TvdbOrders.translatedStreamId(
            id,
            catalogue
        )
    }

    companion object {
        @Volatile
        private var instance: AddonRepository? = null

        /**
         * Process-wide instance: every screen shares one catalog/meta/streams
         * cache, so data fetched in one place (e.g. streams resolved on the
         * detail screen) is reused everywhere else (player, subtitles,
         * search) instead of being re-fetched per ViewModel. Caches are
         * keyed purely by add-on URL/params — no profile or user state.
         */
        fun getInstance(): AddonRepository =
            instance ?: synchronized(this) {
                instance ?: AddonRepository().also { instance = it }
            }

        private const val CATALOG_CACHE_TTL_MS =
            10 * 60 * 1000L

        /** The in-memory eviction horizon; longer than the freshness TTL so a
         *  stale entry can be served while it revalidates (see
         *  [cleanupExpiredCatalogCacheLocked]). Matches the on-disk store's
         *  retention so a cold start's seeded snapshot survives to be served. */
        private const val CATALOG_CACHE_EVICT_TTL_MS =
            DiskSweep.ADDON_CATALOG_MAX_AGE_MS

        private const val MAX_CATALOG_CACHE_ENTRIES =
            500

        // Meta objects change far less often than a catalog page (cast,
        // synopsis, etc. are essentially static), so a longer TTL is safe.
        private const val META_CACHE_TTL_MS =
            30 * 60 * 1000L

        private const val MAX_META_CACHE_ENTRIES =
            300

        // Resolved stream links can expire or rotate, so this cache is
        // deliberately short-lived - long enough to survive a quick re-open
        // of the same title, not long enough to hand out a dead link.
        private const val STREAMS_CACHE_TTL_MS =
            2 * 60 * 1000L

        /** SourcePicker Batch I1: cap one cached stream-list entry at the publish cap. */
        const val STREAM_CACHE_MAX_ROWS = 200

        private const val MAX_STREAMS_CACHE_ENTRIES =
            200

        /**
         * How long a prewarmed answer stays usable (see [prewarmStreams]).
         *
         * The preload runs at the episode's own end point - with the card or,
         * since 2026-12-06, without it - and the handoff can follow a countdown
         * later, so the window has to cover the tail of an episode, not the two
         * minutes an ordinary re-open gets. Still short enough that a link kept
         * this long is one the player would have been handed by a fresh resolve
         * anyway, and it is why the warm is not fired earlier than the viewer's
         * end-panel point: an answer older than this expires before the handoff
         * would have used it.
         */
        private const val PREWARM_TTL_MS =
            8 * 60 * 1000L

        private const val STREAMS_MAX_ATTEMPTS = 3

        private const val STREAMS_RETRY_BACKOFF_MS = 500L

        /** Batch G item 2: no manifest/catalog/stream response may exceed this. */
        const val MAX_ADDON_RESPONSE_BYTES = 16L * 1024 * 1024

        private const val CATALOG_CLEANUP_INTERVAL_MS = 60_000L
    }
}
