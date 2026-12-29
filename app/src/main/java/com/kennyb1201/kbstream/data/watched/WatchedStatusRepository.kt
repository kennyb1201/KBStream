package com.kennyb1201.kbstream.data.watched

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.cache.WatchedStatusEntity
import com.kennyb1201.kbstream.data.cache.WatchedStatusDao
import com.kennyb1201.kbstream.data.history.WatchHistoryDao
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.trakt.TraktIdKeys
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.simkl.SimklSectionChanges
import com.kennyb1201.kbstream.data.trackers.PendingTrackerMark
import com.kennyb1201.kbstream.data.trackers.PendingTrackerMarksDrain
import com.kennyb1201.kbstream.data.trackers.PendingTrackerMarksStore
import com.kennyb1201.kbstream.data.trackers.PendingTrackerRemove
import com.kennyb1201.kbstream.data.trackers.PendingTrackerRemoveRules
import com.kennyb1201.kbstream.data.trackers.PendingTrackerRemovesDrain
import com.kennyb1201.kbstream.data.trackers.PendingTrackerRemovesStore
import com.kennyb1201.kbstream.data.trackers.TrackerClearLegResult
import com.kennyb1201.kbstream.data.trackers.TrackerMarkLeg
import com.kennyb1201.kbstream.data.trackers.TrackerRemoveLeg
import com.kennyb1201.kbstream.data.trackers.TrackerRemoveOutcome
import com.kennyb1201.kbstream.data.trackers.TrackerRemoveResult
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tv.TvLauncherPublisher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

class WatchedStatusRepository(
    private val context: Context
) {

    private val simklRepository =
        SimklRepository.getInstance(context)

    // Resolved per access (see WatchHistoryRepository for the full story):
    // the scoped Room instance is bound to the ACTIVE profile's DB file, so
    // captured DAOs kept serving the previous profile after a switch or a
    // first-profile creation closed the scoped instance.
    private val historyDao: WatchHistoryDao
        get() = WatchHistoryDatabase
            .getInstanceScoped(context)
            .watchHistoryDao()

    private val watchedStatusDao: WatchedStatusDao
        get() = WatchHistoryDatabase
            .getInstanceScoped(context)
            .watchedStatusDao()

    private val repositoryScope =
        CoroutineScope(
            Dispatchers.Default +
                SupervisorJob()
        )

    private val cache =
        mutableMapOf<
            String,
            Pair<Long, WatchedCacheEntry>
            >()

    /**
     * In-memory watched state per cache key, paired with the resolve time.
     * [isPartiallyWatched] marks shows started-but-not-finished (the eye
     * badge); it only ever resolves for "series" keys.
     */
    private data class WatchedCacheEntry(
        val isWatched: Boolean,
        val isPartiallyWatched: Boolean
    )

    private val cacheMutex =
        Mutex()

    /**
     * Serialises the watched-override set's read-modify-write. Two marks
     * landing together each read the set and the second write would drop the
     * first; the pref set is shared state, so every add/remove goes through
     * this lock.
     */
    private val overridesMutex =
        Mutex()

    /*
     * Persistent local "Mark as Watched" overrides, stored as a
     * SharedPreferences string set of watched keys ("movie::tt123456").
     * These win over the remote-derived SIMKL state so a title the user
     * manually marked stays marked even after remote refreshes, and they
     * survive app restarts without a database migration.
     */
    private val overridesPrefs
        get() = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
            ?.let { appContext ->
                Prefs.file(appContext, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(appContext, "kbstream_watched_overrides"))
            }
                // Never the unscoped name: AppContextHolder is null in the
                // window before Application.onCreate, and falling back to the
                // global file there put manual "Mark as Watched" overrides in
                // a store no profile reads afterwards (silently lost) AND
                // shared across profiles during the window. Resolving through
                // the repository's own context keeps the write on the active
                // profile's file, which is the same one the primary path uses.
                ?: Prefs.file(context, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(context, "kbstream_watched_overrides"))

    /*
     * Only one preload may refresh SIMKL sets at a time. This avoids:
     * - duplicate full-library SIMKL fetches
     * - stale completion overwriting newer marker state
     * - simultaneous Room writes for the same poster set
     */
    private val preloadMutex =
        Mutex()

    private var completedMovieKeys:
        Set<String> =
        emptySet()

    private var completedShowImdbIds:
        Set<String> =
        emptySet()

    /*
     * Shows the user has STARTED on Simkl but not finished (watched episode
     * count > 0, not fully watched). Resolved from the same cached all-shows
     * response as the completed set, so it costs no extra network call.
     */
    private var partialShowImdbIds:
        Set<String> =
        emptySet()

    /*
     * TMDB forms of the two Simkl show sets above ("tmdb:<n>"), read from
     * the same cached all-shows response. Plenty of rails carry TMDB ids
     * rather than IMDb ones — every TMDB-discover rail, and therefore all of
     * the hardcoded kids rails — and an imdb-only set can never match them,
     * which is why those posters stayed bare even though Simkl knew the
     * show. Both forms are checked, so neither rail style misses a badge.
     */
    private var completedShowTmdbKeys:
        Set<String> =
        emptySet()

    private var partialShowTmdbKeys:
        Set<String> =
        emptySet()

    private var simklSetsFetchedAt =
        0L

    /*
     * MDBList watch-history snapshot (GET /sync/watched), fetched alongside
     * the Simkl sets so a title watched through another client (or marked
     * on MDBList directly) shows the same watched badge here. Movies are
     * completed; show entries only prove progress; episode entries carry
     * the real per-episode watch state ("tt123:1:2" / "tmdb:456:1:2").
     */
    private var mdbListMovieKeys:
        Set<String> =
        emptySet()

    private var mdbListEpisodeKeys:
        Set<String> =
        emptySet()

    private var mdbListStartedShowKeys:
        Set<String> =
        emptySet()

    private var mdbListFetchedAt = 0L

    /*
     * Trakt's watched snapshot (GET /sync/watched), read alongside the other
     * two so a title watched through Trakt shows the same badge here. Movies
     * are completed; shows fed the started set exactly as MDBList's do, and
     * since 2026-12-03 the ones Trakt calls finished (watched episodes >= the
     * `aired_episodes` the same read carries) feed the completed checkmark too
     * - the second witness a finished SERIES has, so a Simkl outage no longer
     * leaves every poster bare.
     */
    private var traktMovieKeys:
        Set<String> =
        emptySet()

    private var traktStartedShowKeys:
        Set<String> =
        emptySet()

    private var traktCompletedShowKeys:
        Set<String> =
        emptySet()

    private var traktFetchedAt = 0L

    /*
     * Backup restore replaces the Room watched tables while repository
     * instances may still hold in-memory snapshots. This tracks the global
     * invalidation epoch so stale memory state is dropped on the next
     * preload instead of lingering until the memory TTL expires.
     */
    @Volatile
    private var cacheEpochObserved: Long =
        globalCacheEpoch

    private val _watchedStateVersion =
        MutableStateFlow(0L)

    val watchedStateVersion:
        StateFlow<Long> =
        _watchedStateVersion.asStateFlow()

    data class BackgroundRefreshResult(
        val attempted: Boolean,
        val changed: Boolean,
        val refreshedCount: Int,
        val success: Boolean,
        val errorMessage: String? =
            null
    )

    fun observeWatchUpdates():
        StateFlow<Long> =
        _watchedStateVersion

    fun observeIsWatched(
        imdbId: String,
        mediaType: String
    ): StateFlow<Boolean> {

        val normalizedId =
            imdbId.trim()

        val normalizedType =
            normalizeType(
                mediaType
            )

        return _watchedStateVersion
            .map {
                cacheMutex.withLock {
                    cache[
                        cacheKey(
                            normalizedId,
                            normalizedType
                        )
                    ]?.second?.isWatched ?: false
                }
            }
            .stateIn(
                scope =
                    repositoryScope,

                started =
                    SharingStarted
                        .WhileSubscribed(
                            5_000L
                        ),

                initialValue =
                    false
            )
    }

    suspend fun preload(
        items: List<Pair<String, String>>
    ) {
        preload(
            items =
                items,

            forceRemoteRefresh =
                false
        )
    }

    suspend fun preload(
        items: List<Pair<String, String>>,
        forceRemoteRefresh: Boolean
    ) {
        preloadMutex.withLock {
            preloadLocked(
                items =
                    items,

                forceRemoteRefresh =
                    forceRemoteRefresh
            )
        }
    }

    private suspend fun preloadLocked(
        items: List<Pair<String, String>>,
        forceRemoteRefresh: Boolean
    ) {

        val now =
            System.currentTimeMillis()

        val appContext =
            com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext

        /*
         * Profile capture for switch-safety: this preload can take seconds
         * (Simkl + MDBList network round-trips). If the user switches
         * profiles mid-flight, every write below (memory cache + the
         * PROFILE-SCOPED Room watched table) would resolve against the NEW
         * profile — landing the OLD profile's watched resolutions in the
         * new profile's stores as phantom checkmarks (with clean Simkl/
         * MDBList dashboards, because the data never came from them).
         * Everything after the fetches bails when the active profile no
         * longer matches this capture.
         */
        val profileAtStart =
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id

        fun profileChanged(): Boolean =
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id !=
                profileAtStart

        if (cacheEpochObserved != globalCacheEpoch) {
            cacheMutex.withLock {
                cache.clear()

                completedMovieKeys =
                    emptySet()

                completedShowImdbIds =
                    emptySet()

                partialShowImdbIds =
                    emptySet()

                completedShowTmdbKeys =
                    emptySet()

                partialShowTmdbKeys =
                    emptySet()

                simklSetsFetchedAt =
                    0L

                mdbListMovieKeys =
                    emptySet()

                mdbListEpisodeKeys =
                    emptySet()

                mdbListStartedShowKeys =
                    emptySet()

                mdbListFetchedAt =
                    0L

                traktMovieKeys =
                    emptySet()

                traktStartedShowKeys =
                    emptySet()

                traktCompletedShowKeys =
                    emptySet()

                traktFetchedAt =
                    0L
            }

            cacheEpochObserved =
                globalCacheEpoch
        }

        val distinctItems =
            items
                .asSequence()
                .mapNotNull { (id, type) ->

                    val normalizedId =
                        id.trim()

                    if (
                        normalizedId.isBlank()
                    ) {
                        null
                    } else {
                        normalizedId to
                            normalizeType(
                                type
                            )
                    }
                }
                .distinct()
                .toList()

        if (
            distinctItems.isEmpty()
        ) {
            return
        }

        val missingFromMemory =
            cacheMutex.withLock {
                distinctItems.filter {
                    (id, type) ->

                    val cached =
                        cache[
                            cacheKey(
                                id,
                                type
                            )
                        ]

                    cached == null ||
                        now - cached.first >=
                        ttlMsFor(
                            cached.second.isWatched,
                            cached.second.isPartiallyWatched
                        )
                }
            }

        if (
            missingFromMemory.isEmpty() &&
            !forceRemoteRefresh
        ) {
            Log.i(
                "WATCHED_REPO",
                "all watched statuses " +
                    "served from memory cache"
            )

            return
        }

        // SQLite (and therefore Room's generated "IN (?,?,...)" query)
        // caps a single statement at 999 bound variables. A large
        // library can easily exceed that in one preload call, which
        // previously failed the whole lookup outright (SQLITE_ERROR) and
        // silently fell back to "nothing cached on disk" for every key
        // in that batch. Chunking keeps each query under the limit and
        // merges the results back together.
        val diskEntries =
            try {
                missingFromMemory
                    .map { (id, type) ->
                        cacheKey(
                            id,
                            type
                        )
                    }
                    .chunked(
                        SQLITE_MAX_QUERY_VARIABLES
                    )
                    .flatMap { chunk ->
                        watchedStatusDao.getByKeys(
                            chunk
                        )
                    }
            } catch (e: Exception) {
                Log.e(
                    "WATCHED_REPO",
                    "disk cache lookup failed: " +
                        e.message,
                    e
                )

                emptyList()
            }

        cacheMutex.withLock {
            diskEntries.forEach { entry ->

                // F2 (spec 2026-12-16): stale positives are served too. Age
                // alone never blanks a badge; only an answered clear or an
                // explicit unmark lowers it. Negatives keep their short TTL.
                val positive =
                    MarkerLegGate.isPositive(
                        entry.isWatched,
                        entry.isPartiallyWatched
                    )

                if (
                    positive ||
                    now - entry.updatedAt <
                    ttlMsFor(
                        entry.isWatched,
                        entry.isPartiallyWatched
                    )
                ) {
                    cache[entry.key] =
                        entry.updatedAt to
                            WatchedCacheEntry(
                                entry.isWatched,
                                entry.isPartiallyWatched
                            )
                }
            }
        }

        val needsLookup =
            cacheMutex.withLock {
                distinctItems.filter {
                    (id, type) ->

                    val cached =
                        cache[
                            cacheKey(
                                id,
                                type
                            )
                        ]

                    forceRemoteRefresh ||
                        cached == null ||
                        now - cached.first >=
                        ttlMsFor(
                            cached.second.isWatched,
                            cached.second.isPartiallyWatched
                        )
                }
            }

        Log.i(
            "WATCHED_REPO",
            "preload items=${items.size}, " +
                "needsLookup=${needsLookup.size}, " +
                "force=$forceRemoteRefresh"
        )

        if (
            needsLookup.isEmpty()
        ) {
            return
        }

        val simklConfigured =
            simklRepository.isConfigured() &&
                simklRepository.hasToken()

        // MDBList watched snapshot: refreshed on the same cadence as the
        // Simkl sets so badges merge both trackers. Fetched BEFORE the
        // Simkl early-return below — a user with only an MDBList key set
        // (no Simkl auth) must still get MDBList-backed badges.
        val mdbListLeg =
            refreshMdbListSetsIfNeeded(
                appContext = appContext,
                now = now,
                force = forceRemoteRefresh,
                profileAtStart = profileAtStart
            )

        // And Trakt's, on the same terms: before the Simkl early return, so a
        // profile that connected only Trakt still gets its badges.
        val traktLeg =
            refreshTraktSetsIfNeeded(
                appContext = appContext,
                now = now,
                force = forceRemoteRefresh,
                profileAtStart = profileAtStart
            )

        if (
            !simklConfigured
        ) {
            Log.i(
                "WATCHED_REPO",
                "Skipping SIMKL watched preload: " +
                    "not authenticated"
            )

            // F3 (spec 2026-12-16): unconfigured is no leg at all. Zero its
            // sets for resolving (a lost token must not keep proving titles)
            // while persisted positives stand under F2 until an answered leg
            // or an explicit unmark settles them.
            cacheMutex.withLock {
                completedMovieKeys = emptySet()
                completedShowImdbIds = emptySet()
                partialShowImdbIds = emptySet()
                completedShowTmdbKeys = emptySet()
                partialShowTmdbKeys = emptySet()
                simklSetsFetchedAt = 0L
            }

            // Still resolve + persist: with only an MDBList key set (no
            // Simkl auth) this is the ONLY remote badge source.
            if (profileChanged()) {
                Log.i(
                    "WATCHED_REPO",
                    "preload aborted: profile switched mid-flight"
                )
                return
            }

            val legs =
                listOf(
                    MarkerLegAnswer.unconfigured(MarkerLeg.SIMKL_MOVIES),
                    MarkerLegAnswer.unconfigured(MarkerLeg.SIMKL_SHOWS),
                    mdbListLeg,
                    traktLeg
                )
            val mdbListOnlyEntities =
                resolveWithMergedRemoteSets(
                    items = needsLookup,
                    now = now
                )

            val held = persistResolvedEntities(
                entities = mdbListOnlyEntities,
                now = now,
                legs = legs
            )

            recordMarkerLegs(legs, held = held, now = now)

            _watchedStateVersion.value =
                System.currentTimeMillis()

            return
        }

        // Rule 5 (2026-11-21): the poll answers WHICH half moved, not just
        // "something did". One boolean was the whole of the old gate, so a
        // rating on a movie re-read the show markers and an episode tick re-read
        // the movie set - two full reads to carry one change.
        val sectionChanges =
            if (
                forceRemoteRefresh
            ) {
                SimklSectionChanges.all
            } else {
                try {
                    simklRepository
                        .watchedActivityChanges()
                } catch (e: Exception) {
                    Log.e(
                        "WATCHED_REPO",
                        "watchedActivityChanges failed: " +
                            e.message,
                        e
                    )

                    SimklSectionChanges.none
                }
            }
        val activityChanged = sectionChanges.any

        // The sets this device HOLDS right now travel with the staleness stamp,
        // because a refresh that fails has to leave them exactly as they are
        // and the fallback needs the values it falls back to (see
        // [SimklMarkerRefreshRules]).
        var previousCompletedMovieKeys: Set<String> = emptySet()
        var previousCompletedShowImdbIds: Set<String> = emptySet()
        var previousPartialShowImdbIds: Set<String> = emptySet()
        var previousCompletedShowTmdbKeys: Set<String> = emptySet()
        var previousPartialShowTmdbKeys: Set<String> = emptySet()
        val simklSetsFetchedAtBefore =
            cacheMutex.withLock {
                previousCompletedMovieKeys = completedMovieKeys
                previousCompletedShowImdbIds = completedShowImdbIds
                previousPartialShowImdbIds = partialShowImdbIds
                previousCompletedShowTmdbKeys = completedShowTmdbKeys
                previousPartialShowTmdbKeys = partialShowTmdbKeys
                simklSetsFetchedAt
            }

        // Cold means "this device has never fetched the Simkl sets", which is
        // the one thing the TTL has to be measured from - and the only thing
        // that makes a fetch owed regardless of the clock. Asking whether the
        // sets are EMPTY made the answer true forever for an account with
        // nothing finished in one of the two buckets (a movie-only viewer, or a
        // show-only one), so every preload re-fetched Simkl for the rest of the
        // session and the TTL never applied at all.
        val remoteSetsCold = simklSetsFetchedAtBefore == 0L

        val remoteSetsStale =
            now - simklSetsFetchedAtBefore >=
                REMOTE_SET_TTL_MS

        val shouldRefreshRemoteSets =
            forceRemoteRefresh ||
                activityChanged ||
                remoteSetsCold ||
                remoteSetsStale

        // A cold or stale cache owes BOTH halves; a delta owes only the half
        // whose stamps moved. The other half keeps the sets this device already
        // holds - which is the point: they are still right.
        val refreshMovieSets =
            forceRemoteRefresh || remoteSetsCold || remoteSetsStale || sectionChanges.movies
        val refreshShowSets =
            forceRemoteRefresh || remoteSetsCold || remoteSetsStale || sectionChanges.shows

        // F1 (spec 2026-12-16): every leg reports configured / answered /
        // fresh-or-stale / answer mint time. A leg that did not answer holds
        // clears; it never contributes an empty set.
        var refreshFailed = false
        var movieSetsUnreadable = false
        var showSetsUnreadable = false
        var simklMovieLeg: MarkerLegAnswer =
            if (simklSetsFetchedAtBefore > 0L && !refreshMovieSets) {
                MarkerLegAnswer.answered(
                    MarkerLeg.SIMKL_MOVIES,
                    atMs = simklSetsFetchedAtBefore,
                    stale = now - simklSetsFetchedAtBefore >= REMOTE_SET_TTL_MS,
                    movieKeys = previousCompletedMovieKeys.size
                )
            } else {
                MarkerLegAnswer.notAnswered(MarkerLeg.SIMKL_MOVIES, "cold")
            }
        var simklShowLeg: MarkerLegAnswer =
            if (simklSetsFetchedAtBefore > 0L && !refreshShowSets) {
                MarkerLegAnswer.answered(
                    MarkerLeg.SIMKL_SHOWS,
                    atMs = simklSetsFetchedAtBefore,
                    stale = now - simklSetsFetchedAtBefore >= REMOTE_SET_TTL_MS,
                    showKeys = previousCompletedShowImdbIds.size
                )
            } else {
                MarkerLegAnswer.notAnswered(MarkerLeg.SIMKL_SHOWS, "cold")
            }

        if (
            shouldRefreshRemoteSets
        ) {
            // A fetch that fails keeps the set this device already had, and the
            // stamp below is left alone so the next preload tries again — see
            // [SimklMarkerRefreshRules] for the wipe and the refetch storm the
            // old `catch { emptySet() }` pairs caused.
            fun noteFailure(
                what: String,
                attempt: SimklMarkerRefreshRules.Attempt,
                showSet: Boolean = false
            ) {
                val failure = attempt.failure ?: return
                refreshFailed = true
                if (showSet) showSetsUnreadable = true else movieSetsUnreadable = true
                Log.e(
                    "WATCHED_REPO",
                    "$what failed: " +
                        failure.message,
                    failure
                )
            }

            var refreshedMovieKeys = previousCompletedMovieKeys
            if (refreshMovieSets) {
                val movieAttempt =
                    SimklMarkerRefreshRules.keepPreviousOnFailure(
                        previousCompletedMovieKeys
                    ) {
                        simklRepository
                            .getCompletedMovieKeys()
                    }
                noteFailure("getCompletedMovieKeys", movieAttempt)
                refreshedMovieKeys = movieAttempt.keys
                simklMovieLeg =
                    if (movieAttempt.failure != null) {
                        MarkerLegAnswer.notAnswered(MarkerLeg.SIMKL_MOVIES, "failure")
                    } else {
                        val at =
                            simklRepository.cachedCompletedMovieKeysFetchedAt
                                .takeIf { it > 0L } ?: now
                        MarkerLegAnswer.answered(
                            MarkerLeg.SIMKL_MOVIES,
                            atMs = at,
                            stale = now - at >= REMOTE_SET_TTL_MS,
                            movieKeys = refreshedMovieKeys.size
                        )
                    }
            }

            // This reads one cached/all-show SIMKL response, not one request
            // for each poster. All four show sets come out of it, which is why
            // they share ONE gate: fetching any of them is the same read.
            var refreshedShowImdbIds = previousCompletedShowImdbIds
            var refreshedPartialShowImdbIds = previousPartialShowImdbIds
            var refreshedShowTmdbKeys = previousCompletedShowTmdbKeys
            var refreshedPartialShowTmdbKeys = previousPartialShowTmdbKeys
            if (refreshShowSets) {
                val showAttempt =
                    SimklMarkerRefreshRules.keepPreviousOnFailure(
                        previousCompletedShowImdbIds
                    ) {
                        simklRepository
                            .getCompletedShowImdbIds()
                    }
                noteFailure("getCompletedShowImdbIds", showAttempt, showSet = true)
                refreshedShowImdbIds = showAttempt.keys

                // Same cached all-shows response as the completed set, so this
                // resolves the eye-badge set for free alongside the checkmarks.
                val partialAttempt =
                    SimklMarkerRefreshRules.keepPreviousOnFailure(
                        previousPartialShowImdbIds
                    ) {
                        simklRepository
                            .getPartiallyWatchedShowImdbIds()
                    }
                noteFailure("getPartiallyWatchedShowImdbIds", partialAttempt, showSet = true)
                refreshedPartialShowImdbIds = partialAttempt.keys

                // TMDB-id twins of the two show sets. Same cached response, so
                // these add no network round-trip — they only close the gap for
                // rails whose items carry "tmdb:<n>" ids instead of "tt…".
                val showTmdbAttempt =
                    SimklMarkerRefreshRules.keepPreviousOnFailure(
                        previousCompletedShowTmdbKeys
                    ) {
                        simklRepository
                            .getCompletedShowTmdbKeys()
                    }
                noteFailure("getCompletedShowTmdbKeys", showTmdbAttempt, showSet = true)
                refreshedShowTmdbKeys = showTmdbAttempt.keys

                val partialTmdbAttempt =
                    SimklMarkerRefreshRules.keepPreviousOnFailure(
                        previousPartialShowTmdbKeys
                    ) {
                        simklRepository
                            .getPartiallyWatchedShowTmdbKeys()
                    }
                noteFailure("getPartiallyWatchedShowTmdbKeys", partialTmdbAttempt, showSet = true)
                refreshedPartialShowTmdbKeys = partialTmdbAttempt.keys

                simklShowLeg =
                    if (showAttempt.failure != null ||
                        partialAttempt.failure != null ||
                        showTmdbAttempt.failure != null ||
                        partialTmdbAttempt.failure != null
                    ) {
                        MarkerLegAnswer.notAnswered(MarkerLeg.SIMKL_SHOWS, "failure")
                    } else {
                        val at =
                            simklRepository.cachedAllShowItemsBlobUpdatedAt
                                .takeIf { it > 0L } ?: now
                        MarkerLegAnswer.answered(
                            MarkerLeg.SIMKL_SHOWS,
                            atMs = at,
                            stale = now - at >= REMOTE_SET_TTL_MS,
                            showKeys = refreshedShowImdbIds.size
                        )
                    }
            }

            cacheMutex.withLock {
                completedMovieKeys =
                    refreshedMovieKeys

                completedShowImdbIds =
                    refreshedShowImdbIds

                partialShowImdbIds =
                    refreshedPartialShowImdbIds

                completedShowTmdbKeys =
                    refreshedShowTmdbKeys

                partialShowTmdbKeys =
                    refreshedPartialShowTmdbKeys

                // Only a refresh that actually ANSWERED may claim the TTL. A
                // failed one left the sets it could not replace in place, and
                // stamping them as fresh is what turned one timeout into 15
                // minutes of missing Simkl checkmarks with a retry storm on
                // top — see [SimklMarkerRefreshRules].
                if (!movieSetsUnreadable && !showSetsUnreadable) {
                    simklSetsFetchedAt =
                        now
                }
            }

            Log.i(
                "WATCHED_REPO",
                "SIMKL marker sets refreshed: " +
                    "movies=${refreshedMovieKeys.size}, " +
                    "series=${refreshedShowImdbIds.size}" +
                    (if (refreshFailed) ", FAILED (kept previous)" else "")
            )
        }

        val legs =
            listOf(
                simklMovieLeg,
                simklShowLeg,
                mdbListLeg,
                traktLeg
            )
        val resolvedEntities =
            if (profileChanged()) {
                Log.i(
                    "WATCHED_REPO",
                    "preload aborted before persist: profile switched mid-flight"
                )
                return
            } else {
                resolveWithMergedRemoteSets(
                    items = needsLookup,
                    now = now
                )
            }

        val held = persistResolvedEntities(
            entities = resolvedEntities,
            now = now,
            legs = legs
        )
        recordMarkerLegs(legs, held = held, now = now)

        if (
            (forceRemoteRefresh ||
                activityChanged) &&
            !movieSetsUnreadable &&
            !showSetsUnreadable
        ) {
            try {
                simklRepository
                    .markWatchedActivitySynced()

            } catch (e: Exception) {
                Log.e(
                    "WATCHED_REPO",
                    "markWatchedActivitySynced failed: " +
                        e.message,
                    e
                )
            }
        }

        _watchedStateVersion.value =
            System.currentTimeMillis()

        Log.i(
            "WATCHED_REPO",
            "cache updated for " +
                "${resolvedEntities.size} items"
        )
    }

    suspend fun preloadAndGetWatchedKeys(
        items: List<Pair<String, String>>
    ): Set<String> {

        preload(
            items
        )

        return watchedKeysFromCache(
            items
        )
    }

    /**
     * Eye-badge twin of [preloadAndGetWatchedKeys]: preloads the batch, then
     * returns the keys resolved as started-but-not-finished. Callers subtract
     * the fully-watched keys themselves so the checkmark wins the corner.
     */
    suspend fun preloadAndGetPartiallyWatchedKeys(
        items: List<Pair<String, String>>
    ): Set<String> {

        preload(
            items
        )

        return partialWatchedKeysFromCache(
            items
        )
    }

    /**
     * Both halves from ONE preload (spec 2026-12-01, the movies-pair gate, F2).
     *
     * Home called [preloadAndGetWatchedKeys] and
     * [preloadAndGetPartiallyWatchedKeys] back to back, and each of those runs a
     * full `preload()`: two evaluations of the remote-set decision, two
     * activities polls, and - on a THROWING tracker failure, where the stamp is
     * not advanced - two movies pairs for one Home pass. One preload, then both
     * reads from the cache it just filled.
     *
     * The order is the callers' contract: watched first, partial second, exactly
     * the two sets the two calls returned, so a checkmark still wins the corner.
     */
    /**
     * F4 (spec 2026-12-16): seed the marker cache from disk before any tracker
     * leg runs, including stale positives, so Home's first paint already has
     * every badge proof on disk. Negatives keep the short TTL.
     */
    suspend fun seedWatchedKeysFromCache(
        items: List<Pair<String, String>>
    ): Pair<Set<String>, Set<String>> {
        val now = System.currentTimeMillis()
        val normalized =
            items
                .asSequence()
                .mapNotNull { (id, type) ->
                    val trimmed = id.trim()
                    if (trimmed.isBlank()) null else trimmed to normalizeType(type)
                }
                .distinct()
                .toList()
        if (normalized.isEmpty()) return emptySet<String>() to emptySet()

        val rows =
            try {
                normalized
                    .map { (id, type) -> cacheKey(id, type) }
                    .chunked(SQLITE_MAX_QUERY_VARIABLES)
                    .flatMap { chunk -> watchedStatusDao.getByKeys(chunk) }
            } catch (e: Exception) {
                Log.e("WATCHED_REPO", "seed disk lookup failed: ${e.message}", e)
                emptyList()
            }

        cacheMutex.withLock {
            rows.forEach { entry ->
                val positive =
                    MarkerLegGate.isPositive(entry.isWatched, entry.isPartiallyWatched)
                if (positive || now - entry.updatedAt < NEGATIVE_CACHE_TTL_MS) {
                    val existing = cache[entry.key]
                    val keepExisting =
                        existing != null &&
                            (existing.first >= entry.updatedAt ||
                                (MarkerLegGate.isPositive(
                                    existing.second.isWatched,
                                    existing.second.isPartiallyWatched
                                ) && !positive))
                    if (!keepExisting) {
                        cache[entry.key] =
                            entry.updatedAt to
                                WatchedCacheEntry(entry.isWatched, entry.isPartiallyWatched)
                    }
                }
            }
        }
        return watchedKeysFromCache(normalized) to partialWatchedKeysFromCache(normalized)
    }

    suspend fun preloadAndGetWatchedAndPartialKeys(
        items: List<Pair<String, String>>
    ): Pair<Set<String>, Set<String>> {

        preload(
            items
        )

        return watchedKeysFromCache(
            items
        ) to partialWatchedKeysFromCache(
            items
        )
    }

    /** The eye-badge half, read from the cache a preload has already filled. */
    private suspend fun partialWatchedKeysFromCache(
        items: List<Pair<String, String>>
    ): Set<String> =
        cacheMutex.withLock {
            items
                .asSequence()
                .mapNotNull { (id, type) ->

                    val normalizedId =
                        id.trim()

                    if (
                        normalizedId.isBlank()
                    ) {
                        return@mapNotNull null
                    }

                    val normalizedType =
                        normalizeType(
                            type
                        )

                    val key =
                        cacheKey(
                            normalizedId,
                            normalizedType
                        )

                    if (
                        cache[key]?.second?.isPartiallyWatched == true
                    ) {
                        key
                    } else {
                        null
                    }
                }
                .toSet()
        }

    /**
     * Marks this device's cached Simkl marker sets as stale so the next
     * preload re-reads them from the server instead of answering from the
     * snapshot taken before a watched-state write.
     *
     * The write that unmarks part of a series rewrites the tracker record - 
     * and clears Simkl's own caches - but this repository keeps its OWN copy
     * of the completed/partial show sets for [REMOTE_SET_TTL_MS]. Left in
     * place, that copy kept resolving the show as fully watched, so the
     * poster stayed on the completed checkmark and the eye never appeared,
     * for up to 15 minutes after the unmark.
     */
    suspend fun invalidateRemoteWatchSets() {
        cacheMutex.withLock {
            simklSetsFetchedAt = 0L
            // And MDBList's snapshot on the same terms. Resetting only the
            // Simkl stamp left THIS copy of the MDBList watched snapshot live
            // for [REMOTE_SET_TTL_MS], so an unmark that had just been pushed
            // to MDBList was overwritten on the next read by the pre-unmark
            // snapshot - the checkmark came back after the unmark.
            mdbListFetchedAt = 0L
            // F7 gap (spec 2026-12-16): Trakt too, so a post-unmark resolve
            // cannot use a pre-write Trakt copy for the next 15 minutes.
            traktFetchedAt =
                    0L
        }
        runCatching {
            TraktRepository.getInstance(context).invalidateWatchedSnapshot()
        }

        _watchedStateVersion.value =
            System.currentTimeMillis()
    }

    suspend fun refreshRemoteWatchStateIfNeeded(
        items: List<Pair<String, String>>
    ): BackgroundRefreshResult {

        val normalizedItems =
            items
                .asSequence()
                .mapNotNull {
                    (id, type) ->

                    val normalizedId =
                        id.trim()

                    if (
                        normalizedId.isBlank()
                    ) {
                        null
                    } else {
                        normalizedId to
                            normalizeType(
                                type
                            )
                    }
                }
                .distinct()
                .toList()

        if (
            normalizedItems.isEmpty()
        ) {
            return BackgroundRefreshResult(
                attempted =
                    false,

                changed =
                    false,

                refreshedCount =
                    0,

                success =
                    true
            )
        }

        val refreshProbe =
            try {
                simklRepository
                    .refreshWatchedActivity()

            } catch (e: Exception) {
                Log.e(
                    "WATCHED_REPO",
                    "refreshWatchedActivity failed: " +
                        e.message,
                    e
                )

                return BackgroundRefreshResult(
                    attempted =
                        true,

                    changed =
                        false,

                    refreshedCount =
                        0,

                    success =
                        false,

                    errorMessage =
                        e.message
                )
            }

        if (
            !refreshProbe.attempted
        ) {
            return BackgroundRefreshResult(
                attempted =
                    false,

                changed =
                    false,

                refreshedCount =
                    0,

                success =
                    true,

                errorMessage =
                    refreshProbe.errorMessage
            )
        }

        if (
            !refreshProbe.changed
        ) {
            return BackgroundRefreshResult(
                attempted =
                    true,

                changed =
                    false,

                refreshedCount =
                    0,

                success =
                    true
            )
        }

        return try {
            preload(
                items =
                    normalizedItems,

                forceRemoteRefresh =
                    true
            )

            BackgroundRefreshResult(
                attempted =
                    true,

                changed =
                    true,

                refreshedCount =
                    normalizedItems.size,

                success =
                    true
            )

        } catch (e: Exception) {
            Log.e(
                "WATCHED_REPO",
                "remote watched refresh failed: " +
                    e.message,
                e
            )

            BackgroundRefreshResult(
                attempted =
                    true,

                changed =
                    true,

                refreshedCount =
                    0,

                success =
                    false,

                errorMessage =
                    e.message
            )
        }
    }

    fun clearRemoteSyncCheckpoint() {
        simklRepository
            .forceClearWatchedActivitySync()
    }

    suspend fun clearAllWatchState() {
        clearLocalWatchState(clearSimklAuth = true)
    }

    /**
     * Batch D2: clears every manual whole-title watched override and tombstones
     * each key so a sibling's older blob cannot put the checkmarks back. Returns
     * the number of override keys removed. Trackers are untouched (the caller
     * names that scope to the viewer).
     */
    suspend fun clearAllManualOverrides(
        now: Long = System.currentTimeMillis()
    ): Int {
        var cleared = 0
        overridesMutex.withLock {
            val current = localWatchedOverrideKeys().toSet()
            cleared = current.size
            val keyStamps = LinkedHashMap(readOverrideStamps(KEY_OVERRIDE_STAMPS))
            val removed = LinkedHashMap(readOverrideStamps(KEY_OVERRIDE_REMOVED))
            (current + keyStamps.keys).toSet().forEach { key ->
                keyStamps.remove(key)
                removed[key] = now
            }
            overridesPrefs.edit()
                .putStringSet(KEY_WATCHED_OVERRIDES, emptySet())
                .putString(
                    KEY_OVERRIDE_STAMPS,
                    com.kennyb1201.kbstream.data.sync.WatchedOverridesRules
                        .encodeStamps(emptyMap())
                )
                .putString(
                    KEY_OVERRIDE_REMOVED,
                    com.kennyb1201.kbstream.data.sync.WatchedOverridesRules
                        .encodeStamps(removed)
                )
                .putLong(
                    com.kennyb1201.kbstream.data.sync.WatchedOverridesRules.EDITED_AT_KEY,
                    now
                )
                .apply()
        }
        cacheMutex.withLock {
            cache.clear()
        }
        _watchedStateVersion.value = now
        val appContext =
            com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext ?: context
        runCatching {
            if (com.kennyb1201.kbstream.data.sync.SupabaseSync.isSignedIn()) {
                com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                    appContext,
                    com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_WATCHED_OVERRIDES,
                    com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
                        .buildWatchedOverrides(appContext)
                )
            } else {
                // Batch D6: signed-out clear stages the override tombstone for
                // the next sign-in, same as history/watched tombstones.
                com.kennyb1201.kbstream.data.sync.SupabaseSync
                    .stageSignedOutWatchedOverridesClear(
                        appContext,
                        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id
                    )
            }
        }
        Log.i("WATCHED_REPO", "Cleared $cleared manual watched override(s)")
        return cleared
    }

    /** Batch D2: the manual-override title entries, for +trackers clearing. */
    internal fun manualOverrideEntries(): List<Pair<String, String>> =
        localWatchedOverrideKeys().mapNotNull { key ->
            val separator = key.indexOf("::")
            if (separator <= 0) return@mapNotNull null
            val type = key.substring(0, separator)
            val id = key.substring(separator + 2).trim()
            if (id.isBlank()) null else id to type
        }.distinct()

    /**
     * Clear local watch state (memory cache + Room). When [clearSimklAuth]
     * is true the Simkl link itself is dropped too (account-switch path).
     * The Settings "Clear Continue Watching" action passes false so scrobble
     * history on Simkl's side stays untouched and the account stays linked.
     */
    suspend fun clearLocalWatchState(clearSimklAuth: Boolean) {
        preloadMutex.withLock {

            cacheMutex.withLock {
                cache.clear()

                completedMovieKeys =
                    emptySet()

                completedShowImdbIds =
                    emptySet()

                partialShowImdbIds =
                    emptySet()

                completedShowTmdbKeys =
                    emptySet()

                partialShowTmdbKeys =
                    emptySet()

                simklSetsFetchedAt =
                    0L

                // And MDBList's snapshot on the same terms. Clearing ONLY the
                // Simkl sets left this copy of the MDBList watched snapshot
                // live for [REMOTE_SET_TTL_MS], so the state the viewer had
                // just cleared came straight back on the next read - the same
                // one-caller-and-not-the-second shape
                // [invalidateRemoteWatchSets] documents above, which is this
                // same four-field reset.
                mdbListMovieKeys =
                    emptySet()

                mdbListEpisodeKeys =
                    emptySet()

                mdbListStartedShowKeys =
                    emptySet()

                mdbListFetchedAt =
                    0L

                traktMovieKeys =
                    emptySet()

                traktStartedShowKeys =
                    emptySet()

                traktCompletedShowKeys =
                    emptySet()

                traktFetchedAt =
                    0L
            }

            try {
                watchedStatusDao.clearAll()
            } catch (e: Exception) {
                Log.e(
                    "WATCHED_REPO",
                    "Failed to clear watched-status " +
                        "cache: ${e.message}",
                    e
                )
            }

            if (clearSimklAuth) {
                simklRepository.clearAuth()
            }

            _watchedStateVersion.value =
                System.currentTimeMillis()
        }

        Log.i(
            "WATCHED_REPO",
            "Cleared local watch state (simklAuthCleared=$clearSimklAuth)"
        )
    }

    private suspend fun watchedKeysFromCache(
        items: List<Pair<String, String>>
    ): Set<String> {

        return cacheMutex.withLock {
            items
                .asSequence()
                .mapNotNull {
                    (id, type) ->

                    val normalizedId =
                        id.trim()

                    if (
                        normalizedId.isBlank()
                    ) {
                        return@mapNotNull null
                    }

                    val normalizedType =
                        normalizeType(
                            type
                        )

                    val key =
                        cacheKey(
                            normalizedId,
                            normalizedType
                        )

                    if (
                        cache[key]?.second?.isWatched == true
                    ) {
                        key
                    } else {
                        null
                    }
                }
                .toSet()
        }
    }

    private suspend fun isMovieLocallyWatched(
        id: String
    ): Boolean {

        val entry =
            try {
                historyDao.getById(
                    id
                )
            } catch (e: Exception) {
                null
            }

        return entry != null &&
            entry.durationMs > 0L &&
            entry.positionMs
                .toFloat() /
                entry.durationMs
                    .toFloat() >=
            LOCAL_WATCHED_THRESHOLD
    }

    /**
     * Local-history id forms for a series, resolved OFFLINE from the imdb
     * resolution table (the same table [expandOverrideTwins] reads). The
     * preload path runs for every visible poster, so this must never issue a
     * request; when the twin is not known the raw id is used alone, exactly
     * as before.
     */
    private suspend fun localHistoryIdForms(
        id: String
    ): List<String> {

        val raw = id.trim()
        if (raw.isBlank()) return emptyList()

        val forms = linkedSetOf(raw)

        // The GLOBAL cache, not this profile's empty copy of it (2026-12-02):
        // reads used to answer "no twin" on every profiled install while the
        // writer kept filling the global table.
        val dao = try {
            WatchHistoryDatabase.resolutionCacheDao(context)
        } catch (e: Exception) {
            null
        } ?: return forms.toList()

        try {
            when {
                raw.startsWith("tt") ->
                    dao.getByImdbId(raw, "series")
                        ?.tmdbId
                        ?.takeIf { it > 0 }
                        ?.let { forms += "tmdb:$it" }

                raw.startsWith("tmdb:") || raw.all(Char::isDigit) -> {
                    val tmdbId = raw.removePrefix("tmdb:").toIntOrNull()
                    if (tmdbId != null) {
                        dao.getByKey("series::$tmdbId")
                            ?.imdbId
                            ?.takeIf { it.startsWith("tt") }
                            ?.let { forms += it }
                    }
                }
            }
        } catch (e: Exception) {
            // Twin resolution is best-effort: fall back to the raw id.
        }

        return forms.toList()
    }

    /**
     * What this profile's own rows say about one series.
     *
     * Read ONCE per poster and used by BOTH badges: [started] is the eye's
     * local half, [completed] is the check's (spec 2026-11-17). The two used to
     * be two reads of the same tables - the eye's test, then the check's - and
     * the check could not be awarded from local history at all.
     */
    private class LocalSeriesEvidence(
        /** Some local activity: a resume row, or completed episode rows. */
        val started: Boolean,
        /** Finished per TMDB AND every aired episode in completed rows. */
        val completed: Boolean
    )

    /**
     * Resolves [LocalSeriesEvidence] for one series id.
     *
     * Three shapes, in the order they are cheapest:
     *
     *  - no local rows at all - neither badge from local history;
     *  - a resume row - started, in progress, never checked;
     *  - completed rows - started, and completed only if the show is over and
     *    every aired episode is among them.
     *
     * The third shape needs TMDB's status, per-season counts and last-aired
     * frontier. It reads the cached detail first and, only when that copy is
     * ABSENT, resolves it - bounded on purpose: only a series that already has
     * completed rows reaches the fetch, never a title with no local activity and
     * never a poster that is merely being drawn. Without that fetch the whole
     * proof was gated on a 150-entry cache sitting at capacity, which is why
     * finished shows kept their eye (F2).
     */
    private suspend fun localSeriesEvidence(
        id: String
    ): LocalSeriesEvidence {

        val forms = try {
            localHistoryIdForms(id)
        } catch (e: Exception) {
            emptyList()
        }

        if (forms.isEmpty()) return LocalSeriesEvidence(started = false, completed = false)

        val resume = try {
            historyDao.getResumeForParents(forms)
        } catch (e: Exception) {
            null
        }

        if (resume != null) return LocalSeriesEvidence(started = true, completed = false)

        val completed = try {
            historyDao.getCompletedForParents(forms)
        } catch (e: Exception) {
            emptyList()
        }

        if (completed.isEmpty()) return LocalSeriesEvidence(started = false, completed = false)

        return LocalSeriesEvidence(
            started = true,
            completed = isLocallyCompletedSeries(forms, completed)
        )
    }

    /**
     * Whether a locally-watched series is finished AND every aired episode is in
     * its completed rows - the check's local half (see [SeriesCompletionRules]).
     *
     * The detail comes from the cache first; when the cache has no entry the
     * detail is resolved, because the proof needs the show's status, its
     * per-season counts and its last aired episode, all from that one response.
     * Anything that cannot be established - no tmdb id, no detail, no seasons
     * reported, a failed request - reads as not completed, which leaves the eye
     * exactly where it was before this rule existed.
     */
    private suspend fun isLocallyCompletedSeries(
        forms: List<String>,
        completed: List<WatchHistoryEntity>
    ): Boolean {

        val tmdbId =
            forms.asSequence()
                .mapNotNull { form ->
                    when {
                        form.startsWith("tmdb:") ->
                            form.removePrefix("tmdb:").toIntOrNull()

                        form.all(Char::isDigit) ->
                            form.toIntOrNull()

                        else -> null
                    }
                }
                .firstOrNull()
                ?: return false

        val detail = try {
            tmdbRepository.cachedDetailByTmdbId(tmdbId, "series")
                ?: tmdbRepository.getDetailByTmdbId(tmdbId, "series")
        } catch (e: Exception) {
            null
        } ?: return false

        val seasonEpisodeCounts =
            detail.seasons
                .mapNotNull { season ->
                    val number = season.seasonNumber
                    val count = season.episodeCount
                    if (number > 0 && count != null && count > 0) {
                        number to count
                    } else {
                        null
                    }
                }
                .toMap()

        val completedEpisodes =
            completed
                .mapNotNull { row ->
                    val season = row.season
                    val episode = row.episode
                    if (season != null && episode != null) {
                        season to episode
                    } else {
                        null
                    }
                }
                .toSet()

        return SeriesCompletionRules.isCompleted(
            status = detail.status,
            completedEpisodes = completedEpisodes,
            seasonEpisodeCounts = seasonEpisodeCounts,
            lastAiredSeason = detail.lastEpisodeToAir?.seasonNumber,
            lastAiredEpisode = detail.lastEpisodeToAir?.episodeNumber
        )
    }

    suspend fun isWatchedCached(
        id: String,
        type: String
    ): Boolean {

        val normalizedId =
            id.trim()

        if (
            normalizedId.isBlank()
        ) {
            return false
        }

        return cacheMutex.withLock {
            cache[
                cacheKey(
                    normalizedId,
                    type
                )
            ]?.second?.isWatched ?: false
        }
    }

    /**
     * True when the cached state marks this title as started-but-not-
     * finished (the eye badge). Only ever true for series keys; movies
     * resolve watched-or-not, nothing in between.
     */
    suspend fun isPartiallyWatchedCached(
        id: String,
        type: String
    ): Boolean {

        val normalizedId =
            id.trim()

        if (
            normalizedId.isBlank()
        ) {
            return false
        }

        return cacheMutex.withLock {
            cache[
                cacheKey(
                    normalizedId,
                    type
                )
            ]?.second?.isPartiallyWatched ?: false
        }
    }

    /**
     * The PERSISTED show-level answer for one title, in three states.
     *
     * `true` - the cache marks it watched or partially watched; `false` - the
     * cache holds a row and marks it neither; `null` - this profile has never
     * statused the title, or the read failed.
     *
     * [isWatchedCached] and [isPartiallyWatchedCached] both answer `false` for
     * "no row" and for "a row that says no", which is what a badge wants and
     * what the Detail tab default cannot use: an unasked title is UNKNOWN, a
     * negative is an answer. It is also the only show-level evidence that
     * outlives a parked tracker - the same rows the poster's eye is drawn from
     * (field report 2026-12-02, "shows with no watch history still open on
     * Episodes").
     *
     * [ids] are every id flavor the title is reachable under (see
     * [com.kennyb1201.kbstream.ui.detail.DetailViewModel.localHistoryParentIds]),
     * any of which may carry the row.
     */
    suspend fun cachedHistoryEvidence(
        ids: Collection<String>,
        type: String
    ): Boolean? {
        val keys =
            ids
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { cacheKey(it, type) }
                .distinct()

        if (keys.isEmpty()) return null

        val rows = runCatching { watchedStatusDao.getByKeys(keys) }.getOrNull() ?: return null

        if (rows.isEmpty()) return null

        return rows.any { it.isWatched || it.isPartiallyWatched }
    }

    private fun cacheKey(
        id: String,
        type: String
    ): String {
        return "${normalizeType(type)}::${id.trim()}"
    }

    private val tmdbRepository: TmdbRepository by lazy {
        TmdbRepository.getInstance(context)
    }

    /**
     * Writes [keys] into the persistent manual-override set (or removes them
     * when [watched] is false), mirrors the result into the in-memory cache so
     * every badge repaints at once, and wakes the watch-state listeners.
     *
     * Lives in one place because a mark and an unmark have to touch the same
     * keys under the same rule: the id the user pressed is applied instantly,
     * the title's twin flavor follows (see [watchedIdForms]).
     */
    private suspend fun applyOverrideKeys(
        keys: Set<String>,
        now: Long,
        watched: Boolean
    ) {
        if (keys.isEmpty()) return

        overridesMutex.withLock {
            val updatedKeys =
                (localWatchedOverrideKeys()
                    .toMutableSet()
                    .apply {
                        if (watched) {
                            addAll(keys)
                        } else {
                            removeAll(keys)
                        }
                    })

            // Per key as well as per set: the blob the sync layer publishes is
            // merged key by key, so an edit that carried no stamp of its own
            // would be indistinguishable from "this device never touched the
            // key" and a sibling's older opinion would win (see
            // [WatchedOverridesRules.merge]). An unmark is stamped too - it is
            // the only thing that stops the title the viewer just cleared from
            // being put back by the other device's mark.
            val keyStamps = LinkedHashMap(readOverrideStamps(KEY_OVERRIDE_STAMPS))
            val removedStamps = LinkedHashMap(readOverrideStamps(KEY_OVERRIDE_REMOVED))
            keys.forEach { key ->
                if (watched) {
                    removedStamps.remove(key)
                    keyStamps[key] = now
                } else {
                    keyStamps.remove(key)
                    removedStamps[key] = now
                }
            }

            overridesPrefs
                .edit()
                .putStringSet(
                    KEY_WATCHED_OVERRIDES,
                    updatedKeys
                )
                .putString(
                    KEY_OVERRIDE_STAMPS,
                    com.kennyb1201.kbstream.data.sync.WatchedOverridesRules
                        .encodeStamps(keyStamps)
                )
                .putString(
                    KEY_OVERRIDE_REMOVED,
                    com.kennyb1201.kbstream.data.sync.WatchedOverridesRules
                        .encodeStamps(removedStamps)
                )
                // A hand-mark claims its own time as well: the pull guard
                // refuses a blob older than this device's last override edit,
                // so a stale sibling copy cannot re-add the title the viewer
                // has just unmarked (see [WatchedOverridesRules]).
                .putLong(
                    com.kennyb1201.kbstream.data.sync.WatchedOverridesRules.EDITED_AT_KEY,
                    now
                )
                .apply()
        }

        /*
         * This is a watched write, so it is also what the Upcoming rail's
         * caught-up leg measures the cached Simkl library against (see
         * [WatchedWriteStamp] and `isShowLibraryBlobTrustworthy`): a blob
         * minted before it still describes the account as it was before this
         * mark, and one episode of that staleness is enough to keep a
         * caught-up show off the rail. Every local mark and unmark passes
         * through here - the UI paths and the tracker fan-out both - which is
         * why the stamp is here rather than at each call site.
         */
        WatchedWriteStamp.record(
            context = context,
            at = now
        )

        cacheMutex.withLock {
            keys.forEach { target ->
                if (watched) {
                    cache[target] =
                        now to WatchedCacheEntry(
                            isWatched = true,
                            isPartiallyWatched = false
                        )
                } else {
                    cache[target] =
                        now to WatchedCacheEntry(
                            isWatched = false,
                            isPartiallyWatched = false
                        )
                }
            }
        }

        _watchedStateVersion.value =
            now

        keys.forEach { target ->
            WatchStateBus.notifyChanged(
                target,
                watched
            )
        }
    }

    /**
     * The other id flavor that names the SAME title as [id].
     *
     * A title is reachable as "tt..." (add-on catalogs, Continue Watching)
     * and as "tmdb:<n>" (TMDB search rows, the hardcoded kids rails), but a
     * manual "Mark as Watched" override and a playback row are stored under
     * one flavor only. Without the twin, marking from one surface left the
     * other surface's copy unmarked - and unmarking it there removed a key
     * that was never written, so the badge stayed on.
     *
     * IMDB -> TMDB reads the local resolution table first and only then asks
     * TMDB (result cached both ways); TMDB -> IMDB goes through the shared
     * [TmdbRepository.resolveImdbId] cache.
     */
    private suspend fun twinIdFor(
        id: String,
        normalizedType: String
    ): String? {
        val raw = id.trim()
        if (raw.isBlank()) return null

        return try {
            when {
                raw.startsWith("tt") ->
                    tmdbRepository.resolveTmdbId(raw, normalizedType)
                        ?.takeIf { it > 0 }
                        ?.let { "tmdb:$it" }

                raw.startsWith("tmdb:") || raw.all(Char::isDigit) -> run {
                    val tmdbId = raw.removePrefix("tmdb:").toIntOrNull() ?: return@run null
                    tmdbRepository.resolveImdbId(tmdbId, normalizedType)
                        ?.trim()
                        ?.takeIf { it.startsWith("tt") }
                }

                else -> null
            }
        } catch (e: Exception) {
            Log.w("WATCHED_REPO", "twin resolution failed for $raw: ${e.message}")
            null
        }
    }

    /** Every id form this title should be marked/cleared under. */
    private suspend fun watchedIdForms(
        id: String,
        normalizedType: String
    ): Set<String> {
        val forms = linkedSetOf(id.trim())
        twinIdFor(id, normalizedType)?.let { forms += it }
        return forms
    }

    /**
     * Offline expansion of stored override keys with their twin flavor, read
     * from the resolution table only - the preload path runs for every
     * visible poster and must never issue a request per item. Marks made by
     * this build already store both flavors; this is for overrides written
     * before it existed.
     */
    /** Memo for [expandOverrideTwins]: the raw override set it was derived
     *  from and the expanded result. Self-invalidating — a changed override
     *  set never matches, so no explicit invalidation is needed. */
    @Volatile
    private var overrideTwinCache: Pair<Set<String>, Set<String>>? = null

    private suspend fun expandOverrideTwins(
        keys: Set<String>
    ): Set<String> {
        if (keys.isEmpty()) return keys

        overrideTwinCache?.let { (cachedFor, expanded) ->
            if (cachedFor == keys) return expanded
        }

        val expanded = keys.toMutableSet()
        // Same global cache as [localHistoryIdForms] - see there.
        val dao = try {
            WatchHistoryDatabase.resolutionCacheDao(context)
        } catch (e: Exception) {
            null
        } ?: return expanded

        for (entry in keys) {
            val separator = entry.indexOf("::")
            if (separator <= 0) continue

            val normalizedType = entry.substring(0, separator)
            val id = entry.substring(separator + 2).trim()
            if (id.isBlank()) continue

            val twin = try {
                when {
                    id.startsWith("tmdb:") -> {
                        val tmdbId = id.removePrefix("tmdb:").toIntOrNull()
                        if (tmdbId == null) null
                        else dao.getByKey("$normalizedType::$tmdbId")
                            ?.imdbId
                            ?.takeIf { it.startsWith("tt") }
                    }

                    id.startsWith("tt") ->
                        dao.getByImdbId(id, normalizedType)
                            ?.tmdbId
                            ?.takeIf { it > 0 }
                            ?.let { "tmdb:$it" }

                    else -> null
                }
            } catch (e: Exception) {
                null
            }

            if (twin != null) {
                expanded += "$normalizedType::$twin"
            }
        }

        overrideTwinCache = keys to expanded
        return expanded
    }

    /**
     * The ACTIVE profile's explicit marks, twin-expanded - the set the badge
     * resolver ORs into its own answer (see [resolveWithMergedRemoteSets]),
     * exposed so a surface applying the sibling-ownership filter can tell "this
     * profile marked it" apart from "account-wide tracker state says so".
     *
     * The filter exists to stop another profile's tracker state leaking into
     * this one; it must never swallow a mark the viewer made here. A title whose
     * watched state is only a Simkl/MDBList/Trakt completion (or a sibling's
     * history row) has no key in this set and stays filtered exactly as before.
     *
     * Scoped by construction: the prefs handle is resolved per profile on every
     * call, so a profile switch changes the answer with no state to reset.
     * Deliberately reads the LIVE set rather than caching, which is what makes an
     * unmark stop exempting the title on the very next publish. The twin is
     * expanded offline from the resolution table (same memo as the resolver), so
     * no caller can put a network round-trip on a publish path.
     */
    suspend fun explicitWatchedOverrideKeys(): Set<String> =
        expandOverrideTwins(localWatchedOverrideKeys())

    /**
     * The same explicit marks, reduced to their TITLE ids - the second half of
     * the exemption, and the half that makes it work on every rail.
     *
     * A watched key is `"<type>::<id>"`, and the type is whatever the surface
     * that drew the tile called the title: a TMDB rail says `series`, an add-on
     * catalog can say `anime` (or nothing at all, which keys as `"::id"`), and
     * the ownership rule that this exempts works on NAME, so it treats all of
     * them as one title. A key-only exemption therefore missed the case the
     * field report describes: a title marked from one rail (`series::tt123`)
     * and re-drawn on another (`anime::tt123`) was "explicitly marked" by the
     * first key and a stranger by the second - so the sibling filter stripped it
     * on every rail but the one it was marked from. Reported as "it happens on
     * any rail for certain titles, not just top 10".
     *
     * So the id alone is the evidence (twin-expanded, same memo, same offline
     * guarantee as [explicitWatchedOverrideKeys]). Ids are far less ambiguous
     * than keys: an id marks ONE title, while the type spelling is a per-rail
     * label. Tracker-derived state still has no id in here - nothing but an
     * explicit mark writes this store - so the kids-leak filter is untouched.
     */
    suspend fun explicitWatchedOverrideIds(): Set<String> =
        expandOverrideTwins(localWatchedOverrideKeys())
            .asSequence()
            .mapNotNull { key ->
                key.substringAfter("::", "").trim().takeIf { it.isNotEmpty() }
            }
            .toSet()

    /**
     * How long a resolved row may answer for a key before it is recomputed.
     *
     * A POSITIVE row (watched, or started-but-unfinished) is the expensive
     * answer, the one that draws the badge, and the one that only changes
     * when the user finishes something — it keeps the long TTL. A NEGATIVE
     * row is the cheap "no watched state found" answer, and its trusted
     * source can appear seconds later: the other TV's mark arrives, Simkl
     * catches up, a history row lands, a synced row is applied (which lands
     * the flag correctly now, but a row written by an older build still
     * carries only one of the two flags). Holding a negative for the full
     * positive TTL is what turned one bad sync into "the badges are wrong on
     * this TV all evening", so negatives age out on the short TTL and the
     * badge repaints itself a couple of minutes later.
     */
    private fun ttlMsFor(
        isWatched: Boolean,
        isPartiallyWatched: Boolean
    ): Long =
        if (
            isWatched ||
            isPartiallyWatched
        ) {
            CACHE_TTL_MS
        } else {
            NEGATIVE_CACHE_TTL_MS
        }

    private fun localWatchedOverrideKeys():
        Set<String> =
        overridesPrefs
            .getStringSet(
                KEY_WATCHED_OVERRIDES,
                emptySet()
            )
            .orEmpty()

    /**
     * One of the per-key stamp maps (marks or unmarks) the sync layer merges
     * by. Read through [WatchedOverridesRules.decodeStamps], so a corrupt entry
     * reads as "no opinion" rather than throwing on the badge path.
     */
    private fun readOverrideStamps(key: String): Map<String, Long> =
        com.kennyb1201.kbstream.data.sync.WatchedOverridesRules.decodeStamps(
            overridesPrefs.getString(key, null)
        )

    /**
     * Records that the viewer explicitly UNMARKED this title, on every id
     * flavour it is reachable by - whether or not a manual whole-title override
     * was there to clear.
     *
     * F3 of the CW unmark spec hangs on this stamp: the Continue Watching
     * admission refuses to let a tracker leg's stale "finished" tally drop the
     * card for a show the viewer has unmarked (see [explicitlyUnmarkedAt] and
     * `HomeViewModel.caughtUpShowKeysFor`).
     *
     * [clearWatchedOverride] writes the same stamp but returns early when there
     * is no override to clear - which is the common case: clearing episodes 2-4
     * of a show with no whole-title mark left no stamp at all, so the guard did
     * not fire and the card stayed held as caught up. The field case of
     * 2026-12-13 is exactly that shape (History's Greatest Myths), which is the
     * F4 gap this closes: the write that unmarks is the write that invalidates.
     */
    suspend fun noteExplicitUnmark(
        id: String,
        type: String
    ) {
        val normalizedId = id.trim()
        if (normalizedId.isBlank()) return

        val normalizedType = normalizeType(type)
        val now = System.currentTimeMillis()
        val key = cacheKey(normalizedId, normalizedType)
        val idForms =
            runCatchingCancellable {
                watchedIdForms(normalizedId, normalizedType)
            }.getOrDefault(setOf(normalizedId))
        val formKeys = (idForms.map { form -> cacheKey(form, normalizedType) } + key).toSet()

        // The mutex, the per-key removed stamps and the in-memory scrub all ride
        // [applyOverrideKeys] - the same rule a manual unmark uses, so the two
        // paths cannot disagree about what an unmark means.
        applyOverrideKeys(formKeys, now, watched = false)

        _watchedStateVersion.value = now

        Log.i(
            "WATCHED_REPO",
            "explicit unmark stamped: $key forms=${formKeys.size}"
        )
    }

    /**
     * When the viewer last explicitly UNMARKED one of [forms], or null.
     *
     * The removed-stamp map is the durable half of an unmark: it survives a
     * restart and a force-stop, and it is the one record a tracker leg's stale
     * "finished" tally cannot overwrite (spec 2026-12-11, CW unmark F3). Read by
     * the Continue Watching admission, so an explicit unmark wins over a leg
     * that still counts the cleared episodes as watched.
     */
    fun explicitlyUnmarkedAt(
        forms: Collection<String>,
        type: String
    ): Long? {
        if (forms.isEmpty()) return null
        val removed =
            readOverrideStamps(KEY_OVERRIDE_REMOVED)
        if (removed.isEmpty()) return null
        return forms
            .mapNotNull { form ->
                removed
                    .entries
                    .firstOrNull { entry ->
                        entry.key ==
                            cacheKey(form.trim(), type)
                    }
                    ?.value
            }
            .maxOrNull()
    }

    /**
     * Long-press "Mark as Watched": writes a persistent local override so
     * the poster badge shows immediately and survives restarts/remote
     * refreshes. Key format matches the rest of the watched pipeline
     * ("{normalizedType}::{id}"). When SIMKL is connected, the mark is
     * ALSO pushed to the user's Simkl history — movies directly, series
     * as a whole show (Simkl auto-fills every episode). Push failures
     * are logged and never block the local mark.
     */
    suspend fun markWatchedLocal(
        id: String,
        type: String,
        title: String? = null,
        posterUrl: String? = null,
        profileId: String? = null
    ): List<PendingTrackerMarksDrain.MarkLegOutcome> {
        val normalizedId =
            id.trim()

        if (
            normalizedId.isBlank()
        ) {
            return emptyList()
        }

        // Batch H2: a press captured a profile; if the viewer switched before
        // this write ran, never land it in the incoming profile.
        val capturedProfile = profileId?.trim()?.takeIf { it.isNotBlank() }
        val activeProfile = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id.orEmpty()
        if (capturedProfile != null && activeProfile.isNotBlank() && activeProfile != capturedProfile) {
            return emptyList()
        }

        val normalizedType =
            normalizeType(
                type
            )

        val key =
            cacheKey(
                normalizedId,
                normalizedType
            )

        val now =
            System.currentTimeMillis()

        // 1. Instant: the id the user pressed, stored before any twin
        // resolution so the badge flips without waiting on a request.
        applyOverrideKeys(setOf(key), now, watched = true)

        // 2. Best-effort: the same title's OTHER id flavor. A TMDB-keyed badge
        // and an IMDB-keyed badge for one title used to disagree - the mark
        // only "took" on the surface it was made from - and unmarking it on
        // the other surface removed a key that was never written.
        val idForms = runCatchingCancellable {
            watchedIdForms(normalizedId, normalizedType)
        }.getOrDefault(setOf(normalizedId))
        val formKeys = idForms
            .map { form -> cacheKey(form, normalizedType) }
            .filter { formKey -> formKey != key }
            .toSet()

        applyOverrideKeys(formKeys, now, watched = true)

        val parents = (idForms + normalizedId).distinct().toList()
        val markProfileId = profileId?.trim()?.takeIf { it.isNotBlank() }
            ?: com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id.orEmpty()
        val markMeta = if (title.isNullOrBlank() || normalizedType == "series") {
            runCatchingCancellable {
                tmdbRepository.fetchEnrichedMetaCached(
                    imdbId = normalizedId,
                    type = normalizedType,
                    full = false
                )
            }.getOrNull()
        } else {
            null
        }
        val resolvedMarkTitle = title?.trim()?.takeIf { it.isNotBlank() }
            ?: markMeta?.title?.takeIf { it.isNotBlank() }
            ?: markMeta?.name?.takeIf { it.isNotBlank() }
        val resolvedMarkPoster = posterUrl?.takeIf { it.isNotBlank() }
            ?: markMeta?.posterPath?.let {
                com.kennyb1201.kbstream.data.tmdb.TmdbRepository.POSTER_BASE + it
            }

        // Batch H5: a whole-title mark writes a completed history row, not an
        // override only. Stats / Year / Because-You-Watched / next-up then see
        // a poster-marked title exactly like a Detail-marked one, and re-marking
        // keeps the first completion stamp (rewatch preservation). The row is
        // a real completion (markedWatched = false) so the Stats/Year reads do
        // not exclude the title the viewer just marked; an existing real watch
        // is never erased or duplicated by the marker.
        runCatchingCancellable {
            val markerId = "mark:$normalizedType:$normalizedId"
            val existing = historyDao.getById(markerId)
            val completed = historyDao.getCompletedForParents(parents)
            val hasRealCompletion = completed.any { row ->
                row.id != markerId && !row.markedWatched
            }
            if (existing != null || !hasRealCompletion) {
                val markTitle = resolvedMarkTitle
                    ?.takeIf { it.isNotBlank() }
                    ?: existing?.name?.trim().orEmpty().ifBlank { normalizedId }
                val row = WatchHistoryEntity(
                    id = markerId,
                    parentId = normalizedId,
                    type = normalizedType,
                    name = markTitle,
                    poster = resolvedMarkPoster,
                    streamUrl = null,
                    positionMs = 0L,
                    durationMs = 1L,
                    updatedAt = now,
                    isCompleted = true,
                    completedAt = existing?.completedAt ?: now,
                    markedWatched = false
                )
                historyDao.upsert(row)
                if (markProfileId.isNotBlank()) {
                    com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueueHistory(row, markProfileId)
                } else {
                    com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueueHistory(row)
                }
            }
        }.onFailure { e ->
            Log.e("WATCHED_REPO", "whole-title history mark failed for $key", e)
        }

        // 2b. A title marked watched has nothing left to resume: drop its
        // local in-progress history rows - and their cloud copies - so the
        // Continue Watching card and its progress bar cannot outlive the
        // checkmark. Every surface's whole-title "Mark as Watched" funnels
        // through here, so a mark made from Home, Search or a rail now
        // behaves like the Detail season/series marks already did (which is
        // why those two never showed the card, but the poster mark did).
        runCatchingCancellable {
            val parents = (idForms + normalizedId).toList()
            // The read and the delete are ONE transaction that returns the ids
            // it removed (see [WatchHistoryDao.removeResumeRowsForParentsReturningIds]).
            // Asking "which rows are gone" AFTER the delete was the unsafe
            // half: a completion that reused a resume row's id survives it as
            // the completed marker, and a tombstone filed for the row that
            // stays takes the watched state away from every other device. The
            // tombstone set is therefore the delete's own answer.
            val removedIds = historyDao.removeResumeRowsForParentsReturningIds(parents)

            if (removedIds.isNotEmpty()) {
                if (markProfileId.isNotBlank()) {
                    com.kennyb1201.kbstream.data.sync.SupabaseSync
                        .deleteHistoryRows(removedIds, markProfileId)
                } else {
                    com.kennyb1201.kbstream.data.sync.SupabaseSync
                        .deleteHistoryRows(removedIds)
                }

                Log.i(
                    "WATCHED_REPO",
                    "mark watched: ended ${removedIds.size} cloud resume row(s)"
                )
            }
        }.onFailure { e ->
            Log.e("WATCHED_REPO", "mark watched resume cleanup failed", e)
        }

        // Cross-device sync: push the mark immediately (last-write-wins).
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let { appContext ->
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueueWatched(
                com.kennyb1201.kbstream.data.cache.WatchedStatusEntity(
                    key = key,
                    imdbId = normalizedId,
                    mediaType = normalizedType,
                    isWatched = true,
                    updatedAt = now
                )
            )
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                appContext,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_WATCHED_OVERRIDES,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildWatchedOverrides(appContext)
            )
        }

        Log.i(
            "WATCHED_REPO",
            "Local watched override added: $key"
        )

        // Batch H6: park the whole-title mark per leg BEFORE sending, then
        // deliver it with the shared remove/mark outcome truth. A mark made
        // before a tracker is connected stays parked for that leg (including
        // the anime legs for an anime series) and lands on the next drain; a
        // failed push stays parked visibly instead of being log-only. A newer
        // mark also supersedes any parked removes for the same show so a late
        // unmark drain cannot delete it.
        runCatchingCancellable {
            PendingTrackerRemovesStore.clearForShow(context, parents)
            clearRemovalStampsForKeys(parents.map { form -> cacheKey(form, normalizedType) }.toSet())
        }.onFailure { e ->
            Log.w("WATCHED_REPO", "mark watched: clear unmark queue failed: ${e.message}")
        }

        val isAnime = normalizedType == "series" && runCatchingCancellable {
            com.kennyb1201.kbstream.data.player.AnimeDetect.isAnimeForLaunch(
                tmdbRepository,
                normalizedId,
                normalizedType
            )
        }.getOrDefault(false)
        val totalEpisodes = if (normalizedType == "series") {
            markMeta?.numberOfEpisodes?.takeIf { it > 0 } ?: runCatchingCancellable {
                tmdbRepository.fetchEnrichedMetaCached(
                    imdbId = normalizedId,
                    type = "series",
                    full = false
                )?.numberOfEpisodes?.takeIf { it > 0 }
            }.getOrNull()
        } else {
            null
        }
        val resolvedTmdbId = normalizedId.removePrefix("tmdb:").toIntOrNull()
            ?.takeIf { normalizedId.startsWith("tmdb:") }
            ?: idForms.firstNotNullOfOrNull { form ->
                form.removePrefix("tmdb:").toIntOrNull()
                    ?.takeIf { form.startsWith("tmdb:") }
            }
        val markTitle = resolvedMarkTitle
        val markLegs = buildList {
            add(TrackerMarkLeg.SIMKL)
            add(TrackerMarkLeg.MDBLIST)
            add(TrackerMarkLeg.TRAKT)
            add(TrackerMarkLeg.BINGECAT)
            if (isAnime) {
                add(TrackerMarkLeg.ANILIST)
                add(TrackerMarkLeg.KITSU)
                add(TrackerMarkLeg.MAL)
            }
        }
        val outcomes = ArrayList<PendingTrackerMarksDrain.MarkLegOutcome>(markLegs.size)
        for (leg in markLegs) {
            val entry = PendingTrackerMark(
                leg = leg.name,
                parentId = normalizedId,
                tmdbId = resolvedTmdbId,
                title = markTitle,
                mediaType = normalizedType,
                altIds = parents,
                season = 1,
                totalEpisodes = totalEpisodes,
                profileId = markProfileId,
                enqueuedAt = now
            )
            val result = runCatchingCancellable {
                PendingTrackerMarksDrain.parkAndDeliver(context, entry)
            }.getOrElse { e ->
                Log.e("WATCHED_REPO", "mark-watched ${leg.name} park failed for $key", e)
                PendingTrackerMarksStore.markAttempt(
                    context,
                    entry,
                    System.currentTimeMillis(),
                    e.javaClass.simpleName,
                    e.javaClass.simpleName
                )
                TrackerRemoveResult(TrackerRemoveOutcome.FAILED, e.javaClass.simpleName)
            }
            outcomes += PendingTrackerMarksDrain.MarkLegOutcome(
                leg = leg,
                outcome = result.outcome,
                detail = result.detail
            )
        }
        PendingTrackerMarksDrain.requestDrain(context)

        // The cached Simkl marker sets still describe the state BEFORE this
        // mark. Without dropping them a preload in the next 15 minutes keeps
        // resolving the title from that snapshot, and the tracker push above
        // (which rewrote the title's record) is exactly what makes the
        // snapshot wrong. Same reasoning for the unmark / partial paths.
        invalidateRemoteWatchSets()

        // The same push that makes the cached sets wrong also leaves the
        // Continue Watching feeds stale for a minute or more, and a manual
        // mark never travelled through a player - the only place that used to
        // signal Home. Without this the marked title's card sat on the rail
        // until the next incidental refresh (a Home ON_RESUME never fires for
        // in-app navigation). Fire-and-forget: Home re-merges immediately and
        // runs its feed-lag retry window.
        ContinueWatchingRefreshBus.requestRefresh()

        publishLauncherWatchNext()

        return outcomes
    }

    /**
     * Republish the active profile's Continue Watching rows to the TV
     * launcher after a local mark/unmark removed the resume rows they mirror.
     *
     * The launcher's Watch Next channel is fed from those rows, and a manual
     * mark never travels through a player - the one other place that used to
     * signal the launcher (see [com.kennyb1201.kbstream.data.history.PlaybackHistoryWriter.write]).
     * Left alone, an episode this device had just marked watched kept its
     * launcher card until the next playback save. Best-effort: a failed sync
     * must not fail the mark.
     */
    /** The Trakt repository for this repository's context, resolved per use. */
    private fun traktMarkRepository(): TraktRepository =
        TraktRepository.getInstance(context)

    private fun bingecatRepository(): BingeCatRepository =
        BingeCatRepository.getInstance(context)

    private suspend fun publishLauncherWatchNext() {
        runCatchingCancellable {
            WatchHistoryDatabase.withScopedDao(context) { dao ->
                TvLauncherPublisher.sync(context, dao.getResumeRowsForLauncher())
            }
        }
    }

    /**
     * Long-press "Mark as Watched" on a picker row (or a Continue Watching card)
     * that names specific episodes: marks exactly those episodes watched,
     * locally and on every connected tracker, without touching the rest of the
     * show.
     *
     * The whole-title [markWatchedLocal] is the wrong tool here - pushing a
     * series through it marks EVERY episode watched, which is not what
     * "I finished this one episode" means. Instead this writes the same
     * completed marker rows Detail's episode mark writes, drops the paused
     * resume rows (the progress records the Continue Watching card is drawn
     * from), and mirrors the mark to SIMKL / MDBList / Trakt / BingeCat so the
     * rail cannot be re-seeded with the episodes it just left.
     *
     * [episodes] is a batch on purpose: the player's episode menu marks a
     * previous run, a season or a whole series in one press (spec 2026-11-13),
     * and a per-episode call would repeat the tracker fan-out once per episode.
     * The single-episode form below is the same write with a batch of one.
     */
    suspend fun markEpisodesWatchedLocal(
        id: String,
        type: String,
        season: Int,
        episodes: List<Int>,
        episodeStreamIds: List<String> = emptyList(),
        showName: String = "",
        posterUrl: String? = null,
        tmdbId: Int? = null
    ) {
        val normalizedId =
            id.trim()

        val wanted =
            episodes
                .filter { it > 0 }
                .distinct()
                .sorted()

        if (normalizedId.isBlank() || season < 0 || wanted.isEmpty()) {
            return
        }

        val normalizedType =
            normalizeType(type)

        val now =
            System.currentTimeMillis()

        // Every id flavor this show is reachable under, so the resume-row
        // cleanup below finds a progress row written under the other one.
        val idForms =
            runCatchingCancellable {
                watchedIdForms(normalizedId, normalizedType)
            }.getOrDefault(setOf(normalizedId))

        val parents =
            (idForms + normalizedId).distinct()

        // 1. Local: one completed marker row keyed on the id the mark was
        // made from. This is the truth the next load re-derives the watched
        // keys from, and what keeps the badge after the resume row below is
        // deleted.
        val markerKeys =
            wanted.mapNotNull { episode ->
                WatchedEpisodeState.buildEpisodeKey(
                    parentId = normalizedId,
                    season = season,
                    episode = episode
                )?.let { key -> episode to key }
            }

        if (markerKeys.isNotEmpty()) {
            // Preserve the ORIGINAL completion stamp on a re-mark. This path
            // used to overwrite completedAt with now every time, so re-marking
            // a title - or a sync arriving with it - jumped it to the top of
            // "recently watched" and re-ordered the rail. The first time it was
            // completed is the fact; only the absence of one takes [now].
            // Read in one batch for the whole season mark.
            val existingCompletedAtByKey =
                runCatchingCancellable {
                    historyDao.getByIds(markerKeys.map { (_, key) -> key })
                }.getOrDefault(emptyList())
                    .mapNotNull { entity ->
                        entity.completedAt?.let { completedAt -> entity.id to completedAt }
                    }
                    .toMap()

            val rows =
                markerKeys.map { (episode, key) ->
                    WatchHistoryEntity(
                        id = key,
                        parentId = normalizedId,
                        type = "series",
                        name = showName,
                        poster = posterUrl,
                        streamUrl = null,
                        positionMs = 0L,
                        durationMs = 1L,
                        season = season,
                        episode = episode,
                        updatedAt = now,
                        isCompleted = true,
                        completedAt = existingCompletedAtByKey[key] ?: now,
                        // A MARK, not a watch: excluded from the Viewing Stats
                        // reads (see WatchHistoryEntity.markedWatched).
                        markedWatched = true
                    )
                }

            runCatchingCancellable {
                historyDao.upsertAll(rows)
            }.onSuccess {
                // A watched write, like every mark that goes through
                // [applyOverrideKeys] - this one writes marker rows of its
                // own instead, so it has to say so here. See
                // [WatchedWriteStamp]: the Upcoming rail's caught-up leg will
                // not trust a Simkl library blob minted before it.
                WatchedWriteStamp.record(
                    context = context,
                    at = now
                )

                rows.forEach { row ->
                    runCatching {
                        com.kennyb1201.kbstream.data.sync.SupabaseSync
                            .enqueueHistory(row)
                    }
                }
            }.onFailure { e ->
                Log.e(
                    "WATCHED_REPO",
                    "mark episodes watched marker failed s=$season eps=$wanted",
                    e
                )
            }
        }

        // 2. The episode's paused progress row has nothing left to resume.
        // Matched both by season/episode and by the stream id the player
        // keys progress on, because the two identities can disagree (an
        // add-on's numbering against TMDB's).
        runCatchingCancellable {
            val streamIds =
                episodeStreamIds
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()

            // Both identities removed in ONE transaction that returns the ids
            // that went (see [WatchHistoryDao.removeResumeRowsForEpisodeReturningIds]).
            // Only rows that are GONE locally may be tombstoned: a completed
            // marker that reused a resume row's id must keep its cloud copy -
            // and "gone" is the delete's own answer, not a read taken after it.
            //
            // The stream-id pass is separate from the per-episode one, the
            // same two passes Detail's season mark runs: a source's numbering
            // and TMDB's can disagree, so an episode's progress row may only be
            // findable by the stream id the player launched with.
            val removedIds = wanted.flatMap { markedEpisode ->
                historyDao.removeResumeRowsForEpisodeReturningIds(
                    parentIds = parents,
                    streamIds = emptyList(),
                    season = season,
                    episode = markedEpisode
                )
            }.toMutableSet()

            if (streamIds.isNotEmpty()) {
                // No row carries episode -1, so this call is the stream-id
                // identity alone.
                removedIds += historyDao.removeResumeRowsForEpisodeReturningIds(
                    parentIds = parents,
                    streamIds = streamIds,
                    season = season,
                    episode = -1
                )
            }

            if (removedIds.isNotEmpty()) {
                com.kennyb1201.kbstream.data.sync.SupabaseSync
                    .deleteHistoryRows(removedIds.toList())
            }
        }.onFailure { e ->
            Log.e(
                "WATCHED_REPO",
                "mark episodes watched resume cleanup failed s=$season eps=$wanted",
                e
            )
        }

        // 2a. Manual marks fan out to AniList/Kitsu/MAL through the progress
        // queue too (spec 2026-12-16, F2.4), gated on the same anime test the
        // player legs use so a live-action title with a matching name writes
        // nothing.
        runCatchingCancellable {
            val isAnime = com.kennyb1201.kbstream.data.player.AnimeDetect.isAnimeForLaunch(
                tmdbRepository,
                normalizedId,
                normalizedType
            )
            if (isAnime) {
                com.kennyb1201.kbstream.data.anime.AnimeProgressFanout.recordEpisodes(
                    context = context,
                    showTitle = showName,
                    season = season,
                    episodes = wanted,
                    isAnime = true
                )
            }
        }.onFailure { e ->
            Log.w("WATCHED_REPO", "anime mark fanout failed: ${e.message}")
        }

        // 2b. A newer explicit mark supersedes older unmark state for these
        // episodes: clear the show's explicit-unmark stamp and shrink or drop
        // parked removes covering the re-marked episodes, so a late drain
        // cannot delete the fresh mark.
        runCatchingCancellable {
            val showForms = (idForms + normalizedId).distinct()
            clearRemovalStampsForKeys(showForms.map { form -> cacheKey(form, normalizedType) }.toSet())
            PendingTrackerRemovesStore.clearCoveredEpisodes(
                context = context,
                showKeys = showForms,
                season = season,
                episodes = wanted
            )
        }.onFailure { e ->
            Log.e("WATCHED_REPO", "mark episodes watched: clear unmark state failed", e)
        }

        // 3. Trackers. The paused playback session is what the remote
        // Continue Watching rail is fed from, so an explicit mark has to
        // close that episode's session whatever its progress.
        val imdbForm =
            idForms.firstOrNull { it.startsWith("tt") }

        val resolvedTmdbId =
            tmdbId
                ?: idForms.firstNotNullOfOrNull { form ->
                    form.removePrefix("tmdb:")
                        .toIntOrNull()
                        ?.takeIf { form.startsWith("tmdb:") }
                }

        if (
            simklRepository.isConfigured() &&
            simklRepository.hasToken()
        ) {
            runCatchingCancellable {
                simklRepository.pushWatchedSeason(
                    showImdbId = imdbForm ?: normalizedId,
                    season = season,
                    episodes = wanted,
                    title = showName.takeIf { it.isNotBlank() },
                    tmdbId = resolvedTmdbId
                )
            }.onFailure { e ->
                Log.e(
                    "WATCHED_REPO",
                    "mark episodes watched simkl push failed s=$season eps=$wanted",
                    e
                )
            }

            runCatchingCancellable {
                simklRepository.deletePlaybackSessionsForParent(
                    parentId = normalizedId,
                    title = showName.takeIf { it.isNotBlank() },
                    seasonsEpisodes =
                        wanted.map { markedEpisode -> season to markedEpisode }.toSet()
                )
            }.onFailure { e ->
                Log.e(
                    "WATCHED_REPO",
                    "mark episodes watched simkl session cleanup failed s=$season eps=$wanted",
                    e
                )
            }
        }

        if (MdbListClient.isConfigured(context)) {
            runCatchingCancellable {
                MdbListClient.pushWatchedEpisodes(
                    context,
                    imdbId = imdbForm,
                    tmdbId = resolvedTmdbId,
                    season = season,
                    episodes = wanted
                )
            }.onFailure { e ->
                Log.e(
                    "WATCHED_REPO",
                    "mark episodes watched mdblist push failed s=$season eps=$wanted",
                    e
                )
            }
        }

        if (traktMarkRepository().isConfigured() && traktMarkRepository().hasToken()) {
            runCatchingCancellable {
                wanted.forEach { markedEpisode ->
                    traktMarkRepository().pushWatchedEpisode(
                        showId = imdbForm ?: normalizedId,
                        season = season,
                        episode = markedEpisode,
                        tmdbId = resolvedTmdbId
                    )
                }
            }.onFailure { e ->
                Log.e(
                    "WATCHED_REPO",
                    "mark episodes watched trakt push failed s=$season eps=$wanted",
                    e
                )
            }
        }

        // BingeCat's episode leg, beside the three above and one batch for this
        // mark. The mark's own id forms are what it is told about, so a
        // TMDB-keyed mark still resolves when the session carried no IMDb id.
        runCatchingCancellable {
            bingecatRepository().pushWatchedEpisodes(
                showImdbId = imdbForm ?: normalizedId,
                season = season,
                episodes = wanted,
                title = showName.takeIf { it.isNotBlank() },
                tmdbId = resolvedTmdbId
            )
        }.onFailure { e ->
            Log.e(
                "WATCHED_REPO",
                "mark episodes watched BingeCat push failed s=$season eps=$wanted",
                e
            )
        }

        _watchedStateVersion.value = now
        invalidateRemoteWatchSets()

        // The badge bus, which this write alone never spoke to. Every other
        // local write in this file announces its result ([markPartiallyWatchedLocal]
        // two functions down, [markUnwatchedLocal] below), so an episode marked
        // from the episode list or a season mark left the tile it was marked
        // FROM - a Continue Watching card, a Search result, a Detail poster -
        // painting the badge it had before the mark, while the marker itself
        // was already on disk: the eye appeared on the next marker preload, or
        // on nothing at all until the rails were rebuilt.
        //
        // Announced through the same resolver the preload uses
        // ([resolveWithMergedRemoteSets]) rather than a hand-rolled flag: the
        // answer for a series is "the override / tracker sets, then Simkl, then
        // MDBList, then local history", and repeating that rule here is how the
        // two would drift. It is written to the cache and the disk row as well,
        // exactly as a preload would, so the next preload inside this entry's
        // TTL reads what the bus just announced instead of the pre-write row.
        val resolvedForms =
            runCatchingCancellable {
                resolveWithMergedRemoteSets(
                    items = parents.map { form -> form to normalizedType },
                    now = now
                )
            }.getOrDefault(emptyList())

        if (resolvedForms.isNotEmpty()) {
            runCatchingCancellable {
                persistResolvedEntities(resolvedForms, now)
            }
            resolvedForms.forEach { entity ->
                WatchStateBus.notifyChanged(
                    watchedKey = entity.key,
                    isWatched = entity.isWatched,
                    isPartiallyWatched =
                        entity.isPartiallyWatched && !entity.isWatched
                )
            }
        }

        // Same signal as [markWatchedLocal]: this episode's mark was pushed to
        // the trackers, so Home must re-merge Continue Watching now. The CW
        // card's own call keeps its local dismissal and inline rebuild; the
        // bus adds the feed-lag retry window that rebuild alone did not have.
        ContinueWatchingRefreshBus.requestRefresh()

        publishLauncherWatchNext()
    }

    /**
     * The single-episode form of [markEpisodesWatchedLocal]: a batch of one.
     *
     * Kept as its own entry point because it is what the Continue Watching
     * card marks, and its call sites should not have to spell out the batch.
     */
    suspend fun markEpisodeWatchedLocal(
        id: String,
        type: String,
        season: Int,
        episode: Int,
        episodeStreamId: String? = null,
        showName: String = "",
        posterUrl: String? = null,
        tmdbId: Int? = null
    ) = markEpisodesWatchedLocal(
        id = id,
        type = type,
        season = season,
        episodes = listOf(episode),
        episodeStreamIds = listOfNotNull(episodeStreamId?.takeIf { it.isNotBlank() }),
        showName = showName,
        posterUrl = posterUrl,
        tmdbId = tmdbId
    )

    /**
     * The clear direction of [markEpisodesWatchedLocal]: un-marks exactly these
     * episodes of one season, locally and on every connected tracker.
     *
     * Added for the player's episode menu (spec 2026-11-13), whose season and
     * series rows clear a whole scope. Both directions therefore run through
     * this one class: the player carries no watch writer of its own, exactly as
     * the mark direction never had one either.
     *
     * What this does NOT do is the whole-show rewrite Detail's unmark runs when
     * the title carried a manual whole-show mark: the override is cleared here,
     * and the per-episode removals go out to the four trackers, but the
     * tracker's own show-level "completed" record is left to the next sync
     * rather than re-pushed as a season map.
     */
    suspend fun markEpisodesUnwatchedLocal(
        id: String,
        type: String,
        season: Int,
        episodes: List<Int>,
        showName: String = "",
        tmdbId: Int? = null
    ) {
        val normalizedId =
            id.trim()

        val wanted =
            episodes
                .filter { it > 0 }
                .distinct()
                .sorted()

        if (normalizedId.isBlank() || season < 0 || wanted.isEmpty()) {
            return
        }

        val normalizedType =
            normalizeType(type)

        val now =
            System.currentTimeMillis()

        val idForms =
            runCatchingCancellable {
                watchedIdForms(normalizedId, normalizedType)
            }.getOrDefault(setOf(normalizedId))

        val parents =
            (idForms + normalizedId).distinct()

        // 1. Local: every row the cleared episodes own goes - the completed
        // marker AND the resume row, because a resume row a few minutes shy of
        // the end re-reads as watched the moment anything looks at progress.
        //
        // The rows are captured first and their ids published as tombstones
        // BEFORE the delete, the same pair whole-show unmark runs (spec
        // 2026-12-11, CW unmark F1). The old path deleted by query with no
        // tombstone, so the cloud copy of episodes 2-4 came back on the next
        // pull and the show stayed finished - the field case, where a
        // force-stop did not help because the rows were never really gone.
        runCatchingCancellable {
            val removedIds = ArrayList<String>()
            wanted.forEach { episode ->
                removedIds += historyDao
                    .getForParentsSeasonEpisode(
                        parentIds = parents,
                        season = season,
                        episode = episode
                    )
                    .map { row -> row.id }
            }
            val distinctRemovedIds = removedIds.distinct()
            if (distinctRemovedIds.isNotEmpty()) {
                // Publish first, delete after: the tombstone is the durable
                // half, so a failed delete is repaired by the next pull.
                com.kennyb1201.kbstream.data.sync.SupabaseSync
                    .deleteHistoryRows(distinctRemovedIds)
                historyDao.deleteByIds(distinctRemovedIds)
            }
            Log.i(
                "WATCHED_REPO",
                "episode unmark: ended ${distinctRemovedIds.size} local row(s) s=$season eps=$wanted"
            )
        }.onFailure { e ->
            Log.e(
                "WATCHED_REPO",
                "mark episodes unwatched delete failed s=$season eps=$wanted",
                e
            )
        }

        // 2. A whole-show manual mark no longer describes a show with an
        // episode cleared, so it goes with the row - on both id flavors, and
        // with the sync mirror [clearWatchedOverride] writes, or a pull puts
        // the checkmark straight back.
        //
        // F4 (2026-12-13): this also STAMPS the unmark, whether or not an
        // override existed. The stamp is what `explicitlyUnmarkedAt` answers
        // with, and a show the viewer has cleared must never be held off
        // Continue Watching by a tracker leg that still counts those episodes
        // as watched (F3). Clearing episodes of an unmarked show used to leave
        // no stamp at all, so the rail kept treating it as caught up.
        val hadWholeShowMark =
            runCatchingCancellable {
                val keys = localWatchedOverrideKeys()
                idForms.any { form -> cacheKey(form, normalizedType) in keys }
            }.getOrDefault(false)

        runCatchingCancellable {
            noteExplicitUnmark(normalizedId, normalizedType)
        }.onFailure { e ->
            Log.e(
                "WATCHED_REPO",
                "mark episodes unwatched override clear failed",
                e
            )
        }

        // 3. Trackers, the same four legs the mark fans out to. Every leg is
        // parked unconditionally before its request goes out: a failed,
        // unresolved, or not-yet-configured leg keeps an owed remove that the
        // drain delivers after a later connect.
        val imdbForm =
            idForms.firstOrNull { it.startsWith("tt") }

        val resolvedTmdbId =
            tmdbId
                ?: idForms.firstNotNullOfOrNull { form ->
                    form.removePrefix("tmdb:")
                        .toIntOrNull()
                        ?.takeIf { form.startsWith("tmdb:") }
                }

        val allForms = (idForms + normalizedId).distinct()
        val profileIdNow =
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id.orEmpty()

        fun parkEntry(
            leg: com.kennyb1201.kbstream.data.trackers.TrackerRemoveLeg,
            seasonValue: Int = season,
            episodesValue: List<Int> = wanted,
            kind: String = com.kennyb1201.kbstream.data.trackers.PendingTrackerRemove.KIND_REMOVE
        ): com.kennyb1201.kbstream.data.trackers.PendingTrackerRemove {
            val entry =
                com.kennyb1201.kbstream.data.trackers.PendingTrackerRemove(
                    leg = leg.name,
                    showId = imdbForm ?: normalizedId,
                    tmdbId = resolvedTmdbId,
                    title = showName.takeIf { it.isNotBlank() },
                    season = seasonValue,
                    episodes = episodesValue,
                    mediaType = normalizedType,
                    altIds = allForms,
                    kind = kind,
                    profileId = profileIdNow,
                    enqueuedAt = now
                )
            com.kennyb1201.kbstream.data.trackers.PendingTrackerRemovesStore
                .enqueue(context, entry)
            return entry
        }

        val rewritten = hadWholeShowMark && rewriteTrackersAfterPartialUnmark(
            parentId = normalizedId,
            showTmdbId = resolvedTmdbId,
            title = showName,
            removed = wanted.map { episode -> season to episode }.toSet(),
            showType = normalizedType,
            idForms = allForms
        )
        if (rewritten) {
            PendingTrackerRemovesDrain.requestDrain(context)
        } else {
            val simklParked = parkEntry(com.kennyb1201.kbstream.data.trackers.TrackerRemoveLeg.SIMKL)
            val simklResult = if (simklRepository.isConfigured() && simklRepository.hasToken()) {
                runCatchingCancellable {
                    simklRepository.removeWatchedSeason(
                        showImdbId = imdbForm ?: normalizedId,
                        season = season,
                        episodes = wanted,
                        title = showName.takeIf { it.isNotBlank() },
                        tmdbId = resolvedTmdbId
                    )
                }.onFailure { e ->
                    Log.e("WATCHED_REPO", "mark episodes unwatched simkl failed s=$season eps=$wanted", e)
                }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
            } else {
                TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
            }
            applyRemoveOutcome(context, simklParked, simklResult, "simkl s=$season eps=$wanted")

            val mdbParked = parkEntry(com.kennyb1201.kbstream.data.trackers.TrackerRemoveLeg.MDBLIST)
            val mdbResult = if (MdbListClient.isConfigured(context)) {
                runCatchingCancellable {
                    MdbListClient.removeWatchedEpisodes(
                        context,
                        imdbId = imdbForm,
                        tmdbId = resolvedTmdbId,
                        season = season,
                        episodes = wanted
                    )
                }.onFailure { e ->
                    Log.e("WATCHED_REPO", "mark episodes unwatched mdblist failed s=$season eps=$wanted", e)
                }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
            } else {
                TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
            }
            applyRemoveOutcome(context, mdbParked, mdbResult, "mdblist s=$season eps=$wanted")

            val traktParked = parkEntry(com.kennyb1201.kbstream.data.trackers.TrackerRemoveLeg.TRAKT)
            val traktResult = if (traktMarkRepository().isConfigured() && traktMarkRepository().hasToken()) {
                runCatchingCancellable {
                    var worst: TrackerRemoveResult? = null
                    wanted.forEach { episode ->
                        val result = traktMarkRepository().removeWatchedEpisode(
                            showId = imdbForm ?: normalizedId,
                            season = season,
                            episode = episode,
                            tmdbId = resolvedTmdbId
                        )
                        if (!result.isLanded && worst == null) worst = result
                    }
                    worst ?: TrackerRemoveResult(TrackerRemoveOutcome.LANDED)
                }.onFailure { e ->
                    Log.e("WATCHED_REPO", "mark episodes unwatched trakt failed s=$season eps=$wanted", e)
                }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
            } else {
                TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
            }
            applyRemoveOutcome(context, traktParked, traktResult, "trakt s=$season eps=$wanted")

            val bingeCatParked = parkEntry(com.kennyb1201.kbstream.data.trackers.TrackerRemoveLeg.BINGECAT)
            val bingeCat = bingecatRepository()
            // Purge queued completion adds covered by this unmark at issue time,
            // before the leg gate or request: a queued add must not replay after
            // the viewer unmarked, whatever the remove answers.
            bingeCat.purgePendingHistoryForRemove(
                mediaType = normalizedType,
                imdbId = imdbForm ?: normalizedId,
                tmdbId = resolvedTmdbId,
                season = season,
                episodes = wanted,
                wholeTitle = false
            )
            val bingeCatResult = if (bingeCat.isConfigured() && bingeCat.hasToken() && bingeCat.mappedProfileId() != null) {
                runCatchingCancellable {
                    bingeCat.removeWatchedEpisodes(
                        showImdbId = imdbForm ?: normalizedId,
                        season = season,
                        episodes = wanted,
                        tmdbId = resolvedTmdbId
                    )
                }.onFailure { e ->
                    Log.e("WATCHED_REPO", "mark episodes unwatched BingeCat failed s=$season eps=$wanted", e)
                }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
            } else {
                TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
            }
            applyRemoveOutcome(context, bingeCatParked, bingeCatResult, "bingecat s=$season eps=$wanted")

            PendingTrackerRemovesDrain.requestDrain(context)
        }

        // 3b. Manual unmark lowers or removes anime progress on the same
        // season entry (spec 2026-12-16, F2.4). Remaining progress is the
        // highest still-watched episode of this season in local rows, or 0.
        runCatchingCancellable {
            val isAnime = com.kennyb1201.kbstream.data.player.AnimeDetect.isAnimeForLaunch(
                tmdbRepository,
                normalizedId,
                normalizedType
            )
            if (isAnime) {
                val remainingProgress = historyDao.getCompletedForParents(parents)
                    .filter { row ->
                        row.season == season &&
                            row.episode != null &&
                            row.episode !in wanted
                    }
                    .mapNotNull { row -> row.episode }
                    .maxOrNull() ?: 0
                com.kennyb1201.kbstream.data.anime.AnimeProgressFanout.removeEpisodes(
                    context = context,
                    showTitle = showName,
                    season = season,
                    remainingProgress = remainingProgress,
                    isAnime = true
                )
            }
        }.onFailure { e ->
            Log.w("WATCHED_REPO", "anime unmark fanout failed: ${e.message}")
        }

        // 4. Anything still watched keeps the title started-but-unfinished, so
        // the poster shows the eye instead of the completed checkmark.
        val stillWatched =
            runCatchingCancellable {
                historyDao.getCompletedForParents(parents).any { row ->
                    val rowSeason = row.season
                    val rowEpisode = row.episode
                    rowSeason != null &&
                        rowEpisode != null &&
                        !(rowSeason == season && rowEpisode in wanted)
                }
            }.getOrDefault(false)

        if (stillWatched) {
            runCatchingCancellable {
                markPartiallyWatchedLocal(normalizedId, normalizedType)
            }.onFailure { e ->
                Log.e(
                    "WATCHED_REPO",
                    "mark episodes unwatched partial failed",
                    e
                )
            }
        }

        WatchedWriteStamp.record(
            context = context,
            at = now
        )
        _watchedStateVersion.value = now
        invalidateRemoteWatchSets()

        // 5. Announce the clear through the same resolver the mark uses, so a
        // tile the viewer came FROM repaints to the state the rows now show.
        val resolvedForms =
            runCatchingCancellable {
                resolveWithMergedRemoteSets(
                    items = parents.map { form -> form to normalizedType },
                    now = now
                )
            }.getOrDefault(emptyList())

        if (resolvedForms.isNotEmpty()) {
            runCatchingCancellable {
                persistResolvedEntities(resolvedForms, now)
            }
            resolvedForms.forEach { entity ->
                WatchStateBus.notifyChanged(
                    watchedKey = entity.key,
                    isWatched = entity.isWatched,
                    isPartiallyWatched =
                        entity.isPartiallyWatched && !entity.isWatched
                )
            }
        }

        ContinueWatchingRefreshBus.requestRefresh()

        publishLauncherWatchNext()
    }

    /**
     * After PART of a series is unmarked: the title is no longer completed but
     * still has watched episodes, so it must resolve as started-but-unfinished
     * - the eye badge - instead of keeping the completed checkmark.
     *
     * Why a dedicated call: the checkmark came from a manual whole-show
     * override PLUS Simkl's cached "completed shows" snapshot. Clearing the
     * override alone left both the snapshot and the on-disk per-key row still
     * saying "watched", so the poster kept its checkmark until the remote-set
     * TTL expired - and the eye never appeared, because nothing had ever
     * recorded "started". This drops every completed trace for the title across
     * both id flavors, records the partial state in memory AND on disk, and
     * wakes the badge listeners.
     */
    suspend fun markPartiallyWatchedLocal(
        id: String,
        type: String
    ) {
        val normalizedId = id.trim()
        if (normalizedId.isBlank()) return

        val normalizedType = normalizeType(type)
        if (normalizedType != "series") return

        val key = cacheKey(normalizedId, normalizedType)
        val now = System.currentTimeMillis()

        val idForms = runCatchingCancellable { watchedIdForms(normalizedId, normalizedType) }
            .getOrDefault(setOf(normalizedId))
        val formKeys = (idForms.map { form -> cacheKey(form, normalizedType) } + key).toSet()
        val scrubForms = idForms + normalizedId

        // 1. The manual "Mark as Watched" override is what painted the
        // checkmark; leaving it behind would flip the badge straight back on.
        // Through [applyOverrideKeys], not a bare prefs write: the removal has
        // to take the override mutex (a bare write raced the sync applier's own
        // read-modify-write) and stamp the key, or the next pull re-adds the
        // override from the cloud and the checkmark returns.
        applyOverrideKeys(formKeys, now, watched = false)

        // 2. In memory: not completed, but started - and scrub every trace of
        // "completed" so the stale snapshot cannot resurrect the checkmark.
        val partialImdbForms = scrubForms.filter { form -> form.startsWith("tt") }.toSet()
        val partialTmdbForms = scrubForms.filter { form -> form.startsWith("tmdb:") }.toSet()

        cacheMutex.withLock {
            formKeys.forEach { formKey ->
                cache[formKey] =
                    now to WatchedCacheEntry(
                        isWatched = false,
                        isPartiallyWatched = true
                    )
            }

            completedMovieKeys =
                completedMovieKeys
                    .filterNot { entry ->
                        scrubForms.any { form -> entry == form || entry == "imdb:$form" }
                    }
                    .toSet()

            completedShowImdbIds = completedShowImdbIds - scrubForms
            completedShowTmdbKeys = completedShowTmdbKeys - scrubForms

            partialShowImdbIds = partialShowImdbIds + partialImdbForms
            partialShowTmdbKeys = partialShowTmdbKeys + partialTmdbForms
        }

        // 3. On disk: the per-key row a cold start reads. The old completed row
        // would otherwise still be inside its TTL and repaint the checkmark.
        val diskRows = formKeys.map { formKey ->
            WatchedStatusEntity(
                key = formKey,
                imdbId = formKey.substringAfter("::"),
                mediaType = normalizedType,
                isWatched = false,
                isPartiallyWatched = true,
                updatedAt = now
            )
        }

        try {
            watchedStatusDao.upsertAll(diskRows)
        } catch (e: Exception) {
            Log.e("WATCHED_REPO", "partial state write failed for $key", e)
        }

        _watchedStateVersion.value = now

        formKeys.forEach { formKey ->
            // Resolved state is "eye", not "unwatched": announcing plain
            // false here made every collector drop the partial flag and the
            // poster lost the eye the unmark had just given it.
            WatchStateBus.notifyChanged(
                watchedKey = formKey,
                isWatched = false,
                isPartiallyWatched = true
            )
        }

        // 4. Cross-device: the partial flag travels with the watched rows, and
        // the override removal with the prefs blob.
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let { appContext ->
            diskRows.forEach { row ->
                com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueueWatched(row)
            }
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                appContext,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_WATCHED_OVERRIDES,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildWatchedOverrides(appContext)
            )
        }

        Log.i("WATCHED_REPO", "Local partially-watched state set: $key")

        // The sets this path scrubbed in memory are re-read from the server
        // on the next refresh - but only if the cached copy is marked stale;
        // otherwise the completed set it was scrubbed from comes straight
        // back and the checkmark with it.
        invalidateRemoteWatchSets()
    }

    /**
     * Long-press "Mark as Unwatched": the mirror of [markWatchedLocal].
     * Removes the local watched override so the badge clears immediately and
     * stays cleared, wipes every local cache that could re-seed the watched
     * state, and - when SIMKL is connected - DELETEs the title from the
     * user's Simkl history (movies directly, series as a whole show). Delete
     * failures are logged and never block the local unmark.
     */
    suspend fun markUnwatchedLocal(
        id: String,
        type: String,
        profileId: String? = null
    ) {
        val normalizedId =
            id.trim()

        if (
            normalizedId.isBlank()
        ) {
            return
        }

        // Batch H2: a press captured a profile; if the viewer switched before
        // this write ran, never land it in the incoming profile.
        val capturedProfile = profileId?.trim()?.takeIf { it.isNotBlank() }
        val activeProfile = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id.orEmpty()
        if (capturedProfile != null && activeProfile.isNotBlank() && activeProfile != capturedProfile) {
            return
        }

        val normalizedType =
            normalizeType(
                type
            )

        val key =
            cacheKey(
                normalizedId,
                normalizedType
            )

        val now =
            System.currentTimeMillis()

        // 1. Drop the manual watched override (the thing "Mark as Watched"
        // wrote). Leaving it in place would make every later resolution flip
        // the badge straight back on. Applied first, for the id the user
        // pressed, so the badge clears without waiting on twin resolution.
        applyOverrideKeys(setOf(key), now, watched = false)

        // 2. Then every other id flavor this title is reachable by -
        // unmarking from one surface used to remove a key that was never
        // written and leave the badge on for the other.
        val idForms = runCatchingCancellable {
            watchedIdForms(normalizedId, normalizedType)
        }.getOrDefault(setOf(normalizedId))
        val formKeys = (idForms.map { form -> cacheKey(form, normalizedType) } + key).toSet()

        applyOverrideKeys(formKeys, now, watched = false)

        // Batch H6: a newer explicit unmark supersedes a parked mark for the
        // same title, so a later mark drain cannot put the title back.
        runCatchingCancellable {
            PendingTrackerMarksStore.clearForShow(
                context,
                idForms + normalizedId,
                com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id
            )
        }

        // 2. Force the in-memory cache to false AND scrub the id out of the
        // in-memory SIMKL completed sets. If the id stayed in those sets, a
        // later remote-activity refresh could recompute this title as watched
        // again from the stale snapshot before Simkl's server state is
        // re-fetched.
        cacheMutex.withLock {
            formKeys.forEach { formKey ->
                cache[formKey] =
                    now to WatchedCacheEntry(
                        isWatched = false,
                        isPartiallyWatched = false
                    )
            }

            // Every id form of the title, not just the one that was passed in:
            // the remote sets carry both flavors, so an unmark by IMDB used to
            // leave the "tmdb:<n>" entry behind and a TMDB-keyed rail kept
            // painting the checkmark until the next refresh.
            val scrubForms = idForms + normalizedId

            when (
                normalizedType
            ) {
                "movie" ->
                    completedMovieKeys =
                        completedMovieKeys
                            .filterNot { entry ->
                                scrubForms.any { form ->
                                    entry == form || entry == "imdb:$form"
                                }
                            }
                            .toSet()

                "series" -> {
                    completedShowImdbIds =
                        completedShowImdbIds - scrubForms

                    partialShowImdbIds =
                        partialShowImdbIds - scrubForms

                    // Same scrub for the TMDB-keyed twins, or a later remote
                    // refresh would recompute this show as watched again.
                    completedShowTmdbKeys =
                        completedShowTmdbKeys - scrubForms

                    partialShowTmdbKeys =
                        partialShowTmdbKeys - scrubForms
                }
            }
        }

        // 2c. Drop the LOCAL playback record for the title. The manual
        // override is only one of the watched signals the resolver reads:
        // isMovieLocallyWatched() answers from the history row's progress, so
        // a film stopped a couple of minutes shy of the end re-resolved as
        // watched the moment anything re-read the history and the checkmark
        // came back. Movies have a single row; a series' rows all go, matching
        // removeWatchedShow's whole-show DELETE. Cloud copies of the rows are
        // deleted too, or the next pull re-inserts them and the state returns.
        runCatchingCancellable {
            val parents = (idForms + normalizedId).toList()
            val removedIds = ArrayList<String>()

            if (normalizedType == "movie") {
                parents.forEach { form ->
                    runCatchingCancellable { historyDao.getById(form) }
                        .getOrNull()
                        ?.let { row -> removedIds += row.id }
                    runCatchingCancellable { historyDao.getById("mark:movie:$form") }
                        .getOrNull()
                        ?.let { row -> removedIds += row.id }
                }
            } else {
                removedIds += historyDao
                    .getInProgressForParents(parents)
                    .map { it.id }
                removedIds += historyDao
                    .getCompletedForParents(parents)
                    .map { it.id }
            }

            val distinctRemovedIds = removedIds.distinct()
            if (distinctRemovedIds.isNotEmpty()) {
                // Publish BEFORE the local delete, deliberately the other way
                // round from the rows. The tombstone is the durable half of the
                // pair - the outbox survives process death - so this order
                // makes the pair repairable: a local delete that then fails
                // leaves rows whose cloud copy is already gone, and the pull's
                // tombstone (a newer stamp than the row it replaces) removes
                // them here too. The old order, local delete first, had nothing
                // to repair it with: the rows were gone with nothing queued to
                // say so, and the next pull put them all back.
                com.kennyb1201.kbstream.data.sync.SupabaseSync
                    .deleteHistoryRows(distinctRemovedIds)

                // Delete EXACTLY the rows whose tombstones were just filed -
                // for a movie its one row, for a series every resume and
                // completed row of the title. This used to delete
                // parent-scoped on the series path, which was broader than the
                // capture: a position tick or a completion that landed on the
                // same show between the read and the delete went from the
                // database without a tombstone, so the next pull re-inserted
                // it and the watched state came back. Deleting by id keeps the
                // "published first, deleted after" order this pair relies on
                // (see [com.kennyb1201.kbstream.data.history.HistoryDeleteTombstoneOrderContractTest])
                // while making the two halves name the same rows.
                historyDao.deleteByIds(distinctRemovedIds)

                Log.i(
                    "WATCHED_REPO",
                    "unmark: ended ${distinctRemovedIds.size} local history row(s)"
                )
            }
        }.onFailure { e ->
            Log.e(
                "WATCHED_REPO",
                "mark unwatched local-history cleanup failed for $key",
                e
            )
        }

        // 3. Delete the persisted Room cache row so a cold start / disk read
        // cannot re-seed the watched state from before the unmark.
        //
        // EVERY form key, not just the pressed one: unmarking from the IMDb-
        // flavored surface used to leave the TMDB-flavored row behind, and
        // preload reads those disk rows before resolution - so a cold start
        // inside CACHE_TTL_MS repainted the checkmark on the other rail. The
        // sibling markPartiallyWatchedLocal already writes all of them.
        try {
            formKeys.forEach { formKey ->
                watchedStatusDao.deleteByKey(formKey)
            }
        } catch (e: Exception) {
            Log.e(
                "WATCHED_REPO",
                "Failed to delete watched cache row for $key",
                e
            )
        }

        _watchedStateVersion.value =
            now

        WatchStateBus.notifyChanged(
            key,
            false
        )

        // Cross-device sync: push the unmark (isWatched=false wins by ts).
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let { appContext ->
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueueWatched(
                com.kennyb1201.kbstream.data.cache.WatchedStatusEntity(
                    key = key,
                    imdbId = normalizedId,
                    mediaType = normalizedType,
                    isWatched = false,
                    updatedAt = now
                )
            )
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                appContext,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_WATCHED_OVERRIDES,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildWatchedOverrides(appContext)
            )
        }

        Log.i(
            "WATCHED_REPO",
            "Local watched override removed: $key"
        )

        // 4. Whole-title removes are parked per leg before send, all four
        // legs unconditionally, and dropped only when that leg answers true.
        // An unconfigured leg keeps its parked entry so a later connect
        // delivers the remove: an explicit unmark beats a tracker connected
        // tomorrow.
        val allForms = (idForms + normalizedId).distinct()
        val imdbForm = idForms.firstOrNull { it.startsWith("tt") }
        val resolvedTmdbId = normalizedId.removePrefix("tmdb:").toIntOrNull()
            ?.takeIf { normalizedId.startsWith("tmdb:") }
            ?: idForms.firstNotNullOfOrNull { form ->
                form.removePrefix("tmdb:").toIntOrNull()?.takeIf { form.startsWith("tmdb:") }
            }
        val profileIdNow =
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id.orEmpty()

        fun parkWhole(leg: com.kennyb1201.kbstream.data.trackers.TrackerRemoveLeg):
            com.kennyb1201.kbstream.data.trackers.PendingTrackerRemove {
            val entry = com.kennyb1201.kbstream.data.trackers.PendingTrackerRemove(
                leg = leg.name,
                showId = imdbForm ?: normalizedId,
                tmdbId = resolvedTmdbId,
                title = null,
                season = 0,
                episodes = emptyList(),
                mediaType = normalizedType,
                altIds = allForms,
                profileId = profileIdNow,
                enqueuedAt = now
            )
            com.kennyb1201.kbstream.data.trackers.PendingTrackerRemovesStore.enqueue(context, entry)
            return entry
        }

        val simklWhole = parkWhole(com.kennyb1201.kbstream.data.trackers.TrackerRemoveLeg.SIMKL)
        val simklWholeResult = if (simklRepository.isConfigured() && simklRepository.hasToken()) {
            runCatchingCancellable {
                val result = when (normalizedType) {
                    "movie" -> simklRepository.removeWatchedMovie(
                        imdbId = normalizedId,
                        tmdbId = resolvedTmdbId
                    )
                    else -> simklRepository.removeWatchedShow(
                        showImdbId = imdbForm ?: normalizedId,
                        tmdbId = resolvedTmdbId
                    )
                }
                // removeWatched* rewrites the HISTORY, but the paused PLAYBACK
                // session survives it - and Simkl re-promotes a movie left at
                // ~95% straight back into the watched list from that open
                // session. Close every open session for the title as well.
                runCatchingCancellable {
                    simklRepository.deletePlaybackSessionsForParent(
                        parentId = normalizedId,
                        title = null,
                        seasonsEpisodes = null
                    )
                }.onFailure { e ->
                    Log.e("WATCHED_REPO", "SIMKL playback-session cleanup failed for $key", e)
                }
                result
            }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
        } else {
            TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        }
        applyRemoveOutcome(context, simklWhole, simklWholeResult, "simkl whole $key")

        val bingeWhole = parkWhole(com.kennyb1201.kbstream.data.trackers.TrackerRemoveLeg.BINGECAT)
        val bingecat = bingecatRepository()
        bingecat.purgePendingHistoryForRemove(
            mediaType = normalizedType,
            imdbId = imdbForm ?: normalizedId,
            tmdbId = resolvedTmdbId,
            season = 0,
            episodes = emptyList(),
            wholeTitle = true
        )
        val bingeWholeResult = if (bingecat.isConfigured() && bingecat.hasToken() && bingecat.mappedProfileId() != null) {
            runCatchingCancellable {
                when (normalizedType) {
                    "movie" -> bingecat.removeWatchedMovie(
                        imdbId = imdbForm ?: normalizedId,
                        tmdbId = resolvedTmdbId
                    )
                    else -> bingecat.removeWatchedShow(
                        showImdbId = imdbForm ?: normalizedId,
                        tmdbId = resolvedTmdbId
                    )
                }
            }.onFailure { e ->
                Log.e("WATCHED_REPO", "BingeCat remove-watched push failed for $key", e)
            }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
        } else {
            TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        }
        applyRemoveOutcome(context, bingeWhole, bingeWholeResult, "bingecat whole $key")

        val mdbWhole = parkWhole(com.kennyb1201.kbstream.data.trackers.TrackerRemoveLeg.MDBLIST)
        val mdbWholeResult = if (MdbListClient.isConfigured(context)) {
            runCatchingCancellable {
                when (normalizedType) {
                    "movie" -> MdbListClient.removeWatched(
                        context,
                        mediaType = "movie",
                        imdbId = imdbForm,
                        tmdbId = resolvedTmdbId
                    )
                    else -> MdbListClient.removeWatchedShow(
                        context,
                        imdbId = imdbForm,
                        tmdbId = resolvedTmdbId
                    )
                }
            }.onFailure { e ->
                Log.e("WATCHED_REPO", "MDBList remove-watched push failed for $key", e)
            }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
        } else {
            TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        }
        applyRemoveOutcome(context, mdbWhole, mdbWholeResult, "mdblist whole $key")

        val traktWhole = parkWhole(com.kennyb1201.kbstream.data.trackers.TrackerRemoveLeg.TRAKT)
        val traktWholeResult = if (traktMarkRepository().isConfigured() && traktMarkRepository().hasToken()) {
            runCatchingCancellable {
                when (normalizedType) {
                    "movie" -> traktMarkRepository().removeWatchedMovie(
                        parentId = imdbForm ?: normalizedId,
                        tmdbId = resolvedTmdbId
                    )
                    else -> traktMarkRepository().removeWatchedShow(
                        showId = imdbForm ?: normalizedId,
                        tmdbId = resolvedTmdbId
                    )
                }
            }.onFailure { e ->
                Log.e("WATCHED_REPO", "Trakt remove-watched push failed for $key", e)
            }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
        } else {
            TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        }
        applyRemoveOutcome(context, traktWhole, traktWholeResult, "trakt whole $key")

        PendingTrackerRemovesDrain.requestDrain(context)

        // Drop the cached Simkl marker sets so the next preload re-reads them
        // instead of resurrecting this title from the pre-unmark snapshot
        // (which is how an unmarked show kept its completed checkmark).
        invalidateRemoteWatchSets()

        // An unmark is symmetric: the title must return to Continue Watching
        // promptly, and the tracker removal lags the same way the mark's push
        // does. Signal Home here too.
        ContinueWatchingRefreshBus.requestRefresh()

        publishLauncherWatchNext()
    }

    /**
     * Batch D2: +trackers clear writes whole-title removes for every connected
     * tracker and consumes the same UnmarkSticks outcome truth as
     * [markUnwatchedLocal] - park first, only LANDED removes the entry, failed or
     * unconfigured legs stay parked with their outcome named. Unlike the unmark
     * press this touches no local history/prefs: the clear scope already did.
     *
     * [profileId] is the profile captured at press time, so a switch mid-clear
     * can never park or send a tracker write intended for the incoming profile.
     */
    suspend fun clearTrackerMirrorsForTitle(
        id: String,
        type: String,
        profileId: String
    ): List<TrackerClearLegResult> {
        val normalizedId = id.trim()
        if (normalizedId.isBlank()) return emptyList()
        val normalizedType = normalizeType(type)
        val idForms = runCatchingCancellable {
            watchedIdForms(normalizedId, normalizedType)
        }.getOrDefault(setOf(normalizedId))
        val allForms = (idForms + normalizedId).distinct()
        val imdbForm = allForms.firstOrNull { it.startsWith("tt") }
        val resolvedTmdbId = normalizedId.removePrefix("tmdb:").toIntOrNull()
            ?.takeIf { normalizedId.startsWith("tmdb:") }
            ?: allForms.firstNotNullOfOrNull { form ->
                form.removePrefix("tmdb:").toIntOrNull()?.takeIf { form.startsWith("tmdb:") }
            }
        val key = cacheKey(normalizedId, normalizedType)
        val now = System.currentTimeMillis()
        val pid = profileId.trim().ifBlank {
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id.orEmpty()
        }
        val outcomes = ArrayList<TrackerClearLegResult>(4)

        fun parkWhole(leg: TrackerRemoveLeg): PendingTrackerRemove {
            val entry = PendingTrackerRemove(
                leg = leg.name,
                showId = imdbForm ?: normalizedId,
                tmdbId = resolvedTmdbId,
                title = null,
                season = 0,
                episodes = emptyList(),
                mediaType = normalizedType,
                altIds = allForms,
                profileId = pid,
                enqueuedAt = now
            )
            PendingTrackerRemovesStore.enqueue(context, entry)
            return entry
        }

        fun finish(
            leg: TrackerRemoveLeg,
            parked: PendingTrackerRemove,
            result: TrackerRemoveResult,
            label: String
        ) {
            applyRemoveOutcome(context, parked, result, label)
            outcomes += TrackerClearLegResult(leg, result.outcome, result.detail)
        }

        val simklParked = parkWhole(TrackerRemoveLeg.SIMKL)
        val simklResult = if (simklRepository.isConfigured() && simklRepository.hasToken()) {
            runCatchingCancellable {
                val result = when (normalizedType) {
                    "movie" -> simklRepository.removeWatchedMovie(
                        imdbId = normalizedId,
                        tmdbId = resolvedTmdbId
                    )
                    else -> simklRepository.removeWatchedShow(
                        showImdbId = imdbForm ?: normalizedId,
                        tmdbId = resolvedTmdbId
                    )
                }
                runCatchingCancellable {
                    simklRepository.deletePlaybackSessionsForParent(
                        parentId = normalizedId,
                        title = null,
                        seasonsEpisodes = null
                    )
                }
                result
            }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
        } else {
            TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        }
        finish(TrackerRemoveLeg.SIMKL, simklParked, simklResult, "clear-trackers simkl $key")

        val bingecat = bingecatRepository()
        runCatchingCancellable {
            bingecat.purgePendingHistoryForRemove(
                mediaType = normalizedType,
                imdbId = imdbForm ?: normalizedId,
                tmdbId = resolvedTmdbId,
                season = 0,
                episodes = emptyList(),
                wholeTitle = true
            )
        }
        val bingeParked = parkWhole(TrackerRemoveLeg.BINGECAT)
        val bingeResult = if (
            bingecat.isConfigured() && bingecat.hasToken() && bingecat.mappedProfileId() != null
        ) {
            runCatchingCancellable {
                when (normalizedType) {
                    "movie" -> bingecat.removeWatchedMovie(
                        imdbId = imdbForm ?: normalizedId,
                        tmdbId = resolvedTmdbId
                    )
                    else -> bingecat.removeWatchedShow(
                        showImdbId = imdbForm ?: normalizedId,
                        tmdbId = resolvedTmdbId
                    )
                }
            }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
        } else {
            TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        }
        finish(TrackerRemoveLeg.BINGECAT, bingeParked, bingeResult, "clear-trackers bingecat $key")

        val mdbParked = parkWhole(TrackerRemoveLeg.MDBLIST)
        val mdbResult = if (MdbListClient.isConfigured(context)) {
            runCatchingCancellable {
                when (normalizedType) {
                    "movie" -> MdbListClient.removeWatched(
                        context,
                        mediaType = "movie",
                        imdbId = imdbForm,
                        tmdbId = resolvedTmdbId
                    )
                    else -> MdbListClient.removeWatchedShow(
                        context,
                        imdbId = imdbForm,
                        tmdbId = resolvedTmdbId
                    )
                }
            }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
        } else {
            TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        }
        finish(TrackerRemoveLeg.MDBLIST, mdbParked, mdbResult, "clear-trackers mdblist $key")

        val traktParked = parkWhole(TrackerRemoveLeg.TRAKT)
        val traktResult = if (
            traktMarkRepository().isConfigured() && traktMarkRepository().hasToken()
        ) {
            runCatchingCancellable {
                when (normalizedType) {
                    "movie" -> traktMarkRepository().removeWatchedMovie(
                        parentId = imdbForm ?: normalizedId,
                        tmdbId = resolvedTmdbId
                    )
                    else -> traktMarkRepository().removeWatchedShow(
                        showId = imdbForm ?: normalizedId,
                        tmdbId = resolvedTmdbId
                    )
                }
            }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
        } else {
            TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        }
        finish(TrackerRemoveLeg.TRAKT, traktParked, traktResult, "clear-trackers trakt $key")

        return outcomes
    }

    /**
     * Drops the manual whole-title watched override WITHOUT touching the
     * trackers, and reports whether one was actually stored.
     *
     * Called when part of a manually marked title is unmarked (one episode,
     * one season): the user is saying the title is not fully watched, so a
     * leftover override would keep resolving the poster as watched forever.
     * The return value doubles as the signal that the trackers hold a
     * whole-title record for this title — the shape a poster "Mark as
     * Watched" writes — which an episode-level removal cannot clear (see the
     * rewrite in the detail screen's unmark path).
     */
    suspend fun clearWatchedOverride(
        id: String,
        type: String
    ): Boolean {

        val normalizedId =
            id.trim()

        if (
            normalizedId.isBlank()
        ) {
            return false
        }

        val normalizedType =
            normalizeType(
                type
            )

        val key =
            cacheKey(
                normalizedId,
                normalizedType
            )

        // Both id flavors of the title, so an override written from the other
        // surface (or by an older build) is cleared too.
        val idForms = watchedIdForms(normalizedId, normalizedType)
        val formKeys = (idForms.map { form -> cacheKey(form, normalizedType) } + key).toSet()

        val overrideKeys =
            localWatchedOverrideKeys()

        if (
            formKeys.none { formKey -> formKey in overrideKeys }
        ) {
            return false
        }

        val now =
            System.currentTimeMillis()

        // Through [applyOverrideKeys] for the same two reasons as the partial
        // unmark: the mutex (a bare prefs write raced the sync applier) and the
        // per-key stamp, without which the pull puts the override straight
        // back and the checkmark returns.
        applyOverrideKeys(formKeys, now, watched = false)

        // The manual mark is gone, so the cached row must go with it: left
        // in place it would keep answering "watched" until its TTL expires.
        cacheMutex.withLock {
            formKeys.forEach { formKey ->
                cache[formKey] =
                    now to WatchedCacheEntry(
                        isWatched = false,
                        isPartiallyWatched = false
                    )
            }
        }

        _watchedStateVersion.value =
            now

        formKeys.forEach { formKey ->
            WatchStateBus.notifyChanged(
                formKey,
                false
            )
        }

        // The override set is profile-synced, so the other devices have to
        // drop it as well or they keep painting the checkmark.
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let { appContext ->
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueueWatched(
                com.kennyb1201.kbstream.data.cache.WatchedStatusEntity(
                    key = key,
                    imdbId = normalizedId,
                    mediaType = normalizedType,
                    isWatched = false,
                    updatedAt = now
                )
            )
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                appContext,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_WATCHED_OVERRIDES,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildWatchedOverrides(appContext)
            )
        }

        Log.i(
            "WATCHED_REPO",
            "Local watched override cleared: $key"
        )

        // Same as the partial path: the cached remote sets must not answer
        // for this title any more.
        invalidateRemoteWatchSets()

        return true
    }

    /**
     * Stamps for a show whose episodes were just explicitly re-marked are
     * expired: the unmark no longer describes this title's latest intent.
     * Callers hold the override mutex path when they write overrides; this
     * only edits the removed-stamp map.
     */
    private suspend fun clearRemovalStampsForKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        overridesMutex.withLock {
            val removed = LinkedHashMap(readOverrideStamps(KEY_OVERRIDE_REMOVED))
            if (keys.none { key -> key in removed }) return
            keys.forEach { key -> removed.remove(key) }
            overridesPrefs.edit()
                .putString(
                    KEY_OVERRIDE_REMOVED,
                    com.kennyb1201.kbstream.data.sync.WatchedOverridesRules.encodeStamps(removed)
                )
                .apply()
        }
    }

    /**
     * Parks both halves of a whole-show partial-unmark rewrite - the
     * whole-title remove and the re-add of what is still watched - per leg.
     * Returns false when the still-watched set cannot be built from an
     * answered read, so the caller can fall back to the episode remove
     * without dropping tracker history.
     */
    private suspend fun rewriteTrackersAfterPartialUnmark(
        parentId: String,
        showTmdbId: Int?,
        title: String,
        removed: Set<Pair<Int, Int>>,
        showType: String,
        idForms: List<String>
    ): Boolean {
        val localPairs = runCatchingCancellable {
            historyDao.getCompletedForParents((idForms + parentId).distinct())
        }.getOrDefault(emptyList()).mapNotNull { row ->
            val s = row.season
            val e = row.episode
            if (s != null && e != null) s to e else null
        }
        val simklConfigured = simklRepository.isConfigured() && simklRepository.hasToken()
        val simklPairs = if (simklConfigured) {
            runCatchingCancellable {
                simklRepository.getWatchedEpisodesForShowByImdb(imdbId = parentId, tmdbId = showTmdbId)
            }.getOrNull()
        } else emptySet()
        if (simklPairs == null && simklConfigured) {
            Log.w("WATCHED_REPO", "rewrite skipped: simkl no-answer parent=$parentId")
            return false
        }
        val remainingBySeason = (localPairs + simklPairs.orEmpty())
            .filterNot { pair -> pair in removed }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, eps) -> eps.distinct().sorted() }
        val imdbForm = idForms.firstOrNull { it.startsWith("tt") }
        val titleOrNull = title.takeIf { it.isNotBlank() }
        val profileIdNow =
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id.orEmpty()
        val now = System.currentTimeMillis()

        fun park(leg: TrackerRemoveLeg, seasonValue: Int, episodesValue: List<Int>, kind: String): PendingTrackerRemove {
            val entry = PendingTrackerRemove(
                leg = leg.name,
                showId = imdbForm ?: parentId,
                tmdbId = showTmdbId,
                title = titleOrNull,
                season = seasonValue,
                episodes = episodesValue,
                mediaType = showType,
                altIds = idForms,
                kind = kind,
                profileId = profileIdNow,
                enqueuedAt = now
            )
            PendingTrackerRemovesStore.enqueue(context, entry)
            return entry
        }

        val simklRemove = park(TrackerRemoveLeg.SIMKL, 0, emptyList(), PendingTrackerRemove.KIND_REMOVE)
        val simklAdds = remainingBySeason.map { (s, eps) ->
            s to park(TrackerRemoveLeg.SIMKL, s, eps, PendingTrackerRemove.KIND_READD)
        }
        if (simklConfigured) {
            val removeResult = runCatchingCancellable {
                simklRepository.removeWatchedShow(
                    showImdbId = imdbForm ?: parentId,
                    title = titleOrNull,
                    tmdbId = showTmdbId
                )
            }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
            applyRemoveOutcome(context, simklRemove, removeResult, "simkl rewrite $parentId")
            simklAdds.forEach { (s, entry) ->
                val ok = runCatchingCancellable {
                    simklRepository.pushWatchedSeason(
                        showImdbId = imdbForm ?: parentId,
                        season = s,
                        episodes = entry.episodes,
                        title = titleOrNull,
                        tmdbId = showTmdbId
                    )
                }.getOrDefault(false)
                if (ok) PendingTrackerRemovesStore.removeEntry(context, entry)
            }
        }

        val mdbConfigured = MdbListClient.isConfigured(context)
        val mdbRemove = park(TrackerRemoveLeg.MDBLIST, 0, emptyList(), PendingTrackerRemove.KIND_REMOVE)
        val mdbAdds = remainingBySeason.map { (s, eps) ->
            s to park(TrackerRemoveLeg.MDBLIST, s, eps, PendingTrackerRemove.KIND_READD)
        }
        if (mdbConfigured) {
            val removeResult = runCatchingCancellable {
                MdbListClient.removeWatchedShow(context, imdbId = imdbForm, tmdbId = showTmdbId)
            }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
            applyRemoveOutcome(context, mdbRemove, removeResult, "mdblist rewrite $parentId")
            mdbAdds.forEach { (s, entry) ->
                val ok = runCatchingCancellable {
                    MdbListClient.pushWatchedEpisodes(
                        context = context,
                        imdbId = imdbForm,
                        tmdbId = showTmdbId,
                        season = s,
                        episodes = entry.episodes
                    )
                }.getOrDefault(false)
                if (ok) PendingTrackerRemovesStore.removeEntry(context, entry)
            }
        }

        val trakt = traktMarkRepository()
        val traktConfigured = trakt.isConfigured() && trakt.hasToken()
        val traktRemove = park(TrackerRemoveLeg.TRAKT, 0, emptyList(), PendingTrackerRemove.KIND_REMOVE)
        val traktAdds = remainingBySeason.map { (s, eps) ->
            s to park(TrackerRemoveLeg.TRAKT, s, eps, PendingTrackerRemove.KIND_READD)
        }
        if (traktConfigured) {
            val removeResult = runCatchingCancellable {
                trakt.removeWatchedShow(showId = imdbForm ?: parentId, tmdbId = showTmdbId)
            }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
            applyRemoveOutcome(context, traktRemove, removeResult, "trakt rewrite $parentId")
            traktAdds.forEach { (s, entry) ->
                var all = entry.episodes.isNotEmpty()
                runCatchingCancellable {
                    entry.episodes.forEach { ep ->
                        val ok = trakt.pushWatchedEpisode(
                            showId = imdbForm ?: parentId,
                            season = s,
                            episode = ep,
                            tmdbId = showTmdbId
                        )
                        if (!ok) all = false
                    }
                }.onFailure { all = false }
                if (all) PendingTrackerRemovesStore.removeEntry(context, entry)
            }
        }

        val binge = bingecatRepository()
        val bingeConfigured = binge.isConfigured() && binge.hasToken() && binge.mappedProfileId() != null
        val bingeRemove = park(TrackerRemoveLeg.BINGECAT, 0, emptyList(), PendingTrackerRemove.KIND_REMOVE)
        val bingeAdds = remainingBySeason.map { (s, eps) ->
            s to park(TrackerRemoveLeg.BINGECAT, s, eps, PendingTrackerRemove.KIND_READD)
        }
        binge.purgePendingHistoryForRemove(
            mediaType = showType,
            imdbId = imdbForm ?: parentId,
            tmdbId = showTmdbId,
            season = 0,
            episodes = emptyList(),
            wholeTitle = true
        )
        if (bingeConfigured) {
            val removeResult = runCatchingCancellable {
                binge.removeWatchedShow(showImdbId = imdbForm ?: parentId, tmdbId = showTmdbId)
            }.getOrElse { TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw") }
            applyRemoveOutcome(context, bingeRemove, removeResult, "bingecat rewrite $parentId")
            bingeAdds.forEach { (s, entry) ->
                val ok = runCatchingCancellable {
                    binge.pushWatchedEpisodes(
                        showImdbId = imdbForm ?: parentId,
                        season = s,
                        episodes = entry.episodes,
                        title = titleOrNull,
                        tmdbId = showTmdbId
                    )
                }.getOrDefault(false)
                if (ok) PendingTrackerRemovesStore.removeEntry(context, entry)
            }
        }

        Log.i(
            "WATCHED_REPO",
            "rewrite parked parent=$parentId seasons=${remainingBySeason.size} removed=${removed.size}"
        )
        return true
    }

    /**
     * Applies one leg's shared remove answer to its parked entry. Only LANDED
     * drops the parked entry; UNRESOLVED keeps it on the slow schedule without
     * spending attempts; FAILED spends one attempt; NOT_CONFIGURED/REFUSED keep
     * it parked and leave the outcome visible in diagnostics.
     */
    private fun applyRemoveOutcome(
        context: Context,
        parked: PendingTrackerRemove,
        result: TrackerRemoveResult,
        label: String
    ) {
        val nowMs = System.currentTimeMillis()
        when (result.outcome) {
            TrackerRemoveOutcome.LANDED -> {
                PendingTrackerRemovesStore.removeEntry(context, parked)
                Log.i("WATCHED_REPO", "tracker remove landed $label ${result.detail.orEmpty()}".trim())
            }
            TrackerRemoveOutcome.UNRESOLVED -> {
                PendingTrackerRemovesStore.markUnresolved(context, parked, nowMs, result.detail)
                Log.w("WATCHED_REPO", "tracker remove unresolved $label ${result.detail.orEmpty()}".trim())
            }
            TrackerRemoveOutcome.NOT_CONFIGURED,
            TrackerRemoveOutcome.REFUSED -> {
                PendingTrackerRemovesStore.recordOutcome(
                    context,
                    parked,
                    result.outcome,
                    result.detail
                )
                Log.i("WATCHED_REPO", "tracker remove ${result.outcome.label} $label")
            }
            TrackerRemoveOutcome.FAILED -> {
                PendingTrackerRemovesStore.markAttempt(
                    context,
                    parked,
                    nowMs,
                    result.detail ?: "failed",
                    result.detail
                )
                Log.w("WATCHED_REPO", "tracker remove failed $label")
            }
        }
    }

    private fun normalizeType(
        type: String
    ): String {
        return when (
            type.lowercase()
        ) {
            "movie" ->
                "movie"

            "series",
            "show",
            "tv" ->
                "series"

            else ->
                type.lowercase()
        }
    }

    /**
     * Fetches (or reuses) the MDBList watched snapshot on the same TTL
     * cadence as the Simkl sets, merging it into [mdbListMovieKeys],
     * [mdbListEpisodeKeys] and [mdbListStartedShowKeys]. Fails soft: any
     * network/parse problem keeps the previous snapshot and only advances
     * the timestamp after a successful fetch. No-op when no key is set.
     */
    private suspend fun refreshMdbListSetsIfNeeded(
        appContext: Context?,
        now: Long,
        force: Boolean,
        profileAtStart: String?
    ): MarkerLegAnswer {
        if (appContext == null) {
            return MarkerLegAnswer.unconfigured(MarkerLeg.MDBLIST)
        }

        if (!MdbListClient.isConfigured(appContext)) {
            return MarkerLegAnswer.unconfigured(MarkerLeg.MDBLIST)
        }

        val previousAt = mdbListFetchedAt
        val stale = now - previousAt >= REMOTE_SET_TTL_MS

        if (!force && !stale && previousAt > 0L) {
            return cacheMutex.withLock {
                MarkerLegAnswer.answered(
                    MarkerLeg.MDBLIST,
                    atMs = previousAt,
                    stale = false,
                    movieKeys = mdbListMovieKeys.size,
                    showKeys = mdbListStartedShowKeys.size,
                    episodeKeys = mdbListEpisodeKeys.size
                )
            }
        }

        val snapshot =
            try {
                MdbListClient.getWatchedSnapshot(appContext)
            } catch (e: Exception) {
                Log.e(
                    "WATCHED_REPO",
                    "MDBList watched snapshot fetch failed: " +
                        e.message,
                    e
                )

                null
            }

        // An empty snapshot is not adopted (failure-collapsed and genuinely
        // empty are indistinguishable here): keep it as not-answered, per F1.3(b).
        if (snapshot == null || snapshot.isEmpty) {
            return MarkerLegAnswer.notAnswered(MarkerLeg.MDBLIST, "empty-or-failed")
        }

        // A stale fallback (budget block / failed mid-walk) may serve or hold
        // markers but must not re-stamp the leg as fresh (F1.5).
        if (MdbListClient.lastWatchedSnapshotStale) {
            cacheMutex.withLock {
                mdbListMovieKeys = snapshot.movieKeys
                mdbListEpisodeKeys = snapshot.episodeKeys
                mdbListStartedShowKeys = snapshot.startedShowKeys
            }
            return MarkerLegAnswer.answered(
                MarkerLeg.MDBLIST,
                atMs = previousAt,
                stale = true,
                movieKeys = snapshot.movieKeys.size,
                showKeys = snapshot.startedShowKeys.size,
                episodeKeys = snapshot.episodeKeys.size
            )
        }

        // Drop the result if the profile switched during the fetch: the
        // snapshot was pulled with the OLD profile's MDBList key, and
        // adopting it here would mark the NEW profile's titles watched for
        // the whole 15-minute set TTL (no refetch happens while fetchedAt
        // is fresh).
        if (com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id !=
            profileAtStart
        ) {
            Log.i(
                "WATCHED_REPO",
                "MDBList snapshot dropped: profile switched mid-fetch"
            )
            return MarkerLegAnswer.notAnswered(MarkerLeg.MDBLIST, "profile-switch")
        }

        cacheMutex.withLock {
            mdbListMovieKeys = snapshot.movieKeys
            mdbListEpisodeKeys = snapshot.episodeKeys
            mdbListStartedShowKeys = snapshot.startedShowKeys
            mdbListFetchedAt = now
        }

        Log.i(
            "WATCHED_REPO",
            "MDBList marker sets refreshed: " +
                "movies=${snapshot.movieKeys.size}, " +
                "episodes=${snapshot.episodeKeys.size}, " +
                "shows=${snapshot.startedShowKeys.size}"
        )
        return MarkerLegAnswer.answered(
            MarkerLeg.MDBLIST,
            atMs = now,
            stale = false,
            movieKeys = snapshot.movieKeys.size,
            showKeys = snapshot.startedShowKeys.size,
            episodeKeys = snapshot.episodeKeys.size
        )
    }

    /**
     * Fetches (or reuses) Trakt's watched snapshot on the same TTL cadence and
     * with the same profile-switch guard as the other two remote sets. Any
     * failure keeps the previous snapshot; the union simply keeps answering
     * from what it already had.
     */
    private suspend fun refreshTraktSetsIfNeeded(
        appContext: Context?,
        now: Long,
        force: Boolean,
        profileAtStart: String?
    ): MarkerLegAnswer {
        val context = appContext ?: return MarkerLegAnswer.unconfigured(MarkerLeg.TRAKT)
        val traktRepository = TraktRepository.getInstance(context)
        if (!traktRepository.isConfigured() || !traktRepository.hasToken()) {
            return MarkerLegAnswer.unconfigured(MarkerLeg.TRAKT)
        }

        val previousAt = traktFetchedAt
        val stale = now - previousAt >= REMOTE_SET_TTL_MS
        if (!force && !stale && previousAt > 0L) {
            return cacheMutex.withLock {
                MarkerLegAnswer.answered(
                    MarkerLeg.TRAKT,
                    atMs = previousAt,
                    stale = false,
                    movieKeys = traktMovieKeys.size,
                    showKeys = traktStartedShowKeys.size,
                    episodeKeys = traktCompletedShowKeys.size
                )
            }
        }

        val snapshot = try {
            traktRepository.watchedSnapshotOrNull(forceRefresh = force)
        } catch (e: Exception) {
            Log.e(
                "WATCHED_REPO",
                "Trakt watched snapshot fetch failed: ${e.message}",
                e
            )
            null
        }

        if (snapshot == null || snapshot.isEmpty) {
            return MarkerLegAnswer.notAnswered(MarkerLeg.TRAKT, "empty-or-failed")
        }

        if (traktRepository.lastWatchedSnapshotStale) {
            return cacheMutex.withLock {
                MarkerLegAnswer.answered(
                    MarkerLeg.TRAKT,
                    atMs = if (previousAt > 0L) previousAt else now,
                    stale = true,
                    movieKeys = traktMovieKeys.size,
                    showKeys = traktStartedShowKeys.size,
                    episodeKeys = traktCompletedShowKeys.size
                )
            }
        }

        // Same mid-fetch profile rule as the other two: the snapshot was read
        // with the OLD profile's token, and adopting it would badge the new
        // profile's titles for the whole set TTL.
        if (com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id !=
            profileAtStart
        ) {
            Log.i(
                "WATCHED_REPO",
                "Trakt snapshot dropped: profile switched mid-fetch"
            )
            return MarkerLegAnswer.notAnswered(MarkerLeg.TRAKT, "profile-switch")
        }

        cacheMutex.withLock {
            traktMovieKeys = snapshot.movieKeys
            traktStartedShowKeys = snapshot.startedShowKeys
            traktCompletedShowKeys = snapshot.completedShowKeys
            traktFetchedAt = now
        }

        Log.i(
            "WATCHED_REPO",
            "Trakt marker sets refreshed: " +
                "movies=${snapshot.movieKeys.size}, " +
                "shows=${snapshot.startedShowKeys.size}, " +
                "finished=${snapshot.completedShowKeys.size}"
        )
        return MarkerLegAnswer.answered(
            MarkerLeg.TRAKT,
            atMs = now,
            stale = false,
            movieKeys = snapshot.movieKeys.size,
            showKeys = snapshot.startedShowKeys.size,
            episodeKeys = snapshot.completedShowKeys.size
        )
    }

    /**
     * Shared resolver for the watched badges: local state first (manual
     * overrides, Room history), then the Simkl sets, then the MDBList and
     * Trakt snapshots. Runs on every [preload] path — including the
     * Simkl-not-authenticated early return, where those two are the only
     * remote sources.
     */
    private suspend fun resolveWithMergedRemoteSets(
        items: List<Pair<String, String>>,
        now: Long
    ): List<WatchedStatusEntity> {

        val remoteSnapshot =
            cacheMutex.withLock {
                MergedRemoteSets(
                    completedMovieKeys,
                    completedShowImdbIds,
                    partialShowImdbIds,
                    completedShowTmdbKeys,
                    partialShowTmdbKeys,
                    mdbListMovieKeys,
                    mdbListEpisodeKeys,
                    mdbListStartedShowKeys,
                    traktMovieKeys,
                    traktStartedShowKeys,
                    traktCompletedShowKeys
                )
            }

        // Twin the stored overrides too, so an override written before this
        // build (single flavor) still resolves for the title's other id.
        val localOverrideKeys =
            expandOverrideTwins(localWatchedOverrideKeys())

        // One read per resolve: parked removes and explicit-unmark stamps that
        // say which titles' remote tallies must not paint a badge.
        val parkedEntries = runCatching {
            PendingTrackerRemovesStore.entries(context)
        }.getOrDefault(emptyList())
        val removedStampKeys = readOverrideStamps(KEY_OVERRIDE_REMOVED)

        return items.map { (id, normalizedType) ->

            val key =
                cacheKey(
                    id,
                    normalizedType
                )

            val manuallyWatched =
                key in localOverrideKeys

            val parkedForItem = parkedEntries.filter { entry ->
                !entry.isReadd &&
                    PendingTrackerRemoveRules.matchesShow(entry, listOf(id))
            }
            val unmarkActive = key in removedStampKeys || parkedForItem.isNotEmpty()

            // One read of this profile's own rows for a series, shared by the
            // check and the eye. Kept lazy: a show a tracker already resolves
            // never pays for it.
            var localSeries: LocalSeriesEvidence? = null
            suspend fun localSeriesEvidenceOnce(): LocalSeriesEvidence =
                localSeries ?: localSeriesEvidence(id).also { evidence ->
                    localSeries = evidence
                }

            val watched =
                when (normalizedType) {

                    "movie" -> {
                        val localWatched =
                            isMovieLocallyWatched(
                                id
                            )

                        val simklWatched =
                            id in remoteSnapshot.simklMovieKeys ||
                                "imdb:$id" in
                                remoteSnapshot.simklMovieKeys

                        val mdbListWatched =
                            id in remoteSnapshot.mdbListMovieKeys

                        // Trakt keys are canonicalised on both sides: the
                        // snapshot carries every id form a title answers to,
                        // and a rail id may be a bare TMDB number.
                        val traktWatched =
                            id in remoteSnapshot.traktMovieKeys ||
                                TraktIdKeys.canonical(id)
                                    ?.let { key -> key in remoteSnapshot.traktMovieKeys } == true

                        manuallyWatched ||
                            localWatched ||
                            (!unmarkActive && (simklWatched || mdbListWatched || traktWatched))
                    }

                    "series" -> {
                        /*
                         * Membership-only lookup:
                         * no individual network call.
                         *
                         * MDBList's /sync/watched "shows" entries are not
                         * proof of completion (see MdbListWatchedSnapshot —
                         * they only say the show was STARTED), so they must
                         * not land in this completed set: doing so painted
                         * the completed checkmark over in-progress shows and
                         * hid the eye badge. They stay in the partial set
                         * below, which is exactly what "started" means.
                         */
                        manuallyWatched ||
                            (!unmarkActive && (
                                id in remoteSnapshot.simklShowKeys ||
                                    id in remoteSnapshot.simklShowTmdbKeys ||
                                    // Trakt's own answer (2026-12-03): every aired
                                    // episode has a play there. Canonicalised like
                                    // the Trakt movie set, because a rail's id may
                                    // be the bare TMDB number the snapshot does
                                    // not carry.
                                    id in remoteSnapshot.traktCompletedShowKeys ||
                                    TraktIdKeys.canonical(id)
                                        ?.let { key -> key in remoteSnapshot.traktCompletedShowKeys } == true
                                )) ||
                            // The local half (spec 2026-11-17): finished per
                            // TMDB and every aired episode in this profile's
                            // completed rows. Short-circuits, so a show a
                            // tracker already calls complete pays nothing.
                            localSeriesEvidenceOnce().completed
                    }

                    else ->
                        false
                }

            /*
             * Eye badge: a series the user has started but not finished.
             * Simkl side first (free membership lookup in the all-shows
             * snapshot); when Simkl has no entry, fall back to local
             * history — an in-progress episode row, or a completed episode
             * with no resume row left, both mean "in the middle of it".
             *
             * The completed-episode half matches Continue Watching: marking
             * episodes watched writes completed rows and deletes their resume
             * rows, so the show kept its NEXT_UP card but lost the eye. A
             * whole-show mark lands in the watched override and the !watched
             * guard below keeps it a plain checkmark. Movies resolve
             * watched-or-not, nothing in between.
             */
            val partialShow =
                normalizedType == "series" &&
                    !watched &&
                    (
                        (!unmarkActive && (
                            id in remoteSnapshot.simklPartialShowKeys ||
                                id in remoteSnapshot.simklPartialShowTmdbKeys ||
                                id in remoteSnapshot.mdbListStartedShowKeys ||
                                id in remoteSnapshot.traktStartedShowKeys ||
                                (
                                    TraktIdKeys.canonical(id)
                                        ?.let { key -> key in remoteSnapshot.traktStartedShowKeys } == true
                                    )
                            )) ||
                            localSeriesEvidenceOnce().started
                        )

            WatchedStatusEntity(
                key =
                    cacheKey(
                        id,
                        normalizedType
                    ),

                imdbId =
                    id,

                mediaType =
                    normalizedType,

                isWatched =
                    watched,

                isPartiallyWatched =
                    partialShow,

                updatedAt =
                    now
            )
        }
    }

    /**
     * Writes resolved entities into the memory cache and the Room disk
     * cache (chunked under SQLite's bind-variable cap).
     */
    private suspend fun persistResolvedEntities(
        entities: List<WatchedStatusEntity>,
        now: Long,
        /**
         * F1/F2 (spec 2026-12-16): the leg outcomes for this resolve. When
         * non-null, a clear persists only if every configured leg that could
         * prove the title answered, and no stale answer is older than the
         * positive proof it would erase. Null is used by the local mark/unmark
         * write paths, where explicit user intent is the proof.
         */
        legs: List<MarkerLegAnswer>? = null
    ): Int {
        val existingPositiveAt = mutableMapOf<String, Long>()
        val clearEntities =
            entities.filter { entity ->
                !MarkerLegGate.isPositive(entity.isWatched, entity.isPartiallyWatched)
            }

        if (legs != null && clearEntities.isNotEmpty()) {
            cacheMutex.withLock {
                clearEntities.forEach { entity ->
                    val entry = cache[entity.key]
                    if (entry != null &&
                        MarkerLegGate.isPositive(entry.second.isWatched, entry.second.isPartiallyWatched)
                    ) {
                        existingPositiveAt[entity.key] = entry.first
                    }
                }
            }
            try {
                watchedStatusDao
                    .getByKeys(clearEntities.map { it.key })
                    .forEach { row ->
                        if (MarkerLegGate.isPositive(row.isWatched, row.isPartiallyWatched)) {
                            existingPositiveAt[row.key] =
                                maxOf(existingPositiveAt[row.key] ?: 0L, row.updatedAt)
                        }
                    }
            } catch (e: Exception) {
                Log.e(
                    "WATCHED_REPO",
                    "existing-proof lookup failed: " + e.message,
                    e
                )
            }
        }

        val writable =
            if (legs == null) {
                entities
            } else {
                entities.filter { entity ->
                    MarkerLegGate.shouldPersist(
                        entity = entity,
                        existingPositiveAtMs = existingPositiveAt[entity.key] ?: 0L,
                        legs = legs
                    )
                }
            }
        val held = entities.size - writable.size

        cacheMutex.withLock {
            writable.forEach { entity ->
                cache[entity.key] =
                    entity.updatedAt to
                        WatchedCacheEntry(
                            entity.isWatched,
                            entity.isPartiallyWatched
                        )
            }
        }

        try {
            // Room's generated INSERT OR REPLACE also binds one "?" per
            // column per row, so a large batch can hit the same 999-limit
            // as the SELECT above. Chunk this write the same way.
            writable
                .chunked(
                    SQLITE_MAX_UPSERT_ROWS
                )
                .forEach { chunk ->
                    watchedStatusDao.upsertAll(
                        chunk
                    )
                }

            watchedStatusDao.deleteOlderThan(
                now - MAX_DISK_AGE_MS
            )
        } catch (e: Exception) {
            Log.e(
                "WATCHED_REPO",
                "disk cache write failed: " +
                    e.message,
                e
            )
        }
        return held
    }

    private fun recordMarkerLegs(
        legs: List<MarkerLegAnswer>,
        held: Int,
        now: Long
    ) {
        val profileId =
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id
                ?: "default"
        MarkerLegRegistry.record(
            profileId,
            MarkerLegSnapshot(legs = legs, held = held, atMs = now)
        )
    }

    /**
     * Immutable snapshot of every remote watched set read under one
     * [cacheMutex] acquisition, so the resolver works from a coherent
     * Simkl + MDBList state even if a background refresh lands mid-loop.
     */
    private data class MergedRemoteSets(
        val simklMovieKeys: Set<String>,
        val simklShowKeys: Set<String>,
        val simklPartialShowKeys: Set<String>,
        // "tmdb:<n>" forms of the same two show sets (see the field docs).
        val simklShowTmdbKeys: Set<String>,
        val simklPartialShowTmdbKeys: Set<String>,
        val mdbListMovieKeys: Set<String>,
        val mdbListEpisodeKeys: Set<String>,
        val mdbListStartedShowKeys: Set<String>,
        val traktMovieKeys: Set<String>,
        val traktStartedShowKeys: Set<String>,
        /** Shows Trakt calls finished (watched >= aired); the checkmark's second
         * witness beside Simkl and the local rows. */
        val traktCompletedShowKeys: Set<String>
    )

    companion object {

        private const val KEY_WATCHED_OVERRIDES =
            "watched_overrides"

        /** Per-key mark/unmark stamps, the sync layer's per-key merge input. */
        private const val KEY_OVERRIDE_STAMPS =
            com.kennyb1201.kbstream.data.sync.WatchedOverridesRules.KEY_STAMPS_KEY
        private const val KEY_OVERRIDE_REMOVED =
            com.kennyb1201.kbstream.data.sync.WatchedOverridesRules.REMOVED_KEY

        private const val CACHE_TTL_MS =
            6L * 60L * 60L * 1000L

        private const val REMOTE_SET_TTL_MS =
            15L * 60L * 1000L

        /*
         * TTL for NEGATIVE results only ("nothing watched here"), the row
         * every preloaded rail item gets. Re-deriving one is cheap (an
         * in-memory set lookup plus one indexed local history read), and a
         * stale negative is exactly what hides a badge that should be there
         * — so these age out in minutes while positive rows keep [CACHE_TTL_MS].
         * See [ttlMsFor].
         */
        private const val NEGATIVE_CACHE_TTL_MS =
            2L * 60L * 1000L

        private const val MAX_DISK_AGE_MS =
            14L * 24L * 60L * 60L * 1000L

        private const val LOCAL_WATCHED_THRESHOLD =
            0.9f

        // SQLite's hard cap is 999 bound parameters per statement.
        // Staying comfortably under that (rather than exactly at it)
        // leaves room for whatever else Room's generated query binds.
        private const val SQLITE_MAX_QUERY_VARIABLES =
            900

        // WatchedStatusEntity has 5 columns, so each upserted row binds
        // 5 variables - keep total bound params per statement under the
        // same 999 ceiling.
        private const val SQLITE_MAX_UPSERT_ROWS =
            150

        /*
         * Bumped by a backup restore so every live WatchedStatusRepository
         * drops its in-memory snapshots on the next preload. Reads and
         * writes of a single volatile Long are atomic, and there is only one
         * writer (the restore path), so the increment is safe.
         */
        @Volatile
        private var globalCacheEpoch: Long = 0L

        fun invalidateAllCaches() {
            globalCacheEpoch += 1L
        }

        /**
         * Stamp expiry: clears the explicit-unmark stamp for [forms] once no
         * leg still owes a remove for the show. Called by the drain after a
         * landed remove, so tracker tallies are trusted again only after the
         * owed removes settle.
         */
        fun clearExplicitUnmarkStamps(
            context: Context,
            forms: Collection<String>,
            type: String
        ) {
            val normalized = when (type.lowercase()) {
                "movie" -> "movie"
                "series", "show", "tv" -> "series"
                else -> type.lowercase()
            }
            val keys = forms.map { it.trim() }.filter { it.isNotEmpty() }
                .map { form -> "$normalized::$form" }.toSet()
            if (keys.isEmpty()) return
            runCatching {
                val app = context.applicationContext
                val prefs = Prefs.file(
                    app,
                    com.kennyb1201.kbstream.data.sync.ProfileStorage
                        .prefsName(app, "kbstream_watched_overrides")
                )
                val removed = LinkedHashMap(
                    com.kennyb1201.kbstream.data.sync.WatchedOverridesRules
                        .decodeStamps(prefs.getString(KEY_OVERRIDE_REMOVED, null))
                )
                if (keys.none { key -> key in removed }) return
                keys.forEach { key -> removed.remove(key) }
                prefs.edit()
                    .putString(
                        KEY_OVERRIDE_REMOVED,
                        com.kennyb1201.kbstream.data.sync.WatchedOverridesRules
                            .encodeStamps(removed)
                    )
                    .apply()
            }.onFailure { e ->
                Log.w("WATCHED_REPO", "clear unmark stamp failed: ${e.message}")
            }
        }
    }
}
