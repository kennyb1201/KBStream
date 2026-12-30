package com.kennyb1201.kbstream.data.simkl

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheDao
import com.kennyb1201.kbstream.data.namedEpisodeNumber
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheEntity
import com.kennyb1201.kbstream.data.history.WatchHistoryDao
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.sync.ProfileBinding
import com.kennyb1201.kbstream.data.sync.SimklAuthRules
import com.kennyb1201.kbstream.data.watched.WatchedWriteStamp
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Moshi
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.kennyb1201.kbstream.data.BackgroundWork
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.kennyb1201.kbstream.data.reporting.NetworkTraceInterceptor
import com.kennyb1201.kbstream.data.reporting.UpcomingDiagTrace
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * The profile whose fetch produced this repository's process-wide Continue
 * Watching snapshot.
 *
 * A FETCH stamp, not the cache's identity: since 2026-12-04 the read paths key
 * on the ACCOUNT ([SimklRepository.Companion.cachedContinueWatchingToken]) - see
 * that field for why the profile id was the wrong key and what it cost. This one
 * is kept because the publish guards still ask "did the profile change while this
 * fetch was in flight?", which is a question about the request, not the data.
 *
 * It exists because a fetch that STARTED under the profile the user just left
 * finishes afterwards and could repopulate both the memory copy and the disk blob
 * (whose key is resolved at write time, i.e. under the NEW profile) - the "kids
 * profile's cards leaked onto my rail" report.
 */
@Volatile
private var cachedContinueWatchingOwner: String = ""

/** Active profile id; "" is the legacy pre-profiles scope. */
private fun activeOwner(): String =
    com.kennyb1201.kbstream.data.sync.ProfileStorage
        .effectiveProfileId(com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext)
        ?: ""

/**
 * Where the cached show library stands right now: which store a read would
 * answer from, and when that blob was minted.
 *
 * [updatedAt] null means there is no blob at all - a cold start, or the write
 * path has just dropped it - which the caught-up leg treats as "nothing to
 * trust", exactly as it treats a blob older than the last watched write.
 */
internal data class ShowLibraryStamp(
    val updatedAt: Long?,
    val source: String
)

class SimklRepository(
    private val context: Context? = null
) {

    internal val clientId =
        BuildConfig.SIMKL_CLIENT_ID

    /**
     * The V2 registration's id (spec 2026-11-16, F0).
     *
     * A V1 client id cannot be upgraded - V2 is a second app on Simkl's side -
     * so both ids ship and both registrations stay live through the rollout
     * (F4). Every new grant is minted against this one; the old one keeps
     * serving the tokens already out there until Simkl retires AUTH V1.
     */
    internal val clientIdV2 =
        BuildConfig.SIMKL_CLIENT_ID_V2

    private val prefs
        get() = context?.applicationContext?.let { appContext ->
            // Through SecureTokenStore: this store holds the Simkl access
            // token, so it is encrypted at rest. The logical name is the
            // profile-scoped one as before, which keeps the cloud blob and
            // every reader (Diagnostics, SyncPrefsPayload) pointed at the
            // same store.
            com.kennyb1201.kbstream.data.security.SecureTokenStore.prefs(
                appContext,
                com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(
                    appContext, PREFS_NAME
                ),
                legacyPlaintext = true
            )
        }

    // Heavyweight and deliberately lazy: Moshi's reflection setup costs real
    // time, and this constructor runs during the first composition (see
    // HomeViewModel), so building it inline put that cost in front of the
    // first frame. warmUpReflectionStack() forces it on IO instead — the same
    // pattern, for the same reason, as TmdbRepository.
    private val moshi by lazy {
        Moshi.Builder()
            .addLast(
                KotlinJsonAdapterFactory()
            )
            .build()
    }

    // Derived from the process-wide base client, so Simkl's API traffic reuses
    // the process's sockets instead of idling a pool and thread pool of its
    // own. Both interceptors (auth header, per-service trace) stay this
    // client's own.
    private val okHttpClient by lazy {
        BaseHttpClient.derived {
            // Order matters. The query interceptor runs FIRST so the client id is
            // on the outgoing URL the auth interceptor retries; the auth
            // interceptor sits inside it, so a retry re-sends the request it was
            // handed instead of running the query half twice (which would append
            // a second client_id).
            addInterceptor(
                SimklQueryInterceptor(
                    clientIdFor = { path ->
                        com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.clientIdFor(
                            path = path,
                            legacyId = clientId,
                            v2Id = clientIdV2,
                            isV2Session = session()?.isV2 == true
                        )
                    },
                    appName = SimklConfig.APP_NAME,
                    appVersion = SimklConfig.APP_VERSION
                )
            )
            // F1.2 (spec 2026-12-01, the daily budget): the account's daily
            // spend, counted after a request actually reaches Simkl and the last
            // check before one leaves the app. OUTSIDE the rate limiter on
            // purpose: a refusal has nothing to classify and must never be
            // retried, and a burst retry inside the limiter re-proceeds INWARD,
            // so it does not pass this interceptor twice (the one named
            // uncounted request per burst 429).
            addInterceptor(SimklBudgetInterceptor())
            // F2: a 429 is read before it is retried (burst vs a spent quota).
            addInterceptor(SimklRateLimitInterceptor())
            // F2: refresh-on-401, single-flight, exactly one retry. This is the
            // interceptor rather than forty call sites: a 401 can come back from
            // ANY of them, and a refresh wired into each would be forty chances
            // to forget one.
            addInterceptor(
                SimklAuthInterceptor(
                    refresh = { failedToken -> refreshBlocking(failedToken) }
                )
            )
            // Per-service request timing for the diagnostics perf block.
            .addInterceptor(NetworkTraceInterceptor())
        }
    }

    /**
     * The client a REFRESH travels on: no auth interceptor, so a 401 from the
     * token endpoint can never re-enter the refresh it came from.
     *
     * Its own derived client (the base pool is still shared) because the refresh
     * is issued with a synchronous `execute()` from inside another call's
     * interceptor: it must not queue behind the calls it is unblocking.
     */
    private val refreshClient by lazy {
        BaseHttpClient.derived {
            addInterceptor(
                SimklQueryInterceptor(
                    clientIdFor = { path ->
                        com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.clientIdFor(
                            path = path,
                            legacyId = clientId,
                            v2Id = clientIdV2,
                            isV2Session = true
                        )
                    }
                )
            )
        }
    }

    /** One refresh at a time: two would cut each other's grant off (F2). */
    private val refreshLock = Any()

    internal val api: SimklApiService by lazy {
        Retrofit.Builder()
            .baseUrl(
                SimklConfig.BASE_URL
            )
            .client(
                okHttpClient
            )
            .addConverterFactory(
                MoshiConverterFactory.create(
                    moshi
                )
            )
            .build()
            .create(
                SimklApiService::class.java
            )
    }

    /**
     * The same service on a client with a longer read window, for the one call
     * that downloads the entire library.
     *
     * Derived from [okHttpClient], so it keeps every interceptor (client id,
     * budget, 429 reading, 401 refresh) and the shared socket pool; only the
     * idle-read timeout changes. Simkl builds `/sync/all-items/shows` by walking
     * the account's library before it answers, and the 2026-12-03 paste
     * (`calls-simkl-legs: ... library=16` beside `cwFetch=33`) is the shape of a
     * call that keeps timing out while every small read beside it answers.
     */
    private val libraryApi: SimklApiService by lazy {
        Retrofit.Builder()
            .baseUrl(
                SimklConfig.BASE_URL
            )
            .client(
                okHttpClient
                    .newBuilder()
                    .readTimeout(LIBRARY_READ_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
            )
            .addConverterFactory(
                MoshiConverterFactory.create(
                    moshi
                )
            )
            .build()
            .create(
                SimklApiService::class.java
            )
    }

    private val allShowItemsMutex =
        Mutex()

    // Written under allShowItemsMutex, also read bare for cache checks;
    // @Volatile gives cross-thread visibility of the published list.
    @Volatile
    internal var cachedAllShowItems:
        SimklAllShowsResponse? = null

    @Volatile
    internal var cachedAllShowItemsFetchedAt =
        0L

    /**
     * When the blob now in [cachedAllShowItems] was minted ON SIMKL'S SIDE -
     * the network fetch's own clock, or the disk blob's `updatedAt` when the
     * snapshot was parsed out of the 12h file.
     *
     * Not [cachedAllShowItemsFetchedAt]: that is the clock the in-memory
     * freshness window runs on - `now` for a network fetch, and the blob's own
     * `updatedAt` for a disk read, so a cold start's file cannot pass for fresh
     * data (spec audit 2026-11-18, Data M4). A blob written before a watched
     * write and parsed out of the disk after a relaunch used to look brand new
     * on both clocks - which is exactly the reported miss, because the relaunch
     * is what served the pre-finish tally. The caught-up leg measures THIS
     * number against the last watched write (see [showLibraryStamp]).
     */
    @Volatile
    internal var cachedAllShowItemsBlobUpdatedAt =
        0L

    /**
     * The access token [cachedAllShowItems] was fetched with.
     *
     * Simkl auth is per-PROFILE, so this library belongs to exactly one
     * account. The cache used to be a single slot with no stamp, cleared on a
     * profile switch - and clearing is not enough on its own, exactly like the
     * Continue Watching feed (see [cachedContinueWatchingOwner]): a fetch that
     * STARTED under the profile the user just left resolves its token BEFORE
     * the switch but its disk slot AFTER it, so its result was served from
     * memory and written under the INCOMING profile's key for up to 12h. That
     * library is what the Upcoming rail's caught-up cards are built from, so
     * the symptom was the previous profile's Upcoming staying on the new one -
     * cleared by a force-close (memory) but not always (the poisoned disk
     * blob). Stamping the token makes every read and publish refuse another
     * account's library; two profiles deliberately sharing one Simkl token
     * still share it, which is correct.
     */
    @Volatile
    internal var cachedAllShowItemsToken: String? = null

    private val tmdbJsonCacheDao:
        TmdbJsonCacheDao? by lazy {
            context
                ?.applicationContext
                ?.let {
                    WatchHistoryDatabase
                        .getInstance(it)
                        .tmdbJsonCacheDao()
                }
        }

    init {
        // One-time sweep: builds before the per-profile disk-cache keys
        // stored Simkl blobs under GLOBAL keys in this shared cache table.
        // Those rows are now unreachable (all reads/writes go through the
        // profile-scoped diskKey()) and can hold ANOTHER account's data —
        // delete them once so they don't sit stale forever.
        //
        // Dispatched rather than resolved at construction: reaching the DAO
        // opens the Room database, and this constructor runs during the first
        // composition. Resolving it here would force the lazy on the calling
        // thread. The warm-up below covers it, so the sweep only needs to stay
        // out of the constructor's way.
        BackgroundWork.launch {
            runCatchingCancellable {
                tmdbJsonCacheDao?.deleteByKeys(
                    listOf(
                        "simkl:all_show_items",
                        "simkl:continue_watching",
                        "simkl:completed_movies"
                    )
                )
            }
        }
        warmUpReflectionStack()
    }

    /**
     * Forces this class's heavyweight lazies (Moshi's reflection setup, the
     * OkHttp client and the Retrofit service) off the main thread.
     *
     * Lazy alone would have moved this work rather than removed it from the
     * cold-start path: "first use" is a fetch on `viewModelScope`, which is
     * Dispatchers.Main.immediate, so the first `api` touch would still have
     * built the whole stack on the main thread — just later, trading a slow
     * first frame for slow first data. Priming on IO is what actually gets it
     * off the frame.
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
                    okHttpClient,
                    api
                )
            }
        }
    }

    // Scoped history DAO resolved per access so Continue Watching filtering
    // sees the ACTIVE profile's completed episodes (same per-access
    // rebinding pattern the other history consumers rely on).
    private val scopedHistoryDao: WatchHistoryDao?
        get() = context
            ?.applicationContext
            ?.let { appContext ->
                runCatching {
                    WatchHistoryDatabase
                        .getInstanceScoped(appContext)
                        .watchHistoryDao()
                }.getOrNull()
            }

    /**
     * True when the active profile's local history has a completed row for
     * the given episode of a show. Accepts both id flavors local rows use
     * (the raw imdb id and a "tmdb:<id>" parent). Failures read as false so
     * a DB problem can never blank the Continue Watching rail.
     */
    private suspend fun localCompletedEpisodeExists(
        parentIds: List<String>,
        season: Int,
        episode: Int
    ): Boolean {

        if (
            parentIds.isEmpty()
        ) {
            return false
        }

        val dao =
            scopedHistoryDao
                ?: return false

        return parentIds.any { parentId ->
            runCatchingCancellable {
                dao
                    .getCompletedForParent(parentId)
                    .any { row ->
                        row.season == season &&
                            row.episode == episode
                    }
            }.getOrDefault(false)
        }
    }

    /**
     * Watchlist (Plan to Watch) items for the Library tab: movies and
     * shows currently on the account's plan-to-watch list. Two GETs,
     * one per type; failures fail soft per type so a partial result
     * still renders.
     *
     * F4.3 (spec 2026-11-30): the two reads are now cached on the all-shows
     * blob's window (15 min memory / 12 h disk) instead of running on every
     * Library render. A failed leg serves its own half from the previous
     * snapshot - the per-type fail-soft rule is unchanged, and a failure never
     * publishes an empty list over a good one.
     */
    data class WatchlistRead(
        val items: List<LibraryItem>,
        val animePartial: Boolean = false
    )

    suspend fun getWatchlistItems(): List<LibraryItem> = getWatchlistRead().items

    suspend fun getWatchlistRead(): WatchlistRead {
        if (!isConfigured() || !hasToken()) return WatchlistRead(emptyList())
        val token = requireAccessToken()

        val cached = cachedWatchlistSnapshot
        if (
            cached != null &&
            cachedWatchlistToken == token &&
            System.currentTimeMillis() - cachedWatchlistFetchedAt <
                ALL_SHOW_ITEMS_TTL_MS
        ) {
            return WatchlistRead(watchlistItemsFrom(cached))
        }

        // Disk fallback, so a cold Library render does not spend the pair before
        // the list paints. The blob's own mint time ages it, as with the other
        // Simkl blobs.
        if (
            cached == null
        ) {
            val diskCached =
                readSimklJsonFromDisk(
                    tokenScopedDiskKey(
                        WATCHLIST_DISK_KEY_BASE,
                        token
                    )
                )

            if (
                diskCached != null &&
                System.currentTimeMillis() - diskCached.updatedAt <
                    ALL_SHOW_ITEMS_DISK_TTL_MS
            ) {
                val parsed =
                    runCatching {
                        watchlistJsonAdapter
                            .fromJson(
                                diskCached.json
                            )
                    }
                        .getOrNull()

                if (
                    parsed != null
                ) {
                    cachedWatchlistSnapshot =
                        parsed

                    cachedWatchlistFetchedAt =
                        diskCached.updatedAt

                    cachedWatchlistToken =
                        token

                    return WatchlistRead(watchlistItemsFrom(parsed))
                }
            }
        }

        // F2 (spec 2026-12-01, the daily budget): the watchlist pair is the
        // first read to go (40% of the read budget). The memory and disk
        // answers above have already run; with none, the list is simply short
        // this pass - the same fail-soft shape a failed leg has.
        if (!SimklDailyBudget.allows(SimklBudgetLeg.WATCHLIST)) {
            return cachedWatchlistSnapshot
                ?.takeIf { cachedWatchlistToken == token }
                ?.let { WatchlistRead(watchlistItemsFrom(it)) }
                ?: WatchlistRead(emptyList())
        }

        val moviesResponse =
            runCatchingCancellable {
                api.getWatchlistMovies(bearer(token))
                    .takeIf { response -> response.isSuccessful }
            }
                .getOrNull()

        val showsResponse =
            runCatchingCancellable {
                api.getWatchlistShows(bearer(token))
                    .takeIf { response -> response.isSuccessful }
            }
                .getOrNull()

        val animeResponse =
            runCatchingCancellable {
                api.getStatusAnimeRaw(bearer(token), "plantowatch")
                    .takeIf { response -> response.isSuccessful }
            }
                .getOrNull()
        val animeRaw = runCatching {
            animeResponse?.body()?.string()
        }.getOrNull()?.takeIf { raw ->
            parseSimklAnimePlanToWatchBody(raw) != null
        }
        val animeFailed = animeResponse == null || animeRaw == null

        val previous =
            cachedWatchlistSnapshot
                ?.takeIf { cachedWatchlistToken == token }

        val merged =
            SimklWatchlistSnapshot(
                movies =
                    moviesResponse?.body()
                        ?: previous?.movies
                        ?: SimklWatchlistMoviesResponse(),

                shows =
                    showsResponse?.body()
                        ?: previous?.shows
                        ?: SimklWatchlistShowsResponse(),

                animeRaw = animeRaw ?: previous?.animeRaw
            )

        // Neither leg answered: answer what we have (or nothing) and publish
        // nothing, so a transient failure cannot overwrite a good snapshot.
        if (
            moviesResponse == null &&
            showsResponse == null &&
            animeResponse == null
        ) {
            return WatchlistRead(watchlistItemsFrom(merged), animePartial = animeFailed)
        }
        // A partial anime leg is never cached as a complete snapshot: the next
        // entry retries it, while the rows already held still paint with the
        // Library's honest failed-remote state.
        if (animeFailed) {
            return WatchlistRead(watchlistItemsFrom(merged), animePartial = true)
        }

        val fetchedAt =
            System.currentTimeMillis()

        cachedWatchlistSnapshot =
            merged

        cachedWatchlistFetchedAt =
            fetchedAt

        cachedWatchlistToken =
            token

        runCatchingCancellable {
            tmdbJsonCacheDao?.upsert(
                TmdbJsonCacheEntity(
                    key =
                        tokenScopedDiskKey(
                            WATCHLIST_DISK_KEY_BASE,
                            token
                        ),

                    json =
                        watchlistJsonAdapter
                            .toJson(
                                merged
                            ),

                    updatedAt =
                        fetchedAt
                )
            )
        }

        return WatchlistRead(watchlistItemsFrom(merged), animePartial = animeFailed)
    }

    /** The Library rows for one cached plan-to-watch snapshot. */
    private fun watchlistItemsFrom(
        snapshot: SimklWatchlistSnapshot
    ): List<LibraryItem> {
        val out = mutableListOf<LibraryItem>()

        snapshot.movies.movies.forEach { entry ->
            val movie = entry.movie ?: return@forEach
            out += LibraryItem(
                source = LibrarySource.SIMKL_WATCHLIST,
                mediaType = "movie",
                title = movie.title ?: "Untitled",
                year = movie.year,
                posterUrl = normalizePosterUrl(movie.poster),
                imdbId = movie.ids?.imdb?.takeIf { it.isNotBlank() },
                tmdbId = movie.ids?.tmdb?.takeIf { it > 0 },
                simklId = movie.ids?.simkl,
                simklSlug = movie.ids?.slug?.takeIf { it.isNotBlank() }
            )
        }

        snapshot.shows.shows.forEach { item ->
            val show = item.show ?: return@forEach
            out += LibraryItem(
                source = LibrarySource.SIMKL_WATCHLIST,
                mediaType = "series",
                title = show.title ?: "Untitled",
                year = show.year,
                posterUrl = normalizePosterUrl(show.poster),
                imdbId = show.ids?.imdb?.takeIf { it.isNotBlank() },
                tmdbId = show.ids?.tmdb?.takeIf { it > 0 },
                simklId = show.ids?.simkl,
                simklSlug = show.ids?.slug?.takeIf { it.isNotBlank() }
            )
        }

        snapshot.animeRaw?.let { raw ->
            parseSimklAnimePlanToWatchBody(raw)?.forEach { item ->
                out += item.copy(source = LibrarySource.SIMKL_WATCHLIST)
            }
        }

        return out
    }

    /**
     * Add to Watchlist (Plan to Watch): POST /sync/add-to-list with the
     * destination status on EACH item. Title/year ride along so Simkl can
     * resolve titles that only carry a TMDB id.
     *
     * The status used to be sent once, on the request root, which Simkl no
     * longer accepts — it answers `400 empty_field` — so every mirror from
     * "Add to Library" failed while the local My List write succeeded and
     * the menu closed silently. The response is read too: a 201 whose item
     * came back under `not_found` is a rejection, not a save.
     */
    suspend fun addToWatchlist(
        mediaType: String,
        imdbId: String?,
        tmdbId: Int?,
        simklId: Int?,
        title: String?,
        year: Int?
    ): Boolean {
        if (!isConfigured() || !hasToken()) return false
        val ids = SimklAddToListIds(
            // An IMDb id must LOOK like one: `LibraryIds.split` passes an unknown
            // flavor (an add-on's "kitsu:42") through on the imdb side so the
            // title still lands locally, and sending that as `imdb:` is rejected
            // by Simkl (see LS-P2-16). The MDBList mirror already guards this.
            imdb = imdbId?.takeIf { it.isNotBlank() && it.startsWith("tt") },
            tmdb = tmdbId?.takeIf { it > 0 },
            simkl = simklId
        )
        if (ids.imdb == null && ids.tmdb == null && ids.simkl == null) {
            return false
        }

        val isMovie = mediaType.lowercase() == "movie"
        val entry = SimklAddToListEntry(
            to = "plantowatch",
            title = title,
            year = year,
            ids = ids
        )
        val body = SimklAddToListRequest(
            movies = if (isMovie) listOf(entry) else emptyList(),
            shows = if (!isMovie) listOf(entry) else emptyList()
        )

        return runCatchingCancellable {
            val response = api.addToWatchlist(bearer(requireAccessToken()), body)
            val landed = response.isSuccessful && response.body()?.landed != false
            // F4.3: the list is cached now, so this app's own edit has to drop
            // the snapshot - otherwise the row just added (or removed) would
            // keep its old answer for the whole memory window and, through the
            // untouched disk blob, for longer. Only a LANDED edit clears.
            if (landed) clearWatchlistCache()
            landed
        }.getOrDefault(false)
    }

    /**
     * Removes one title from the viewer's Simkl list, without recording a watch
     * event and without touching watched history.
     *
     * Simkl has no dedicated remove route. The documented path -
     * `POST /sync/history/remove` with the item alone - deletes the title from
     * the user's LIBRARY *and* their watch history, and clears its rating with
     * it; using it to un-save a plan-to-watch title would destroy data the
     * viewer never asked to lose, so it is not used here.
     *
     * `POST /sync/add-to-list` with `to: "remove"` is the list-only inverse
     * (the endpoint operates on the five watchlist statuses, and this value
     * takes the item out of them). Simkl documents it as a legacy value not to
     * be used in new integrations, which is exactly why this is spelled
     * carefully: it is sent only from an explicit un-save, its answer is read
     * (`landed`), and a refusal is this function's false - nothing is lost if
     * the value ever stops being accepted, because a rejected request leaves
     * the account unchanged and the row reports the failure.
     */
    suspend fun removeFromWatchlist(
        mediaType: String,
        imdbId: String?,
        tmdbId: Int?,
        simklId: Int?
    ): Boolean {
        if (!isConfigured() || !hasToken()) return false
        val ids = SimklAddToListIds(
            imdb = imdbId?.takeIf { it.isNotBlank() && it.startsWith("tt") },
            tmdb = tmdbId?.takeIf { it > 0 },
            simkl = simklId
        )
        if (ids.imdb == null && ids.tmdb == null && ids.simkl == null) {
            return false
        }

        val isMovie = mediaType.lowercase() == "movie"
        val entry = SimklAddToListEntry(to = "remove", ids = ids)
        val body = SimklAddToListRequest(
            movies = if (isMovie) listOf(entry) else emptyList(),
            shows = if (!isMovie) listOf(entry) else emptyList()
        )

        return runCatchingCancellable {
            val response = api.addToWatchlist(bearer(requireAccessToken()), body)
            val landed = response.isSuccessful && response.body()?.landed != false
            // F4.3: the list is cached now, so this app's own edit has to drop
            // the snapshot - otherwise the row just added (or removed) would
            // keep its old answer for the whole memory window and, through the
            // untouched disk blob, for longer. Only a LANDED edit clears.
            if (landed) clearWatchlistCache()
            landed
        }.getOrDefault(false)
    }

    private val allShowsJsonAdapter:
        JsonAdapter<SimklAllShowsResponse> =
        moshi.adapter(
            SimklAllShowsResponse::class.java
        )

    private val continueWatchingJsonAdapter:
        JsonAdapter<List<SimklContinueWatchingItem>> =
        moshi.adapter(
            Types.newParameterizedType(
                List::class.java,
                SimklContinueWatchingItem::class.java
            )
        )

    private val completedMovieKeysJsonAdapter:
        JsonAdapter<List<String>> =
        moshi.adapter(
            Types.newParameterizedType(
                List::class.java,
                String::class.java
            )
        )

    /**
     * The connect page's last computed totals, as `[series, movies]` (F6,
     * 2026-12-03). A list of two ints rather than a model because this is the
     * smallest thing that can hold the answer, and it is written by the one
     * place that has it.
     */
    private val watchedCountsJsonAdapter:
        JsonAdapter<List<Int>> =
        moshi.adapter(
            Types.newParameterizedType(
                List::class.java,
                Int::class.javaObjectType
            )
        )

    /** The merged completed-shows tallies, as one list (F2, spec 2026-11-30). */
    private val completedTalliesJsonAdapter:
        JsonAdapter<List<SimklWatchingShowItem>> =
        moshi.adapter(
            Types.newParameterizedType(
                List::class.java,
                SimklWatchingShowItem::class.java
            )
        )

    private val completedMovieKeysMutex =
        Mutex()

    /**
     * Serializes the live-scrobble POSTs, exactly as MdbListClient's
     * `scrobbleSendMutex` does and for the same reason.
     *
     * Each action runs out of cancellation's reach ([uncancellable]), so a
     * play followed by an immediate exit leaves "start" and "stop" in flight as
     * two independent requests whose wire order is whatever the scheduler
     * chooses. A start landing after its own stop resurrects a now-playing
     * session for a finished title - the ghost Continue Watching card. A lock
     * makes the order the order the player asked for it.
     */
    internal val scrobbleSendMutex =
        Mutex()

    @Volatile
    internal var cachedCompletedMovieKeys:
        Set<String>? =
        null

    @Volatile
    internal var cachedCompletedMovieKeysFetchedAt =
        0L

    /** The access token [cachedCompletedMovieKeys] was fetched with; see
     *  [cachedAllShowItemsToken] for why the stamp is required. */
    @Volatile
    internal var cachedCompletedMovieKeysToken: String? = null

    /**
     * The plan-to-watch snapshot behind [getWatchlistItems] (F4.3, spec
     * 2026-11-30).
     *
     * Both reads were uncached: every Library render spent two calls for a list
     * that changes only when the user edits it. Cached on the all-shows blob's
     * own window (15 min memory / 12 h disk) rather than a new pair of TTLs -
     * the stop rule F4.3 states. Token-stamped like the other account data, so a
     * profile switch can never serve the other account's list.
     */
    @Volatile
    internal var cachedWatchlistSnapshot: SimklWatchlistSnapshot? = null

    @Volatile
    internal var cachedWatchlistFetchedAt = 0L

    @Volatile
    internal var cachedWatchlistToken: String? = null

    private val watchlistJsonAdapter:
        JsonAdapter<SimklWatchlistSnapshot> =
        moshi.adapter(
            SimklWatchlistSnapshot::class.java
        )

    /**
     * Simkl is usable as soon as a client id is present - and only then.
     *
     * This used to also require SIMKL_CLIENT_SECRET, which was wrong twice
     * over: the app authenticates through Simkl's PIN (device) flow, where
     * only client_id is ever sent, so the secret gated Simkl on a value
     * nothing consumed; and having it compiled into the APK (buildConfigField)
     * published a live secret in a public GPL-3.0 repository. Both halves are
     * gone - see the SIMKL_CLIENT_ID comment in app/build.gradle.kts - so the
     * check now says exactly what it means. A build with a client id and no
     * secret is fully functional, which is the point.
     */
    fun isConfigured(): Boolean {
        return clientId.isNotBlank()
    }

    /** True when the grant was refused and only a reconnect will fix it. */
    fun needsReconnect(): Boolean =
        prefs?.getBoolean(SimklAuthV2Rules.PREFS_NEEDS_RECONNECT_KEY, false) == true &&
            getSavedAccessToken()?.isNotBlank() == true

    fun hasToken(): Boolean {
        // NOTE: deliberately no logging here - this getter is polled on the
        // UI/main thread several times a second, and logging on every call
        // flooded logcat so heavily it crashed logd and drowned out real
        // diagnostics (just like the trailer resolver lines here).
        return !getSavedAccessToken().isNullOrBlank()
    }

    fun getSavedAccessToken(): String? {
        return prefs?.getString(
            KEY_ACCESS_TOKEN,
            null
        )
    }

    /**
     * The connected account's display name, cached (spec 2026-11-14, F1).
     *
     * The Settings row has to name the account offline as well as online, and
     * "which Simkl account is this" does not change between two entries of the
     * pane - so the name is written once, beside the token, and read from here.
     * It sits in the same encrypted, profile-scoped store as the token and is
     * removed with it, which is what makes a reconnect-as-someone-else show the
     * new name and never the old one.
     */
    fun accountName(): String? =
        prefs?.getString(KEY_ACCOUNT_NAME, null)?.takeIf { it.isNotBlank() }

    fun saveAccountName(name: String?) {
        val trimmed = name?.trim()?.takeIf { it.isNotBlank() } ?: return
        prefs?.edit()?.putString(KEY_ACCOUNT_NAME, trimmed)?.apply()
        // F1: the link state's whole content is this name, and the name is only
        // known after an account read - which happens AFTER the session was
        // saved. Publishing on the save alone would share a marker that can name
        // nobody, so the name landing is the second half of the publish.
        publishLinkState()
    }

    /**
     * Shares the V2 LINK STATE with the account: the display name + a V2 marker,
     * and no token material of any kind (spec 2026-11-16, V2 link-state sync F1).
     *
     * This is the answer to "make Simkl V2 sync device to device" that is true:
     * the SESSION cannot travel (two devices sharing one refresh token cut each
     * other off), but the fact that the profile is linked - and to which account -
     * can. A sibling that reads it offers its own device flow instead of the
     * viewer having to remember to link there too.
     *
     * Silent when there is nothing to say: no V2 session, or a name that has not
     * been resolved yet. See [SimklLinkRules.shouldPublish].
     */
    fun publishLinkState() {
        if (session()?.isV2 != true) return
        val appContext = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext ?: return
        if (!com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.hasSimklLinkToPublish(appContext)) {
            return
        }
        com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
            appContext,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_SIMKL_LINK,
            com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildSimklLink(appContext)
        )
    }

    /**
     * The account this device should OFFER to link, or null (F3).
     *
     * "Linked as <name> on another device" is shown only to a device that holds
     * no session of its own and has not deliberately disconnected - see
     * [SimklLinkRules.offerName] for the four ways to get null. The offer is a
     * button, never a popup: nothing here starts a flow by itself.
     */
    fun linkOfferName(): String? = SimklLinkRules.offerName(
        hasSession = hasToken(),
        signedOut = prefs?.getBoolean(SimklAuthRules.SIGNED_OUT_FIELD, false) == true,
        offerSuppressed = prefs?.getBoolean(SimklLinkRules.PREFS_OFFER_OFF_FIELD, false) == true,
        linkedName = prefs?.getString(SimklLinkRules.PREFS_LINKED_NAME_FIELD, null)
    )

    /** Drops the cached name with the session, so a sign-out cannot name an account. */
    fun clearAccountName() {
        prefs?.edit()?.remove(KEY_ACCOUNT_NAME)?.apply()
    }

    /**
     * Instance-level half of the profile-switch reset (called via the
     * companion's [Companion.clearTransientCaches]): clears the completed-
     * shows / completed-movies snapshots, which live per-instance.
     */
    fun clearWatchedCachesForProfileSwitch() {
        cachedAllShowItems = null
        cachedAllShowItemsFetchedAt = 0L
        cachedAllShowItemsBlobUpdatedAt = 0L
        cachedAllShowItemsToken = null
        cachedCompletedMovieKeys = null
        cachedCompletedMovieKeysFetchedAt = 0L
        cachedCompletedMovieKeysToken = null
        cachedWatchlistSnapshot = null
        cachedWatchlistFetchedAt = 0L
        cachedWatchlistToken = null
    }

    fun clearAuth() {
        // Read BEFORE anything is removed: the revoke needs the token, and the
        // publish rule below needs to know which registration issued it.
        val signedOutSession = session()
        val accountKeyToDrop = context?.let { simklBudgetAccountKey(it) }.orEmpty()

        cachedContinueWatching =
            null

        cachedContinueWatchingFetchedAt =
            0L

        cachedContinueWatchingToken =
            ""

        // The tallies belong to the account being signed out of (F2).
        cachedCompletedShowTallies =
            null

        cachedCompletedShowTalliesFetchedAt =
            0L

        cachedCompletedShowTalliesOwner =
            ""

        cachedCompletedShowTalliesToken =
            ""

        // A fetch from the signed-out account must not repopulate the feed
        // after this clear (see continueWatchingEpoch).
        bumpContinueWatchingEpoch()

        cachedAllShowItems =
            null

        cachedAllShowItemsFetchedAt =
            0L

        cachedAllShowItemsBlobUpdatedAt =
            0L

        cachedAllShowItemsToken =
            null

        cachedCompletedMovieKeys =
            null

        cachedCompletedMovieKeysFetchedAt =
            0L

        cachedCompletedMovieKeysToken =
            null

        cachedWatchlistSnapshot =
            null

        cachedWatchlistFetchedAt =
            0L

        cachedWatchlistToken =
            null

        // Every key shape, resolved HERE: the removal below drops the very
        // token the account-scoped keys are built from, and the coroutine
        // only sweeps the disk after it is gone.
        val diskKeysToDrop =
            listOf(
                ALL_SHOW_ITEMS_DISK_KEY_BASE,
                CONTINUE_WATCHING_DISK_KEY_BASE,
                COMPLETED_TALLIES_DISK_KEY_BASE,
                COMPLETED_MOVIES_DISK_KEY_BASE,
                // The stored totals belong to the account that is leaving
                // (F6): a reconnect as someone else must not inherit them.
                WATCHED_COUNTS_DISK_KEY_BASE,
                WATCHLIST_DISK_KEY_BASE
            ).flatMap { base ->
                simklDiskKeys(
                    base
                )
            }

        BackgroundWork.launch {
            runCatchingCancellable {
                tmdbJsonCacheDao?.deleteByKeys(
                    diskKeysToDrop
                )
            }
        }

        val editor = prefs
            ?.edit()
            ?.remove(
                KEY_ACCESS_TOKEN
            )
            ?.remove(
                KEY_REFRESH_TOKEN
            )
            ?.remove(
                KEY_EXPIRES_AT_MS
            )
            ?.remove(
                KEY_SCOPE
            )
            // The cached name belongs to the account that just left: keeping
            // it would let a reconnect as someone else show the old name.
            ?.remove(
                KEY_ACCOUNT_NAME
            )
            ?.remove(SimklAuthV2Rules.PREFS_NEEDS_RECONNECT_KEY)
            ?.remove(
                KEY_LAST_WATCHED_ACTIVITY_ALL
            )
            ?.remove(
                KEY_LAST_WATCHED_ACTIVITY_STAMPS
            )

        // Queued writes belong to the account that just left. Drop them (count
        // only in diagnostics) so a reconnect as another account never lands them.
        context?.let { ctx ->
            runCatching { SimklCompletionQueue.dropForAccount(ctx, accountKeyToDrop) }
        }
        // F3: a V2 sign-out is DEVICE-LOCAL and writes no tombstone. V2 tokens
        // belong to one device, so there is no shared session to end - and a
        // tombstone would sign out a sibling the viewer never touched. A V1
        // session (still account-wide) keeps the tombstone it always had, so the
        // shared legacy session is retired everywhere, exactly as before.
        val legacy = signedOutSession?.isV2 != true
        if (legacy) {
            editor?.putBoolean(SimklAuthRules.SIGNED_OUT_FIELD, true)
        } else {
            editor?.remove(SimklAuthRules.SIGNED_OUT_FIELD)
        }
        // F4: "not this device, not now" - device-local, never published. The
        // link state itself is left exactly as it is (removing it would be the
        // one thing the spec forbids), so a device whose data was cleared, and
        // any fresh device, still gets the offer.
        editor?.putBoolean(SimklLinkRules.PREFS_OFFER_OFF_FIELD, true)
        editor?.apply()

        // F5: V2 has a revoke, so a disconnect really ends the grant. Best-effort
        // and off the calling thread: the local session is already gone, and a
        // revoke that fails offline must never leave the viewer signed in - it is
        // reported, not retried.
        signedOutSession?.let { session ->
            BackgroundWork.launch {
                val revoked = runCatchingCancellable {
                    revokeBlocking(session.refreshToken ?: session.accessToken)
                }.getOrDefault(false)
                Log.i(
                    TAG,
                    if (revoked) "Simkl grant revoked" else "Simkl revoke failed (session dropped locally)"
                )
            }
        }

        // Cross-device sync: only the LEGACY session is shared, so only its
        // sign-out is propagated. A V2 sign-out publishes nothing.
        if (legacy) publishSimklAuthToSync()
        context?.let { ctx ->
            runCatching {
                com.kennyb1201.kbstream.work.SimklSyncWorker.syncSchedule(ctx)
            }
        }
    }

    /**
     * Publishes this profile's Simkl session blob immediately (connect and
     * disconnect paths). This bypasses the bulk push's "nothing to publish"
     * skip on purpose: a deliberate disconnect has no token but must still
     * reach the other devices as a tombstone (see [SimklAuthRules]).
     */
    private fun publishSimklAuthToSync() {
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let { appContext ->
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                appContext,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_SIMKL_AUTH,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildSimklAuth(appContext)
            )
        }
    }

    // ── AUTH V2: the device flow (spec 2026-11-16, F1) ──────────────────

    /** True when this build can start a V2 grant at all. */
    fun canStartDeviceAuthorization(): Boolean =
        SimklAuthV2Rules.clientIdFor(
            path = "oauth2/device",
            legacyId = clientId,
            v2Id = clientIdV2,
            isV2Session = true
        ).isNotBlank()

    /**
     * `POST /oauth2/device`: the code the viewer types, and where to send them.
     *
     * The requested scope is normative ([SimklAuthV2Rules.SCOPE]): a grant can
     * never grow, so asking for read only would leave every mark-watched failing
     * on a token that never had permission to make it - and the only fix would be
     * another authorisation by the viewer.
     */
    private fun flowProfileId(): String? =
        context?.let {
            com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(it)
        } ?: com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let {
            com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(it)
        }

    internal suspend fun startDeviceAuthorization(
        profileId: String? = flowProfileId()
    ): SimklDeviceAuthorization = ProfileBinding.withProfile(profileId) {
        require(canStartDeviceAuthorization()) { "SIMKL_CLIENT_ID is missing" }

        val id = SimklAuthV2Rules.clientIdFor(
            path = "oauth2/device",
            legacyId = clientId,
            v2Id = clientIdV2,
            isV2Session = true
        )
        val response = api.requestDeviceCode(
            SimklDeviceAuthRequest(clientId = id, scope = SimklAuthV2Rules.SCOPE)
        )
        val body = response.body()
        val deviceCode = body?.deviceCode?.takeIf { it.isNotBlank() }
        val userCode = body?.userCode?.takeIf { it.isNotBlank() }
        if (!response.isSuccessful || body == null || deviceCode == null || userCode == null) {
            val error = body?.error?.takeIf { it.isNotBlank() } ?: errorCodeOf(response)
            throw IllegalStateException(deviceCodeFailureMessage(response.code(), error))
        }

        val verification = body.verificationUri?.takeIf { it.isNotBlank() }
            ?: SimklAuthV2Rules.VERIFICATION_URL
        SimklDeviceAuthorization(
            deviceCode = deviceCode,
            // Shown as XXXX-YYYY whatever the server sent: the viewer reads it
            // off a 10-foot screen and types it on a phone.
            userCode = SimklAuthV2Rules.formatUserCode(userCode),
            verificationUri = verification,
            // The QR encodes the COMPLETE uri - it pre-fills the code, and the
            // consent screen still stands between the scan and the grant.
            verificationUriComplete = body.verificationUriComplete
                ?.takeIf { it.isNotBlank() }
                ?: verification,
            expiresInSeconds = body.expiresIn?.takeIf { it > 0L }?.toInt()
                ?: SimklAuthV2Rules.DEVICE_CODE_TTL_SECONDS.toInt(),
            intervalSeconds = body.interval?.takeIf { it > 0L }?.toInt()
                ?: SimklAuthV2Rules.POLL_INTERVAL_SECONDS.toInt()
        )
    }

    /**
     * One poll of the device code, and the persistence of what it grants.
     *
     * A 200-with-token is TERMINAL and the pair is saved before anything else:
     * Simkl consumes the code at exchange, so re-polling it can only answer
     * `expired_token`.
     */
    internal suspend fun pollDeviceAuthorization(
        deviceCode: String,
        elapsedSeconds: Long,
        expiresInSeconds: Int,
        intervalSeconds: Int,
        profileId: String? = flowProfileId()
    ): SimklPollOutcome = ProfileBinding.withProfile(profileId) {
        val id = SimklAuthV2Rules.clientIdFor(
            path = "oauth2/token",
            legacyId = clientId,
            v2Id = clientIdV2,
            isV2Session = true
        )
        val response = runCatchingCancellable {
            api.pollDeviceToken(
                SimklDeviceTokenRequest(deviceCode = deviceCode, clientId = id)
            )
        }.getOrNull() ?: return@withProfile SimklPollOutcome(
            state = SimklAuthV2Rules.Poll.FAILED,
            message = "Could not reach Simkl."
        )

        val body = response.body()
        val error = body?.error?.takeIf { it.isNotBlank() } ?: errorCodeOf(response)
        val state = SimklAuthV2Rules.poll(
            statusCode = response.code(),
            hasToken = !body?.accessToken.isNullOrBlank(),
            elapsedSeconds = elapsedSeconds,
            expiresInSeconds = expiresInSeconds,
            error = error
        )
        if (state != SimklAuthV2Rules.Poll.APPROVED) {
            return@withProfile SimklPollOutcome(
                state = state,
                message = pollMessage(state),
                intervalSeconds = if (state == SimklAuthV2Rules.Poll.SLOW_DOWN) {
                    SimklAuthV2Rules.slowedIntervalSeconds(intervalSeconds)
                } else {
                    null
                }
            )
        }

        val granted = body
        val access = granted?.accessToken?.takeIf { it.isNotBlank() }
            ?: return@withProfile SimklPollOutcome(
                state = SimklAuthV2Rules.Poll.FAILED,
                message = "Simkl approved the code but sent no token."
            )
        // F1's case rule: V1 said `bearer`, V2 says `Bearer`. Every request this
        // app makes sends `Bearer`, so a scheme it cannot use is named rather
        // than stored and silently rejected later.
        if (granted.tokenType != null && !SimklAuthV2Rules.isBearerTokenType(granted.tokenType)) {
            return@withProfile SimklPollOutcome(
                state = SimklAuthV2Rules.Poll.MISCONFIGURED,
                message = "Simkl granted a token type this app cannot use."
            )
        }

        saveSession(
            SimklSession(
                accessToken = access,
                refreshToken = granted.refreshToken?.takeIf { it.isNotBlank() },
                expiresAtEpochMillis = SimklAuthV2Rules.expiresAtEpochMillis(
                    nowMs = System.currentTimeMillis(),
                    expiresInSeconds = granted.expiresIn
                ),
                scope = granted.scope
            )
        )
        SimklPollOutcome(state = SimklAuthV2Rules.Poll.APPROVED)
    }

    private fun pollMessage(state: SimklAuthV2Rules.Poll): String? = when (state) {
        SimklAuthV2Rules.Poll.EXPIRED -> "That code expired. Generating a new one…"
        SimklAuthV2Rules.Poll.DENIED -> "Simkl approval was declined."
        SimklAuthV2Rules.Poll.MISCONFIGURED ->
            "Simkl rejected this app's client id. Reinstall a build with a working one."
        SimklAuthV2Rules.Poll.FAILED -> "Could not reach Simkl."
        else -> null
    }

    private fun deviceCodeFailureMessage(statusCode: Int, error: String?): String =
        when (error?.trim()?.lowercase()) {
            "invalid_client", "unauthorized_client" ->
                "Simkl rejected this app's client id (invalid_client). Reinstall a build " +
                    "with a working SIMKL_CLIENT_ID_V2."
            "invalid_scope" ->
                "Simkl refused the scopes this app asks for (invalid_scope): " +
                    SimklAuthV2Rules.SCOPE
            null -> "Simkl could not issue a code (HTTP $statusCode)."
            else -> "Simkl could not issue a code ($error)."
        }

    /** The `error` code out of a non-2xx body, which Retrofit leaves unparsed. */
    private fun errorCodeOf(response: retrofit2.Response<*>): String? =
        errorFieldOf(
            runCatching {
                response.errorBody()?.string()
            }.getOrNull()
        )

    /**
     * The `error` field of an error body that has already been read into a
     * string.
     *
     * The same field the rate-limit interceptor reads, and the one that says
     * WHICH limit a 429 spent (F1, 2026-11-19). An unreadable body answers null,
     * which the classifier treats as a burst - never as a daily quota, because
     * the cheap mistake is a short park and the expensive one is sleeping
     * through an afternoon on a bad guess.
     */
    // internal for the write-leg extensions in SimklHistoryWrites/
    // SimklPlaybackTracking: the playback park now records the class its body
    // named (spec 2026-12-01, F3), and this is the one place the field is
    // parsed.
    internal fun errorFieldOf(body: String?): String? =
        runCatching {
            val raw = body?.takeIf { it.isNotBlank() } ?: return@runCatching null
            org.json.JSONObject(raw).optString("error").takeIf { it.isNotBlank() }
        }.getOrNull()

    /**
     * Parks a read that failed with an exception, for what the failure says
     * (F1, 2026-11-19).
     *
     * The success-typed endpoints (the CW feed, the activities poll) surface a
     * non-2xx as a Retrofit `HttpException`, so the 429's header and body are on
     * its `response()`. A daily-quota 429 has to park for the whole header here
     * too, or this leg keeps polling through the spent quota while the
     * all-shows read sits out the reset.
     */
    private fun parkAfterReadFailure(error: Throwable) {
        val response =
            (error as? retrofit2.HttpException)
                ?.response()

        if (response == null) {
            parkReads(code = null, retryAfter = null)
            return
        }

        parkReads(
            code = response.code(),
            retryAfter = response.headers()["Retry-After"],
            bodyError = errorFieldOf(
                runCatching {
                    response.errorBody()?.string()
                }.getOrNull()
            )
        )
    }

    /**
     * F2 (2026-11-19): the activities poll parks on a 429 like every other read.
     *
     * It was 41 of the last 100 requests in the rate-limited debug log, because
     * it caught the failure, answered "unchanged", and re-fired on the next
     * cycle - nothing recorded that the last attempt had been refused. Only a
     * 429 parks: any other failure stays answered as unchanged exactly as
     * before, and a 500 must not delay the next poll.
     */
    private fun parkAfterActivitiesFailure(error: Throwable) {
        val response =
            (error as? retrofit2.HttpException)
                ?.response()
                ?: return

        if (response.code() != 429) return

        parkReads(
            code = response.code(),
            retryAfter = response.headers()["Retry-After"],
            bodyError = errorFieldOf(
                runCatching {
                    response.errorBody()?.string()
                }.getOrNull()
            )
        )
    }

    suspend fun getActivities(
        accessToken: String =
            requireAccessToken()
    ): SimklActivitiesResponse {

        require(
            clientId.isNotBlank()
        ) {
            "SIMKL_CLIENT_ID is missing"
        }

        return api.getActivities(
            authorization =
                bearer(
                    accessToken
                )
        )
    }

    suspend fun hasWatchedActivityChanged(
        accessToken: String =
            requireAccessToken()
    ): Boolean {

        if (
            !isConfigured() ||
            !hasToken()
        ) {
            return false
        }

        // F2 (2026-11-19): the activities poll answers "unchanged" from the park
        // instead of spending the call - the same gate the other read paths use.
        if (readsAreParked()) return false

        // F2 (spec 2026-12-01, the daily budget): at 40% of the read budget the
        // worker tick skips its Simkl call entirely. "Unchanged" is the answer
        // the park already gives, and a skipped tick costs nothing: the next
        // scheduled one asks again after the reset.
        if (!SimklDailyBudget.allows(SimklBudgetLeg.ACTIVITIES)) return false

        val activities =
            runCatchingCancellable {
                activitiesShared(
                    accessToken
                )
            }
                .onFailure {
                    Log.e(
                        "SIMKL_REPO",
                        "getActivities failed: " +
                            it.message,
                        it
                    )
                    // F2: a 429 here is a read refusal like any other, and the
                    // poll must not re-fire through it.
                    parkAfterActivitiesFailure(it)
                }
                .getOrNull()
                ?: return false

        val latest =
            activities.all
                ?.trim()
                .orEmpty()

        if (
            latest.isBlank()
        ) {
            Log.e(
                "SIMKL_REPO",
                "activities.all was blank; " +
                    "treating as unchanged"
            )

            return false
        }

        val saved =
            getSavedWatchedActivityAll()
                .orEmpty()

        val changed =
            saved != latest

        Log.e(
            "SIMKL_REPO",
            "hasWatchedActivityChanged " +
                "changed=$changed " +
                "saved=$saved " +
                "latest=$latest"
        )

        return changed
    }

    suspend fun markWatchedActivitySynced(
        accessToken: String =
            requireAccessToken()
    ) {

        if (
            !isConfigured() ||
            !hasToken()
        ) {
            return
        }

        // The profile this stamp belongs to, captured before the network call:
        // the write below resolves the ACTIVE profile's scoped store at write
        // time, and the activity token is compared per profile. A switch
        // mid-fetch used to stamp the OLD account's token into the NEW
        // profile's store, which then read the two as equal and skipped its own
        // watched-activity refreshes - a stale badge set with a clean dashboard,
        // the shape the poison sweep exists to clean up after.
        val ownerAtStart =
            activeOwner()

        // F2 (2026-11-19): nothing to stamp from a park - the call is not made.
        if (readsAreParked()) return

        val activities =
            runCatchingCancellable {
                activitiesShared(
                    accessToken
                )
            }
                .onFailure {
                    Log.e(
                        "SIMKL_REPO",
                        "markWatchedActivitySynced " +
                            "getActivities failed: " +
                            it.message,
                        it
                    )
                    // F2: the stamp is best-effort, but the 429 is not - park on
                    // it so the next cycle's reads stop re-firing.
                    parkAfterActivitiesFailure(it)
                }
                .getOrNull()
                ?: return

        val latest =
            activities.all
                ?.trim()
                .orEmpty()

        if (
            latest.isBlank()
        ) {
            return
        }

        if (
            activeOwner() != ownerAtStart
        ) {
            Log.w(
                "SIMKL_REPO",
                "watched-activity stamp dropped: profile switched mid-fetch"
            )
            return
        }

        saveWatchedActivityAll(
            latest
        )
        // The per-section stamps travel with the account-wide one (2026-11-21,
        // rule 5): they are what lets the next preload fetch only the half of
        // the markers that moved.
        SimklActivityStamps.of(activities)?.let { saveWatchedActivityStamps(it) }

        Log.e(
            "SIMKL_REPO",
            "markWatchedActivitySynced " +
                "saved activity all=$latest"
        )
    }

    /**
     * Which marker half the account changed since the last stamp (rule 5).
     *
     * The delta sibling of [hasWatchedActivityChanged], which answered one
     * boolean for the whole account. Answers [SimklSectionChanges.none] for
     * every state that is not a usable answer - not configured, parked, a failed
     * poll - exactly as the boolean did, so a caller that only knows the old
     * question behaves as it always did: no refresh this pass, retry later.
     */
    internal suspend fun watchedActivityChanges(): SimklSectionChanges {
        if (!isConfigured() || !hasToken()) return SimklSectionChanges.none
        if (readsAreParked()) return SimklSectionChanges.none

        val activities =
            runCatchingCancellable {
                activitiesShared()
            }
                .onFailure {
                    Log.e(
                        "SIMKL_REPO",
                        "watchedActivityChanges getActivities failed: " + it.message,
                        it
                    )
                    parkAfterActivitiesFailure(it)
                }
                .getOrNull()
                ?: return SimklSectionChanges.none

        val latest = SimklActivityStamps.of(activities) ?: return SimklSectionChanges.none
        return latest.changesSince(getSavedWatchedActivityStamps())
    }

    /**
     * Auth header for the outbound tracking calls in
     * [com.kennyb1201.kbstream.data.simkl.SimklHistoryWrites] and
     * [com.kennyb1201.kbstream.data.simkl.SimklPlaybackTracking]. Those are
     * [SimklRepository] extensions, so they cannot reach the token helpers
     * directly the way the members below can.
     */
    internal fun trackedAuthHeader(): String = bearer(requireAccessToken())

    /**
     * Access token for the read helpers in
     * [com.kennyb1201.kbstream.data.simkl.SimklReads]. Same reason as
     * [trackedAuthHeader]: those are [SimklRepository] extensions.
     */
    internal fun trackedAccessToken(): String = requireAccessToken()

    /** Auth header for an explicit token; twin of [trackedAuthHeader]. */
    internal fun trackedAuthHeaderFor(token: String): String = bearer(token)

    /*
     * Outbound scrobble: record a completed movie or episode to the
     * user's Simkl history (POST /sync/history). Called from the player
     * when playback completes; failures are logged, never thrown, so
     * playback is never blocked by tracking.
     *
     * Bodies live in SimklHistoryWrites.kt.
     */
    suspend fun pushWatchedMovie(
        imdbId: String,
        title: String? = null,
        tmdbId: Int? = null
    ): Boolean = pushWatchedMovieImpl(imdbId, title, tmdbId)

    /*
     * Outbound scrobble: record a WHOLE show as watched (POST
     * /sync/history). Sending a show with no seasons array makes Simkl
     * implicitly auto-fill every episode as watched — the documented
     * "mark whole show watched" behavior. Used by the poster long-press
     * "Mark as Watched".
     */
    suspend fun pushWatchedShow(
        showImdbId: String,
        title: String? = null,
        tmdbId: Int? = null
    ): Boolean = pushWatchedShowImpl(showImdbId, title, tmdbId)

    /*
     * Outbound "mark unwatched": POST /sync/history/remove for a whole
     * movie. Called from the poster long-press "Mark as Unwatched" menu
     * action so the title leaves the user's Simkl history when it is
     * unmarked locally.
     */
    suspend fun removeWatchedMovie(
        imdbId: String,
        title: String? = null,
        tmdbId: Int? = null
    ): com.kennyb1201.kbstream.data.trackers.TrackerRemoveResult =
        removeWatchedMovieImpl(imdbId, title, tmdbId)

    /*
     * Outbound "mark unwatched": POST /sync/history/remove for a WHOLE
     * show. Sending the show with no seasons array removes every episode of
     * it from the user's Simkl history at once, the mirror of
     * [pushWatchedShow].
     */
    suspend fun removeWatchedShow(
        showImdbId: String,
        title: String? = null,
        tmdbId: Int? = null
    ): com.kennyb1201.kbstream.data.trackers.TrackerRemoveResult =
        removeWatchedShowImpl(showImdbId, title, tmdbId)

    /**
     * Drops EVERY cached Simkl watched-state snapshot - the show library,
     * the completed-movie set and the Continue Watching feed - in memory AND
     * on disk.
     *
     * The disk half matters as much as the memory half: [getAllShowItemsCached]
     * falls straight back to the 12h disk blob the moment the memory copy is
     * cleared, so a write that only nulled the memory copy left the PRE-write
     * library answering the very next read. That is how a series the user had
     * just unmarked - with Simkl's own record already rewritten correctly -
     * kept resolving as fully watched here: the stale blob still said every
     * episode was watched, so the poster kept its completed checkmark instead
     * of turning into the eye, and Continue Watching saw nothing left to
     * resume and left the show off the rail.
     */
    internal suspend fun invalidateWatchedSnapshots() {
        /*
         * A watched write is also the instant the caught-up leg measures the
         * show library against (see [lastWatchedWriteAt] and
         * `isShowLibraryBlobTrustworthy`). Stamped here because this is the one
         * place a Simkl write SUCCEEDS: a blob that predates it cannot decide
         * whether a show is caught up, and the invalidation below only covers
         * the fetches that come after it in this process - not the write whose
         * refetch raced Simkl's own apply, and not the finish that never
         * reached this method at all (see [WatchedWriteStamp]).
         */
        context
            ?.applicationContext
            ?.let { appContext -> WatchedWriteStamp.record(appContext) }

        // DEMOTED, not dropped (2026-12-03, F5). The read path refuses a blob
        // that predates this stamp, so an unmark no longer re-resolves from the
        // pre-write copy - while a read that CANNOT fetch (parked, past the read
        // budget, failed) still has a library to answer with. Deleting it is
        // what turned a spent afternoon into `counts=0 lib=0 mov=0` and
        // `watched: simkl=no-answer` on every surface until midnight.
        demoteShowLibraryCache()

        cachedCompletedMovieKeys = null
        cachedCompletedMovieKeysFetchedAt = 0L
        cachedCompletedMovieKeysToken = null

        // F2 (spec 2026-11-30): a finished show landing in `completed` is a
        // write this app performed, so the tallies go with the feed. Without
        // this, a show just finished would keep its old tally (and its
        // "aired episodes left" answer) for up to the 12 h window.
        //
        // DEMOTED since 2026-12-06, like the library above: the in-process
        // answer serves for a few more minutes while the disk copy goes. A binge
        // marks an episode every few minutes, and re-walking up to ten pages of
        // the completed library for each one was the largest avoidable cost in
        // the app's Simkl day (see [CompletedTalliesFreshnessRules]).
        demoteCompletedShowTalliesCache()

        // Clears the Continue Watching feed in memory and on disk too.
        clearContinueWatchingCache()
    }

    /**
     * Drops the plan-to-watch snapshot - memory and disk - after an edit this
     * app performed (the counterpart of F1.3 for the cached watchlist reads).
     *
     * The disk half matters: clearing only the memory copy would let the 12 h
     * blob answer the very next read with the pre-edit list, which is the shape
     * [invalidateShowLibraryCache] exists for on the library side.
     */
    private suspend fun clearWatchlistCache() {
        cachedWatchlistSnapshot = null
        cachedWatchlistFetchedAt = 0L
        cachedWatchlistToken = null

        runCatchingCancellable {
            tmdbJsonCacheDao?.deleteByKeys(
                simklDiskKeys(
                    WATCHLIST_DISK_KEY_BASE
                )
            )
        }
    }

    /**
     * Drops the completed-shows tallies - memory and the 24 h disk blob.
     *
     * Separate from [clearContinueWatchingCache] on purpose: a playback-session
     * delete clears the FEED (the deleted card must not reappear) but says
     * nothing about which shows are finished, and clearing the tallies there
     * would re-walk up to ten pages on every delete - exactly the cost F2 exists
     * to remove. Only a history write and a profile switch reach this.
     */
    /**
     * Marks the completed-show tallies stale after a watched write.
     *
     * The memory answer stays (for [CompletedTalliesFreshnessRules]
     * WRITE_GRACE_MS), the disk copy goes: a restart that came back with tallies
     * older than the write would show a finished show as still airing until the
     * next walk, with nothing in the process to say why.
     */
    private suspend fun demoteCompletedShowTalliesCache() {
        completedTalliesStaleSinceMs = System.currentTimeMillis()

        runCatchingCancellable {
            tmdbJsonCacheDao?.deleteByKeys(
                simklDiskKeys(
                    COMPLETED_TALLIES_DISK_KEY_BASE
                )
            )
        }
    }

    /**
     * Drops the cached show library - memory AND the 12h disk blob - so the
     * next read re-fetches it instead of answering from the snapshot taken
     * before the write.
     *
     * A HARD invalidation, for a caller that must not leave a copy behind. A
     * watched write uses [demoteShowLibraryCache] instead: the same list of
     * fields, without the delete.
     */
    internal suspend fun invalidateShowLibraryCache() {
        demoteShowLibraryCache()

        runCatchingCancellable {
            tmdbJsonCacheDao?.deleteByKeys(
                simklDiskKeys(
                    ALL_SHOW_ITEMS_DISK_KEY_BASE
                )
            )
        }
    }

    /**
     * Forgets the in-memory library snapshot and leaves the 12 h disk blob.
     *
     * The pair the read path reads: memory gone means this process asks again,
     * and `blobPostdatesWatchedWrite` keeps the DISK copy out of any read that is
     * still able to fetch. Only the exits that cannot fetch serve it - parked,
     * past the read budget, or a failed request - which is the difference between
     * a stale badge and no badge at all.
     *
     * Evidence, and why the delete was wrong: the 2026-12-03 16:39 paste was
     * taken after one episode finished, on a day already at `spent=180/200`
     * (reads stop 160). `library spent=180/160 BLOCKED`, `counts=0`, `lib=0`,
     * `mov=0`, `watched: simkl=no-answer`, `cwload ... simkl=0` - every Simkl
     * surface dark, because the finish had deleted the only copy and the
     * refetch it would have taken was refused. The blob was an hour old and had
     * nothing to do with the write's correctness beyond one episode.
     */
    private fun demoteShowLibraryCache() {
        cachedAllShowItems = null
        cachedAllShowItemsFetchedAt = 0L
        cachedAllShowItemsBlobUpdatedAt = 0L
        cachedAllShowItemsToken = null
    }

    /**
     * Drops the in-memory and on-disk Continue Watching snapshot so the next
     * rail refresh re-fetches from Simkl instead of serving the stale list
     * (e.g. right after a title was removed from history via
     * [removeWatchedMovie]/[removeWatchedShow]).
     */
    internal suspend fun clearContinueWatchingCache() {
        cachedContinueWatching = null
        cachedContinueWatchingFetchedAt = 0L
        cachedContinueWatchingToken = ""
        bumpContinueWatchingEpoch()
        runCatchingCancellable {
            tmdbJsonCacheDao?.deleteByKeys(
                simklDiskKeys(
                    CONTINUE_WATCHING_DISK_KEY_BASE
                )
            )
        }
    }

    /**
     * Fire-and-forget [clearContinueWatchingCache] for a caller that cannot
     * suspend (the sync payload applier, which is where a synced Simkl
     * session - i.e. another account - lands on this device).
     *
     * The Continue Watching feed is the one Simkl cache still keyed by
     * PROFILE alone (see [simklDiskKeys]) while its contents belong to an
     * ACCOUNT: on a session change the memory copy goes with
     * [Companion.clearTransientCaches], and the disk blob would then answer
     * the very next read. That read feeds the Upcoming rail, so the other
     * account's shows could come back there - a restart does not clear it.
     */
    internal fun clearContinueWatchingDiskBlob() {
        val keys =
            simklDiskKeys(
                CONTINUE_WATCHING_DISK_KEY_BASE
            )

        BackgroundWork.launch {
            runCatchingCancellable {
                tmdbJsonCacheDao?.deleteByKeys(
                    keys
                )
            }
        }
    }

    /** Player completion scrobble for one episode; body in SimklHistoryWrites.kt. */
    suspend fun pushWatchedEpisode(
        showImdbId: String,
        season: Int,
        episode: Int,
        title: String? = null,
        tmdbId: Int? = null
    ): Boolean = pushWatchedEpisodeImpl(showImdbId, season, episode, title, tmdbId)

    /*
     * Outbound "mark a whole season watched": POST /sync/history with one
     * season listing every episode number, so Simkl marks exactly that
     * season instead of auto-filling every season of the show (which is
     * what sending a show with no seasons array does). Used by the
     * season-chip long-press "Mark as Watched" action.
     */
    suspend fun pushWatchedSeason(
        showImdbId: String,
        season: Int,
        episodes: List<Int>,
        title: String? = null,
        tmdbId: Int? = null
    ): Boolean = pushWatchedSeasonImpl(showImdbId, season, episodes, title, tmdbId)

    /*
     * Outbound "mark a whole season unwatched": POST /sync/history/remove
     * with one season listing every episode number, so Simkl removes
     * exactly that season's episodes from history while other seasons stay.
     * The mirror of [pushWatchedSeason].
     */
    suspend fun removeWatchedSeason(
        showImdbId: String,
        season: Int,
        episodes: List<Int>,
        title: String? = null,
        tmdbId: Int? = null
    ): com.kennyb1201.kbstream.data.trackers.TrackerRemoveResult =
        removeWatchedSeasonImpl(showImdbId, season, episodes, title, tmdbId)

    /*
     * Outbound "Remove from Continue Watching" for Simkl-backed cards:
     * deletes the paused playback session (the progress record behind the
     * Continue Watching feed) so the title stops coming back from the
     * remote feed even though watch history is stored separately. Used
     * together with the history removals above.
     *
     * Bodies live in SimklPlaybackTracking.kt, along with the shared
     * "which sessions belong to this parent" matching rule.
     */
    suspend fun deletePlaybackSession(
        playbackId: Int?
    ): Boolean = deletePlaybackSessionImpl(playbackId)

    /**
     * The CW feed's own delete, attributed to [SimklLegMeter.CW_DELETES] so the
     * leg line separates the deletes a feed fetch drags along from the ones a
     * user action or a mark-watched sweep issues.
     *
     * The request is the same; only the counter differs, so the two legs sum to
     * the real number of session DELETEs. Private: only [getContinueWatching]'s
     * mapping calls it.
     */
    private suspend fun deletePlaybackSessionForFeed(
        playbackId: Int?
    ): Boolean = deletePlaybackSessionImpl(
        playbackId = playbackId,
        leg = SimklLegMeter.CW_DELETES
    )

    /**
     * Deletes every open Simkl playback session whose show/movie matches the
     * given parent, regardless of which deduped card surfaced it. A paused
     * title is usually backed by BOTH a local resume row and a Simkl paused
     * session; when the local twin wins the rail dedupe the visible card
     * carries no playbackId, so deleting only the card's own session (or none
     * at all) leaves the remote session open and the title gets re-added from
     * /sync/playback on the very next feed refresh. Returns how many sessions
     * were removed (including ones already gone server-side).
     */
    suspend fun deletePlaybackSessionsForParent(
        parentId: String,
        title: String? = null,
        seasonsEpisodes: Set<Pair<Int, Int>>? = null
    ): Int = deletePlaybackSessionsForParentImpl(parentId, title, seasonsEpisodes)

    /**
     * Deletes every open Simkl playback session for a title whose watched
     * position has passed the given threshold. Called right after a title
     * (or a specific episode of a show) is marked completed so the paused
     * pre-completion session record can't keep resurfacing in Continue
     * Watching at its old progress (e.g. "99% watched"). Returns the number
     * of sessions removed.
     */
    suspend fun deleteOpenPlaybackSessionsForWatched(
        parentId: String,
        tmdbId: Int? = null,
        season: Int? = null,
        episode: Int? = null,
        episodes: List<Int>? = null,
        minProgress: Float = 95f
    ): Int = deleteOpenPlaybackSessionsForWatchedImpl(
        parentId = parentId,
        tmdbId = tmdbId,
        season = season,
        episode = episode,
        episodes = episodes,
        minProgress = minProgress
    )

    /*
     * Live scrobble (POST /scrobble/start|pause|stop). Called from the
     * player on play/pause/end so Simkl records in-progress playback and
     * extrapolates the watch between events.
     */
    suspend fun scrobble(
        action: String,
        parentId: String,
        parentType: String,
        season: Int? = null,
        episode: Int? = null,
        title: String? = null,
        progress: Double,
        tmdbId: Int? = null
    ): Boolean = scrobbleImpl(
        action = action,
        parentId = parentId,
        parentType = parentType,
        season = season,
        episode = episode,
        title = title,
        progress = progress,
        tmdbId = tmdbId
    )

    /*
     * Normalize a catalog item id into Simkl id refs. Accepts:
     *   imdb:tt1234567 / tt1234567  -> imdb
     *   tmdb:123 / 123              -> tmdb
     *   tvdb:123 (unknown flavors)  -> tmdb (when resolvedTmdbId is known)
     *   anything else               -> best-effort imdb passthrough
     * (movie/show refs may carry both imdb + tmdb; Simkl resolves
     * whichever identifier it can match server-side. A server-resolved
     * TMDB id wins over anything derived from the raw string, which is what
     * makes TVDB-sourced titles scrobble correctly.)
     */
    internal fun parsePlaybackIds(
        rawId: String,
        resolvedTmdbId: Int? = null
    ): SimklPlaybackIdsRef? {

        val trimmed =
            rawId.trim()

        if (
            trimmed.isBlank()
        ) {
            return null
        }

        val lower =
            trimmed.lowercase()

        var imdb: String? = null
        var tmdb: Int? = resolvedTmdbId

        when {
            lower.startsWith("imdb:") ->
                imdb =
                    trimmed
                        .substringAfter(":")
                        .trim()
                        .takeIf { it.isNotBlank() }

            lower.startsWith("tt") ->
                imdb = trimmed.substringBefore(':')

            lower.startsWith("tmdb:") ->
                tmdb =
                    tmdb
                        ?: trimmed
                            .substringAfter(":")
                            .trim()
                            .toIntOrNull()

            trimmed.all(Char::isDigit) ->
                tmdb =
                    tmdb
                        ?: trimmed.toIntOrNull()

            else ->
                // Best-effort passthrough for unknown flavors; the resolved
                // tmdb above (when present) is the reliable identifier.
                imdb = trimmed
        }

        if (
            imdb == null &&
            tmdb == null
        ) {
            return null
        }

        return SimklPlaybackIdsRef(
            imdb = imdb,
            tmdb = tmdb
        )
    }

    fun forceClearWatchedActivitySync() {
        prefs
            ?.edit()
            ?.remove(
                KEY_LAST_WATCHED_ACTIVITY_ALL
            )
            ?.remove(
                KEY_LAST_WATCHED_ACTIVITY_STAMPS
            )
            ?.apply()
    }

    fun getSavedWatchedActivityAll(): String? {
        return prefs?.getString(
            KEY_LAST_WATCHED_ACTIVITY_ALL,
            null
        )
    }

    /** The per-section stamps saved with the last sync (see [SimklActivityStamps]). */
    internal fun getSavedWatchedActivityStamps(): SimklActivityStamps? =
        SimklActivityStamps.parse(
            prefs?.getString(
                KEY_LAST_WATCHED_ACTIVITY_STAMPS,
                null
            )
        )

    /**
     * When this device last wrote watched state on this profile, or 0 when it
     * has not. See [WatchedWriteStamp] for what writes it.
     *
     * Not [getSavedWatchedActivityAll]: that is the ACCOUNT's own activity
     * token, fetched from Simkl after a sync check, so it says nothing about a
     * write this device made offline and nothing about when a cached blob was
     * minted. This is a device clock, comparable with a blob's `updatedAt`,
     * which is the whole point of the guard that reads it.
     */
    fun lastWatchedWriteAt(): Long =
        context
            ?.applicationContext
            ?.let { appContext -> WatchedWriteStamp.last(appContext) }
            ?: 0L

    /**
     * Whether a blob minted at [blobUpdatedAt] may answer a read that is still
     * ABLE to fetch.
     *
     * This is the difference between "stale" and "absent", and it is the whole
     * of the 2026-12-03 16:39 fix. A Simkl write used to DELETE the library and
     * completed-movies blobs outright, because an unmark must not keep resolving
     * from the pre-write copy. The price was paid by a device whose day was
     * already past its read stop: `simkl reads: free · library spent=180/160
     * BLOCKED` beside `counts=0 lib=0 mov=0` and `watched: simkl=no-answer`, on
     * a profile that had a 12 h library blob on disk an hour earlier and had
     * simply finished an episode since. With the refetch refused, the deleted
     * blob meant NO Simkl surface at all - no counters, no markers, no Continue
     * Watching - until Simkl's own midnight.
     *
     * So a write now clears the MEMORY copy and leaves the disk blob in place
     * (see [demoteShowLibraryCache]), and this guard is what keeps the pre-write
     * copy out of a read that can still ask: only the parked, budget-refused and
     * failed exits, which cannot fetch, may serve it ("stale beats absent for a
     * marker", as [lastLibraryBlobLocked] states).
     *
     * The settle window of [isShowLibraryBlobTrustworthy] is deliberately NOT
     * applied here: that window answers "did Simkl apply the write yet", which
     * only the caught-up decision needs. Here the question is only whether the
     * blob predates the write at all, and a fetch issued after the write is old
     * enough to answer it.
     */
    private fun blobPostdatesWatchedWrite(blobUpdatedAt: Long): Boolean =
        blobUpdatedAt >= lastWatchedWriteAt()

    /**
     * What the next [getAllShowItemsCached] would answer from, and when that
     * blob was minted - read WITHOUT refreshing anything, so a caller can decide
     * whether to force the refresh.
     *
     * Only the timestamps and the store's name: the blob itself is large, and
     * the caller is deciding whether a read may skip it.
     */
    internal suspend fun showLibraryStamp(
        accessToken: String
    ): ShowLibraryStamp {
        val memory =
            cachedAllShowItems

        if (
            memory != null &&
            cachedAllShowItemsToken == accessToken
        ) {
            return ShowLibraryStamp(
                updatedAt = cachedAllShowItemsBlobUpdatedAt,
                source = "memory"
            )
        }

        val disk =
            readSimklJsonFromDisk(
                tokenScopedDiskKey(
                    ALL_SHOW_ITEMS_DISK_KEY_BASE,
                    accessToken
                )
            )

        return if (
            disk != null
        ) {
            ShowLibraryStamp(
                updatedAt = disk.updatedAt,
                source = "disk"
            )
        } else {
            ShowLibraryStamp(
                updatedAt = null,
                source = "none"
            )
        }
    }

    // Bodies live in SimklReads.kt.
    suspend fun getPlaybackItems(
        accessToken: String =
            trackedAccessToken()
    ): List<SimklPlaybackItem> = getPlaybackItemsImpl(accessToken)

    suspend fun getWatchingShows(
        accessToken: String =
            trackedAccessToken()
    ): SimklWatchingShowsResponse = getWatchingShowsImpl(accessToken)

    /**
     * One page of the account's COMPLETED shows, slim (tallies only). Body
     * lives in SimklReads.kt. Continue Watching reads this list as well as the
     * watching one: Simkl does not reliably move a show back to "watching"
     * when a new season airs, so a returning show can sit on `completed`
     * forever while still having aired episodes left to watch.
     */
    suspend fun getCompletedShows(
        accessToken: String =
            trackedAccessToken(),
        page: Int = 1
    ): SimklWatchingShowsResponse =
        getCompletedShowsImpl(
            accessToken = accessToken,
            page = page
        )

    /**
     * Shows the account is caught up on - nothing aired left to watch - so the
     * Upcoming rail is the only place their next episode can surface, whether
     * that is a new season or the next episode of one already airing. Body
     * lives in SimklReads.kt; never throws (an unreachable Simkl just yields
     * no cards). Whether a candidate really has something coming is TMDB's
     * call: the rail asks it and drops the dateless answers.
     */
    suspend fun getCaughtUpUnreleasedShows():
        List<SimklContinueWatchingItem> =
        getCaughtUpUnreleasedShowsImpl()

    /**
     * Library totals for the connect screen: how many distinct shows and
     * movies the Simkl account has any watch history for. Shows come from
     * the cached all-shows library (the same source Continue Watching
     * resolves against) and movies from the all-items movies endpoint.
     * Returns null on failure so the UI can simply hide the counters.
     */
    suspend fun getWatchedCounts(
        forceRefresh: Boolean = false
    ): SimklWatchedCounts? = getWatchedCountsImpl(forceRefresh)

    /**
     * The connected account's identity for the connect screen ("Signed in
     * as …"). Best-effort: null on any failure so the UI simply omits the
     * line. No caching — the call is cheap and correctness here matters
     * more than latency (this is how the user verifies WHICH profile's
     * Simkl they are looking at).
     */
    suspend fun getAccountInfo(): SimklUser? = getAccountInfoImpl()

    /**
     * The name the Settings row shows: the cache, then one read, then the cache
     * again (spec 2026-11-14, F1). Never a token, an id or an email.
     */
    suspend fun accountDisplayName(): String? = accountDisplayNameImpl()

    internal suspend fun getAllShowItemsCached(
        accessToken: String,
        forceRefresh: Boolean =
            false
    ): SimklAllShowsResponse? {

        // m23: a parked read answers this account's cache instead of walking up
        // to ten pages again (see [readsAreParked]). The same token check the
        // failure exits use ([cachedForThisAccount] below): a snapshot minted for
        // another Simkl account must never answer this one's read.
        //
        // F4 (2026-11-19): the gate is UNCONDITIONAL - `forceRefresh` included.
        // With a daily park lasting the header's ~16 hours, letting a forced
        // caller through meant one call straight into a quota that is spent, and
        // the answer to it is another 429. forceRefresh is a caller's wish for a
        // coherent, fresh snapshot; it is not a licence to ignore a 429, the same
        // reading [getWatchedCountsImpl] already states.
        if (readsAreParked()) {
            // The hot path stays a field read: a populated, token-matched
            // snapshot answers without the mutex (F1.3).
            cachedAllShowItems
                ?.takeIf { cachedAllShowItemsToken == accessToken }
                ?.let { return it }

            // F1.2 (spec 2026-12-01, disk serve while parked): a cold start
            // during a park used to answer NOTHING - memory was empty and the
            // disk consult below sat behind this return, so the 22:46:54
            // update install restarted the process mid-park while the
            // morning's blobs were on disk, inside their TTL, the whole time.
            // A disk read spends zero calls, so the F4 rationale (a parked read
            // must be incapable of SPENDING) does not forbid it: the network
            // stays untouchable, and the token check, the 12 h TTL and the
            // blob's own mint time are exactly the ones a cold start applies.
            val served =
                allShowItemsMutex.withLock {
                    lastLibraryBlobLocked(
                        accessToken = accessToken,
                        nowMs = System.currentTimeMillis()
                    )
                }
                    ?: return null

            // F1.4: logcat proof that this path ran. No leg-meter tick - a disk
            // serve is not a fetch, and the paste's leg line is the proof the
            // fix spends nothing.
            Log.i(
                "SIMKL_REPO",
                "all-shows served from disk while parked: " +
                    "age=${served.ageMs / 60_000L}min"
            )
            return served.value
        }

        // F2 (spec 2026-12-01): the library stops refetching at its read
        // threshold and serves its 12 h disk blob (the fallback below). That
        // threshold is the READ BUDGET (2026-12-03): at 75% of it, one guard
        // switched the library off for the back half of every day while the
        // account still had reads left.
        // `forceRefresh` does not bypass this either - it is a caller's wish for
        // fresh data, not a licence to spend a spent quota, the same reading the
        // park gate above states.
        if (!SimklDailyBudget.allows(SimklBudgetLeg.LIBRARY)) {
            // The paragraph above says this branch "serves its 12 h disk blob (the
            // fallback below)"; it did not. It answered the MEMORY snapshot only,
            // so a process that started after the library's 75% line - an update
            // install, a kill, a low-memory restart - had nothing and answered
            // null for every show until midnight.
            //
            // The 16:27 paste from 0.9.621 is that state: `simkl budget:
            // spent=416/600 (reads stop 480)` beside `watched: simkl=no-answer
            // mdblist=0 trakt=0 bingecat=no-answer | local=0 keys=0 swap=yes
            // all-legs=no`, on a page whose eye was lit from the persisted rows.
            // 416 is past 0.75 x 480 = 360, the install at 16:26 emptied memory,
            // and the leg that carries this account's episode marks then said
            // nothing for every title. It reads as a marker regression in the
            // build; it is the budget crossing 360 and a restart.
            //
            // A disk consult spends zero calls, which is the whole reason F1.2
            // (2026-12-01) added one to the parked branch above.
            cachedAllShowItems
                ?.takeIf { cachedAllShowItemsToken == accessToken }
                ?.let { return it }
            return allShowItemsMutex.withLock {
                lastLibraryBlobLocked(
                    accessToken = accessToken,
                    nowMs = System.currentTimeMillis()
                )?.value
            }
        }

        val now =
            System.currentTimeMillis()

        /*
         * Capture the profile this fetch belongs to (the token was resolved
         * from ITS scoped auth prefs). A mid-flight switch must not publish
         * the result: the memory snapshot would serve the OLD account's
         * shows to the NEW profile, and diskKey() below resolves the ACTIVE
         * profile at write time — writing the old account's blob under the
         * new profile's cache key for 12 hours (the phantom watched-marker
         * leak). The caller's own post-switch preload re-fetches cleanly.
         */
        val profileAtStart =
            com.kennyb1201.kbstream.data.sync.ProfileStorage
                .effectiveProfileId(com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext)

        fun profileChanged(): Boolean =
            com.kennyb1201.kbstream.data.sync.ProfileStorage
                .effectiveProfileId(com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext) !=
                profileAtStart

        return allShowItemsMutex.withLock {

            val cached =
                cachedAllShowItems

            /*
             * The snapshot this call may serve from a FAILURE exit.
             *
             * The fresh-hit path below is token-checked, but every failure
             * return used to hand back the raw blob: if the session's token
             * changed without the caches being cleared (a synced session
             * adopted for a different Simkl account on this profile), a failed
             * fetch served the PREVIOUS account's show library to the new
             * one's badge and Continue Watching resolution. On failure, serve
             * that memory snapshot only when it was minted for this token.
             */
            fun cachedForThisAccount(): SimklAllShowsResponse? =
                cached?.takeIf { cachedAllShowItemsToken == accessToken }

            // F5 (the 2026-12-03 16:39 paste): a blob minted BEFORE this
            // profile's last watched write is not a fresh answer, however far
            // inside its 12 h window it is - the writer below removes it for
            // exactly that reason. It stays TRUSTWORTHY ENOUGH for a read that
            // cannot fetch (the parked, budget-refused and failed paths), which
            // is why the blob is no longer deleted: see
            // [demoteShowLibraryCache].
            if (
                !forceRefresh &&
                cached != null &&
                cachedAllShowItemsToken == accessToken &&
                now - cachedAllShowItemsFetchedAt <
                    ALL_SHOW_ITEMS_TTL_MS &&
                blobPostdatesWatchedWrite(cachedAllShowItemsBlobUpdatedAt)
            ) {
                return@withLock cached
            }

            // Disk fallback so a cold start doesn't re-download the entire
            // library (hundreds of shows with full episode data) before the
            // Continue Watching rail can resolve anything. The consult is
            // shared with the parked branch (F1.1): one implementation, so the
            // two paths cannot drift.
            if (
                !forceRefresh &&
                cached == null
            ) {
                libraryBlobFromDiskLocked(
                    accessToken = accessToken,
                    nowMs = now
                )
                    ?.let { served ->
                        // A pre-write blob is skipped here and the fetch below
                        // runs instead; the helper has already put it in
                        // memory, which the failure exit is entitled to serve.
                        if (blobPostdatesWatchedWrite(now - served.ageMs)) {
                            return@withLock served.value
                        }
                    }
            }

            // F0 (spec 2026-11-30): the shared library blob's own fetch, counted
            // where the network call is (warm reads and the disk answer above do
            // not reach here).
            SimklLegMeter.record(
                SimklLegMeter.LIBRARY
            )

            val response =
                try {
                    // The library client, not [api]: this is the one response
                    // that is the WHOLE library (thousands of shows, each with
                    // its watched episodes), and Simkl assembles it server-side
                    // before the first byte. The base client's 30 s idle timeout
                    // is right for every other call and is demonstrably too
                    // short for this one: the 2026-12-03 paste has
                    // `library=16` beside `cwFetch=33`, i.e. every small read
                    // answering while this one never did.
                    libraryApi.getAllShowItems(
                        authorization =
                            bearer(
                                accessToken
                            ),

                        extended =
                            "full",

                        includeAllEpisodes =
                            "original",

                        episodeWatchedAt =
                            "yes"
                    )
                } catch (e: Exception) {
                    Log.e(
                        "SIMKL_REPO",
                        "getAllShowItems failed: " +
                            e.message,
                        e
                    )

                    // m23: see readsAreParked().
                    noteLibraryReadError(
                        e.javaClass.simpleName +
                            (e.message?.take(60)?.let { message -> ": $message" } ?: "")
                    )
                    parkReads(code = null, retryAfter = null)
                    // A read that could not answer still owes the badges a
                    // library: the last blob on disk is served even past its
                    // 12 h TTL here, because a spent read must not empty the
                    // checkmarks until the next good fetch.
                    return@withLock cachedForThisAccount()
                        ?: lastLibraryBlobLocked(accessToken, System.currentTimeMillis())?.value
                }

            if (
                !response.isSuccessful
            ) {
                val errorText =
                    try {
                        response
                            .errorBody()
                            ?.string()
                    } catch (e: Exception) {
                        "unreadable: " +
                            e.message
                    }

                Log.e(
                    "SIMKL_REPO",
                    "getAllShowItems failed " +
                        "code=${response.code()} " +
                        "body=$errorText"
                )

                // m23: a 429 parks for its Retry-After; anything else backs off
                // briefly. Either way the next Home pass stops re-firing this.
                // The body's `error` says which limit the 429 spent (F1,
                // 2026-11-19): a daily quota parks for the whole header, a burst
                // for the clamp.
                noteLibraryReadError("HTTP ${response.code()}")
                parkReads(
                    code = response.code(),
                    retryAfter = response.headers()["Retry-After"],
                    bodyError = errorFieldOf(errorText)
                )
                return@withLock cachedForThisAccount()
                    ?: lastLibraryBlobLocked(accessToken, System.currentTimeMillis())?.value
            }

            val body =
                response.body()

            if (
                body != null
            ) {
                if (profileChanged()) {
                    // The ids named here too (2026-12-07): a `blob source=none`
                    // paste cannot say whether the blob was never written or
                    // written and lost, and this drop is one of the two writers
                    // that leave nothing behind. `from=null` is the case worth
                    // seeing - the profile was not resolved when the fetch
                    // started, so the comparison below reports a switch that
                    // never happened.
                    Log.w(
                        "SIMKL_REPO",
                        "all-show response dropped: profile switched mid-fetch " +
                            "(from=${profileAtStart ?: "null"} " +
                            "to=${com.kennyb1201.kbstream.data.sync.ProfileStorage.effectiveProfileId(com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext) ?: "null"})"
                    )
                    return@withLock cached
                }

                cachedAllShowItems =
                    body

                cachedAllShowItemsFetchedAt =
                    now

                // Minted by this fetch, so the two clocks agree here.
                cachedAllShowItemsBlobUpdatedAt =
                    now

                cachedAllShowItemsToken =
                    accessToken

                // The read answered, so the last failure no longer describes
                // this account's library.
                noteLibraryReadError(null)

                runCatchingCancellable {
                    val blobKey =
                        tokenScopedDiskKey(
                            ALL_SHOW_ITEMS_DISK_KEY_BASE,
                            accessToken
                        )

                    val blobJson =
                        allShowsJsonAdapter
                            .toJson(
                                body
                            )

                    val dao =
                        tmdbJsonCacheDao

                    tmdbJsonCacheDao?.upsert(
                        TmdbJsonCacheEntity(
                            key =
                                blobKey,

                            json =
                                blobJson,

                            updatedAt =
                                now
                        )
                    )

                    // The WRITE side of the stamp the read side already reports
                    // (2026-12-07). `caught-up blob source=none ageMs=-1` reads
                    // the same whether this process never wrote a blob (a first
                    // load after an update, or a fetch the profile guard
                    // dropped) or wrote one the next read cannot find - and the
                    // two have different fixes (a re-fetch policy vs. a key the
                    // read and the write disagree about). `found` is a read-back
                    // of the row just written under the key the READS use: a
                    // number beside `dao=true` is persistence proven, `null` is
                    // a write that did not land where the read looks.
                    val found =
                        dao?.let { readSimklJsonFromDisk(blobKey)?.updatedAt }

                    Log.d(
                        "SIMKL_REPO",
                        "all-show blob write: shows=${body.shows.size}" +
                            " bytes=${blobJson.length}" +
                            " dao=${dao != null}" +
                            " found=$found"
                    )
                }

                Log.e(
                    "SIMKL_REPO",
                    "all-show cache refreshed: " +
                        "shows=${body.shows.size}"
                )
            }

            body ?: cached
        }
    }

    /**
     * The key a Simkl blob is read and written under: the profile-scoped base
     * (see [diskKey]) stamped with the account it was fetched with (see
     * [SimklCacheKeys]). The profile half alone cannot separate two Simkl
     * accounts, and the account half alone cannot separate two profiles -
     * these blobs need both.
     */
    /**
     * B3: owner check and DAO upsert under one lock, with a fingerprint of the
     * fetching token in the stored blob. A switch/invalidation that crosses the
     * write deletes the just-written blob instead of leaving it to answer later.
     */
    private suspend fun persistProfileBlobIfCurrent(
        key: String,
        payloadJson: String,
        accessToken: String,
        ownerAtStart: String,
        fetchedEpoch: Long
    ) {
        runCatchingCancellable {
            continueWatchingBlobMutex.withLock {
                if (
                    !SimklCacheKeys.mayPublishContinueWatchingFetch(
                        fetchedOwner = ownerAtStart,
                        currentOwner = activeOwner(),
                        fetchedEpoch = fetchedEpoch,
                        currentEpoch = continueWatchingEpoch
                    )
                ) {
                    return@withLock
                }
                val encoded = SimklCacheKeys.encodeTokenBlob(accessToken, payloadJson)
                tmdbJsonCacheDao?.upsert(
                    TmdbJsonCacheEntity(
                        key = key,
                        json = encoded,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                if (
                    !SimklCacheKeys.mayPublishContinueWatchingFetch(
                        fetchedOwner = ownerAtStart,
                        currentOwner = activeOwner(),
                        fetchedEpoch = fetchedEpoch,
                        currentEpoch = continueWatchingEpoch
                    )
                ) {
                    tmdbJsonCacheDao?.deleteByKeys(listOf(key))
                }
            }
        }
    }

    private fun tokenScopedDiskKey(base: String, accessToken: String): String =
        SimklCacheKeys.scoped(
            diskKey(base),
            accessToken
        )

    /**
     * Every disk key a Simkl blob may live under: the profile-scoped base and
     * the account-scoped shape the reads use (see [tokenScopedDiskKey]). An
     * invalidation has to drop both, or the very next read still hits the blob
     * the write was meant to retire. The bare base is included even when the
     * reader already stamps the account: it is what the builds before the
     * stamp left behind, and what a blob that is still profile-scoped only
     * (the Continue Watching feed) lives under.
     */
    private fun simklDiskKeys(base: String): List<String> {
        val keys =
            mutableListOf(
                diskKey(base)
            )

        getSavedAccessToken()
            ?.takeIf {
                it.isNotBlank()
            }
            ?.let { token ->
                keys +=
                    tokenScopedDiskKey(
                        base,
                        token
                    )
            }

        return keys
    }

    /** A blob served from disk, with its age for the serve log (F1.4/F2.3). */
    private class DiskServe<T>(
        val value: T,
        val ageMs: Long
    )

    /**
     * The shared library blob from disk, mint-time stamped (spec 2026-12-01,
     * F1.1 - disk serve while parked).
     *
     * ONE implementation, used by the unparked cold start and by the parked
     * read, so the two cannot drift: same token-scoped key, same 12 h TTL, same
     * parse, same mint-time stamping of memory.
     *
     * The caller holds [allShowItemsMutex] - it writes the memory snapshot.
     * Null means no blob, one past the disk TTL, or one that fails to parse.
     * `forceRefresh` is the caller's business: the disk answer itself is the
     * same either way.
     *
     * The blob's OWN mint time, not the read's (spec audit 2026-11-18, Data M4):
     * stamping with `now` made an eleven-hour-old library look freshly fetched
     * and held the in-memory window for another fifteen minutes, so a cold start
     * could badge episodes from yesterday's tally and not revalidate. With the
     * mint time the blob still paints the first frame and the very next read
     * sees it as old and fetches.
     */
    private suspend fun libraryBlobFromDiskLocked(
        accessToken: String,
        nowMs: Long,
        /**
         * Serve the blob even when it is past [ALL_SHOW_ITEMS_DISK_TTL_MS].
         *
         * Only [lastLibraryBlobLocked]'s second try asks for this. The cold start
         * does not: it has a live fetch right below, so a stale blob must not
         * stand in for it. Every path that CANNOT fetch does ask - parked, past
         * the library's budget line, and a read that just failed - because the
         * badges are built from this blob, and stale beats absent for a marker.
         * It never falsifies one.
         */
        allowExpired: Boolean = false
    ): DiskServe<SimklAllShowsResponse>? {
        val diskCached =
            readSimklJsonFromDisk(
                tokenScopedDiskKey(
                    ALL_SHOW_ITEMS_DISK_KEY_BASE,
                    accessToken
                )
            )
                ?: return null

        if (
            !allowExpired &&
            nowMs - diskCached.updatedAt >=
            ALL_SHOW_ITEMS_DISK_TTL_MS
        ) {
            return null
        }

        val parsed =
            runCatching {
                allShowsJsonAdapter
                    .fromJson(
                        diskCached.json
                    )
            }
                .getOrNull()
                ?: return null

        cachedAllShowItems =
            parsed

        cachedAllShowItemsFetchedAt =
            diskCached.updatedAt

        // The blob's OWN mint time, not this read's: see
        // [cachedAllShowItemsBlobUpdatedAt].
        cachedAllShowItemsBlobUpdatedAt =
            diskCached.updatedAt

        cachedAllShowItemsToken =
            accessToken

        return DiskServe(
            value = parsed,
            ageMs = nowMs - diskCached.updatedAt
        )
    }

    /**
     * The last library blob on disk: the fresh one when there is one, and the
     * STALE one when there is not.
     *
     * This is what every path that cannot fetch answers with - parked, past the
     * library's budget line, and a read that just failed. The marker sets are
     * built from this blob, so "nothing fresh" used to mean "no checkmarks until
     * tomorrow" even though a perfectly good copy of the library was sitting on
     * disk (2026-12-03). Stale beats absent for a badge; it never falsifies one,
     * and the cold start still refuses it because that path has a fetch coming.
     *
     * Called with [allShowItemsMutex] held, like every other `...Locked` read. The
     * token-scoped key still refuses another account's blob, which is the one
     * property a stale serve must keep.
     */
    private suspend fun lastLibraryBlobLocked(
        accessToken: String,
        nowMs: Long
    ): DiskServe<SimklAllShowsResponse>? =
        libraryBlobFromDiskLocked(
            accessToken = accessToken,
            nowMs = nowMs
        ) ?: libraryBlobFromDiskLocked(
            accessToken = accessToken,
            nowMs = nowMs,
            allowExpired = true
        )

    /**
     * The Continue Watching feed blob from disk (spec 2026-12-01, F2.1 - disk
     * serve while parked).
     *
     * ONE implementation for the unparked cold start and the parked read: same
     * 6 h disk TTL, same parse, same memory population. Null for no blob, a
     * stale one, an unparseable one, or one the owner/epoch check refuses.
     *
     * The owner + epoch check is load-bearing, not boilerplate: the feed is the
     * one Simkl cache keyed by PROFILE while its contents belong to an ACCOUNT
     * ([clearContinueWatchingDiskBlob]), and [clearContinueWatchingCache] bumps
     * the epoch - so a blob a clear invalidated (a removal, a completion retry)
     * is refused here exactly as it is on the unparked path.
     */
    private suspend fun continueWatchingFromDisk(
        accessToken: String,
        ownerAtStart: String,
        epochAtStart: Long,
        nowMs: Long
    ): DiskServe<List<SimklContinueWatchingItem>>? {
        val diskCached =
            readSimklJsonFromDisk(
                diskKey(CONTINUE_WATCHING_DISK_KEY_BASE)
            )
                ?: return null

        if (
            nowMs - diskCached.updatedAt >=
            CONTINUE_WATCHING_DISK_TTL_MS
        ) {
            return null
        }

        val payload =
            SimklCacheKeys.decodeTokenBlob(accessToken, diskCached.json)
                ?: return null

        val parsed =
            runCatching {
                continueWatchingJsonAdapter
                    .fromJson(payload)
            }
                .getOrNull()
                ?: return null

        if (
            !SimklCacheKeys.mayPublishContinueWatchingFetch(
                fetchedOwner = ownerAtStart,
                currentOwner = activeOwner(),
                fetchedEpoch = epochAtStart,
                currentEpoch = continueWatchingEpoch
            )
        ) {
            return null
        }

        cachedContinueWatching =
            parsed

        // `now`, exactly as the unparked cold start stamps it: the memory TTL
        // is the feed's own 60 min window, not the blob's age.
        cachedContinueWatchingFetchedAt =
            System.currentTimeMillis()

        cachedContinueWatchingOwner =
            ownerAtStart

        cachedContinueWatchingToken =
            accessToken

        return DiskServe(
            value = parsed,
            ageMs = nowMs - diskCached.updatedAt
        )
    }

    private suspend fun readSimklJsonFromDisk(
        key: String
    ): TmdbJsonCacheEntity? {
        return runCatchingCancellable {
            tmdbJsonCacheDao?.getByKey(
                key
            )
        }
            .getOrNull()
    }

    /**
     * The account's record for one show, matched by IMDb id first and TMDB id
     * second.
     *
     * One matcher for both readers that need it: the watched-episode lookup and
     * the attribution lookup have to agree on WHICH show a detail page means, or
     * the "View on Simkl" link would point at a different title from the one the
     * watched ticks came from.
     */
    internal fun SimklAllShowsResponse.matchShow(
        imdbId: String,
        tmdbId: Int?
    ): SimklWatchingShowDetailedItem? = indexOf(this).find(imdbId, tmdbId)

    // The body this process last indexed, and its maps (F4, spec 2026-12-08).
    // Identity, not equality: the cached body is replaced whole on refresh, and
    // a replaced body must never be answered from its predecessor's index.
    @Volatile
    private var indexedBody: SimklAllShowsResponse? = null

    @Volatile
    private var bodyIndex: SimklShowIndex? = null

    /**
     * The id maps for [body], built on first use and kept while the cache keeps
     * returning that same instance.
     *
     * One index per body, not per lookup: Detail, watched ticks and the scrobble
     * reconciliation all ask the same body the same question.
     */
    private fun indexOf(body: SimklAllShowsResponse): SimklShowIndex {
        val cached = bodyIndex
        if (cached != null && indexedBody === body) return cached
        return synchronized(this) {
            val again = bodyIndex
            if (again != null && indexedBody === body) {
                again
            } else {
                SimklShowIndex.of(body.shows).also {
                    indexedBody = body
                    bodyIndex = it
                }
            }
        }
    }

    /**
     * Simkl's own identity for one show - its id and its slug - read from the
     * SAME cached all-items body [getWatchedEpisodesForShowByImdb] uses, so the
     * detail screen can offer that title's Simkl page without a second request.
     *
     * It exists for attribution rather than for data: Simkl's API rules require
     * every surface their data appears on to link back to that specific item's
     * page, and the id is what makes such a link land on the right title (see
     * [simklItemUrl]). Null means Simkl has no record for this show, so there is
     * nothing to link to.
     */
    suspend fun getShowIdsByImdb(
        imdbId: String,
        tmdbId: Int? = null,
        accessToken: String = requireAccessToken()
    ): SimklPlaybackIds? {
        if (imdbId.isBlank()) return null
        val body = getAllShowItemsCached(accessToken = accessToken) ?: return null
        return body.matchShow(imdbId, tmdbId)?.show?.ids
    }

    /**
     * This show's watched episodes, or null when the read could not answer.
     *
     * The distinction is the whole point (spec 2026-11-23, F1): an EMPTY set
     * says "Simkl answered, and nothing of this show is watched", which lets
     * the Detail screen's rebuild finish and replace the ticks it holds. A read
     * that did not answer - a parked body with no memory cache, a failed
     * fetch, a 429, no usable id - must never say that, because the merge then
     * collapses every Simkl-only tick down to the handful with local rows.
     *
     * A show that the OBTAINED body simply does not contain is an answer, not a
     * failure: that account genuinely has nothing for it.
     */
    suspend fun getWatchedEpisodesForShowByImdb(
        imdbId: String,
        tmdbId: Int? =
            null,

        accessToken: String =
            requireAccessToken()
    ): Set<Pair<Int, Int>>? {

        if (
            imdbId.isBlank()
        ) {
            return null
        }

        val body =
            getAllShowItemsCached(
                accessToken =
                    accessToken
            )
                ?: return null

        return watchedEpisodesFromAllShows(
            body = body,
            imdbId = imdbId,
            tmdbId = tmdbId
        )
    }

    /**
     * [getWatchedEpisodesForShowByImdb] against the snapshot ALREADY IN MEMORY,
     * or null when none is loaded (spec 2026-11-27, CW load F5g).
     *
     * [getAllShowItemsCached] answers a cold start from disk and then from the
     * network - the whole library, page by page, under `allShowItemsMutex` - and
     * every caller of it waits. On a cold TV that wait was 8.1s inside the
     * Continue Watching row's season preload (6415: `slowCall=preload:8137ms`,
     * `timeouts=9`), while a warm phone paid 305ms for the same read.
     *
     * The rail must not wait for it: null here is "no answer yet", which the
     * preload records as no evidence and the tracker-arrival legs fill in
     * through their own reads. Nothing is fetched or parsed here, so a row's
     * cost stays a map lookup.
     */
    suspend fun getWatchedEpisodesForShowByImdbCachedOnly(
        imdbId: String,
        tmdbId: Int? = null,
        accessToken: String = requireAccessToken()
    ): Set<Pair<Int, Int>>? {

        if (imdbId.isBlank()) return null

        var body =
            cachedAllShowItems
                ?.takeIf { cachedAllShowItemsToken == accessToken }

        // F3 (spec 2026-12-01, disk serve while parked): the preload is the
        // reader that matters during a park, and no Home caller is guaranteed to
        // have called [getAllShowItemsCached] first - the caught-up leg races
        // this build. PARKED-ONLY and unconditional: while parked that call can
        // only serve memory or the disk blob (F1), it cannot touch the network,
        // so the first row pays one disk parse and every later row is a map
        // lookup. Unparked, the F5g contract stands exactly as written: null is
        // "no answer yet", nothing is fetched or parsed here, and the 8.1 s
        // cold-TV wait it was written against cannot recur.
        if (body == null && readsAreParked()) {
            body = getAllShowItemsCached(
                accessToken = accessToken
            )
        }

        if (body == null) return null

        return watchedEpisodesFromAllShows(
            body = body,
            imdbId = imdbId,
            tmdbId = tmdbId
        )
    }

    /** The watched episodes one `/sync/all-items` body holds for a show. */
    private fun watchedEpisodesFromAllShows(
        body: SimklAllShowsResponse,
        imdbId: String,
        tmdbId: Int?
    ): Set<Pair<Int, Int>> {

        val match =
            body.matchShow(
                imdbId,
                tmdbId
            )
                ?: return emptySet()

        return match.seasons
            ?.flatMap { season ->

                val seasonNumber =
                    season.number

                season.episodes.mapNotNull { episode ->

                    val episodeNumber =
                        episode.number
                            ?: episode.episode

                    if (
                        seasonNumber != null &&
                        episodeNumber != null &&
                        !episode.watchedAt
                            .isNullOrBlank()
                    ) {
                        seasonNumber to
                            episodeNumber
                    } else {
                        null
                    }
                }
            }
            ?.toSet()
            ?: emptySet()
    }

    /**
     * The number of episodes this show's Simkl record declares for [season] —
     * the "third declared count" the finale guard reads (F2).
     *
     * It exists because TMDB can lag EVERYWHERE at once: on Universal Basic Guys
     * S3 the season listing held 6 and TMDB's declared count was 6, while the
     * season was still airing, so the max of the two said finale. Simkl's own
     * season list (the same cached /sync/all-items body the watched-state
     * preload already reads) carries the episodes TMDB had not added yet.
     *
     * Null means "no answer": no Simkl record for the show, no such season, or
     * no episode numbers — and the caller must treat it exactly like a missing
     * source, never like a length of 0.
     */
    suspend fun getDeclaredSeasonEpisodeCount(
        imdbId: String?,
        tmdbId: Int?,
        season: Int,
        accessToken: String =
            requireAccessToken()
    ): Int? {

        if (
            imdbId.isNullOrBlank() &&
            tmdbId == null
        ) {
            return null
        }

        val body =
            getAllShowItemsCached(
                accessToken =
                    accessToken
            )
                ?: return null

        // The same identity order as matchShow, except that either id may
        // answer: a local card carries only its TMDB id, and a Simkl card's
        // parent is its IMDb id. Indexed rather than walked (F4, spec
        // 2026-12-08) - this runs per season page and per badge refresh.
        val match = indexOf(body).find(imdbId, tmdbId) ?: return null

        return match.seasons
            .firstOrNull { it.number == season }
            ?.episodes
            ?.mapNotNull { it.number ?: it.episode }
            ?.maxOrNull()
    }

    /**
     * IMDb ids of finished shows, or NULL when the all-shows read could not
     * answer.
     *
     * The null is the point (2026-12-03): the badge preload has to tell "this
     * account has finished nothing" from "I could not read the library", and an
     * empty set said both. [com.kennyb1201.kbstream.data.watched.SimklMarkerRefreshRules]
     * adopts an empty answer and keeps the previous set for a null one, so a
     * failed read can no longer wipe the checkmarks and persist "not watched"
     * over them.
     */
    suspend fun getCompletedShowImdbIds(
        accessToken: String =
            requireAccessToken()
    ): Set<String>? {

        val body =
            getAllShowItemsCached(
                accessToken =
                    accessToken
            )
                ?: return null

        return body.shows
            .asSequence()
            .filter { item ->
                isShowFullyWatched(
                    item
                )
            }
            .mapNotNull { item ->
                item.show
                    ?.ids
                    ?.imdb
                    ?.takeIf {
                        it.isNotBlank()
                    }
            }
            .toSet()
    }

    /**
     * IMDB ids of shows the user has STARTED on Simkl but not finished:
     * watchedEpisodesCount > 0 while [isShowFullyWatched] is false. Reads
     * the same cached all-shows response as [getCompletedShowImdbIds], so
     * this costs no extra network round-trip — the eye badge (partially
     * watched) and the checkmark (fully watched) resolve together.
     */
    suspend fun getPartiallyWatchedShowImdbIds(
        accessToken: String =
            requireAccessToken()
    ): Set<String>? {

        val body =
            getAllShowItemsCached(
                accessToken = accessToken
            )
                ?: return null

        return body.shows
            .asSequence()
            .filter { item ->
                !isShowFullyWatched(item) &&
                    (item.watchedEpisodesCount ?: 0) > 0
            }
            .mapNotNull { item ->
                item.show
                    ?.ids
                    ?.imdb
                    ?.takeIf {
                        it.isNotBlank()
                    }
            }
            .toSet()
    }

    /**
     * TMDB twin of [getCompletedShowImdbIds]: "tmdb:<n>" keys for finished
     * shows.
     *
     * Half the rails carry TMDB ids instead of IMDb ones — every
     * TMDB-discover rail, and therefore all of the hardcoded kids rails — and
     * an imdb-only set can never match them, so Simkl knew the show while the
     * poster stayed bare. Both sets come from the SAME cached all-shows
     * response, so carrying both costs no extra request.
     */
    suspend fun getCompletedShowTmdbKeys(
        accessToken: String =
            requireAccessToken()
    ): Set<String>? {

        val body =
            getAllShowItemsCached(
                accessToken =
                    accessToken
            )
                ?: return null

        return body.shows
            .asSequence()
            .filter { item ->
                isShowFullyWatched(
                    item
                )
            }
            .mapNotNull { item ->
                item.show
                    ?.ids
                    ?.tmdb
                    ?.takeIf {
                        it > 0
                    }
                    ?.let {
                        "tmdb:$it"
                    }
            }
            .toSet()
    }

    /** TMDB twin of [getPartiallyWatchedShowImdbIds]: started-not-finished shows. */
    suspend fun getPartiallyWatchedShowTmdbKeys(
        accessToken: String =
            requireAccessToken()
    ): Set<String>? {

        val body =
            getAllShowItemsCached(
                accessToken =
                    accessToken
            )
                ?: return null

        return body.shows
            .asSequence()
            .filter { item ->
                !isShowFullyWatched(
                    item
                ) &&
                    (item.watchedEpisodesCount ?: 0) > 0
            }
            .mapNotNull { item ->
                item.show
                    ?.ids
                    ?.tmdb
                    ?.takeIf {
                        it > 0
                    }
                    ?.let {
                        "tmdb:$it"
                    }
            }
            .toSet()
    }

    /**
     * The completed-movie key set, or null when the pair cannot be read - which
     * the badge path books as no answer, keeping the set it already held rather
     * than reading "nothing watched" into a failed pair.
     *
     * F3 (spec 2026-11-30): the connect screen's movie count now comes from this
     * same cached pair instead of a raw `getAllMovieItems` call on every visit,
     * so it needs the "could not ask" answer rather than an empty set - see
     * [getCompletedMovieKeysOrNull].
     */
    suspend fun getCompletedMovieKeys(
        accessToken: String =
            requireAccessToken()
    ): Set<String>? =
        getCompletedMovieKeysOrNull(
            accessToken = accessToken
        )

    /**
     * The connect page's totals as this account last produced them, or null
     * when it never has (F6, 2026-12-03).
     *
     * The counters' two real legs are the show library and the completed-movie
     * pair, and each is a heavy read that a spent day refuses. Their own caches
     * answer most of the time, but a cold process on a blocked day has neither
     * (the 16:39 paste: `counts=0 lib=0 mov=0`), and the page whose only job is
     * to prove the link holds something then reads as an empty account. This
     * row is the third answer, and it costs nothing: the totals this account
     * last computed, keyed by the same account stamp the blobs use so a
     * re-link as someone else can never inherit them.
     *
     * [WATCHED_COUNTS_DISK_TTL_MS] is deliberately long. The number is a library
     * TOTAL, not a state machine: it moves by one when something is watched, and
     * every successful counts read rewrites it. A month-old total is still a
     * true statement that the account holds hundreds of titles, which is what
     * the line exists to say; expiry only stops a long-dead account's totals
     * outliving a year of silence.
     */
    internal suspend fun watchedCountsSnapshot(
        accessToken: String
    ): SimklWatchedCounts? {
        val row =
            readSimklJsonFromDisk(
                tokenScopedDiskKey(
                    WATCHED_COUNTS_DISK_KEY_BASE,
                    accessToken
                )
            ) ?: return null

        if (System.currentTimeMillis() - row.updatedAt >= WATCHED_COUNTS_DISK_TTL_MS) return null

        val pair =
            runCatching {
                watchedCountsJsonAdapter.fromJson(
                    row.json
                )
            }.getOrNull()

        if (pair == null || pair.size != 2) return null
        return SimklWatchedCounts(
            series = pair[0],
            movies = pair[1]
        )
    }

    /** Records the totals a successful counts read just produced (F6). */
    internal suspend fun saveWatchedCountsSnapshot(
        accessToken: String,
        counts: SimklWatchedCounts
    ) {
        runCatchingCancellable {
            tmdbJsonCacheDao?.upsert(
                TmdbJsonCacheEntity(
                    key =
                        tokenScopedDiskKey(
                            WATCHED_COUNTS_DISK_KEY_BASE,
                            accessToken
                        ),
                    json =
                        watchedCountsJsonAdapter.toJson(
                            listOf(counts.series, counts.movies)
                        ),
                    updatedAt =
                        System.currentTimeMillis()
                )
            )
        }
    }

    /**
     * The completed-movie keys on disk for this account, inside their TTL.
     *
     * Zero requests, and the one implementation both read paths use: the
     * cold-start fallback under the memory check, and the budget refusal that
     * answers it. They used to be one branch, so a refusal could only ever
     * answer MEMORY - a process started after the read stop (an update install,
     * a kill, a low-memory restart) had nothing to answer with.
     *
     * Called with [completedMovieKeysMutex] held.
     */
    private suspend fun completedMovieKeysFromDiskLocked(
        accessToken: String,
        now: Long,
        /**
         * Refuse a row minted before this instant. A read that can still fetch
         * passes this profile's last watched write, for the library blob's
         * reason ([blobPostdatesWatchedWrite]): a pair from before an unmark
         * must not answer it. The REFUSAL path leaves it 0 - it cannot fetch, so
         * a pre-write pair beats no pair.
         */
        notBeforeMs: Long = 0L,
        /** F2 (spec 2026-12-16): serve the last blob past 12h when the leg
         * cannot fetch, matching the show library's expired-serving rule. */
        allowExpired: Boolean = false
    ): Set<String>? {
        val diskCached =
            readSimklJsonFromDisk(
                tokenScopedDiskKey(
                    COMPLETED_MOVIES_DISK_KEY_BASE,
                    accessToken
                )
            ) ?: return null

        if (!allowExpired && now - diskCached.updatedAt >= COMPLETED_MOVIES_DISK_TTL_MS) return null

        if (diskCached.updatedAt < notBeforeMs) return null

        val parsed =
            runCatching {
                completedMovieKeysJsonAdapter
                    .fromJson(
                        diskCached.json
                    )
                    ?.toSet()
            }.getOrNull() ?: return null

        cachedCompletedMovieKeys = parsed
        // Mint time, not read time (F1.1/F2.2): a near-expiry disk read must
        // not re-arm the 15-minute window or look fresher than it is.
        cachedCompletedMovieKeysFetchedAt = diskCached.updatedAt
        cachedCompletedMovieKeysToken = accessToken
        return parsed
    }

    /**
     * The completed-movie key set, or null when neither leg answered and there
     * is no previous snapshot.
     *
     * Null is what keeps the counts screen's both-legs-or-nothing rule intact: a
     * failed pair must hide the counters, not publish "0 movies watched".
     * [forceRefresh] is the explicit Refresh tap's wish for a coherent pair and
     * bypasses the memory and disk copies, exactly as the counts read used to
     * bypass them unconditionally; the park gate in [getWatchedCountsImpl] still
     * outranks it.
     */
    internal suspend fun getCompletedMovieKeysOrNull(
        accessToken: String =
            requireAccessToken(),

        forceRefresh: Boolean =
            false
    ): Set<String>? {

        val now =
            System.currentTimeMillis()

        /*
         * Same mid-flight-switch guard as getAllShowItemsCached: this fetch
         * belongs to the profile whose auth produced [accessToken]. Its
         * result must not be published (memory) or persisted (diskKey()
         * resolves the ACTIVE profile at write time) once that profile is
         * no longer active — otherwise the OLD account's completed movies
         * become the NEW profile's badge set for up to 12 hours.
         */
        val profileAtStart =
            com.kennyb1201.kbstream.data.sync.ProfileStorage
                .effectiveProfileId(com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext)

        fun profileChanged(): Boolean =
            com.kennyb1201.kbstream.data.sync.ProfileStorage
                .effectiveProfileId(com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext) !=
                profileAtStart

        return completedMovieKeysMutex.withLock {

            val cached =
                cachedCompletedMovieKeys

            // F1.1 (spec 2026-12-01, the movies-pair park gate): the pair was
            // the ONE Simkl read with no park gate, so while the quota was spent
            // every preload paid it again - 32 pair refreshes / 64 calls in one
            // 63-minute process, every one of them a 429. Unconditional,
            // `forceRefresh` included, for the all-shows reason: an explicit
            // refresh is a caller's wish for fresh data, not a licence to ignore
            // a 429. The token check mirrors that gate too - a snapshot minted
            // for another Simkl account must never answer this one's read.
            //
            // F1.2: a gated return records NOTHING - no network, no stamp, and
            // no SimklLegMeter tick (the meter sits after this and after the
            // TTL/disk checks; do not move it above this gate). The leg line
            // counts network fetches, and a parked answer is not one.
            if (readsAreParked()) {
                return@withLock (
                    cached
                        ?.takeIf { cachedCompletedMovieKeysToken == accessToken }
                        ?: completedMovieKeysFromDiskLocked(
                            accessToken = accessToken,
                            now = now,
                            allowExpired = true
                        )
                    )
            }

            // F3 (spec 2026-12-01): a pair that FAILED inside the window answers
            // the snapshot (or null) with no network and no meter tick. The park
            // covers a 429; a throw (timeout, offline, 500) does not park, so
            // without this every preload would re-attempt it - the same storm
            // one size smaller.
            if (
                SimklMoviesPairGate.isHeldAfterFailure(
                    failedAtMs = lastMoviesPairFailedAtMs,
                    nowMs = now
                )
            ) {
                return@withLock (
                    cached
                        ?.takeIf { cachedCompletedMovieKeysToken == accessToken }
                        ?: completedMovieKeysFromDiskLocked(
                            accessToken = accessToken,
                            now = now,
                            allowExpired = true
                        )
                    )
            }

            // F5 (2026-12-03): the same pre-write guard the library blob got.
            // A pair minted before this profile's last watched write is not a
            // fresh answer - and, after [demoteShowLibraryCache]'s rule, it is
            // no longer deleted, so this is what keeps an unmark from being
            // re-read out of the 12 h copy. The refusal exits above and below
            // still serve it: they cannot fetch.
            if (
                !forceRefresh &&
                cached != null &&
                cachedCompletedMovieKeysToken == accessToken &&
                now - cachedCompletedMovieKeysFetchedAt <
                    COMPLETED_MOVIES_TTL_MS &&
                blobPostdatesWatchedWrite(cachedCompletedMovieKeysFetchedAt)
            ) {
                return@withLock cached
            }

            // Disk fallback so a cold start doesn't re-fetch the completed
            // movie lists before the watched markers can resolve.
            if (
                !forceRefresh &&
                cached == null
            ) {
                completedMovieKeysFromDiskLocked(
                    accessToken = accessToken,
                    now = now,
                    notBeforeMs = lastWatchedWriteAt()
                )?.let { return@withLock it }
            }

            // F2 (spec 2026-12-01): the pair stops refreshing at its read
            // threshold - the burn lead's cap, so a preload loop cannot spend a
            // whole day two requests at a time. That threshold is the read
            // budget now (2026-12-03): at 65% a refused pair answered `cached`
            // only while a copy existed, and with none the connect page's
            // both-legs-or-nothing rule hid MOVIES WATCHED beside a series
            // count that did answer. Past the read budget the badges keep
            // resolving against the 12 h disk keys the fallback above served.
            if (!SimklDailyBudget.allows(SimklBudgetLeg.MOVIES)) {
                // Memory first, then the 12 h disk copy (2026-12-03): a refusal
                // that answered memory only was an empty answer for a process
                // that started after the read stop - the connect page's
                // both-legs-or-nothing rule then hid MOVIES WATCHED beside a
                // series count that did answer. A disk read spends nothing, so
                // the refusal is still incapable of asking Simkl.
                return@withLock (
                    cached
                        ?: completedMovieKeysFromDiskLocked(
                            accessToken = accessToken,
                            now = now,
                            allowExpired = true
                        )
                )
            }

            // F0 (spec 2026-11-30): one leg per pair refresh, counted here so
            // the leg line shows the pair's cost without counting its two
            // requests separately. The BUDGET counts them as two requests (F1.2)
            // - events and requests differ by design.
            SimklLegMeter.record(
                SimklLegMeter.MOVIES
            )

            // F3 (spec 2026-12-01): a pair that THROWS is stamped failed HERE,
            // then re-thrown unchanged - the caller's keepPreviousOnFailure path
            // still sees the exception it always did, but the next preloads
            // inside the window answer the snapshot instead of stacking attempts
            // on the outage.
            val completedResponse =
            try {
                api.getCompletedMovies(
                    authorization =
                        bearer(
                            accessToken
                        ),

                    dateFrom =
                        null,

                    extended =
                        "full"
                )
            } catch (e: Exception) {
                lastMoviesPairFailedAtMs =
                    System.currentTimeMillis()
                throw e
            }

        val allItemsResponse =
            try {
                api.getAllMovieItems(
                    authorization =
                        bearer(
                            accessToken
                        ),

                    dateFrom =
                        null,

                    extended =
                        "full"
                )
            } catch (e: Exception) {
                lastMoviesPairFailedAtMs =
                    System.currentTimeMillis()
                throw e
            }

        // A failed leg is not an empty account. Both calls return a Retrofit
        // Response, and a non-2xx leg used to contribute emptySet() with no
        // failure branch at all - so ONE transient 5xx/401 published "you have
        // completed no movies", fresh-stamped in memory AND on disk (12 h TTL),
        // erasing every completed-movie checkmark for the rest of the day and
        // surviving restarts. Serve the previous snapshot instead and publish
        // nothing: the same rule the Trakt paged-watched walk and the MDBList
        // snapshot path already enforce.
        if (!completedResponse.isSuccessful || !allItemsResponse.isSuccessful) {
            Log.w(
                "SIMKL_REPO",
                "completed-movies refresh failed (completed=${completedResponse.code()}, " +
                    "all=${allItemsResponse.code()}); serving the previous snapshot"
            )

            // F1.4 (spec 2026-12-01): the pair was a SILENT 429 consumer - a
            // refusal neither gated nor parked the reads, so the park was
            // established only when some other leg happened to 429 first, and
            // every preload between paid the pair again. Park here, on the
            // failing response's code and Retry-After: the next preload (this
            // pass's second half included) hits the F1.1 gate instead of the
            // network, and the other read legs learn the same park.
            val failedResponse =
                if (!completedResponse.isSuccessful) {
                    completedResponse
                } else {
                    allItemsResponse
                }
            parkReads(
                code = failedResponse.code(),
                retryAfter = failedResponse.headers()["Retry-After"],
                bodyError = errorFieldOf(
                    runCatching {
                        failedResponse.errorBody()?.string()
                    }.getOrNull()
                )
            )

            // F3: with no snapshot to serve, the pair could not be read at all.
            // Stamp it so the next five minutes answer null instead of stacking
            // attempts, and the counts screen keeps hiding its counters.
            if (cached == null) {
                lastMoviesPairFailedAtMs =
                    System.currentTimeMillis()
            }
            return@withLock (
                cached
                    ?: completedMovieKeysFromDiskLocked(
                        accessToken = accessToken,
                        now = now,
                        allowExpired = true
                    )
                )
        }

        fun extractKeys(
            body: SimklCompletedMoviesResponse?
        ): Set<String> {

            if (
                body == null
            ) {
                return emptySet()
            }

            return body.movies
                .flatMap { item ->

                    val ids =
                        item.movie
                            ?.ids

                    buildList {

                        ids
                            ?.imdb
                            ?.takeIf {
                                it.isNotBlank()
                            }
                            ?.let {
                                add(
                                    "imdb:$it"
                                )
                            }

                        ids
                            ?.tmdb
                            ?.let {
                                add(
                                    "tmdb:$it"
                                )
                            }

                        ids
                            ?.simkl
                            ?.let {
                                add(
                                    "simkl:$it"
                                )
                            }
                    }
                }
                .toSet()
        }

        val completedKeys =
            if (
                completedResponse.isSuccessful
            ) {
                extractKeys(
                    completedResponse.body()
                )
            } else {
                emptySet()
            }

        val allMovieKeys =
            if (
                allItemsResponse.isSuccessful
            ) {
                extractKeys(
                    allItemsResponse.body()
                )
            } else {
                emptySet()
            }

            val merged =
                completedKeys +
                    allMovieKeys

            // Discard when the profile switched mid-fetch: publishing here
            // would write the OLD account's keys under the NEW profile's
            // disk key (diskKey() resolves the ACTIVE profile at write
            // time), poisoning its watched badges for 12 hours.
            if (profileChanged()) {
                Log.w(
                    "SIMKL_REPO",
                    "completed-movies response dropped: profile switched mid-fetch"
                )
                return@withLock cached
            }

            cachedCompletedMovieKeys =
                merged

            cachedCompletedMovieKeysFetchedAt =
                now

            cachedCompletedMovieKeysToken =
                accessToken

            // F3 (spec 2026-12-01): a success re-engages both TTLs, so the
            // failed-at window is cleared with them.
            lastMoviesPairFailedAtMs =
                0L

            runCatchingCancellable {
                tmdbJsonCacheDao?.upsert(
                    TmdbJsonCacheEntity(
                        key =
                            tokenScopedDiskKey(
                                COMPLETED_MOVIES_DISK_KEY_BASE,
                                accessToken
                            ),

                        json =
                            completedMovieKeysJsonAdapter
                                .toJson(
                                    merged.toList()
                                ),

                        updatedAt =
                            now
                    )
                )
            }

            merged
        }
    }

    /**
     * When the read legs may ask Simkl again (m23), 0 when they may ask now.
     *
     * Shared by the CW feed and the all-shows read: both are what a Home pass
     * fires, and a 429 from either is equally an instruction about the account.
     *
     * Restored from prefs on first use (F3, 2026-11-19). A daily-quota 429 now
     * parks for the header's ~16 hours, and an in-memory deadline would be
     * forgotten by any update, force-stop or reboot - the next Home pass would
     * spend calls re-learning the same 429 (and a drain could spend two).
     */
    @Volatile
    private var readsParkedUntilMs: Long = 0L

    /**
     * The class the park in force was set by (spec 2026-12-01, F2):
     * `USER_DAILY` / `APP_DAILY` / `BURST`, restored from the same prefs file as
     * the deadline. Null for a park recorded before this was persisted - the
     * diagnostics line then prints `(429)` and invents nothing.
     */
    @Volatile
    private var readsParkedLimit: String? = null

    /**
     * When the movies pair last failed (spec 2026-12-01, F3), 0 when it has not.
     *
     * In memory only, deliberately: the park covers the 429 case across restarts
     * (it is persisted), and a persisted failed-at would let a stale failure
     * outlive the outage it measured. A restart re-asking once costs one pair.
     * Read and written by [getCompletedMovieKeysOrNull] only.
     */
    @Volatile
    private var lastMoviesPairFailedAtMs: Long = 0L

    /**
     * The account whose persisted park is loaded right now (2026-12-03).
     *
     * Null before the first read. The park used to be one process-wide value,
     * which meant the FIRST profile's 429 silenced every other profile on the
     * device - even though each profile may hold its own Simkl account with its
     * own untouched allowance, and the budget beside it is already keyed by
     * account. The 2026-12-02 field report is exactly that: `parked 273min (429
     * USER_DAILY)` on an account that had spent 2 requests, while the other
     * profiles' reads were dead too.
     */
    @Volatile
    private var readParkRestoredFor: String? = null

    /** Whether the waiting deletes have been read (once per instance). */
    @Volatile
    private var pendingDeletesRestored: Boolean = false

    /**
     * The app-private file the read parks survive in (F3).
     *
     * Not profile-scoped (the file), but every key inside it is account-scoped
     * (2026-12-03): the auth store is per profile because there are several
     * tokens, and the park is per account for the same reason. Storing one
     * deadline for all of them is what let one account's 429 stop the others.
     */
    private val readParkPrefs
        get() = context
            ?.applicationContext
            ?.let { Prefs.file(it, READ_PARK_PREFS) }

    internal fun readsAreParked(): Boolean {
        restoreReadParkOnce()
        return System.currentTimeMillis() < readsParkedUntilMs
    }

    /**
     * The account a park belongs to (2026-12-03).
     *
     * The budget's own tag: it is what the profile's Simkl connection is bound
     * to, it is already non-reversible, and the budget has to know the same
     * answer for its ledger - one identity, so the two cannot disagree about
     * whose allowance is being spent or parked.
     */
    private fun readParkAccount(): String = SimklDailyBudget.activeAccountTag()

    // ── One `sync/activities` answer, shared ──────────────────────────────

    /**
     * The last activities answer, and the account it belongs to (2026-12-03).
     *
     * The 0.9.625 field paste spent 48 Simkl requests in six minutes with
     * `act=17`: three legs (`hasWatchedActivityChanged`, `watchedActivityChanges`,
     * `markWatchedActivitySynced`, and the marker refresh) each asked the
     * CHEAPEST endpoint independently to decide whether to spend a read, so the
     * gate was the most expensive leg in the session. One answer, shared for a
     * short window, is what the endpoint was designed for.
     */
    @Volatile
    private var sharedActivities: SimklActivitiesResponse? = null

    @Volatile
    private var sharedActivitiesAtMs: Long = 0L

    @Volatile
    private var sharedActivitiesAccount: String? = null

    /**
     * `sync/activities`, answered once per [ACTIVITIES_SHARE_TTL_MS] per account.
     *
     * A 429 inside the window still parks normally - only a SUCCESSFUL answer is
     * cached, so a failure is never shared.
     *
     * TEN MINUTES, not ninety seconds (2026-12-06). The window only decides how
     * soon a change made on ANOTHER device is noticed, and this app's own writes
     * invalidate its caches directly - so ninety seconds of freshness bought
     * one request per screen build after it, for the whole evening, to learn
     * that nothing had moved. Ten minutes still collapses every leg of a Home
     * build (and its marker refresh) into one request, which is what the window
     * was for.
     */
    internal suspend fun activitiesShared(
        accessToken: String =
            requireAccessToken()
    ): SimklActivitiesResponse {
        val account = readParkAccount()
        val now = System.currentTimeMillis()
        sharedActivities
            ?.takeIf {
                sharedActivitiesAccount == account &&
                    now - sharedActivitiesAtMs < ACTIVITIES_SHARE_TTL_MS
            }
            ?.let { return it }

        val fresh =
            getActivities(
                accessToken
            )
        sharedActivities = fresh
        sharedActivitiesAtMs = now
        sharedActivitiesAccount = account
        return fresh
    }

    /**
     * Reads the persisted deadline - and the deletes waiting on it - once.
     *
     * A persisted deadline in the past is no park: [readsAreParked] already
     * answers false for it, and clearing it here would only turn a stale value
     * into an extra write on the next start.
     */
    @Synchronized
    private fun restoreReadParkOnce() {
        // Per ACCOUNT, and re-read when the active account changes (2026-12-03):
        // a deadline learned for one account says nothing about another's
        // allowance, and carrying it across a profile switch is the bug this
        // replaced.
        val account = readParkAccount()
        if (readParkRestoredFor != account) {
            readParkRestoredFor = account
            readsParkedUntilMs = 0L
            readsParkedLimit = null
            val prefs = readParkPrefs
            if (prefs != null) {
                val persisted = prefs.getLong(readParkKey(KEY_READ_PARK_UNTIL_MS, account), 0L)
                if (persisted > readsParkedUntilMs) readsParkedUntilMs = persisted
                // The class travels with the deadline it describes (F2.3): absent
                // on an install that parked before this shipped, and never
                // backfilled - a name invented for an old park would be a guess
                // about a 429 nobody recorded.
                readsParkedLimit =
                    prefs.getString(readParkKey(KEY_READ_PARK_LIMIT, account), null)
                        ?.takeIf { it.isNotBlank() }
            }
        }
        if (pendingDeletesRestored) return
        pendingDeletesRestored = true

        val prefs = readParkPrefs ?: return
        val waiting = decodePendingPlaybackDeletes(prefs.getString(KEY_PENDING_PLAYBACK_DELETES, null))
        if (waiting.isNotEmpty()) {
            // Oldest first, and the bound still applies: a blob written by a
            // future build cannot make the working set larger than this one
            // knows how to replay.
            pendingPlaybackDeletes.addAll(waiting.takeLast(MAX_PENDING_PLAYBACK_DELETES))
        }
    }

    /**
     * Playback-session deletes that could not run because the read leg was
     * parked (F1, 2026-11-11), in the order they were recorded.
     *
     * The delete half of a mark-watched needs the OPEN SESSION LIST, and that
     * list is a read: while Simkl is rate-limiting, a parked delete used to
     * answer "nothing to delete" and the paused pre-completion session stayed
     * on the server - so it resurfaced in Continue Watching at its old progress
     * ("99% watched") even though the episode was completed. There is no next
     * mark-watched for that title to retry on, which is why the delete is
     * recorded rather than just skipped.
     *
     * Persisted with the park since 2026-11-19 (F3), and that is a consequence
     * of F1 rather than a preference: these were in memory on the rationale that
     * the park was a deadline of at most ten minutes, so losing a record to
     * process death cost exactly what not having the mechanism cost. A spent
     * daily quota parks for the header's ~16 hours, and a delete recorded in
     * hour 1 of that park MUST still replay when it lifts - otherwise a restart
     * leaves the completed episode's pre-completion session to resurface in
     * Continue Watching at its old progress, the exact bug this exists to
     * prevent. Still bounded, because a pathological run of parked marks must
     * not grow it without limit; the OLDEST entry is dropped first, so the most
     * recent intent (the title just completed) is the one that survives.
     */
    private val pendingPlaybackDeletes = LinkedHashSet<PendingPlaybackDelete>()

    /** Stable account identity for fences on queued playback deletes. */
    internal fun playbackAccountKeyForQueue(): String =
        context?.let { simklBudgetAccountKey(it) }.orEmpty()

    /** Records a delete the parked read leg could not act on. */
    @Synchronized
    internal fun notePendingPlaybackDelete(delete: PendingPlaybackDelete) {
        restoreReadParkOnce()
        val owned = if (delete.accountKey.isNotBlank()) delete else
            delete.copy(accountKey = playbackAccountKeyForQueue())
        if (!pendingPlaybackDeletes.add(owned)) return
        while (pendingPlaybackDeletes.size > MAX_PENDING_PLAYBACK_DELETES) {
            pendingPlaybackDeletes.remove(pendingPlaybackDeletes.first())
        }
        persistPendingPlaybackDeletes()
    }

    /** A snapshot of what is waiting, for the replay (see [replayPendingPlaybackDeletes]). */
    @Synchronized
    internal fun pendingPlaybackDeleteSnapshot(): List<PendingPlaybackDelete> {
        restoreReadParkOnce()
        return pendingPlaybackDeletes.toList()
    }

    /** Drops the entries that have been acted on, keeping any that failed. */
    @Synchronized
    internal fun forgetPendingPlaybackDeletes(applied: Collection<PendingPlaybackDelete>) {
        if (applied.isEmpty()) return
        restoreReadParkOnce()
        pendingPlaybackDeletes.removeAll(applied.toSet())
        persistPendingPlaybackDeletes()
    }

    /**
     * The deletes as one prefs string. Written on record/forget only - never per
     * read, which is what makes persisting them safe next to a read path that
     * runs on every Home build.
     */
    private fun persistPendingPlaybackDeletes() {
        readParkPrefs
            ?.edit()
            ?.putString(
                KEY_PENDING_PLAYBACK_DELETES,
                encodePendingPlaybackDeletes(pendingPlaybackDeletes)
            )
            ?.apply()
    }

    /**
     * Parks the read legs for a 429's `Retry-After`, or for half a minute on a
     * plain failure. @Synchronized so two failing legs cannot race the park's
     * deadline backwards.
     *
     * [bodyError] is the 429 body's `error` field when the caller could read it
     * (F1, 2026-11-19): it decides whether the header is the whole wait - a
     * spent daily quota answers again after its reset and not before - or is
     * clamped like a burst. See [SimklReadPark], which owns that arithmetic.
     */
    /**
     * F4 (spec 2026-12-01): publishes this device's Simkl spend for the active
     * account with the next profiles-blob push, every
     * [SimklDailyBudget.PUBLISH_EVERY] requests.
     *
     * The blob is built fresh here rather than at push time because the number
     * has to be in the document the outbox already holds - the same shape
     * `MdbListClient.publishSpend` uses. A local-only install pays nothing:
     * `enqueuePrefs` returns when the account is not signed in.
     */
    private fun publishBudgetSpendIfDue() {
        val share = SimklDailyBudget.takePublishDue() ?: return
        val ctx = context?.applicationContext ?: return
        runCatching {
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                ctx,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_PROFILES,
                com.kennyb1201.kbstream.data.sync.ProfileManager.profilesSyncBlob(ctx)
            )
        }
        Log.i(
            "SIMKL_REPO",
            "budget spend published day=${share.day} spent=${share.spent}"
        )
    }

    @Synchronized
    internal fun parkReads(
        code: Int?,
        retryAfter: String?,
        bodyError: String? = null
    ) {
        // A budget refusal is not a 429 (spec 2026-12-01, F3). The budget
        // interceptor answers locally with its own 429 and that body's error is
        // deliberately not one of Simkl's classes, so a caller that classified
        // the response can be told apart here. The budget already holds the leg
        // until the reset; parking on top would be redundant and would mislabel
        // a local refusal as the server's.
        if (bodyError == SIMKL_LOCAL_BUDGET_ERROR) return

        restoreReadParkOnce()

        val quota =
            SimklAuthV2Rules.rateLimit(
                statusCode = code ?: 0,
                bodyError = bodyError
            )

        // The park and the budget are the SAME fact (field report 2026-12-02):
        // this is the call that decides how long reads sit out, and it left the
        // budget's learning to the OkHttp interceptor alone. The paste showed
        // `parked 37min (429 USER_DAILY)` beside `learned=600` - the account had
        // been refused at 76 requests, nothing had measured it, and the next day
        // opened with 480 reads allowed again. Learning here means any leg, on
        // any client, teaches the envelope from the 429 that parked it. A
        // non-429 failure classifies as NONE, which moves nothing.
        SimklDailyBudget.noteRateLimit(
            kind = quota,
            retryAfterSeconds = retryAfter?.trim()?.toLongOrNull()
        )

        val now = System.currentTimeMillis()
        val until = now + SimklReadPark.durationMs(code, retryAfter, quota)

        // Only forward: a short park arriving behind a long one must never cut
        // the long one short.
        if (until > readsParkedUntilMs) {
            readsParkedUntilMs = until
            // F2.2 (spec 2026-12-01): the class is persisted with the deadline
            // it describes, in the same write - one source of truth. It is what
            // COPY DIAGNOSTICS prints and what answers the still-owed question
            // (which quota: this account's or the app's) without logcat. BURST
            // is stored the same way: the name says what tripped it, the
            // duration is what the park is.
            readsParkedLimit = quota.name
            // The account's own key (2026-12-03): this park must never stop
            // another profile's reads, because that account's 429 was about this
            // account's allowance.
            readParkPrefs
                ?.edit()
                ?.putLong(readParkKey(KEY_READ_PARK_UNTIL_MS), until)
                ?.putString(readParkKey(KEY_READ_PARK_LIMIT), quota.name)
                ?.apply()
            Log.i(
                "SIMKL_REPO",
                "reads parked for ${(until - now) / 1_000}s " +
                    "(code=${code ?: "none"} limit=$quota " +
                    "header-daily=${SimklReadPark.headerOutlastsBurst(retryAfter)})"
            )
        }
    }

    suspend fun getContinueWatching(
        accessToken: String =
            requireAccessToken(),

        forceRefresh: Boolean =
            false,

        /** A5: Continue Watching must treat a parked read with no answer as
         * Failed (preserve its slot), not as an empty success. */
        throwWhenParkedWithoutAnswer: Boolean =
            false
    ): List<SimklContinueWatchingItem> {

        // Captured up front: everything published below has to still belong
        // to this profile, and to the same generation of the feed, when it
        // lands (see [cachedContinueWatchingOwner] and
        // [SimklCacheKeys.mayPublishContinueWatchingFetch]).
        val ownerAtStart =
            activeOwner()

        val epochAtStart =
            continueWatchingEpoch

        // 2026-12-04: keyed on the ACCOUNT, not the profile - see
        // [cachedContinueWatchingToken].
        if (
            !forceRefresh &&
            cachedContinueWatching != null &&
            cachedContinueWatchingToken == accessToken &&
            System.currentTimeMillis() -
                cachedContinueWatchingFetchedAt <
                CONTINUE_WATCHING_TTL_MS
        ) {
            return cachedContinueWatching.orEmpty()
        }

        // m23: the write legs park on a 429 honouring Retry-After, and the read
        // legs treated one as any other failure - so while Simkl was rate-
        // limiting, every Home/Continue-Watching build re-fired the whole read
        // set (playback + watching + up to ten pages of completed shows) because
        // nothing recorded that the last attempt failed. The TTLs above only gate
        // SUCCESSFUL fetches. A parked read answers the cache it has.
        if (!forceRefresh && readsAreParked()) {
            // The hot path stays a field read; only a cold start enters here.
            cachedContinueWatching
                ?.takeIf { cachedContinueWatchingToken == accessToken }
                ?.let { return it }

            // F2.1 (spec 2026-12-01, disk serve while parked): the parked read
            // used to answer an EMPTY rail even though the 6 h feed blob was on
            // disk and a normal cold start serves it happily. Zero calls, so the
            // network gate stands untouched; the disk TTL, the owner check and
            // the epoch check are the unparked path's own (F2.2).
            val served =
                continueWatchingFromDisk(
                    accessToken = accessToken,
                    ownerAtStart = ownerAtStart,
                    epochAtStart = epochAtStart,
                    nowMs = System.currentTimeMillis()
                )
                    ?: run {
                        if (throwWhenParkedWithoutAnswer) {
                            throw IllegalStateException(
                                "Simkl continue watching parked without cached answer"
                            )
                        }
                        return emptyList()
                    }

            // F2.3: logcat proof, and no CW_FETCH tick - a disk serve is not a
            // fetch.
            Log.i(
                "SIMKL_REPO",
                "continue-watching served from disk while parked: " +
                    "age=${served.ageMs / 60_000L}min"
            )
            return served.value
        }

        // F2 (spec 2026-12-01): the CW core (playback + watching) is the LAST
        // read to defer - it runs to the full read budget - but past it the
        // fetch is not attempted at all: the rail answers its cache and the day
        // stays shut until the reset. A gate, not a park: nothing here writes
        // readsParkedUntilMs, and `forceRefresh` does not bypass it (a wish for
        // fresh data is not a licence to spend a spent quota).
        if (!SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE)) {
            // Token-guarded since 2026-12-04: the feed now survives a switch
            // (see [cachedContinueWatchingToken]), so this refusal - the one
            // path that answers the cache without having just checked the
            // account - must not hand this account's rows to another.
            val cached =
                cachedContinueWatching?.takeIf {
                    cachedContinueWatchingToken == accessToken
                }
            if (cached == null && throwWhenParkedWithoutAnswer) {
                throw IllegalStateException(
                    "Simkl continue watching budget-parked without cached answer"
                )
            }
            return cachedContinueWatching?.takeIf {
                cachedContinueWatchingToken == accessToken
            }.orEmpty()
        }

        // F4 (spec 2026-12-01): every 50 requests this device's spend rides the
        // next profiles-blob push. No new channel; the outbox already holds it.
        publishBudgetSpendIfDue()

        // Disk fallback so the rail renders immediately on a cold start
        // instead of waiting for playback + watching-shows network calls. The
        // consult is shared with the parked branch (F2.1), so the two paths
        // cannot drift.
        if (
            !forceRefresh &&
            cachedContinueWatching == null
        ) {
            continueWatchingFromDisk(
                accessToken = accessToken,
                ownerAtStart = ownerAtStart,
                epochAtStart = epochAtStart,
                nowMs = System.currentTimeMillis()
            )
                ?.let { return it.value }
        }

        // F0 (spec 2026-11-30): one fetch, counted HERE - after every cache,
        // disk and park answer above - so the leg line counts network fetches
        // rather than Home builds.
        SimklLegMeter.record(
            SimklLegMeter.CW_FETCH
        )

        try {
            val playbackItems =
                getPlaybackItems(
                    accessToken
                )

            val watchingShows =
                getWatchingShows(
                    accessToken
                ).shows

            // Simkl does not reliably move a show back to "watching" when a
            // new season airs, so the completed list is read too: a show that
            // was finished long ago but has aired episodes left belongs on the
            // rail, and the SAME candidate rule decides that (see
            // isContinueWatchingCandidate). Paged because a completed library
            // is large; an empty page ends the walk.
            //
            // F2 (spec 2026-11-30): the walk's ANSWER is cached (12 h memory /
            // 24 h disk), so a warm feed pays two reads here instead of 2-12.
            // Batch F3: the walk is paged to completion (empty page or daily
            // budget), never cut off at a fixed page count; a budget stop is
            // partial and is neither cached nor treated as complete.
            val completedShows =
                completedShowTallies(
                    accessToken =
                        accessToken,

                    ownerAtStart =
                        ownerAtStart,

                    fetchedEpoch =
                        epochAtStart
                )

            val watchingBySimklId:
                Map<String, SimklWatchingShowItem> =
                watchingShows
                    .mapNotNull { watchedShow ->
                        watchedShow.show
                            ?.ids
                            ?.simkl
                            ?.toString()
                            ?.let {
                                it to watchedShow
                            }
                    }
                    .toMap()

            fun isTrulyCompleted(
                simklId: String
            ): Boolean {

                val watchingEntry =
                    watchingBySimklId[
                        simklId
                    ]
                        ?: return false

                /*
                 * Continue Watching only cares that there is nothing AIRED
                 * left to resume, so a caught-up show still drops its stale
                 * 95%-progress session here. The badge rule is stricter
                 * (isShowFullyWatched) and no longer counts a caught-up
                 * show as finished.
                 */
                return isCaughtUpOnAiredEpisodes(
                    watchingEntry
                )
            }

            val playbackMapped =
                playbackItems.mapNotNull { item ->

                    when {

                        item.movie != null -> {

                            val movie =
                                item.movie

                            val simklId =
                                movie.ids
                                    ?.simkl
                                    ?.toString()
                                    ?: item.id
                                        ?.toString()
                                    ?: return@mapNotNull null

                            val imdbId =
                                movie.ids
                                    ?.imdb
                                    ?.takeIf {
                                        it.isNotBlank()
                                    }

                            // A paused session for a movie this profile has
                            // already completed locally is a leftover record
                            // (e.g. finished on another device). Drop it and
                            // delete it server-side so the movie doesn't
                            // linger in Continue Watching at its old
                            // progress.
                            val movieParentIds =
                                listOfNotNull(
                                    imdbId,
                                    movie.ids?.tmdb?.let { "tmdb:$it" }
                                )

                            val movieLocallyCompleted =
                                movieParentIds.any { parentId ->
                                    runCatchingCancellable {
                                        scopedHistoryDao
                                            ?.getCompletedForParent(parentId)
                                            ?.isNotEmpty() == true
                                    }.getOrDefault(false)
                                }

                            if (movieLocallyCompleted) {
                                Log.d(
                                    "SIMKL_REPO",
                                    "continueWatching: dropping stale movie " +
                                        "session movie=$simklId (completed locally)"
                                )

                                deletePlaybackSessionForFeed(item.id)

                                return@mapNotNull null
                            }

                            // Same rule the episode sessions get below: a
                            // movie session this far along is finished, not a
                            // resume point (the player marks a title complete
                            // at 95%), so the card it produced was a
                            // "99% watched" ghost.
                            if (
                                ShowCompletionRules.isFinishedPlaybackSession(
                                    item.progress
                                )
                            ) {
                                Log.d(
                                    "SIMKL_REPO",
                                    "continueWatching: dropping finished " +
                                        "movie session movie=$simklId " +
                                        "progress=${item.progress}"
                                )

                                deletePlaybackSessionForFeed(item.id)

                                return@mapNotNull null
                            }

                            SimklContinueWatchingItem(
                                id =
                                    "movie-$simklId",

                                playbackId =
                                    item.id,

                                imdbId =
                                    imdbId,

                                tmdbId =
                                    movie.ids
                                        ?.tmdb,

                                simklId =
                                    movie.ids
                                        ?.simkl
                                        ?: simklId
                                            .toIntOrNull(),

                                title =
                                    movie.title
                                        ?: "Untitled movie",

                                year =
                                    movie.year,

                                posterUrl =
                                    normalizePosterUrl(
                                        movie.poster
                                    ),

                                lastWatchedAt =
                                    item.pausedAt,

                                progress =
                                    item.progress,

                                upNextText =
                                    "Resume movie",

                                mediaType =
                                    "movie",

                                source =
                                    "playback",

                                season =
                                    null,

                                episode =
                                    null
                            )
                        }

                        item.show != null -> {

                            val show =
                                item.show

                            val simklId =
                                show.ids
                                    ?.simkl
                                    ?.toString()
                                    ?: item.id
                                        ?.toString()
                                    ?: return@mapNotNull null

                            /*
                             * A session is no longer a resume point once the
                             * show is caught up on everything aired (there is
                             * nothing left to pick up - the resume card for a
                             * caught-up show is always stale, at any
                             * progress) or once the session itself sits at the
                             * finished mark: the player marks a title complete
                             * at 95%, so a session that late belongs to an
                             * episode the user is done with, whatever Simkl's
                             * watched tally still says. Either way the record
                             * is deleted, so the next feed refresh cannot put
                             * the card back - this is the "episode I never
                             * started shows 99% watched" ghost.
                             */
                            if (
                                isTrulyCompleted(
                                    simklId
                                ) ||
                                ShowCompletionRules.isFinishedPlaybackSession(
                                    item.progress
                                )
                            ) {
                                Log.d(
                                    "SIMKL_REPO",
                                    "continueWatching: dropping stale show " +
                                        "session show=$simklId " +
                                        "progress=${item.progress} " +
                                        if (
                                            isTrulyCompleted(
                                                simklId
                                            )
                                        ) {
                                            "(nothing aired left)"
                                        } else {
                                            "(session finished)"
                                        }
                                )

                                deletePlaybackSessionForFeed(item.id)

                                return@mapNotNull null
                            }

                            val imdbId =
                                show.ids
                                    ?.imdb
                                    ?.takeIf {
                                        it.isNotBlank()
                                    }

                            // Episode-level staleness: a paused playback
                            // session for an episode that is ALREADY watched
                            // — either marked watched on Simkl (the
                            // completion synced a moment after the scrobble
                            // stop, or the episode was finished on another
                            // device) or completed locally on this profile —
                            // is a leftover session record, not a resume
                            // point. Drop it — and delete it server-side —
                            // so Continue Watching doesn't show the episode
                            // stuck at its pre-completion progress (e.g.
                            // "99% watched") forever.
                            val sessionSeason =
                                item.episode
                                    ?.season

                            val sessionEpisode =
                                item.episode
                                    ?.episode

                            if (
                                sessionSeason != null &&
                                sessionEpisode != null
                            ) {
                                // Null means Simkl could not answer. The
                                // decision below DELETES a session record, so
                                // an unanswered read must not be read as
                                // "not watched": only a positive answer may
                                // drop it (spec 2026-11-23, F1).
                                val watchedEpisodes =
                                    runCatchingCancellable {
                                        getWatchedEpisodesForShowByImdb(
                                            imdbId = imdbId.orEmpty(),
                                            tmdbId = show.ids?.tmdb
                                        )
                                    }
                                        .getOrNull()

                            val locallyCompleted =
                                localCompletedEpisodeExists(
                                    parentIds = listOfNotNull(
                                        imdbId,
                                        show.ids?.tmdb?.let { "tmdb:$it" }
                                    ),
                                    season = sessionSeason,
                                    episode = sessionEpisode
                                )

                            if (
                                watchedEpisodes?.contains(sessionSeason to sessionEpisode) == true ||
                                locallyCompleted
                            ) {
                                Log.d(
                                    "SIMKL_REPO",
                                    "continueWatching: dropping stale session " +
                                        "show=$simklId s=$sessionSeason e=$sessionEpisode " +
                                        "(episode already watched: " +
                                        if (locallyCompleted) "local)" else "simkl)"
                                )

                                deletePlaybackSessionForFeed(item.id)

                                return@mapNotNull null
                            }
                        }

                        SimklContinueWatchingItem(
                            id =
                                "show-$simklId",

                                playbackId =
                                    item.id,

                                imdbId =
                                    imdbId,

                                tmdbId =
                                    show.ids
                                        ?.tmdb,

                                simklId =
                                    show.ids
                                        ?.simkl
                                        ?: simklId
                                            .toIntOrNull(),

                                title =
                                    show.title
                                        ?: "Untitled show",

                                year =
                                    show.year,

                                posterUrl =
                                    normalizePosterUrl(
                                        show.poster
                                    ),

                                lastWatchedAt =
                                    item.pausedAt,

                                progress =
                                    item.progress,

                                upNextText =
                                    buildPlaybackUpNextText(
                                        item.episode
                                    ),

                                mediaType =
                                    "series",

                                source =
                                    "playback",

                                season =
                                    item.episode
                                        ?.season,

                                // A session the tracker could not place
                                // arrives as episode 0, which is not an
                                // episode - see EpisodeNumbering. Read as
                                // one, the card said "S02 · E00" and the
                                // player "Season 2 Episode 00" over blank
                                // artwork.
                                episode =
                                    namedEpisodeNumber(
                                        item.episode
                                            ?.episode
                                    )
                            )
                        }

                        else ->
                            null
                    }
                }

            val playbackIds =
                playbackMapped
                    .map {
                        it.id
                    }
                    .toSet()

            val watchingMapped =
                watchingShows
                    .asSequence()
                    .mapNotNull { item ->
                        continueWatchingFromTrackerItem(
                            item = item,
                            playbackIds = playbackIds,
                            alreadyEmittedIds = emptySet(),
                            allowLastWatchedFallback = true
                        )
                    }
                    .toList()

            // The completed leg: shows Simkl still lists as COMPLETED even
            // though a new season has begun airing (see getCompletedShowsImpl),
            // so they reach the SAME candidate rule and the SAME mapping. A
            // card here therefore scores and badges exactly like a watching-leg
            // one. `last_watched` is not part of this payload, so `next_to_watch`
            // is the only target source.
            val trackerEmittedIds =
                watchingMapped
                    .map {
                        it.id
                    }
                    .toSet()

            val completedMapped =
                completedShows
                    .asSequence()
                    .mapNotNull { item ->
                        continueWatchingFromTrackerItem(
                            item = item,
                            playbackIds = playbackIds,
                            alreadyEmittedIds = trackerEmittedIds,
                            allowLastWatchedFallback = false
                        )
                    }
                    .toList()

            val result =
                (                    playbackMapped +
                        watchingMapped +
                        completedMapped
                )
                    .sortedWith(
                        compareByDescending<
                            SimklContinueWatchingItem
                            > {
                                scoreContinueWatchingItem(
                                    it
                                )
                            }
                            .thenByDescending {
                                sortableTimestamp(
                                    it.lastWatchedAt
                                )
                            }
                            .thenBy {
                                it.title
                                    .lowercase()
                            }
                    )

            // A switch mid-fetch cleared the cache above; publishing now
            // would stamp THIS profile's feed under the NEW profile's memory
            // slot and disk key. And an invalidation mid-fetch (the player's
            // completion push) would re-stamp the pre-completion list with a
            // fresh timestamp, serving it for the whole TTL. Return the result
            // to the (already stale) caller without caching it.
            if (
                !SimklCacheKeys.mayPublishContinueWatchingFetch(
                    fetchedOwner = ownerAtStart,
                    currentOwner = activeOwner(),
                    fetchedEpoch = epochAtStart,
                    currentEpoch = continueWatchingEpoch
                )
            ) {
                return result
            }

            cachedContinueWatching =
                result

            cachedContinueWatchingFetchedAt =
                System.currentTimeMillis()

            cachedContinueWatchingOwner =
                ownerAtStart

            cachedContinueWatchingToken =
                accessToken

            persistProfileBlobIfCurrent(
                key = diskKey(CONTINUE_WATCHING_DISK_KEY_BASE),
                payloadJson = continueWatchingJsonAdapter.toJson(result),
                accessToken = accessToken,
                ownerAtStart = ownerAtStart,
                fetchedEpoch = epochAtStart
            )

            return result

        } catch (e: kotlinx.coroutines.CancellationException) {

            // Not a fetch failure. The caller is being canceled, so its result
            // is discarded either way - and answering with the last cached feed
            // here is what made a canceled continue-watching load look like a
            // successful one. (The runCatchingCancellable write above rethrows
            // for the same reason.)
            throw e

        } catch (e: Exception) {

            Log.e(
                "SIMKL_REPO",
                "getContinueWatching failed: " +
                    e.message,
                e
            )

            // m23: a failed read backs off before the next Home pass asks again.
            // F1 (2026-11-19): when the failure IS the 429, park for what it
            // says - this feed is a Home leg, and clamped to ten minutes it was
            // the leg that kept polling through the spent daily quota.
            parkAfterReadFailure(e)
            return cachedContinueWatching
                .orEmpty()
        }
    }

    /**
     * The completed-shows tallies the CW feed's completed leg gates on, cached
     * (F2, spec 2026-11-30).
     *
     * The walk is the largest variable cost inside a cold feed fetch - 1-10
     * paged reads, one per page until an empty one - and it asked the same
     * question every three minutes. Its answer only moves when a show is
     * finished, which is a write this app performs and which drops this cache
     * ([invalidateWatchedSnapshots]); a new season airing is deliberately NOT an
     * invalidation, because the tallies carry `airedTotal` and the candidate
     * rule reads the fresh half from the shared all-shows blob.
     *
     * A failed walk throws to [getContinueWatching]'s own catch, exactly as the
     * inline walk did: nothing is published and the rail answers its cache.
     *
     * The walk itself is unchanged in shape: pages until an empty one or
     * the daily budget, whichever comes first, with the pages merged into ONE
     * list so a warm read is a single lookup.
     */
    private suspend fun completedShowTallies(
        accessToken: String,
        ownerAtStart: String,
        fetchedEpoch: Long
    ): List<SimklWatchingShowItem> {

        val now =
            System.currentTimeMillis()

        val memory =
            cachedCompletedShowTallies

        if (
            memory != null &&
            // 2026-12-04: the account, not the profile - a switch to another
            // profile on the SAME account must not re-walk ten pages of the
            // completed library. See [cachedContinueWatchingToken].
            cachedCompletedShowTalliesToken == accessToken &&
            // 2026-12-06: a watched write shortens this answer's life, it does
            // not end it - see [CompletedTalliesFreshnessRules].
            CompletedTalliesFreshnessRules.mayServeCached(
                staleSinceMs = completedTalliesStaleSinceMs,
                fetchedAtMs = cachedCompletedShowTalliesFetchedAt,
                nowMs = now,
                ttlMs = COMPLETED_TALLIES_TTL_MS
            )
        ) {
            return memory
        }

        // Disk fallback, so the first feed build after a restart does not pay
        // the whole walk again. Its own mint time is what ages it (the same
        // rule the all-shows blob follows).
        if (
            memory == null
        ) {
            val diskCached =
                readSimklJsonFromDisk(
                    diskKey(COMPLETED_TALLIES_DISK_KEY_BASE)
                )

            if (
                diskCached != null &&
                CompletedTalliesFreshnessRules.mayServeCached(
                    staleSinceMs = completedTalliesStaleSinceMs,
                    fetchedAtMs = diskCached.updatedAt,
                    nowMs = now,
                    ttlMs = COMPLETED_TALLIES_DISK_TTL_MS
                )
            ) {
                val payload =
                    SimklCacheKeys.decodeTokenBlob(accessToken, diskCached.json)
                val parsed =
                    payload?.let { raw ->
                        runCatching {
                            completedTalliesJsonAdapter.fromJson(raw)
                        }.getOrNull()
                    }

                if (
                    parsed != null &&
                    mayPublishCompletedTallies(
                        ownerAtStart = ownerAtStart,
                        fetchedEpoch = fetchedEpoch
                    )
                ) {
                    cachedCompletedShowTallies =
                        parsed

                    cachedCompletedShowTalliesFetchedAt =
                        diskCached.updatedAt

                    cachedCompletedShowTalliesOwner =
                        ownerAtStart

                    cachedCompletedShowTalliesToken =
                        accessToken

                    return parsed
                }
            }
        }

        // F2 (spec 2026-12-01): the tallies walk is the first CW read to go
        // (85% of the read budget). The feed still runs as playback + watching,
        // and this answers the memory/disk tallies above - or empty, which the
        // existing candidate rule treats exactly as it does a failed walk.
        if (!SimklDailyBudget.allows(SimklBudgetLeg.CW_TALLIES)) {
            // Token-guarded for the same reason the feed's refusal is: the
            // tallies survive a switch now, so this answer must check the
            // account it is answering for.
            return cachedCompletedShowTallies
                ?.takeIf { cachedCompletedShowTalliesToken == accessToken }
                .orEmpty()
        }

        // Batch F3: walk the completed list to its end (no fixed page cap). The
        // walk stays budget-aware: once the daily budget refuses another page
        // it stops and reports the partial answer as partial (never cached or
        // treated as the complete library).
        var stoppedPartial = false
        var pagesWalked = 0
        val walked =
            buildList {
                var page = 1
                while (true) {
                    if (page > 1 && !SimklDailyBudget.allows(SimklBudgetLeg.CW_TALLIES)) {
                        stoppedPartial = true
                        break
                    }
                    SimklLegMeter.record(
                        SimklLegMeter.CW_PAGES
                    )
                    val paged =
                        getCompletedShows(
                            accessToken,
                            page
                        ).shows
                    if (
                        paged.isEmpty()
                    ) {
                        break
                    }
                    addAll(paged)
                    pagesWalked += 1
                    page++
                }
            }
        if (stoppedPartial) {
            Log.i(
                "SIMKL_REPO",
                "completed walk partial: complete=false pages=$pagesWalked " +
                    "shows=${walked.size} budget=exhausted"
            )
            // A partial walk is paintable, but it is not the library: leave the
            // previous cache/freshness intact so the next allowed pass retries
            // and nothing mistakes the partial set for complete.
            return walked
        }
        Log.i(
            "SIMKL_REPO",
            "completed walk complete: complete=true pages=$pagesWalked shows=${walked.size}"
        )

        // Publishing is owner- and generation-guarded like the feed's own: a
        // tallies walk that straddled a profile switch or a feed invalidation
        // returns its answer to the (already stale) caller without caching it.
        if (
            !mayPublishCompletedTallies(
                ownerAtStart = ownerAtStart,
                fetchedEpoch = fetchedEpoch
            )
        ) {
            return walked
        }

        cachedCompletedShowTallies =
            walked

        // The walk answered, so the write that demoted it has been accounted
        // for: the next write has to mark it again.
        completedTalliesStaleSinceMs = 0L

        cachedCompletedShowTalliesFetchedAt =
            System.currentTimeMillis()

        cachedCompletedShowTalliesOwner =
            ownerAtStart

        cachedCompletedShowTalliesToken =
            accessToken

        persistProfileBlobIfCurrent(
            key = diskKey(COMPLETED_TALLIES_DISK_KEY_BASE),
            payloadJson = completedTalliesJsonAdapter.toJson(walked),
            accessToken = accessToken,
            ownerAtStart = ownerAtStart,
            fetchedEpoch = fetchedEpoch
        )

        return walked
    }

    private fun mayPublishCompletedTallies(
        ownerAtStart: String,
        fetchedEpoch: Long
    ): Boolean =
        SimklCacheKeys.mayPublishContinueWatchingFetch(
            fetchedOwner = ownerAtStart,
            currentOwner = activeOwner(),
            fetchedEpoch = fetchedEpoch,
            currentEpoch = continueWatchingEpoch
        )

    data class WatchedActivityRefreshResult(
        val attempted: Boolean,
        val changed: Boolean,
        val latestActivity: String? =
            null,

        val errorMessage: String? =
            null
    )

    suspend fun refreshWatchedActivity():
        WatchedActivityRefreshResult {

        if (
            !isConfigured()
        ) {
            return WatchedActivityRefreshResult(
                attempted =
                    false,

                changed =
                    false,

                errorMessage =
                    "Simkl is not configured"
            )
        }

        if (
            !hasToken()
        ) {
            return WatchedActivityRefreshResult(
                attempted =
                    false,

                changed =
                    false,

                errorMessage =
                    "Simkl is not authenticated"
            )
        }

        /*
         * F2 (2026-11-19), the third activities reader: this one is called from
         * [com.kennyb1201.kbstream.work.SimklSyncWorker]'s periodic tick, so on a
         * spent daily quota it spent a request per tick AND answered
         * `attempted = true, success = false` - which WorkPolicies maps to
         * Retry, so the worker kept backing off into the same 429.
         *
         * `attempted = false` is this class's existing answer for "nothing to do
         * this round" (no account, nothing to refresh), and WorkPolicies treats
         * it as Done. That is the honest shape for a park too: the round is
         * finished, the account said when to ask again, and retrying would ask
         * early. The alternative - a third Outcome meaning "deferred" - buys the
         * same result for more machinery in the worker's policy.
         */
        if (readsAreParked()) {
            return WatchedActivityRefreshResult(
                attempted =
                    false,

                changed =
                    false
            )
        }

        return try {

            val activities =
                activitiesShared()

            val latestActivity =
                activities.all
                    ?.trim()
                    .orEmpty()

            val savedActivity =
                getSavedWatchedActivityAll()
                    ?.trim()
                    .orEmpty()

            if (
                latestActivity.isBlank()
            ) {
                return WatchedActivityRefreshResult(
                    attempted =
                        true,

                    changed =
                        false,

                    latestActivity =
                        null
                )
            }

            val changed =
                latestActivity !=
                    savedActivity

            WatchedActivityRefreshResult(
                attempted =
                    true,

                changed =
                    changed,

                latestActivity =
                    latestActivity
            )

        } catch (e: Exception) {

            // F2: the first 429 from this leg records the park like the other
            // two pollers do - which is what makes the gate above hold on the
            // ticks that follow, instead of depending on another leg to have
            // parked first.
            parkAfterActivitiesFailure(e)

            WatchedActivityRefreshResult(
                attempted =
                    true,

                changed =
                    false,

                errorMessage =
                    e.message
            )
        }
    }

    private fun scoreContinueWatchingItem(
        item: SimklContinueWatchingItem
    ): Int {

        var score =
            0

        if (
            item.source ==
                "playback"
        ) {
            score += 500
        }

        if (
            item.mediaType ==
                "movie" &&
            item.source ==
                "playback"
        ) {
            score += 50
        }

        if (
            item.source ==
                "watching" &&
            item.mediaType ==
                "series"
        ) {
            if (
                item.season != null &&
                item.episode != null
            ) {
                score += 350
            } else if (
                item.season != null
            ) {
                score += 300
            } else {
                score += 150
            }
        }

        val text =
            item.upNextText
                .orEmpty()
                .lowercase()

        if (
            text.contains(
                "resume"
            )
        ) {
            score += 100
        }

        return score
    }

    private fun buildPlaybackUpNextText(
        episode: SimklPlaybackEpisode?
    ): String {

        if (
            episode == null
        ) {
            return "Resume show"
        }

        val code =
            buildEpisodeCode(
                season =
                    episode.season,

                episode =
                    namedEpisodeNumber(
                        episode.episode
                    )
            )

        return buildString {

            append(
                "Up next"
            )

            if (
                code != null
            ) {
                append(
                    ": "
                )

                append(
                    code
                )
            }

            episode.title
                ?.takeIf {
                    it.isNotBlank()
                }
                ?.let { title ->
                    append(
                        " • "
                    )

                    append(
                        title
                    )
                }
        }
    }

    /**
     * Why the CW rule refused a show, in the words the skip line prints.
     *
     * Derived from the ITEM's fields at the log site rather than by calling
     * [isContinueWatchingCandidate] again: the rule stays exactly as it is, and
     * the token names the branch a reader of a diagnostics paste would otherwise
     * have to re-run the rule in their head to find. The branches mirror it one
     * for one - dropped first, then never started, then the tally that says
     * caught up, else the finished status that left no next episode.
     */
    private fun cwSkipReason(
        item: SimklWatchingShowItem,
        watched: Int,
        aired: Int
    ): String =
        when {
            item.status?.trim()?.lowercase() == "dropped" ->
                "dropped"

            watched == 0 && item.lastWatched.isNullOrBlank() ->
                "not-started"

            aired > 0 && watched >= aired ->
                "caught-up"

            else ->
                "finished"
        }

    /**
     * One tracker show as a Continue Watching card, or null when it is not a
     * candidate or cannot be identified.
     *
     * Shared by the watching leg and the completed leg so both produce cards
     * that score and badge identically: the inclusion rule, the merged id
     * ("show-<simklId>"), the next-episode target and the "Up next" text are
     * all decided here, once.
     *
     * @param playbackIds ids already claimed by a paused playback session.
     * @param alreadyEmittedIds ids an earlier leg already produced. A show has
     *   one list status, but a returning show can briefly appear on both the
     *   watching and completed feeds while Simkl moves it, so the dedupe is
     *   not theoretical.
     * @param allowLastWatchedFallback the watching feed carries `last_watched`,
     *   so a show with no queued next episode can still point at the episode
     *   after the last one watched. The completed feed does not, so that leg
     *   passes false and relies on `next_to_watch` alone.
     */
    private fun continueWatchingFromTrackerItem(
        item: SimklWatchingShowItem,
        playbackIds: Set<String>,
        alreadyEmittedIds: Set<String>,
        allowLastWatchedFallback: Boolean
    ): SimklContinueWatchingItem? {

        // One shared rule: dropped shows never appear, a show the user still
        // has aired episodes to watch does - even when Simkl's list status
        // still says "completed" (whole-show mark, then a season unmarked),
        // and a caught-up show does not.
        val candidate =
            isContinueWatchingCandidate(
                item
            )

        // A caught-up show leaves this rail BY DESIGN (there is nothing to
        // resume), so the reason is worth logging: the usual one is a
        // perfectly healthy show whose card now comes from the Upcoming rail
        // instead. See UPCOMING_DIAGNOSTICS. Runs for both legs.
        //
        // Both verdicts are lines, not just the skip: a paste with only skips
        // cannot tell "every show was kept" from "the leg never ran", which is
        // the fork the Nov 8 report needed answered. The same string goes to the
        // log and to [UpcomingDiagTrace] - the release APK has no logcat and a TV
        // cannot read one, so the ring is what makes the verdict travel.
        if (UPCOMING_DIAGNOSTICS) {

            val total =
                item.totalEpisodesCount ?: 0

            val notAired =
                item.notAiredEpisodesCount ?: 0

            val watched =
                item.watchedEpisodesCount ?: 0

            val aired =
                if (total > 0) total - notAired else 0

            val cwLine =
                if (candidate) {
                    "cw kept title='${item.show?.title}' " +
                        "status=${item.status} " +
                        "watched=$watched " +
                        "aired=$aired " +
                        "nextToWatch=${item.nextToWatch}"
                } else {
                    "cw skip title='${item.show?.title}' " +
                        "status=${item.status} " +
                        "watched=$watched " +
                        "aired=$aired " +
                        "nextToWatch=${item.nextToWatch} " +
                        "reason=${cwSkipReason(item, watched, aired)}"
                }

            Log.d("UPCOMING_DIAG", cwLine)
            UpcomingDiagTrace.note(cwLine)
        }

        if (
            !candidate
        ) {
            return null
        }

        val show =
            item.show
                ?: return null

        val simklId =
            show.ids
                ?.simkl
                ?.toString()
                ?: return null

        val mergedId =
            "show-$simklId"

        if (
            mergedId in playbackIds ||
            mergedId in alreadyEmittedIds
        ) {
            return null
        }

        val imdbId =
            show.ids
                ?.imdb
                ?.takeIf {
                    it.isNotBlank()
                }

        val lastWatched =
            if (allowLastWatchedFallback) {
                item.lastWatched
            } else {
                null
            }

        val parsedNext =
            parseNextTarget(
                item.nextToWatch
            )
                ?: parseNextTarget(
                    lastWatched
                )

        val nextSeason =
            parsedNext?.first

        val nextEpisode =
            namedEpisodeNumber(
                parsedNext?.second
            )

        return SimklContinueWatchingItem(
            id =
                mergedId,

            imdbId =
                imdbId,

            tmdbId =
                show.ids
                    ?.tmdb,

            simklId =
                show.ids
                    ?.simkl,

            title =
                show.title
                    ?: "Untitled show",

            year =
                show.year,

            posterUrl =
                normalizePosterUrl(
                    show.poster
                ),

            lastWatchedAt =
                item.lastWatchedAt
                    ?: item.addedToWatchlistAt,

            progress =
                null,

            upNextText =
                buildWatchingUpNextText(
                    nextToWatch =
                        item.nextToWatch,

                    lastWatched =
                        lastWatched,

                    status =
                        item.status
                ),

            mediaType =
                "series",

            source =
                "watching",

            season =
                nextSeason,

            episode =
                nextEpisode,

            watchedEpisodes =
                item.watchedEpisodesCount,

            totalEpisodes =
                item.totalEpisodesCount,

            notAiredEpisodes =
                item.notAiredEpisodesCount
        )
    }

    private fun buildWatchingUpNextText(
        nextToWatch: String?,
        lastWatched: String?,
        status: String?
    ): String {

        val next =
            nextToWatch
                ?.trim()
                .orEmpty()

        if (
            next.isNotBlank()
        ) {
            return "Up next: $next"
        }

        return "Up next"
    }

    private fun parseNextTarget(
        value: String?
    ): Pair<Int, Int?>? {

        val trimmed =
            value
                ?.trim()
                .orEmpty()

        if (
            trimmed.isBlank()
        ) {
            return null
        }

        val match =
            Regex(
                """s(\d+)\s*(?:e(\d+))?""",
                RegexOption.IGNORE_CASE
            )
                .find(
                    trimmed
                )
                ?: return null

        val season =
            match.groupValues[1]
                .toIntOrNull()
                ?: return null

        // "S2E0" is how the tracker writes "the next one has no number
        // yet"; it is not a target. Dropping it here leaves the season and
        // lets the resolver work the next episode out from TMDB instead.
        val episode =
            namedEpisodeNumber(
                match.groupValues
                    .getOrNull(2)
                    ?.takeIf {
                        it.isNotBlank()
                    }
                    ?.toIntOrNull()
            )

        return season to
            episode
    }

    private fun buildEpisodeCode(
        season: Int?,
        episode: Int?
    ): String? {

        if (
            season == null &&
            episode == null
        ) {
            return null
        }

        return buildString {

            season?.let {
                append(
                    "S$it"
                )
            }

            episode?.let {
                append(
                    "E$it"
                )
            }

        }.ifBlank {
            null
        }
    }

    private fun sortableTimestamp(
        value: String?
    ): String {
        return value
            ?.trim()
            .orEmpty()
    }

    private fun normalizePosterUrl(
        raw: String?
    ): String? {

        if (
            raw.isNullOrBlank()
        ) {
            return null
        }

        if (
            raw.startsWith(
                "http://"
            ) ||
            raw.startsWith(
                "https://"
            )
        ) {
            return raw
        }

        return "https://simkl.in/posters/" +
            "${raw}_m.jpg"
    }

    private fun requireAccessToken(): String {
        return getSavedAccessToken()
            ?.takeIf {
                it.isNotBlank()
            }
            ?: error(
                "Simkl access token is missing"
            )
    }

    // ── AUTH V2: the stored session (spec 2026-11-16, F2/F3) ────────────

    /**
     * The session this profile holds, V1 or V2.
     *
     * One reader for both registrations: a V1 row is the same shape with no
     * refresh token, which is what lets a device sit on a legacy session and keep
     * syncing exactly as it did until the viewer reconnects (F4).
     */
    internal fun session(): SimklSession? {
        val access = prefs?.getString(KEY_ACCESS_TOKEN, null)?.takeIf { it.isNotBlank() }
            ?: return null
        return SimklSession(
            accessToken = access,
            refreshToken = prefs?.getString(KEY_REFRESH_TOKEN, null)?.takeIf { it.isNotBlank() },
            expiresAtEpochMillis = prefs?.getLong(KEY_EXPIRES_AT_MS, 0L) ?: 0L,
            scope = prefs?.getString(KEY_SCOPE, null)?.takeIf { it.isNotBlank() }
        )
    }

    /** A V2 session: signed in against the new registration, on THIS device. */
    fun hasV2Session(): Boolean = session()?.isV2 == true

    /** A legacy session: connected, and the one that offers the reconnect row (F4). */
    fun isLegacySession(): Boolean = session()?.let { !it.isV2 } == true

    /**
     * Whether the stored grant may WRITE to Simkl.
     *
     * True for a session that recorded no scope (V1 never did), false for a V2
     * grant that was approved read-only - a case that should not exist while
     * [SimklAuthV2Rules.SCOPE] is what the flow asks for, and that the screen must
     * name rather than let a mark-watched fail silently.
     */
    fun hasWriteScope(): Boolean = session()?.hasWriteScope ?: true

    /** True only when the grant is usable for writes (read-only grants say so). */
    fun canWrite(): Boolean = hasToken() && !needsReconnect() && hasWriteScope()

    /** Saves a session, and publishes it only when it is a legacy one (F3). */
    internal fun saveSession(session: SimklSession) {
        writeSession(session)
        publishSessionIfLegacy(session)
        context?.let { ctx ->
            runCatching {
                com.kennyb1201.kbstream.work.SimklSyncWorker.syncSchedule(ctx)
            }
        }
    }

    private fun writeSession(session: SimklSession) {
        prefs?.edit()
            ?.remove(SimklAuthV2Rules.PREFS_NEEDS_RECONNECT_KEY)
            ?.putString(KEY_ACCESS_TOKEN, session.accessToken)
            ?.putString(KEY_REFRESH_TOKEN, session.refreshToken.orEmpty())
            ?.putLong(KEY_EXPIRES_AT_MS, session.expiresAtEpochMillis)
            ?.putString(KEY_SCOPE, session.scope.orEmpty())
            // A live session retires a lingering disconnect marker: a token that
            // is present must never be published alongside a tombstone. The
            // link-offer suppression is retired with it: this device now holds
            // its own session, so showing it the offer would be the nag F4
            // forbids - and clearing it here is what makes a later disconnect
            // re-arm the rule honestly.
            ?.putBoolean(SimklAuthRules.SIGNED_OUT_FIELD, false)
            ?.putBoolean(SimklLinkRules.PREFS_OFFER_OFF_FIELD, false)
            ?.apply()
    }

    /**
     * Shares the session with the account - the TOKENS for V1 only (F3).
     *
     * V2's tokens are per device: two devices sharing one refresh token cut each
     * other off, so a V2 pair never enters the sync payload. A legacy session
     * keeps travelling exactly as it did, which is what lets a household stay
     * signed in across devices without a forced sign-out.
     *
     * A V2 session publishes its LINK STATE instead (see [publishLinkState]):
     * the account's name and a marker, no token material at all.
     */
    private fun publishSessionIfLegacy(session: SimklSession) {
        // F1: a V2 session publishes its LINK STATE instead of itself - the
        // tokens stay here, the name travels.
        if (session.isV2) {
            publishLinkState()
            return
        }
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let { appContext ->
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                appContext,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_SIMKL_AUTH,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildSimklAuth(appContext)
            )
        }
    }

    /**
     * The refresh half of F2, called from inside an interceptor on a 401.
     *
     * Single-flight by [refreshLock], and idempotent by the token it is handed: a
     * second caller that queued behind a refresh finds a DIFFERENT access token to
     * the one its request was sent with and uses that instead of refreshing again
     * (one live pair per grant - a second refresh would invalidate the first).
     *
     * Null means "cannot be refreshed": no refresh token (a V1 session) or a
     * refused one. The caller surfaces the original 401, which is the
     * re-authorise prompt, and never loops.
     */
    internal fun refreshBlocking(failedAccessToken: String?): String? = synchronized(refreshLock) {
        val current = session() ?: return null
        if (!failedAccessToken.isNullOrBlank() && current.accessToken != failedAccessToken) {
            // Somebody else already refreshed; the new token is the answer.
            return current.accessToken
        }
        val refresh = current.refreshToken?.takeIf { it.isNotBlank() } ?: return null
        val id = SimklAuthV2Rules.clientIdFor(
            path = "oauth2/token",
            legacyId = clientId,
            v2Id = clientIdV2,
            isV2Session = current.isV2
        )
        lastRefreshRefused = false
        val granted = executeTokenRequest(
            body = SimklRefreshRequest(refreshToken = refresh, clientId = id)
        ) ?: run {
            if (lastRefreshRefused) {
                // A refused refresh is a dead grant: persist needs-reconnect so
                // the row stops claiming Connected without a manual disconnect.
                prefs?.edit()?.putBoolean(
                    SimklAuthV2Rules.PREFS_NEEDS_RECONNECT_KEY, true
                )?.apply()
            }
            return null
        }
        // F1.2: the refresh travels on its own client (no budget interceptor), so
        // it is counted here - one request per refresh, and auth is never
        // refused.
        SimklDailyBudget.charge(1, SimklBudgetLeg.AUTH)
        val access = granted.accessToken?.takeIf { it.isNotBlank() }
        if (access == null ||
            (granted.tokenType != null && !SimklAuthV2Rules.isBearerTokenType(granted.tokenType))
        ) {
            Log.w(TAG, "Simkl refresh answered without a usable token")
            return null
        }
        val next = SimklSession(
            accessToken = access,
            // Simkl returns the SAME refresh token, slid forward 180 days. A
            // response that omitted it must not drop the one we hold.
            refreshToken = granted.refreshToken?.takeIf { it.isNotBlank() } ?: refresh,
            expiresAtEpochMillis = SimklAuthV2Rules.expiresAtEpochMillis(
                nowMs = System.currentTimeMillis(),
                expiresInSeconds = granted.expiresIn
            ),
            scope = granted.scope ?: current.scope
        )
        writeSession(next)
        Log.i(TAG, "Simkl access token refreshed")
        // A refreshed token is a NEW GRANT that never goes through the connect
        // screen (spec 2026-11-18, taste drain F2): the refresh proxy mints it
        // silently, so without this the ratings leg stayed closed for a grant
        // that no longer exists and its queue waited for a thumb press. Told per
        // tracker, because this is Simkl's own refresh - and NOT from the 401
        // interceptor that calls it: that path is mid-request in the very leg a
        // drain would re-enter.
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let { app ->
            com.kennyb1201.kbstream.data.library.TasteRatingSubmission
                .onTrackerConnected(
                    app,
                    com.kennyb1201.kbstream.data.library.TasteRatingTracker.SIMKL
                )
        }
        next.accessToken
    }

    /**
     * F5: a real revoke, which V1 never had.
     *
     * Revoking either token of a pair revokes both, so one call is enough. Always
     * 200, even for a token that never existed (RFC 7009's anti-probing rule), so
     * the answer is best-effort: the local session is dropped either way and the
     * outcome is reported, never used to keep the viewer signed in.
     */
    internal fun revokeBlocking(token: String): Boolean {
        if (token.isBlank()) return false
        val id = SimklAuthV2Rules.clientIdFor(
            path = "oauth2/revoke",
            legacyId = clientId,
            v2Id = clientIdV2,
            isV2Session = true
        )
        val payload = runCatching {
            moshi.adapter(SimklRevokeRequest::class.java).toJson(SimklRevokeRequest(token = token))
        }.getOrNull() ?: return false
        val request = okhttp3.Request.Builder()
            .url(SimklConfig.BASE_URL + "oauth2/revoke")
            .post(payload.toRequestBodyJson())
            .build()
        return runCatching {
            refreshClient.newCall(request).execute().use { response ->
                response.isSuccessful
            }
        }.getOrDefault(false)
    }

    /** One synchronous call to `oauth2/token`, off the interceptor's own client. */
    @Volatile
    private var lastRefreshRefused: Boolean = false

    private fun executeTokenRequest(body: SimklRefreshRequest): SimklTokenResponse? {
        val payload = runCatching {
            moshi.adapter(SimklRefreshRequest::class.java).toJson(body)
        }.getOrNull() ?: return null
        val request = okhttp3.Request.Builder()
            .url(SimklConfig.BASE_URL + "oauth2/token")
            .post(payload.toRequestBodyJson())
            .build()
        return runCatching {
            refreshClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    if (response.code == 400 || response.code == 401 || response.code == 403) {
                        lastRefreshRefused = true
                    }
                    Log.w(TAG, "Simkl token refresh failed: HTTP ${response.code}")
                    return null
                }
                val text = response.body?.string()?.takeIf { it.isNotBlank() } ?: return null
                moshi.adapter(SimklTokenResponse::class.java).fromJson(text)
            }
        }.getOrNull()
    }

    private fun String.toRequestBodyJson(): okhttp3.RequestBody =
        toRequestBody("application/json; charset=utf-8".toMediaType())

    private fun saveWatchedActivityAll(
        value: String
    ) {
        prefs
            ?.edit()
            ?.putString(
                KEY_LAST_WATCHED_ACTIVITY_ALL,
                value
            )
            ?.apply()
    }

    private fun saveWatchedActivityStamps(stamps: SimklActivityStamps) {
        prefs
            ?.edit()
            ?.putString(KEY_LAST_WATCHED_ACTIVITY_STAMPS, stamps.wire())
            ?.apply()
    }

    private fun bearer(
        token: String
    ): String =
        "Bearer $token"

    companion object {

        @Volatile
        private var INSTANCE:
            SimklRepository? = null

        fun getInstance(
            context: Context
        ): SimklRepository {
            return INSTANCE
                ?: synchronized(this) {
                    INSTANCE
                        ?: SimklRepository(
                            context.applicationContext
                        )
                            .also {
                                INSTANCE = it
                            }
                }
        }

        private const val PREFS_NAME =
            "simkl_auth"

        private const val KEY_ACCESS_TOKEN =
            "access_token"

        /**
         * AUTH V2's half of the session (spec 2026-11-16, F2), beside the access
         * token in the same encrypted, profile-scoped row.
         *
         * Its presence is also what marks the row as a V2 session: V1 never
         * issued a refresh token, so "does this device hold a legacy grant" is
         * answered by these keys, offline, with no extra marker to keep in step.
         */
        private const val KEY_REFRESH_TOKEN =
            SimklAuthV2Rules.PREFS_REFRESH_TOKEN_KEY

        private const val KEY_EXPIRES_AT_MS =
            "expires_at_ms"

        private const val KEY_SCOPE =
            "scope"

        private const val TAG =
            "SIMKL_AUTH"

        /**
         * The account-name cache, spelled once in `SimklAuthV2Rules`: the sync
         * payload reads the same key to publish the V2 link state.
         */
        private const val KEY_ACCOUNT_NAME = SimklAuthV2Rules.PREFS_ACCOUNT_NAME_KEY

        private const val KEY_LAST_WATCHED_ACTIVITY_ALL =
            "last_watched_activity_all"

        /**
         * The per-section stamps that make a delta possible (2026-11-21).
         *
         * Its own key, not a replacement for the one above: a build that rolls
         * back must still find the account-wide stamp it has always written.
         */
        private const val KEY_LAST_WATCHED_ACTIVITY_STAMPS =
            "last_watched_activity_stamps"

        private const val ALL_SHOW_ITEMS_TTL_MS =
            15L * 60L * 1000L

        private const val ALL_SHOW_ITEMS_DISK_TTL_MS =
            12L * 60L * 60L * 1000L

        /*
         * How long the in-memory Continue Watching list may be trusted. It
         * used to be trusted forever (cleared only by a watched write), so a
         * list fetched at the wrong instant - right after an unmark, before
         * Simkl's feed had caught up - stayed for the whole session and the
         * show never came back to the rail until an app restart. The disk
         * copy already had a TTL; this is the memory copy's.
         *
         * 3 min -> 60 min (F1, spec 2026-11-30). Simkl's daily quota is per
         * ACCOUNT and shared across the phone, TCL and Fire Stick, and this TTL
         * was the refetch driver: each Home build re-spent 2-12 reads every
         * three minutes until the quota was gone by mid-morning, after which
         * every device answered from the park and the rail read as empty. An
         * hour is safe because the feed's inputs move slowly: an episode airs
         * (hours), the user watches here (a local write, which invalidates this
         * cache below), or another device marks something (bounded staleness of
         * an hour - the rail already serves a 6 h disk blob on a cold start).
         *
         * SIX HOURS, matched to that blob (2026-12-04). An hour was still 48
         * reads a day from ONE device on ONE account (`playback` + `watching`
         * every hour the app was open), and the allowance is the ACCOUNT's, not
         * the device's: the 20:12 paste shows one account at
         * `spent=180/200 (reads stop 160)` by lunchtime while this process had
         * only counted `scr=14 wri=1` of it - the rest was the account's day
         * across the household's other devices. Three devices sharing 200
         * requests cannot each afford an hourly feed. The rail does not need
         * one either: its inputs are an episode airing (hours) or a watch
         * elsewhere, and the cold start already serves a blob this old. A
         * manual refresh still forces, and a local write still clears it.
         *
         * The disk TTL stays 6 h, [getContinueWatching]'s forceRefresh still
         * bypasses this TTL, the disk answer and the park answer, and the write
         * path still clears the cache - the raise is this number alone.
         *
         * Per device, deliberately: there is no cross-device coordinator. Each
         * device enforces only its own TTLs and parks - but it no longer treats
         * a 3x from three devices as the price of doing business, because that
         * 3x is exactly what spends the account's day (see above). The TTL is
         * the whole of the coordination: a long enough window makes the
         * uncoordinated case affordable.
         */
        private const val CONTINUE_WATCHING_TTL_MS =
            6L * 60L * 60L * 1000L

        /*
         * How long the READ legs hold off after Simkl refuses or fails (m23) now
         * lives in [SimklReadPark], because the answer depends on the 429's class
         * and that arithmetic is worth pinning by test rather than by reading
         * this file. Its bounds: a minute without a usable header, a five-second
         * floor, a ten-minute ceiling for BURST only, half a minute for a plain
         * failure.
         *
         * The keys below are where the park's deadline and its waiting deletes
         * survive (F3, 2026-11-19): app-private prefs, not the auth store. The
         * deadline key carries the ACCOUNT (2026-12-03) - see [readParkKey].
         */
        private const val READ_PARK_PREFS = "kbstream_simkl_read_park"
        private const val KEY_READ_PARK_UNTIL_MS = "read_park_until_ms"

        /**
         * One park key, qualified by the account it belongs to (2026-12-03).
         *
         * [SimklDailyBudget.accountHash] rather than anything secret: the same
         * non-reversible tag the budget publishes to the profiles blob, so one
         * account's 429 parks that account and no other. An install that parked
         * before this shipped has only the unqualified key, which is simply not
         * read - adopting it would re-run the very bug this fixes.
         */
        private fun readParkKey(
            base: String,
            account: String = SimklDailyBudget.activeAccountTag()
        ): String = "${base}_$account"

        /**
         * The class the read park was set by (spec 2026-12-01, F2.1), beside
         * the deadline in the same file. `USER_DAILY` / `APP_DAILY` / `BURST`.
         */
        private const val KEY_READ_PARK_LIMIT = "read_park_limit"

        /**
         * The PERSISTED read park, for COPY DIAGNOSTICS (F1.3).
         *
         * Reads the prefs file directly rather than a repository instance: this
         * is the value `restoreReadParkOnce` trusts, so a paste taken in any
         * process agrees with what the next process will restore, and no repo
         * has to be built to print a line.
         */
        internal fun readParkStatus(context: Context): Pair<Long, String?> {
            val prefs = Prefs.file(context.applicationContext, READ_PARK_PREFS)
            return prefs.getLong(readParkKey(KEY_READ_PARK_UNTIL_MS), 0L) to
                prefs.getString(readParkKey(KEY_READ_PARK_LIMIT), null)
                    ?.takeIf { it.isNotBlank() }
        }

        /**
         * Why the last shared all-shows read failed, or null for one that
         * answered (2026-12-03).
         *
         * The field report behind it: `library=16` in a paste whose markers had
         * gone, and no line anywhere saying whether the sixteen attempts ended
         * in a timeout, an HTTP error or a parse failure. The read parks after
         * each failure, so the attempts are hours apart and a logcat from the
         * moment is not something a report can carry - this is the reason a
         * paste CAN carry. Never a token, an id or an email: a class name, a
         * message prefix and a status code.
         */
        @Volatile
        private var libraryReadError: String? = null

        internal fun noteLibraryReadError(reason: String?) {
            libraryReadError = reason
        }

        internal fun libraryReadErrorOrNull(): String? = libraryReadError

        /**
         * How long the library read may sit silent on the socket.
         *
         * Three times the base client's 30 s, because this is the one response
         * Simkl assembles from the whole account before it sends a byte.
         */
        internal const val LIBRARY_READ_TIMEOUT_SECONDS = 90L
        /**
         * How long one `sync/activities` answer serves every leg (2026-12-03).
         *
         * Short by design: the answer decides whether a section is re-read, and
         * every consumer compares it against a stamp it saved itself, so a stale
         * answer can only delay a refresh inside this window - never hide a
         * change. Long enough to collapse the four legs of one Home build and its
         * marker refresh into a single request.
         */
        private const val ACTIVITIES_SHARE_TTL_MS = 10L * 60L * 1_000L

        private const val KEY_PENDING_PLAYBACK_DELETES = "pending_playback_deletes"

        /** Cap on [pendingPlaybackDeletes]: see the field for why it is bounded. */
        private const val MAX_PENDING_PLAYBACK_DELETES = 32

        private const val CONTINUE_WATCHING_DISK_TTL_MS =
            6L * 60L * 60L * 1000L

        /*
         * How long the completed-shows TALLIES may be trusted (F2, spec
         * 2026-11-30). The walk is the largest variable cost inside a CW fetch
         * (1-10 paged reads) and its answer barely moves: a show enters the
         * completed list only when it is finished, and that is a write this app
         * performs - [invalidateWatchedSnapshots] drops this cache with the
         * feed. What the candidate rule asks of it ("does this finished show
         * have aired episodes left") reads `airedTotal` from these tallies plus
         * the shared all-shows blob, so a stale tally can be a season behind for
         * at most this window - the same staleness the 12 h all-shows disk blob
         * already accepts.
         *
         * 12 h in memory, 24 h on disk: the walk should run about twice a day
         * per device instead of on every cold CW fetch.
         */
        private const val COMPLETED_TALLIES_TTL_MS =
            12L * 60L * 60L * 1000L

        private const val COMPLETED_TALLIES_DISK_TTL_MS =
            24L * 60L * 60L * 1000L

        // Disk-cache keys are PROFILE-SCOPED at use time (see diskKey()):
        // the underlying tmdb_json_cache table is a shared DB, and these
        // blobs are per-Simkl-account data. Global keys let profile B read
        // profile A's cached continue-watching/completed lists for hours —
        // the "Simkl account follows me between profiles" leak.
        private const val ALL_SHOW_ITEMS_DISK_KEY_BASE =
            "simkl:all_show_items"

        private const val CONTINUE_WATCHING_DISK_KEY_BASE =
            "simkl:continue_watching"

        /**
         * The tallies' disk blob. Profile-scoped ([diskKey]), like the feed's:
         * both are per-Simkl-account data in a shared cache table.
         */
        private const val COMPLETED_TALLIES_DISK_KEY_BASE =
            "simkl:completed_tallies"

        /** The plan-to-watch snapshot's disk blob (F4.3); account-scoped at use. */
        private const val WATCHLIST_DISK_KEY_BASE =
            "simkl:watchlist"

        private const val COMPLETED_MOVIES_TTL_MS =
            15L * 60L * 1000L

        private const val COMPLETED_MOVIES_DISK_TTL_MS =
            12L * 60L * 60L * 1000L

        private const val COMPLETED_MOVIES_DISK_KEY_BASE =
            "simkl:completed_movies"

        /** The connect page's last totals (F6). Account-scoped at use. */
        private const val WATCHED_COUNTS_DISK_KEY_BASE =
            "simkl:watched_counts"

        /**
         * How long a stored total may answer. A month: the figure is a library
         * total that moves by one per watch, and every successful counts read
         * rewrites it, so the only thing expiry protects against is a total
         * from long before the account went quiet - not against a slightly
         * old one, which is still the truth about a library of hundreds.
         */
        private const val WATCHED_COUNTS_DISK_TTL_MS =
            30L * 24L * 60L * 60L * 1000L

        /**
         * Resolves a disk-cache key against the ACTIVE profile so each
         * profile's cached Simkl blobs never collide in the shared cache
         * table. With no active profile (legacy startup) it returns the
         * bare key, matching the pre-profiles layout.
         */
        private fun diskKey(base: String): String {
            val pid = com.kennyb1201.kbstream.data.sync.ProfileStorage
                .effectiveProfileId(com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext)
                ?: return base
            return "$pid/$base"
        }

        // Companion-level and read/written from arbitrary coroutines
        // without a mutex: @Volatile guarantees visibility and atomic
        // publication of the immutable list reference.
        @Volatile
        private var cachedContinueWatching:
            List<SimklContinueWatchingItem>? =
            null

        // When [cachedContinueWatching] was last built, so it can age out
        // (see CONTINUE_WATCHING_TTL_MS).
        @Volatile
        private var cachedContinueWatchingFetchedAt: Long =
            0L

        /**
         * The Simkl ACCOUNT [cachedContinueWatching] was fetched for.
         *
         * The feed's contents belong to an account, not to a local profile: the
         * 2026-12-04 paste has three profiles with Simkl linked
         * (`marker*profile/1..3: simkl=true`), and the cache used to be keyed by
         * PROFILE - so every switch threw the feed away and re-fetched playback +
         * watching-shows (and, for the tallies below, re-walked up to ten pages of
         * the completed library) for data no profile switch can change. At a 1 h
         * TTL, three profiles ping-ponged the rail into `spent=180/200 (reads stop
         * 160)` by 12:39, which is what left the CW counts dark.
         *
         * The TOKEN, not the profile id, is the account's identity, and it is a
         * strictly stronger key than the profile stamp this replaced: two
         * profiles on one account now share one fetch, while two profiles on
         * DIFFERENT accounts still cannot see each other's rows - the id said
         * "different profile", the token says "different account", and only the
         * second is a reason to miss.
         */
        @Volatile
        private var cachedContinueWatchingToken: String =
            ""

        /**
         * The merged completed-shows tallies behind the CW feed's completed leg
         * (F2, spec 2026-11-30), in the shape [getCompletedShows] returns one
         * page at a time: the walked pages stored as ONE list, so a warm read is
         * a single lookup.
         *
         * Companion-level like the feed it serves (one process-wide snapshot per
         * profile), and owner-stamped for the same reason: a fetch that began
         * under the profile the user just left must not publish its tallies as
         * the new profile's.
         */
        @Volatile
        private var cachedCompletedShowTallies:
            List<SimklWatchingShowItem>? =
            null

        @Volatile
        private var cachedCompletedShowTalliesFetchedAt: Long =
            0L

        /**
         * When a watched write marked [cachedCompletedShowTallies] stale, or 0.
         *
         * The answer keeps answering for [CompletedTalliesFreshnessRules]
         * WRITE_GRACE_MS after a write (2026-12-06): the walk is the whole
         * completed library, 1-10 paged reads, and it used to be re-walked for
         * every episode a binge marked - on a list only a FINISHED show moves.
         * In-process only by design: the disk copy is still deleted on a write,
         * so a restart cannot come back with tallies older than the write.
         */
        @Volatile
        private var completedTalliesStaleSinceMs: Long =
            0L

        @Volatile
        private var cachedCompletedShowTalliesOwner: String =
            ""

        /**
         * The Simkl account the tallies belong to - see
         * [cachedContinueWatchingToken] for why the key is the token and not the
         * profile id. The tallies are the expensive half of a switch: up to ten
         * pages of the completed library per profile.
         */
        @Volatile
        private var cachedCompletedShowTalliesToken: String =
            ""

        /**
         * Bumped by every invalidation of [cachedContinueWatching].
         *
         * A fetch captures this before it starts and refuses to Publish if it
         * has moved, so a read that was already in flight when a completion
         * invalidated the feed cannot re-stamp the pre-completion list with a
         * fresh timestamp and serve it for the whole TTL (see
         * [SimklCacheKeys.mayPublishContinueWatchingFetch]).
         */
        @Volatile
        private var continueWatchingEpoch: Long =
            0L

        /** Invalidate the feed's memory copy, disk blob and in-flight fetches. */
        private val continueWatchingBlobMutex = Mutex()

        private fun bumpContinueWatchingEpoch() {
            continueWatchingEpoch += 1
        }

        /**
         * Profile-switch isolation: drops every in-memory watched-state
         * snapshot. Simkl auth is per-profile (scoped simkl_auth prefs), so
         * after a switch these caches can belong to a DIFFERENT Simkl
         * account - the CW feed AND the completed-shows / completed-movies
         * sets must all go. Companion-level so ProfileManager can call it
         * without an instance; the instance-level caches are reached through
         * the singleton [INSTANCE].
         */
        fun clearTransientCaches() {
            // 2026-12-04: the feed and the tallies are NO LONGER dropped here.
            //
            // They used to be, and that was the volume bug behind
            // `spent=180/200 (reads stop 160)` on a three-Simkl-profile home:
            // every switch emptied them, the disk blob is keyed by profile, so
            // the next read paid playback + watching AND re-walked up to ten
            // pages of the completed library - for data that belongs to the
            // ACCOUNT and cannot have changed because a local profile changed.
            //
            // Isolation is unchanged in strength and stronger in kind: both
            // caches now carry the token that minted them
            // ([cachedContinueWatchingToken], [cachedCompletedShowTalliesToken]),
            // and every read path compares it, so another account's rows are
            // refused exactly as the profile stamp used to refuse them - while
            // another profile on the SAME account reuses one fetch instead of
            // paying for it again. This comment used to say the owner stamp
            // "would refuse to serve them anyway"; with the account as the key,
            // that is now true, and dropping them was the only thing forcing
            // the refetch.
            //
            // The epoch still bumps: a fetch that straddled the switch must not
            // publish over what the incoming profile is about to read.
            bumpContinueWatchingEpoch()
            INSTANCE?.let { instance ->
                instance.clearWatchedCachesForProfileSwitch()
            }
        }
    }
}
