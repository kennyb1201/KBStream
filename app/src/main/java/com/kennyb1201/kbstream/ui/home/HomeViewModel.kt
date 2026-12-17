package com.kennyb1201.kbstream.ui.home

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import coil3.request.allowRgb565
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.AddonRepository
import com.kennyb1201.kbstream.data.addon.Meta
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.airdates.AirDateCorrection
import com.kennyb1201.kbstream.data.image.allowBackdropHardware
import com.kennyb1201.kbstream.data.airdates.TvmazeAirDateRepository
import com.kennyb1201.kbstream.data.anime.AnimeTrackerEntry
import com.kennyb1201.kbstream.data.anime.AnimeAccountResolver
import com.kennyb1201.kbstream.data.anime.AnimeTrackerLegs
import com.kennyb1201.kbstream.data.anime.AnimeTrackerRead
import com.kennyb1201.kbstream.data.anime.AnimeTrackerStatus
import com.kennyb1201.kbstream.data.anime.KitsuSlice
import com.kennyb1201.kbstream.data.anime.KitsuSliceRules
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.bingecat.BingeCatWriteRules
import com.kennyb1201.kbstream.data.fanart.FanartArtRepository
import com.kennyb1201.kbstream.data.fanart.FanartKind
import com.kennyb1201.kbstream.data.history.WatchHistoryDao
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.history.CompletedSeriesRow
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.history.toCompletedSeriesRow
import com.kennyb1201.kbstream.data.history.WatchHistoryRepository
import com.kennyb1201.kbstream.data.home.PinnedRailsSpec
import com.kennyb1201.kbstream.data.home.PinnedTopToday
import com.kennyb1201.kbstream.data.library.TasteProfileStore
import com.kennyb1201.kbstream.data.widget.CwWidgetPublisher
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.library.isDisliked
import com.kennyb1201.kbstream.data.iptv.EpgWriteGate
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.mdblist.MdbListPlaybackItem
import com.kennyb1201.kbstream.data.mdblist.mdbListNextEpisodeShowIndex
import com.kennyb1201.kbstream.data.notifications.NewEpisodeRules
import com.kennyb1201.kbstream.data.player.rerootedEpisodeStreamId
import com.kennyb1201.kbstream.data.memory.MemoryPressure
import com.kennyb1201.kbstream.data.reporting.HeroSwitchTrace
import com.kennyb1201.kbstream.data.reporting.ImageLoadTrace
import com.kennyb1201.kbstream.data.reporting.CwComposeTrace
import com.kennyb1201.kbstream.data.reporting.CwLoadTrace
import com.kennyb1201.kbstream.data.update.PlaybackPresence
import com.kennyb1201.kbstream.data.reporting.PerfTrace
import com.kennyb1201.kbstream.data.reporting.SpotlightDiagTrace
import com.kennyb1201.kbstream.data.reporting.UpcomingDiagTrace
import com.kennyb1201.kbstream.data.simkl.SimklContinueWatchingItem
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.simkl.SimklStatusRules
import com.kennyb1201.kbstream.data.simkl.SimklStatusSuppression
import com.kennyb1201.kbstream.data.simkl.setSimklStatus
import com.kennyb1201.kbstream.data.simkl.UPCOMING_DIAGNOSTICS
import com.kennyb1201.kbstream.data.trakt.TraktPlaybackSession
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import com.kennyb1201.kbstream.data.trakt.TraktShowWatch
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.tmdb.AvailabilityPassStats
import com.kennyb1201.kbstream.data.tmdb.HeroArtwork
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbDetailLookup
import com.kennyb1201.kbstream.data.tmdb.namesNoTitle
import com.kennyb1201.kbstream.data.tmdb.TmdbDiscoverItem
import com.kennyb1201.kbstream.data.tmdb.TmdbEpisodeAirInfo
import com.kennyb1201.kbstream.data.tmdb.TmdbHeroArtworkRepository
import com.kennyb1201.kbstream.data.tmdb.BlendParams
import com.kennyb1201.kbstream.data.tmdb.BlendPick
import com.kennyb1201.kbstream.data.tmdb.BlendWatchedMode
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.TasteProfile
import com.kennyb1201.kbstream.data.tmdb.buildRecommendationBlend
import com.kennyb1201.kbstream.data.tmdb.mergeTopPicksSeeds
import com.kennyb1201.kbstream.data.tv.TvLauncherPublisher
import com.kennyb1201.kbstream.data.watched.ContinueWatchingRefreshBus
import com.kennyb1201.kbstream.data.watched.LocalSeriesProgress
import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.watched.applyWatchStateBatch
import com.kennyb1201.kbstream.data.watched.launchWatchStateUpdates
import com.kennyb1201.kbstream.data.watched.WatchedEpisodeState
import com.kennyb1201.kbstream.ui.components.ArtWarm
import com.kennyb1201.kbstream.ui.components.LandscapeArtRequest
import com.kennyb1201.kbstream.ui.components.landscapeArtFor
import com.kennyb1201.kbstream.ui.components.landscapeArtKey
import com.kennyb1201.kbstream.data.tvdb.TvdbArtworkRepository
import com.kennyb1201.kbstream.ui.components.landscapeArtUrls
import com.kennyb1201.kbstream.ui.components.resolveFanartLandscapeArt
import com.kennyb1201.kbstream.ui.components.walkQuiet
import com.kennyb1201.kbstream.ui.components.yieldToWalk
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.tmdb.alternatePosterPath
import com.kennyb1201.kbstream.data.tmdb.tmdbImage
import com.kennyb1201.kbstream.data.tmdb.director
import com.kennyb1201.kbstream.data.tmdb.displayCountry
import com.kennyb1201.kbstream.data.tmdb.displayDescription
import com.kennyb1201.kbstream.data.tmdb.displayLanguage
import com.kennyb1201.kbstream.data.tmdb.displayRating
import com.kennyb1201.kbstream.data.tmdb.displayRuntime
import com.kennyb1201.kbstream.data.tmdb.displayRuntimeMinutes
import com.kennyb1201.kbstream.data.tmdb.episodeCountForSeason
import com.kennyb1201.kbstream.data.tmdb.releaseYear
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import kotlin.math.round
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate
import java.time.ZoneId
import java.util.Collections
import org.json.JSONObject
import com.kennyb1201.kbstream.data.namedEpisodeNumber
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@OptIn(FlowPreview::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    application: Application,
    private val repository: AddonRepository,
    // FIXED: was AddonManager(application) — bypassed the singleton so
    // Home held a stale copy of installed addons/catalogs whenever the
    // Addons screen changed something. The graph hands out that same single
    // instance, which is what keeps the fix holding now that construction is
    // not Home's business.
    private val addonManager: AddonManager,
    private val simklRepository: SimklRepository,
    // The third tracker's watched history. Reads are unioned with Simkl's and
    // MDBList's below; nothing here writes to it.
    private val traktRepository: TraktRepository,
    private val tmdbRepository: TmdbRepository,
    // The hero's clearlogo/backdrop resolver, built by the graph now.
    private val tmdbHeroArtworkRepository: TmdbHeroArtworkRepository,
    // The artwork gap-filler (spec 2026-11-13): only ever asked AFTER TMDB
    // answered nothing, cached per title, and silent in a build with no key.
    // The last singleton to join the graph: it was `internal`, so Home held the
    // migration's final accessor call until it became a provider (see
    // LegacySingletonsModule). Same object the composables get, either way.
    private val fanartArtRepository: FanartArtRepository,
    // Second-source air dates (see [AirDateCorrection]). Display-only, and
    // empty whenever that source has nothing - which leaves TMDB's own dates
    // in place.
    private val airDateRepository: TvmazeAirDateRepository,
    // The watched union's other leg; also the pending-completion retry's owner.
    private val bingecatRepository: BingeCatRepository
) : AndroidViewModel(application) {

    private val watchHistoryRepository =
        WatchHistoryRepository(application)

    // Resolved per access, not captured at construction: getInstanceScoped
    // binds the Room instance to the ACTIVE profile's database file. Holding
    // one DAO across a profile switch (or a first-profile creation, which
    // closes the scoped DB) left Home reading the previous profile's closed
    // history DB - continue watching went stale/local-only until Home was
    // fully rebuilt. Every read below re-resolves, so a switch is picked up
    // on the very next query/subscription.
    private val historyDao: WatchHistoryDao
        get() = WatchHistoryDatabase
            .getInstanceScoped(getApplication())
            .watchHistoryDao()

    private val watchedStatusRepository =
        WatchedStatusRepository(application)

    private val tmdbLookupSemaphore =
        Semaphore(
            TMDB_MAX_CONCURRENT_LOOKUPS
        )

    private val watchedStateMutex =
        Mutex()

    private val upNextRequestMutex =
        Mutex()

    private val railsRefreshMutex =
        Mutex()

    /**
     * True while a rail build holds [railsRefreshMutex].
     *
     * [onHomeResumed] rebuilds whenever Home looks empty, and on a cold start it
     * always does: init's own build has not published a rail yet when the screen
     * first composes, so the resume guard started a SECOND full build. That one
     * queued behind the first and then refetched, refiltered and republished
     * every catalog, competing for the same TMDB lookups and the same add-on host
     * as the build it was waiting on - so it made the first build slower for no
     * gain. An empty rail list with a build already running is not an empty Home;
     * the publish this call is waiting for belongs to that build.
     *
     * Same class of duplicate the add-on observer already skips its first
     * emission to avoid (see observeAddonChanges).
     */
    @Volatile
    private var railBuildInFlight = false

    /**
     * The coroutine running the current rail build, so a profile switch can
     * cancel it where it stands (spec 2026-11-29, F1).
     *
     * Bumping [railBuildEpoch] already stopped a stale build from PUBLISHING,
     * but it kept holding [railsRefreshMutex] and kept burning the shared TMDB
     * detail permits while it ran its deepen loops to the end - so the incoming
     * profile's build waited ~16s for a build whose answer could no longer be
     * shown (`firstRail=15785ms` with `mutexWait=15780ms`, 2026-11-29 paste).
     * Cancelling it releases the lock at its next suspension and hands
     * [railBuildInFlight] back through the build's own `finally`; every publish
     * it had left is already epoch-guarded.
     *
     * Null when no build is running. Set at the build's entry, cleared by the
     * build that still owns it.
     */
    @Volatile
    private var railBuildJob: Job? = null

    /** Set when a background caller wants a rebuild while one is already running. */
    @Volatile
    private var railRebuildQueued = false

    /** Whether the rebuild those callers asked for has to clear the catalog cache. */
    @Volatile
    private var railRebuildClearCache = false

    /**
     * Bumped on every profile switch. A rail build (or a pagination page)
     * captures it at the start and refuses to publish once it changed, so a
     * load started for the profile the user just left cannot repaint that
     * profile's rows over the new profile's Home.
     */
    @Volatile
    private var railBuildEpoch = 0L

    /**
     * Bumped on every rail build. The catalog snapshot is written behind the
     * build's verdict passes, so an older build's write must not land after a
     * newer build's file (same profile, a manual refresh; the profile epoch does
     * not move for that). Only the newest build may replace the snapshot.
     */
    @Volatile
    private var catalogSnapshotBuild = 0L

    /**
     * The catalog fan-out's permits - the total less the pinned batch's reserve.
     *
     * See [pinnedCatalogSemaphore]: the two add up to the same ceiling as before,
     * so nothing about this box's concurrency changed; what changed is that the
     * first row on screen can no longer be the one that waits.
     */
    private val catalogRequestSemaphore =
        Semaphore(
            MAX_CONCURRENT_CATALOG_REQUESTS - PINNED_CATALOG_RESERVED_REQUESTS
        )

    /**
     * The permits only the pinned "Top ... Today" batch may spend.
     *
     * They were SHARED until 0.9.402, and the 10:35 paste shows what that cost:
     * `pinnedTopToday=4030ms` with `http.toptoday` at 122ms and `firstRail=2733ms`
     * - four seconds of waiting, not fetching, on the one row the viewer sees
     * first. The wait was this semaphore: the fan-out launches a wave of catalog
     * fetches, the 429ing add-on (32 requests to one host that session) held its
     * permits for the length of its retries, and the pinned batch's two requests
     * queued behind all of it.
     *
     * A reserve rather than a second pool: the fan-out's ceiling drops by the same
     * two permits, so the device still has the same number of add-on requests in
     * flight. The pinned batch is always first on screen and always two requests,
     * which is exactly the shape a reserve fits.
     */
    private val pinnedCatalogSemaphore =
        Semaphore(
            PINNED_CATALOG_RESERVED_REQUESTS
        )

    // Caps parallel TMDB artwork lookups for landscape cards.
    private val landscapeArtSemaphore = Semaphore(permits = 6)

    /**
     * The landscape art the rails on screen already have, keyed by rail
     * identity.
     *
     * Artwork is a per-item fact, but it lived only on the [Rail] object, and
     * every rebuild replaces those objects wholesale: so a refresh (or an add-on
     * edit, or a resume) threw away every resolved backdrop and asked TMDB for
     * all of them again, one lookup per item, for rows whose art was already on
     * screen a moment earlier. Captured when a build starts and handed to the
     * rails that take those same keys, a rebuild paints with the art it already
     * had and resolves only what it has never seen.
     *
     * Deliberately not a cache with a lifetime of its own: it is a snapshot of
     * what is on screen. A profile switch empties the rails before rebuilding,
     * so nothing is carried across profiles, and nothing here can outlive the
     * rows it was taken from.
     */
    private var previousLandscapeArt:
        Map<String, Map<String, Pair<String?, String?>>> =
        emptyMap()

    /**
     * The TMDB artwork answer for this build's lookups, per art key - including
     * the answers that were "there is no artwork".
     *
     * The repository will not remember a miss (see
     * [TmdbRepository.fetchEnrichedMetaCached]: a pinned null there would lock
     * the Detail screen out of ever retrying for the rest of the session), so a
     * title TMDB has nothing for was re-asked over the network once per rail it
     * appears in - and a title that is trending, in a top-ten row and in its own
     * catalog rail appears in three. This remembers the answer for the length of
     * one build instead: long enough to make the repeats free, short enough that
     * the next build asks again.
     *
     * Keyed by art key and holding the TMDB art rather than the [TmdbDetail]
     * behind it, because the merge that follows differs per rail (a pinned rail
     * takes TMDB art or nothing) and a detail is large.
     */
    private val landscapeLookupMemo =
        java.util.concurrent.ConcurrentHashMap<String, Pair<String?, String?>>()

    /**
     * [landscapeLookupMemo] is cleared between builds but has to be bounded
     * within one: a profile with very large catalogs can page a lot of items
     * through here, and this box's heap is 192MB. Dropping it costs at most one
     * repeated lookup - the cost it had before the memo existed.
     */
    private fun rememberLandscapeLookup(
        key: String,
        art: Pair<String?, String?>
    ) {
        if (landscapeLookupMemo.size >= LANDSCAPE_MEMO_MAX_KEYS) {
            landscapeLookupMemo.clear()
        }
        landscapeLookupMemo[key] = art
    }

    /**
     * The empty art answers this device has already learned, across builds
     * (spec 2026-11-15, F5).
     *
     * [landscapeLookupMemo] makes a title with no TMDB art free for the length
     * of ONE build, and then the build ends and the same title pays the same
     * ~500ms lookup again next session - the field paste's `home.artEmpty n=2
     * total=989ms`. These entries outlive the build, keyed like the memo, and
     * carry the window [LandscapeArtEmptyStore.TTL_MS] says: an empty answer is
     * trusted for a fortnight and then asked once more, because art is not a
     * permanent fact.
     *
     * Art is NOT stored here - only "there was nothing", which is the answer
     * that costs a round trip and can never fill a card.
     */
    private val landscapeEmptyAnswers =
        java.util.concurrent.ConcurrentHashMap<String, Long>()

    @Volatile
    private var landscapeEmptyAnswersLoaded = false

    private val landscapeEmptyPrefs: SharedPreferences
        get() = Prefs.file(
            getApplication(),
            com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(
                getApplication(), PREFS_LANDSCAPE_EMPTY
            )
        )

    /** Reads the stored empties once per process, dropping what has expired. */
    private fun loadLandscapeEmptyAnswers() {
        if (landscapeEmptyAnswersLoaded) return
        landscapeEmptyAnswersLoaded = true
        val kept = runCatching {
            com.kennyb1201.kbstream.data.memory.LandscapeArtEmptyStore.prune(
                com.kennyb1201.kbstream.data.memory.LandscapeArtEmptyStore.parse(
                    landscapeEmptyPrefs.getString(PREFS_LANDSCAPE_EMPTY_ROWS, null)
                ),
                System.currentTimeMillis()
            )
        }.getOrDefault(emptyMap())
        landscapeEmptyAnswers.putAll(kept)
    }

    /** Records [key] as art-less, and writes the bounded blob back. */
    private fun rememberLandscapeEmptyAnswer(key: String) {
        val now = System.currentTimeMillis()
        com.kennyb1201.kbstream.data.memory.LandscapeArtEmptyStore.remember(
            landscapeEmptyAnswers,
            key,
            now
        )
        runCatching {
            landscapeEmptyPrefs.edit()
                .putString(
                    PREFS_LANDSCAPE_EMPTY_ROWS,
                    com.kennyb1201.kbstream.data.memory.LandscapeArtEmptyStore.serialize(
                        com.kennyb1201.kbstream.data.memory.LandscapeArtEmptyStore.prune(
                            landscapeEmptyAnswers,
                            now
                        )
                    )
                )
                .apply()
        }
    }

    private val watchedRefreshMutex =
        Mutex()

    // Watched episodes per show from the TRACKERS - Simkl and MDBList merged,
    // not Simkl alone. It used to be Simkl's set, which meant a viewer who ran
    // MDBList but no Simkl had every tracker-side signal read as "nothing
    // watched": their shows ignored the tracker in Continue Watching progress,
    // the episode counts and the caught-up rules, even though the very same
    // episodes were ticked on Detail (which already merges both). Folding both
    // sources into one map here is what gives the two trackers parity across
    // the whole Home surface rather than only the MDBList rail card.
    private val trackerWatchedEpisodesByShow =
        mutableMapOf<String, Set<Pair<Int, Int>>>()

    // Last-known tracker marks, kept across a cache refresh so Continue
    // Watching suppression still has a signal.
    //
    // dropSupersededResumeRows runs at the TOP of each up-next cycle, before
    // the enrichment pass refills trackerWatchedEpisodesByShow - so reading
    // the live map there always found it empty right after a refresh's
    // clear(), and the tracker's condemn-a-stale-resume-row path never fired
    // on the refresh that most needed it. clearWatchedStateCaches folds the
    // live map into this snapshot before clearing it, so the read gets the
    // previous cycle's completed marks instead of nothing. It is a UNION and
    // not a copy (see mergeSuppressionMarks): a show the suppression dropped is
    // never re-enriched, so a plain copy would drop its marks for one cycle
    // and make the card flicker. The live map keeps its exact refresh
    // semantics for every other reader, and a profile switch resets this
    // snapshot along with the map so a show id shared across profiles cannot
    // inherit the marks of the profile being left.
    private var resumeSuppressionTrackerMarks:
        Map<String, Set<Pair<Int, Int>>> = emptyMap()

    // When the suppression snapshot was last REVALIDATED (spec 2026-11-29, G5).
    //
    // The snapshot is a union that never forgets, and a show it is holding down
    // is never re-enriched - so without a pass of its own, an episode unmarked
    // on another device leaves its local resume card hidden until process death
    // or a profile switch. The pass re-reads the marks of exactly the shows in
    // the snapshot, from the trackers' cached-only paths, and lets a positive
    // answer lift one. The cadence is named and bounded: at least
    // [SUPPRESSION_REVALIDATION_INTERVAL_MS] between passes, plus one whenever
    // the viewer explicitly refreshes Home (refreshUpNext clears the clock) - and
    // a pass that could not get an answer from ANY source does not consume the
    // slot, so a cold or offline session retries on the next refresh instead of
    // waiting out the interval.
    private var lastSuppressionRevalidationAtMs = 0L

    // The BingeCat watched history the next-episode leg read this cycle, for the
    // revalidation pass to reuse (spec 2026-11-29, G5). The leg already paid for
    // that read; the pass must not page the feed itself, and BingeCat has no
    // per-show cached-only read. Null means "not asked" - a profile that merely
    // HAS BingeCat connected is never treated as an unmark by its absence
    // (see SuppressionRevalidationAnswer.answered).
    private var suppressionBingeCatHistory: BingeCatHistoryRead? = null

    private val watchedEpisodeKeysByShow =
        mutableMapOf<String, Set<String>>()

    private val watchedStatePreloadInFlight =
        mutableSetOf<String>()

    // Shows whose last preload could not read a COMPLETE watched state: the
    // local history read failed, a CONFIGURED tracker's read did, or the
    // show's IMDb twin could not be resolved - in which case the local read
    // succeeded but was blind to every "tt..."-filed row.
    //
    // Everything the preload writes for such a show is "no evidence", not
    // "nothing watched" - and the season walk cannot tell the two apart, so
    // resolving against it answered S1E1 for a show the viewer was part-way
    // through. The resolver reads this set and refuses to walk for such a
    // show, returning only the pair it actually knows (see
    // resolveSeriesTargetFromSharedWatchedState). Cleared with the maps and
    // re-set by each preload, so a later successful read clears it.
    private val watchedStateIncompleteShows =
        mutableSetOf<String>()

    // The tracker legs that did NOT answer for a show on its latest cache-only
    // preload (spec 2026-12-01, CW counts): "simkl" / "mdblist" / "trakt".
    //
    // A cold leg is not a failed one: the read never left memory, so the state
    // written for that pass holds the local rows and the legs that DID answer -
    // real evidence, never an invented empty union - and the resolver's guard
    // keeps the counts null, because a cold leg may hold watches the local rows
    // do not. This record is what stops that partial write from counting as
    // "loaded": the loaded check requires no cold leg pending, so the next
    // preload re-enters and rebuilds the union from a fresh local read once the
    // leg warms, instead of the show sitting on a half state for the session.
    //
    // Rebuilt by each preload (a leg that answers is not in it any more) and
    // cleared with the maps in clearWatchedStateCaches(). In-memory only, same
    // lifetime as the maps it describes.
    private val watchedStateColdTrackerLegs =
        mutableMapOf<String, Set<String>>()

    private var upNextRequestVersion = 0L

    /**
     * Which profile built the tracker cards currently on the rail, or null when
     * the rail holds none (spec 2026-11-29, F2).
     *
     * A card carries no profile of its own ([UpNextItem] has a `resumeSource` and
     * a `historyRowId`, nothing that names a profile), so the rail's cards cannot
     * say whose they are. This sidecar is the codebase's own answer to that
     * question (see [caughtUpUpcomingProfileId]): stamped by [publishUpNext],
     * reset by the profile-switch turn, and read by the CW seed so a pass only
     * carries over the tracker cards of the profile it was resolved for. Only
     * the tracker half needs it - the seed filters `historyRowId == null`, which
     * is exactly the tracker cards.
     */
    private var upNextTrackerProfileId: String? = null

    /**
     * The CW load's build id and clock, for [CwLoadTrace] (spec 2026-11-24, F1).
     *
     * The report's `homeload:` line is the latest value per label, so it cannot
     * say when the rail painted, or whether the paint and the publish it shows
     * came from the same load. Every record below carries the build it belongs
     * to, which is what makes one load's timeline readable.
     */
    @Volatile
    private var cwBuildId = 0L

    @Volatile
    private var cwBuildStartedAtMs = 0L

    /** Cards-with-art at this load's first publish, for the late-arrival count. */
    @Volatile
    private var cwFirstPublishArt = -1

    @Volatile
    private var cwFirstPaintNoted = false

    /**
     * Whether this load's rail has entered COMPOSITION, before its first paint.
     *
     * One flag per load, beside [cwFirstPaintNoted] and for the same audience. The
     * 0.9.654 paste cannot say where its 100 seconds went: the rail held 53 cards
     * at +2035ms and reported `firstPaint ... at +100185ms`, and those two facts
     * are two different bugs - a screen that was kept from composing the rail, or
     * a rail that was composing but could not finish a frame. See
     * [noteContinueWatchingComposed].
     */
    @Volatile
    private var cwComposedNoted = false

    @Volatile
    private var cwSettledNoted = false

    /**
     * The rail's position and Home's state at its last report (spec 2026-12-11,
     * F1), supplied by the screen. Kept so the PUBLISH line can name the entry it
     * went into, even though the publish happens in this class and the
     * arrangement lives in the composition.
     */
    @Volatile
    private var cwFacts: CwComposeFacts = CwComposeFacts()

    /** When this build's first publish landed, for `publishToCompose`. */
    @Volatile
    private var cwFirstPublishAtMs = -1L

    /** When this build's rail entered composition, for `composeToPaint`. */
    @Volatile
    private var cwComposedAtMs = -1L

    /**
     * Whether ANY build in this process has painted the rail with cards.
     *
     * A later pass's clock starts at zero again, so without this a return to
     * Home (Detail/player back) reports the rail's second paint as a 44-second
     * `home.cwFirstPaint` - the same misleading number the 6898 paste carried.
     * The second and later paints are `repaint` instead, and say how long after
     * the paint that already happened.
     */
    @Volatile
    private var cwEverPainted = false

    /**
     * The art-settle watchdog for the current load: fires when the rail is still
     * short of art [CW_ART_SETTLE_MS] after its last publish, and says so rather
     * than leaving the report to infer a load that never settled.
     */
    private var cwSettleWatchdog: Job? = null

    /**
     * The carried advance cards' verdicts for this build's slot (spec
     * 2026-12-10, F2), keyed by the provisional ids they were reached for.
     *
     * One verdict per build, not one read set per publish: the slot cannot gain
     * a carried card while the walk is in flight, so a later publish - a feed
     * landing, a resume slice - reuses the same answer instead of asking the
     * history and the feeds again. Cleared by [beginCwBuild].
     */
    private var cwProvisionalHolds:
        Pair<Set<String>, Map<String, ProvisionalAdvanceHold>>? = null

    /**
     * Every carried advance card this build held, by the reason it was held,
     * for the `nextupSlot` trace line's `held=` counts (spec 2026-12-10, F4).
     *
     * Keyed by card id so the same card is counted once however many publishes
     * pass through the gate - and so a card already held cannot be counted
     * again by a later feed arrival in the same build.
     */
    private val cwHeldProvisionalAdvance =
        LinkedHashMap<String, ProvisionalAdvanceHold>()

    private var watchedRefreshVersion = 0L

    private var periodicRefreshJob: Job? = null

    // The bounded re-merge window a completion starts. Held so a second
    // completion supersedes the first window instead of stacking a second
    // one; cancelled with the ViewModel like every other Home job.
    private var completionRefreshRetryJob: Job? = null

    // Title-level removals from the Continue Watching rail: dedupe key ->
    // wall-clock ms of the dismissal. The local delete plus the Simkl calls
    // in removeFromContinueWatching normally remove the title everywhere,
    // but a paused session or a "watching" status can survive on Simkl's
    // side and resurrect the card from the remote feed. This persistent
    // layer guarantees the card stays hidden until there is NEWER watch
    // activity for the same title (a fresh local resume row or a new Simkl
    // pause), which then un-hides it automatically.
    private val dismissalPrefs: SharedPreferences
        get() = getApplication<Application>()
            .let {
                Prefs.file(
                    it,
                    com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(
                        getApplication(), PREFS_DISMISSED_UPNEXT
                    )
                )
            }

    private val dismissedContinueWatching: MutableMap<String, Long> =
        loadDismissedContinueWatching()

    /** Per-profile durable hold/drop suppression (spec 2026-12-16, §3). */
    private var explicitStatusSuppression: Map<String, String> =
        SimklStatusSuppression.load(getApplication())

    /**
     * Where the viewer left Home: the rails list's first visible row, and the
     * card the D-pad was on.
     *
     * Held here rather than in the screen for the reason the Sports hub
     * records its own scroll (see SportsHubViewModel.hubScrollIndex): `Screen`
     * is a route in the same activity, so opening a Detail disposes the Home
     * composable and everything remembered inside it. The ViewModel outlives
     * that - it is scoped to the activity, so the same instance is handed back
     * to Home - and without this the most common navigation loop in the app
     * (open a title, press Back) rebuilt Home at the top with no focus at all.
     *
     * Plain vars, not StateFlows: they are read once while the screen is being
     * built and written from the scroll/focus callbacks, and neither direction
     * should recompose anything.
     */
    var railScrollIndex: Int = 0
    var railScrollOffset: Int = 0
    var lastFocusedRailItemKey: String? = null

    /**
     * Whether Home has been composed for this ViewModel yet.
     *
     * This is the screen's RETURN SIGNAL, and it is deliberately not derived
     * from [lastFocusedRailItemKey]. "No card remembered" and "a fresh entry"
     * are two different facts, and reading one as the other was a bug: the
     * fresh-entry landing on Continue Watching (see
     * [continueWatchingLandsOnFreshEntry]) asks for a place the viewer did not
     * choose, so it must not run for somebody coming back - including a return
     * from a Detail whose card could not name itself, where the remembered key
     * is null exactly because nothing knew how to report it.
     *
     * Read through [recordHomeEntry], which flips it. Home is a route in the
     * same activity (see [railScrollIndex]), so a second composition of the
     * screen is always a return to it - from a Detail, a KB folder, Search or
     * Settings - and never a fresh entry.
     */
    private var homeEntered = false

    /**
     * Records that Home is composing, and answers whether this is its FIRST
     * composition for this ViewModel: true = a fresh entry, false = a return.
     *
     * The answer is read once per Home composition and held for its life (see
     * the screen's `isFreshEntry`), so a recomposition cannot change it.
     */
    fun recordHomeEntry(): Boolean {
        val fresh = !homeEntered
        homeEntered = true
        return fresh
    }

    private val _rails =
        MutableStateFlow<List<Rail>>(
            emptyList()
        )

    val rails: StateFlow<List<Rail>> =
        _rails.asStateFlow()

    /**
     * Landscape-card artwork for the catalog rails: rail key -> [landscapeArtKey]
     * -> (backdrop, clearlogo) (perf spec 2026-11-22, item 3b).
     *
     * The art used to live on `Rail`, so a rail's artwork arriving replaced the
     * whole rail list and invalidated every `remember(rails)` on the screen - the
     * hidden-titles pass, the hide-watched pass, the rail column's own
     * derivations - once per rail of a cold load. Kept beside the list instead
     * (the same shape as [topPicksArt]), so art landing costs the row it belongs
     * to: the untouched rails keep their exact map instance, which compares
     * equal, so their rows skip.
     *
     * `Rail.landscapeArt` still carries the art a build inherits from the screen
     * it replaced (see [previousLandscapeArt]); the row reads this flow first and
     * falls back to the rail, so both routes show the same picture.
     */
    private val _railArt =
        MutableStateFlow<Map<String, Map<String, Pair<String?, String?>>>>(emptyMap())

    val railArt: StateFlow<Map<String, Map<String, Pair<String?, String?>>>> =
        _railArt.asStateFlow()

    /**
     * A card's place in the published rails: which rail, and which item in it.
     *
     * Only the focus-path warms read it, and all they need is the pair of
     * indices the scans used to produce.
     */
    private class WarmSlot(
        val rail: Rail,
        val railIndex: Int,
        val itemIndex: Int
    )

    /**
     * `type:id` -> position, for the warms on the focus path (spec 2026-11-18,
     * warm-ahead dispatch cost, F1).
     *
     * The warm used to find its card by scanning: `rails.indexOfFirst { ANY item
     * matches }` and then `rail.items.indexOfFirst`, twice - once in
     * [warmHeroLookahead] and once in [warmRailTiles] - on the Main thread, on
     * every focus step, before a single decode was queued. On a held D-pad that
     * is four full passes over every rail's items every 30-100 ms, which is the
     * hitch the walk felt before the warm even started.
     *
     * The index is DERIVED, not maintained by hand: [warmIndexSource] holds the
     * item lists it was built from, by identity, so a publish that changed any
     * rail's items (a rebuild, a page append, a clear) invalidates it and the
     * next focus step rebuilds ONCE - where the scans paid that cost on every
     * step. `Rail` is immutable and every mutation replaces the list, so a
     * single identity comparison per rail is the whole check (the list itself,
     * not `rail`, because the landscape-art merge copies rails without touching
     * their items).
     *
     * FIRST wins, like the scans: the first rail carrying the card, and the first
     * copy of it in that rail.
     */
    private var warmIndexSource: List<List<MetaPreview>> = emptyList()
    private var warmIndex: Map<String, WarmSlot> = emptyMap()

    /** A card's place in one of the two episode rows. */
    private class EpisodeRowPosition(
        val row: Int,
        val itemIndex: Int
    )

    /**
     * A row's card and its art, so the warm knows WHICH size to ask for.
     *
     * The two rows draw different widths (see [CONTINUE_WATCHING_ART_WIDTH_DP]),
     * so their warms cannot share one size and one list.
     */
    private class EpisodeRowArt(
        val row: Int,
        val url: String
    )

    /**
     * A hit in one of the episode rows: the rows the index was built from, and
     * the position in one of them.
     */
    private class EpisodeRowSlot(
        val upNext: List<UpNextItem>,
        val upcoming: List<UpcomingEpisode>,
        val row: Int,
        val itemIndex: Int
    )

    /**
     * `id` -> position in the Continue Watching / Upcoming rows.
     *
     * The focus-path warm's second index, and the same shape as the rails' one
     * (spec 2026-11-18, warm dispatch cost; the diagnosis of the same date found
     * this call site still scanning). [warmEpisodeRowNeighbours] ran
     * `upNext.indexOfFirst { it.id == item.id }` and then the same on
     * `upcoming` on every focus step - main-thread work before the indexed rail
     * warms got a chance to run. The rows only change when their flows publish,
     * so the index is rebuilt once per publish, by IDENTITY of the two lists.
     */
    private var episodeRowIndexSource: Pair<List<UpNextItem>, List<UpcomingEpisode>>? = null
    private var episodeRowIndex: Map<String, EpisodeRowPosition> = emptyMap()

    /**
     * Where [item] sits in the episode rows, or null when it is in neither.
     *
     * FIRST wins, exactly like the two `indexOfFirst` calls this replaces: the
     * Continue Watching row before the Upcoming row, and the first copy of a
     * card in its own row. The rows ride along in the answer so the caller reads
     * the instances the index describes - the flows can publish between a
     * lookup and a second `.value` read.
     */
    @Synchronized
    private fun episodeRowSlotOf(item: MetaPreview): EpisodeRowSlot? {
        val upNext = _upNext.value
        val upcoming = _upcomingSchedule.value
        val source = episodeRowIndexSource
        if (source == null || source.first !== upNext || source.second !== upcoming) {
            val built = HashMap<String, EpisodeRowPosition>(upNext.size + upcoming.size)
            upNext.forEachIndexed { index, candidate ->
                if (candidate.id.isNotBlank() && candidate.id !in built) {
                    built[candidate.id] = EpisodeRowPosition(EPISODE_ROW_UP_NEXT, index)
                }
            }
            upcoming.forEachIndexed { index, candidate ->
                if (candidate.id.isNotBlank() && candidate.id !in built) {
                    built[candidate.id] = EpisodeRowPosition(EPISODE_ROW_UPCOMING, index)
                }
            }
            episodeRowIndexSource = upNext to upcoming
            episodeRowIndex = built
        }
        val position = episodeRowIndex[item.id] ?: return null
        return EpisodeRowSlot(upNext, upcoming, position.row, position.itemIndex)
    }

    /**
     * Profile id the current [rails] content was built for. Home renders the
     * list only while this matches the active profile: clearing the rails on
     * a switch is dispatched, so without this gate the previous profile's
     * rows could paint for a frame (or until the clear landed) after the
     * user picked a different profile. Null = no profile yet (legacy scope).
     */
    private val _railsProfileId =
        MutableStateFlow<String?>(
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id
        )

    val railsProfileId: StateFlow<String?> =
        _railsProfileId.asStateFlow()

    private val _watchedKeys =
        MutableStateFlow<Set<String>>(
            emptySet()
        )

    val watchedKeys: StateFlow<Set<String>> =
        _watchedKeys.asStateFlow()

    /*
     * Keys of shows started-but-not-finished (the eye badge). Filled by the
     * same refresh that fills watchedKeys; the completed checkmark wins
     * when a key is in both sets.
     */
    private val _partialWatchedKeys =
        MutableStateFlow<Set<String>>(
            emptySet()
        )

    val partialWatchedKeys: StateFlow<Set<String>> =
        _partialWatchedKeys.asStateFlow()

    private val _upNext =
        MutableStateFlow<List<UpNextItem>>(
            emptyList()
        )

    val upNext: StateFlow<List<UpNextItem>> =
        _upNext.asStateFlow()

    /**
     * Hands the rail's list to the Continue Watching home-screen widget (spec
     * 2026-11-13, F3).
     *
     * This is the app's ONE place that knows the rail changed - the same funnel
     * every publish goes through - so it is where the widget's snapshot is
     * written: playback end, a mark, a dismissal, a tracker arrival and a
     * profile switch all land here, and none of them needs its own widget hook.
     * The publisher re-applies the rail's read-site rules (hidden titles, the
     * not-yet-aired tracker card) with the same inputs the screens use, so the
     * widget shows the rail's list rather than a second interpretation of it.
     *
     * Fired and forgotten: a snapshot that cannot be written must never hold up
     * a publish, and the widget's own fail-soft path covers the gap.
     */
    private fun publishContinueWatchingWidgetSnapshot(items: List<UpNextItem>) {
        if (items.isEmpty() && _continueWatchingShowNames.value.isEmpty()) {
            // Cold start before history has answered: nothing to say yet, and a
            // write here would blank a widget that is showing the last good list.
            return
        }
        val showNames = _continueWatchingShowNames.value
        viewModelScope.launch {
            runCatchingCancellable {
                CwWidgetPublisher.publish(getApplication<Application>(), items, showNames)
            }
        }
    }

    /**
     * The show name of every Continue Watching parent this profile's history
     * holds, keyed by each spelling a card can carry (`upNextIdentifier` of the
     * parent id, and the row's own id).
     *
     * The hidden-titles filter needs a SHOW's name, and a card does not always
     * arrive with one: a resume row whose season never resolved is built without
     * a `showTitle`, and the card's own title can then be an episode's. The
     * parent row the builders read (`WatchHistoryEntity.name`) is the show's, so
     * it is published here - from the same history flow the rail is built from,
     * which means a name is already in hand when a card needs it and nothing
     * reads the database again (see `upNextHiddenIdentity`).
     */
    private val _continueWatchingShowNames =
        MutableStateFlow<Map<String, String>>(
            emptyMap()
        )

    val continueWatchingShowNames: StateFlow<Map<String, String>> =
        _continueWatchingShowNames.asStateFlow()

    /**
     * Re-publishes the name map from one history read. A full replace, so a
     * profile switch cannot carry the previous profile's names into this one.
     */
    private fun publishContinueWatchingShowNames(
        rows: List<WatchHistoryEntity>
    ) {
        // Shared with the widget's background rebuild (spec 2026-11-16, F1):
        // the hidden-titles rule reads this map, and a widget that resolved a
        // show's name its own way could hide a different card than the rail.
        val names = continueWatchingShowNames(rows)

        if (names != _continueWatchingShowNames.value) {
            _continueWatchingShowNames.value = names
        }
    }

    /**
     * Upcoming episodes: one entry per CAUGHT-UP show whose TMDB detail carries
     * a future "next episode to air", plus the next UNAIRED episode of every
     * show this profile is caught up on but which is not on Continue Watching.
     *
     * A caught-up show has nothing to resume, so it never reaches Continue
     * Watching - and this is the only rail that can surface what it has coming,
     * whether that is a new season or the next episode of one already airing.
     * The caught-up cards come from all three sources the account can have:
     * Simkl's followed library ([loadCaughtUpUpcomingItems]), this profile's own
     * watch history, and MDBList's watched snapshot
     * ([loadLocalCaughtUpUpcomingItems]), so the rail is populated for a
     * local-only or MDBList-only viewer too. Sorted by air date.
     *
     * Re-published whenever [upNext] changes, which is also when the watch
     * state behind those sources is freshest.
     *
     * Published through a flow of its own rather than DERIVED with `stateIn`,
     * for the same reason [upNext] is a mutable flow: a profile switch has to be
     * able to EMPTY it in the same breath as every other rail. A derived flow
     * keeps its last built list until a new one lands, and the new one has to
     * read Simkl, this profile's history and one next-air-date lookup per show -
     * so the profile being left stayed on screen for seconds and then "corrected
     * itself". [upcomingBuildEpoch] is the second half of that: a build that
     * started before the switch cannot publish into the cleared state.
     */
    private val _upcomingSchedule =
        MutableStateFlow<List<UpcomingEpisode>>(emptyList())

    val upcomingSchedule: StateFlow<List<UpcomingEpisode>> =
        _upcomingSchedule.asStateFlow()

    /**
     * Bumped by a profile switch; a build from before it must not publish.
     *
     * Cleared state is the point of the switch, and the build that was running
     * for the profile just left would otherwise land on top of it a moment
     * later with that profile's shows.
     */
    private var upcomingBuildEpoch = 0L

    /**
     * One Upcoming build's timings (spec 2026-11-29, F0).
     *
     * The line these feed is the only measurement this path has ever had: the
     * rebuild is sequential and publishes once, and no field paste says whether
     * that costs anything. F1's decision - parallelise or close as measured fast
     * - is made from the numbers, not from the shape of the code.
     *
     * [UpcomingBuildStats.noteCard] and the fast/derived counters are written by
     * the repair itself, so the counters can tell leg (a)'s work from the card
     * builders' - [nextAirForResolvedTarget] and [deriveNextUpcomingAir] are
     * reached from both, and only the repair's calls are leg (a)'s.
     */
    private class UpcomingBuildStats {
        var repairMs = 0L
        var repairCards = 0
        var repairFast = 0
        var repairDerived = 0
        var seasonFetches = 0
        var maxShowMs = 0L
        var maxShowTitle: String? = null
        var simklMs = 0L
        var localMs = 0L
        var buildMs = 0L
        /** The rail's first publish, before the second source runs. */
        var earlyCards = -1
        var earlyAtMs = 0L
        var sourceDatesMs = 0L

        /** One repaired card: its wall time, and the slowest one keeps its name. */
        fun noteCard(title: String?, elapsedMs: Long) {
            repairCards += 1
            if (elapsedMs > maxShowMs) {
                maxShowMs = elapsedMs
                maxShowTitle = title
            }
        }

        /** The card took its captured date as-is: no season list read. */
        fun noteFast() {
            repairFast += 1
        }

        /** The card went to the season list, whether or not it found a date. */
        fun noteDerived() {
            repairDerived += 1
        }

        /** One `getSeasonEpisodes` call made by leg (a). */
        fun noteSeasonFetch() {
            seasonFetches += 1
        }
    }

    /**
     * The build in flight, read by [buildUpcomingSchedule] for its own split.
     *
     * Only one build runs at a time - `collectLatest` cancels the previous one
     * before starting the next - and the collector clears it in a `finally`, so a
     * cancelled build cannot leave half-filled numbers for its successor to
     * report.
     */
    private var upcomingBuildStats: UpcomingBuildStats? = null

    /**
     * Set only while leg (a) runs: the repair's own counters read this, so the
     * card builders' calls into the same helpers are never counted as its.
     */
    private var upcomingRepairStats: UpcomingBuildStats? = null

    /**
     * The last Upcoming repair's answer and the cards it was built from (spec
     * 2026-12-08, F6).
     *
     * One entry: the rail has one card list at a time, and a build that has to
     * repair a different list misses it by the key rather than needing an
     * eviction rule.
     */
    private data class UpcomingRepairCacheEntry(
        val key: String,
        val cards: List<UpNextItem>
    )

    @Volatile
    private var upcomingRepairCache: UpcomingRepairCacheEntry? = null

    /** Season lookups one show may spend per repair pass (spec 2026-12-08, F6). */
    private val UPCOMING_REPAIR_PER_SHOW_BUDGET = 2

    /** This pass's spend per show, cleared at the start of each real pass. */
    private val repairFetchesThisBuild =
        java.util.concurrent.ConcurrentHashMap<String, Int>()

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun observeUpcomingSchedule() {
        viewModelScope.launch {
            _upNext
                .asStateFlow()
                // Collapse a profile switch's burst of upNext emissions into
                // one rebuild; see UPCOMING_REBUILD_DEBOUNCE_MS.
                .debounce(UPCOMING_REBUILD_DEBOUNCE_MS)
                .collectLatest { items ->
                    val epochAtStart = upcomingBuildEpoch
                    // F0 (spec 2026-11-29): the build's own clock, and the
                    // counters its legs fill. Measured unconditionally - the
                    // clock reads are nanoseconds - and emitted only under
                    // UPCOMING_DIAGNOSTICS, like the kept-off line.
                    val buildStartedAtMs = SystemClock.elapsedRealtime()
                    val stats = UpcomingBuildStats()
                    upcomingBuildStats = stats
                    var buildFailed = false
                    // Only a show the viewer is caught up on advertises its
                    // next unaired episode; a show with aired episodes still
                    // waiting is announcing something the viewer cannot use yet
                    // (see isCaughtUpForUpcoming). Continue Watching keeps the
                    // show either way - the NEW SEASON / NEW EPISODE badge on it
                    // is the alert that there is something to catch up on.
                    val caughtUp = items.filter(::isCaughtUpForUpcoming)

                    if (UPCOMING_DIAGNOSTICS && caughtUp.size != items.size) {
                        val notCaughtUpLine =
                            "kept off Upcoming (not caught up): " +
                                items.filterNot(::isCaughtUpForUpcoming)
                                    .joinToString { "'${it.title}'" }

                        Log.d("UPCOMING_DIAG", notCaughtUpLine)
                        UpcomingDiagTrace.note(notCaughtUpLine)
                    }

                    // runCatchingCancellable, not a bare call: an exception
                    // thrown here would TERMINATE this collector, and with it
                    // the only publisher of the Upcoming rail, which then never
                    // emits again for the rest of the ViewModel's life - the
                    // shape of "the rail sometimes never appears" after a
                    // profile switch. A failed build is caught here instead of
                    // killing the publisher. Cancellation is rethrown, so a
                    // superseding emission still cancels this build as intended.
                    //
                    // G16 (spec 2026-11-29): a failed build now publishes
                    // NOTHING rather than an empty rail - see the publish gate
                    // below. Home hides the rail while the list is empty, so
                    // "the build broke" used to look exactly like "nothing is
                    // upcoming", and the viewer lost a rail that was on screen
                    // a minute ago.
                    // `built` is only ever PUBLISHED when the build completed
                    // (`buildFailed` false). The empty list its failure path
                    // leaves here is never assigned to the flow - it exists so the
                    // variable has a value for the compiler, not as an answer.
                    var built: List<UpcomingEpisode> = emptyList()
                    try {
                        built = runCatchingCancellable {
                            // Leg (a) is repaired HERE, at the one place the
                            // date is read, not at the card builders: the
                            // cards' field is a cached copy that can be a week
                            // stale, while each card's season/episode is the
                            // fresh answer (see repairCaughtUpAirDates).
                            // F3a/F3d: one per-show set built from EVERY
                            // source, and no source can veto another. The
                            // Simkl leg below contributes the shows its blob
                            // calls caught up, but a show the local/tracker leg
                            // proves caught up is built there whether or not
                            // that blob agrees - which is why a stale Simkl
                            // tally can no longer hide a show the other
                            // evidence has. The collapse to one card per show
                            // is the schedule builder's own
                            // (selectUpcomingPerShow, by resolved TMDB id), so
                            // the same show arriving in both legs is one card.
                            //
                            // The union IS the retry (F3d): a failed push to
                            // any one tracker leaves the finish visible through
                            // the others and through this device's own rows.
                            // The three legs are timed separately (F0), so a
                            // paste names the slow one instead of averaging
                            // them into `total`. The calls' ORDER is unchanged:
                            // repaired cards, then the Simkl leg, then the
                            // local/tracker leg - and the same union into the
                            // builder.
                            val repairStartedAtMs = SystemClock.elapsedRealtime()
                            upcomingRepairStats = stats
                            val repaired =
                                try {
                                    repairCaughtUpAirDates(caughtUp)
                                } finally {
                                    // Leg (a)'s counters stop here: legs (b) and
                                    // (c) reach the same helpers from their own
                                    // card builders, and those fetches are not
                                    // leg (a)'s.
                                    upcomingRepairStats = null
                                }
                            stats.repairMs = SystemClock.elapsedRealtime() - repairStartedAtMs

                            val simklStartedAtMs = SystemClock.elapsedRealtime()
                            val simkl = loadCaughtUpUpcomingItems()
                            stats.simklMs = SystemClock.elapsedRealtime() - simklStartedAtMs

                            // F4 (2026-12-11): the early publish must not wait for
                            // the local leg. The 6880 paste is the shape of the
                            // bug - `local=15508ms` gating an `early=13 at=+15841ms`
                            // of an 18856ms build, i.e. a two-phase publish whose
                            // first phase ran after the slowest phase.
                            //
                            // What IS known before it runs: this process's own
                            // caught-up cards from the last build (the TTL cache
                            // answers in a frame), and this profile's persisted
                            // set from the last launch. Dismissals and the kids
                            // gate still apply, exactly as they do to the fresh
                            // answer - a carried card is a paint-first seed, not a
                            // verdict.
                            val upcomingProfileId =
                                com.kennyb1201.kbstream.data.sync.ProfileManager
                                    .activeProfile.value?.id
                                    .orEmpty()
                            val carriedLocal =
                                applyContinueWatchingDismissals(
                                    items =
                                        localCaughtUpUpcomingCache(upcomingProfileId)
                                            .ifEmpty {
                                                LocalNextUpSnapshot.load(
                                                    getApplication(),
                                                    upcomingProfileId,
                                                    kind = SnapshotScope.UPCOMING
                                                )
                                            },
                                    upcoming = true
                                )

                            // The builder is timed from outside so its own
                            // final collapse is inside the measurement; it
                            // reports the [loadSourceAirDates] phase itself.
                            val candidates = repaired + simkl + carriedLocal

                            // TWO-PHASE PUBLISH (2026-12-04). The second source
                            // is the whole cost of this build: the 12:39 paste
                            // reads `upcoming build total=28901ms build=25628ms
                            // (sourceDates=25550ms titles=78ms)`, and 25.5s is not
                            // our scheduling - the source allows about twenty
                            // calls per ten seconds and ~50 shows on this rail want
                            // one each, so that pass is already at its own
                            // ceiling. Nothing the rail DRAWS needs it, though: the
                            // cards on TMDB's dates are all there before it runs,
                            // and the loop that builds them cost 78ms in that same
                            // paste. So it builds and publishes those first, and
                            // the pass below still runs, still corrects, and still
                            // rescues what only it can - it just no longer stands
                            // between the viewer and the rail. A rail that appears
                            // 78ms in and gains its rescued shows a few seconds
                            // later is the arrangement Continue Watching already
                            // uses (instant seed, then the settled publish).
                            val early = buildUpcomingSchedule(
                                candidates,
                                sourceDatesByParent = emptyMap(),
                                diag = false
                            )
                            // Same epoch guard as the late publish: a profile
                            // switch that landed mid-build owns the rail now.
                            // Empty is NOT published - Home hides the rail while
                            // the list is empty, and the late pass is the one that
                            // decides whether there is a rail at all.
                            if (epochAtStart == upcomingBuildEpoch && early.isNotEmpty()) {
                                _upcomingSchedule.value = early
                                stats.earlyCards = early.size
                                stats.earlyAtMs = SystemClock.elapsedRealtime() - buildStartedAtMs
                                if (UPCOMING_DIAGNOSTICS) {
                                    val earlyLine =
                                        "early cards=${early.size} " +
                                            "at=+${SystemClock.elapsedRealtime() - buildStartedAtMs}ms"

                                    Log.d("UPCOMING_DIAG", earlyLine)
                                    UpcomingDiagTrace.note(earlyLine)
                                }
                            }

                            // The local leg now runs BEHIND that publish (F4):
                            // its answer replaces the carried cards a few seconds
                            // later, which is the same best-known-first shape the
                            // seed and the settled publish already use. It is
                            // still inside this build, so a failed local leg
                            // republishes the early list rather than dropping it.
                            val localStartedAtMs = SystemClock.elapsedRealtime()
                            val local = loadLocalCaughtUpUpcomingItems()
                            stats.localMs = SystemClock.elapsedRealtime() - localStartedAtMs
                            if (local.isNotEmpty() && upcomingProfileId.isNotBlank()) {
                                // Next launch's early publish (F4). Written behind
                                // the rail: a save can never hold a card, and an
                                // empty answer clears the set (the store's own
                                // rule) rather than repainting what the leg just
                                // dropped.
                                viewModelScope.launch {
                                    LocalNextUpSnapshot.save(
                                        getApplication(),
                                        upcomingProfileId,
                                        local,
                                        kind = SnapshotScope.UPCOMING
                                    )
                                }
                            }

                            val buildStartedAt = SystemClock.elapsedRealtime()
                            val schedule = buildUpcomingSchedule(repaired + simkl + local)
                            stats.buildMs = SystemClock.elapsedRealtime() - buildStartedAt
                            schedule
                        }.getOrElse { error ->
                            // Not a completed build: the failure has its own
                            // summary line, and a timing line over a half-filled
                            // build would only invite a wrong comparison.
                            buildFailed = true
                            val failedLine =
                                "upcoming schedule build failed"

                            Log.e(
                                "UPCOMING_DIAG",
                                failedLine,
                                error
                            )
                            UpcomingDiagTrace.note(failedLine)
                            // Never published (G16): the publish gate below skips
                            // a failed build, so the previous rail stays up.
                            emptyList()
                        }
                    } finally {
                        // One build at a time (`collectLatest` cancels the
                        // previous one before starting the next), and a cancelled
                        // build never publishes - so its numbers are never read.
                        // Cleared here so the next build cannot inherit them.
                        upcomingBuildStats = null
                        upcomingRepairStats = null
                    }

                    // A switch that landed while this build was running owns
                    // the rail now: publishing here would put the outgoing
                    // profile's shows back on screen after it had been cleared
                    // for the incoming one.
                    //
                    // G16: `!buildFailed` rides the same gate, so a build that
                    // threw publishes nothing at all and `_upcomingSchedule`
                    // keeps its last good value. With no previous rail - the
                    // flow still at its initial empty list, or cleared by a
                    // profile switch - nothing is kept and the rail stays
                    // hidden, which is correct: there is no rail to show. The
                    // next `_upNext` emission rebuilds; there is no timer, and
                    // none is wanted (a retry would re-run every expensive leg
                    // with no evidence it would succeed).
                    if (epochAtStart == upcomingBuildEpoch && !buildFailed) {
                        _upcomingSchedule.value = built
                        // One summary line per COMPLETED build (F0), inside the
                        // epoch guard because `total` runs to the publish. A
                        // build the next emission cancelled publishes nothing and
                        // says nothing here - and that absence, beside a present
                        // cwPublish, is itself the signal that builds are being
                        // superseded.
                        if (UPCOMING_DIAGNOSTICS && !buildFailed) {
                            val buildLine =
                                upcomingBuildLine(
                                    stats = stats,
                                    totalMs = SystemClock.elapsedRealtime() - buildStartedAtMs,
                                    cards = built.size
                                )

                            Log.d("UPCOMING_DIAG", buildLine)
                            UpcomingDiagTrace.note(buildLine)
                        }
                    }
                }
        }
    }

    /**
     * The F0 summary line for one completed Upcoming build (spec 2026-11-29).
     *
     * The field names are FIXED - a COPY DIAGNOSTICS paste is read by eye and
     * compared across builds, so a renamed field breaks the comparison. Two
     * splits matter: the repair's `fast`/`derived` (how many cards paid for a
     * season fetch at all) and the builder's `sourceDates`/`titles` (which phase
     * of the build the loop's time went to). `maxShow` names the slowest single
     * card, because a slow per-card fetch and a slow leg want different fixes.
     */
    private fun upcomingBuildLine(
        stats: UpcomingBuildStats,
        totalMs: Long,
        cards: Int
    ): String {
        val slowest =
            stats.maxShowTitle
                ?.takeIf { it.isNotBlank() }
                ?.let { title -> " '$title'" }
                .orEmpty()
        // The early publish travels in THIS line, not in its own trace note: the
        // diag ring keeps 64 lines and the late pass spends most of them on
        // `dropped:`, so the one line that proves the two-phase publish had run
        // was the first casualty (0.9.661 paste, 38.6s build, no `early` at all).
        val early =
            if (stats.earlyCards >= 0) {
                " early=${stats.earlyCards} at=+${stats.earlyAtMs}ms"
            } else {
                " early=none"
            }
        return "upcoming build total=${totalMs}ms " +
            "repair=${stats.repairMs}ms(" +
            "n=${stats.repairCards} fast=${stats.repairFast} " +
            "derived=${stats.repairDerived} " +
            "seasonFetches=${stats.seasonFetches} " +
            "maxShow=${stats.maxShowMs}ms$slowest) " +
            "simkl=${stats.simklMs}ms local=${stats.localMs}ms " +
            "build=${stats.buildMs}ms(" +
            "sourceDates=${stats.sourceDatesMs}ms " +
            "titles=${(stats.buildMs - stats.sourceDatesMs).coerceAtLeast(0L)}ms) " +
            "cards=$cards$early"
    }

    /**
     * Home's personalized row: "Top Picks for You" (see [buildTopPicks]).
     *
     * Empty until the first build lands, and empty again after a failed one -
     * the row is DRAWN only while this list is non-empty (see the screens'
     * `builtinWithContent`), so an empty list means no header and no rail
     * rather than a placeholder or an error card. Home never blocks on it: it
     * is built beside the rails, never awaited by them.
     */
    private val _topPicks =
        MutableStateFlow<List<BlendPick>>(emptyList())

    // Internal, like the pick type itself: the blend's models are this module's
    // own, and both Home surfaces read this flow from inside it.
    internal val topPicks: StateFlow<List<BlendPick>> =
        _topPicks.asStateFlow()

    /**
     * Landscape-card artwork (backdrop + clearlogo) for the picks in
     * [topPicks], filed under [landscapeArtKey] exactly as a rail's own
     * `landscapeArt` is.
     *
     * The row is not a [Rail], so it never went through [applyLandscapeArt] -
     * which is why its landscape cards were drawn from the pick's own TMDB
     * primary backdrop (a poster, when the pick carried no backdrop) with no
     * clearlogo at all: the one row on Home whose cards ignored the landscape
     * shape's artwork rules (field 2026-10-28). Resolved after the picks are
     * published, so the row appears without waiting on one lookup per card, and
     * cleared with the picks so a profile switch cannot leave the outgoing
     * profile's art on the new row.
     */
    private val _topPicksArt =
        MutableStateFlow<Map<String, Pair<String?, String?>>>(emptyMap())

    internal val topPicksArt: StateFlow<Map<String, Pair<String?, String?>>> =
        _topPicksArt.asStateFlow()

    /**
     * Bumped by a profile switch and by every new build; a build from before it
     * must not publish. The list belongs to the profile it was built for, and a
     * build that started for the profile just left would otherwise land on top
     * of the cleared state (the same discipline [upcomingBuildEpoch] applies).
     */
    private var topPicksBuildEpoch = 0L

    private var topPicksJob: Job? = null

    /**
     * Rebuilds "Top Picks for You" for the active profile, off the main thread
     * and off Home's critical path.
     *
     * Bumped and cancelled per call so a profile switch or a manual refresh
     * supersedes the build in flight rather than queueing behind it. A failed
     * build publishes nothing (the row simply hides); a later successful one
     * republishes.
     */
    fun refreshTopPicks() {
        topPicksBuildEpoch += 1
        val epoch = topPicksBuildEpoch
        topPicksJob?.cancel()
        topPicksJob = viewModelScope.launch {
            val picks = runCatchingCancellable { buildTopPicks() }
                .getOrDefault(emptyList())
            if (epoch == topPicksBuildEpoch) {
                _topPicks.value = picks
                if (picks.isEmpty()) _topPicksArt.value = emptyMap()
                // Re-ask for the watched markers now that the row exists. The
                // picks are not a [Rail], so their ids are only in the marker
                // preload while this list is non-empty (see
                // refreshWatchedStatus) - and the refresh that ran before this
                // build finished knew about none of them. Without this the row
                // drew bare posters: no eye on a started title, no checkmark on
                // a finished one (field 2026-10-28).
                refreshWatchedStatus(_rails.value)
            }

            // After the row is up, not before: the cards draw the pick's own
            // backdrop until this lands, and the row must not be held back by
            // a lookup per card.
            if (picks.isNotEmpty()) {
                val art = runCatchingCancellable { resolveTopPicksArt(picks) }
                    .getOrDefault(emptyMap())
                if (epoch == topPicksBuildEpoch && art.isNotEmpty()) {
                    _topPicksArt.value = art
                }
            }
        }
    }

    /**
     * The landscape-card artwork for [picks] - the same resolver the catalog
     * rails use, so the row cannot drift from them again: TMDB's alternate
     * backdrop (or the viewer's chosen still) and TMDB's English clearlogo, or
     * nothing, never the add-on's wordmark.
     *
     * The pick's id is spelled `tmdb:<n>`, the form the rest of Home's
     * app-built rows use, which is also what [landscapeArtKey] files the entry
     * under for the card to read back.
     */
    private suspend fun resolveTopPicksArt(
        picks: List<BlendPick>
    ): Map<String, Pair<String?, String?>> =
        landscapeArtFor(
            requests = picks.map { pick ->
                LandscapeArtRequest(
                    id = "tmdb:${pick.tmdbId}",
                    type = pick.type
                )
            },
            tmdbArtOf = { request -> homeLandscapeArt(request) }
        )

    /**
     * One build of the Top Picks row: seeds, one blend per seed, one merge.
     *
     * The seeds are this profile's most recent COMPLETIONS (the DAO query is
     * profile-scoped, so no other profile's history can seed this row), the
     * blends run concurrently, and the merge is the shared
     * [mergeTopPicksSeeds] - interleaved by seed, deduped across seeds, capped
     * per seed and in total, and scored by each seed's own strength and by how
     * many LIKED seeds agree on a title (see the merge's own note). The two
     * profile-wide filters the other TMDB rails
     * use are applied ONCE to the merged list, exactly as Detail's More Like
     * This applies them to its blend: the kids ceiling and the digital-release
     * filter, never a per-tier copy of either.
     */
    private suspend fun buildTopPicks(): List<BlendPick> {
        val app = getApplication<Application>()
        val repo = tmdbRepository

        val rows = runCatchingCancellable {
            WatchHistoryDatabase.getInstanceScoped(app)
                .watchHistoryDao()
                .getRecentCompletedSeeds(TOP_PICKS_SEED_SCAN)
        }.getOrNull().orEmpty()
        if (rows.isEmpty()) return emptyList()

        val taste = runCatchingCancellable { TasteSignals.snapshot(app) }
            .getOrDefault(TasteSignals.Snapshot())
        // The profile's affinities, gathered ONCE for the whole row: every seed's
        // blend gets the same snapshot and leaves its own evidence out itself
        // (see the blend's leave-the-seeds-out rule). Null/empty changes nothing.
        val profile = runCatchingCancellable { TasteProfileStore.current(app, repo) }
            .getOrNull()
        val seeds = pickTopPicksSeeds(rows, taste, repo)
        if (seeds.isEmpty()) return emptyList()

        val perSeed = coroutineScope {
            seeds.map { seed ->
                async(Dispatchers.IO) {
                    runCatchingCancellable { picksForSeed(app, seed, repo, taste, profile) }
                        .getOrDefault(emptyList())
                }
            }.awaitAll()
        }
        if (perSeed.all { it.isEmpty() }) return emptyList()

        var picks = mergeTopPicksSeeds(
            perSeed = perSeed,
            perSeedCap = TOP_PICKS_PER_SEED,
            rowCap = TOP_PICKS_ROW_CAP,
            // The two things the merge can only learn from the seeds themselves:
            // how strongly each one pulls (a hand-picked 10 over a 7, see
            // TopPicksSeed.strength) and which of them are LIKES at all (the
            // multi-seed overlap bonus is for liked seeds only - a completion
            // seed the viewer never gave a verdict on carries no vote to add up).
            seedStrength = seeds.map { it.strength },
            likeSeeds = seeds.map { it.likedAt > 0L }
        )
        if (picks.isEmpty()) return emptyList()

        if (repo.kidsMaxAge() != null) {
            picks = runCatchingCancellable {
                repo.kidsFilter(picks) { pick -> pick.tmdbId to pick.type }
            }.getOrDefault(picks)
        }
        if (repo.isDigitalFilterEnabled()) {
            picks = runCatchingCancellable {
                repo.filterByHomeAvailability(picks) { pick -> pick.tmdbId to pick.type }
            }.getOrDefault(picks)
        }
        return picks
    }

    /**
     * The seeds, in the order the row reads them: the viewer's LIKED titles
     * first (most recently liked first), then the rest by completion recency.
     *
     * A title the viewer thumbed down is never a seed: the neighbourhood of
     * something they disliked is exactly what the row must not recommend. A
     * completion that cannot be resolved to a TMDB id is skipped and the next
     * one takes its place, so one unresolvable row can never empty the rail.
     *
     * TYPE COVERAGE comes before recency. A series' neighbourhood is series and
     * a film's is films, so a viewer who spent the last few evenings on one show
     * got a row of nothing but shows - the seed list was the three newest
     * completions, and those were two episodes of that show plus its neighbour
     * (field 2026-10-28). The newest title of EACH type is claimed first, and
     * only then do the remaining slots fill newest-first, so a profile with any
     * finished film in its history gets films in the row.
     */
    private suspend fun pickTopPicksSeeds(
        rows: List<WatchHistoryEntity>,
        taste: TasteSignals.Snapshot,
        repo: TmdbRepository
    ): List<TopPicksSeed> {
        // Every resolvable completion in the scan window, newest first. The
        // window (TOP_PICKS_SEED_SCAN) is much deeper than the seed count on
        // purpose: a binge run must not hide the film the viewer finished last
        // week from the coverage pass below.
        val candidates = ArrayList<TopPicksSeed>(TOP_PICKS_SEED_SCAN)
        for (row in rows) {
            if (candidates.size >= TOP_PICKS_SEED_SCAN) break
            val mediaType = seedMediaType(row.type)
            val tmdbId = seedTmdbId(row.parentId, mediaType, repo) ?: continue
            // Only the id flavors the history row can prove are asked about:
            // the resolved IMDB id is looked up only when the profile HAS
            // signals, so a viewer who never pressed a thumb pays nothing.
            //
            // And only for the HEAD of the window: that resolution is a network
            // round-trip per title, so the deep rows - which exist for the
            // type-coverage pass, not for extra seeds - are matched by their
            // tmdb id and their name instead (see TOP_PICKS_TASTE_SCAN).
            val imdbId = if (taste.isEmpty || candidates.size >= TOP_PICKS_TASTE_SCAN) {
                null
            } else {
                runCatchingCancellable { repo.resolveImdbId(tmdbId, mediaType) }.getOrNull()
            }
            if (taste.isDisliked(
                    mediaType = mediaType,
                    title = row.name,
                    year = null,
                    tmdbId = tmdbId,
                    imdbId = imdbId
                )
            ) {
                continue
            }
            candidates += TopPicksSeed(
                tmdbId = tmdbId,
                mediaType = mediaType,
                name = row.name,
                completedAt = row.completedAt ?: 0L,
                likedAt = likedAt(taste, mediaType, row.name, tmdbId, imdbId),
                rating = ratingAt(taste, mediaType, row.name, tmdbId, imdbId)
            )
        }

        // One seed per type first, then the rest by recency. Both types are
        // asked for by name (the blend's own spelling), so a profile with no
        // films simply skips that slot and fills from the shows it has.
        val chosen = ArrayList<TopPicksSeed>(TOP_PICKS_SEEDS)
        SEED_MEDIA_TYPES.forEach { type ->
            if (chosen.size >= TOP_PICKS_SEEDS) return@forEach
            candidates.firstOrNull { it.mediaType == type }?.let { chosen += it }
        }
        for (candidate in candidates) {
            if (chosen.size >= TOP_PICKS_SEEDS) break
            if (candidate !in chosen) chosen += candidate
        }

        return chosen.sortedWith(
            compareByDescending<TopPicksSeed> { it.likedAt > 0L }
                // Among the liked seeds, the STRENGTH of the verdict decides:
                // a hand-picked 10 leads, a thumb-only like sits where an 8
                // would, and like recency breaks the ties that remain.
                .thenByDescending { it.strength }
                .thenByDescending { it.likedAt }
                .thenByDescending { it.completedAt }
        )
    }

    /** One seed's own blend: no franchise tier (the Collections rail owns the saga). */
    private suspend fun picksForSeed(
        app: Application,
        seed: TopPicksSeed,
        repo: TmdbRepository,
        taste: TasteSignals.Snapshot,
        profile: TasteProfile?
    ): List<BlendPick> {
        val detail = repo.getDetailByTmdbId(seed.tmdbId, seed.mediaType) ?: return emptyList()
        return buildRecommendationBlend(
            BlendParams(
                context = app,
                repo = repo,
                detail = detail,
                mediaType = seed.mediaType,
                seedName = seed.name.ifBlank { detail.title ?: detail.name.orEmpty() },
                pickCount = TOP_PICKS_PER_SEED,
                // The Collections rail sits above this row and already carries
                // the viewer's sagas, so a franchise tier here would repeat the
                // synopses of titles Home is already showing.
                includeFranchise = false,
                // Completions only: a title the viewer has merely STARTED stays
                // in the row (badged), because they are still watching it.
                watchedMode = BlendWatchedMode.DROP_COMPLETED,
                dropHidden = true,
                taste = taste,
                profile = profile
            )
        )
    }

    /**
     * The TMDB id a history row's parent names: the two id flavors the app
     * stores, or a resolve for the `tt...` form.
     */
    private suspend fun seedTmdbId(
        parentId: String,
        mediaType: String,
        repo: TmdbRepository
    ): Int? {
        val id = parentId.trim()
        if (id.isEmpty()) return null
        if (id.startsWith("tt")) return repo.resolveTmdbId(id, mediaType)
        return id.removePrefix("tmdb:").toIntOrNull()?.takeIf { it > 0 }
    }

    /** The history row's type, as the recommendation engine spells it. */
    private fun seedMediaType(type: String): String = when (type.lowercase()) {
        "series", "show", "tv" -> "series"
        else -> "movie"
    }

    /**
     * When this seed was LIKED, or 0 when it carries no like - the seed order's
     * first key (see [pickTopPicksSeeds]).
     */
    /**
     * The numeric rating this title carries, or null - the seed order's own
     * strength key. A rating of 4-6 is not a liked seed at all (its derived
     * signal is NONE), so it is the thumbs' liked set that decides membership
     * and this only ranks within it.
     */
    private fun ratingAt(
        taste: TasteSignals.Snapshot,
        mediaType: String,
        title: String?,
        tmdbId: Int,
        imdbId: String?
    ): Int? {
        if (taste.ratingsByKey.isEmpty()) return null
        val keys = TasteSignals.matchKeys(
            mediaType = mediaType,
            ids = listOfNotNull("tmdb:$tmdbId", imdbId),
            title = title,
            year = null
        )
        if (keys.isEmpty()) return null
        return taste.ratingFor(keys)
    }

    private fun likedAt(
        taste: TasteSignals.Snapshot,
        mediaType: String,
        title: String?,
        tmdbId: Int,
        imdbId: String?
    ): Long {
        if (taste.liked.isEmpty()) return 0L
        val keys = TasteSignals.matchKeys(
            mediaType = mediaType,
            ids = listOfNotNull("tmdb:$tmdbId", imdbId),
            title = title,
            year = null
        )
        if (keys.isEmpty() || keys.none { it in taste.liked }) return 0L
        return taste.likedTitles
            .filter { entry -> entry.keys.any { it in keys } }
            .maxOfOrNull { it.updatedAt } ?: 0L
    }

    private data class TopPicksSeed(
        val tmdbId: Int,
        val mediaType: String,
        val name: String,
        val completedAt: Long,
        val likedAt: Long,
        /** The profile's 1-10 rating, when it picked a number rather than a thumb. */
        val rating: Int? = null
    ) {
        /**
         * The ordering strength of a liked seed: the number when there is one,
         * and 8 - the middle of the liked band - for a thumb-only like.
         *
         * 8 is used HERE and nowhere else: the thumb never writes a rating, so
         * this is an ordering question ("is a hand-picked 10 a stronger pull
         * than a thumb?"), not a stored default.
         *
         * Rating strength lands as SEED ORDER first - the seeds' blends are
         * merged from this order ([mergeTopPicksSeeds]), so a 10-rated seed's
         * neighbourhood opens the rail ahead of a 7's and ahead of a thumb-only
         * like's - and then as a per-seed score bonus on every card that seed
         * contributed (numeric-ratings spec §4.2), which is what keeps a strong
         * seed's second card from being ordered as if the number did not exist.
         * The drop for a disliked title (1-3) stays the store's binary veto.
         */
        val strength: Int get() = rating ?: 8
    }

    private val _isLoading =
        MutableStateFlow(true)

    val isLoading: StateFlow<Boolean> =
        _isLoading.asStateFlow()

    private val _cwSettled =
        MutableStateFlow(true)

    /**
     * True once the Continue Watching build has stopped publishing and its art
     * has settled (or timed out) - the gate Home hands its focus marquees
     * (spec 2026-11-30).
     *
     * [isLoading] could not be this signal: it is lowered when the RAIL load
     * completes, and on a rebuild with rails already present it is never raised
     * at all - while the CW rail keeps publishing (31 -> 38 -> 60 cards over
     * ~25s) and decoding art well after. A marquee advances by frame distance,
     * so those saturated frames are exactly the stutter.
     *
     * Starts true: before the first CW build there is nothing to wait for, and a
     * signal starting false would hold every marquee on a Home with no history.
     * [beginCwBuild] closes it; [noteCwSettled] opens it, as does a publish that
     * has no cards to wait for.
     */
    val cwSettled: StateFlow<Boolean> =
        _cwSettled.asStateFlow()

    private val _error =
        MutableStateFlow<String?>(null)

    val error: StateFlow<String?> =
        _error.asStateFlow()

    /**
     * The add-ons whose catalog rows FAILED in the last build.
     *
     * A failed catalog contributes no rail, so the only symptom of an add-on
     * being down was a Home with fewer rows on it; the failure itself existed
     * only in logcat. Named and published so the screen can say so (see
     * [failedAddonsMessage]), and empty on every successful build - a viewer who
     * fixed their add-on must not keep reading yesterday's failure.
     */
    private val _failedAddons =
        MutableStateFlow<List<String>>(emptyList())

    val failedAddons: StateFlow<List<String>> =
        _failedAddons.asStateFlow()

    /**
     * The add-ons that failed during the build now running.
     *
     * Concurrent because the catalog loads inside one build run in parallel;
     * a plain MutableList would be the same race the whole point of which is
     * "which add-on dropped a row".
     */
    private val failedAddonsThisBuild: MutableSet<String> =
        java.util.concurrent.ConcurrentHashMap.newKeySet()

    private val _heroMeta =
        MutableStateFlow<Meta?>(null)

    val heroMeta: StateFlow<Meta?> =
        _heroMeta.asStateFlow()

    /**
     * The last hero resolve FAILED (audit A4).
     *
     * "No meta yet" and "no meta ever" were the same null before this, so the
     * Spotlight panel could only show silence - and its retry lives in the panel,
     * where moving focus away and back used to be the only way to re-trigger the
     * resolve. Reset when a resolve starts and on success; true only after the
     * catch below.
     */
    private val _heroMetaFailed =
        MutableStateFlow(false)

    val heroMetaFailed: StateFlow<Boolean> =
        _heroMetaFailed.asStateFlow()

    private val _heroBackdropUrl =
        MutableStateFlow<String?>(null)

    val heroBackdropUrl: StateFlow<String?> =
        _heroBackdropUrl.asStateFlow()

    /**
     * The resolved BACKDROP for the settled hero title - never a poster (F1,
     * 2026-11-13).
     *
     * [heroBackdropUrl] is the picture the HERO draws, and its chain ends in
     * poster rungs: an alternate TMDB poster at w780, then the add-on's poster,
     * then the card's own. At the hero's size that is a reasonable last resort.
     * At the expanded Spotlight panel's size - 62% of the viewport wide, 16:9 -
     * the same poster is the blur the panel was reported for twice, so the panel
     * gets THIS instead: the backdrop rungs only, or null. A null is not a
     * failure: the panel draws its text tile and says so in the trace.
     *
     * Published with [heroSettledKey], so a screen can tell whose backdrop it is
     * - a picture for another title is as wrong as a small one.
     */
    private val _heroBackdropPicture =
        MutableStateFlow<String?>(null)

    val heroBackdropPicture: StateFlow<String?> =
        _heroBackdropPicture.asStateFlow()

    private val _heroLogoUrl =
        MutableStateFlow<String?>(null)

    val heroLogoUrl: StateFlow<String?> =
        _heroLogoUrl.asStateFlow()

    private val _heroTrailerKey =
        MutableStateFlow<String?>(null)

    val heroTrailerKey: StateFlow<String?> =
        _heroTrailerKey.asStateFlow()

    // Exposes the resolved TMDB detail for the current hero item so the
    // UI can source year/certification from TMDB first (mirroring
    // DetailScreen's tmdbDetail?.releaseYear / tmdbDetail?.certification
    // pattern) and only fall back to the addon Meta's raw fields when
    // TMDB has nothing -- instead of reading year/rating off heroMeta
    // alone, which silently disappears whenever the addon's own Meta
    // resource doesn't supply them.
    private val _heroTmdbDetail =
        MutableStateFlow<TmdbDetail?>(null)

    val heroTmdbDetail: StateFlow<TmdbDetail?> =
        _heroTmdbDetail.asStateFlow()

    /**
     * The hero whose state has been published IN FULL - `"<id>:<type>"` - or
     * null until one has.
     *
     * The screen needs one thing this ViewModel already knows and could not
     * otherwise say: which focused item's words AND art are on screen together.
     * Focus moves in one frame, but a cold item's art lands a third of a second
     * later (p95 over a second, per the session diagnostics), so the hero's copy
     * used to fade in over the PREVIOUS item's picture and then have a second act
     * when the art arrived - the reported switching jump. A resolve publishes
     * everything at once at the end of [resolveHeroMeta]; this is the marker the
     * screen animates on, so a transition happens once per settled item and an
     * item the viewer skips past never gets one at all.
     */
    private val _heroSettledKey = MutableStateFlow<String?>(null)

    val heroSettledKey: StateFlow<String?> =
        _heroSettledKey.asStateFlow()

    private var heroResolveJob: Job? = null

    /**
     * The first genre of every title Home has resolved this session, keyed
     * `"<id>:<type>"` - the same spelling as [heroSettledKey].
     *
     * The TV screensaver draws a genre under a slide's wordmark, and rail items
     * carry none of their own: the only genres Home ever learns are the ones its
     * own resolves read. Two things fill this - the focused hero's resolve, and
     * the idle wait's pass over the pool (see [warmScreensaverPool]) - so a title
     * the viewer never focused still gets its caption.
     *
     * A snapshot state map, not a plain one, because the overlay reads it WHILE
     * COMPOSING a slide: a genre that lands mid-slide (the show is minutes long,
     * the resolve pass runs inside the wait) then redraws that slide's corner
     * immediately instead of waiting for the next ten-second cycle to come back
     * around. Reads are still plain lookups - no I/O, no suspension.
     */
    private val resolvedHeroGenres =
        androidx.compose.runtime.mutableStateMapOf<String, String>().apply {
            // SEEDED FROM DISK, per profile. This map used to start empty on
            // every process, so a television that had been off for weeks drew
            // its first shows with no genre line at all - only the titles the
            // idle wait happened to warm grew labels, slowly. The Fire Stick
            // report (2026-11-21) was exactly that: a cold process with an
            // empty map, while the daily-driven TCL had accumulated one.
            putAll(AppPreferences.getScreensaverGenres(getApplication()))
        }

    /**
     * The resolve-on-slide lookup, and the title it is for.
     *
     * A slide with no known genre kicks the same cache-first detail lookup the
     * idle wait uses, so its label can land mid-slide instead of waiting for a
     * later evening's warm pass. Bounded to ONE lookup: a new slide cancels the
     * previous one, and a title whose genre is already known never asks. This
     * never blocks a slide change - the show keeps moving whether or not the
     * answer arrives.
     */
    private var screensaverGenreJob: Job? = null
    private var screensaverGenreLookupKey: String? = null

    /**
     * The CLEAN backdrop resolved for a pool title, keyed `"<id>:<type>"`.
     *
     * `TmdbHeroArtworkRepository`'s answer, which ranks textless artwork first -
     * the same picture the hero draws - rather than the rail item's raw
     * `background`, which for the built-in TMDB rails is the title's default
     * backdrop and routinely carries the distributor's promo copy. Only URLS that
     * resolved are here: a title missing one is not a slide (see
     * screensaverCleanSlides), so a raw fallback can never reach the screen.
     *
     * Snapshot state so an arming that happens between two frames of the show's
     * own build reads a consistent map rather than a half-written one.
     */
    private val screensaverCleanBackdrops =
        androidx.compose.runtime.mutableStateMapOf<String, String>().apply {
            // SEEDED FROM DISK, per profile - the genre map's pattern, one line
            // of artwork later (spec 2026-11-30, screensaver rotation F3). This
            // memo used to start empty on every process, so a television that
            // had been off for weeks could only show what the current evening's
            // idle wait warmed: thirty titles, in a new order. A backdrop
            // resolved once is now known on every later launch.
            putAll(AppPreferences.getScreensaverBackdrops(getApplication()))
        }

    /**
     * The genre the hero resolved for this title, or null when it has not.
     *
     * A plain map read, no I/O and no suspension: the screensaver calls it while
     * composing a slide. State-observed through [resolvedHeroGenres], so a genre
     * that arrives mid-slide is drawn on it rather than at its next cycle.
     */
    internal fun resolvedHeroGenre(
        id: String,
        type: String
    ): String? = resolvedHeroGenres["$id:$type"]

    /**
     * Remembers one title's genre line in memory AND on disk.
     *
     * The one write path, so the two cannot disagree: the in-memory map is what
     * a slide reads while composing, and the stored line is what makes the map
     * non-empty on the next cold start. A null/blank line is not a resolved
     * genre and writes nothing.
     */
    private fun rememberResolvedScreensaverGenre(key: String, genre: String?) {
        val line = genre?.takeIf { it.isNotBlank() } ?: return
        resolvedHeroGenres[key] = line
        AppPreferences.setScreensaverGenre(getApplication(), key, line)
    }

    /**
     * Resolves the genre for a slide that is being DRAWN with none.
     *
     * The idle wait can only warm so many titles, and a pool is wider than that
     * prefix; a title the show happens to reach first would otherwise stay
     * unlabelled for the whole evening. This is the same cache-first detail
     * lookup the wait uses, kicked from the slide's own composition. At most one
     * is in flight - a new slide cancels the old request - and nothing here is
     * awaited by the overlay: a slide changes on its own clock whether the
     * answer lands or not.
     */
    internal fun requestScreensaverGenre(item: MetaPreview) {
        val key = "${item.id}:${item.type}"
        if (resolvedHeroGenres[key] != null) return
        if (screensaverGenreLookupKey == key) return
        screensaverGenreLookupKey = key
        screensaverGenreJob?.cancel()
        screensaverGenreJob = viewModelScope.launch {
            val detail = safeSuspend { screensaverDetailOf(item) }
            rememberResolvedScreensaverGenre(
                key,
                screensaverGenre(detail?.genres?.map { it.name })
            )
            if (screensaverGenreLookupKey == key) screensaverGenreLookupKey = null
        }
    }

    /**
     * The pool Settings shows while it idles.
     *
     * Settings has no titles of its own, so it borrows Home's: the rails this
     * profile would draw, put through the same clearlogo gate Home's pool uses
     * and then through the ACTIVE profile's ceiling - the rule the billboard
     * pool already applies. A kids profile therefore cannot be shown an adult
     * title on the Settings screen any more than on Home.
     *
     * Suspended because the ceiling is a per-title TMDB check; the Settings
     * screen calls it off the composition and keeps `pool` empty until it
     * answers, which simply means the host has nothing to arm.
     */
    internal suspend fun screensaverPoolForSettings(): List<MetaPreview> {
        val pool = screensaverSlides(_rails.value.flatMap { rail -> rail.items })
        if (tmdbRepository.kidsMaxAge() == null) return pool
        return tmdbRepository.kidsFilterMetas(pool)
    }

    /**
     * The clean backdrop resolved for this title, or null when it has not.
     *
     * Read once, when the overlay arms: a plain lookup with no I/O, so arming
     * never waits on the network.
     */
    internal fun screensaverCleanBackdrop(
        id: String,
        type: String
    ): String? = screensaverCleanBackdrops["$id:$type"]

    /**
     * Resolves the pool's clean artwork and genres WHILE the viewer idles.
     *
     * The screensaver must never make its viewer wait: the show is armed by a
     * timer, and the moment it arms has to be a picture, not a spinner. The idle
     * wait is minutes long, so the work happens here instead - one bounded pass
     * over the pool as it stands when the timer arms, writing into the two caches
     * the overlay reads ([screensaverCleanBackdrops] for the picture and
     * [resolvedHeroGenres] for the corner label).
     *
     * Bounded to [screensaverWarmCandidates]: artwork goes through the hero
     * repository's own cache and semaphore (a rail-warmed title is a cache hit,
     * not a request), and the detail lookups are cache-first too, so a page costs
     * the network the titles it has not already resolved and nothing else. The
     * budget buys only titles that are NOT warm yet (spec 2026-11-30, screensaver
     * rotation F1), which is what lets the resolved set actually grow each wait.
     *
     * Deliberately independent of the focused hero: this never cancels, replaces
     * or delays a focus resolve, and a focus resolving during the wait is
     * unaffected by it. Failures are per title and silent - a title that could
     * not resolve is simply not a slide, and the rest of the show still arms.
     */
    internal suspend fun warmScreensaverPool(items: List<MetaPreview>) {
        var resolved = 0
        var skipped = 0

        // Sampled, not prefixed. The pool arrives in rail order, so taking its
        // first thirty every wait warmed the SAME titles every evening - and the
        // show, which can only draw what warmed, cycled those same titles. A
        // shuffle here (this is already an impure suspend function; the rules'
        // take-30 stays the pure function its tests pin) makes successive waits
        // warm different titles.
        //
        // And the budget is spent on unwarm titles only (spec 2026-11-30,
        // screensaver rotation F1). A warm title in the sample used to be a
        // cache hit that still consumed a slot, so once the memo held ~30
        // titles the wait warmed nothing new and the set stopped growing. Warm
        // titles are now skipped by the same rule that counts the budget, so a
        // wait buys up to thirty NEW slides every time, until the pool is
        // exhausted.
        val batch = screensaverWarmCandidates(
            items = items.shuffled(),
            isWarm = { item ->
                val key = "${item.id}:${item.type}"
                screensaverCleanBackdrops[key] != null && resolvedHeroGenres[key] != null
            }
        )

        batch.forEach { item ->
            val key = "${item.id}:${item.type}"

            // The detail answers both questions: the TMDB id the images route
            // needs (for ids that carry none of their own) and the genre list.
            val detail = safeSuspend { screensaverDetailOf(item) }
            val tmdbId = screensaverTmdbIdOf(item.id) ?: detail?.id

            val cleanBackdrop = if (tmdbId != null && tmdbId > 0) {
                safeSuspend {
                    tmdbHeroArtworkRepository.resolve(
                        id = "tmdb:$tmdbId",
                        type = item.type,
                        tmdbId = tmdbId
                    )
                }?.backdropUrl?.takeIf { it.isNotBlank() }
            } else {
                null
            }

            if (cleanBackdrop != null) {
                screensaverCleanBackdrops[key] = cleanBackdrop
                // Write-through, per profile (spec 2026-11-30, screensaver
                // rotation F3): a backdrop resolved once is known on every later
                // launch, so a cold start does not reset the show to whatever
                // this evening happened to warm.
                AppPreferences.setScreensaverBackdrop(getApplication(), key, cleanBackdrop)
                resolved++
            } else {
                skipped++
            }

            // The overlay's own rule, so the caption cannot be spelled one way
            // here and another in the hero's resolve.
            rememberResolvedScreensaverGenre(
                key,
                screensaverGenre(detail?.genres?.map { it.name })
            )
        }

        // Diagnostics, not UI: a page whose art did not resolve is a network or
        // key question, and it stays a log line rather than an empty state.
        Log.d(
            "HOME_SAVER",
            "Screensaver pre-resolve: $resolved resolved, $skipped skipped, " +
                "${batch.size} of ${items.size} candidates unwarm"
        )
    }

    /**
     * The TMDB detail for a pool item, by the id shape it carries - the same
     * three shapes the hero's own resolve handles: `tmdb:<id>`, a bare numeric
     * id, and an IMDb `tt...` id. Anything else (an add-on's own id) has no
     * TMDB source to ask, so it resolves nothing rather than guessing.
     */
    private suspend fun screensaverDetailOf(item: MetaPreview): TmdbDetail? {
        val id = item.id.trim()
        return when {
            id.startsWith("tmdb:", ignoreCase = true) ->
                id.substringAfter(":").toIntOrNull()?.let {
                    tmdbRepository.getDetailByTmdbId(it, item.type)
                }

            id.toIntOrNull() != null ->
                tmdbRepository.getDetailByTmdbId(id.toInt(), item.type)

            id.startsWith("tt", ignoreCase = true) ->
                tmdbRepository.fetchEnrichedMetaCached(id, item.type)

            else -> null
        }
    }

    /** The TMDB id an item's own id carries, or null when the detail must say. */
    private fun screensaverTmdbIdOf(rawId: String): Int? {
        val id = rawId.trim()
        return when {
            id.startsWith("tmdb:", ignoreCase = true) -> id.substringAfter(":").toIntOrNull()
            else -> id.toIntOrNull()
        }
    }

    /**
     * Like runCatching, but for suspend calls: runCatching swallows
     * CancellationException along with real failures, which lets a
     * canceled coroutine keep running instead of stopping -- it then
     * surfaces later as a fake "failure" further down. This rethrows
     * cancellation and only treats genuine exceptions as null.
     */
    private suspend inline fun <T> safeSuspend(block: () -> T): T? =
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

    /**
     * Waits until the hero art for [artwork] can be DRAWN - not until a clock says
     * so (2026-12-10, "hero takes forever to switch").
     *
     * This replaces the art tier's fixed 600 ms publish gate,
     * which stacked on top of two 150 ms settle windows and put the backdrop URL on
     * screen ~750 ms after focus stopped - before its decode and crossfade. The
     * dwell existed to hide a 1280x720 decode that measured ~500 ms warm, and the
     * fix it was waiting for is readiness:
     *
     *  - the decode happens HERE, through the same request the hero draws with
     *    (url, size and bitmap config, see [warmHeroArtBitmap]), so a warm hit
     *    returns in about a frame and the publish below is immediate;
     *  - a cold title pays its decode now, into the memory entry the draw reads, so
     *    the draw does NOT decode it a second time and the old backdrop holds only
     *    until the bitmap exists;
     *  - a decode that cannot finish in [HERO_ART_READY_TIMEOUT_MS] does not hold
     *    the resolve: the URL publishes anyway and the draw takes over, which is
     *    exactly yesterday's behaviour. A dead host must not pin the previous
     *    title's art to the screen.
     *
     * No per-step churn is introduced: this still runs inside `heroResolveJob`,
     * which [resolveHeroMeta] cancels the moment focus moves, and the job only
     * starts once the host's single settle window has expired. A card merely
     * crossed is never decoded.
     */
    private suspend fun awaitHeroArtReady(artwork: HeroArtwork?) {
        if (artwork?.backdropUrl.isNullOrBlank()) return
        // A decode that runs past the window keeps running behind the draw, which
        // joins that same request instead of starting another (Coil dedupes by
        // url + size): the timeout only stops THIS await from holding the publish.
        withTimeoutOrNull(HERO_ART_READY_TIMEOUT_MS) { heroBackdropDecoded(artwork) }
    }

    /**
     * Decodes [artwork]'s backdrop into the memory entry the hero draws from.
     *
     * The request is [warmHeroArtBitmap]'s, without that method's warm accounting:
     * this decode is the hero's OWN draw moving earlier, not a lookahead warm, and
     * counting it as a warm would report a hit rate that the walk did not earn.
     *
     * @return true when the bitmap is in the cache (a memory hit or a fresh
     *   decode); false when the request failed, in which case the publish proceeds
     *   and the draw reports the failure the way it always has.
     */
    private suspend fun heroBackdropDecoded(artwork: HeroArtwork?): Boolean {
        val url = TmdbRepository.backdropAtWidth(artwork?.backdropUrl) ?: return false
        val application = getApplication<Application>()
        return runCatchingCancellable {
            val result = coil3.SingletonImageLoader.get(application).execute(
                coil3.request.ImageRequest.Builder(application)
                    .data(url)
                    .size(HERO_LOOKAHEAD_BITMAP_WIDTH, HERO_LOOKAHEAD_BITMAP_HEIGHT)
                    // The draw's own config: a software warm writes an entry the
                    // hardware draw never reads (see [warmHeroArtBitmap]).
                    .allowBackdropHardware(application)
                    .build()
            )
            result is coil3.request.SuccessResult
        }.getOrDefault(false)
    }

    fun resolveHeroMeta(
        item: MetaPreview?,
        baseUrl: String? = null
    ) {
        heroResolveJob?.cancel()
        // A new resolve clears the previous failure: the panel goes back to its
        // loading placeholders rather than keeping the RETRY pill up.
        _heroMetaFailed.value = false

        if (item == null) {
            _heroMeta.value = null
            _heroBackdropUrl.value = null
            _heroBackdropPicture.value = null
            _heroLogoUrl.value = null
            _heroTrailerKey.value = null
            _heroTmdbDetail.value = null
            _heroSettledKey.value = null
            return
        }

        val requestedId = item.id
        val requestedType = item.type
        // Remembered for the post-pressure re-warm (dig four §3f): after a trim
        // or a clear the warmed bitmaps are gone, and the next thing that will
        // need them is the hero the viewer is already on - not a focus move that
        // may never come.
        lastWarmedHero = item

        // NOTHING is cleared here any more (spec 2026-11-16, scrolling round
        // three F1).
        //
        // This used to null `_heroMeta` / `_heroTmdbDetail` /
        // `_heroTrailerKey` synchronously, before the 150 ms dwell - three
        // StateFlow writes on every focus change that survived the host
        // debounce, each recomposing the hero scope. A D-pad WALK (the way the
        // screen is actually browsed) therefore paid a hero recomposition per
        // step just for the clearing, and the clearing bought nothing visible:
        // the hero's text tracks focus instantly from the already-known
        // MetaPreview on the screen side (HomeScreen's hero title/meta line),
        // so the only thing the nulls removed was the previous answer the
        // resolve below is about to replace.
        //
        // The previous title's meta, detail, trailer key and ART now all stand
        // until the new resolve publishes over them, which is the same
        // hold-over the art already had and the reason it never flashed.
        // (The very first hero after Home opens has no previous state and
        // resolves from cold - the rail-level prefetch warms that.)

        // The hero-identity key every stage of this switch is measured by, so
        // the trace cannot count one title's URL against another's settle.
        val switchKey = "$requestedId:$requestedType"

        heroResolveJob = viewModelScope.launch {
            // F1 (6880 report, 2026-12-11): the bulk TMDB passes stand aside
            // while this resolve runs - the hero shares the box's CPU, decode
            // threads and API permits with a 23 s CW walk and a 15.5 s Upcoming
            // leg, and it is the only one of them the viewer is looking at. The
            // lane is released on every exit path, cancellation included.
            HeroLane.begin()
            try {
                // ONE settle clock (2026-12-10, F1). Both callers - HomeHeroHost
                // and SpotlightHeroFocusDriver - already wait the same 150 ms
                // window before calling this, so the 150 ms this job used to
                // delay a second time was pure stacking: every hero switch paid
                // it twice. The stillness guarantee is the caller's, and it is
                // what makes the legs below safe to start immediately.
                //
                // The start of this job is the settle instant the hero-switch
                // line measures from: focus stopped, and the resolve that the
                // viewer is waiting for began.
                HeroSwitchTrace.settled(switchKey)

                // F1 (spec 2026-12-11): the switch publishes the art this
                // process already KNOWS on this frame, before any leg is
                // awaited. The 6898 paste measured `resolveP50=596ms` with
                // `drawP50=29ms` - the bitmap and the draw are not the switch,
                // the artwork URL lookup is, and the lookahead had already
                // resolved that URL for most of the cards walked over. A known
                // URL is now a publish, not something to re-resolve: the
                // lookahead's own answer, then the artwork repository's, then
                // the detail's last choice, then the card's own background.
                // Bitmap readiness still governs the SWAP below, and the fresh
                // legs refine the same fields in place.
                val quickTmdbId = when {
                    requestedId.trim().startsWith("tmdb:", ignoreCase = true) ->
                        requestedId.trim().substringAfter(":").toIntOrNull()

                    requestedId.trim().toIntOrNull() != null ->
                        requestedId.trim().toIntOrNull()

                    else -> null
                }
                val warmArt = HeroArtWarmCache.peek(requestedId, requestedType)
                val cachedArt = tmdbHeroArtworkRepository.peek(
                    requestedType,
                    quickTmdbId ?: warmArt?.tmdbId
                )
                // The detail's rung is deliberately not read here: the only
                // detail in hand is the PREVIOUS title's, and publishing that
                // under this title's key is the hold-over the screen already
                // does by drawing the old backdrop until the new one is ready.
                // It arrives as a refinement when the info leg answers.
                val knownBackdrop = heroFirstBackdrop(
                    warm = warmArt?.backdropUrl,
                    artworkCache = cachedArt?.backdropUrl,
                    detailBackdrop = null,
                    cardBackground = item.background
                )
                val knownLogo = heroFirstLogo(warmArt?.logoUrl, cachedArt?.logoUrl)
                knownBackdrop?.let { _heroBackdropUrl.value = it }
                knownLogo?.let { _heroLogoUrl.value = it }
                if (knownBackdrop != null) HeroSwitchTrace.resolved(switchKey)

                // The near-field warms are NOT here any more (spec 2026-11-17,
                // F1). They fire from the focus handler instead, through
                // [warmHeroFocus], before the settle window even starts. What
                // stays gated by the window is what this job PUBLISHES.

                coroutineScope {
                    val addonMetaDeferred = async {
    val resolvedBaseUrl =
        baseUrl?.takeIf { it.isNotBlank() }
            ?: findBaseUrlForMeta(item)

    if (resolvedBaseUrl.isNullOrBlank()) {
        probeInstalledAddonsForMeta(requestedId, requestedType)
    } else {
        safeSuspend {
            repository.getMeta(
                baseUrl = resolvedBaseUrl,
                type = requestedType,
                id = requestedId
            )
        } ?: probeInstalledAddonsForMeta(requestedId, requestedType)
    }
}

                    val tmdbDetailDeferred = async {
                        safeSuspend {
                            when {
                                requestedId.trim().startsWith("tmdb:", ignoreCase = true) -> {
                                    requestedId.trim()
                                        .substringAfter(":")
                                        .toIntOrNull()
                                        ?.let {
                                            tmdbRepository.getDetailByTmdbId(
                                                it,
                                                requestedType
                                            )
                                        }
                                }

                                requestedId.trim().startsWith("tt", ignoreCase = true) -> {
                                    // full = true: the hero strip below draws
                                    // the cast line (tmdb.credits) and the
                                    // trailer (videos) off this exact object.
                                    tmdbRepository.fetchEnrichedMetaCached(
                                        requestedId.trim(),
                                        requestedType,
                                        full = true
                                    )
                                }

                                requestedId.trim().toIntOrNull() != null -> {
                                    // Bare numeric id, no "tmdb:"/"tt" prefix — some
                                    // catalog-only addons (e.g. Top Today) emit these.
                                    requestedId.trim().toIntOrNull()?.let {
                                        tmdbRepository.getDetailByTmdbId(
                                            it,
                                            requestedType
                                        )
                                    }
                                }

                                else -> null
                            }
                        }
                    }

                    // Resolve the TMDB id up front when the request id already
                    // carries one, so the hero-artwork call runs in PARALLEL with
                    // the meta/detail lookups instead of waiting for them. That
                    // makes the clearlogo land before the user scrolls away on a
                    // cold start. For a `tt` id the id is the detail's, but a
                    // title this process has already resolved carries its own
                    // tmdb id in the warm cache - so a second visit starts the
                    // artwork leg beside the enriched detail instead of behind
                    // it (spec 2026-12-11, F1).
                    val artworkDeferred = async {
                        val artworkTmdbId = quickTmdbId
                            ?: HeroArtWarmCache.peek(requestedId, requestedType)?.tmdbId
                            ?: tmdbDetailDeferred.await()?.id

                        if (artworkTmdbId == null || artworkTmdbId <= 0) {
                            return@async null
                        }

                        try {
                            tmdbHeroArtworkRepository.resolve(
                                id = "tmdb:$artworkTmdbId",
                                type = requestedType,
                                tmdbId = artworkTmdbId
                            )
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(
                                "HOME_HERO",
                                "Artwork lookup failed: title=${item.name}, tmdbId=$artworkTmdbId",
                                e
                            )
                            null
                        }
                    }

                    // Early publish: backdrop + clearlogo go up the moment
                    // the artwork fetch answers, NOT when the whole meta
                    // chain finishes — the addon probe / detail lookup are
                    // the slow legs, and holding the art hostage behind
                    // them is what made the hero show a plain title for a
                    // beat before the backdrop/logo appeared. Metadata
                    // (year, synopsis, cast) still lands with finalMeta.
                    // The settled marker's two legs (2026-12-10, F1).
                    //
                    // `_heroSettledKey` used to publish only after the add-on
                    // meta leg answered, so the slowest network round trip held
                    // the marker - and with it the expanded panel's backdrop,
                    // logo and counts - even though the text and the art were
                    // already on screen. It now publishes when those two are up
                    // (or when the art says it has none), and the add-on leg
                    // refines the same fields in place afterwards, exactly as the
                    // text already does.
                    val readyLegs = java.util.concurrent.atomic.AtomicInteger(0)
                    fun markHeroLegReady() {
                        if (readyLegs.incrementAndGet() != 2) return
                        _heroSettledKey.value = "$requestedId:$requestedType"
                    }

                    launch {
                        val earlyArt = artworkDeferred.await()
                        // F2 (spec 2026-11-15, scrolling round two), rewritten
                        // from a dwell to readiness (2026-12-10, F1): the art
                        // FETCH still runs in parallel and at meta time, but the
                        // publish now waits for the BITMAP, not for 600 ms of
                        // stillness. A warm hit publishes in about a frame, a cold
                        // title holds the previous backdrop only until its decode
                        // lands, and a card merely crossed is never decoded -
                        // this job is cancelled the moment focus moves.
                        awaitHeroArtReady(earlyArt)
                        // F1 (2026-12-11): the art is decoded and now published,
                        // so the switch can paint it on the next frame. Both
                        // stages are timed before the marker wakes the panel, so
                        // the trace's numbers cover the same work the viewer
                        // waited for.
                        HeroSwitchTrace.ready(switchKey)
                        earlyArt?.backdropUrl
                            ?.takeIf { it.isNotBlank() }
                            ?.let { _heroBackdropUrl.value = it }
                        HeroSwitchTrace.resolved(switchKey)
                        earlyArt?.logoUrl
                            ?.takeIf { it.isNotBlank() }
                            ?.let { _heroLogoUrl.value = it }
                        // The resolved answer is filed for the next visit, with
                        // the tmdb id it came from: that id is what lets a `tt`
                        // card's next switch start art without the detail.
                        earlyArt?.let { art ->
                            HeroArtWarmCache.put(
                                requestedId,
                                requestedType,
                                HeroArtWarmCache.Known(
                                    backdropUrl = art.backdropUrl,
                                    logoUrl = art.logoUrl,
                                    tmdbId = quickTmdbId
                                        ?: _heroTmdbDetail.value?.id
                                )
                            )
                        }
                        // A title with no backdrop is an answer too: the hero has
                        // nothing to wait for, so the marker must not wait either.
                        markHeroLegReady()

                        // The hero-size warm is NOT fired here any more
                        // (0.9.400): this is the frame the hero draws in, so a
                        // warm started here could only decode the same bitmap a
                        // second time - which is what the 0.9.399 walk measured
                        // (`heroWarms=10` beside `hits=2 misses=12`). It runs
                        // from the focus arrival instead, debounced to the card
                        // the walk settles on ([warmHeroLookahead]).
                    }

                    // The info leg gets the same head start as the art, and
                    // for the same reason. The TMDB detail carries the year,
                    // certification, status, season/episode count, synopsis
                    // and cast the hero prints - and behind a rail prefetch
                    // it answers from the cache in a frame or two, while the
                    // add-on meta leg is a network round trip to the add-on
                    // that is routinely the slowest thing on this screen.
                    // Publishing it as it lands is what stops the hero's info
                    // line and synopsis from sitting empty until the add-on
                    // answers. The composite Meta still follows below with
                    // finalMeta and refines the same fields; the trailer key
                    // published here arms the pre-playback source resolve
                    // that much earlier (HomeHeroHost pre-warms on the key).

                    launch {
                        val earlyDetail = tmdbDetailDeferred.await()
                        if (earlyDetail != null) {
                            _heroTmdbDetail.value = earlyDetail
                            _heroTrailerKey.value = heroTrailerKeyOf(earlyDetail)
                        }
                        // F2 (spec 2026-11-16, scrolling round three): the hero's
                        // TEXT is published HERE, from the TMDB leg, instead of
                        // being held until the add-on answered.
                        //
                        // The add-on's meta is a network round trip to whatever
                        // add-on owns the row, and it used to gate the composite
                        // Meta: year, rating, synopsis and cast waited for it even
                        // though this exact object has just supplied them. The
                        // add-on leg below now REFINES this Meta in place when it
                        // lands, so the hero's text never sits on placeholders
                        // waiting on a remote catalog.
                        _heroMeta.value = buildHeroMeta(
                            item = item,
                            requestedId = requestedId,
                            requestedType = requestedType,
                            addonMeta = null,
                            tmdb = earlyDetail,
                            // No artwork leg yet: the art tier publishes on its
                            // own readiness path, so this is only the Meta's own
                            // fallback chain (the card's own backdrop today).
                            backdrop = earlyDetail?.backdropPath
                                ?.takeIf { it.isNotBlank() }
                                ?.let { TmdbRepository.BACKDROP_BASE + it }
                                ?: item.background,
                            logo = null
                        )
                        // Text is the marker's other leg (see markHeroLegReady).
                        markHeroLegReady()
                    }

                    val resolvedAddonMeta = addonMetaDeferred.await()
                    val resolvedTmdbDetail = tmdbDetailDeferred.await()

                    val resolvedTmdbId =
                        when {
                            requestedId.trim().startsWith("tmdb:", ignoreCase = true) -> {
                                requestedId.trim()
                                    .substringAfter(":")
                                    .toIntOrNull()
                            }

                            requestedId.trim().toIntOrNull() != null -> {
                                // Bare numeric id (e.g. Top Today) -- use it
                                // directly as the tmdb id instead of relying
                                // on resolvedTmdbDetail?.id, which wasn't
                                // reliably echoing it back and was silently
                                // skipping heroArtwork (and therefore the
                                // clearlogo) for every item on this path.
                                requestedId.trim().toIntOrNull()
                            }

                            else -> resolvedTmdbDetail?.id
                        }

                    val heroArtwork = artworkDeferred.await()

// TMDB's English wordmark, and NOTHING else - the same rule
// the screen was already fixed to (56e59c64): an add-on's art.logo is
// whatever language that add-on's metadata carries, so falling back to it
// put a localized wordmark back in the hero as a clearlogo beside the
// title text. That commit removed the screen-side fallbacks and left these
// two here, so the bug survived through _heroLogoUrl; a null simply draws
// no brand mark, which is the intended state when TMDB has no logo.
val resolvedLogo = heroArtwork?.logoUrl?.takeIf { it.isNotBlank() }

Log.d(
    "HOME_HERO",
    "Hero artwork: title=${item.name}, rawId=$requestedId, " +
        "tmdbId=$resolvedTmdbId, logo=${resolvedLogo != null}, " +
        "artworkLogo=${heroArtwork?.logoUrl}"
)

                    // The backdrop rungs on their own (F1, 2026-11-13).
                    //
                    // Split out of [resolvedBackdrop] so the panel can draw the
                    // picture its size deserves and NOTHING ELSE: the poster
                    // rungs below exist for the hero, where a poster at hero
                    // size is a last resort, but at the expanded panel's size a
                    // poster is the reported blur under another name. Same
                    // chain, same fetches - only the poster tail is excluded.
                    val resolvedBackdropPicture =
                        heroArtwork?.backdropUrl?.takeIf { it.isNotBlank() }
                            ?: resolvedTmdbDetail?.backdropPath
                                ?.takeIf { it.isNotBlank() }
                                ?.let { TmdbRepository.BACKDROP_BASE + it }
                            ?: resolvedAddonMeta?.background?.takeIf { it.isNotBlank() }
                            ?: item.background?.takeIf { it.isNotBlank() }

                    val resolvedBackdrop =
                        resolvedBackdropPicture
                            // Poster fallback for backdrop-less titles:
                            // prefer an ALTERNATE TMDB poster so the hero
                            // doesn't display the exact image the focused
                            // rail card shows.
                            ?: resolvedTmdbDetail?.alternatePosterPath()
                                ?.takeIf { it.isNotBlank() }
                                ?.let { tmdbImage(it, "w780") }
                            ?: resolvedAddonMeta?.poster?.takeIf { it.isNotBlank() }
                            ?: item.poster?.takeIf { it.isNotBlank() }

                    val finalMeta = buildHeroMeta(
                        item = item,
                        requestedId = requestedId,
                        requestedType = requestedType,
                        addonMeta = resolvedAddonMeta,
                        tmdb = resolvedTmdbDetail,
                        backdrop = resolvedBackdrop,
                        logo = resolvedLogo
                    )
                    _heroMeta.value = finalMeta
                    // NOTE: finalMeta is null whenever resolvedAddonMeta is null (addon has
                    // no "meta" resource — true for catalog-only addons like Top Today).
                    // resolvedLogo/resolvedBackdrop are resolved independently above (TMDB
                    // + heroArtwork), so publish them on their own state regardless of
                    // whether finalMeta exists, instead of losing them via the ?.copy() above.
                    // Art is the SLOW tier: the same readiness wait as the early
                    // publish above (2026-12-10, F1), which at this point is a
                    // memory hit for the bitmap that publish already decoded -
                    // so it costs about a frame and the published set is
                    // byte-identical to yesterday's.
                    awaitHeroArtReady(heroArtwork)
                    _heroBackdropUrl.value = resolvedBackdrop
                    _heroBackdropPicture.value = resolvedBackdropPicture
                    _heroLogoUrl.value = resolvedLogo
                    _heroTmdbDetail.value = resolvedTmdbDetail
                    _heroTrailerKey.value = heroTrailerKeyOf(resolvedTmdbDetail)
                    // Last: the marker says the whole set above is published, so
                    // a screen that reads it can never animate over a half-set
                    // hero (see [heroSettledKey]).
                    _heroSettledKey.value = "$requestedId:$requestedType"

                    // ...and the same answer, remembered for the screensaver's
                    // corner label (see resolvedHeroGenres). The rule for
                    // "which genre" is the overlay's own, so the caption cannot
                    // spell it one way here and another there.
                    rememberResolvedScreensaverGenre(
                        "$requestedId:$requestedType",
                        screensaverGenre(finalMeta.genres)
                    )

                    Log.d(
                        "HOME_HERO",
                        "Hero resolved: title=${item.name}, id=$requestedId, type=$requestedType, tmdbId=$resolvedTmdbId, logo=${resolvedLogo != null}, backdrop=${resolvedBackdrop != null}, trailer=${_heroTrailerKey.value != null}"
                    )

                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Expected when the user moves focus before this item's
                // enrichment finishes (resolveHeroMeta cancels the previous
                // heroResolveJob). Not a real failure -- rethrow so the
                // coroutine machinery can clean up normally, and don't touch
                // hero state here; the newly-focused item's own job will set
                // it. Logging/nulling this out was causing the hero to flash
                // blank (including the clearlogo) on every fast rail scroll.
                throw e
            } catch (e: Exception) {
                Log.w(
                    "HOME_HERO",
                    "Hero enrichment failed for ${item.name}: ${e.message}",
                    e
                )
                _heroMeta.value = null
                _heroBackdropUrl.value = null
                _heroBackdropPicture.value = null
                _heroLogoUrl.value = null
                _heroTrailerKey.value = null
                _heroTmdbDetail.value = null
                _heroMetaFailed.value = true
                // A failed resolve never settles: without this the previous
                // item's marker would still name the item the hero is showing,
                // and its copy would animate as though the art had arrived.
                _heroSettledKey.value = null
            } finally {
                // Every exit path, cancellation included: a focused-then-passed
                // card must not leave the bulk passes parked behind a lane
                // nobody is holding.
                HeroLane.end()
            }
        }
    }

    /**
     * The hero's composite Meta, built from whatever legs have answered
     * (spec 2026-11-16, scrolling round three F2).
     *
     * One spelling, called TWICE: once as soon as the TMDB leg answers - which
     * behind a rail prefetch is a cache hit, and in any case is not the add-on
     * round trip - and again when the add-on meta lands, refining the same
     * fields in place. The hero's text therefore never sits on placeholders
     * waiting for an add-on, which was the second half of the walk-step cost:
     * the old code awaited the SLOWEST leg before publishing anything textual.
     */
    private fun buildHeroMeta(
        item: MetaPreview,
        requestedId: String,
        requestedType: String,
        addonMeta: Meta?,
        tmdb: TmdbDetail?,
        backdrop: String?,
        logo: String?
    ): Meta = addonMeta?.copy(
    logo = logo ?: addonMeta.logo,
    background = backdrop ?: addonMeta.background,
    description =
        addonMeta.description
    ?.trim()
    ?.takeIf { it.isNotBlank() }
            ?: tmdb
                ?.displayDescription()
            ?: item.description,

    // Year and score, from TMDB when the add-on sent neither. An add-on is
    // authoritative about its own catalog entry, but plenty of them ship a
    // preview with a name and artwork and nothing else - the pinned "Top
    // Today" rails are the extreme case, and a catalog-only add-on resolves
    // no meta at all (which is why the `?:` below already fills both from
    // TMDB). Filling them here too means every reader of this Meta gets the
    // same answer instead of each one re-deriving a fallback, and it costs
    // nothing: tmdb is resolved for this hero either way.
    releaseInfo =
        addonMeta.releaseInfo
    ?.trim()
    ?.takeIf { it.isNotBlank() }
            ?: tmdb?.releaseYear(),
    imdbRating =
        addonMeta.imdbRating
    ?.trim()
    ?.takeIf { it.isNotBlank() }
            ?: tmdb?.displayRating()
) ?: tmdb?.let { detail ->
    Meta(
        id = requestedId,
        type = requestedType,

        name = detail.name
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: detail.title
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            ?: item.name,

        poster = detail.posterPath
            ?.takeIf { it.isNotBlank() }
            ?.let(TmdbRepository.POSTER_BASE::plus)
            ?: item.poster,

        background = backdrop,
        logo = logo,

        description = detail.displayDescription(),
        releaseInfo = detail.releaseYear(),
        imdbRating = detail.displayRating(),
        runtime = detail.displayRuntime(),
        language = detail.displayLanguage(),
        country = detail.displayCountry(),

        genres = detail.genres
            .map { it.name.trim() }
            .filter { it.isNotEmpty() }
            .takeIf { it.isNotEmpty() },

        cast = detail.credits?.cast
            ?.map { it.name.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.take(12)
            ?.takeIf { it.isNotEmpty() },

        director = detail.credits?.director()
            ?.name
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(::listOf)
    )
} ?: Meta(
    id = requestedId,
    type = requestedType,
    name = item.name,
    poster = item.poster,
    background = backdrop ?: item.background,
    logo = logo,
    description = item.description
)

    /**
     * Re-warms the hero and the rail tiles if the bitmap cache was trimmed or
     * cleared since the last time this ran (dig four, 2026-11-16, §3f).
     *
     * The dig's gap: "no re-warm exists after any trim or clear". Every warm in
     * this ViewModel is driven by a resolve, and a resolve is driven by a focus
     * change - so after a backgrounding trim, the hero the viewer returns to
     * sits on a disk decode until they move, and the tiles around it decode on
     * first sight. Home calls this on resume; the epoch tells it whether there
     * is anything to do.
     *
     * Cheap by construction: a no-op when the epoch has not moved, and one warm
     * pass (the same two the resolve already runs) when it has.
     */
    fun reWarmIfCachesWereReleased() {
        val epoch = MemoryPressure.imageCacheRevision()
        if (epoch == lastImageCacheEpoch) return
        lastImageCacheEpoch = epoch
        val item = lastWarmedHero ?: return
        warmHeroLookahead(item)
        warmRailTiles(item)
    }

    // ── The phone Home billboard ──────────────────────────────────────
    //
    // The mobile Home's hero slot is a cycling billboard (see [BillboardPage]
    // and ui/home/BillboardRules.kt). The TV hero follows focus; a phone has no
    // focus, so before this nothing ever drove a hero there and the slot never
    // rendered. ADDITIVE by contract: the TV's hero flows above keep their exact
    // behavior, and nothing below reads or writes any of them - the billboard
    // owns its own state, and the television's hero is untouched.

    /**
     * The billboard's pages, in feed order, seeded up front and settled one by
     * one (see [BillboardPage]).
     */
    private val _billboardPages =
        MutableStateFlow<List<BillboardPage>>(emptyList())

    val billboardPages: StateFlow<List<BillboardPage>> =
        _billboardPages.asStateFlow()

    /**
     * Whether the CURRENT deal has an answer: a pool with titles in it, or a
     * pool that came up empty (the empty-feed path).
     *
     * It exists for the entry hold (spec 2026-11-13, F1). The hold used to be a
     * frame count - 90 frames, about 1.5 s - while the billboard settles on DATA
     * time: the field paste from a cold TCL had `home.railsReady = 8641ms`, so
     * the hold was over seven seconds before the first page landed, focus fell to
     * a rail card, and the hero item was scrolled out and disposed. This is the
     * one signal that says "the hero has something to show" without the Home
     * having to collect the page list and recompose on every art resolve.
     *
     * A DEALT pool answers it (spec 2026-11-29, F4), not the first settled page:
     * a page before its art draws the item's poster, so waiting for art held the
     * rails out of reach for work that had nothing to do with them. The 15 s cap
     * and the screen's own D-pad release still bound the hold, and an empty deal
     * still answers, so a hold can never outlive a billboard that is not coming.
     */
    private val _billboardReady = MutableStateFlow(false)

    val billboardReady: StateFlow<Boolean> =
        _billboardReady.asStateFlow()

    /**
     * The default feed: TMDB trending of the day, movie and TV interleaved by
     * rank (see [billboardInterleaveFeeds]).
     *
     * Loaded once per Home visit at most, and only when the billboard is armed,
     * because a viewer who turned the billboard off should not pay two TMDB
     * calls for it on every launch.
     */
    private val _billboardTrendingDay =
        MutableStateFlow<List<MetaPreview>>(emptyList())

    val billboardTrendingDay: StateFlow<List<MetaPreview>> =
        _billboardTrendingDay.asStateFlow()

    private var billboardResolveJob: Job? = null
    private var billboardTrendingJob: Job? = null

    /** The ceiling pass's own job, so a newer pool request supersedes it. */
    private var billboardPoolJob: Job? = null

    /** The last pool the screens asked for, re-requested on a profile switch (F2). */
    private var billboardRequestedItems: List<MetaPreview>? = null

    /**
     * A deal held back until its first page settles (spec 2026-11-30, F1.3).
     *
     * Non-null only while the hero is showing an older pool AND the newer deal
     * shares no key with that pool's settled pages - a genuine replacement, the
     * one case where nothing can be carried forward. Publishing it immediately
     * would leave the hero with zero settled pages, which disposes it and drops
     * the viewer's focus to Continue Watching. So it resolves here, off screen,
     * and [publishHeldPage] publishes the whole list once it has a settled page.
     * Null the rest of the time.
     */
    private val billboardPendingPages = MutableStateFlow<List<BillboardPage>?>(null)

    /** The ceiling the held deal's pool was filtered for (see [billboardPoolFor]). */
    private var billboardPendingFor: String? = null

    /** True once the held deal has been published, so a hold publishes exactly once. */
    private var billboardHeldPublished = false

    /**
     * Titles whose rail art is burned-in promo art, so the hero may only use
     * TMDB's own (Home M2). Kept beside [billboardRequestedItems] for the same
     * reason: a profile switch re-asks for the pool, and it must re-ask with the
     * same rule.
     */
    private var billboardTmdbOnlyIds: Set<String> = emptySet()

    /**
     * The profile key the PUBLISHED pool was filtered for - "<id>:<kidsMaxAge>",
     * the spelling [loadBillboardTrendingDay] uses for its cached feed.
     */
    private var billboardPoolFor: String? = null

    /**
     * Bumped when the billboard's feed must not be published at all - today
     * only a profile switch, whose pages (and settled state) belong to the
     * profile being left. A resolve already in flight carries the epoch it
     * started with and drops its result when it no longer matches.
     */
    private var billboardResolveEpoch = 0

    /**
     * Two or three resolves in flight at once, per the spec.
     *
     * Three, not ten: every page resolves a TMDB detail and a hero-artwork
     * lookup, and the billboard paints behind an already-usable first page, so
     * the rest may arrive at a browsing pace. It is also never the whole screen's
     * worth of requests at once on a phone's connection.
     */
    private val billboardResolveSemaphore = Semaphore(permits = 3)

    /**
     * Empties the billboard - what a hidden slot (the toggle off) asks for, so a
     * resolve in flight cannot publish pages over a Home that hides them.
     */
    fun clearBillboard(reason: String) {
        billboardResolveJob?.cancel()
        billboardResolveJob = null
        // The ceiling pass is a hop of its own now (spec 2026-11-12): a pool it
        // is still filtering must not publish pages over a cleared billboard.
        billboardPoolJob?.cancel()
        billboardPoolJob = null
        // A held deal belongs to the billboard being cleared (F1.3): it must not
        // publish over a hidden slot if its first page lands after the clear.
        billboardPendingPages.value = null
        billboardPendingFor = null
        billboardHeldPublished = false
        _billboardPages.value = emptyList()
        // A cleared billboard is an ANSWER for the entry hold (F1): nothing is
        // coming, so the list must not keep sitting at the hero for it.
        _billboardReady.value = true
        // Why the slot went empty is one of the two things the paste must be
        // able to tell apart (spec 2026-11-12, F2): a billboard hidden by the
        // toggle and one whose feed resolved to nothing look identical on screen.
        SpotlightDiagTrace.billboardCleared(reason, billboardResolveEpoch)
    }

    /**
     * Resolves [items] into billboard pages, atomically per page.
     *
     * The list is SEEDED immediately (feed order, so the pager's page count and
     * order never move under a swipe) with each item's preview copy and no art;
     * each page then flips to settled on its own as its resolve lands. A page
     * before its art arrives draws the item's poster fallback, which is exactly
     * what MobileHero already does with a backdrop-less title.
     *
     * Called from the screen's own effect, keyed on the feed, so a re-composition
     * that carries the same feed is a no-op: art the viewer is already looking at
     * is never re-resolved just because a watched-status tick repainted Home.
     */
    fun resolveBillboard(
        items: List<MetaPreview>,
        /**
         * Titles whose own rail art must never reach the hero (spec audit
         * 2026-11-18, Home M2).
         *
         * The pinned "Top ... Today" rows carry burned-in promo text and
         * service badges in their backgrounds, which is why the rail side takes
         * TMDB art or nothing (`tmdbOnly` in [warmLandscapeArt]). The billboard's
         * fallback rungs did not know that rule, so a Top Today page fell through
         * to the rail's badged art - briefly on every page before its resolve
         * landed, and PERMANENTLY on any title TMDB has no backdrop for, because
         * the first-frame hold keeps whatever the page first showed.
         *
         * The screens know which rails are pinned (they build the feed sources),
         * so they name the titles; the hero decides the art.
         */
        tmdbOnlyIds: Set<String> = emptySet()
    ) {
        // The pool the viewer's screens last asked for, kept so a PROFILE SWITCH
        // can ask for it again under the new ceiling (F2). The screens' effects
        // key on the feed's VALUE, and an equal rail list after a switch is no
        // change at all - so without this the new profile kept the old pool.
        billboardRequestedItems = items
        billboardTmdbOnlyIds = tmdbOnlyIds
        SpotlightDiagTrace.billboardFeed(
            keys = AppPreferences.getHomeBillboardFeeds(getApplication()),
            trendingDaySize = _billboardTrendingDay.value.size,
            merged = items.size
        )
        val profile = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
        val forProfile = "${profile?.id}:${profile?.kidsMaxAge}"
        // One hop, because the ceiling pass and the digital-release filter are
        // suspends (each resolves through the shared enriched-detail cache). The
        // epoch is captured BEFORE them, so a filter that lands after a profile
        // switch is dropped exactly like a resolve would be.
        val epoch = billboardResolveEpoch
        billboardPoolJob?.cancel()
        billboardPoolJob = viewModelScope.launch {
            val pool = billboardKidsSafePool(items)
            if (epoch != billboardResolveEpoch) return@launch
            // The digital-release filter runs HERE, at the same choke point as
            // the ceiling (spec 2026-11-17, F1/F2): on the ceiling-passed pool,
            // in this same hop and under the same epoch guard, so every pool that
            // reaches the dealer - the chosen feed, the walked default fallback
            // and the kids rails - is filtered once, and a filter that lands
            // after a profile switch is dropped exactly like a resolve would be.
            // The shared implementation is gated on the Settings switch itself,
            // so with the filter OFF the pool is the ceiling's, unchanged (F3).
            val available = applyDigitalAvailabilityFilter(pool)
            if (epoch != billboardResolveEpoch) return@launch
            publishBillboardPool(available, forProfile, tmdbOnlyIds)
        }
    }

    /**
     * The billboard's pool for the active profile: the chosen feed, whatever its
     * source, put through the SAME ceiling rule Up Next and the catalog rails
     * use (spec 2026-11-12, F1).
     *
     * This is the choke point because it is the last gate before a page is dealt
     * and every surface reaches it - the phone's hero and the TV's Spotlight hero
     * both resolve through [resolveBillboard], so neither can list a rail the
     * other filters. No ceiling (an adult profile) returns the feed untouched:
     * one null check, no list copy, no reorder. The digital-release filter is the
     * caller's second pass over this pool (spec 2026-11-17), so it sees every
     * rung of this fallback and none of them can reintroduce an unreleased movie.
     *
     * A ceiling-thinned feed falls back to the walked default pool (F3), and to
     * the kids rails when even that is empty (spec 2026-11-16, F1). The threshold
     * is [BILLBOARD_MAX_PAGES], the "full" the trending walk itself aims at: a
     * strict ceiling can keep three titles out of a forty-title rail, and three
     * is not a billboard - it is a hero with almost nothing to swipe to. The
     * walk's default feed is already ceiling-filtered per page and walked to full,
     * and the kids rails are ceiling-filtered by their own build, so those are the
     * pools that are kids-safe AND long. The fallback only ever REPLACES the feed
     * with more titles: when the best fallback is no longer than what the chosen
     * feed kept (a chosen catalog that IS the trending feed, or a day where every
     * pool thinned), the viewer keeps the catalog they picked.
     */
    private suspend fun billboardKidsSafePool(items: List<MetaPreview>): List<MetaPreview> {
        tmdbRepository.kidsMaxAge() ?: return items
        val filtered = tmdbRepository.kidsFilterMetas(items)
        val walked = _billboardTrendingDay.value
        return billboardKidsSafePool(filtered, walked, kidsRailsPool())
    }

    /**
     * The six app-built kids rails as one pool, for the last rung of the kids
     * fallback (spec 2026-11-16, F1).
     *
     * On the reported TCL kids profile (Willow, strict PG ceiling) the trending-day
     * walk yielded NOTHING - the ceiling drops every title whose US certification
     * cannot be resolved - and the F3 fallback IS that walked pool, so the default
     * feed and its own fallback were both empty and the hero was black for anyone
     * who never picked a feed. These rows are the one pool that is kids-safe AND
     * long: `loadPinnedKidsRails` put every item through the same ceiling when it
     * built them, and they are the very rails the picker offers as chips (matched
     * by [billboardFeedKey], the same spelling the chips use), so a viewer who
     * does pick one gets the rail they picked rather than a different draw.
     *
     * Drawn at random across the rails, like a chosen rails feed
     * ([billboardRandomPages]): the pools are many times the pager's size, and
     * taking the head in rail order would deal "Top Kids Movies" forever.
     */
    private fun kidsRailsPool(): List<MetaPreview> =
        billboardRandomPages(
            sources = _rails.value
                .filter { rail ->
                    billboardFeedKey(rail) in
                        com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs.KIDS_BUILTIN_KEYS
                }
                .map { rail -> rail.items }
        )

    /**
     * Deals a ceiling-passed pool, atomically per page.
     *
     * Split out of [resolveBillboard] by this spec, not by taste: the filter and
     * the fallback are suspends, and the seeding must not run before they land -
     * a page dealt from the unfiltered feed is an adult title on a kids profile's
     * hero for as long as its art takes to resolve.
     */
    private fun publishBillboardPool(
        items: List<MetaPreview>,
        forProfile: String,
        /** See [resolveBillboard]'s `tmdbOnlyIds` (Home M2). */
        tmdbOnlyIds: Set<String> = emptySet()
    ) {
        val feed = items
            .filter { it.id.isNotBlank() }
            .distinctBy { item -> billboardPageKey(item) }
            .take(BILLBOARD_MAX_PAGES)

        val currentKeys = _billboardPages.value.map { it.key }
        val wantedKeys = feed.map { billboardPageKey(it) }
        // Compared as a SET, not as a list: a changed pool is dealt a fresh
        // order below, so the same titles arriving again - even in a different
        // order, or after that shuffle - must still read as "nothing new". As a
        // list comparison this guard could not survive the re-deal: every Home
        // entry would re-resolve the art and flash the billboard.
        // The ceiling the pool was filtered for is part of its identity (F2): the
        // same titles on a different profile is NOT nothing-new - a kids profile
        // inheriting the adult pool is the whole bug this spec closes.
        val samePool =
            currentKeys.size == wantedKeys.size &&
                currentKeys.toSet() == wantedKeys.toSet() &&
                billboardPoolFor == forProfile &&
                // An EMPTY pool is not "nothing new" (spec 2026-11-16, F3):
                // skipping there is a black billboard that never retries, and the
                // paste's repeated "deal skipped (same pool) pages=0 settled=0" is
                // exactly that. It falls through to a deal, whose own empty branch
                // re-walks the default feed.
                wantedKeys.isNotEmpty()
        if (samePool) {
            val stillWorking = billboardResolveJob?.isActive == true
            val settledNow = _billboardPages.value.count { it.settled }
            if (stillWorking || settledNow == currentKeys.size) {
                // Nothing is re-resolved on this path, so a page that never
                // settled stays unsettled - which is the state the report has
                // to be able to see.
                SpotlightDiagTrace.billboardDealSkipped(currentKeys.size, settledNow)
                return
            }
        }

        // A NEW pool is dealt a fresh order; a same-membership feed keeps the
        // order already on screen. The feed changes once a day (trending-day), so
        // a fixed deal would put those titles in the same sequence all day - the
        // pool is what has to vary, not just the pager's start. Keeping the
        // existing order in the same-pool branch matters because this branch is
        // also reached when a page never settled: re-dealing there would move the
        // pager's order under the viewer, and re-fetching in the feed's order
        // would undo a shuffle the viewer has already been shown.
        val dealt = if (samePool) {
            val byKey = feed.associateBy { item -> billboardPageKey(item) }
            currentKeys.mapNotNull { key -> byKey[key] }
        } else {
            feed.shuffled()
        }

        billboardResolveJob?.cancel()
        billboardResolveJob = null

        // A re-deal is a content REFRESH, not a disposal (spec 2026-11-30, F1.1).
        //
        // Every page this deal shares with the published list in a SETTLED state
        // is carried forward as the same object, so the hero can never pass
        // through a state with zero settled pages while the Play pill is
        // composed - which is what dropped focus to Continue Watching once per
        // late rail arrival on a fresh Spotlight entry. [planBillboardDeal] owns
        // the rule; the only thing this call adds is how a NEW page is seeded.
        val plan = planBillboardDeal(
            dealt = dealt,
            published = _billboardPages.value,
            fresh = { item ->
                BillboardPage(
                    key = billboardPageKey(item),
                    preview = item,
                    meta = billboardPreviewMeta(item, tmdbOnly = item.id in tmdbOnlyIds),
                    backdropUrl = null,
                    logoUrl = null,
                    trailerKey = null,
                    settled = false
                )
            }
        )

        val dealEpoch = billboardResolveEpoch
        // A deal that shares NO key with the settled pool cannot carry anything
        // forward, so publishing it now would dispose the hero for a resolve
        // round trip (F1.3). It is held instead: the old pool stays on screen,
        // this one resolves off screen, and its first settled page publishes the
        // whole list in one assignment (see [publishHeldPage]). The cold start -
        // nothing settled yet - is never held: there is no hero to protect.
        billboardPendingPages.value = null
        billboardPendingFor = null
        billboardHeldPublished = false
        if (plan.hold) {
            billboardPendingPages.value = plan.pages
            billboardPendingFor = forProfile
            SpotlightDiagTrace.billboardDealHeld(plan.pages.size, feed.size, dealEpoch)
        } else {
            _billboardPages.value = plan.pages
            billboardPoolFor = forProfile
            // A dealt pool IS an answer for the entry hold (spec 2026-11-29, F4).
            //
            // The hold exists so focus cannot fall to a rail card while the hero has
            // nothing to show, and it waited for the FIRST SETTLED PAGE - which put
            // every rail behind the walk, the ceiling pass and the art resolve, none
            // of which the viewer needs to reach their rows. A dealt page always has
            // something to draw: the item's own poster, until its backdrop and
            // clearlogo land (see [resolveBillboard]'s doc). The empty branch below
            // keeps its own `true`, and the 15 s cap and the D-pad release in the
            // screen are untouched, so a billboard that never comes cannot hold
            // focus forever.
            _billboardReady.value = dealt.isNotEmpty()
            SpotlightDiagTrace.billboardDealt(dealt.size, feed.size, dealEpoch)
        }
        if (dealt.isEmpty()) {
            // A ceiling or a feed that kept nothing: the slot goes empty with a
            // reason, not silently - and that is an answer for the entry hold
            // (F1) rather than a settle that never arrives.
            _billboardReady.value = true
            SpotlightDiagTrace.billboardCleared("empty feed", dealEpoch)
            // And it does not sit there (F3): one empty first walk used to leave
            // the hero black until the next Home entry, because nothing asked
            // again. Ask now - a walk that has titles re-emits the default feed,
            // which the screen re-resolves.
            rewalkEmptyBillboard()
            return
        }

        resolveDealPages(
            pages = plan.pages,
            poolSize = feed.size,
            tmdbOnlyIds = tmdbOnlyIds,
            held = plan.hold
        )
    }

    /**
     * Resolves one deal's pages, staggered exactly as the dealer always has.
     *
     * [held] is the deal the dealer is holding back (F1.3): its pages are swapped
     * into [billboardPendingPages], and the first one to settle publishes the
     * whole list. Otherwise each page lands straight in [_billboardPages].
     */
    private fun resolveDealPages(
        pages: List<BillboardPage>,
        poolSize: Int,
        tmdbOnlyIds: Set<String>,
        held: Boolean
    ) {
        val epoch = billboardResolveEpoch
        billboardResolveJob = viewModelScope.launch {
            try {
                coroutineScope {
                    pages.forEachIndexed { index, page ->
                        launch {
                            // The page under the viewer resolves first; the
                            // next two follow at the fast cadence, and the tail
                            // spreads out so a cold Home does not put the whole
                            // 20-page hero pool on the network while the rails
                            // are still filling (perf audit, home #4). Page
                            // order and which pages resolve are unchanged.
                            val stagger = if (index < BILLBOARD_RESOLVE_EAGER_PAGES) {
                                index * BILLBOARD_RESOLVE_STAGGER_MS
                            } else {
                                BILLBOARD_RESOLVE_EAGER_PAGES * BILLBOARD_RESOLVE_STAGGER_MS +
                                    (index - BILLBOARD_RESOLVE_EAGER_PAGES) *
                                    BILLBOARD_RESOLVE_TAIL_MS
                            }
                            if (stagger > 0) delay(stagger)
                            val key = page.key
                            // A page the deal CARRIED forward is already resolved
                            // (spec 2026-11-30, F1.2): re-resolving it is a second
                            // round trip for art already on screen, and a
                            // settled -> settled swap that can only flicker. The
                            // skip is here, inside the coroutine, so the stagger
                            // cadence of the pages that DO resolve is unchanged.
                            if (!billboardPageNeedsResolve(_billboardPages.value, key)) {
                                return@launch
                            }
                            val resolved = billboardResolveSemaphore
                                .withPermit {
                                    resolveBillboardPage(
                                        page.preview,
                                        tmdbOnly = page.preview.id in tmdbOnlyIds
                                    )
                                }
                            if (resolved == null) {
                                // The page that never settles - the one this
                                // report exists for.
                                SpotlightDiagTrace.billboardPageNull(key)
                                return@launch
                            }
                            if (epoch != billboardResolveEpoch) return@launch
                            if (held) {
                                publishHeldPage(key, resolved, poolSize)
                            } else {
                                publishResolvedPage(key, resolved)
                            }
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("HOME_BILLBOARD", "Billboard resolve failed", e)
                SpotlightDiagTrace.billboardJobFailed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Swaps one resolved page into the published pool. */
    private fun publishResolvedPage(key: String, resolved: BillboardPage) {
        _billboardPages.update { pages ->
            pages.map { page ->
                if (page.key == key) resolved else page
            }
        }
        // The first settled page is the moment the hold has been waiting for (F1).
        _billboardReady.value = true
        val tally = _billboardPages.value
        SpotlightDiagTrace.billboardPageResolved(
            key = key,
            settledNow = tally.count { it.settled },
            total = tally.size
        )
    }

    /**
     * Swaps one resolved page into the HELD deal, and publishes the whole pool the
     * moment the deal has a settled page (F1.3).
     *
     * Publishing here - not at deal time - is the point: the list that replaces
     * [_billboardPages] always has at least one settled page in it, so the hero is
     * never disposed and the viewer's focus never leaves the Play pill.
     */
    private fun publishHeldPage(key: String, resolved: BillboardPage, poolSize: Int) {
        val pending = billboardPendingPages.value
        if (pending == null) {
            // The deal is not held any more: its first page already published the
            // pool, or the hold was dropped (a clear, a newer deal). A later page
            // of the same deal belongs in the live list - and only while that list
            // is still this pool, so a page from a superseded deal cannot land in
            // a newer one.
            if (_billboardPages.value.any { page -> page.key == key }) {
                publishResolvedPage(key, resolved)
            }
            return
        }
        val updated = pending.map { page -> if (page.key == key) resolved else page }
        if (!billboardHeldPublished && updated.any { it.settled }) {
            // The first settled page is the whole point of the hold: the new pool
            // becomes the published one in ONE assignment, so the hero never sees
            // a list with zero settled pages. Its tally starts here too, because
            // this is where it becomes the deal on screen (see [billboardDealt]) -
            // the settle line below then reads against it.
            billboardHeldPublished = true
            billboardPendingPages.value = null
            _billboardPages.value = updated
            _billboardReady.value = true
            billboardPoolFor = billboardPendingFor
            billboardPendingFor = null
            SpotlightDiagTrace.billboardDealt(updated.size, poolSize, billboardResolveEpoch)
        } else {
            // Still held: the old pool is what the hero is drawing, so only the
            // held copy moves.
            billboardPendingPages.value = updated
        }
        SpotlightDiagTrace.billboardPageResolved(
            key = key,
            settledNow = updated.count { it.settled },
            total = updated.size
        )
    }

    /**
     * A re-walk for a billboard that came up empty while Home is still up (F3).
     *
     * Cheap to call and safe to repeat: nothing happens when the billboard is off,
     * when a default pool HAS been published (`_billboardTrendingDay` non-empty
     * means the walk found titles, and the empty deal came from somewhere else),
     * or while a walk is already in flight - that one is about to answer. A day
     * where trending genuinely yields nothing re-walks once per deal and then
     * stops, because the walk publishes nothing new and the screens' feed does not
     * change.
     */
    private fun rewalkEmptyBillboard() {
        if (!AppPreferences.getHomeBillboardEnabled(getApplication())) return
        if (_billboardTrendingDay.value.isNotEmpty()) return
        if (billboardTrendingJob?.isActive == true) return
        loadBillboardTrendingDay(force = true)
    }

    /**
     * The profile whose ceiling the cached default feed was filtered for.
     *
     * The feed is a TMDB row put through the ACTIVE profile's ceiling (see
     * TmdbRepository.trendingDay), so a cached copy is only ever an answer for
     * one profile at one ceiling. Without this, a switch - or an edit to a
     * profile's kids ceiling, which re-emits the same id - was answered with the
     * copy loaded for the previous one, which is how a kids profile's hero came
     * to cycle adult trending titles.
     */
    private var billboardTrendingFor: String? = null

    /**
     * Loads the default feed (TMDB trending of the day) unless one is already
     * published FOR THIS PROFILE, and never blanks a published feed on a failed
     * reload.
     */
    fun loadBillboardTrendingDay(force: Boolean = false) {
        val profile = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
        val forProfile = "${profile?.id}:${profile?.kidsMaxAge}"
        if (!force &&
            _billboardTrendingDay.value.isNotEmpty() &&
            billboardTrendingFor == forProfile
        ) {
            return
        }
        val cachedFor = billboardTrendingFor
        billboardTrendingFor = forProfile
        billboardTrendingJob?.cancel()
        billboardTrendingJob = viewModelScope.launch {
            // Walk the trending feed until the pool is FULL, not just page 1.
            //
            // One page is 20 movies and 20 shows, and the ceiling decides every
            // one of them before it reaches here (trendingDay filters each page
            // it fetches, see TmdbRepository.trendingDay). On a strict kids
            // ceiling that can leave a single survivor - The Cat in the Hat on
            // the reported day - and a one-title pool is a hero with nothing to
            // swipe to and nowhere for its timer to go, which is exactly the
            // "same title every time, no swipe" report. So keep asking for the
            // next page while the pool is short.
            //
            // No kids-specific branch: a profile with no ceiling fills the cap
            // from page 1, so the walk never asks for a second page for it.
            val movies = ArrayList<MetaPreview>(BILLBOARD_MAX_PAGES * 2)
            val shows = ArrayList<MetaPreview>(BILLBOARD_MAX_PAGES * 2)
            var walked = 0
            // Seeded empty: a page 1 that fails leaves the answer empty, and the
            // publish rule below decides whether that is published at all.
            var pages: List<MetaPreview> = emptyList()
            // The walk's own evidence (spec 2026-11-16, F2): per page, what TMDB
            // returned and what the ceiling kept. An empty kids hero could not be
            // diagnosed without it - "no titles today" and "the ceiling dropped
            // all forty" were the same line in the paste.
            SpotlightDiagTrace.billboardWalkStart()
            var endReason: String? = null
            while (billboardShouldWalkNextPage(pagesWalked = walked, poolSize = pages.size)) {
                walked += 1
                val moviePage = safeSuspend { tmdbRepository.trendingDayPage("movie", walked) }
                val showPage = safeSuspend { tmdbRepository.trendingDayPage("tv", walked) }
                moviePage?.kept?.mapTo(movies) { it.toBillboardPreview("movie") }
                showPage?.kept?.mapTo(shows) { it.toBillboardPreview("series") }
                // ONE interleave over everything walked so far, so rank order
                // holds ACROSS pages (page 1's movies still outrank page 2's)
                // and the existing de-dupe and cap apply to the whole pool.
                pages = billboardInterleaveFeeds(movies, shows)
                // PUBLISH THE RUNNING POOL (spec 2026-11-29, F3). The walk used
                // to publish once, at the end, so nothing downstream could deal
                // until all five pages had been asked for - on a strict PG
                // ceiling that is 200 trending titles walked to end at 17
                // (2026-11-29 paste). Publishing per page lets the screen's feed
                // effect re-resolve against a pool that exists after page 1, and
                // the kids-rails rung of the fallback ladder - already kids-safe
                // and already on screen - can win as the longest pool instead of
                // waiting for a walk that may never fill.
                //
                // A page that adds nothing leaves the value equal, and a
                // StateFlow does not re-emit an equal list; the pool guard in
                // [publishBillboardPool] is the second no-op behind it. The
                // final publish below still owns the one case this must not do:
                // blanking a published feed for a profile whose walk came back
                // empty.
                if (pages.isNotEmpty()) {
                    _billboardTrendingDay.value = pages
                }
                // -1 is "this page did not answer", so a failed fetch cannot read
                // as an empty one.
                SpotlightDiagTrace.billboardWalkPage(
                    page = walked,
                    moviesFetched = moviePage?.fetched ?: -1,
                    moviesKept = moviePage?.kept?.size ?: 0,
                    showsFetched = showPage?.fetched ?: -1,
                    showsKept = showPage?.kept?.size ?: 0,
                    pool = pages.size
                )
                // A page that did not answer ends the walk, publishing what was
                // gathered - including the half that DID answer, which is what
                // this feed did when it fetched a single page.
                if (moviePage == null || showPage == null) {
                    endReason = "null page"
                    break
                }
                // Nothing left to find: the feed is shorter than the walk.
                if (moviePage.kept.isEmpty() && showPage.kept.isEmpty()) {
                    endReason = "empty pages"
                    break
                }
            }
            SpotlightDiagTrace.billboardWalkEnded(
                reason = endReason ?: "cap",
                pages = walked,
                pool = pages.size
            )
            // Same profile: a failed reload never blanks a published feed. A
            // DIFFERENT profile (or a changed ceiling): an empty answer has to
            // clear it, because leaving the old list published is exactly adult
            // trending titles on a kids profile's hero - the reason the ceiling
            // was still not enough on its own.
            if (pages.isNotEmpty() || cachedFor != forProfile) {
                _billboardTrendingDay.value = pages
            }
        }
    }

    /**
     * One page's copy, before anything is known: the rail item's own words.
     *
     * No add-on wordmark on purpose. The hero has never drawn an add-on's
     * `logo` - that field is whatever language a catalog ships - so a page
     * before its resolve shows the title text, exactly as the TV hero does
     * until TMDB's English mark answers.
     */
    private fun billboardPreviewMeta(item: MetaPreview, tmdbOnly: Boolean = false): Meta =
        Meta(
            id = item.id,
            type = item.type,
            name = item.name,
            poster = item.poster,
            // A pinned Top Today item's background is the ROW's art, with the
            // promo text and service badges burned into it (Home M2). The hero
            // has to show nothing rather than that, until its own TMDB art
            // lands - see [resolveBillboard]'s tmdbOnlyIds.
            background = item.background.takeUnless { tmdbOnly },
            logo = null,
            description = item.description,
            releaseInfo = item.releaseInfo,
            imdbRating = item.imdbRating
        )

    /**
     * One page's full set: copy, backdrop, clearlogo and trailer key, built
     * off-composition and returned as ONE value (see [BillboardPage]).
     *
     * The ladder is the television hero's own: TMDB detail by id shape, the
     * add-on's meta when a catalog rail names one, then TMDB's hero artwork for
     * the backdrop and English clearlogo, then the item's own art. It returns
     * null rather than throwing on a failure, and a null simply leaves that page
     * on its preview copy and poster - a billboard is never blocked by one title
     * that could not resolve.
     */
    private suspend fun resolveBillboardPage(
        item: MetaPreview,
        /** TMDB art only: a pinned Top Today item's own art is badged (Home M2). */
        tmdbOnly: Boolean = false
    ): BillboardPage? {
        val key = billboardPageKey(item)
        val type = item.type
        val id = item.id.trim()

        val tmdbId = when {
            id.startsWith("tmdb:", ignoreCase = true) ->
                id.substringAfter(":").toIntOrNull()
            id.toIntOrNull() != null -> id.toIntOrNull()
            else -> null
        }

        val detail = safeSuspend {
            when {
                tmdbId != null -> tmdbRepository.getDetailByTmdbId(tmdbId, type)
                id.startsWith("tt", ignoreCase = true) ->
                    // full = true: the page's trailer key rides on this object.
                    tmdbRepository.fetchEnrichedMetaCached(id, type, full = true)
                else -> null
            }
        }

        // The add-on's meta only when a rail of Home actually knows which
        // add-on this item came from. The hero's resolver falls back to probing
        // every installed add-on for an id it cannot place, which is fine for
        // ONE focused title and is ten speculative network walks behind a
        // billboard: every page already has TMDB (the default feed's source is
        // TMDB ids) and its own preview copy, so an unplaceable id simply
        // resolves without the add-on leg.
        val addonMeta = safeSuspend {
            val baseUrl = findBaseUrlForMeta(item)
            if (baseUrl.isBlank()) null
            else repository.getMeta(baseUrl = baseUrl, type = type, id = id)
        }

        val artworkId = tmdbId ?: detail?.id
        val artwork = artworkId
            ?.takeIf { it > 0 }
            ?.let { artId ->
                safeSuspend {
                    tmdbHeroArtworkRepository.resolve(
                        id = "tmdb:$artId",
                        type = type,
                        tmdbId = artId
                    )
                }
            }

        val resolvedBackdrop = artwork?.backdropUrl?.takeIf { it.isNotBlank() }
            ?: detail?.backdropPath
                ?.takeIf { it.isNotBlank() }
                ?.let { TmdbRepository.BACKDROP_BASE + it }
            // The two rungs below are the add-on's / the row's own art, and for
            // a pinned Top Today item that art carries burned-in promo text and
            // service badges - the one thing the hero must never draw (Home M2).
            // "TMDB art or nothing" is the rail's own rule, applied to the page.
            ?: addonMeta?.background?.takeIf { it.isNotBlank() && !tmdbOnly }
            ?: item.background?.takeIf { it.isNotBlank() && !tmdbOnly }
            ?: detail?.alternatePosterPath()
                ?.takeIf { it.isNotBlank() }
                ?.let { tmdbImage(it, "w780") }
            ?: addonMeta?.poster?.takeIf { it.isNotBlank() }
            ?: item.poster?.takeIf { it.isNotBlank() }

        // TMDB's English wordmark and nothing else - the same rule the hero
        // follows, and the reason the add-on's own `logo` is never used here.
        val resolvedLogo = artwork?.logoUrl?.takeIf { it.isNotBlank() }

        val name = detail?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: detail?.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: addonMeta?.name?.takeIf { it.isNotBlank() }
            ?: item.name

        val meta = Meta(
            id = id,
            type = type,
            name = name,
            poster = detail?.posterPath
                ?.takeIf { it.isNotBlank() }
                ?.let(TmdbRepository.POSTER_BASE::plus)
                ?: addonMeta?.poster?.takeIf { it.isNotBlank() }
                ?: item.poster,
            background = resolvedBackdrop,
            logo = resolvedLogo,
            description = addonMeta?.description?.trim()?.takeIf { it.isNotBlank() }
                ?: detail?.displayDescription()
                ?: item.description,
            releaseInfo = addonMeta?.releaseInfo?.trim()?.takeIf { it.isNotBlank() }
                ?: detail?.releaseYear()
                ?: item.releaseInfo,
            imdbRating = addonMeta?.imdbRating?.trim()?.takeIf { it.isNotBlank() }
                ?: detail?.displayRating()
                ?: item.imdbRating
        )

        return BillboardPage(
            key = key,
            preview = item,
            meta = meta,
            backdropUrl = resolvedBackdrop,
            logoUrl = resolvedLogo,
            trailerKey = heroTrailerKeyOf(detail),
            // The IMDb id the resolve tries before that key, when this page's
            // own id already is one (Cinemeta's "tt…"); a TMDB-keyed page is
            // mapped by the launcher from the id beside it.
            imdbId = com.kennyb1201.kbstream.data.imdb.ImdbTrailerData.imdbIdOf(id),
            tmdbId = detail?.id,
            settled = true
        )
    }

    // Prefetches hero art (TMDB detail + hero artwork: backdrop + clearlogo)
    // for rail items BEFORE the user focuses them, so the caches are hot and
    // focusing a card swaps the hero art in one frame instead of showing the
    // raw addon art + plain title for a second. The resolver flow is exactly
    // the hero's: fetchEnrichedMetaCached / getDetailByTmdbId by id shape,
    // then TmdbHeroArtworkRepository — both disk+memory cached, so a
    // prefetched item's focus resolution becomes a cache hit that returns
    // instantly. Throttled below the hero's own priority; failures are
    // silent (the focus path retries over the network as before).
    /** The hero the last resolve warmed for; see [reWarmIfCachesWereReleased]. */
    private var lastWarmedHero: MetaPreview? = null
    private var lastImageCacheEpoch: Long = -1L

    private val heroArtPrefetchInFlight =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    // The URL-only warm's own in-flight set (spec 2026-11-21 F3). URL resolution
    // is a cache-first JSON read, not a bitmap, so it is kept apart from the
    // metadata/disk warm above: one must never make the other skip.
    private val heroUrlWarmInFlight =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    // URL warms get their own two permits rather than spending the bitmap warm's.
    // The artwork repository caps its own fetches at six and caches every answer,
    // so nothing is bypassed - but a walk-ahead decode must never queue behind a
    // rail's URL backlog. At focus it has a step plus one dwell to be ready.
    private val heroUrlWarmSemaphore = Semaphore(permits = 2)

    // The immediate-next-card bitmap decode the focus event starts. Kept apart
    // from the settled dwell warm so a walk arriving on the card cannot read the
    // other as "warm already in flight" and skip: Coil dedupes the actual decode,
    // so the second request is a memory hit, not a second decode.
    private val heroNextBitmapInFlight =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    // The bitmap-decode ceiling: two 1280x720 decodes (~3.5MB each) at a time.
    // Resolution does not spend these permits (see [heroUrlWarmSemaphore]), so a
    // slow URL lookup cannot queue the hero's own decode behind it.
    private val heroArtPrefetchSemaphore = Semaphore(permits = 2)

    // The rail-tile warm's own in-flight set and permits (F3, round three).
    //
    // ONE at a time, not three (0.9.650 paste, image pipeline). The old three
    // were counted against the rails alone; the decoder is shared with the hero
    // warm above, and the two budgets together were 3 + 2 = 5 decodes against
    // the loader's four slots (`bitmapFactoryMaxParallelism(4)`). Prefetching
    // could therefore hold EVERY slot, and the card the viewer had just landed
    // on queued behind warms for cards the walk never reached - which is what
    // the same paste reads as `decode: ge33=274 of n=402` beside
    // `duringFrame=90`. One tile permit leaves the hero's two (a 1280x720
    // decode is ~320ms, so those are the ones worth keeping) and three of the
    // four slots at most, so a visible draw always finds one. `tileWarms=16` in
    // that session says the throughput the third permit bought was worth little.
    private val railTileWarmInFlight =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private val railTileWarmSemaphore = Semaphore(permits = 1)

    // Upper bound on cards warmed per rails build. The previous 120 covered
    // more rails than a viewer reaches before the rest has resolved anyway,
    // while roughly doubling the background TMDB traffic. The focus path still
    // resolves any card on demand; this only decides how many are pre-warmed.
    private val heroArtPrefetchLimit = 60

    fun prefetchHeroArt(items: List<MetaPreview>) {
        val toWarm = items
            .filter { it.id.isNotBlank() }
            .distinctBy { "${it.type}:${it.id}" }
            .filter { heroArtPrefetchInFlight.add("${it.type}:${it.id}") }
            .take(heroArtPrefetchLimit)
        if (toWarm.isEmpty()) return

        // OFF the main dispatcher (2026-12-04). `viewModelScope` is
        // `Dispatchers.Main.immediate`, so every one of these `async` blocks and
        // every resumption between their suspending calls was queued on the
        // thread that also has to compose the screen. On a cold cache this is the
        // largest single thing the app does: the 0.9.654 field paste reads
        // `home.artLookup n=60 total=28685ms avg=478ms` - one batch, which is
        // this method's own limit - and 28.7s of it sits inside the 32s between
        // `cwload ... publish cards=372` and the rail's `firstPaint ... at
        // +100185ms`. Nothing in here reads or writes UI state: it resolves art
        // into the repository's caches and warms Coil's disk cache, so none of it
        // needs the main thread and none of it may hold it.
        viewModelScope.launch(Dispatchers.IO) {
            try {
                coroutineScope {
                    toWarm.mapIndexed { index, item ->
                        async {
                            val artwork =
                                heroUrlWarmSemaphore.withPermit {
                                    try {
                                        val detail = when {
                                            item.id.startsWith("tmdb:", ignoreCase = true) ->
                                                item.id.substringAfter(":").toIntOrNull()
                                                    ?.let { tmdbRepository.getDetailByTmdbId(it, item.type) }

                                            item.id.startsWith("tt", ignoreCase = true) ->
                                                tmdbRepository.fetchEnrichedMetaCached(item.id, item.type)

                                            item.id.toIntOrNull() != null ->
                                                item.id.toIntOrNull()
                                                    ?.let { tmdbRepository.getDetailByTmdbId(it, item.type) }

                                            else -> null
                                        }

                                        val tmdbId = when {
                                            item.id.startsWith("tmdb:", ignoreCase = true) ->
                                                item.id.substringAfter(":").toIntOrNull()
                                            item.id.toIntOrNull() != null -> item.id.toIntOrNull()
                                            else -> detail?.id
                                        }

                                        if (tmdbId != null && tmdbId > 0) {
                                            tmdbHeroArtworkRepository.resolve(
                                                id = "tmdb:$tmdbId",
                                                type = item.type,
                                                tmdbId = tmdbId
                                            )
                                        } else {
                                            null
                                        }
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        // Silent: prefetch is best-effort; the
                                        // focus path handles failures properly.
                                        null
                                    } finally {
                                        heroArtPrefetchInFlight.remove("${item.type}:${item.id}")
                                    }
                                }

                            // Deliberately OUTSIDE the permit. Warming the image
                            // bytes is Coil's network work, not TMDB's, and
                            // holding a prefetch permit across it would push
                            // back every URL warm queued behind it - the warms
                            // the hero's focus path is the reason for.
                            if (index < HERO_ART_IMAGE_WARM_LIMIT) {
                                warmHeroArtImages(artwork)
                            }
                        }
                    }.awaitAll()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Scope-level failure (viewmodel clearing): nothing to do.
            } finally {
                toWarm.forEach { heroArtPrefetchInFlight.remove("${it.type}:${it.id}") }
            }
        }
    }

    /**
     * Fills Coil's cache with the images the hero will draw for one prefetched
     * title, so that the first time that title owns the hero its backdrop and
     * clearlogo paint from the cache instead of from a fresh download. This is
     * the difference between the hero swapping its held-over art for the new
     * title's in a frame and it going blank/plain-title for the length of a
     * CDN round trip - and on a fast rail scroll, of every hero change paying
     * that trip while the previous title's art is already on screen.
     *
     * Disk, not memory: the warm decodes a thumbnail, which is a fraction of
     * the size the hero asks for, so it is not the bitmap the hero draws -
     * keeping it resident would only evict art that IS on screen. Coil's disk
     * cache is keyed by URL rather than by size, so the hero's own (much
     * larger) request for the same URL then reads these bytes locally.
     *
     * Best-effort: a failure here is exactly the state before the warm existed,
     * and the focus path resolves the same URL over the network.
     */
    private suspend fun warmHeroArtImages(artwork: HeroArtwork?) {
        val targets = heroArtWarmTargets(artwork)
        if (targets.isEmpty()) return

        val application = getApplication<Application>()
        val imageLoader = coil3.SingletonImageLoader.get(application)

        targets.forEach { target ->
            runCatchingCancellable {
                imageLoader.execute(
                    coil3.request.ImageRequest.Builder(application)
                        .data(target.url)
                        .size(target.width, target.height)
                        // The logo arm is warmed at the format the hero DRAWS:
                        // a 565 warm of a transparent wordmark is the entry
                        // that draws as a solid block (see HeroPrewarm).
                        .allowRgb565(!target.logo)
                        .memoryCachePolicy(coil3.request.CachePolicy.DISABLED)
                        .build()
                )
            }
        }
    }

    /**
     * The hero-size bitmap of [artwork], decoded INTO THE MEMORY CACHE (spec
     * 2026-11-15, scrolling round two F3).
     *
     * This is the difference [warmHeroArtImages] does not make: that one warms
     * the IMAGE BYTES into Coil's disk cache with the memory policy disabled, so
     * the title still pays a 1280x720 decode from disk on its first hero draw.
     * The lookahead's whole point is that the decode has already happened when the
     * focus lands, so the hero swaps art in one frame.
     *
     * Memory-only, one size, no HTML/network policy games: the request is the
     * hero's own (`Size(1280, 720)`), so the cache entry it writes is the entry the
     * hero reads. A title with no backdrop warms nothing.
     *
     * THE URL IS THE HERO'S TOO (0.9.394). [HeroArtwork.backdropUrl] is TMDB's
     * w1280 URL, and the hero draws the same w1280 rung through
     * [TmdbRepository.backdropAtWidth] before asking Coil. Coil's memory cache
     * is keyed by URL *and* size, so both sides must agree on the rung and the
     * decode size. The 0.9.393 pastes measured the mismatch: `image: hero:
     * hits=0 misses=25 rate=0%` in the cold session, then `hits=1 misses=50`
     * beside `scroll: heroDecodes=60` in a 348-frame warm walk.
     *
     * This is the same rule [heroArtWarmTargets] already states for the disk
     * warm; the memory warm was the half that had not applied it.
     *
     * A hero backdrop the viewer overrode ([ImageOverrides]) is a different URL
     * again and is not known here, so an overridden hero still pays its own
     * decode. That is the pre-existing behaviour, not a regression.
     *
     * @return true when this call DECODED the bitmap, false when Coil answered
     *   from the memory cache (nothing to warm) or the request failed. The
     *   lookahead times only the decodes: a cached warm costs ~0 ms and would
     *   otherwise be read as "the box is fast enough" beside a decode that is
     *   not.
     */
    private suspend fun warmHeroArtBitmap(artwork: HeroArtwork?): Boolean {
        val url = TmdbRepository.backdropAtWidth(artwork?.backdropUrl) ?: return false
        val application = getApplication<Application>()
        return runCatchingCancellable {
            val result = coil3.SingletonImageLoader.get(application).execute(
                coil3.request.ImageRequest.Builder(application)
                    .data(url)
                    .size(HERO_LOOKAHEAD_BITMAP_WIDTH, HERO_LOOKAHEAD_BITMAP_HEIGHT)
                    // The SAME bitmap config as the draw this exists to serve
                    // (2026-11-21). Coil keys the memory cache by the decoded
                    // config as well as by url and size, so a warm that asks for
                    // software while [HeroBackdropArt] asks for hardware writes
                    // an entry the hero never reads - the 0.9.393 url bug again,
                    // one field further along, and it would show up as `image:
                    // hero hits=0` with every backdrop decoding twice.
                    .allowBackdropHardware(application)
                    .build()
            )
            // Dig four §1c: a warm is counted only when it actually decoded.
            // The global loader funnel counts a 1280x720 decode with no call-site
            // identity, so `heroDecodes` today mixes this - never displayed -
            // decode with the hero's own draw. `heroDecodes - heroWarms` is the
            // draws that cost a decode.
            //
            // A warm Coil answered from memory is the OTHER outcome, and it used
            // to be counted nowhere: the lookahead had already covered that
            // title, so the warm did nothing - the best case, filed as silence
            // (0.9.437 walk, `arrivals=139` against `heroWarms=4`). It feeds
            // `skippedCached` and the return value, which is what the lookahead
            // times: a cached warm's ~0 ms would otherwise drag `warmP50` down
            // and hide the decode latency the sample exists to measure.
            if (result is coil3.request.SuccessResult) {
                if (result.dataSource == coil3.decode.DataSource.MEMORY_CACHE) {
                    ImageLoadTrace.noteHeroWarmCached()
                    return@runCatchingCancellable false
                }
                ImageLoadTrace.noteHeroWarm()
                return@runCatchingCancellable true
            }
            false
        }.getOrDefault(false)
    }

    /**
     * The billboard's own hero-size warm (spec 2026-11-18, Billboard Warm F1).
     *
     * The lookahead's [warmHeroArtBitmap] writes a `Size(1280, 720)` entry, which
     * is the TV Modern hero's decode and Detail's - and NOT the billboard's. Both
     * billboard surfaces (the phone Home and the TV's Spotlight) draw through
     * [com.kennyb1201.kbstream.ui.mobile.MobileHero], which asks Coil for
     * `Size(1280, 800)`. A size mismatch warms a second, useless entry - the
     * same rule the rail-tile warm states - so every billboard page turn was
     * paying a fresh hero-size decode while `warmHeroArtBitmap` counted warms.
     *
     * Memory-only, at the billboard's exact size, keyed on the page's RESOLVED
     * art url: a page whose backdrop has not resolved yet is skipped rather than
     * warmed at the poster fallback, which is not what the settled page draws.
     * The 1280x720 warm is untouched (S3) - this is an additional entry, not a
     * replacement, and the two sizes coexist in Coil's cache.
     */
    fun warmBillboardArt(artUrl: String?) {
        val url = artUrl?.takeIf { it.isNotBlank() } ?: return
        // Same in-flight set the rail warms use: a swipe burst over the same
        // page must not stack decodes of the same url.
        if (!heroArtPrefetchInFlight.add(url)) return
        val application = getApplication<Application>()
        viewModelScope.launch {
            try {
                heroArtPrefetchSemaphore.withPermit {
                    runCatchingCancellable {
                        coil3.SingletonImageLoader.get(application).execute(
                            coil3.request.ImageRequest.Builder(application)
                                .data(url)
                                .size(
                                    BILLBOARD_LOOKAHEAD_BITMAP_WIDTH,
                                    BILLBOARD_LOOKAHEAD_BITMAP_HEIGHT
                                )
                                .build()
                        )
                    }
                }
            } finally {
                heroArtPrefetchInFlight.remove(url)
            }
        }
    }

    /**
     * The near-field warm, fired ON FOCUS (spec 2026-11-17, F1) - now the
     * rail-size half of it (spec 2026-11-19, churn F1).
     *
     * This is what the focus handler calls the moment a card takes focus. A held
     * D-pad steps every ~30-100 ms, so the resolve path never reached the warm:
     * the walk outran it and arrived on cold tiles, which is exactly when the
     * jank is felt. A rail tile is ~0.4MB and its card is on screen either way,
     * so decoding it ahead of the walk is what this half is for, and it stays.
     *
     * The HERO half - six 1280x720 decodes, ~21MB per step against a 48MB cache -
     * moved to the art dwell in [resolveHeroMeta]. On the build-386 walk it fired
     * 113 times for 18 hero draws with ZERO memory hits: the art only publishes
     * after that same 600 ms dwell, so a step's warms were evicting each other
     * before anything read them. See the call site for the reading in full.
     *
     * The 60-card metadata + disk-byte warm in [prefetchHeroArt] is unchanged,
     * and [reWarmIfCachesWereReleased] still calls both warms directly - that is
     * not a walk but a cache released under the card the viewer is on, so both
     * halves are right to run there.
     */
    /**
     * The card's place, from the index [warmIndex] beside [_rails].
     *
     * Rebuilds the index only when a rail's ITEMS changed since the last publish
     * it saw - the two warms below call this per focus step, so the common case
     * is one identity comparison per rail and a map read. [rails] is the caller's
     * own read of `_rails`, so the slot and the neighbour lookups that follow it
     * always describe the same list.
     *
     * Synchronised because the warms run on whichever thread the focus handler
     * is on while a page append (which republishes `_rails`) may land from its
     * own coroutine: the index is replaced, never mutated in place, so the lock
     * only has to cover the swap and the read.
     */
    @Synchronized
    private fun warmSlotOf(rails: List<Rail>, item: MetaPreview): WarmSlot? {
        val source = warmIndexSource
        val changed =
            rails.size != source.size || rails.indices.any { index -> source[index] !== rails[index].items }
        if (changed) {
            val total = rails.sumOf { rail -> rail.items.size }
            val built = HashMap<String, WarmSlot>(total * 2)
            rails.forEachIndexed { railIndex, rail ->
                rail.items.forEachIndexed { itemIndex, candidate ->
                    // First wins, exactly like `indexOfFirst` then
                    // `items.indexOfFirst`: the first rail carrying the card, and
                    // the first copy of it in that rail.
                    val key = warmKeyOf(candidate)
                    if (key !in built) built[key] = WarmSlot(rail, railIndex, itemIndex)
                }
            }
            warmIndexSource = rails.map { rail -> rail.items }
            warmIndex = built
        }
        return warmIndex[warmKeyOf(item)]
    }

    /**
     * The index's key: the id exactly, the type case-insensitively - which is the
     * comparison the scans made.
     */
    private fun warmKeyOf(item: MetaPreview): String = "${item.type.lowercase()}:${item.id}"

    fun warmHeroFocus(item: MetaPreview?) {
        if (item == null) return
        // F5: one arrival, so the paste's hit rate is read against the walk the
        // viewer actually did rather than against the number of warms.
        ImageLoadTrace.noteHeroFocusArrival()
        // Detail's meta probe for the card the walk rests on (2026-12-06); see
        // [prefetchDetailMeta].
        prefetchDetailMeta(item)
        // Resolve the near field's URLs and decode the IMMEDIATE next card
        // (spec 2026-11-21 F3). The long pole was never the decode - it was
        // resolving WHICH url to decode (`warmP50=287ms` versus art resolve
        // 883ms average / 2.4s p95), so the walk reached cards whose URL lookup
        // had only just started.
        warmHeroWalkAhead(item)
        // The hero-size half, debounced to the card the walk stops on
        // (0.9.400). Fired HERE, not from the art dwell: the dwell is the frame
        // the hero draws in, and a warm that starts beside a draw cannot be a
        // hit for it. This stays as the backstop for the settled card.
        warmHeroLookahead(item)
        // Continue Watching and Upcoming are their own lists, not catalog rails,
        // so the tile warm below returns at its first lookup for a card in
        // either - which is why a walk down those rows was the one the seam
        // showed on (spec 2026-11-18, Warm-ahead F1).
        if (warmEpisodeRowNeighbours(item)) return
        warmRailTiles(item)
    }

    /**
     * Warms Detail's meta read for [item] once the walk settles on it
     * (2026-12-06; Nuvio 1.2.0-beta.5's "prefetch detail meta without delaying
     * the hero").
     *
     * Detail probes the enabled Meta add-ons concurrently and takes the first
     * answer, so opening a page usually waits on ONE add-on's meta. This makes
     * that same read - same candidate order, same [AddonRepository.getMeta]
     * cache key - before the card is pressed. It is a prefetch, not a second
     * cache: the page's own read still runs and still wins.
     *
     * Bounded four ways, because a focus handler fires on every D-pad step:
     *  - [detailPrefetchSettleMs] after the focus, and only if the walk is still
     *    on the same title then ([lastDetailPrefetchKey]);
     *  - once per title per [detailPrefetchTtlMs];
     *  - the highest-ranked candidate only, never the whole fan-out;
     *  - a bounded stamp map.
     */
    private fun prefetchDetailMeta(item: MetaPreview) {
        val id = item.id.trim().takeIf { it.isNotBlank() } ?: return
        val type = item.type.trim().lowercase().takeIf { it.isNotBlank() } ?: return
        val key = "$type:$id"
        lastDetailPrefetchKey = key
        val now = SystemClock.elapsedRealtime()
        detailPrefetchStamps[key]?.let { at ->
            if (now - at < detailPrefetchTtlMs) return
        }
        detailPrefetchStamps[key] = now
        if (detailPrefetchStamps.size > detailPrefetchMax) {
            detailPrefetchStamps.keys
                .take(detailPrefetchStamps.size - detailPrefetchMax)
                .forEach { detailPrefetchStamps.remove(it) }
        }
        viewModelScope.launch {
            delay(detailPrefetchSettleMs)
            // The walk moved on: the card under focus now warms itself.
            if (lastDetailPrefetchKey != key) return@launch
            val addons = runCatchingCancellable { addonManager.getEnabledAddons() }
                .getOrDefault(emptyList())
            val candidate = runCatching {
                addonManager.orderMetaAddonsForId(addons, id, type)
            }.getOrNull()?.firstOrNull() ?: return@launch
            val baseUrl = candidate.manifestUrl.substringBeforeLast("/manifest.json")
            runCatchingCancellable { repository.getMeta(baseUrl, type, id) }
        }
    }

    /** See [prefetchDetailMeta]: the title the walk was last on. */
    private var lastDetailPrefetchKey: String? = null

    /** See [prefetchDetailMeta]: when each title was last prefetched. */
    private val detailPrefetchStamps = HashMap<String, Long>()

    /** How long a card must hold focus before its Detail meta is warmed. */
    private val detailPrefetchSettleMs = 350L

    /** Once per title per this window, so a back-and-forth walk is silent. */
    private val detailPrefetchTtlMs = 10L * 60L * 1_000L

    /** Bound on the stamp map, so a long browse cannot grow it without end. */
    private val detailPrefetchMax = 32

    /**
     * The Continue Watching / Upcoming near field, at the size those cards draw.
     *
     * Those rows draw episode stills the list already holds as urls, so there is
     * nothing to resolve - only a bitmap to decode before the walk lands on it.
     * The near field is the same one the rails use: the cards either side and the
     * head of the adjacent row, capped and deduped.
     *
     * Two things were wrong with the warm this replaces (diagnosis 2026-11-18,
     * §6, and the `asked at:` line it commissioned proves both):
     *
     * 1. It warmed the POSTER at 1280x720. A CW card draws
     *    `episodeThumbnail ?: backdrop ?: poster` and an Upcoming card draws
     *    `backdrop ?: poster`, so the URL it warmed was one those cards never
     *    ask for - a decode that could not be a hit for the row the walk was
     *    on. [upNextCardArt] and [upcomingCardArt] mirror the cards' own order
     *    (HomeScreen's `CompactUpNextCard` / `UpcomingEpisodeCard`).
     * 2. 1280x720 is the hero's size. Coil's memory cache is keyed
     *    by requested size as well as url, so a 1280x720 entry could never
     *    answer a card asking for its 212x146 (or 200x146) dp box. The warm now
     *    writes the entry the card reads; the hero pays its own decode behind
     *    the 600 ms dwell, as it does for every other rail card.
     *
     * The lookup is indexed for the same reason the rail warms are (warm
     * dispatch cost): this runs on the main thread on every focus step, and it
     * used to scan both rows first.
     *
     * Answers whether [item] was one of those rows' cards; false means the caller
     * should run the rail warms it always ran.
     */
    private fun warmEpisodeRowNeighbours(item: MetaPreview): Boolean {
        val slot = episodeRowSlotOf(item) ?: return false
        val upNext = slot.upNext
        val upcoming = slot.upcoming
        val context = getApplication<android.app.Application>()
        val spoilerFree = AppPreferences.getSpoilerFree(context)

        val art = if (slot.row == EPISODE_ROW_UP_NEXT) {
            val index = slot.itemIndex
            buildList<EpisodeRowArt> {
                if (index > 0) {
                    upNextCardArt(upNext[index - 1], spoilerFree)?.let {
                        add(EpisodeRowArt(EPISODE_ROW_UP_NEXT, it))
                    }
                }
                // A sequence: List.drop() copied the whole tail on every focus
                // step just to read the next few cards.
                upNext.asSequence().drop(index + 1).take(HERO_LOOKAHEAD_CARDS).forEach { next ->
                    upNextCardArt(next, spoilerFree)?.let {
                        add(EpisodeRowArt(EPISODE_ROW_UP_NEXT, it))
                    }
                }
                upcoming.take(HERO_LOOKAHEAD_RAIL_HEAD).forEach { next ->
                    upcomingCardArt(next)?.let {
                        add(EpisodeRowArt(EPISODE_ROW_UPCOMING, it))
                    }
                }
            }
        } else {
            val index = slot.itemIndex
            buildList<EpisodeRowArt> {
                if (index > 0) {
                    upcomingCardArt(upcoming[index - 1])?.let {
                        add(EpisodeRowArt(EPISODE_ROW_UPCOMING, it))
                    }
                }
                upcoming.asSequence().drop(index + 1).take(HERO_LOOKAHEAD_CARDS).forEach { next ->
                    upcomingCardArt(next)?.let {
                        add(EpisodeRowArt(EPISODE_ROW_UPCOMING, it))
                    }
                }
                upNext.take(HERO_LOOKAHEAD_RAIL_HEAD).forEach { next ->
                    upNextCardArt(next, spoilerFree)?.let {
                        add(EpisodeRowArt(EPISODE_ROW_UP_NEXT, it))
                    }
                }
            }
        }
            .filter { it.url.isNotBlank() }
            .distinctBy { it.url }
            .take(HERO_LOOKAHEAD_MAX_CARDS)

        if (art.isEmpty()) return true
        val density = context.resources.displayMetrics.density
        val heightPx = (EPISODE_ROW_ART_HEIGHT_DP * density).roundToInt()
        val cwWidthPx = (CONTINUE_WATCHING_ART_WIDTH_DP * density).roundToInt()
        val upWidthPx = (UPCOMING_ART_WIDTH_DP * density).roundToInt()
        if (heightPx <= 0 || cwWidthPx <= 0 || upWidthPx <= 0) return true

        val cwUrls = art.filter { it.row == EPISODE_ROW_UP_NEXT }.map { it.url }
        val upUrls = art.filter { it.row == EPISODE_ROW_UPCOMING }.map { it.url }
        viewModelScope.launch {
            // ArtWarm bounds parallelism and dedupes by url+size itself, so a
            // burst of focus steps cannot stack the same decode (see [ArtWarm]).
            if (cwUrls.isNotEmpty()) {
                ArtWarm.warmAll(context, cwUrls, cwWidthPx, heightPx)
            }
            if (upUrls.isNotEmpty()) {
                ArtWarm.warmAll(context, upUrls, upWidthPx, heightPx)
            }
        }
        return true
    }

    /**
     * The art a Continue Watching card draws, in the card's own order.
     *
     * Mirrors HomeScreen's `CompactUpNextCard`: the episode still unless the
     * spoiler-free mode hides it, in which case the show's backdrop, then its
     * poster. A warm must ask for the URL the card asks for, or it is a decode
     * nothing reads (diagnosis 2026-11-18, §6).
     */
    private fun upNextCardArt(item: UpNextItem, spoilerFree: Boolean): String? {
        val hidesIdentity = SpoilerFree.hidesIdentity(
            enabled = spoilerFree,
            watched = false,
            // Only a resume card is about the episode the viewer is INSIDE,
            // which the mode never hides - the same rule the card applies.
            started = item.badge == UpNextBadge.CONTINUE_WATCHING
        )
        return if (hidesIdentity) {
            item.backdrop ?: item.poster
        } else {
            item.episodeThumbnail ?: item.backdrop ?: item.poster
        }
    }

    /** The art an Upcoming card draws (HomeScreen's `UpcomingEpisodeCard`). */
    private fun upcomingCardArt(item: UpcomingEpisode): String? =
        item.backdrop ?: item.poster

    /**
     * The pending hero-size warm: one card, restarted by every focus step.
     *
     * Cancelled, not joined: the walk's own cadence decides what is warmed, and
     * only the step it stops on survives ([warmHeroLookahead]).
     */
    private var heroLookaheadJob: kotlinx.coroutines.Job? = null

    /**
     * The walk window's own lookahead job (spec 2026-12-11, F3).
     *
     * Cancelled by the next arrival, so a card the walk crossed never has a
     * decode queued after the fact: the window resolves several URLs, and only
     * the step that stops is allowed to spend a bitmap.
     */
    private var heroWalkAheadJob: kotlinx.coroutines.Job? = null

    /**
     * Resolves the hero-art URLs of the cards at the head of a freshly PAINTED
     * rail, without decoding anything (spec 2026-11-21 F3).
     *
     * The snapshot paint puts rows on screen before any network, so the viewer can
     * focus a card seconds before the build's own [prefetchHeroArt] runs. URL
     * resolution is the slow half (~883ms average, 2.4s p95), so this gets it
     * started at paint time, cache-first, bounded to the cards a viewer can reach
     * without stepping into the rail.
     */
    private fun warmHeroArtUrls(rails: List<Rail>) {
        if (rails.isEmpty()) return
        val toWarm = rails
            .flatMap { rail -> rail.items.take(HERO_URL_RAIL_WINDOW) }
            .filter { item -> item.id.isNotBlank() }
            .distinctBy { item -> "${item.type}:${item.id}" }
            .take(HERO_URL_WARM_LIMIT)
            .filter { item -> heroUrlWarmInFlight.add("${item.type}:${item.id}") }
        if (toWarm.isEmpty()) return

        viewModelScope.launch {
            try {
                coroutineScope {
                    toWarm.map { item ->
                        async {
                            try {
                                heroUrlWarmSemaphore.withPermit {
                                    resolveHeroArtworkForPrefetch(item)
                                }
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // Best-effort: the focus path resolves it properly.
                            } finally {
                                heroUrlWarmInFlight.remove("${item.type}:${item.id}")
                            }
                        }
                    }.awaitAll()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Scope-level failure: nothing to do.
            }
        }
    }

    /**
     * The focus event's walk-ahead (spec 2026-11-21 F3).
     *
     * Resolves the hero-art URLs of the next few cards in the walk direction
     * (the focused card's own rail, forward) and decodes ONLY the immediate next
     * card's hero bitmap. The rest of the window is URL resolution - a cache-first
     * JSON read, no bitmap memory - so a rail-warmed title costs no extra network
     * and the 48MB cache is not refilled with art the walk never draws (churn
     * F1). The focused card's OWN url is resolved here as well (2026-11-27):
     * the settle warm's delay has to gate only its decode, and a card reached by
     * a vertical move is not in any previous arrival's forward window.
     *
     * The settled card's decode is still [warmHeroLookahead]'s job. This runs at
     * the focus event so the next card has the whole step plus its own dwell to
     * resolve and decode before it is drawn.
     */
    private fun warmHeroWalkAhead(item: MetaPreview) {
        if (item.id.isBlank()) return
        val slot = warmSlotOf(_rails.value, item) ?: return
        val forward = slot.rail.items
            .drop(slot.itemIndex + 1)
            .filter { candidate -> candidate.id.isNotBlank() }
            .distinctBy { candidate -> "${candidate.type}:${candidate.id}" }
            .take(HERO_WALK_URL_AHEAD)
        if (forward.isEmpty()) return

        val next = forward.first()
        val nextKey = warmKeyOf(next)
        // F3 (spec 2026-12-11): the immediate NEXT card is decoded inside the
        // walk window after all, at low priority and singular.
        //
        // The 6898 paste is the reason to re-open what 2026-11-26 closed: that
        // walk paid ~one hero decode per step because every ARRIVAL started one
        // for a window of cards. The measured cost was churn, not the immediate
        // next card - which is the only card the walk can settle on:
        // `skippedWalk=63` says the URL was resolved and the bitmap was never
        // even started, so the settle warm then decoded it from disk while the
        // hero drew (`decodeP95=897ms`). So: ONE card, the immediate next in
        // the walk direction, and only while no other walk-ahead decode runs.
        // A cross-card decode cancels with the job below, before it queues.
        heroWalkAheadJob?.cancel()
        val decodeNext = heroNextBitmapInFlight.add(nextKey)
        // The settle warm asks the same key: while this decode is in flight it
        // joins it rather than starting a second one (see warmHeroLookahead).
        if (!decodeNext) ImageLoadTrace.noteHeroWarmSkippedInFlight()

        heroWalkAheadJob = viewModelScope.launch {
            try {
                if (decodeNext) {
                    // The hero's own resolve keeps the box first: this decode is
                    // speculation for the card the walk may stop on, so it
                    // stands aside for a hero that is already resolving (F2).
                    awaitHeroIdle("walk-ahead")
                    // Resolve under the URL permits, decode under the bitmap
                    // permits: a slow lookup must not hold the memory ceiling.
                    val artwork = heroUrlWarmSemaphore.withPermit {
                        resolveHeroArtworkForPrefetch(next)
                    }
                    if (!artwork?.backdropUrl.isNullOrBlank()) {
                        heroArtPrefetchSemaphore.withPermit {
                            // Counted by warmHeroArtBitmap itself; a memory hit
                            // there is `skippedCached`, not a second warm.
                            warmHeroArtBitmap(artwork)
                        }
                    }
                }
                // The rest of the window is URLs only. Parallel, bounded by the
                // URL semaphore and the shared artwork cache. A skipped decode
                // (the walk is open, or this card's warm is already running) puts
                // the first card in this list too - resolved, just not decoded,
                // so the settle warm still never waits on a lookup.
                val urlOnly = if (decodeNext) forward.drop(1) else forward
                // The settle candidate's OWN url, resolved here - at the ARRIVAL
                // (2026-11-27, home lookahead hit rate). A forward walk already
                // gets it from the previous arrival's window, but the first card
                // after a vertical move - or any card reached deeper than
                // [HERO_URL_RAIL_WINDOW] - arrives with a cold lookup, and the
                // settle warm's entire lead was then spent asking TMDB which url
                // to decode (883ms average, 2.4s p95). Resolved here, the delay
                // gates only the decode.
                coroutineScope {
                    (listOf(item) + urlOnly)
                        .distinctBy { candidate -> warmKeyOf(candidate) }
                        .map { candidate ->
                            async {
                                try {
                                    heroUrlWarmSemaphore.withPermit {
                                        resolveHeroArtworkForPrefetch(candidate)
                                    }
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    // Best-effort.
                                }
                            }
                        }.awaitAll()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Best-effort: the focus path resolves it properly.
            } finally {
                if (decodeNext) heroNextBitmapInFlight.remove(nextKey)
            }
        }
    }

    /**
     * Warms the HERO bitmap of the card focus settled on, into the memory cache
     * (spec 2026-11-15 F3, re-shaped 0.9.400 by what the walk measured).
     *
     * What it replaces warmed the near field - one card back and one ahead -
     * from the ART DWELL, i.e. in the same frame the hero draws. The 0.9.399
     * walk says that could never be a hit for the draw it ran beside, and that
     * the neighbours it wrote were never drawn at all: `heroWarms=10` beside
     * `heroDraws=14`, `hits=2 misses=12`, with `hero=24MB/7` of a 44/48MB cache
     * held by entries the hero had not read. 117 focus arrivals for 14 draws is
     * the other half of it - the walk crosses roughly eight cards per settle, so
     * art warmed for the cards it passed is 3.5MB of speculation each time.
     *
     * So the settle is the unit, not the step: every arrival cancels the pending
     * warm and restarts the delay, and the only card that survives is the one the
     * walk stopped on - which is also the only card the hero will publish, once
     * its art is READY (2026-12-10). [HERO_WARM_AFTER_ART_MS] is all the warm is
     * given up front, and since 2026-11-27 that is short enough for the measured
     * decode to fit the lead the resolve leaves it - the card's url is resolved at
     * the arrival, so the delay gates only the decode. A
     * cancelled warm is not a lost one:
     * the next settle asks again, and the cancelled job's own `finally` releases
     * [heroArtPrefetchInFlight] so a card is never left wedged in it.
     *
     * Resolution and decode take separate permits since 2026-11-21 (F3): the URL
     * lookup is the long pole, so it must never hold the bitmap ceiling. The
     * decode itself is still behind [heroArtPrefetchSemaphore] and
     * [heroArtPrefetchInFlight]. It touches TMDB artwork only - never MDBList,
     * never a tracker.
     */
    private fun warmHeroLookahead(item: MetaPreview) {
        if (item.id.isBlank()) return
        val key = warmKeyOf(item)
        heroLookaheadJob?.cancel()
        heroLookaheadJob = viewModelScope.launch {
            // Give the hero's own art the box first (spec 2026-11-19, churn F2):
            // what the focus step asked for - the meta resolve and the tiles -
            // goes ahead of this decode, and a step that is still moving takes
            // the slot back before it is spent.
            try {
                // F3 (spec 2026-12-11): the delay exists to let the hero's own
                // art go first. When this card's URL is ALREADY known - the
                // lookahead resolved it on the way past - there is nothing for
                // the hero's resolve to beat, so the decode starts now.
                val urlKnown = !HeroArtWarmCache.peek(item.id, item.type)?.backdropUrl.isNullOrBlank()
                if (!urlKnown) delay(HERO_WARM_AFTER_ART_MS)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // The next step took the slot back before it was spent - the
                // debounce working, not a warm lost. Counted apart from a card
                // with no art, because only the second is unfixable by timing
                // (`skippedWalk`/`skippedNoArt` on the hero line).
                ImageLoadTrace.noteHeroWarmSkippedWalk()
                throw cancelled
            }
            if (!heroArtPrefetchInFlight.add(key)) {
                // The same card arrived again while its warm ran: the dedupe
                // working. Counted, or the line's arithmetic never closes -
                // 139 arrivals read as 42 cancelled beside 4 warms (0.9.437).
                ImageLoadTrace.noteHeroWarmSkippedInFlight()
                return@launch
            }
            try {
                // Resolution and decode have their own permits (spec 2026-11-21
                // F3): the URL lookup is the long pole, and holding a bitmap
                // permit across it queued every decode behind somebody else's
                // network. The bitmap permit is still the memory ceiling - two
                // hero decodes at a time.
                val artwork = heroUrlWarmSemaphore.withPermit {
                    resolveHeroArtworkForPrefetch(item)
                }
                // A title with no backdrop warms nothing
                // ([warmHeroArtBitmap] returns at its first line), and a
                // paste that cannot tell that from a cancelled warm has no
                // next move: the 0.9.401 walk showed `heroWarms=6` beside
                // `heroDraws=17` and both causes read the same.
                if (artwork?.backdropUrl.isNullOrBlank()) {
                    ImageLoadTrace.noteHeroWarmSkippedNoArt()
                } else {
                    heroArtPrefetchSemaphore.withPermit {
                        // Timed from here (settle over, permit held) to the
                        // finished bitmap. The dwell gives this ~520 ms before
                        // the hero draws - 600 minus the 80 ms delay - and the
                        // 0.9.431 walk's 45% hit rate could not say whether the
                        // misses were "no warm" or "warm arrived late". This
                        // sample is the answer, and it is the number the delay
                        // is set against (see [HERO_WARM_AFTER_ART_MS]).
                        val warmStartedAtMs = android.os.SystemClock.elapsedRealtime()
                        val decoded = warmHeroArtBitmap(artwork)
                        if (decoded) {
                            ImageLoadTrace.noteHeroWarmMs(
                                (android.os.SystemClock.elapsedRealtime() - warmStartedAtMs)
                                    .coerceAtMost(Int.MAX_VALUE.toLong())
                                    .toInt()
                            )
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // A step that arrives while the warm is resolving or decoding
                // is the same thing as one arriving during the delay: a warm
                // the walk did not spend. Counted here too, or `skippedWalk`
                // quietly stops meaning that once the delay is short enough
                // that most cancellations land mid-work (2026-11-27).
                ImageLoadTrace.noteHeroWarmSkippedWalk()
                throw e
            } catch (_: Exception) {
                // Best-effort: the focus path resolves it properly.
            } finally {
                heroArtPrefetchInFlight.remove(key)
            }
        }
    }

    /**
     * Warms the RAIL-SIZE tile bitmaps of the cards around [item] (spec
     * 2026-11-16, scrolling round three F3).
     *
     * The half of round two's F3 that was never built. [warmHeroLookahead] warms
     * the next cards at HERO size, which is what the hero swaps to - but a rail
     * card draws its own ~210x118dp tile, and that bitmap was decoded from disk
     * on the frame it first appeared. On a box with 32MB of a 48MB cache in use,
     * every walk step into fresh cards was a first-pass decode (the dig's
     * `cardDiskDecodes=6635`), each behind a TMDB lookup.
     *
     * What this does:
     *
     *  - neighbour cards BOTH ways, so a walk back over ground already seen is
     *    as warm as the walk forward;
     *  - the head cards of the rail above and below, because a vertical move
     *    lands on a card in a rail that has not been walked at all;
     *  - in PARALLEL, like the hero warm since the 2026-11-17 spec, so six
     *    cards cost one card's latency rather than six;
     *  - at the card's own drawn size, from [HomeRailMetrics] and the display
     *    density, so the entry written is the entry the card's AsyncImage reads
     *    (a size mismatch would warm a second, useless entry).
     *
     * It reuses [homeLandscapeArt] for the landscape URL, which is the same
     * memoised, semaphore-limited resolver the rail itself calls - so a warm
     * also primes the metadata lookup the card would otherwise pay for.
     *
     * Not a child of the resolve job (like the hero warm): a walk step that
     * cancels the resolve must not cancel the warm it already started.
     */
    private fun warmRailTiles(item: MetaPreview) {
        val rails = _rails.value
        if (rails.isEmpty()) return
        // The same lookup, the same index - one build serves both warms (F1).
        val slot = warmSlotOf(rails, item) ?: return
        val railIndex = slot.railIndex
        val rail = slot.rail
        val index = slot.itemIndex

        val neighbours = buildList {
            if (index > 0) {
                addAll(
                    rail.items
                        .subList(maxOf(0, index - RAIL_TILE_LOOKAHEAD_BACK), index)
                        .asReversed()
                )
            }
            rail.items.asSequence()
                .drop(index + 1)
                .take(RAIL_TILE_LOOKAHEAD_FORWARD)
                .forEach { add(it) }
            // The rails above and below: a vertical move's landing card.
            rails.getOrNull(railIndex - 1)?.items
                ?.take(RAIL_TILE_LOOKAHEAD_RAIL_HEAD)
                ?.let { addAll(it) }
            rails.getOrNull(railIndex + 1)?.items
                ?.take(RAIL_TILE_LOOKAHEAD_RAIL_HEAD)
                ?.let { addAll(it) }
        }
            .filter { it.id.isNotBlank() }
            .distinctBy { "${it.type}:${it.id}" }
        if (neighbours.isEmpty()) return

        val application = getApplication<Application>()
        val landscape = AppPreferences.homeLandscapeActive(application)
        // 2026-11-26: ONE size, from the same function the card's own request
        // uses (HomeRailMetrics.artSizePx). The warm is only worth anything if
        // it writes the entry the card reads.
        val artSize = HomeRailMetrics.artSizePx(
            landscapeCards = landscape,
            density = application.resources.displayMetrics.density,
        )
        if (artSize.width <= 0 || artSize.height <= 0) return

        viewModelScope.launch {
            // F4 (spec 2026-12-11): a tile warm is cache fill for cards the
            // viewer may never look at, so it is the work that waits. It stands
            // aside for a resolving hero and for a metered walk before it takes
            // a decode or a disk read - the paste's `decode duringFrame=148` and
            // its 1407 ms disk decode for a 640x360 tile are exactly this work
            // landing in the frame the walk was drawing.
            awaitHeroIdle("rail-tiles")
            walkQuiet.awaitQuiet()
            neighbours.map { next ->
                async {
                    val key = "${next.type}:${next.id}"
                    if (!railTileWarmInFlight.add(key)) return@async
                    try {
                        railTileWarmSemaphore.withPermit {
                            warmRailTile(
                                item = next,
                                landscape = landscape,
                                widthPx = artSize.width,
                                heightPx = artSize.height
                            )
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Best-effort: the card resolves it properly if this misses.
                    } finally {
                        railTileWarmInFlight.remove(key)
                    }
                }
            }.awaitAll()
        }
    }

    /**
     * One rail tile, decoded into the memory cache at the size its card draws.
     *
     * Landscape rails draw TMDB's card artwork - through the same resolver the
     * rail uses, so the warm and the card cannot pick different images - and
     * poster rails draw the poster the row brought.
     */
    private suspend fun warmRailTile(
        item: MetaPreview,
        landscape: Boolean,
        widthPx: Int,
        heightPx: Int
    ) {
        val url = if (landscape) {
            homeLandscapeArt(
                LandscapeArtRequest(
                    id = item.id,
                    type = item.type,
                    addonBackdrop = item.background
                )
            ).first ?: item.background ?: item.poster
        } else {
            TmdbRepository.cardPosterUrl(item.poster, widthPx)
        }
        if (url.isNullOrBlank()) return

        val application = getApplication<Application>()
        runCatchingCancellable {
            val result = coil3.SingletonImageLoader.get(application).execute(
                coil3.request.ImageRequest.Builder(application)
                    .data(url)
                    .size(widthPx, heightPx)
                    .build()
            )
            // Counted only when the warm really decoded (see noteRailTileWarm):
            // this decode is the one the card would have paid on the frame it
            // appeared, so `cardDiskDecodes` does not fall when the warm works -
            // it counts both. `cardDiskDecodes - tileWarms` is what is left.
            if (result is coil3.request.SuccessResult &&
                result.dataSource != coil3.decode.DataSource.MEMORY_CACHE
            ) {
                ImageLoadTrace.noteRailTileWarm()
            }
        }
    }

    /**
     * The hero artwork for one preview, by id shape - the same chain
     * [prefetchHeroArt] runs per card, in one place so the lookahead cannot resolve
     * a title differently from the backlog.
     */
    private suspend fun resolveHeroArtworkForPrefetch(item: MetaPreview): HeroArtwork? =
        try {
            // A title this process already resolved needs no detail at all: its
            // tmdb id came with the warm answer (spec 2026-12-11, F1).
            val knownTmdbId = HeroArtWarmCache.peek(item.id, item.type)?.tmdbId
            val quickTmdbId = when {
                item.id.startsWith("tmdb:", ignoreCase = true) ->
                    item.id.substringAfter(":").toIntOrNull()
                item.id.toIntOrNull() != null -> item.id.toIntOrNull()
                else -> null
            }
            val tmdbId = quickTmdbId ?: knownTmdbId ?: run {
                val detail = when {
                    item.id.startsWith("tt", ignoreCase = true) ->
                        tmdbRepository.fetchEnrichedMetaCached(item.id, item.type)
                    else -> null
                }
                detail?.id
            }

            val artwork = if (tmdbId != null && tmdbId > 0) {
                tmdbHeroArtworkRepository.resolve(
                    id = "tmdb:$tmdbId",
                    type = item.type,
                    tmdbId = tmdbId
                )
            } else {
                null
            }
            // Filed for the arrival: this is the URL a switch on this card can
            // start from, without being re-resolved.
            artwork?.let { art ->
                HeroArtWarmCache.put(
                    item.id,
                    item.type,
                    HeroArtWarmCache.Known(
                        backdropUrl = art.backdropUrl,
                        logoUrl = art.logoUrl,
                        tmdbId = tmdbId
                    )
                )
            }
            artwork
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private fun findBaseUrlForMeta(item: MetaPreview): String {
        return _rails.value.firstOrNull { rail ->
            rail.type.equals(item.type, ignoreCase = true) &&
                rail.items.any { it.id == item.id }
        }?.baseUrl
            ?: _rails.value.firstOrNull { rail ->
                rail.items.any { it.id == item.id }
            }?.baseUrl
            ?: ""
    }

    private val _refreshTrigger =
        MutableStateFlow(0L)


    /**
     * Profile-switch cleanup for the ViewModel's profile-bound in-memory
     * state. The singleton layers (watch history DB handle, watched-status
     * caches, addon list, Simkl cache) are reset by ProfileManager itself;
     * this clears what lives HERE: dismissal map, watched-key set, hero
     * state, up-next list, and the rails (rebuilt from the incoming
     * profile's own addon/catalog configuration).
     */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun observeProfileSwitches() {
        viewModelScope.launch {
            var first = true
            var lastProfileId: String? = null
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
                .collect { profile ->
                    if (first) {
                        // Skip the initial emission: init already loads
                        // against whatever profile was active at creation.
                        first = false
                        lastProfileId = profile?.id
                        return@collect
                    }
                    // Editing a profile - rename, avatar, PIN, kids ceiling -
                    // re-emits _activeProfile with the SAME id (see
                    // ProfileManager.rename/setPin/setKids*), and this collector
                    // treated every post-init emission as a switch. That was
                    // already an over-broad trigger (a needless rail rebuild on
                    // every edit) and the return-state reset below made it worse:
                    // renaming a profile cleared homeEntered, so the next Back
                    // from Detail was misread as a fresh entry - the restore
                    // effect skipped and the Continue Watching head landing
                    // re-armed. Only a genuinely different profile is a switch.
                    if (profile?.id == lastProfileId) {
                        Log.d("HOME_VM", "active profile re-emitted (edit) - no reset")
                        return@collect
                    }
                    lastProfileId = profile?.id
                    // Note: profile may be null transiently during a switch
                    // (all profiles deleted); still refresh - the stores then
                    // resolve to the legacy namespace, which is the correct
                    // post-switch target.
                    Log.d("HOME_VM", "profile switched -> ${profile?.id ?: "legacy"}")

                    // Bump the rail-build epoch FIRST: any rail build still
                    // streaming from the profile we just left is now stale
                    // and must not republish its rows (loadRailsInternal).
                    railBuildEpoch += 1
                    // ...then cancel it, rather than letting it run its deepen
                    // loops to the end while holding the mutex and the shared
                    // TMDB permits (spec 2026-11-29, F1). Its publishes are
                    // already epoch-guarded, so it has nothing left to say.
                    cancelStaleRailBuild()
                    // Same for the Upcoming publisher, which is a flow of its
                    // own rather than a derived one (see upcomingBuildEpoch):
                    // clearing it is only half the job, because the build that
                    // was already running for the profile being left would
                    // otherwise land on top of the cleared state.
                    upcomingBuildEpoch += 1
                    // And the CW pass's request version (spec 2026-11-29, F1):
                    // emptying the rail below is not an invalidation on its
                    // own. The outgoing pass is only cancelled once the new
                    // profile's Room flow re-emits past the debounce, and until
                    // then its seed and its tracker arrivals still pass
                    // [isLatestUpNextRequest] and republish the cards of the
                    // profile being left over the emptied rail. Bumping here
                    // makes every gate reject it from the switch moment.
                    invalidateUpNextRequests()

                    // Drop the RETURN state too: it belongs to the profile being
                    // left. Home is activity-scoped, so this ViewModel survives
                    // the ProfilePicker round-trip, and without this the switch
                    // comes back as a RETURN (not a fresh entry) scrolled to the
                    // previous profile's offset with focus on the card they last
                    // pressed. Card keys are profile-independent TMDB ids, so the
                    // remembered key is very often present on the new profile's
                    // rails and the restore effect lands on it. Resetting
                    // [homeEntered] also re-arms the fresh-entry Continue
                    // Watching head landing, which is gated on it.
                    homeEntered = false
                    lastFocusedRailItemKey = null
                    railScrollIndex = 0
                    railScrollOffset = 0

                    // A previous profile's error message must not sit under
                    // the new profile's rails while its build is in flight.
                    _error.value = null

                    // Genres are cached per profile (see resolvedHeroGenres):
                    // leaving the old profile's lines in the map would label
                    // the incoming profile's slides with titles it never
                    // resolved, and the next write would land in its file.
                    // Drop, then seed from the profile now active - the same
                    // read construction does, so a switch and a launch agree.
                    // A lookup still running was started for the profile just
                    // left; letting it land would write its genre into the new
                    // profile's map and file.
                    screensaverGenreJob?.cancel()
                    screensaverGenreJob = null
                    resolvedHeroGenres.clear()
                    resolvedHeroGenres.putAll(
                        AppPreferences.getScreensaverGenres(getApplication())
                    )
                    screensaverGenreLookupKey = null

                    dismissedContinueWatching.clear()
                    dismissedContinueWatching.putAll(loadDismissedContinueWatching())
                    explicitStatusSuppression =
                        SimklStatusSuppression.load(getApplication())

                    _watchedKeys.value = emptySet()
                    _partialWatchedKeys.value = emptySet()

                    // The tracker cards are about to be dropped, so the
                    // profile they were built for is no longer the rail's:
                    // null is the accurate value once the list is empty, and it
                    // is what stops the incoming pass seeding from them (spec
                    // 2026-11-29, F2).
                    upNextTrackerProfileId = null

                    // Empty the rail UP FRONT: without this, the previous
                    // profile's cards stayed on screen until the new
                    // profile's enriched pass finished (collectLatest cancels
                    // the stale pass, but cancellation alone doesn't repaint
                    // an already-published list). The snapshot seed below
                    // refills it from the NEW profile's raw rows instantly;
                    // the enriched pipeline replaces it when it lands.
                    _upNext.value = emptyList()
                    publishInstantUpNextSnapshot()

                    // Upcoming is BUILT from upNext but published through its
                    // own flow, so emptying upNext does not empty it: every rail
                    // family has to be dropped here, in the switch turn, or it
                    // stays on screen showing the profile being left until its
                    // rebuild lands - and that rebuild reads Simkl, this
                    // profile's history and one next-air-date lookup per show,
                    // which is the couple of seconds of "the previous profile's
                    // Upcoming, then it corrects itself".
                    _upcomingSchedule.value = emptyList()

                    // And the personalized row, which is built from the
                    // outgoing profile's completions: bump its epoch so a build
                    // already running cannot publish, cancel it, and empty the
                    // list so no card of the old profile's taste stays drawn
                    // while the new profile's build runs.
                    topPicksBuildEpoch += 1
                    topPicksJob?.cancel()
                    _topPicks.value = emptyList()
                    _topPicksArt.value = emptyMap()

                    // And the phone billboard, whose pages carry the feed and
                    // the settled state of the profile being left. The epoch is
                    // bumped BEFORE the cancel so a resolve already running
                    // cannot publish a page over the emptied list (its launch
                    // checked the epoch only once, at the point it lands).
                    billboardResolveEpoch += 1
                    billboardResolveJob?.cancel()
                    billboardResolveJob = null
                    billboardPoolJob?.cancel()
                    billboardPoolJob = null
                    billboardPoolFor = null
                    billboardPendingPages.value = null
                    billboardPendingFor = null
                    billboardHeldPublished = false
                    _billboardPages.value = emptyList()
                    // F2: the pool that reached the dealer belonged to the profile
                    // being left. Ask for it again, so the NEW ceiling filters it
                    // even when the rail list itself came back the same shape -
                    // the screens' effects key on the feed's value, and an equal
                    // list is no change.
                    billboardRequestedItems?.let { requested ->
                        resolveBillboard(requested, billboardTmdbOnlyIds)
                    }
                    // And its DEFAULT feed, which is TMDB's trending pair: it is
                    // loaded once and cached for the ViewModel's life, and it is
                    // ceiling-filtered for whichever profile loaded it. Left in
                    // place, a kids profile inherits the previous profile's
                    // adult trending titles as the hero above its own clean
                    // rails. The phone reloads it for the profile it is showing
                    // (its LaunchedEffect keys on the active profile), so
                    // emptying it here is what makes that reload happen.
                    _billboardTrendingDay.value = emptyList()

                    // Same for the caught-up Upcoming cards: they come from
                    // the account-wide Simkl feed and are only kids-filtered
                    // for the profile that built them, so nothing built for
                    // the profile we just left may survive the switch.
                    lastCaughtUpUpcomingItems = emptyList()
                    caughtUpUpcomingProfileId = null
                    lastLocalCaughtUpUpcomingItems = emptyList()
                    localCaughtUpUpcomingProfileId = null
                    caughtUpUpcomingLoadedAt = 0L

                    // Same for the addon rails: catalog rails for a NON-kids
                    // profile (adult content) visibly lingered for seconds
                    // after switching to a kids profile, until the kids
                    // profile's own catalogs finished fetching. Drop them
                    // now so Home shows the loading state instead of the
                    // previous profile's content.
                    _rails.value = emptyList()
                    // And the art filed beside them, or a rail of the same key on
                    // the profile just entered would paint the outgoing one's
                    // artwork.
                    _railArt.value = emptyMap()
                    railInfo.clear()
                    loadingRails.clear()
                    exhaustedRails.clear()
                    railSourceOffset.clear()

                    _heroMeta.value = null
                    _heroTmdbDetail.value = null
                    _heroBackdropUrl.value = null
                    _heroLogoUrl.value = null
                    _heroTrailerKey.value = null
                    // The marker too: the items those states described belong
                    // to the profile being left, so nothing about them may read
                    // as settled for the one that replaces it.
                    _heroSettledKey.value = null
                    heroResolveJob?.cancel()

                    // Hard-drop the watched-state caches, including the
                    // resume-suppression tracker snapshot, before the rebuild
                    // below: the tracker marks belong to the profile being
                    // left, and the rail/Upcoming rebuilds only soft-clear.
                    clearWatchedStateCaches(hard = true)

                    rebuildRailsForActiveProfile()
                    refreshUpNext()
                    // The incoming profile's own completions, blended afresh.
                    refreshTopPicks()
                    // And its ratings queue, on the same reasoning (spec 2026-11-18,
                    // taste drain F1): placed AFTER the switch has landed, so
                    // the drain reads the queue of the profile that just became
                    // active rather than the one being left. `drain` is
                    // profile-safe on its own - it stops if the profile changes
                    // mid-pass.
                    com.kennyb1201.kbstream.data.library.TasteRatingSubmission
                        .requestDrain(getApplication())
                    // And BingeCat's favorites queue, on the same reasoning
                    // (spec 2026-11-29, audit G11): the queue is
                    // profile-namespaced, so the drain must read the incoming
                    // profile's entries, and the pass re-checks the profile
                    // before each write anyway.
                    runCatching {
                        bingecatRepository
                            .schedulePendingFavoritesFlush()
                    }
                }
        }
    }

    private fun observeAddonChanges() {
        viewModelScope.launch {
            // Skip the initial emission (init's loadRails() already covers
            // it — without this, Home loaded every catalog TWICE on cold
            // start) and debounce bursts so rapid addon edits (reorder,
            // toggle several catalogs) coalesce into one rebuild instead of
            // serially refetching the whole home per change.
            var first = true
            addonManager.installedAddons
                .debounce(300)
                .collectLatest {
                    if (first) {
                        first = false
                        return@collectLatest
                    }
                    // Rebuild rails immediately when addon/catalog settings
                    // change (reorder, show/hide, add/remove) without
                    // clearing the catalog cache, so the new order/visibility
                    // shows up right away from the in-memory cache instead of
                    // a slow full network refetch. The manual REFRESH paths
                    // still pass clearCatalogCache = true.
                    loadRailsInternal(
                        forceRefresh = true,
                        clearCatalogCache = false,
                        coalesce = true
                    )
                }
        }
    }

    /**
     * Rebuilds the rails when the viewer's OWN catalogs change.
     *
     * The Catalog Builder is a screen away from Home, so without this a rail
     * built there showed up only after the stale-resume refetch (or a manual
     * refresh). Deliberately the same shape as [observeAddonChanges]: skip the
     * first emission ([CustomCatalogStore.revision] starts at 0 and init's
     * loadRails already covers it), debounce bursts so a catalog edited field by
     * field rebuilds once, and refetch without clearing the catalog cache so
     * only the new/changed rules cost a round trip.
     */
    private fun observeCustomCatalogChanges() {
        viewModelScope.launch {
            var first = true
            com.kennyb1201.kbstream.data.catalogs.CustomCatalogStore.revision
                .debounce(300)
                .collectLatest {
                    if (first) {
                        first = false
                        return@collectLatest
                    }
                    loadRailsInternal(
                        forceRefresh = true,
                        clearCatalogCache = false,
                        coalesce = true
                    )
                }
        }
    }

    /**
     * The stream id to play for a stored Continue Watching id, with its root
     * re-verified against TMDB.
     *
     * The row's id was built by whatever build filed it, or synced from another
     * device, so it can name a catalog id TMDB only knows under the other type
     * - and playing it asks the add-ons for the other title's streams. See
     * [TmdbRepository.verifiedEpisodeStreamId] for the lookup; this is only the
     * screen-facing door to it, kept here so the repository stays this view
     * model's own dependency.
     */
    internal suspend fun verifiedResumeStreamId(
        streamId: String,
        showName: String?,
        type: String
    ): String = tmdbRepository.verifiedEpisodeStreamId(streamId, showName, type)

    fun refreshUpNext() {

        viewModelScope.launch {

            // An explicit refresh is the viewer asking Home to catch up with the
            // trackers, so the suppression revalidation is due now (spec
            // 2026-11-29, G5). The pass is still bounded: it only re-reads the
            // suppressed shows, from cached tracker snapshots, and a cold answer
            // does not count as an unmark.
            lastSuppressionRevalidationAtMs = 0L

            clearWatchedStateCaches()

            _refreshTrigger.value += 1
        }
    }

    /**
     * Long-press "Remove" on a Continue Watching card: deletes every
     * in-progress resume row for the parent so the show/movie leaves the
     * rail. Completed-episode history is kept so watched badges survive.
     */
    fun removeFromContinueWatching(item: UpNextItem) {

        val parentId = item.parentId
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: item.historyRowId
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            ?: return

        viewModelScope.launch {

            try {

                // Local guarantee: remember the dismissal up front so the
                // card cannot resurface from a stale Simkl feed snapshot
                // while the remote delete calls settle (or if one of them
                // fails). Watching the title again later clears this.
                //
                // ONE TIMESTAMP, EVERY id flavor the card knows: the card is
                // rebuilt from the kept completed-episode rows on the next
                // Home build, and those rows can carry the other id form, so
                // a dismissal recorded under the flavor this card happened to
                // carry never matched the rebuild (see [upNextDismissalKeys]).
                val dismissedAt =
                    System.currentTimeMillis()

                upNextDismissalKeys(item).forEach { key ->
                    dismissedContinueWatching[key] = dismissedAt
                }

                persistDismissedContinueWatching()

                val removedResumeIds = watchHistoryRepository.deleteResumeRowsForParent(parentId)

                // Fallback path removed a single row by its raw id; also
                // drop that exact row so the item always leaves the rail.
                item.historyRowId?.let { rowId ->
                    watchHistoryRepository.deleteById(rowId)
                }

                // The cloud copy has to go with the local one, or the row is
                // back on the next sync: the pull re-inserts any remote row
                // that is newer than a local row which no longer exists, so
                // "Remove" looked like it had done nothing. That is also how
                // a row another profile's session filed here (see
                // PlaybackHistoryWriter) kept reappearing.
                SupabaseSync.deleteHistoryRows(
                    removedResumeIds + listOfNotNull(item.historyRowId)
                )

                // Dismiss is not unmark (spec 2026-12-16, F1.4): deleting
                // resume rows and remembering the local dismissal never
                // deletes whole-title history from Simkl, BingeCat, or any
                // other leg. Completed-episode history stays intact; the
                // dismissal and the local resume clear are the whole action.
                clearTrackerPlaybackSessions(item, parentId)

                // Keep the TV launcher Continue Watching rail in sync with
                // the in-app removal (full reconcile is cheap and self-healing).
                TvLauncherPublisher.sync(
                    getApplication(),
                    watchHistoryRepository.getAll()
                )

                // Same cache invalidation the mark path needs: a removal that
                // leaves the watched-state maps in place can re-merge them and
                // feed the card back from a snapshot taken before the row was
                // deleted (see the mark path above).
                clearWatchedStateCaches()

                _refreshTrigger.value += 1

                Log.i(
                    "HOME_UPNEXT",
                    "Removed continue watching parent=$parentId"
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Cancellation is not a failure: rethrow so a superseded
                // build is not logged as a failed removal.
                throw e
            } catch (e: Exception) {

                Log.e(
                    "HOME_UPNEXT",
                    "Failed to remove continue watching parent=$parentId",
                    e
                )
            }
        }
    }

    /**
     * Explicit Simkl status write from a Continue Watching menu (F1).
     *
     * Hold/drop records the per-profile suppression BEFORE the remote write is
     * sent, then removes the card immediately (the write may queue offline).
     * Watching revives: clears suppression and returns the title to Simkl's
     * watching bucket. The write is queued/parked through the completion queue.
     */
    fun setContinueWatchingStatus(item: UpNextItem, status: String) {
        val normalized = status.trim().lowercase()
        if (!SimklStatusRules.isWritableStatus(normalized)) return
        val mediaType = upNextMediaType(item.parentType).let {
            if (it == "movie") "movie" else "series"
        }
        if (SimklStatusRules.rejectedMovieHold(mediaType, normalized)) return
        val raw = item.parentId?.trim().orEmpty()
        val imdbId = raw.takeIf { it.startsWith("tt") }
        val tmdbId = item.tmdbId?.takeIf { it > 0 }
            ?: raw.removePrefix("tmdb:").toIntOrNull()
                ?.takeIf { raw.startsWith("tmdb:") && it > 0 }
        val simklId = raw.removePrefix("simkl:").toIntOrNull()
            ?.takeIf { raw.startsWith("simkl:") && it > 0 }
        val keys = upNextDismissalKeys(item) +
            SimklStatusRules.suppressionKeys(mediaType, imdbId, tmdbId, simklId, item.title)
        if (keys.isEmpty()) return
        val app = getApplication<Application>()
        val reason = SimklStatusRules.reasonWord(normalized)
        if (reason != null) {
            // Optimistic local truth first: the card leaves before the network.
            SimklStatusSuppression.suppress(app, keys, normalized)
            explicitStatusSuppression = SimklStatusSuppression.load(app)
            _upNext.value = _upNext.value.filterNot { card ->
                upNextDismissalKeys(card).any { it in keys }
            }
            _refreshTrigger.value += 1
        } else if (normalized == SimklStatusRules.WATCHING) {
            if (SimklStatusSuppression.clear(app, keys)) {
                explicitStatusSuppression = SimklStatusSuppression.load(app)
            }
        }
        viewModelScope.launch {
            runCatchingCancellable {
                simklRepository.setSimklStatus(
                    mediaType = mediaType,
                    imdbId = imdbId,
                    tmdbId = tmdbId,
                    simklId = simklId,
                    title = item.showTitle ?: item.title,
                    to = normalized
                )
            }
            _refreshTrigger.value += 1
        }
    }

    /**
     * Long-press "Mark as Watched" on a Continue Watching card.
     *
     * A movie is marked watched through the shared whole-title path; a card
     * that names an episode marks exactly that episode, so the rail advances
     * to the next one instead of the whole show disappearing. Either way the
     * card has to leave the rail for good, so the mark is followed by the
     * same tracker-session cleanup and dismissal a Remove uses - otherwise
     * the paused remote session keeps feeding the card back on the next
     * refresh even though the local history was cleaned up.
     */
    fun markContinueWatchingAsWatched(item: UpNextItem) {

        val target =
            upNextWatchedTarget(item)
                ?: return

        viewModelScope.launch {

            try {

                // Local guarantee: a mark made while a stale feed snapshot is
                // in flight must not be re-added by it. Watching the title
                // again later clears this.
                //
                // Recorded under every id flavor for the same reason Remove
                // is (see [upNextDismissalKeys]).
                val dismissedAt =
                    System.currentTimeMillis()

                upNextDismissalKeys(item).forEach { key ->
                    dismissedContinueWatching[key] = dismissedAt
                }

                persistDismissedContinueWatching()

                // Mark-watched clears any hold/drop suppression for this title
                // (spec 2026-12-16, §3).
                if (SimklStatusSuppression.clear(getApplication(), upNextDismissalKeys(item))) {
                    explicitStatusSuppression =
                        SimklStatusSuppression.load(getApplication())
                }

                when (target) {
                    is UpNextWatchedTarget.WholeTitle ->
                        watchedStatusRepository.markWatchedLocal(
                            target.parentId,
                            target.type
                        )

                    is UpNextWatchedTarget.Episode ->
                        watchedStatusRepository.markEpisodeWatchedLocal(
                            id = target.parentId,
                            type = "series",
                            season = target.season,
                            episode = target.episode,
                            episodeStreamId = target.episodeStreamId,
                            showName = target.title,
                            posterUrl = target.poster,
                            tmdbId = target.tmdbId
                        )
                }

                // Scoped to the marked episode when the card named one, so a
                // paused session on ANOTHER episode of the same show stays
                // on the rail.
                clearTrackerPlaybackSessions(
                    item = item,
                    parentId = target.parentId,
                    seasonsEpisodes =
                        (target as? UpNextWatchedTarget.Episode)
                            ?.let { setOf(it.season to it.episode) }
                )

                // Keep the TV launcher rail in sync with the in-app change
                // (full reconcile is cheap and self-healing).
                TvLauncherPublisher.sync(
                    getApplication(),
                    watchHistoryRepository.getAll()
                )

                // The watched-state caches hold the snapshot the rail was last
                // built from, and markEpisodeWatchedLocal above does NOT go
                // through them. Without dropping them here the re-merge reads
                // the stale maps (which do not include the episode just
                // marked), resolves the SAME next episode, and the rail cannot
                // advance until the feed's TTL expires minutes later. This is
                // refreshUpNext()'s own pair, inlined so a caller already on
                // the viewModelScope does not start a second coroutine.
                clearWatchedStateCaches()

                _refreshTrigger.value += 1

                Log.i(
                    "HOME_UPNEXT",
                    "Marked continue watching watched parent=${target.parentId}"
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(
                    "HOME_UPNEXT",
                    "Failed to mark continue watching watched ${target.parentId}",
                    e
                )
            }
        }
    }

    /**
     * Mirrors a Continue Watching removal/mark to the trackers' open playback
     * sessions. Playback-sourced cards (paused mid-title) live in a separate
     * Simkl playback table and an MDBList paused session, so cleaning up
     * local history alone leaves the card resurfacing from the remote feed. A
     * paused title is usually backed by BOTH a local resume row and a remote
     * session, and the rail dedupe can surface the local twin (which carries
     * no playbackId), so this sweeps every open session for the parent
     * instead of only the one the card happened to carry. When
     * [seasonsEpisodes] is given, only those episodes are swept.
     */
    private suspend fun clearTrackerPlaybackSessions(
        item: UpNextItem,
        parentId: String,
        seasonsEpisodes: Set<Pair<Int, Int>>? = null
    ) {
        if (
            simklRepository.isConfigured() &&
            simklRepository.hasToken()
        ) {
            simklRepository.deletePlaybackSessionsForParent(
                parentId = parentId,
                title = item.title,
                seasonsEpisodes = seasonsEpisodes
            )
            item.playbackId?.let { playbackId ->
                simklRepository.deletePlaybackSession(
                    playbackId
                )
            }
        }

        if (MdbListClient.isConfigured(getApplication())) {
            runCatchingCancellable {
                MdbListClient.scrobbleClear(
                    getApplication(),
                    isMovie = item.parentType?.lowercase() == "movie",
                    imdbId = item.parentId
                        ?.takeIf { it.startsWith("tt") },
                    tmdbId = item.tmdbId,
                    season = item.season,
                    episode = item.episode
                )
            }.onFailure {
                Log.w(
                    "HOME_UPNEXT",
                    "MDBList scrobble/clear failed: ${it.message}"
                )
            }
        }

        // Trakt's paused sessions are addressed by their own id, which only a
        // Trakt card carries. A local twin has none, and sweeping the whole
        // account's playback list to find it would cost a read per removal.
        if (traktRepository.isConfigured() && traktRepository.hasToken()) {
            item.id.removePrefix("trakt:").toLongOrNull()?.let { sessionId ->
                runCatchingCancellable {
                    traktRepository.removePlaybackSession(sessionId)
                }.onFailure {
                    Log.w(
                        "HOME_UPNEXT",
                        "Trakt playback removal failed: ${it.message}"
                    )
                }
            }
        }
    }

    private fun loadDismissedContinueWatching(): MutableMap<String, Long> {

        val raw =
            dismissalPrefs.getString(
                PREFS_DISMISSED_UPNEXT,
                null
            )
                ?: return mutableMapOf()

        return runCatching {

            val json =
                JSONObject(raw)

            val keys =
                json.keys()

            buildMap {
                while (keys.hasNext()) {
                    val key =
                        keys.next()

                    put(
                        key,
                        json.optLong(key)
                    )
                }
            }
                .toMutableMap()
        }
            .getOrDefault(
                mutableMapOf()
            )
    }

    private fun persistDismissedContinueWatching() {

        runCatching {

            val json =
                JSONObject()

            dismissedContinueWatching.forEach { (key, dismissedAt) ->
                json.put(key, dismissedAt)
            }

            dismissalPrefs
                .edit()
                .putString(
                    PREFS_DISMISSED_UPNEXT,
                    json.toString()
                )
                .putLong(
                    DISMISSALS_SYNCED_AT,
                    System.currentTimeMillis()
                )
                .apply()

            // Cross-device sync: dismissals follow the user between TVs.
            // Timestamped like the library blob so an offline dismissal on
            // one device isn't clobbered by an older cloud row.
            val appCtx = getApplication<Application>()
            // F2 (release blocker spec 2026-12-11): the blob's stamp is THIS
            // edit, and only a device that dismissed something publishes one -
            // a fresh install's Sync-now must not resurrect them.
            com.kennyb1201.kbstream.data.sync.SyncEditStamps.markEdited(
                appCtx,
                com.kennyb1201.kbstream.data.sync.SyncEditStamps.DISMISSALS
            )
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                appCtx,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_DISMISSALS,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.buildDismissals(appCtx)
            )
        }
    }

    /**
     * Holds the CARRIED advance cards the evidence already in hand proves stale,
     * before they paint (spec 2026-12-10, F2).
     *
     * The field report is the ghost card: a Continue Watching card was on
     * screen for a minute or two and then vanished. The slot that carries a
     * `nextup:` card is seeded from the previous rail (and, on a cold start,
     * from the last launch's stored set) so the local half paints first - and
     * until the walk answered, nothing asked whether this device's own rows, or
     * the feeds' caught-up verdict, already proved the card's episode watched.
     * Tracker cards have obeyed those classes for a long time; a carried card is
     * the same kind of offer, so it obeys them too.
     *
     * Per card, never per slot: a show the evidence clears paints with its
     * neighbours, so the rail is never held back waiting for Simkl or the walk.
     * A card that proves nothing (a cold cache, a failed read, no rows) is not
     * held - fail open, exactly as before.
     */
    private suspend fun dropHeldAdvanceCards(
        items: List<UpNextItem>,
        completedRowsSnapshot: Result<List<CompletedSeriesRow>>? = null
    ): List<UpNextItem> {
        val provisional = items.filter { item -> item.advanceProvisional }
        if (provisional.isEmpty()) return items

        val verdicts = provisionalAdvanceHolds(provisional, completedRowsSnapshot)
        if (verdicts.isEmpty()) return items

        noteCwProvisionalHeld(verdicts, provisional)

        return items.filterNot { item ->
            when (verdicts[item.id]) {
                // Proved watched / caught up: out of the publish before paint.
                ProvisionalAdvanceHold.COMPLETED,
                ProvisionalAdvanceHold.CAUGHT_UP -> true

                // Proved to name its own unaired episode: counted as held, but
                // left in the list - the read-site rule withholds it from
                // Continue Watching and Upcoming's leg (a) keeps the card
                // (spec 2026-12-10, F3).
                ProvisionalAdvanceHold.UNAIRED,
                null -> false
            }
        }
    }

    /**
     * The carried cards' verdicts, reached ONCE per build and reused by every
     * later publish (see [cwProvisionalHolds]).
     *
     * The reads are the ones [dropJustCompletedTrackerCards] already performs
     * for the tracker half - this device's completed rows and the feeds' own
     * watched-state cache - so a rail WITH tracker cards pays nothing new, and a
     * rail without them pays one set for the build instead of one per publish.
     */
    private suspend fun provisionalAdvanceHolds(
        provisional: List<UpNextItem>,
        completedRowsSnapshot: Result<List<CompletedSeriesRow>>? = null
    ): Map<String, ProvisionalAdvanceHold> {
        val key = provisional.mapTo(LinkedHashSet()) { item -> item.id }

        cwProvisionalHolds
            ?.takeIf { entry -> entry.first == key }
            ?.let { entry -> return entry.second }

        val recentRows =
            try {
                historyDao.getRecentlyCompletedWithoutResume(
                    System.currentTimeMillis() - JUST_COMPLETED_CARD_SUPPRESSION_MS
                )
            } catch (_: Exception) {
                emptyList()
            }

        val completedRows =
            completedRowsSnapshot?.getOrElse { emptyList() }
                ?: try {
                    historyDao.getCompletedSeriesRows()
                } catch (_: Exception) {
                    emptyList()
                }

        val completedRowList = recentRows.map { it.toCompletedSeriesRow() } + completedRows

        val holds =
            provisionalAdvanceVerdicts(
                cards = provisional,
                completed =
                    completedTargetMarks(
                        completedRowList,
                        resolveCompletedRowTmdbIds(completedRowList)
                    ),
                caughtUpShowKeys =
                    caughtUpShowKeysFor(provisional, includeCarriedAdvance = true)
            )

        cwProvisionalHolds = key to holds
        return holds
    }

    /** Records this build's held carried cards for the `nextupSlot` trace line,
     * and names each one in the `cw.skip` block.
     *
     * F5 (2026-12-13): the field paste for a show missing from Continue
     * Watching carried "held caught-up" on the `nextupSlot` line and no
     * `cw.skip` line at all - the held card never reaches the hidden-title pass,
     * so the block that exists to explain a missing show said nothing about the
     * one show that was missing. `held-…` is the reason word that names the
     * evidence class, so the next paste reads like every other skip.
     */
    private fun noteCwProvisionalHeld(
        verdicts: Map<String, ProvisionalAdvanceHold>,
        cards: List<UpNextItem> = emptyList()
    ) {
        verdicts.forEach { (id, reason) -> cwHeldProvisionalAdvance.putIfAbsent(id, reason) }

        if (cards.isEmpty()) return

        cards.forEach { card ->
            val reason = verdicts[card.id] ?: return@forEach
            val cardEpisode = card.season?.let { season ->
                card.episode?.let { episode -> "S${season}E$episode" }
            } ?: "unknown"
            CwLoadTrace.noteSkip(
                "show=${card.parentId ?: "unknown"} card=$cardEpisode " +
                    "reason=held-" + reason.name.lowercase().replace('_', '-')
            )
        }
    }

    /**
     * Drops TRACKER cards whose target this profile has already watched on this
     * device - the rule the rail used to apply only once, when a completion's
     * push landed.
     *
     * Continue Watching is a merge of this profile's own history and the
     * tracker feeds. A completion leaves the local side the instant it is
     * written, but the tracker's copy of the title is stale by definition - and
     * a fetch that fails (or is answered before the tracker moved on) puts the
     * finished card back, which is why "something stays in Continue Watching
     * for about forty-five seconds after watching it". The local completion is
     * the one input already known to be true, so it decides here instead of the
     * rail waiting on a feed.
     *
     * This runs on EVERY publish (see [applyContinueWatchingDismissals]), not
     * only on the completion bus, because every later re-merge - a resume
     * refresh, one of the lag retries, a TTL expiry - can re-read the trackers'
     * copy of the title. The all-time completed-series read is what makes the
     * rule hold for an episode watched days ago as well as for the one written
     * a second ago; the recency-windowed read stays for the case it is the only
     * evidence for, a MOVIE completion (a film has no episode to match, so its
     * card is dropped by title alone).
     *
     * Read fresh on every call. A failed read degrades to the other one rather
     * than keeping every card: the surviving read is still local evidence, and
     * the recent read's own failure used to leave the rail untouched.
     */
    private suspend fun dropJustCompletedTrackerCards(
        items: List<UpNextItem>,
        completedRowsSnapshot: Result<List<CompletedSeriesRow>>? = null
    ): List<UpNextItem> {
        if (items.isEmpty()) return items

        // The CARRIED advance cards first (spec 2026-12-10, F2): a `nextup:`
        // card seeded from the previous rail, or from the last launch's stored
        // set, paints before the walk can rebuild it - and nothing used to ask
        // whether the evidence already in hand proved it stale. Held cards are
        // out of the list from here on, so the tracker rule below never sees
        // them. One read set per build, and only while a carried card is
        // present (see [dropHeldAdvanceCards]).
        val provisionalSafe = dropHeldAdvanceCards(items, completedRowsSnapshot)

        // Only tracker cards can be stale here: local cards are built from the
        // rows this rule reads. Skipping the reads for a local-only rail keeps
        // the common case free.
        if (provisionalSafe.none { item -> isTrackerSourcedCard(item) }) return provisionalSafe

        // Two reads, one rule. The recent one is the completion's own event
        // window and the only evidence a MOVIE completion leaves (a film has
        // no episode to match, so its card is dropped by title alone). The
        // all-time series read is what makes "never offer a locally-watched
        // episode" an invariant of the merge rather than of the bus: a tracker
        // card pointing at an episode completed days ago is just as stale as
        // one pointing at the episode completed a minute ago, and every
        // re-merge (a resume refresh, a lag retry, a TTL expiry) passes here.
        //
        // A failed read degrades to the other one rather than keeping every
        // card: the surviving read is still local evidence.
        val recentRows =
            try {
                historyDao.getRecentlyCompletedWithoutResume(
                    System.currentTimeMillis() - JUST_COMPLETED_CARD_SUPPRESSION_MS
                )
            } catch (_: Exception) {
                emptyList()
            }

        val completedRows =
            completedRowsSnapshot?.getOrElse { emptyList() }
                ?: try {
                    historyDao.getCompletedSeriesRows()
                } catch (_: Exception) {
                    emptyList()
                }

        // The tracker feeds' OWN verdict, for a completion that left no row on
        // this device at all (spec 2026-11-12, F2 - Eternally Yours S1E6). A
        // show finished on another device, or one the tracker records as
        // finished before this TV ever saw it, writes nothing into this
        // profile's watch_history, so the local reads below are empty and the
        // ghost card survived every re-merge. Read BEFORE the early return:
        // "no local rows" is exactly the case that return used to swallow.
        val caughtUpShowKeys = caughtUpShowKeysFor(provisionalSafe)

        if (recentRows.isEmpty() && completedRows.isEmpty() && caughtUpShowKeys.isEmpty()) {
            return provisionalSafe
        }

        // The rows carry no TMDB id (watch_history has no such column), and the
        // tracker cards' show identity is mostly `parent:<type>:<tmdbId>`. The
        // one identity both sides can always share is therefore resolved here,
        // where the resolver is in reach, and handed to the pure predicate -
        // which is only ever given marks (see completedTitleMark).
        val completedRowList = recentRows.map { it.toCompletedSeriesRow() } + completedRows
        val tmdbByParentId = resolveCompletedRowTmdbIds(completedRowList)

        val kept =
            dropTrackerCardsForCompletedTargets(
                provisionalSafe,
                completedRowList,
                tmdbByParentId,
                caughtUpShowKeys
            )

        if (kept.size != provisionalSafe.size) {
            Log.d(
                "HOME_UPNEXT",
                "Dropped ${provisionalSafe.size - kept.size} tracker card(s) for watched episodes"
            )
        }

        return kept
    }

    /**
     * The tracker feeds' own "nothing left to watch" verdict for the shows
     * behind the cards this pass weighs, as the identity keys a card answers to
     * ([upNextStrongIdentityKeys]).
     *
     * Two classes of card ask it now (spec 2026-12-10, F2): a TRACKER card, as
     * it always has, and - through [includeCarriedAdvance] - a CARRIED advance
     * card, which is the rail's own `nextup:` pointer to a show the viewer is
     * owed. The verdict is about the show, not about who offered it, so both
     * read the same answer and profile-scoped evidence.
     *
     * WHY THIS EXISTS (spec 2026-11-12, F2). The merge's completion rule reads
     * this DEVICE's watch_history, and only that. An episode finished on another
     * device - or a show the tracker itself records as finished, from before
     * this TV ever played it - leaves no local row, so there was no evidence at
     * all and the "next up" card for a finished episode stayed on the rail
     * through every re-merge (Eternally Yours S1E6, build 262). The tracker feed
     * that offered it is also the source that SAYS it is finished;
     * [WatchedStatusRepository] is where that answer already lives, because it
     * merges the remote feeds' own watched sets (Simkl, MDBList, Trakt) with the
     * profile's rows and answers "is there anything left to watch" per title.
     *
     * Only POSITIVE answers are used. A cold cache, a blank title, a failed
     * lookup or an id form the cache has never seen answers false and the card
     * is kept - exactly the behaviour before this existed - so the rule can
     * never drop a card on missing information, and can never over-match on a
     * title (the keys here are ids, not names).
     */
    private suspend fun caughtUpShowKeysFor(
        items: List<UpNextItem>,
        /**
         * Also answer for CARRIED advance cards (spec 2026-12-10, F2). A
         * `nextup:` card is this rail's own offer rather than a feed's, but the
         * verdict is about the SHOW - "nothing aired is left" - so it is the
         * same evidence, read from the same repository, and the carried card
         * must obey it before it paints. Off for the tracker path, which has no
         * local advance cards to weigh.
         */
        includeCarriedAdvance: Boolean = false
    ): Set<String> {
        fun answersFor(item: UpNextItem): Boolean =
            isTrackerSourcedCard(item) ||
                (includeCarriedAdvance && item.advanceProvisional)

        if (items.none { item -> answersFor(item) }) return emptySet()

        return buildSet {
            items.forEach { item ->
                if (!answersFor(item)) return@forEach

                val mediaType =
                    item.parentType?.takeIf { type -> type.isNotBlank() } ?: "series"

                // Both id flavors this card can be cached under: the parent id
                // it navigates by ("tt…" on a Simkl card) and the TMDB id it
                // resolved. Any hit is this card's own show, so a hit is enough.
                val idForms =
                    listOfNotNull(
                        item.parentId?.takeIf { id -> id.isNotBlank() },
                        item.tmdbId
                            ?.takeIf { tmdb -> tmdb > 0 }
                            ?.let { tmdb -> "tmdb:$tmdb" }
                    )

                // 6918 CW unmark F3: an explicit unmark is the viewer's latest
                // word, so a leg that still counts the cleared episodes as
                // watched cannot drop the card. Field case: episodes 2-4 were
                // unmarked and the show stayed out of Continue Watching because
                // this verdict - read off the stale trackers - still said
                // "nothing aired is left".
                val unmarkedAt =
                    try {
                        watchedStatusRepository.explicitlyUnmarkedAt(idForms, mediaType)
                    } catch (_: Exception) {
                        null
                    }
                if (unmarkedAt != null) return@forEach

                // Owed removes count too: a show with a parked remove for this
                // profile is not caught up while the clear is still owed.
                val removePending =
                    try {
                        com.kennyb1201.kbstream.data.trackers.PendingTrackerRemovesStore
                            .hasPendingForShow(getApplication(), idForms)
                    } catch (_: Exception) {
                        false
                    }
                if (removePending) return@forEach

                val caughtUp =
                    idForms.any { form ->
                        try {
                            watchedStatusRepository.isWatchedCached(form, mediaType)
                        } catch (_: Exception) {
                            false
                        }
                    }

                if (caughtUp) {
                    addAll(upNextStrongIdentityKeys(item))
                }
            }
        }
    }

    /**
     * The TMDB id of every completed row that is filed under an IMDb id, keyed
     * by the identifier form the marks use (see [upNextIdentifier]).
     *
     * Why it is needed: a completion is filed under whatever id the player had
     * ("tt…" from an add-on stream, "tmdb:<n>" from a tracker card), while a
     * tracker card names its show mostly by `parent:<type>:<tmdbId>`. Without
     * this bridge a perfectly completed show is unmatchable whenever the two
     * sides picked different flavours - which is the field report: stale cards
     * surviving every merge and every cold start.
     *
     * Bounded on purpose, and only ever an improvement: "tt…" rows are all this
     * can resolve, a failed lookup answers null (the mark is then built exactly
     * as it was before this existed), and the resolver's own
     * memory + table caches make every later merge free. The cap and the small
     * concurrency window are there so the FIRST merge after an update cannot
     * spend a minute of /find calls on a library with hundreds of finished
     * shows: whatever is left over resolves on a later merge, once the earlier
     * answers are cached.
     */
    private suspend fun resolveCompletedRowTmdbIds(
        rows: List<CompletedSeriesRow>
    ): Map<String, Int> {
        val wanted = rows
            .mapNotNull { row ->
                val identifier = upNextIdentifier(row.parentId)
                    ?.takeIf { it.startsWith("tt") }
                    ?: return@mapNotNull null
                // The same bucket decision completedTitleMark makes: a row
                // that names an episode is a series, whatever flavour an addon
                // filed it under, and /find must be asked for a series or it
                // answers with a movie result that does not exist.
                val type =
                    if (namedEpisodeNumber(row.season) != null &&
                        namedEpisodeNumber(row.episode) != null
                    ) {
                        "series"
                    } else {
                        row.type?.takeIf { it.isNotBlank() } ?: "movie"
                    }
                identifier to type
            }
            .distinct()
            .take(COMPLETED_ROW_RESOLUTION_CAP)

        if (wanted.isEmpty()) return emptyMap()

        val resolved = mutableMapOf<String, Int>()
        wanted.chunked(COMPLETED_ROW_RESOLUTION_PARALLELISM).forEach { batch ->
            val answers = coroutineScope {
                batch.map { (identifier, type) ->
                    async {
                        // A failure here must not fail the drop: a mark without
                        // the TMDB key is today's behaviour, never worse.
                        // Cancellable, not bare runCatching: this is a suspend
                        // call and a profile switch must not be held up by it.
                        runCatchingCancellable {
                            tmdbRepository.resolveTmdbId(identifier, type)
                        }
                            .getOrNull()
                            ?.takeIf { it > 0 }
                            ?.let { tmdbId -> identifier to tmdbId }
                    }
                }.awaitAll()
            }
            answers.forEach { answer ->
                answer?.let { (identifier, tmdbId) -> resolved[identifier] = tmdbId }
            }
        }
        return resolved
    }

    /**
     * Filters the merged Up Next list against locally dismissed titles (see
     * [removeFromContinueWatching]). A dismissal stays in effect until there
     * is watch activity for the title NEWER than the dismissal time - a
     * fresh local resume row or a new Simkl pause/session - at which point
     * the marker is cleared and the card is allowed back onto the rail.
     *
     * A card is matched under EVERY strong id it carries
     * ([upNextDismissalKeys]), not under the one key it happens to have: a
     * next-up card is rebuilt from the kept completed-episode rows, which can
     * carry the other id flavor than the card the dismissal was recorded
     * from, and that mismatch is what let a removed show come back.
     */
    private suspend fun applyContinueWatchingDismissals(
        items: List<UpNextItem>,
        /**
         * True for an Upcoming-only list: a card that by construction points at
         * an UNAIRED episode.
         *
         * The just-completed drop is a Continue Watching rule - "never offer a
         * locally-watched episode" - and it cannot be true of an episode that
         * has not aired. Applied to Upcoming it was not merely redundant: the
         * caught-up card is the only route to Upcoming for a show whose last
         * aired episode is finished (finishing it removes the local resume row),
         * so dropping it took the show off both rails at once. Reported
         * 2026-11-12: MobLand, Tulsa King, Eternally Yours and The Unbelievable
         * with Dan Aykroyd, each with a next episode airing the following day,
         * all gone from Upcoming on build 253 - the 48 caught-up candidates
         * became 23 cards here.
         *
         * The other gates stay: Kids Mode and title ownership are safety rules
         * about what may appear, not about what was watched, and the rail's own
         * dismissals are the viewer's explicit instruction.
         */
        upcoming: Boolean = false,
        completedRowsSnapshot: Result<List<CompletedSeriesRow>>? = null
    ): List<UpNextItem> {

        // Kids Mode gate runs before dismissal filtering: the Simkl feed
        // merged into this list is account-wide, so a kids profile must not
        // inherit adult titles from a shared Simkl account (local history is
        // already profile-scoped; Simkl is not).
        val kidsSafe = kidsFilterUpNext(items)
        // F5 remainder (field 2026-12-13): EVERY local gate that drops a card
        // writes the `cw.skip` line the locally-finished filter already writes.
        // Only one site had it, so a paste could not tell a kids gate from a
        // dismissal from a stale resume row - the same four-causes-one-silence
        // problem the line was added for.
        noteCwSuppressed(kidsSafe, items, "kids-mode")

        // Profile gate, the same account-wide-feed problem one step further:
        // a title THIS device has watched under one profile must not come back
        // on another profile through the tracker feed (see
        // [applyTrackerTitleOwnership]).
        val profileSafe = applyTrackerTitleOwnership(kidsSafe)

        // Explicit hold/drop suppression (spec 2026-12-16, §3): a title the
        // viewer held or dropped in KBStream leaves Continue Watching AND
        // Upcoming locally, regardless of which other leg still says watching.
        // It writes nothing to other trackers; revive/mark-watched clears it.
        val statusSuppressedCards = mutableListOf<Pair<UpNextItem, String>>()
        val statusSafe = profileSafe.filter { item ->
            val reason = upNextExplicitStatusReason(item, explicitStatusSuppression)
            if (reason != null) {
                statusSuppressedCards += item to reason
                false
            } else {
                true
            }
        }
        statusSuppressedCards.forEach { (item, reason) ->
            val cardEpisode = item.season?.let { season ->
                item.episode?.let { episode -> "S${season}E${episode}" }
            } ?: "unknown"
            CwLoadTrace.noteSkip(
                "show=${upNextGroupingKeys(item).firstOrNull() ?: "unknown"} " +
                    "card=$cardEpisode reason=$reason"
            )
        }

        if (
            dismissedContinueWatching.isEmpty() ||
            statusSafe.isEmpty()
        ) {
            // Both halves of this early return still run the drop (Upcoming
            // passes its flag straight through - see [upcoming]).
            val kept = if (upcoming) {
                statusSafe
            } else {
                dropJustCompletedTrackerCards(statusSafe, completedRowsSnapshot)
            }
            noteCwSuppressed(kept, statusSafe, "just-completed")
            return kept
        }

        var changed =
            false

        val filtered =
            statusSafe.filter { item ->

                // Every id flavor the card carries is checked, and a re-armed
                // card clears all of them (see
                // [continueWatchingDismissalOutcome]).
                when (
                    continueWatchingDismissalOutcome(
                        dismissalKeys = upNextDismissalKeys(item),
                        dismissals = dismissedContinueWatching,
                        recencyTimestamp = item.recencyTimestamp
                    )
                ) {

                    ContinueWatchingDismissalOutcome.HIDDEN ->
                        false

                    ContinueWatchingDismissalOutcome.REARMED -> {

                        changed = true

                        true
                    }

                    ContinueWatchingDismissalOutcome.NONE ->
                        true
                }
            }

        // Every card the dismissal gate just dropped, named (F5 remainder).
                    noteCwSuppressed(filtered, statusSafe, "dismissed")

        if (changed) {

            persistDismissedContinueWatching()
        }

        // Last: a title this profile just finished comes off the rail however
        // the feed still describes it. Upcoming lists skip it - they are cards
        // for episodes that have not aired (see [upcoming]).
        val kept = if (upcoming) {
            filtered
        } else {
            dropJustCompletedTrackerCards(filtered, completedRowsSnapshot)
        }
        noteCwSuppressed(kept, filtered, "just-completed")
        return kept
    }

    /**
     * One `cw.skip` line per card a LOCAL gate dropped, given the list before
     * and after that gate.
     *
     * F5's remainder (field 2026-12-13): the locally-finished filter was the
     * only suppression site that wrote the line, so a show missing from the rail
     * could still be a kids-mode drop, a dismissal, a just-completed drop or a
     * superseded resume row with nothing in the paste to say which. Ids and
     * episode numbers only - the line carries no title text, like every other
     * trace.
     *
     * Every dropped card is named (F3, spec 2026-12-15). The ring in
     * [CwLoadTrace.noteSkip] already dedupes repeats and keeps its own bound, so
     * a cap here only hid the one card the viewer was asking about.
     */
    private fun noteCwSuppressed(
        kept: List<UpNextItem>,
        before: List<UpNextItem>,
        reason: String
    ) {
        if (kept.size >= before.size) return
        val keptIds = kept.mapTo(HashSet(kept.size)) { it.id }
        before.asSequence()
            .filterNot { it.id in keptIds }
            .forEach { item ->
                val cardEpisode = item.season?.let { season ->
                    item.episode?.let { episode -> "S${season}E${episode}" }
                } ?: "unknown"
                CwLoadTrace.noteSkip(
                    "show=${upNextGroupingKeys(item).firstOrNull() ?: "unknown"} " +
                        "card=$cardEpisode reason=$reason"
                )
            }
    }

    /**
     * F3 (spec 2026-12-15): every card an ADVANCE or FEED publish removes is
     * named in the trace, with its show id, old card episode and why it left.
     *
     * The paste that prompted this had `cwload advance changed=+1 -2` and no
     * line saying which two cards went. A replacement of the same card id at a
     * new episode logs `-replaced`; a card that vanished logs `-removed`.
     * [CwLoadTrace.noteSkip] dedupes and bounds the ring, and the shape matches
     * the existing `cw.skip:` lines (`show=... card=... reason=...`).
     */
    private fun noteCwPublishRemovals(
        before: List<UpNextItem>,
        after: List<UpNextItem>,
        source: String
    ) {
        if (before.isEmpty()) return
        if (source != "advance" && !source.startsWith("feed")) return

        val keptKeys = HashSet<String>(after.size)
        for (item in after) {
            keptKeys.add("${item.id}|${item.season}|${item.episode}")
        }
        val keptIds = after.mapTo(HashSet(after.size)) { it.id }
        val prefix =
            when (source) {
                "advance" -> "advance-publish"
                else -> source.replace(':', '-').lowercase() + "-publish"
            }
        for (item in before) {
            val key = "${item.id}|${item.season}|${item.episode}"
            if (key in keptKeys) continue
            val cardEpisode =
                item.season?.let { season ->
                    item.episode?.let { episode -> "S${season}E${episode}" }
                } ?: "unknown"
            val change = if (item.id in keptIds) "replaced" else "removed"
            CwLoadTrace.noteSkip(
                "show=${upNextGroupingKeys(item).firstOrNull() ?: "unknown"} " +
                    "card=$cardEpisode reason=$prefix-$change"
            )
        }
    }

    /**
     * Records what this profile's own cards prove about title ownership.
     *
     * Reported: "there's a kids show in my continue watching on profile 1
     * that's supposed to be in profile 3". Profile 1 had no history for it -
     * local history is per profile - but the card came from Simkl, whose
     * library was one per ACCOUNT, so a show watched on any profile came back
     * on every one of them. The device knows the missing half: a local card
     * only exists for a title the ACTIVE profile watched, so every local card
     * in this list is recorded as that profile's.
     *
     * NO DROP HALF (spec 2026-12-01). This used to also DROP a tracker card
     * whose title a sibling owned, which assumed the tracker libraries are
     * shared. They are not any more: Simkl and Trakt tokens, MDBList's key and
     * BingeCat's mapping all resolve per ACTIVE profile, and the fetch that
     * outlived a profile switch - the leak that actually bit - was fixed by
     * owner-stamping the CW snapshot, not by an ownership filter. A tracker
     * card here can only come from this profile's own accounts (or from an
     * account signed in on both profiles, which is the intended model), so
     * dropping it only hid this profile's own Continue Watching.
     *
     * The RECORD half stays on purpose: [TitleProfileOwnership] is still the
     * evidence the TorBox cloud-to-Library sync reads, and starving it would
     * silently un-gate that write (a shared household account, a different
     * product call - spec §11).
     */
    private fun applyTrackerTitleOwnership(
        items: List<UpNextItem>
    ): List<UpNextItem> {

        if (items.isEmpty()) return items

        val activeProfileId =
            com.kennyb1201.kbstream.data.sync.ProfileManager
                .activeProfile.value?.id
                ?.takeIf { it.isNotBlank() }

        // Every local card claims its title for the active profile, on every
        // pass: this is the only place that knows both the profile and the
        // titles its history holds. The claim ADDS this profile to the title's
        // owner set (multi-owner, spec C10/D4) - it no longer takes the title
        // over from a sibling, so a show two profiles watch stays on both
        // rails.
        items
            .filterNot { item -> isTrackerSourcedCard(item) }
            .forEach { item ->
                com.kennyb1201.kbstream.data.history.TitleProfileOwnership
                    .record(
                        context = getApplication(),
                        type = item.parentType ?: item.showTitle,
                        title = item.title,
                        profileId = activeProfileId
                    )
            }

        return items
    }

    /**
     * Last successfully loaded set of caught-up Upcoming cards. Served when
     * the next load fails, so a flaky Simkl call cannot blink the cards off
     * the rail.
     */
    private var lastCaughtUpUpcomingItems:
        List<UpNextItem> =
        emptyList()

    /** When [lastCaughtUpUpcomingItems] was built, for [CAUGHT_UP_UPCOMING_TTL_MS]. */
    private var caughtUpUpcomingLoadedAt =
        0L

    /**
     * The LOCAL half of the caught-up cards: shows this profile - or the
     * MDBList account - has watched every aired episode of
     * ([loadLocalCaughtUpUpcomingItems]). Held separately from the Simkl list
     * above because the two answer different sources and fail independently: a
     * Simkl outage must not take the locally-provable cards with it, and the
     * cards built here are never handed to the Simkl path's "last good answer"
     * fallback. Same profile stamp and TTL for the same reasons.
     */
    private var lastLocalCaughtUpUpcomingItems:
        List<UpNextItem> =
        emptyList()

    /** When [lastLocalCaughtUpUpcomingItems] was built. */
    private var localCaughtUpUpcomingLoadedAt =
        0L

    /** Profile [lastLocalCaughtUpUpcomingItems] belongs to. */
    private var localCaughtUpUpcomingProfileId:
        String? =
        null

    /**
     * Profile [lastCaughtUpUpcomingItems] belongs to. Simkl auth is
     * per-profile while the feed is account-wide, so the cached list must
     * never outlive a switch: without the stamp, a switch inside the TTL
     * painted the profile the user just left's cards onto the incoming one
     * (including a kids profile on a shared account).
     */
    private var caughtUpUpcomingProfileId:
        String? =
        null

    /**
     * [lastCaughtUpUpcomingItems] only when it is THIS profile's, empty
     * otherwise.
     *
     * The stamp makes the cache a hit only for the profile that built it, but
     * the failure fallbacks below used to hand the list back unconditionally -
     * so one flaky Simkl call right after a switch painted the previous
     * profile's cards onto the incoming one, which is how an adult show showed
     * up on a kids profile's Upcoming rail. Every read of the cache goes
     * through here now; an unknown profile id is never a match.
     */
    private fun caughtUpUpcomingCache(
        profileId: String
    ): List<UpNextItem> =
        if (
            profileId.isNotBlank() &&
            profileId == caughtUpUpcomingProfileId
        ) {
            lastCaughtUpUpcomingItems
        } else {
            emptyList()
        }

    /**
     * The Upcoming rail's caught-up cards: the next UNAIRED episode of every
     * show this profile is caught up on - a season premiere when a new season
     * is what is coming, and a mid-season episode when the show is still
     * airing and the user is simply waiting on the next one.
     *
     * Caught-up shows are deliberately kept off Continue Watching (there is
     * nothing to resume) and because the Upcoming rail is derived from that
     * rail they used to be absent from it too - a returning show's next
     * episode surfaced nowhere. These cards close that gap, so "everything
     * upcoming of what I'm watching" actually reaches the rail; the rule is
     * any next unaired episode, and buildUpcomingSchedule keeps just the
     * future air dates (the NEW SEASON chip is still driven by a genuine
     * S01E01, so a mid-season entry reads as a plain dated card).
     *
     * The returned cards are Upcoming-only - they are handed straight to the
     * schedule builder below and never published to [upNext], which is what
     * keeps a caught-up show off the Continue Watching rail.
     *
     * Kids Mode and the rail's dismissals apply to these cards exactly as
     * they do to the Continue Watching ones (one shared gate).
     *
     * F3: this leg's verdict is ADVISORY for the rail. It is built from a cached
     * library blob whose counts can lag Simkl's own writes (and whose freshness
     * input, this device's write stamp, says nothing about a finish made
     * elsewhere), so a show it filters out must not disappear from the rail when
     * another source proves the same show caught up - which is exactly what the
     * union at the call site guarantees. The blob's refresh guard keeps running
     * for the shows this leg is the only evidence for (a Simkl-only show), where
     * a stale tally is the only thing there is to go on.
     */
    private suspend fun loadCaughtUpUpcomingItems(): List<UpNextItem> {

        if (
            !simklRepository.isConfigured() ||
            !simklRepository.hasToken()
        ) {
            lastCaughtUpUpcomingItems = emptyList()
            return emptyList()
        }

        val profileId =
            com.kennyb1201.kbstream.data.sync.ProfileManager
                .activeProfile.value?.id
                ?: ""

        if (
            profileId.isNotBlank() &&
            profileId == caughtUpUpcomingProfileId &&
            System.currentTimeMillis() -
            caughtUpUpcomingLoadedAt <
            CAUGHT_UP_UPCOMING_TTL_MS
        ) {
            return caughtUpUpcomingCache(
                profileId
            )
        }

        val candidates =
            runCatchingCancellable {
                simklRepository.getCaughtUpUnreleasedShows()
            }.getOrElse { e ->
                val failedLine =
                    "caught-up candidates failed: ${e.message}"

                Log.w(
                    "UPCOMING_DIAG",
                    failedLine,
                    e
                )
                UpcomingDiagTrace.note(failedLine)
                // The last good answer stands for a flaky call - but
                // only this profile's. See [caughtUpUpcomingCache].
                return caughtUpUpcomingCache(
                    profileId
                )
            }

        if (
            UPCOMING_DIAGNOSTICS
        ) {
            val capped =
                candidates.take(
                    MAX_CAUGHT_UP_UPCOMING_ITEMS
                )

            val candidatesLine =
                "caught-up candidates=${candidates.size} " +
                    capped.joinToString {
                        "'${it.title}'"
                    }

            Log.d("UPCOMING_DIAG", candidatesLine)
            UpcomingDiagTrace.note(candidatesLine)
        }

        // Reuse the Continue Watching builder: it is what resolves the TMDB
        // detail (artwork, next episode to air) for a Simkl item, so these
        // cards get the same look and the same cached lookups.
        val built =
            coroutineScope {
                candidates
                    .take(MAX_CAUGHT_UP_UPCOMING_ITEMS)
                    .map { candidate ->
                        async {
                            runCatchingCancellable {
                                buildSimklUpNextItem(candidate)
                            }.getOrNull()
                        }
                    }
                    .awaitAll()
                    .filterNotNull()
            }

        // The decisive step for a show the user expects to see: Simkl says an
        // episode is still to air, but only TMDB knows WHEN - and an entry it
        // has no dated next episode for is dropped by
        // buildUpcomingSchedule, not here.
        if (
            UPCOMING_DIAGNOSTICS
        ) {
            val startOfToday =
                LocalDate.now(ZoneId.systemDefault())
                    .atStartOfDay(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()

            val airing =
                built.filter { item ->

                    val air =
                        item.nextEpisodeAir
                        ?: return@filter false

                    (
                        parseTmdbAirDate(
                            air.airDate
                        ) ?: 0L
                        ) >= startOfToday
                }

            val enrichedLine =
                "caught-up enriched=${built.size} " +
                    "future-dated=${airing.size} " +
                    "no-dated-tmdb-episode=" + built.filterNot {
                        airing.contains(
                            it
                        )
                    }.joinToString {
                        "'${it.title}'"
                    }

            Log.d("UPCOMING_DIAG", enrichedLine)
            UpcomingDiagTrace.note(enrichedLine)
        }

        val upcomingCards =
            applyContinueWatchingDismissals(
                // F2: the card names the episode it advertises. A tracker
                // caught-up card's pair is whatever the tracker last resolved -
                // often the episode just finished, or nothing - while its air
                // info is the episode coming. The schedule already reads the
                // air, so this changes no visible episode; it is what lets the
                // completed-target rule and the diagnostics read the card.
                built.map { item -> upcomingCardWithNextEpisodePair(item) },
                upcoming = true
            )

        if (
            UPCOMING_DIAGNOSTICS
        ) {
            val cardsLine =
                "caught-up cards=${upcomingCards.size} " +
                    "(after kids mode + dismissals)"

            Log.d("UPCOMING_DIAG", cardsLine)
            UpcomingDiagTrace.note(cardsLine)
        }

        lastCaughtUpUpcomingItems = upcomingCards
        caughtUpUpcomingProfileId = profileId
        caughtUpUpcomingLoadedAt =
            System.currentTimeMillis()

        return upcomingCards
    }

    /**
     * The Upcoming rail's caught-up cards for the sources that do NOT need
     * Simkl: this profile's own watch history, and MDBList's account-wide
     * record of what has been watched.
     *
     * The rail lets a show advertise its next unaired episode only when the
     * viewer is caught up on it (see [isCaughtUpForUpcoming]), and a caught-up
     * show is on no other rail: it has nothing to resume, so Continue Watching
     * drops it. The Simkl half above was the only thing that could put its next
     * episode back, so a viewer with local history alone - or with MDBList as
     * their tracker - had an empty Upcoming rail. These cards close that, using
     * the app's own caught-up rule ([LocalSeriesProgress.isCaughtUp], the rule
     * behind the eye marker and the detail page's caught-up state) over the
     * episodes each source records watched, so both halves agree about who is
     * caught up.
     *
     * The returned cards are Upcoming-only, exactly like the Simkl half's: they
     * are handed straight to the schedule builder and never published to
     * [upNext], which is what keeps a caught-up show off Continue Watching.
     *
     * Kids Mode and the rail's dismissals apply here too (one shared gate). No
     * sibling-ownership filter applies (spec 2026-12-01): MDBList's key is
     * profile-scoped, so a card built here can only come from the account
     * signed in on this profile.
     */
    private suspend fun loadLocalCaughtUpUpcomingItems(): List<UpNextItem> {

        val profileId =
            com.kennyb1201.kbstream.data.sync.ProfileManager
                .activeProfile.value?.id
                ?: ""

        if (
            profileId.isNotBlank() &&
            profileId == localCaughtUpUpcomingProfileId &&
            System.currentTimeMillis() -
            localCaughtUpUpcomingLoadedAt <
            CAUGHT_UP_UPCOMING_TTL_MS
        ) {
            return localCaughtUpUpcomingCache(
                profileId
            )
        }

        val candidates =
            loadLocalCaughtUpCandidates()

        if (
            UPCOMING_DIAGNOSTICS
        ) {
            // F2c: the SOURCE rides with each candidate. The rail is a union,
            // so "no card" and "no source knew the show" are different reports
            // and this line is what tells them apart in COPY DIAGNOSTICS.
            //
            // Since spec 2026-11-29 (G2) the evidence is a union too, so a
            // candidate's own source is no longer the whole answer: Trakt pairs
            // folded into a local winner are exactly what made a show caught up.
            // Contributors beyond the winner ride in brackets, e.g.
            // `'tt…'@local[+trakt]`; a single-source candidate reads as before.
            val localCandidatesLine =
                "caught-up candidates (local+mdb+trakt+bingecat)=" +
                    candidates.size + " " +
                    candidates.joinToString { candidate ->
                        val also =
                            candidate.evidenceSources
                                .filterNot { source -> source == candidate.source }
                                .joinToString("+")
                        if (also.isEmpty()) {
                            "'${candidate.parentId}'@${candidate.source}"
                        } else {
                            "'${candidate.parentId}'@${candidate.source}[+$also]"
                        }
                    }

            Log.d("UPCOMING_DIAG", localCandidatesLine)
            UpcomingDiagTrace.note(localCandidatesLine)
        }

        val semaphore =
            Semaphore(CAUGHT_UP_UPCOMING_CONCURRENCY)

        val built =
            coroutineScope {
                candidates
                    .map { candidate ->
                        async {
                            semaphore.withPermit {
                                // F2 (2026-12-11): the local Upcoming leg is the
                                // 15.5 s leg of the 6880 paste, and it ran flat
                                // out beside a Home walk and the hero resolves.
                                // One stand-aside per candidate, inside the
                                // permit, so all workers wait instead of one
                                // queueing behind another's wait.
                                awaitHeroIdle()
                                yieldToWalk()
                                runCatchingCancellable {
                                    buildCaughtUpUpcomingCard(candidate)
                                }.getOrNull()
                            }
                        }
                    }
                    .toList()
                    .awaitAll()
                    .filterNotNull()
            }

        // ONE row per show: MDBList knows both id forms of a show, so the same
        // one can reach here twice. The schedule builder collapses the rows it
        // is given, but doing it first keeps the dismissal and profile gates
        // from being spent on a duplicate.
        //
        // Matched on ANY shared id form, not on an identical key set: a local
        // candidate carries {tt..., tmdbId} while an MDBList one may carry only
        // {tmdb:...}, and those two sets survived `distinctBy` as two rows - the
        // 12:36 paste on 0.9.404 lists 'Eternally Yours' twice. See
        // [collapseBySharedKey].
        val cards =
            applyContinueWatchingDismissals(
                items = collapseBySharedKey(built) { card ->
                    upNextShowParentKeys(
                        card.parentId,
                        card.parentType,
                        card.tmdbId
                    )
                },
                upcoming = true
            )

        if (
            UPCOMING_DIAGNOSTICS
        ) {
            val localCardsLine =
                "caught-up cards (local+mdb)=" +
                    cards.size + " " +
                    cards.joinToString {
                        "'${it.title}'"
                    }

            Log.d("UPCOMING_DIAG", localCardsLine)
            UpcomingDiagTrace.note(localCardsLine)
        }

        lastLocalCaughtUpUpcomingItems = cards
        localCaughtUpUpcomingProfileId = profileId
        localCaughtUpUpcomingLoadedAt =
            System.currentTimeMillis()

        return cards
    }

    /**
     * [lastLocalCaughtUpUpcomingItems] only when it is THIS profile's, empty
     * otherwise - the local half's twin of [caughtUpUpcomingCache], and
     * separate because the two are built from different sources and are only
     * coincidentally replaced together.
     */
    private fun localCaughtUpUpcomingCache(
        profileId: String
    ): List<UpNextItem> =
        if (
            profileId.isNotBlank() &&
            profileId == localCaughtUpUpcomingProfileId
        ) {
            lastLocalCaughtUpUpcomingItems
        } else {
            emptyList()
        }

    /**
     * Candidate shows from this profile's history and from MDBList's watched
     * snapshot (the selection rules are pure and unit tested: see
     * [localCaughtUpCandidates] and [mdbListCaughtUpCandidates]).
     *
     * Both halves fail soft - no rows, no snapshot, no key set, no budget left
     * - and the rail simply has fewer cards rather than an error.
     */
    private suspend fun loadLocalCaughtUpCandidates():
        List<CaughtUpShowCandidate> {

        val rows =
            try {
                historyDao.getCompletedSeriesRows()
            } catch (e: Exception) {
                Log.w(
                    "HOME_UPNEXT",
                    "local caught-up rows failed: ${e.message}",
                    e
                )
                emptyList()
            }

        val local =
            localCaughtUpCandidates(
                rows = rows,
                max = MAX_LOCAL_CAUGHT_UP_UPCOMING_ITEMS
            )

        // The snapshot is the same account-wide blob the watched badges read,
        // so this is usually already warm in memory (see WatchedStatusRepository
        // .refreshMdbListSetsIfNeeded).
        val mdbList =
            if (
                MdbListClient.isConfigured(getApplication())
            ) {
                runCatchingCancellable {
                    MdbListClient.getWatchedSnapshot(getApplication())
                }.getOrNull()
                    ?.let { snapshot ->
                        // The local leg is computed above, so a show it already
                        // proved costs the cap no slot - the slot goes to a
                        // show only the tracker knows.
                        val known = upNextIdentities(local)
                        // ...and since spec 2026-11-29 (G2) it does not cost the
                        // show its EVIDENCE either: the covered shows come back
                        // beside the admitted ones, and the merge unions their
                        // pairs into the local winner.
                        mdbListCaughtUpCandidates(
                            startedShowKeys = snapshot.startedShowKeys,
                            episodeKeys = snapshot.episodeKeys,
                            max = MAX_MDBLIST_CAUGHT_UP_UPCOMING_ITEMS,
                            // The snapshot's own pairing, so a show's two id
                            // forms cost this cap one slot (spec 2026-11-29).
                            aliases = snapshot.showIdAliases,
                            known = known
                        ) +
                            mdbListKnownShowEvidence(
                                startedShowKeys = snapshot.startedShowKeys,
                                episodeKeys = snapshot.episodeKeys,
                                aliases = snapshot.showIdAliases,
                                known = known
                            )
                    }
                    .orEmpty()
            } else {
                emptyList()
            }

        // Trakt: the same account-wide record the watched union already reads,
        // from its cache - so a show tracked ONLY on Trakt can now earn a rail
        // card. Guarded and failing soft exactly like the MDBList half above:
        // no token, no snapshot, a thrown read - the rail simply has fewer
        // cards, never an empty one.
        val trakt =
            if (
                traktRepository.isConfigured() &&
                traktRepository.hasToken()
            ) {
                runCatchingCancellable {
                    traktRepository.watchedSnapshot()
                }.getOrNull()
                    ?.let { snapshot ->
                        // Local + MDBList are computed above, so a show they
                        // already proved costs this cap no slot - the slot goes
                        // to a show only Trakt knows.
                        val known = upNextIdentities(local + mdbList)
                        traktCaughtUpCandidates(
                            snapshot = snapshot,
                            max = MAX_TRAKT_CAUGHT_UP_UPCOMING_ITEMS,
                            known = known
                        ) +
                            // Its evidence half (spec 2026-11-29, G2): the shows
                            // an earlier leg proved still contribute Trakt's
                            // episode pairs, without spending the cap.
                            traktKnownShowEvidence(
                                snapshot = snapshot,
                                known = known
                            )
                    }
                    .orEmpty()
            } else {
                emptyList()
            }

        // BingeCat: the fourth source (F2a), and the one a viewer with no Simkl
        // keeps the rail from (R2). Read from the watched feed the tracker
        // already exposes (`watchedHistorySnapshot`), gated on its own read
        // scope and failing soft like the other two: no token, no `history:read`,
        // a failed page - an empty half.
        val bingecat =
            runCatchingCancellable {
                bingecatRepository
                    .watchedHistorySnapshot()
            }.getOrNull()
                ?.let { snapshot ->
                    val known = upNextIdentities(local + mdbList + trakt)
                    bingeCatCaughtUpCandidates(
                        snapshot = snapshot,
                        max = MAX_BINGECAT_CAUGHT_UP_UPCOMING_ITEMS,
                        known = known
                    ) +
                        // Its evidence half (spec 2026-11-29, G2): a covered
                        // show's pairs ride the same snapshot, so the union can
                        // see the finale only BingeCat recorded.
                        bingeCatKnownShowEvidence(
                            snapshot = snapshot,
                            known = known
                        )
                }
                .orEmpty()

        // F2b/F3a: the union, one entry per show. No source is required and no
        // source can veto another - see mergeCaughtUpCandidates. Since spec
        // 2026-11-29 (G2) the union is over EVIDENCE as well as identity: each
        // tracker list carries its evidence half beside its admitted cards (the
        // shows an earlier leg already proved), and the merge folds those pairs
        // into that leg's winner instead of dropping them with the duplicate.
        // Anime: the read-only AniList/Kitsu legs (spec 2026-11-13, F2). A
        // COMPLETED anime on either service is a caught-up show - there is
        // nothing left to resume and its next episode is what the viewer is
        // waiting for - so it joins the same union. Since spec 2026-11-29 it
        // also brings each leg's IN-PROGRESS entries, flagged so the builder
        // skips the caught-up gate: a current show's next UNAIRED episode is
        // what Upcoming is for, even with a backlog. Dormant with no username,
        // and failing soft like every other half.
        // Every earlier leg is computed by now, so their shows are skipped
        // before an anime entry can spend a slot - and the three anime reads
        // accumulate across themselves inside (see
        // loadAnimeCaughtUpCandidates).
        val anime =
            runCatchingCancellable {
                loadAnimeCaughtUpCandidates(
                    known = upNextIdentities(local + mdbList + trakt + bingecat)
                )
            }.getOrElse { error ->
                Log.w("HOME_UPNEXT", "anime caught-up candidates failed: ${error.message}", error)
                emptyList()
            }

        return mergeCaughtUpCandidates(
            local = local,
            trackers = mdbList + trakt + bingecat + anime
        )
    }

    /**
     * The Upcoming card for one caught-up candidate, or null when the show
     * turns out not to be caught up or cannot be resolved.
     *
     * "TMDB names no next episode" is NOT a refusal: the card is built with a
     * null season, episode and air date - the same null-air card the tracker leg
     * builds - and the schedule builder, where every leg converges, lets the
     * second source date it or drops it with a line (see
     * [buildUpcomingSchedule]'s fallback).
     *
     * The detail is the same cached lookup the Continue Watching cards make,
     * and "caught up" is the app's own rule over the episodes the candidate's
     * source recorded watched. Whether the episode TMDB calls next is really
     * next is settled HERE, before anything is built (see
     * [nextAirStillUpcoming]): a cached detail whose next_episode_to_air went
     * stale must not become a card. The schedule builder still owns the rail's
     * second-source air-date correction; this is the builder refusing to emit
     * a "next" episode that is already watched or has already gone by. An
     * episode airing TODAY is kept - that is the card the viewer wants - so
     * only a past date refuses.
     */
    private suspend fun buildCaughtUpUpcomingCard(
        candidate: CaughtUpShowCandidate
    ): UpNextItem? {

        val detail =
            seriesDetailFor(candidate.parentId)
                ?: return null

        // TMDB's next_episode_to_air goes stale: the cached detail can still
        // name an episode that has since aired (and that this viewer has since
        // watched). Refusing the card on that evidence hid every mid-season
        // next episode from the rail, because the field rolls every week while
        // the detail it comes from is cached for up to 30 days. So the stale
        // field is no longer the end of the card: when it is unusable the next
        // unaired episode is re-derived from the season episode list, which is
        // the fresher fetch Detail already shows (see
        // [upcomingAirForCaughtUp] and [deriveNextUpcomingAir]).
        // F1: null here means TMDB names no next episode - `next_episode_to_air`
        // is null (or stale) and the season walk found nothing unaired. That is
        // exactly Universal Basic Guys: caught up, an episode coming, and TMDB
        // simply has not listed it yet. Refusing here dropped the show BEFORE
        // the rail's second source could ever see it, so the card is built with
        // no pair and no date instead - the shape the Simkl leg already builds
        // (see [buildSimklUpNextItem], whose resolved pair stays the item's
        // nulls) - and the builder decides. Nothing is invented: season, episode
        // and air date stay null until a source supplies them, so no "S1 E1"
        // phantom can appear from this path.
        val air =
            upcomingAirForCaughtUp(detail, candidate)

        // Re-checked rather than trusted, but only when TMDB named an episode:
        // the happy path answered with TMDB's field, and the derived answer
        // passes by construction, so a stale or past-dated air still refuses the
        // card exactly as before. A null air has nothing to check - its
        // protection is downstream ([AirDateCorrection.nextAiring] returns only
        // dates at or after today, and the builder's start-of-today gate runs
        // after it). An air date of TODAY is deliberately kept, matching the
        // schedule builder.
        if (
            air != null &&
            !nextAirStillUpcoming(
                seasonNumber = air.seasonNumber,
                episodeNumber = air.episodeNumber,
                airDate = air.airDate,
                watchedEpisodes = candidate.watchedEpisodes
            )
        ) {
            return null
        }

        // Caught up means the LAST AIRED episode is in the evidence this
        // candidate's source holds - not that every episode up to it is. The
        // stricter full-run rule is the badge's and the detail page's (see
        // LocalSeriesProgress.isCaughtUp, which keeps those callers); here it
        // rejected shows whose early rows had long been pruned or never existed,
        // hiding MobLand and Tulsa King from the rail with the decisive evidence
        // - the finished last aired episode - sitting in the rows.
        //
        // F3: the verdict belongs to the SOURCE that carries the evidence.
        // Nothing outside this candidate can veto it - not another tracker's
        // cached tally, not this device's write stamps - which is what makes the
        // rail the union of every source instead of the intersection of their
        // opinions.
        // The anime in-progress exception (spec 2026-11-29, F2): a flagged
        // candidate is CURRENT on AniList/Kitsu, so it has a backlog by
        // definition and can never pass the caught-up rule - yet its next
        // unaired episode is exactly what Upcoming is for. ONLY this gate is
        // skipped: the air check above still refuses an aired or watched
        // episode, a null air still builds the undated card, and the schedule
        // builder's future-date gate still drops a finished show. Every other
        // source, and COMPLETED anime, keeps the gate unchanged.
        val caughtUp =
            candidate.inProgress ||
                LocalSeriesProgress.isCaughtUpOnLastAired(
                    completedEpisodes =
                        candidate.watchedEpisodes,

                    lastAiredSeason =
                        detail.lastEpisodeToAir?.seasonNumber,

                    lastAiredEpisode =
                        detail.lastEpisodeToAir?.episodeNumber
                )

        if (!caughtUp) return null

        // The same chain the rail's other cards use (spec 2026-11-16): the
        // candidate's own name, then the TMDB detail's name, then its title.
        val title =
            upNextCardNameOrNull(
                sourceName = candidate.title,
                detailName = detail.name,
                detailTitle = detail.title,
                sourceHasArtwork = !candidate.poster.isNullOrBlank()
            )
                ?: return null

        val poster =
            candidate.poster
                ?: detail.posterPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { TmdbRepository.POSTER_BASE + it }

        val backdrop =
            candidate.backdrop
                ?: detail.backdropPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "https://image.tmdb.org/t/p/w780$it" }

        return UpNextItem(
            // An MDBList card is built as a TRACKER card on purpose: it comes
            // from an account-wide library, so the gates that keep one
            // profile's titles off another profile's rails have to apply to
            // it. The local card is this profile's own and is never dropped
            // that way.
            id =
                if (candidate.fromTracker) {
                    "mdblist:caughtup:${candidate.parentId}"
                } else {
                    "caughtup:${candidate.parentId}"
                },

            title = title,
            poster = poster,
            badge = UpNextBadge.NEXT_UP,
            // Gated like the title: a blank or id-like detail name must not blank
            // the show line beside a good card title (spec 2026-11-16).
            showTitle = upNextDisplayTitleOrNull(detail.name, true) ?: title,
            parentId = candidate.parentId,
            parentType = "series",
            // Null on a TMDB-dateless show, and deliberately so: the pair
            // arrives from the builder's second source, or the card is dropped
            // with the builder's drop line naming it.
            season = air?.seasonNumber,
            episode = air?.episodeNumber,
            backdrop = backdrop,
            clearLogo = candidate.clearLogo,
            nextEpisodeAir = air,
            tmdbId = detail.id
        )
    }

    /**
     * The next episode a caught-up card should advertise: TMDB's own field when
     * it is still usable, else one re-derived from the season episode list.
     *
     * "Usable" is exactly [nextAirStillUpcoming]'s answer - not already watched
     * and not past-dated - because that is the rule the card is built on. A
     * healthy card therefore takes NO extra fetch and its path is identical to
     * before this function existed; only a stale or null field pays for the
     * derivation, and only for the candidates that reach this builder (the
     * capped caught-up set).
     *
     * The starting season is the stale field's own season when there is one
     * (the show is where TMDB last thought it was), else the last AIRED season,
     * which is where a null field leaves the show. Two seasons are tried at
     * most: a season finale exhausted today is a premiere in the next season
     * (the common season-boundary case), and a show with nothing dated in two
     * seasons has nothing this rail can advertise.
     *
     * Returns null when no next episode can be NAMED: no resolvable IMDb id for
     * the season fetch, or nothing future found. Null no longer means "no card" -
     * the caller builds a null-air card and the schedule builder picks the second
     * source's date for it, or drops it with its own line. A finished show still
     * gets no card, and now says so where the date is decided.
     */
    private suspend fun upcomingAirForCaughtUp(
        detail: TmdbDetail,
        candidate: CaughtUpShowCandidate
    ): TmdbEpisodeAirInfo? {

        val detailAir = detail.nextEpisodeToAir

        if (
            detailAir != null &&
            nextAirStillUpcoming(
                seasonNumber = detailAir.seasonNumber,
                episodeNumber = detailAir.episodeNumber,
                airDate = detailAir.airDate,
                watchedEpisodes = candidate.watchedEpisodes
            )
        ) {
            return detailAir
        }

        val startSeason =
            detailAir?.seasonNumber
                ?: detail.lastEpisodeToAir?.seasonNumber
                ?: return null

        // The season fetch is addressed by IMDb id (see getSeasonEpisodes):
        // take it from the card when it is already an IMDb id, else from the
        // cached resolution the rest of the player uses.
        val imdbId =
            candidate.parentId
                .takeIf { it.startsWith("tt", ignoreCase = true) }
                ?: tmdbRepository.resolveImdbId(detail.id, "series")
                ?: return null

        return deriveNextUpcomingAir(
            detail = detail,
            startSeason = startSeason,
            imdbId = imdbId,
            watchedEpisodes = candidate.watchedEpisodes
        )
    }

    /**
     * Repairs the caught-up Continue Watching cards' air dates before they
     * reach the Upcoming build.
     *
     * The cards are the rail's leg (a), and their `nextEpisodeAir` is the cached
     * series detail's `next_episode_to_air` copied verbatim - a field cached 12h
     * in memory and 30 days on disk that rolls mid-season - while the
     * season/episode pair ON the same card is resolved by walking the fresh
     * season list. On a week where the two disagree the card names the right
     * episode and carries a stale-or-null date, and [buildUpcomingSchedule]
     * drops it for having no date at all: five caught-up shows with the correct
     * next episode sat on Continue Watching and never appeared in Upcoming,
     * without a single log line (the symptom this repairs).
     *
     * The card's own pair is the seed, never the field being repaired, and the
     * derivation is [nextAirForResolvedTarget]'s - the function the Simkl leg
     * already calls: a captured date that names the seed and is still upcoming
     * is returned as-is and costs no fetch, so the healthy majority of cards
     * pay one comparison each.
     *
     * Nothing is fabricated. A movie has no next episode, a card with no target
     * has nothing to seed from, an unresolvable detail or IMDb id has no season
     * list to read, and a season list with nothing dated answers nothing - in
     * each case the item is returned as it came in, so the builder's existing
     * gates drop it exactly as before (now with F3's line explaining it).
     *
     * Called only from the Upcoming build, never from the three card builders:
     * no Continue Watching surface reads this field, so deriving at the builders
     * would pay the season walk on the hot rail for no reader.
     */
    private suspend fun repairCaughtUpAirDates(
        items: List<UpNextItem>
    ): List<UpNextItem> {
        // Verdict reuse (spec 2026-12-08, F6): a show dated once is not dated
        // again on the next build while its inputs are the same. The paste that
        // this exists for paid `repair=3190ms (n=8, seasonFetches=15)` on a Home
        // build whose cards it had already repaired.
        val repairKey = UpcomingRepairKey.of(items)
        upcomingRepairCache?.takeIf { entry -> entry.key == repairKey }?.let { entry ->
            CwLoadTrace.note(
                cwBuildId,
                android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs,
                "upcoming repair cached n=${entry.cards.size}"
            )
            return entry.cards
        }
        // A fresh pass: every show's repair budget starts over.
        repairFetchesThisBuild.clear()
        val repaired = repairItems(items)
        upcomingRepairCache = UpcomingRepairCacheEntry(repairKey, repaired)
        return repaired
    }

    /** One repair pass; see [repairCaughtUpAirDates] for the cache in front of it. */
    private suspend fun repairItems(
        items: List<UpNextItem>
    ): List<UpNextItem> =
        items.map { item ->
            // Fail OPEN per card: this list feeds the whole rail, so one
            // show's unreadable detail must not cost the others their entries.
            // [safeSuspend] rethrows cancellation, so a superseding emission
            // still cancels this build as intended.
            val stats = upcomingRepairStats
            val derivedBefore = stats?.repairDerived ?: 0
            // The viewer's frames outrank a repaired air date (2026-12-10, F3).
            // This pass reads a season list per caught-up show and its answer is
            // one rail that is already published: a date landing a second later
            // is invisible, a step's frame is not. Before the card's own timing
            // starts, so a stand-aside is never charged to that show. The hero
            // holds the same lane (F1, 2026-12-11): it is the one thing on
            // screen while this runs.
            awaitHeroIdle()
            yieldToWalk()
            val cardStartedAtMs = SystemClock.elapsedRealtime()
            val repaired = safeSuspend { repairCaughtUpAirDate(item) } ?: item
            // F0: `fast` is every card that ended without going to a season
            // list - taken as-is, unrepairable, or failed open - so `n` always
            // splits into `fast` + `derived` and the paste's numbers add up.
            if (stats != null && stats.repairDerived == derivedBefore) stats.noteFast()
            // And the slowest card keeps its name: a `maxShow` that dominates
            // is one show's fetch, not the shape.
            stats?.noteCard(
                item.title,
                SystemClock.elapsedRealtime() - cardStartedAtMs
            )
            repaired
        }

    /** One card of [repairCaughtUpAirDates]; unchanged whenever it cannot help. */
    private suspend fun repairCaughtUpAirDate(item: UpNextItem): UpNextItem {
        // "series" spelled the way this card's own source spells it - history
        // rows say "series" or "tv", Simkl says "shows" - and never a film,
        // which has no next episode to date.
        if (!NewEpisodeRules.isSeriesType(item.parentType)) return item

        // No resolved target, no seed: the derivation would be reading the
        // field it distrusts, and this leg does not do that.
        val season = item.season ?: return item
        val episode = item.episode ?: return item

        val parentId = item.parentId?.takeIf { it.isNotBlank() } ?: return item
        val detail = seriesDetailFor(parentId) ?: return item

        // The season fetch is addressed by IMDb id (see getSeasonEpisodes):
        // take it from the card when it already is one, else from the cached
        // resolution the rest of the player uses. No id, no date - the same
        // rule as the Stick fix.
        val imdbId =
            parentId
                .takeIf { it.startsWith("tt", ignoreCase = true) }
                ?: tmdbRepository.resolveImdbId(detail.id, "series")
                ?: return item

        return item.copy(
            nextEpisodeAir = nextAirForResolvedTarget(
                detail = detail,
                imdbId = imdbId,
                resolvedSeason = season,
                resolvedEpisode = episode,
                captured = item.nextEpisodeAir
            )
        )
    }

    /**
     * The tracker leg's next-air info: the resolved target's own episode when
     * the detail's field is past, else the season list's answer for it.
     *
     * The difference from [upcomingAirForCaughtUp] is what the card already
     * knows: Simkl tells us WHICH episode is next ([resolvedSeason],
     * [resolvedEpisode]) while the detail's `next_episode_to_air` may be a week
     * old. The two are compared, and only when they agree AND the episode still
     * passes [nextAirStillUpcoming] is the field taken as-is - otherwise the
     * season list is asked for the first episode at or after the target that is
     * not already past. The watched set is empty here on purpose: this leg's
     * "next" is the tracker's own target, not a function of local history.
     *
     * When the derivation finds nothing the detail's field is captured exactly
     * as before, so the schedule builder's existing gates (and its TVmaze
     * backstop) decide - this leg never invents an episode.
     */
    private suspend fun nextAirForResolvedTarget(
        detail: TmdbDetail,
        imdbId: String?,
        resolvedSeason: Int?,
        resolvedEpisode: Int?,
        captured: TmdbEpisodeAirInfo?
    ): TmdbEpisodeAirInfo? {

        // No resolved target, no seed: this leg would then be deriving from
        // the stale field it distrusts, which is not what the rail asks for.
        val targetSeason = resolvedSeason ?: return captured
        val targetEpisode = resolvedEpisode ?: return captured

        if (
            captured != null &&
            captured.seasonNumber == targetSeason &&
            captured.episodeNumber == targetEpisode &&
            nextAirStillUpcoming(
                seasonNumber = captured.seasonNumber,
                episodeNumber = captured.episodeNumber,
                airDate = captured.airDate,
                watchedEpisodes = emptySet()
            )
        ) {
            // The captured date was taken as-is: no fetch at all.
            return captured
        }

        val resolvedImdbId =
            imdbId
                ?.takeIf { it.startsWith("tt", ignoreCase = true) }
                ?: tmdbRepository.resolveImdbId(detail.id, "series")
                ?: return captured

        // Per-show budget (spec 2026-12-08, F6): one show may spend this many
        // season lookups per build and no more. The paste's `maxShow=2452ms` was
        // a single show's walk taking most of the pass; the rest of its seasons
        // are deferred to the next build, and the card publishes with the date
        // it has rather than holding the rail for it.
        // Keyed on the SHOW's own tmdb id: this leg receives the resolved
        // detail, not the card, so the detail is the identity it has. Two cards
        // of one show share the budget, which is what "per show" means here.
        val showKey = "show:${detail.id}"
        val spent = repairFetchesThisBuild[showKey] ?: 0
        if (spent >= UPCOMING_REPAIR_PER_SHOW_BUDGET) return captured
        repairFetchesThisBuild[showKey] = spent + 1

        // The card went to the season list, whether or not a date came back
        // (F0): this is the branch that pays the fetches.
        upcomingRepairStats?.noteDerived()
        return deriveNextUpcomingAir(
            detail = detail,
            startSeason = targetSeason,
            imdbId = resolvedImdbId,
            watchedEpisodes = emptySet(),
            startEpisode = targetEpisode
        ) ?: captured
    }

    /**
     * Fetches at most two season episode lists ([startSeason], then the next
     * season only when the detail says it exists) and returns the first episode
     * [firstUnairedEpisode] accepts. Null when neither season has one.
     *
     * The fetch is gated by [tmdbLookupSemaphore] like every other TMDB lookup
     * on this path, so a cold derivation cannot burst the API, and it is served
     * from the season cache in the common case (Detail and the season browser
     * already warm it).
     */
    private suspend fun deriveNextUpcomingAir(
        detail: TmdbDetail,
        startSeason: Int,
        imdbId: String,
        watchedEpisodes: Set<Pair<Int, Int>>,
        startEpisode: Int? = null
    ): TmdbEpisodeAirInfo? {

        val nextSeason =
            (startSeason + 1)
                .takeIf { number -> detail.seasons.any { it.seasonNumber == number } }

        listOfNotNull(startSeason, nextSeason).forEach { season ->

            // One `getSeasonEpisodes` call, counted for leg (a) only (F0): the
            // same derivation is reached from the card builders, whose fetches
            // are not the repair's.
            upcomingRepairStats?.noteSeasonFetch()
            val episodes =
                try {
                    tmdbLookupSemaphore.withPermit {
                        tmdbRepository.getSeasonEpisodes(
                            tvId = detail.id,
                            season = season,
                            imdbId = imdbId,
                            // F3 (spec 2026-12-08): this leg names itself so the
                            // paste can attribute its share of the season volume.
                            leg = "home.upcoming"
                        )
                    }
                } catch (_: Exception) {
                    emptyList()
                }

            val picked =
                firstUnairedEpisode(
                    episodes = episodes,
                    watchedEpisodes = watchedEpisodes,
                    seasonNumber = season,
                    // The tracker leg walks from ITS target in the target
                    // season only; a later season starts at its first episode.
                    startEpisode = startEpisode?.takeIf { season == startSeason }
                )

            if (picked != null) {
                return TmdbEpisodeAirInfo(
                    seasonNumber = season,
                    episodeNumber = picked.episodeNumber,
                    airDate = picked.airDate,
                    name = picked.name
                )
            }
        }

        return null
    }

    /**
     * The TMDB series detail behind a parent id, in whichever id flavor the
     * card carries - the same cached lookup (and the same flavor handling) the
     * local next-up cards use.
     *
     * [forceRefresh] asks TMDB again instead of trusting the cached row. It is
     * threaded per FLAVOR on purpose (Slice B, F4): a `tt...` id is filed under
     * `"series:tt..."` and a TMDB id under `"series:tmdb:<n>"`, and neither
     * lookup reads the other's key - so a "re-fetch by resolved TMDB id" would
     * leave every addon-filed show reading exactly the stale row the bypass was
     * meant to escape. The fresh answer is written back under the key this same
     * flavor reads, which is what lets [buildLocalNextUpItem]'s own read (via
     * [seriesDetailLookup]) see it too.
     *
     * A failed re-fetch answers null exactly as a miss does, so the caller keeps
     * the cached verdict rather than inventing one from a failed ask.
     */
    private suspend fun seriesDetailFor(
        parentId: String,
        forceRefresh: Boolean = false
    ): TmdbDetail? =
        try {
            tmdbLookupSemaphore.withPermit {
                when {
                    parentId.startsWith("tmdb:", ignoreCase = true) ->
                        parentId
                            .substringAfter(":")
                            .toIntOrNull()
                            ?.let { id ->
                                tmdbRepository.getDetailByTmdbId(
                                    id,
                                    "series",
                                    forceRefresh
                                )
                            }

                    parentId.startsWith("tt", ignoreCase = true) ->
                        tmdbRepository.fetchEnrichedMetaCached(
                            parentId,
                            "series",
                            forceRefresh = forceRefresh
                        )

                    parentId.toIntOrNull() != null ->
                        tmdbRepository.getDetailByTmdbId(
                            parentId.toInt(),
                            "series",
                            forceRefresh
                        )

                    else -> null
                }
            }
        } catch (_: Exception) {
            null
        }

    /**
     * [seriesDetailFor] with the miss kind kept (see [TmdbDetailLookup]).
     *
     * The next-up builder has to DECIDE something about a row whose show does
     * not resolve - drop the card, or keep a card it cannot draw - so it cannot
     * work from a plain null: "this id names no show" and "we could not ask"
     * are the two answers that must not be confused (see [dropsZombieCard]).
     */
    private suspend fun seriesDetailLookup(
        parentId: String,
        forceRefresh: Boolean = false
    ): TmdbDetailLookup =
        try {
            tmdbLookupSemaphore.withPermit {
                tmdbRepository.lookupDetailForRawId(
                    parentId,
                    "series",
                    forceRefresh
                )
            }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            TmdbDetailLookup.Transient
        }

    /**
     * The local half of the rail, published in its two parts (spec 2026-11-28, F1).
     *
     * The resume slices and the advance (`nextup:`) cards land at very different
     * times: the slices publish row by row, the advance cards only after the
     * walk has visited every finished show. Publishing the combined list through
     * [ContinueWatchingArrivals.publishLocalCards] therefore replaced the rail's
     * carried advance cards with resume cards alone until the walk answered -
     * the 10-15s hole in which 14 cards vanished on every rebuild. The advance
     * cards go through their own slot instead, which is seeded from the rail and
     * replaced here.
     *
     * Slot FIRST: if the pass is interrupted between the two publishes, the newer
     * advance cards are already on screen rather than the stale carried ones.
     * Both publishes go through the same request-version gate in the sink, so a
     * superseded pass publishes neither.
     *
     * [advanceAnswered] is false when the walk could not answer - no answer is
     * not an empty answer, so the slot keeps what it was seeded with. The resume
     * slice is published either way.
     */
    private suspend fun publishLocalHalves(
        arrivals: ContinueWatchingArrivals,
        cards: List<UpNextItem>,
        advanceAnswered: Boolean
    ) {
        if (advanceAnswered) {
            arrivals.arriveLocalAdvance(
                cards.filter { card -> isLocalAdvanceCard(card) }
            )
        }
        arrivals.publishLocalCards(
            cards.filterNot { card -> isLocalAdvanceCard(card) }
        )
    }

    /**
     * Local "next up" cards for shows that have watched episodes but nothing
     * in progress.
     *
     * Continue Watching is built from the unfinished resume rows alone, so
     * marking a show's episodes watched - or finishing its last in-progress
     * episode - removes the rows the rail is made of and the show disappeared,
     * even with most of it still unwatched. These cards restore it, exactly as
     * the Simkl NEXT_UP cards do for tracked shows: one card per show, pointing
     * at its next unwatched aired episode.
     *
     * A show with no unwatched AIRED episode left (finished, or merely waiting
     * on the next season) resolves to no target and is left off, so caught-up
     * shows stay off Continue Watching as before.
     *
     * NULL means the walk could not answer (the completed-rows read failed), and
     * an empty list means it answered with nothing. The difference matters to the
     * rail's carried advance slot (spec 2026-11-28, F1): no answer is not an
     * empty answer, so a failed walk must leave the previous `nextup:` cards on
     * screen while an empty one drops them. The two used to be one value, which
     * made a transient DAO failure indistinguishable from "every candidate caught
     * up" and would have emptied the slot on it.
     */
    private suspend fun loadLocalNextUpItems(
        existing: List<UpNextItem>,
        /**
         * Collects what this pass proves about the shows it leaves off, keyed by
         * each of the show's identity keys. The caller drops a tracker card for
         * one of them only when the card does not point PAST the furthest
         * episode the pass proved watched, so a finished title leaves Continue
         * Watching at once while a stale verdict cannot hide the new episode
         * (see trackerCardLocallyFinished).
         */
        caughtUpShows: MutableMap<String, LocallyFinishedShow>,
        /**
         * Diagnostic only (spec 2026-11-28, F5): how many shows the walk
         * queued - the regular candidates plus the returning ones. Reported
         * with the walk's duration so the paste can tell a slow walk from a
         * wide one. Defaulted, so a caller that only wants the answer is
         * unchanged.
         */
        onCandidates: (Int) -> Unit = {},
        /**
         * Diagnostic only (spec 2026-11-28, walk breakdown): what the walk
         * spent its time on, span by span, so the `cwload:` line can name the
         * segment that holds the tail instead of guessing at it. Emitted once,
         * on every exit including the two that answer nothing. Defaulted, so a
         * caller that only wants the answer is unchanged.
         */
        onWalk: (LocalNextUpWalk) -> Unit = {},
        /**
         * The monotonic clock the spans are measured on. The Home pass hands in
         * its `cwload:` clock so these figures share the line's base; the
         * default is for a caller that has no build to be relative to.
         */
        clockMs: () -> Long = { SystemClock.elapsedRealtime() },
        completedRowsSnapshot: Result<List<CompletedSeriesRow>>? = null
    ): List<UpNextItem>? {

        // S1 (spec 2026-11-28): the rows read. One query, and its row count is
        // the walk's input width - the number every later span is a cost over.
        val rowsStartedMs = clockMs()
        val completedRows =
            if (completedRowsSnapshot != null) {
                completedRowsSnapshot.getOrElse { error ->
                    Log.w(
                        "HOME_UPNEXT",
                        "local next-up rows failed: ${error.message}",
                        error
                    )
                    onWalk(LocalNextUpWalk(rowsMs = clockMs() - rowsStartedMs))
                    return null
                }
            } else {
                try {
                    historyDao.getCompletedSeriesRows()
                } catch (e: Exception) {
                    Log.w(
                        "HOME_UPNEXT",
                        "local next-up rows failed: ${e.message}",
                        e
                    )
                    onWalk(LocalNextUpWalk(rowsMs = clockMs() - rowsStartedMs))
                    return null
                }
            }
        val rowsMs = clockMs() - rowsStartedMs

        if (completedRows.isEmpty()) {
            onWalk(
                LocalNextUpWalk(
                    rows = completedRows.size,
                    rowsMs = rowsMs
                )
            )
            return emptyList()
        }

        // Shows already on the rail (an episode paused part-way) keep their
        // resume card; a next-up twin for them is wasted work.
        val representedIds =
            existing
                .mapNotNull { item -> upNextIdentifier(item.parentId) }
                .toSet()

        // The TMDB id of each raw flavor, so the candidate pass can tell that two
        // flavors are one show. Only the ID is read downstream (selection and the
        // furthest-completed key), which is what lets a persisted mapping answer
        // this stage without a network request (F3, 2026-12-11).
        val flavorTmdbIds =
            HashMap<String, Int?>()
        // S2 (spec 2026-11-28): one semaphore-gated lookup per distinct raw id,
        // over the WHOLE completed history - not over the 25-capped selection
        // below. Its width is `flavors`, the multiplier that turns a per-lookup
        // cost into the walk's total; it fans out since 2026-12-09 (F3).
        val flavorIds =
            completedRows
                .map { row -> row.parentId.trim().ifBlank { row.id.trim() } }
                .toSet()
        // F3 (2026-12-11): a raw id maps to the same show for months, so the
        // mapping is remembered per profile and the cold build asks only for the
        // ids this device has never resolved. The 6880 paste paid
        // `flavors=114 flavorMs=8143` on every launch for a map that had not
        // changed; the walk's own result cache could not help because it is
        // keyed on the watched set, which moves with every finished episode.
        val flavorProfileId =
            com.kennyb1201.kbstream.data.sync.ProfileManager
                .activeProfile.value?.id
                .orEmpty()
        val persistedFlavors = LocalNextUpFlavorMap.load(getApplication(), flavorProfileId)
        val knownFlavors = persistedFlavors.tmdbIds
        val knownUnresolved = persistedFlavors.unresolvedIds
        val unresolvedFlavorIds = ArrayList<String>(flavorIds.size)
        flavorIds.forEach { rawId ->
            val known = knownFlavors[rawId]
            if (known != null && known > 0) {
                flavorTmdbIds[rawId] = known
            } else if (rawId in knownUnresolved) {
                flavorTmdbIds[rawId] = null
            } else {
                unresolvedFlavorIds += rawId
            }
        }
        val flavorStartedMs = clockMs()
        // 2026-12-09 (round 6, F3): `flavorMs=17806` on the 11:34 paste is this
        // loop - 101 distinct ids, one detail lookup after another, all of it on
        // the walk's critical path. The build below already fans its candidates
        // out behind [tmdbLookupSemaphore]; the flavor pass now does the same.
        // The semaphore still bounds the requests (seriesDetailFor takes its own
        // permit), the answer is the same because the map is filled by id, and an
        // unchanged input now costs the slowest lookup instead of their sum.
        val resolvedUnresolvedIds = HashSet<String>()
        coroutineScope {
            unresolvedFlavorIds
                .map { rawId ->
                    async {
                        // F2 (2026-12-11): one item boundary per flavor, the same
                        // contract the build below keeps - the viewer moving, or
                        // a hero resolving, is worth a moment more than the next
                        // id's detail. Inside the coroutine, so the whole pass
                        // waits rather than one worker queueing behind another.
                        awaitHeroIdle()
                        yieldToWalk()
                        rawId to seriesDetailLookup(rawId)
                    }
                }
                .awaitAll()
                .forEach { (rawId, lookup) ->
                    val tmdbId = (lookup as? TmdbDetailLookup.Found)?.detail?.id
                    flavorTmdbIds[rawId] = tmdbId
                    // F14a (2026-12-16): only a definitive "names no title"
                    // verdict is remembered as a negative. A Transient failure
                    // is an outage or timeout, not a fact about the id, and is
                    // asked again next launch.
                    if (lookup.namesNoTitle) resolvedUnresolvedIds += rawId
                }
        }
        val flavorMs = clockMs() - flavorStartedMs
        // The verdicts this pass proved, written behind the walk (F3): a write
        // is never allowed to hold a card, and a failed write is a cache miss
        // next launch, not a bug. Positives and negative verdicts carry their
        // own stamps, and a skip-equal save still refreshes a stamp once it is
        // past half its lifetime, so the whole map never expires on one day.
        val resolvedFlavors =
            flavorTmdbIds.mapNotNull { (rawId, tmdbId) ->
                tmdbId?.takeIf { it > 0 }?.let { id -> rawId to id }
            }.toMap()
        val nowMs = System.currentTimeMillis()
        val mergedFlavors = FlavorMapRules.merge(knownFlavors, resolvedFlavors)
        val mergedUnresolved = FlavorMapRules.mergeUnresolved(
            knownUnresolved - mergedFlavors.keys,
            resolvedUnresolvedIds - mergedFlavors.keys
        )
        val positiveChanged = mergedFlavors != knownFlavors
        val negativeChanged = mergedUnresolved != knownUnresolved
        val positiveRefresh = positiveChanged ||
            (mergedFlavors.isNotEmpty() && FlavorMapRules.needsRefresh(
                persistedFlavors.savedAtMs,
                nowMs,
                FlavorMapRules.TTL_MS
            ))
        val negativeRefresh = negativeChanged ||
            (mergedUnresolved.isNotEmpty() && FlavorMapRules.needsRefresh(
                persistedFlavors.negativesSavedAtMs,
                nowMs,
                FlavorMapRules.NEGATIVE_TTL_MS
            ))
        if ((positiveRefresh || negativeRefresh) && flavorProfileId.isNotBlank()) {
            val toSave = FlavorMapRules.FlavorCache(
                tmdbIds = mergedFlavors,
                unresolvedIds = mergedUnresolved,
                savedAtMs =
                    if (positiveRefresh) nowMs else persistedFlavors.savedAtMs,
                negativesSavedAtMs =
                    if (negativeRefresh) nowMs else persistedFlavors.negativesSavedAtMs
            )
            viewModelScope.launch {
                LocalNextUpFlavorMap.save(getApplication(), flavorProfileId, toSave)
            }
        }

        // The furthest episode this device has completed, per show. The build
        // below may not print a target at or before it (see
        // [advanceTargetAlreadyCompleted]): the single-row ghost rule only knows
        // the newest completion, so a watched-state walk blind to an earlier
        // marked episode used to print it back as "Next up" for good.
        //
        // Keyed the way the candidates are grouped - the resolved TMDB id when
        // the show resolved, else its raw parent id - so every id flavor of one
        // show contributes to the same floor.
        val furthestCompletedByShow =
            HashMap<String, Pair<Int, Int>>()
        completedRows.forEach { row ->
            val season = namedEpisodeNumber(row.season) ?: return@forEach
            val episode = namedEpisodeNumber(row.episode) ?: return@forEach
            val rawId = row.parentId.trim().ifBlank { row.id.trim() }
            val key =
                flavorTmdbIds[rawId]
                    ?.takeIf { id -> id > 0 }
                    ?.let { id -> "tmdb:$id" }
                    ?: "raw:$rawId"
            val existing = furthestCompletedByShow[key]
            if (
                existing == null ||
                season > existing.first ||
                (season == existing.first && episode > existing.second)
            ) {
                furthestCompletedByShow[key] = season to episode
            }
        }

        // S3 (spec 2026-11-28): the selection. Pure, and now with no network
        // in it at all - S4's fresh re-asks moved into the build below (spec
        // 2026-11-29, F3), so the two spans cannot swallow each other any more.
        val selectStartedMs = clockMs()

        // Candidate selection is pure and unit tested (see
        // selectLocalNextUpCandidates): one card per show, newest completion
        // first, minus any show already on the rail. Two raw id flavors of one
        // show collapse onto the resolved TMDB id, and the candidate row is
        // the newest completion across them - that row is the listing
        // fallback's floor.
        //
        // NO CAP (spec 2026-11-29, F2): the rail used to take the 25 newest
        // completions, so a show finished a couple of days ago was crowded out
        // by whatever was completed since - Lethal Weapon S1E6, the field case
        // that commissioned the spec. `max` stays on the pure function (its
        // trimming rule is still tested) but never binds here.
        val candidates =
            selectLocalNextUpCandidates(
                completedRows = completedRows,
                representedIdentifiers = representedIds,
                max = Int.MAX_VALUE,
                tmdbIdFor = { parentId -> flavorTmdbIds[parentId] }
            )

        // No returning pass (spec 2026-11-29, F3): with the cap gone, a show
        // completed long ago with new aired episodes is already in the list
        // above, in recency order. What the pass also owned - the fresh re-ask
        // that protects a stale "finished" verdict - now runs in the build,
        // bounded the same way (see FinishedVerdictRefetches).
        val selectMs = clockMs() - selectStartedMs

        onCandidates(candidates.size)

        val semaphore =
            Semaphore(LOCAL_NEXT_UP_CONCURRENCY)

        // S5/S6 (spec 2026-11-28): one timing per candidate, collected from
        // the coroutines themselves - synchronized because the builds run
        // concurrently on whatever dispatcher the pass is on.
        val buildTimings =
            Collections.synchronizedList(mutableListOf<LocalNextUpBuild>())
        val buildStartedMs = clockMs()

        // S4 (spec 2026-11-28, moved into the build by spec 2026-11-29, F3):
        // one walk-wide budget for the stale-verdict re-asks, so a long history
        // cannot turn them into a second flavor loop.
        val freshRefetches =
            FinishedVerdictRefetches(RETURNING_FRESH_REFETCH_ATTEMPTS)

        val built =
            coroutineScope {
                candidates
                    .map { (parentId, row) ->
                        async {
                            semaphore.withPermit {
                                // The viewer moving is the one thing this pass
                                // yields to (2026-12-06): 2595 rows and ~35s of
                                // work landed in the middle of a Home walk in
                                // the 0.9.675 paste, and every frame of that walk
                                // queued behind it. Inside the permit and before
                                // the timing span, so the pass STANDS STILL (all
                                // five workers waiting, no TMDB traffic) rather
                                // than queueing behind one wait - and so a
                                // stand-aside is never charged to a candidate's
                                // build time.
                                awaitHeroIdle()
                                yieldToWalk()
                                runCatchingCancellable {
                                    val spans = LocalNextUpBuildSpans()
                                    val startedMs = clockMs()
                                    val item =
                                        buildLocalNextUpItem(
                                            parentId,
                                            row,
                                            caughtUpShows,
                                            clockMs = clockMs,
                                            spans = spans,
                                            freshRefetches = freshRefetches,
                                            furthestCompleted =
                                                furthestCompletedByShow[
                                                    flavorTmdbIds[parentId]
                                                        ?.takeIf { id -> id > 0 }
                                                        ?.let { id -> "tmdb:$id" }
                                                        ?: "raw:$parentId"
                                                ]
                                        )
                                    // Timed even when the build answers null: a
                                    // candidate that resolves to no card still
                                    // held a permit, so it is part of the wall.
                                    buildTimings += spans.toTiming(
                                        parentId = parentId,
                                        totalMs = clockMs() - startedMs
                                    )
                                    item
                                }.getOrNull()
                            }
                        }
                    }
                    .toList()
                    .awaitAll()
                    .filterNotNull()
            }

        onWalk(
            LocalNextUpWalk(
                rows = completedRows.size,
                flavors = flavorIds.size,
                flavorKnown = flavorIds.size - unresolvedFlavorIds.size,
                flavorAsked = unresolvedFlavorIds.size,
                rowsMs = rowsMs,
                flavorMs = flavorMs,
                selectMs = selectMs,
                returningFreshCount = freshRefetches.attemptsMade,
                returningFreshMs = freshRefetches.totalMsSpent,
                buildMs = clockMs() - buildStartedMs,
                slowestBuilds =
                    buildTimings.sortedByDescending { it.totalMs }.take(3)
            )
        )
        return built
    }

    /**
     * Diagnostic only (spec 2026-11-28, walk breakdown): what the local next-up
     * walk spent its time on, one figure per span of its anatomy.
     *
     * `rows` is the input width and `flavors` the S2 loop's width - the two are
     * not the same number, and `candidates` (the F5 field) is neither: it is the
     * OUTPUT count, which since spec 2026-11-29 is every show the history
     * resolves to (it used to read 25 plus up to 10 returning). Reading
     * `candidates` as the loop width is the trap the spec names.
     *
     * Every duration is on the caller's clock, so the spans and the walk's own
     * `walk=+...ms` add up; a sum well short of it is untimed work between the
     * spans, which is a finding of its own.
     */
    private data class LocalNextUpWalk(
        /** Completed series rows the walk was handed. */
        val rows: Int = 0,
        /** DISTINCT raw parent ids the S2 flavor stage was asked about. */
        val flavors: Int = 0,
        /**
         * Of [flavors], how many the persisted map answered without a lookup
         * (spec F3, 2026-12-11). `flavorAsked` is what the network paid.
         */
        val flavorKnown: Int = 0,
        /** Of [flavors], how many went to TMDB this build. */
        val flavorAsked: Int = 0,
        /** S1: the rows read. */
        val rowsMs: Long = 0,
        /** S2: the sequential flavor loop, over the whole history. */
        val flavorMs: Long = 0,
        /** S3: the selection. Pure - S4 no longer runs inside it. */
        val selectMs: Long = 0,
        /**
         * S4: how many candidates the BUILD re-asked TMDB about before
         * believing a "finished" verdict (spec 2026-11-29, F3 - these used to
         * be the returning gate's).
         */
        val returningFreshCount: Int = 0,
        /** S4: what those re-asks cost, summed (inside [buildMs]). */
        val returningFreshMs: Long = 0,
        /** S5: the whole build phase, all candidates. */
        val buildMs: Long = 0,
        /** S6: the three slowest candidates, by total build time. */
        val slowestBuilds: List<LocalNextUpBuild> = emptyList()
    )

    /**
     * Diagnostic only (spec 2026-11-28): one candidate's build, split into the
     * three steps the spec names. [totalMs] is the whole build (including the
     * zombie gate and the card's own assembly); the three spans cover the card
     * path, so a build that answered null before reaching the resolver reports
     * zeros for [resolveMs] and its cost shows up in [totalMs] alone.
     */
    private data class LocalNextUpBuild(
        val parentId: String,
        val totalMs: Long,
        val lookupMs: Long,
        val preloadMs: Long,
        val resolveMs: Long
    )

    /**
     * One walk's budget for the stale-verdict re-asks (spec 2026-11-29, F3).
     *
     * The returning gate applied it sequentially; the build runs its candidates
     * [LOCAL_NEXT_UP_CONCURRENCY] at a time, so the counter is synchronized -
     * two builds must not both think they hold the last attempt. An attempt is
     * counted BEFORE the ask, exactly as the gate counted it: a dead network
     * cannot spin the walk.
     */
    private class FinishedVerdictRefetches(private val limit: Int) {
        private val lock = Any()
        private var attempts = 0
        private var spentMs = 0L

        /** Reserves one attempt; false when the walk's budget is spent. */
        fun take(): Boolean =
            synchronized(lock) {
                if (attempts >= limit) {
                    false
                } else {
                    attempts += 1
                    true
                }
            }

        fun record(elapsedMs: Long) {
            synchronized(lock) { spentMs += elapsedMs }
        }

        val attemptsMade: Int
            get() = synchronized(lock) { attempts }

        val totalMsSpent: Long
            get() = synchronized(lock) { spentMs }
    }

    /**
     * Mutable span accumulator a candidate's build fills in as it walks.
     *
     * Every span ADDS (F3, 2026-12-13). The stale-verdict re-ask rebuilds the
     * card by calling [buildLocalNextUpItem] again with the same accumulator, and
     * the spans used to be ASSIGNED - so the retry's lookup and preload overwrote
     * the first attempt's, and a slow first attempt left no number behind. The
     * 122 s walk's `buildSlowest=tt0773264:85619ms` with a small breakdown is that
     * shape: the total covers both attempts, the spans covered only the last one.
     */
    private class LocalNextUpBuildSpans {
        var lookupMs: Long = 0
        var preloadMs: Long = 0

        /** When the resolver span opened; -1 while it is closed. */
        var resolveStartedMs: Long = -1
        var resolveMs: Long = 0

        /**
         * Closes the resolver span at [atMs], adding it to [resolveMs].
         *
         * Called before an early return as well as at the end: a candidate that
         * resolved to no card still spent the resolver's time, and before this
         * only the retry's span was ever measured.
         */
        fun closeResolve(atMs: Long) {
            val started = resolveStartedMs
            if (started < 0L) return
            resolveMs += (atMs - started).coerceAtLeast(0L)
            resolveStartedMs = -1L
        }

        fun toTiming(parentId: String, totalMs: Long): LocalNextUpBuild =
            LocalNextUpBuild(
                parentId = parentId,
                totalMs = totalMs,
                lookupMs = lookupMs,
                preloadMs = preloadMs,
                resolveMs = resolveMs
            )
    }

    /**
     * Diagnostic only (spec 2026-11-28): the slowest candidates as one field -
     * `parentId:totalMs(lookupMs/preloadMs/resolveMs)`, comma-separated, and
     * `none` when the pass returned no cards to build.
     */
    private fun localNextUpSlowestBuildsLine(
        builds: List<LocalNextUpBuild>
    ): String =
        if (builds.isEmpty()) {
            "none"
        } else {
            builds.joinToString(",") { build ->
                "${build.parentId}:${build.totalMs}ms(" +
                    "${build.lookupMs}/${build.preloadMs}/${build.resolveMs})"
            }
        }

    /**
     * RETIRED FROM THE WALK (spec 2026-11-29, F3). Nothing calls this any more.
     *
     * With the local selection no longer capped, the shows this pass picked are
     * already in that list, in recency order - so the walk dropped the call and
     * the separate appended set. What the pass also owned is NOT dropped: its S4
     * fresh re-ask protects a month-old "finished" verdict, and that now runs in
     * [buildLocalNextUpItem] via [finishedVerdictIsStale] for every candidate the
     * resolver calls finished, under the same ten-a-walk bound
     * ([RETURNING_FRESH_REFETCH_ATTEMPTS]).
     *
     * The function is kept because its rules are the re-ask's contract - the
     * one-attempt-per-group bound, "a miss is not a finished verdict", "a failed
     * re-fetch keeps the cached verdict", and the key-based id-flavor collapse in
     * [collapseReturningShowCandidates] - and [StaleDetailRefetchTest] pins them
     * here. Deleting it is a follow-up cleanup, not part of this spec.
     *
     * Shows from [completedRows] that are NOT in the normal candidate set but
     * have provably unwatched AIRED episodes (a new season dropped since the
     * show was finished). Uses only the cached series detail (the same
     * semaphore-guarded lookup the cards themselves use) - no per-season walks
     * here, so the pass stays cheap even over a long history. Re-qualifiers go
     * through the normal [buildLocalNextUpItem] path, so resolution, badges and
     * the caught-up recording behave exactly as for regular candidates.
     *
     * Invariants:
     * - [excludedParentIds] (the regular 25) and [representedIdentifiers] (shows
     *   already on the rail) are both skipped, so one show still gets one card.
     *   The exclusion is by RESOLVED key, not raw string: a regular `tt123`
     *   candidate also excludes its `tmdb:<n>` twin (see
     *   [collapseReturningShowCandidates]).
     * - Id flavors collapse first: two raw parent ids that resolve to the same
     *   TMDB series merge into one candidate, so a show filed under `tt...` and
     *   `tmdb:<n>` cannot twin into a second, degraded card here.
     * - A row with no season/episode, or a detail TMDB has no
     *   `last_episode_to_air` for, is skipped: re-qualification is only ever
     *   proved by aired episodes, never assumed.
     * - `number_of_seasons` is never consulted, so an ANNOUNCED season with no
     *   aired episode cannot re-qualify a show on its own.
     * - Newest newly-aired episode first, then capped at [max].
     * - A group whose CACHED detail says "finished" is asked again before that
     *   verdict is believed (Slice B, i-3): the detail can be a month old, and a
     *   show caught up when it was fetched reads as finished for the whole
     *   month. Bounded to one attempt per group and [max] attempts per pass, and
     *   only for groups that already had a cached `last_episode_to_air` - a miss
     *   is not a finished verdict. The fresh answer is written back under the
     *   group's own id flavor, so [buildLocalNextUpItem]'s later read of the
     *   same show sees it too (see [seriesDetailFor]).
     */
    private suspend fun selectReturningShowCandidates(
        completedRows: List<CompletedSeriesRow>,
        excludedParentIds: Set<String>,
        representedIdentifiers: Set<String>,
        max: Int,
        /**
         * Diagnostic only (spec 2026-11-28, walk breakdown): how long each S4
         * fresh re-ask took, reported as it completes. Defaulted, so the gate
         * behaves exactly as it did for a caller that does not measure.
         */
        onFreshRefetch: (Long) -> Unit = {},
        /** The caller's monotonic clock; see [loadLocalNextUpItems]. */
        clockMs: () -> Long = { SystemClock.elapsedRealtime() }
    ): List<Pair<String, CompletedSeriesRow>> {
        // Resolve the cached detail once per raw id flavor. The regular 25's
        // own parent ids are raw flavors too, so this fills the same cache
        // entries their re-keying needs below - the exclusion map costs no
        // extra lookup.
        val details = HashMap<String, TmdbDetail?>()
        for (parentId in completedRows.map { row ->
            row.parentId.trim().ifBlank { row.id.trim() }
        }.toSet()) {
            details[parentId] = seriesDetailFor(parentId)
        }

        // Collapse the raw id flavors (tt123 / tmdb:456) of one show into one
        // candidate, and drop any group the regular 25 already represents by
        // KEY rather than by raw string (see collapseReturningShowCandidates).
        val groups =
            collapseReturningShowCandidates(
                completedRows = completedRows,
                excludedParentIds = excludedParentIds,
                tmdbIdFor = { parentId -> details[parentId]?.id }
            )
        val checked =
            mutableListOf<Triple<String, CompletedSeriesRow, String?>>()

        // Slice B (i): the detail this gate reads can be up to 30 days old, so a
        // show that was caught up when it was fetched reads as finished for that
        // whole month - the returning show's new episode is invisible, and the
        // card never appears (no tracker involved). When the cached answer is
        // "finished", ask TMDB again for THAT show before believing it.
        //
        // Bounded on purpose: at most one attempt per collapsed group (not per
        // raw id flavor) and at most [max] attempts per evaluation, attempts
        // counted before the call so a dead network cannot spin the pass. Only
        // groups the gate already had a verdict for are eligible - a MISS is not
        // a finished verdict, today's skip stands, and re-fetching every
        // unresolvable id on every Home load would be unbounded work for no
        // signal. A failed re-fetch (null) keeps the cached verdict.
        var refetchAttempts = 0

        for (group in groups) {
            val id = upNextIdentifier(group.parentId)
            if (id != null && id in representedIdentifiers) continue
            // Furthest watched episode with a known position, over the UNION
            // of the merged flavors. Rows without a season/episode cannot
            // prove anything -> skip (honest-unknown).
            val furthest =
                group.rows.mapNotNull { row ->
                    val s = row.season
                    val e = row.episode
                    if (s != null && e != null) s to e else null
                }.maxWithOrNull(
                    compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second }
                ) ?: continue
            val latestRow =
                group.rows.maxByOrNull { row -> row.completedAt ?: row.updatedAt }
                    ?: continue
            // seriesDetailFor is the cached, semaphore-guarded lookup; a miss
            // or a null detail simply skips the show (same as today).
            val detail = details[group.parentId] ?: continue
            var lastAired = detail.lastEpisodeToAir ?: continue

            var qualifies =
                hasUnwatchedAiredEpisodes(
                    furthestSeason = furthest.first,
                    furthestEpisode = furthest.second,
                    lastAiredSeason = lastAired.seasonNumber,
                    lastAiredEpisode = lastAired.episodeNumber
                )

            if (!qualifies && refetchAttempts < max) {
                refetchAttempts += 1
                // Through the group's OWN flavor, so the write lands under the
                // key this show's builder reads (see seriesDetailFor).
                val freshStartedMs = clockMs()
                val refreshed = seriesDetailFor(group.parentId, forceRefresh = true)
                onFreshRefetch(clockMs() - freshStartedMs)
                if (refreshed != null) {
                    details[group.parentId] = refreshed
                    val freshLastAired = refreshed.lastEpisodeToAir
                    if (freshLastAired != null) {
                        lastAired = freshLastAired
                        qualifies =
                            hasUnwatchedAiredEpisodes(
                                furthestSeason = furthest.first,
                                furthestEpisode = furthest.second,
                                lastAiredSeason = freshLastAired.seasonNumber,
                                lastAiredEpisode = freshLastAired.episodeNumber
                            )
                    }
                }
            }

            if (qualifies) {
                checked += Triple(group.parentId, latestRow, lastAired.airDate)
            }
        }
        // Newest newly-aired episode first; returning cards sit after the
        // regular 25 so the existing order is untouched.
        return checked
            .sortedByDescending { (_, _, airDate) -> airDate ?: "" }
            .take(max)
            .map { (parentId, row, _) -> parentId to row }
    }

    /**
     * Records a show this pass proved caught up, with the furthest episode it can
     * POSITIVELY prove watched (Slice B, ii-1).
     *
     * That pair is what makes the tracker filter episode-aware: with it, a card
     * pointing at a LATER episode survives a verdict that predates the episode
     * (a stale detail's "finished" no longer kills the new card). Without it the
     * record is the old show-key-only verdict - every card for the show is
     * suppressed - which is today's behaviour for a show whose watched state
     * could not be read or placed. Unknown evidence is not a licence to re-admit
     * a card the old rule dropped.
     *
     * The pair comes only from evidence that answered: the merged local+tracker
     * episode sets, or [provedWatched] when the caller just proved it with
     * `latestAiredEpisodeWatched` - and then only if that pair is IN those sets.
     * A stale detail must never widen the suppression it just caused.
     */
    private suspend fun recordLocallyFinishedShow(
        caughtUpShows: MutableMap<String, LocallyFinishedShow>,
        parentId: String,
        tmdbId: Int,
        provedWatched: Pair<Int, Int>? = null
    ) {
        val (mergedWatchedKeys, trackerWatchedEpisodes) =
            watchedStateMutex.withLock {
                watchedEpisodeKeysByShow[parentId].orEmpty() to
                    trackerWatchedEpisodesByShow[parentId].orEmpty()
            }

        val furthest =
            furthestWatchedPair(
                mergedWatchedKeys = mergedWatchedKeys,
                trackerWatchedEpisodes = trackerWatchedEpisodes
            )
                ?: provedWatched?.takeIf { pair ->
                    isEpisodeInWatchedEvidence(
                        pair = pair,
                        mergedWatchedKeys = mergedWatchedKeys,
                        trackerWatchedEpisodes = trackerWatchedEpisodes
                    )
                }

        val entry =
            LocallyFinishedShow(
                keys = upNextShowParentKeys(parentId, "series", tmdbId),
                furthestWatched = furthest
            )

        entry.keys.forEach { key -> caughtUpShows[key] = entry }
    }

    /**
     * Asks TMDB again before a "finished" verdict read from cached detail is
     * believed (spec 2026-11-29, F3 - the returning pass's S4 rule, moved into
     * the build now that the local selection has no cap).
     *
     * The detail can be thirty days old, so a show that was caught up when it
     * was fetched reads as finished for that whole month - and the build drops a
     * finished candidate. The returning gate re-asked only for the shows outside
     * the 25-cap; with no cap there is no such class, so this runs for every
     * candidate the resolver calls finished.
     *
     * Bounded exactly as the gate was: at most one attempt per candidate (the
     * retry passes [reaskedAlready]), at most [RETURNING_FRESH_REFETCH_ATTEMPTS]
     * per walk through the shared [FinishedVerdictRefetches], and only for a
     * detail that HAD a verdict - no `last_episode_to_air` is a miss, not a
     * finish, and today's skip stands. The attempt is counted before the ask, and
     * a failed re-fetch keeps the cached verdict.
     *
     * @return true when TMDB's answer differs from the cached one, so the card
     *   should be built again: [seriesDetailFor] writes the fresh detail back
     *   under this show's own id flavor, which is the key the rebuild reads.
     */
    private suspend fun finishedVerdictIsStale(
        parentId: String,
        cachedDetail: TmdbDetail,
        reaskedAlready: Boolean,
        freshRefetches: FinishedVerdictRefetches?,
        clockMs: () -> Long
    ): Boolean {
        if (reaskedAlready) return false
        val cachedLastAired = cachedDetail.lastEpisodeToAir ?: return false
        if (freshRefetches == null || !freshRefetches.take()) return false

        val startedMs = clockMs()
        val fresh = seriesDetailFor(parentId, forceRefresh = true)
        freshRefetches.record(clockMs() - startedMs)

        val freshLastAired = fresh?.lastEpisodeToAir ?: return false
        return freshLastAired != cachedLastAired
    }

    /**
     * The next unwatched aired episode of one locally-watched show as an
     * [UpNextItem] with no progress (the resume path owns cards that have one).
     * Null when the show cannot be resolved or has nothing left to watch.
     */
    private suspend fun buildLocalNextUpItem(
        parentId: String,
        row: CompletedSeriesRow,
        caughtUpShows: MutableMap<String, LocallyFinishedShow>,
        /** The caller's monotonic clock; see [loadLocalNextUpItems]. */
        clockMs: () -> Long = { SystemClock.elapsedRealtime() },
        /**
         * Diagnostic only (spec 2026-11-28, walk breakdown): the build's three
         * spans, written in place. The caller owns the total and the reporting,
         * so every path out of here - including the ones that return null -
         * stays exactly as it was.
         */
        spans: LocalNextUpBuildSpans = LocalNextUpBuildSpans(),
        /**
         * The walk's stale-verdict re-ask budget (spec 2026-11-29, F3), shared
         * by every candidate of one walk. Null in a caller that does not carry
         * one, where the re-ask simply does not run.
         */
        freshRefetches: FinishedVerdictRefetches? = null,
        /** True when this card is a second attempt against a fresh detail. */
        reaskedAlready: Boolean = false,
        /**
         * The furthest episode this device has completed for the show (see
         * [advanceTargetAlreadyCompleted]). Null when the caller has no such
         * evidence, which keeps the single-row ghost rule exactly as it was.
         */
        furthestCompleted: Pair<Int, Int>? = null
    ): UpNextItem? {
        // The verdict, not just the detail: a completed row filed under an id
        // that names no title builds the same black tile the resume path drops,
        // so this family gets the same gate (F3 of the zombie spec - the first
        // pass only covered the resume cards, and a zombie completed row could
        // still become a "Next up" card).
        val lookupStartedMs = clockMs()
        val lookup = seriesDetailLookup(parentId)
        spans.lookupMs += clockMs() - lookupStartedMs
        val detail = (lookup as? TmdbDetailLookup.Found)?.detail

        val rowArt = row.hasArt
        val resolvedName =
            upNextDisplayTitleOrNull(detail?.name, rowArt)
                ?: upNextDisplayTitleOrNull(detail?.title, rowArt)

        val zombie =
            dropsZombieCard(
                lookup = lookup,
                hasArtwork = rowArt,
                resolvedName = resolvedName
            )

        if (UP_NEXT_DIAGNOSTICS) {
            Log.d(
                "HOME_UPNEXT",
                upNextZombieDiagLine(
                    source = "local-nextup",
                    parentId = parentId,
                    lookup = lookup,
                    hasArtwork = rowArt,
                    resolvedName = resolvedName,
                    dropped = zombie
                )
            )
        }

        if (zombie) return null

        // A show whose TMDB detail does not resolve still gets a card, from the
        // row alone (field 2026-12-07). This was the second silent drop: a
        // completed row whose show had no resolvable detail built nothing, and
        // that row also owns the show's only other card - the resume row was
        // deleted by the mark that wrote it - so marking an episode DELETED the
        // show from Continue Watching, with its episodes still unwatched and
        // nothing on Upcoming to show for it. The row names an episode and this
        // device wrote it, so the number after the furthest completion is a
        // card the viewer can act on even when nothing can be enriched.
        val showDetail =
            detail?.takeIf { it.id > 0 }

        val tmdbId =
            showDetail?.id

        if (showDetail == null || tmdbId == null) {
            val next =
                nextAdvancePair(
                    rowSeason = row.season,
                    rowEpisode = row.episode,
                    furthestCompleted = furthestCompleted
                ) ?: return null

            return localAdvanceItem(
                parentId = parentId,
                row = row,
                detail = detail,
                target =
                    ResolvedHomeSeriesTarget(
                        season = next.first,
                        episode = next.second
                    ),
                tmdbId = null
            )
        }

        // The resolver reads this show's watched state from the shared maps,
        // which only carry what has been preloaded for it.
        //
        // F5g, walk build phase (spec 2026-11-29): in-memory tracker state only.
        // A cold snapshot is no evidence, not a whole-account load (Simkl pages
        // its library, MDBList and Trakt their watched history) on the build's
        // clock - the row path (:9263) already reads this way. The preload's own
        // cold-cache guard does the rest: nothing is written, the show is marked
        // incomplete, and the resolver refuses to walk an empty map.
        val preloadStartedMs = clockMs()
        preloadWatchedEpisodeStateForShow(
            parentId = parentId,
            tmdbShowId = tmdbId,
            cacheOnlyTrackers = true
        )
        spans.preloadMs += clockMs() - preloadStartedMs

        val declaredSeasonDecls =
            detail?.seasons?.map { season ->
                CwSeasonDecl(season.seasonNumber, season.episodeCount)
            }
        val declaredSeasonsForShow =
            cwSeasonsToWalk(
                seasons = declaredSeasonDecls,
                nextEpisodeSeason = detail?.nextEpisodeToAir?.seasonNumber
            )

        spans.resolveStartedMs = clockMs()
        val resolved =
            resolveSeriesTargetFromSharedWatchedState(
                parentId = parentId,
                tmdbId = tmdbId,
                simklSeason = null,
                simklEpisode = null,
                // F5e, the walk's build phase (2026-12-03): the seasons this
                // show actually has, from the detail already in hand. This was
                // the ONE season walk that still received none, so every
                // candidate probed past the end of its own show - four 404s
                // per batch, never cached - and the 14:48 paste on 0.9.640
                // priced it: `tmdb ... season=4334`, `seasonSrc net:3811`,
                // `evicted=season:4001` in a five-minute process, on a box
                // whose Home walk then ran at a 33 ms median frame.
                //
                // The Continue Watching row has passed these since the F5e
                // fix; the local next-up build was written a day later and
                // inherited the null. Same shape, same helper, so the set of
                // seasons asked for cannot drift between the two paths.
                declaredSeasons = declaredSeasonsForShow,
                // The resolver preloads again inside itself; without this it
                // would load the very snapshot the preload above declined to
                // wait for, on this candidate's clock. NOT nearPositionOnly:
                // the build reads only season/episode/airDate/isResume, so the
                // resolve semantics stay the full call's.
                cacheOnlyTrackers = true
            )

        // Closed here as well as at the end: the re-ask below rebuilds the card
        // through this same function, and a span left open would be charged to
        // the retry instead of to the attempt that spent it.
        spans.closeResolve(clockMs())

        // F2 (spec 2026-12-15): local history is the positive half of the
        // caught-up proof. A tracker leg that was rate-blocked (Simkl
        // no-answer) or returned stale data must never make a local advance
        // card disappear while the aired frontier is still ahead of this
        // device's completed rows. False means HOLD, not drop.
        val localCaughtUp =
            localHistoryProvesCaughtUp(
                furthestCompleted = furthestCompleted,
                lastAiredSeason = showDetail.lastEpisodeToAir?.seasonNumber,
                lastAiredEpisode = showDetail.lastEpisodeToAir?.episodeNumber,
                declaredSeasons = declaredSeasonDecls
            )

        if (resolved == null) {
            if (!localCaughtUp) {
                // The resolver could not find the next episode because a leg or
                // season listing was cold/partial, not because the show ended.
                // Hold at the listing's next aired episode after the furthest
                // local completion instead of dropping the card.
                val floorPair =
                    advanceFloorPair(
                        rowSeason = row.season,
                        rowEpisode = row.episode,
                        furthestCompleted = furthestCompleted
                    ) ?: return null

                spans.resolveStartedMs = clockMs()
                val heldTarget =
                    when (
                        val walk =
                            resolveEpisodeAfterCompletedRow(
                                parentId = parentId,
                                tmdbId = tmdbId,
                                rowSeason = floorPair.first,
                                rowEpisode = floorPair.second
                            )
                    ) {
                        is AfterRowWalk.Aired -> walk.target
                        is AfterRowWalk.Unconfirmed ->
                            ResolvedHomeSeriesTarget(
                                season = walk.season,
                                episode = walk.episode
                            )
                        AfterRowWalk.NothingLeft -> return null
                    }
                spans.closeResolve(clockMs())

                return localAdvanceItem(
                    parentId = parentId,
                    row = row,
                    detail = showDetail,
                    target = heldTarget,
                    tmdbId = tmdbId
                )
            }

            // F3 (spec 2026-11-29): a "finished" verdict read from cached
            // detail can be a month stale. Ask once before believing it, and
            // rebuild the card against the fresh answer when it differs.
            if (finishedVerdictIsStale(parentId, showDetail, reaskedAlready, freshRefetches, clockMs)) {
                return buildLocalNextUpItem(
                    parentId = parentId,
                    row = row,
                    caughtUpShows = caughtUpShows,
                    clockMs = clockMs,
                    spans = spans,
                    freshRefetches = freshRefetches,
                    reaskedAlready = true,
                    furthestCompleted = furthestCompleted
                )
            }

            // The show resolved, but there is nothing left to watch: the
            // profile finished it locally. Record it so its tracker twin -
            // which the tracker keeps listing until its own feed catches up -
            // is dropped from the rail immediately (see
            // trackerCardLocallyFinished), together with the furthest episode
            // the merged state proves watched, so a card pointing PAST it
            // survives.
            recordLocallyFinishedShow(
                caughtUpShows = caughtUpShows,
                parentId = parentId,
                tmdbId = tmdbId
            )

            return null
        }

        // A resume target here means the show already has an in-progress row
        // (and therefore its own card); don't duplicate it.
        if (resolved.isResume) return null

        // The MERGED watched state can prove the show is caught up even when
        // the resolver cannot print that verdict as "nothing left": the
        // resolver's pair is the furthest episode it knows, and when the read
        // was incomplete (a tracker timed out, a twin did not resolve) it is
        // deliberately not treated as caught-up by the rules below. But
        // "the latest AIRED episode is watched" is POSITIVE evidence from a
        // source that answered, not absence of evidence - and there is no
        // later episode to print, so no card can be honest. This is the case
        // the field report was: a finished show kept offering its final
        // episode as "next up" because nothing had recorded it as finished.
        //
        // Recording it is what drops a tracker twin
        // (see trackerCardLocallyFinished), so the local pass and the tracker
        // feed agree about a show that is over.
        val (mergedWatchedKeys, trackerWatchedEpisodes) =
            watchedStateMutex.withLock {
                watchedEpisodeKeysByShow[parentId].orEmpty() to
                    trackerWatchedEpisodesByShow[parentId].orEmpty()
            }

        val latestAiredWatched =
            latestAiredEpisodeWatched(
                latestSeason = showDetail.lastEpisodeToAir?.seasonNumber,
                latestEpisode = showDetail.lastEpisodeToAir?.episodeNumber,
                mergedWatchedKeys = mergedWatchedKeys,
                trackerWatchedEpisodes = trackerWatchedEpisodes
            )

        if (latestAiredWatched && localCaughtUp) {
            // F3 (spec 2026-11-29): the same stale-verdict re-ask. A cached
            // detail whose last aired episode is the one the viewer watched
            // reads as finished until the next fetch - which is exactly the
            // month a new season can air in.
            if (finishedVerdictIsStale(parentId, showDetail, reaskedAlready, freshRefetches, clockMs)) {
                return buildLocalNextUpItem(
                    parentId = parentId,
                    row = row,
                    caughtUpShows = caughtUpShows,
                    clockMs = clockMs,
                    spans = spans,
                    freshRefetches = freshRefetches,
                    reaskedAlready = true,
                    furthestCompleted = furthestCompleted
                )
            }

            // The pair comes from the evidence that answered, never from the
            // detail alone: latestAiredEpisodeWatched proved THIS pair is in
            // the merged sets, and recordLocallyFinishedShow re-checks that
            // before relaxing anything (Slice B, ii-1).
            recordLocallyFinishedShow(
                caughtUpShows = caughtUpShows,
                parentId = parentId,
                tmdbId = tmdbId,
                provedWatched = showDetail.lastEpisodeToAir?.let { lastAired ->
                    val season = namedEpisodeNumber(lastAired.seasonNumber)
                    val episode = namedEpisodeNumber(lastAired.episodeNumber)
                    if (season != null && episode != null) season to episode else null
                }
            )

            return null
        }

        // The cold-entry ghost. An ADVANCE card's target is by construction a
        // DIFFERENT episode than the row it was built from, so a resolver
        // answer that cannot be one means the evidence under it was missing -
        // either the state was incomplete (it refused to walk and returned only
        // the pair it knows, which for this builder is the furthest episode
        // WATCHED) or the walk was blind to this row's id flavor (see
        // localHistoryParentIdsWithTwinState) and stepped onto the finished
        // episode itself.
        //
        // That answer is never printed, but it is not the end of the card
        // either. Hiding the show was the wrong half of the fix (field
        // 2026-10-30: marking an episode left the card unmoved, the rail much
        // shorter, and a show with one episode left gone for good): an
        // unreadable watched state is common - a tracker read that timed out, an
        // IMDb twin that did not resolve - and none of those facts say the
        // viewer is caught up. What they DO say is that the episode to print
        // cannot be derived from watchedness; it can still be derived from the
        // listing, which is the next AIRED episode after the completed row (see
        // resolveEpisodeAfterCompletedRow). That answer is different from the
        // row by construction, so the ghost stays fixed while the show keeps its
        // card. Only a show with nothing aired left is omitted, and it is not
        // recorded as caught up here: unknown evidence is not "finished".
        val evidenceIncomplete =
            watchedStateMutex.withLock { parentId in watchedStateIncompleteShows }

        // The single-row ghost rule above cannot see a target that sits BEHIND
        // a later completion: when the viewer marks several episodes watched,
        // the candidate row is the newest one, so a walk that answers with an
        // earlier episode differs from the row and was printed verbatim - the
        // "Next up" card that never advanced, across restarts. The completed
        // rows are this device's own writes, so the answer is checked against
        // them before it is printed (see [advanceTargetAlreadyCompleted]).
        val targetBehindCompleted =
            advanceTargetAlreadyCompleted(
                targetSeason = resolved.season,
                targetEpisode = resolved.episode,
                furthestCompleted = furthestCompleted
            )

        val target =
            if (
                resolved.season == null ||
                resolved.episode == null ||
                (latestAiredWatched && !localCaughtUp) ||
                shouldOmitLocalAdvanceCard(
                    targetSeason = resolved.season,
                    targetEpisode = resolved.episode,
                    rowSeason = row.season,
                    rowEpisode = row.episode,
                    evidenceIncomplete = evidenceIncomplete
                ) || targetBehindCompleted
            ) {
                val floorPair =
                    advanceFloorPair(
                        rowSeason = row.season,
                        rowEpisode = row.episode,
                        furthestCompleted = furthestCompleted
                    ) ?: return null

                // Floor on the FURTHEST point the evidence proves, not on the
                // candidate row: the row is the newest completed one under ONE
                // id flavor, while the furthest completion (and the resolver's
                // pair) can be later still.
                val floor =
                    fallbackEpisodeFloor(
                        rowSeason = floorPair.first,
                        rowEpisode = floorPair.second,
                        resolvedSeason = resolved.season,
                        resolvedEpisode = resolved.episode
                    )

                // A walk that cannot CONFIRM the next episode is not a walk
                // that proves the show is over (field 2026-12-07: marking a few
                // episodes left "all those shows missing from cw", with
                // episodes still unwatched and nothing on Upcoming). The answers
                // are read apart here: only NothingLeft - TMDB answering that
                // the season after the row does not exist - may drop the show.
                // An unreadable season or an episode whose air date is unknown
                // keeps the show on the number the cards prove, which is the
                // only position that is still strictly after everything the
                // device has completed (so it can never be the ghost row).
                // The listing fallback is network too, and its cost belongs in
                // this candidate's resolver span rather than in the walk's
                // untimed tail (see the S6 close at the end of this function).
                spans.resolveStartedMs = clockMs()
                when (
                    val walk =
                        resolveEpisodeAfterCompletedRow(
                            parentId = parentId,
                            tmdbId = tmdbId,
                            rowSeason = floor.first,
                            rowEpisode = floor.second
                        )
                ) {
                    is AfterRowWalk.Aired -> walk.target

                    is AfterRowWalk.Unconfirmed ->
                        ResolvedHomeSeriesTarget(
                            season = walk.season,
                            episode = walk.episode
                        )

                    AfterRowWalk.NothingLeft -> return null
                }
            } else {
                resolved
            }
        // S6's resolver span closes here: it covers the resolver read and the
        // listing fallback the ghost fix added, which is where the network tail
        // of a slow candidate lives.
        spans.closeResolve(clockMs())

        return localAdvanceItem(
            parentId = parentId,
            row = row,
            detail = showDetail,
            target = target,
            tmdbId = tmdbId
        )
    }

    /**
     * One local advance card, printed from the show's detail when there is one
     * and from the history row alone when there is not.
     *
     * The single print site for this family, so a row with no resolvable detail
     * cannot become a different kind of card than any other advance card: same
     * title order, same badge rule, same time fields. [detail] is what adds art,
     * the name fallback, the target's own metadata and the show's next aired
     * episode; without it the card still prints the episode number its row and
     * the completed rows prove (see the no-detail path in
     * [buildLocalNextUpItem]) and claims nothing else - no progress, no counts,
     * no air date, no stream id.
     *
     * @param detail the show's TMDB detail, or null when nothing resolved.
     * @param target the episode the card points at.
     * @param tmdbId the resolved TMDB id, or null when the card was built
     *   without one: an id is never invented, so the kid filter and the tracker
     *   twin matching simply have none to compare for this card.
     */
    private fun localAdvanceItem(
        parentId: String,
        row: CompletedSeriesRow,
        detail: TmdbDetail?,
        target: ResolvedHomeSeriesTarget,
        tmdbId: Int?
    ): UpNextItem? {

        val poster =
            row.poster?.takeIf { it.isNotBlank() }
                ?: detail?.posterPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { TmdbRepository.POSTER_BASE + it }
                ?: return null

        // The Detail screen's order, on the rail (spec 2026-11-16): the row's own
        // name, then the TMDB detail's name, then its title. The detail is
        // already in hand for the art and the episode target, so its name costs
        // no lookup - and a row carrying the placeholder literal
        // ([UNKNOWN_SHOW_NAME]) is a row with NO name, which is why the
        // placeholder does not get to win.
        val title =
            upNextCardNameOrNull(
                sourceName = row.name,
                detailName = detail?.name,
                detailTitle = detail?.title,
                sourceHasArtwork = !row.poster.isNullOrBlank()
            )
                ?: return null

        val backdrop =
            row.backdropUrl?.takeIf { it.isNotBlank() }
                ?: detail?.backdropPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "https://image.tmdb.org/t/p/w780$it" }

        // A recently aired episode is news - a premiere reads NEW SEASON (the
        // show is coming back, not one more episode), anything else NEW
        // EPISODE. This card has no progress to resume (a resume target returns
        // above), so the arrival decides it; the rule is shared with the
        // tracker builders so a viewer without Simkl sees the same chips.
        val nextUpBadge =
            upNextArrivalBadge(
                isResume = false,
                airDate = target.airDate,
                episode = target.episode
            )

        // An advance card's time fields describe the TARGET episode or are
        // absent: nothing is "left" of an episode nobody has started, and the
        // source row's numbers here were the "44m left" beside a NEXT UP card
        // (see upNextAdvanceTimes).
        val advanceTimes =
            upNextAdvanceTimes(target.runtimeMinutes)

        return UpNextItem(
            id = "nextup:$parentId",
            title = title,
            poster = poster,
            badge = nextUpBadge,
            showTitle = title,
            episodeTitle = target.episodeTitle,
            episodeDescription = target.episodeDescription,
            episodesWatched = target.episodesWatched,
            episodesTotal = target.episodesTotal,
            episodesRemaining = target.episodesRemaining,
            episodeThumbnail = target.episodeThumbnail,
            backdrop = backdrop,
            clearLogo = row.clearLogo,
            imdbRating = target.episodeRating,
            runtimeMinutes = advanceTimes.runtimeMinutes,
            remainingMinutes = advanceTimes.remainingMinutes,
            subtitle =
                "${
                    upNextBadgePrefix(
                        nextUpBadge
                    )
                } - ${
                    formatSeasonEpisode(
                        target.season,
                        target.episode
                    )
                }",
            parentId = parentId,
            parentType = "series",
            season = target.season,
            episode = target.episode,
            episodeStreamId = target.streamId,
            startPositionMs = advanceTimes.startPositionMs,
            recencyTimestamp = row.completedAt ?: row.updatedAt,
            isSeasonFinale = target.isSeasonFinale,
            isSeriesFinale = target.isSeriesFinale,
            nextEpisodeAir = detail?.nextEpisodeToAir,
            tmdbId = tmdbId
        )
    }

    /**
     * What one forward walk of a show's episode listing said about the episode
     * after a completed row.
     *
     * Three answers, because "no episode" was doing the work of two different
     * facts (2026-12-07). A listing that cannot be read, and an episode the
     * listing names but cannot date, say nothing about whether the viewer is
     * caught up - yet both answered `null`, and the caller reads `null` as "omit
     * this show", so a show with unwatched episodes left disappeared from
     * Continue Watching the moment an episode of it was marked watched. Only
     * [NothingLeft] - TMDB answering that the season after the row does not
     * exist - is a verdict about the show; the other non-answer keeps the card.
     */
    private sealed interface AfterRowWalk {

        /** The listing named an episode after the row, with a known past air date. */
        data class Aired(val target: ResolvedHomeSeriesTarget) : AfterRowWalk

        /**
         * The next position after the row, unconfirmed: the listing named it
         * but has no known past air date for it, or the listing could not be
         * read at all. It is still strictly after everything the watched state
         * proves, so it is what the card prints - without a stream id or a date
         * nothing can be claimed about the episode beyond its number.
         */
        data class Unconfirmed(val season: Int, val episode: Int) : AfterRowWalk

        /**
         * TMDB answered that the season after the row does not exist, after a
         * season of this walk had answered: nothing follows the row and the show
         * is caught up. The one answer that may omit the card.
         */
        data object NothingLeft : AfterRowWalk
    }

    /**
     * The next episode TMDB lists after one completed row, walked from that
     * row's own season forward - the honest "next up" when the show's watched
     * state could not be read completely.
     *
     * This is the fallback half of the cold-entry ghost fix. Returning the row's
     * own episode (what the resolver can still prove) is the ghost; returning
     * nothing hides a show the viewer is in the middle of. The listing answers
     * neither wrong: an episode after the one just finished is different from it
     * by construction, and it is only ever skipped when it has not aired yet.
     *
     * The walk ends at the first season TMDB does not have: those listings are
     * contiguous, so a definitive miss after a season answered is the end of the
     * show (the same rule the resolver's own forward walk uses). A failure to
     * ANSWER, or an undated next episode, is not that - see [AfterRowWalk].
     * Counts are deliberately absent - nothing under an unreadable watched state
     * can count episodes honestly.
     *
     * @param rowSeason the completed row's season.
     * @param rowEpisode the completed row's episode number within it.
     * @return the listing's answer; see [AfterRowWalk].
     */
    private suspend fun resolveEpisodeAfterCompletedRow(
        parentId: String,
        tmdbId: Int,
        rowSeason: Int,
        rowEpisode: Int
    ): AfterRowWalk {

        var season = rowSeason
        // From the row's own season the floor is its episode; every later
        // season starts from its first episode.
        var floorEpisode = rowEpisode

        val lastSeason = rowSeason + MAX_FORWARD_SEASON_LOOKAHEAD

        // Whether a season of this walk has answered at all. Only then does a
        // definitive "no such season" mean "the show ends here" (see the catch
        // below).
        var listingAnswered = false

        while (season <= lastSeason) {

            val episodes =
                try {
                    tmdbLookupSemaphore.withPermit {
                        tmdbRepository.getSeasonEpisodes(
                            tmdbId,
                            season,
                            parentId
                        )
                    }
                } catch (failure: Exception) {
                    // A definitive miss is TMDB answering that this season does
                    // not exist (see TmdbRepository.isDefinitiveMiss) - the one
                    // failure that is a verdict about the show. Past a season
                    // that already answered, it is the end of the show. Every
                    // other failure - IO, offline, timeout, 429, 5xx - is a
                    // failure to ask, and the show keeps its card at the next
                    // number the rows prove (field 2026-12-07: marked shows were
                    // vanishing from Continue Watching with episodes left).
                    if (tmdbRepository.isDefinitiveMiss(failure) && listingAnswered) {
                        return AfterRowWalk.NothingLeft
                    }

                    return AfterRowWalk.Unconfirmed(
                        season = season,
                        episode = floorEpisode + 1
                    )
                }

            if (episodes.isEmpty()) {
                // An empty answer is not a fact about the show either. The
                // season reader answers an empty list for a season it does not
                // hold while reads are parked (offline), and that is also the
                // shape a parked miss has - so the end of the show is decided
                // by the definitive 404 above, never by this.
                return AfterRowWalk.Unconfirmed(
                    season = season,
                    episode = floorEpisode + 1
                )
            }

            listingAnswered = true

            // The first unwatched episode is the ONLY candidate (spec
            // 2026-11-30, F2): never a later one that happens to have aired.
            // An episode with no known past air date is not watchable, so the
            // walk stops there instead of inventing an order around the gap.
            val firstUnwatched =
                episodes.firstOrNull { episode ->
                    episode.episodeNumber > floorEpisode
                }

            // An episode right after the row with no known past air date ends
            // the walk (spec 2026-11-30, F1/F2) - it never skips to a later
            // one that happens to have aired. It does NOT end the show's card
            // (2026-12-07): the listing named this episode, so its number is
            // the next thing to watch even though nothing can be said about
            // when it aired - and the show that kept this card is the show that
            // used to vanish from Continue Watching.
            if (firstUnwatched != null && !isKnownAired(firstUnwatched.airDate)) {
                return AfterRowWalk.Unconfirmed(
                    season = season,
                    episode = firstUnwatched.episodeNumber
                )
            }

            val next = firstUnwatched

            if (next != null) {
                return AfterRowWalk.Aired(
                    ResolvedHomeSeriesTarget(
                        season = season,
                        episode = next.episodeNumber,
                        streamId = next.streamId,
                        airDate = next.airDate,
                        episodeTitle = next.name,
                        episodeDescription = next.overview,
                        runtimeMinutes = next.runtimeMinutes,
                        episodeThumbnail = next.thumbnail,
                        episodeRating =
                            next.voteAverage
                                ?.takeIf { it > 0.0 }
                    )
                )
            }

            season++
            floorEpisode = 0
        }

        // Every season the lookahead allowed answered with nothing after the
        // row: the show is over, not unreadable.
        return AfterRowWalk.NothingLeft
    }

    /**
     * Kids Mode gate for the Continue Watching / Upcoming rails. Both rails
     * derive from [_upNext], which merges the account-wide Simkl feed, so
     * each item's parent title is checked against the active profile's
     * rating ceiling through the repository's cached-detail lookup (no-op
     * when kids mode is off). Titles resolve via the same MetaPreview path
     * the catalog rails use; episodes of one show collapse onto a single
     * lookup because they share a parent id.
     */
    private suspend fun kidsFilterUpNext(
        items: List<UpNextItem>
    ): List<UpNextItem> {
        if (items.isEmpty() || tmdbRepository.kidsMaxAge() == null) return items
        val surviving = tmdbRepository.kidsFilterMetas(
            items.map { item ->
                MetaPreview(
                    id = item.parentId?.takeIf { it.isNotBlank() } ?: item.id,
                    type = item.parentType?.takeIf { it.isNotBlank() } ?: "movie",
                    name = item.title,
                    poster = item.poster,
                    background = item.backdrop,
                    logo = item.clearLogo
                )
            }
        ).mapTo(HashSet()) { it.id.trim() }
        return items.filter { item ->
            surviving.contains(
                (item.parentId?.takeIf { it.isNotBlank() } ?: item.id).trim()
            )
        }
    }

    /**
     * Long-press "Mark as Watched" on a catalog poster: writes a persistent
     * local watched override so the poster badge shows immediately and stays
     * marked even when remote (SIMKL) state doesn't know about it.
     */
    fun markAsWatched(meta: MetaPreview) {

        val id = meta.id.trim()

        if (id.isBlank()) {
            return
        }

        viewModelScope.launch {

            runCatchingCancellable {

                watchedStatusRepository.markWatchedLocal(
                    id,
                    meta.type
                )

            }.onFailure { e ->

                Log.e(
                    "HOME_WATCHED",
                    "Failed to mark watched: " +
                        "${meta.name} ($id)",
                    e
                )
            }
        }
    }

    /**
     * Long-press "Mark as Unwatched" on a catalog poster: removes the local
     * watched override so the badge clears immediately (and deletes the title
     * from Simkl history when connected).
     */
    fun markUnwatched(meta: MetaPreview) {

        val id = meta.id.trim()

        if (id.isBlank()) {
            return
        }

        viewModelScope.launch {

            runCatchingCancellable {

                watchedStatusRepository.markUnwatchedLocal(
                    id,
                    meta.type
                )

            }.onFailure { e ->

                Log.e(
                    "HOME_WATCHED",
                    "Failed to mark unwatched: " +
                        "${meta.name} ($id)",
                    e
                )
            }
        }
    }

    fun refreshAllHomeData() {

        viewModelScope.launch {

            // Timed end-to-end: this is the "pull to refresh" the user waits
            // on, and the number the diagnostics perf block reports.
            val startedAt = android.os.SystemClock.elapsedRealtime()

            // NOTE: the taste-queue drain is NOT here (spec 2026-11-18, taste
            // drain F1). This function has no production caller - the live Home
            // paths are [onHomeResumed] and the profile-switch observer - so the
            // audit sweep's "Home load" trigger never fired: a queue parked while
            // the app was running (TV on, profile switched, Simkl connected on the
            // TV) waited for a thumb press or a restart. Those two paths carry the
            // call now.

            // BingeCat's pending completions get their retry on every Home load
            // (spec audit 2026-11-18, Data M2): Home is where a profile that has
            // just switched lands, and the replay must not wait for a player to
            // finish another episode.
            // BingeCat's cached reads are forced past their TTLs too (F1.5,
            // 2026-11-30): an explicit refresh is the one place a viewer can ask
            // for live tracker data now that the walk has a 30-minute window.
            // A request is spent by the next read of each kind, and the walk
            // request is spent by the cycle the trigger below starts - so the
            // CW and Upcoming legs still share one walk.
            bingecatRepository.requestFreshReads()

            runCatching {
                bingecatRepository
                    .schedulePendingHistoryFlush()
            }

            clearWatchedStateCaches()

            _refreshTrigger.value += 1

            loadRailsInternal(
                forceRefresh = true
            )

            // Pull-to-refresh rebuilds the personal row too: the completions it
            // seeds from are exactly what a viewer finishing something expects
            // to see reflected here.
            refreshTopPicks()

            PerfTrace.record(
                "home.refreshAll",
                android.os.SystemClock.elapsedRealtime() - startedAt
            )
        }
    }

    /**
     * Rebuilds the rails for the profile that just became active, from the WARM
     * addon catalog cache.
     *
     * A switch used to go through [refreshAllHomeData], whose
     * `clearCatalogCache = true` threw away every cached catalog page and
     * refetched them all: seconds in which Home held nothing but the rails it
     * knows LOCALLY (the browse rows read from prefs), with the rest trickling
     * in around them and the arrangement appearing to shuffle as each one
     * landed.
     *
     * Keeping the cache is exact, not a shortcut. It holds the addon's own
     * catalog rows, keyed by catalog PAGE and never by profile (see
     * `AddonRepository.getCatalog`), and every profile-specific rule - the kids
     * ceiling, hidden titles, watched marks, the digital-release filter and the
     * arrangement itself - is applied when the rails are BUILT, after this call
     * returns. So the incoming profile gets its own rails, in the order it has
     * them, in one pass; pages past their TTL are served stale and refreshed in
     * the background by the same call.
     *
     * The rails are still rebuilt (`forceRefresh = true`) and the rail list was
     * already emptied by the caller: only the catalog bytes are reused, never
     * the rows of the profile being left.
     */
    private fun rebuildRailsForActiveProfile() {
        viewModelScope.launch {
            // Re-resolve the Continue Watching subscription against the new
            // profile (see observeUpNext), exactly as refreshAllHomeData did.
            _refreshTrigger.value += 1
            loadRailsInternal(
                forceRefresh = true,
                clearCatalogCache = false
            )
        }
    }

    fun refreshRailsOnly() {

        // F1.5 (2026-11-30): this button (the RETRY on a failed rail, and the
        // one explicit refresh Home offers) is also the door that forces
        // BingeCat's cached reads past their TTLs. Without it the 30-minute walk
        // window would leave a viewer no way to ask for live data after marking
        // something on another device. The trigger is what makes the request
        // reachable: the CW leg is where the walk is read, and the Upcoming leg
        // that follows reuses the walk that cycle paid for.
        bingecatRepository.requestFreshReads()
        _refreshTrigger.value += 1

        loadRails(
            forceRefresh = true
        )
    }

    /**
     * Called every time the Home screen is (re)entered. If the digital-release
     * filter toggle changed since the rails were last built, rebuilds them
     * from the warm catalog cache — no network refetch.
     */
    fun onHomeResumed() {

        // A parked taste queue gets its retry on every Home (re)entry (spec
        // 2026-11-18, taste drain F1). Unconditional, not inside the rebuild
        // below: this is the path the TV actually takes when the viewer comes
        // back to Home, and a queue parked while the app was running has no other
        // trigger short of a thumb press. Cheap when the queue is empty - one
        // status read, then a drain that returns - and a drain already running
        // just asks for one more pass (see TasteRatingSubmission.drain).
        com.kennyb1201.kbstream.data.library.TasteRatingSubmission
            .requestDrain(getApplication())

        // The Trakt and MDBList completion queues get the same Home door (spec
        // 2026-11-29, audit G10 F1/F2): a completion that failed while the viewer
        // was in a player has no other live trigger before the next app start,
        // and Home is exactly where a viewer who just finished something lands.
        // Silent when empty, and a parked leg waits instead of spending attempts.
        runCatching {
            com.kennyb1201.kbstream.data.trakt.TraktCompletionQueue
                .requestDrain(getApplication())
        }
        runCatching {
            com.kennyb1201.kbstream.data.mdblist.MdbListCompletionQueue
                .requestDrain(getApplication())
        }

        // BingeCat's favorites queue gets the same Home door, deliberately here
        // and not beside the history flush (spec 2026-11-29, audit G11): the
        // history call sits in `refreshAllHomeData()`, which has no production
        // caller on this tip, so a queue wired there would never be drained by a
        // Home load at all. Silent when empty, unmapped, unapproved or parked.
        runCatching {
            bingecatRepository
                .schedulePendingFavoritesFlush()
        }

        // Rebuild the rails when either display toggle changed in Settings:
        // hide-upcoming needs a refilter, and landscape cards need
        // landscapeArt resolved — which only happens at rail-build time.
        // Rails loaded while landscape was OFF carry an empty landscapeArt
        // map, so flipping the toggle on used to leave every card on the
        // addon's primary backdrop (the same image the hero shows) until a
        // full app restart.
        val currentHideUpcoming =
            AppPreferences.getHomeRailHideUpcoming(
                getApplication()
            )

        val currentLandscape =
            AppPreferences.homeLandscapeActive(
                getApplication()
            )

        val needsRebuild =
            (lastAppliedHideUpcoming != null &&
                currentHideUpcoming != lastAppliedHideUpcoming) ||
                (lastAppliedLandscape != null &&
                    currentLandscape != lastAppliedLandscape)

        // Coming back to an empty Home (cold start failed, user backed out
        // of the empty state, process was restored) must always retry the
        // build - otherwise the user is stuck staring at "No catalogs
        // available" until they find some setting to poke.
        // A build already running is not an empty Home: its own publish is
        // exactly what this call would be waiting for, and a second build would
        // queue behind it and repeat every fetch (see railBuildInFlight).
        val railsEmpty =
            _rails.value.isEmpty() && !railBuildInFlight

        // Stale-rails guard: after the device sat on the launcher / another
        // screen for a long while, the addon catalogs (dynamic ones like
        // BingeCat "Because you watched" especially) may have new content
        // server-side. Rebuild with a network refetch instead of serving
        // rails that could be hours old. railsBuiltAtMs updates on every
        // build, so normal quick back-and-forth navigation still uses the
        // warm cache path above.
        val railsStale =
            railsBuiltAtMs > 0L &&
                System.currentTimeMillis() - railsBuiltAtMs >
                RAILS_STALE_RESUME_MS

        if (needsRebuild || railsEmpty || railsStale) {

            viewModelScope.launch {

                loadRailsInternal(
                    forceRefresh = true,
                    clearCatalogCache = railsStale,
                    coalesce = true
                )
            }
        }
    }

    /** Timestamp of the last successful rail build; 0 until first build. */
    @Volatile
    private var railsBuiltAtMs = 0L

    private var lastAppliedHideUpcoming: Boolean? = null
    private var lastAppliedLandscape: Boolean? = null

    // Per-rail pagination bookkeeping, keyed by rail identity
    // ("addonName::catalogId::type"). Volatile: loadMoreForRail can be called
    // from the UI thread (HomeScreen scroll sentinel) and mutates the maps
    // before launching the coroutine that fetches the page.
    //  - loadingRails: in-flight page fetches (prevents duplicate requests)
    //  - exhaustedRails: catalogs that returned an empty page (no more items)
    //  - railInfo: identity needed to build the next page URL (baseUrl, type,
    //    filter toggles active when the rail was built)
    /**
     * How long a page append waits before the watched-marker pass runs, so a
     * fling that loads several pages runs it once instead of per page. See
     * [requestWatchedRefreshAfterPage].
     */
    private val WATCHED_REFRESH_AFTER_PAGE_MS = 300L

    private val loadingRails = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val exhaustedRails = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val railInfo = java.util.concurrent.ConcurrentHashMap<String, RailInfo>()

    // Next raw source offset per rail: how many catalog items have already
    // been consumed, i.e. the `skip` for the following page.
    //
    // Addon catalogs page in whatever batch size they choose — Stremio has no
    // `limit` parameter, so the app can only ask for a `skip` and read
    // whatever comes back (20 for some addons, 50/100 for others, and some
    // dump their whole catalog at once). Advancing the offset by the number of
    // items the addon ACTUALLY returned — rather than rounding up to a fixed
    // 100 — is what lets a 20-per-page addon page all the way through a
    // 96-item catalog, and what stops a short final page from being mistaken
    // for "end of catalog" (which left Home rails stuck at the first 20).
    private val railSourceOffset = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun refreshWatchedStatusForCurrentRails() {

        refreshWatchedStatus(
            _rails.value
        )
    }

    // ---- Catalog grid ("Open in Grid" from a rail's long-press menu) ----

    /**
     * Header for the open catalog grid: the page title row, plus the rail
     * identity the grid was opened from.
     *
     * The identity is what makes a re-open a no-op instead of a reload. A route
     * names a catalog by (title, addonName) - and, since the grid's S2 fix, by
     * the rail's catalog id and type - while a rail's real identity is
     * [catalogRailKey] of its add-on, catalog id and type. Comparing the
     * identity asks the question both the no-op and the remembered scroll
     * position need answered: is this grid already showing THAT rail.
     */
    data class CatalogGridHeader(
        val title: String,
        val addonName: String,
        val identity: String
    )

    private val _catalogGridHeader =
        MutableStateFlow<CatalogGridHeader?>(null)

    val catalogGridHeader: StateFlow<CatalogGridHeader?> =
        _catalogGridHeader.asStateFlow()

    // The open grid's pages, or null when no grid is open. Paging 3 owns the
    // offset bookkeeping, de-dupe and end-of-list detection that this class
    // used to spell out as items/isLoadingMore/hasMore/error, and the screen
    // reads one LazyPagingItems whose LoadState IS that loading/error/retry
    // UI. The flow is dropped on close, which cancels any in-flight page.
    private val _catalogGridPaging =
        MutableStateFlow<Flow<PagingData<MetaPreview>>?>(null)

    val catalogGridPaging: StateFlow<Flow<PagingData<MetaPreview>>?> =
        _catalogGridPaging.asStateFlow()

    /**
     * The open grid's own scope, holding the cached pager.
     *
     * `cachedIn` is what lets the pages survive the screen being disposed for a
     * Detail page (grid C1): a plain Pager flow re-collects from its first key,
     * which is the "Back from a title re-pages the whole grid" half of that
     * report. A cache lives until the scope it was handed ends, so it gets one
     * of its own - a child of [viewModelScope], cancelled by [closeCatalogGrid]
     * - rather than the ViewModel's own scope, where the last grid's pages
     * would stay cached for the rest of the process.
     */
    private var catalogGridScope: CoroutineScope? = null

    /**
     * Whether the open grid's pager holds any title at all, filtered or not.
     *
     * The grid draws a FILTERED stream (hidden titles leave it as it reads), so
     * a catalog whose every title is hidden arrives at the same empty branch as
     * a catalog that genuinely holds nothing - and that branch says the catalog
     * has nothing, which is a different fact and leaves the viewer with no way
     * back (grid C2). This is the raw half of that guard, the way the browse
     * pages' `sectionsRaw` is theirs. Reported from the pages the source
     * actually served (post kids/upcoming filtering, pre hidden filtering), so
     * a catalog emptied by those filters is not mislabelled as hidden.
     */
    private val _catalogGridServedItems =
        MutableStateFlow(false)

    val catalogGridServedItems: StateFlow<Boolean> =
        _catalogGridServedItems.asStateFlow()

    // Where the viewer was in the open grid, and which grid that was.
    //
    // A tile press pushes a Detail page, which disposes the screen and takes
    // its scroll state with it (grid C1). The index is remembered here so the
    // return lands on the tile the viewer left rather than the top of a grid
    // that has to page itself in again - keyed by identity, so one catalog's
    // position can never be restored onto another, and cleared with the pager,
    // because an index only means something while the pager it describes is
    // alive.
    private var catalogGridScrollIdentity: String? = null

    private var catalogGridScrollIndex = 0

    /**
     * Route-based variant: reopens the grid for a Home rail (survives process
     * restoration). No-op when that rail's grid is already open.
     *
     * The rail is found by its real identity when the route carries one - the
     * add-on, catalog id and type the `Screen.CatalogGrid` route now records -
     * and by the name pair otherwise, which is the fallback for state saved by an
     * older build (or a catalog whose id its add-on never named). Two rails
     * that share a catalog NAME under one add-on used to be indistinguishable
     * here, so the second one's grid could open the first one's catalog (grid
     * S2).
     */
    fun openCatalogInGrid(
        title: String,
        addonName: String,
        catalogId: String? = null,
        type: String? = null
    ) {

        val rail =
            if (catalogId != null && type != null) {
                val wanted =
                    catalogRailKey(addonName, catalogId, type)
                _rails.value.firstOrNull { rail ->
                    railKeyOf(rail) == wanted
                }
            } else {
                _rails.value.firstOrNull { rail ->
                    rail.catalogName == title &&
                        rail.addonName == addonName
                }
            }
                ?: return

        // Already showing this rail: keep what is loaded. The effect that calls
        // this re-runs on every entry, including the return from a Detail page,
        // and that trip is exactly what the loaded pages (and the viewer's
        // place in them) have to survive.
        if (_catalogGridHeader.value?.identity == railKeyOf(rail)) {
            return
        }

        openCatalogInGrid(rail)
    }

    /**
     * Opens the catalog behind a Home rail as a full-screen poster grid.
     *
     * The rail has already fetched its first batch, so that batch seeds the
     * grid for an instant first paint and the PagingSource resumes from
     * wherever the rail stopped — no re-fetch of items the rail already holds.
     */
    fun openCatalogInGrid(rail: Rail) {

        val railKey =
            railKeyOf(rail)

        val info =
            railInfo[railKey]

        // Resume exactly where the rail left off in the source catalog. Falls
        // back to the displayed count only if the offset was never recorded
        // (e.g. a rail restored from cache), which is correct for the common
        // contiguous case.
        val startOffset =
            railSourceOffset[railKey] ?: rail.items.size

        _catalogGridHeader.value =
            CatalogGridHeader(
                title = rail.catalogName,
                addonName = rail.addonName,
                identity = railKey
            )

        // A fresh grid starts with no remembered position, and with the raw
        // half of the hidden-everything guard taken from the batch the rail
        // already holds: a catalog that served nothing at all must not read as
        // one whose titles are all hidden (grid C2).
        catalogGridScrollIdentity = null
        catalogGridScrollIndex = 0
        _catalogGridServedItems.value =
            rail.items.isNotEmpty()

        // The pages of the grid being replaced go with the scope that was
        // caching them (see catalogGridScope).
        catalogGridScope?.cancel()
        val gridScope =
            CoroutineScope(
                viewModelScope.coroutineContext +
                    SupervisorJob(viewModelScope.coroutineContext[Job])
            )
        catalogGridScope = gridScope

        _catalogGridPaging.value =
            if (info == null) {
                // Rail came from a code path without pagination info
                // (Continue Watching): show what the rail had and page no
                // further - there is no source to ask.
                flowOf(PagingData.from(rail.items))
                    .cachedIn(gridScope)
            } else {
                Pager(
                    config = PagingConfig(
                        pageSize = CATALOG_GRID_PAGE_SIZE,
                        initialLoadSize = CATALOG_GRID_PAGE_SIZE,
                        // Placeholders would make the grid's item count jump as
                        // pages land, which is exactly what steals D-pad focus
                        // mid-scroll on TV.
                        enablePlaceholders = false,
                        // The same runway the rails use for a grid: two
                        // screenfuls capped at PREFETCH_MAX_ITEMS.
                        prefetchDistance = CATALOG_GRID_PREFETCH_DISTANCE
                    )
                ) {
                    CatalogGridPagingSource(
                        seed = rail.items,
                        startOffset = startOffset,
                        maxItems = MAX_RAIL_ITEMS,
                        // An exhausted catalog pages no further. That rule
                        // lives in the source (it shows the seed and stops), so
                        // the rail is routed THROUGH it rather than around it
                        // (grid I2).
                        moreAvailable = railKey !in exhaustedRails,
                        loadPage = { skip ->
                            fetchGridPage(info, skip)
                        }
                    )
                }.flow.cachedIn(gridScope)
            }
    }

    fun closeCatalogGrid() {

        _catalogGridPaging.value = null
        _catalogGridHeader.value = null
        _catalogGridServedItems.value = false
        catalogGridScrollIdentity = null
        catalogGridScrollIndex = 0
        catalogGridScope?.cancel()
        catalogGridScope = null
    }

    /**
     * Remembers where the viewer was in the open grid.
     *
     * Called as the grid is left for a title page (see the grids' dispose
     * effects) - the one departure that has to come back to the same place. A
     * write with no grid open is ignored: the route has already dropped the
     * pager by then, and an index for a pager that no longer exists would
     * otherwise be restored onto a fresh one.
     */
    fun rememberCatalogGridScroll(index: Int) {

        val current =
            _catalogGridHeader.value
                ?: return

        catalogGridScrollIdentity = current.identity
        catalogGridScrollIndex = index
    }

    /**
     * The tile the viewer was on when they last left the open grid for a title
     * page, or 0 when there is nothing to restore.
     *
     * Only ever answers for the grid that is open now: a position remembered
     * for a different catalog is not this grid's to restore.
     */
    fun catalogGridReturnIndex(): Int {

        val current =
            _catalogGridHeader.value
                ?: return 0

        return if (current.identity == catalogGridScrollIdentity) {
            catalogGridScrollIndex
        } else {
            0
        }
    }

    /**
     * Fetches one page of the open grid, filtered the same way the rails are:
     * hidden upcoming titles (when the catalog asks for it) and the kids
     * profile's allowances.
     *
     * [skip] addresses the *source* catalog, so [CatalogGridPage.fetchedCount]
     * reports the raw page size — a filter that drops entries must not also
     * move the next offset backwards onto ground it already discarded.
     */
    private suspend fun fetchGridPage(
        info: RailInfo,
        skip: Int
    ): CatalogGridPage {

        val metas =
            fetchCatalogThrottled(
                baseUrl = info.baseUrl,
                type = info.catalogType,
                catalogId = info.catalogId,
                skip = skip
            )

        val filtered =
            if (
                info.hideUpcoming
            ) {
                tmdbRepository.kidsFilterMetas(
                    applyDigitalAvailabilityFilter(
                        filterUpcoming(metas)
                    )
                )
            } else {
                tmdbRepository.kidsFilterMetas(metas)
            }

        if (filtered.isNotEmpty()) {
            // The pager holds titles: whether the GRID draws any is then the
            // hidden filter's answer, not the catalog's (grid C2). Recorded
            // from the served page rather than the raw add-on one, so a page
            // the kids or upcoming filters emptied does not count as content.
            _catalogGridServedItems.value = true
        }

        return CatalogGridPage(
            items = filtered,
            fetchedCount = metas.size
        )
    }

    /**
     * Infinite scroll: fetches the next page for the rail identified by
     * [railKey] (built via [railKeyOf] on the UI) and appends the de-duped,
     * filtered results to the existing rail in place. No-ops when that rail
     * is already loading a page or the catalog reported it has no more
     * items. Safe to call repeatedly from a scroll sentinel.
     */
    // ---- Watched state after a page append ----

    /** Whether a coalesced watched refresh is already scheduled. */
    private var watchedRefreshAfterPageQueued = false

    /**
     * Re-resolve watched state after a rail grew.
     *
     * A page append only ADDS cards, and every card that was already on screen
     * has its markers - yet this call used to run the full refresh, in full,
     * once per page: flatten every rail, build every marker, and preload the
     * watched keys for thousands of titles. A fling that appends five pages did
     * that five times over, on the main-thread-adjacent path that must stay
     * free for the scroll itself.
     *
     * Coalescing is the cheap, safe half: the append still updates the rail
     * immediately (the cards paint, art lands behind them), while the marker
     * pass runs once a beat later over whatever the rails hold by then. The
     * cards' watched badges are the only thing that arrives a moment late, and
     * they arrive on a settled list instead of on every frame of a flick.
     */
    private fun requestWatchedRefreshAfterPage() {
        if (watchedRefreshAfterPageQueued) return
        watchedRefreshAfterPageQueued = true
        viewModelScope.launch {
            delay(WATCHED_REFRESH_AFTER_PAGE_MS)
            watchedRefreshAfterPageQueued = false
            refreshWatchedStatus(_rails.value)
        }
    }

    fun loadMoreForRail(railKey: String) {

        val info =
            railInfo[railKey]
                ?: return

        // Profile guard for this page: it belongs to the profile that was
        // active when the scroll asked for it, so a switch cancels it.
        val buildEpochAtStart = railBuildEpoch

        if (
            !loadingRails.add(railKey)
        ) {
            return
        }

        if (
            railKey in exhaustedRails
        ) {
            loadingRails.remove(railKey)
            return
        }

        viewModelScope.launch {

            try {

                val currentRail =
                    _rails.value.firstOrNull { rail ->
                        railKeyOf(rail) == railKey
                    }
                        ?: return@launch

                if (
                    currentRail.items.isEmpty()
                ) {
                    return@launch
                }

                // Resume from the exact source offset the addon last left
                // off at, not a rounded-up multiple of 100.
                val skip =
                    railSourceOffset[railKey] ?: currentRail.items.size

                val metas =
                    fetchCatalogThrottled(
                        baseUrl = info.baseUrl,
                        type = info.catalogType,
                        catalogId = info.catalogId,
                        skip = skip
                    )

                if (
                    metas.isEmpty()
                ) {
                    // Empty page = the addon has no more items.
                    exhaustedRails.add(railKey)
                    return@launch
                }

                // Advance by what the addon actually returned, so the next
                // skip lands exactly where this page ended regardless of the
                // addon's own page size.
                railSourceOffset[railKey] = skip + metas.size

                val filtered =
                    if (
                        info.hideUpcoming
                    ) {
                        tmdbRepository.kidsFilterMetas(
                            applyDigitalAvailabilityFilter(
                                filterUpcoming(metas)
                            )
                        )
                    } else {
                        tmdbRepository.kidsFilterMetas(metas)
                    }

                if (
                    filtered.isEmpty()
                ) {
                    return@launch
                }

                val existingIds =
                    _rails.value
                        .firstOrNull { rail ->
                            railKeyOf(rail) == railKey
                        }
                        ?.items
                        ?.mapTo(mutableSetOf()) { it.id }
                        ?: mutableSetOf()

                val deduped =
                    filtered.filter { it.id !in existingIds }

                if (
                    deduped.isEmpty()
                ) {
                    // Page brought nothing new (dupes / filtered out):
                    // treat as exhausted so the scroll trigger stops
                    // re-requesting the same skip offset.
                    exhaustedRails.add(railKey)
                    return@launch
                }

                // Stale-profile guard: the profile changed while this page
                // was in flight — appending it would mix the old profile's
                // rows into the new profile's rail of the same key.
                if (buildEpochAtStart != railBuildEpoch) {
                    return@launch
                }

                _rails.value =
                    _rails.value.map { rail ->

                        if (
                            railKeyOf(rail) == railKey
                        ) {
                            rail.copy(
                                items = rail.items + deduped
                            )
                        } else {
                            rail
                        }
                    }

                // The page's cards now paint straight away and their artwork
                // lands behind them, exactly as a whole rail's does (see
                // applyLandscapeArt). Resolving it first meant the viewer's
                // scroll sat waiting on TMDB before the new items appeared at
                // all - the wrong way round, because the items are what the
                // scroll asked for. Launched, not awaited, so the page's
                // bookkeeping below still happens on this pass.
                if (
                    info.landscapeCards
                ) {
                    viewModelScope.launch {
                        applyLandscapeArt(
                            railKey = railKey,
                            items = deduped,
                            buildEpoch = buildEpochAtStart
                        )
                    }
                }

                // Runaway guard: an addon that ignores `skip` is already
                // stopped by the identical-page check above (its repeat page
                // dedupes to nothing). This is the second net - an addon that
                // keeps emitting brand-new items forever must not grow a rail
                // without bound either. Past the cap the rail stops paging;
                // the catalog grid stays openable from what loaded.
                if (
                    currentRail.items.size + deduped.size >= MAX_RAIL_ITEMS
                ) {
                    exhaustedRails.add(railKey)
                }

                requestWatchedRefreshAfterPage()
            } catch (
                e: kotlinx.coroutines.CancellationException
            ) {
                throw e
            } catch (e: Exception) {

                Log.e(
                    "HOME_RAILS",
                    "page load failed rail=$railKey: ${e.message}",
                    e
                )
            } finally {

                loadingRails.remove(railKey)
            }
        }
    }

    fun watchedKey(
        id: String,
        type: String
    ): String {

        val normalizedType =
            when (type.lowercase()) {

                "movie" ->
                    "movie"

                "series",
                "show",
                "tv" ->
                    "series"

                else ->
                    type.lowercase()
            }

        return "$normalizedType::$id"
    }

    private fun startPeriodicSimklRefresh() {

        if (
            periodicRefreshJob?.isActive == true
        ) {
            return
        }

        periodicRefreshJob =
            viewModelScope.launch {

                while (true) {

                    delay(
                        PERIODIC_SIMKL_REFRESH_MS
                    )

                    try {

                        // Skipped, not held, while a fullscreen player holds
                        // the screen. This tick is a full Simkl pull plus a
                        // watched-status rebuild over every rail and the TMDB
                        // work that resolves it - a burst of network the
                        // video's loader shares the link with. Holding it would
                        // not help either: the gate's hold budget is per
                        // viewing session and a film is longer, so it would
                        // land mid-playback anyway. Nothing is lost by letting
                        // this one go - the next tick is fifteen minutes away,
                        // and Home's ON_RESUME path refreshes watched status
                        // the moment the viewer comes back.
                        if (
                            simklRepository.isConfigured() &&
                            simklRepository.hasToken() &&
                            !EpgWriteGate.isPlayerActive
                        ) {

                            Log.e(
                                "HOME_REFRESH",
                                "periodic Simkl refresh tick"
                            )

                            clearWatchedStateCaches()

                            _refreshTrigger.value += 1

                            refreshWatchedStatus(
                                _rails.value
                            )
                        }

                    } catch (e: Exception) {

                        Log.e(
                            "HOME_REFRESH",
                            "periodic refresh failed: ${e.message}",
                            e
                        )
                    }
                }
            }
    }

    private fun calculateRemainingMinutesFromProgress(
    runtimeMinutes: Int?,
    progress: Float?
): Int? {
    val runtime = runtimeMinutes
        ?.takeIf { it > 0 }
        ?: return null

    val progressPercent =
        progress
            ?.coerceIn(0f, 100f)
            ?: return null

    if (progressPercent >= 100f) {
        return null
    }

    val remaining =
        runtime * (1f - (progressPercent / 100f))

    return round(remaining)
        .toInt()
        .coerceAtLeast(1)
    }

    /**
     * One local "next up" answer and the inputs that produced it (spec
     * 2026-12-08, F2).
     *
     * [caughtUp] is part of the answer: the walk records which shows it proved
     * finished so their tracker cards leave the rail, and a reused answer has to
     * carry those verdicts with it or the tracker twins would come back.
     */
    private data class LocalNextUpCacheEntry(
        val key: String,
        val cards: List<UpNextItem>,
        val caughtUp: Map<String, LocallyFinishedShow>
    )

    /**
     * The last walk's answer, kept until the watched set moves.
     *
     * The paste this exists for: builds 4, 5 and 6 each paid `walk=+5.6-6.1 s`
     * to produce the same cards. One entry is enough - a build only ever asks
     * about the profile it was started for, and a profile switch changes the
     * key.
     */
    @Volatile
    private var localNextUpCache: LocalNextUpCacheEntry? = null

    // Per-show "watched of total aired" cache for Continue Watching rows.
    // resolveSeriesTargetFromSharedWatchedState walks every TMDB season
    // listing of a show (up to 50 season pages) - without this cache a rail
    // holding several rows of the SAME show repeated that whole walk per row.
    // Keyed by the numeric TMDB id so the local-history path and the Simkl
    // path (which often use different parent-id flavors for the same show)
    // share one entry; cleared by clearWatchedStateCaches() on refresh.
    // Concurrent access: the local pipeline enriches rows in parallel, so
    // this must be a concurrent map.
    private val showEpisodeTotalsCache =
        java.util.concurrent.ConcurrentHashMap<Int, ShowEpisodeTotals>()

    // Full season-episode map (season -> episodes) per TMDB show, produced by
    // resolveSeriesTargetFromSharedWatchedState's season walk. The Simkl path
    // reuses it so several Simkl rows of the SAME show don't repeat the walk:
    // the resolver builds its next-episode target, finale flags and "X of Y"
    // totals entirely from this map. Keyed by numeric TMDB id (both paths
    // resolve to the same id for one show).
    //
    // Unlike the totals cache (which carries watched counts and so is cleared
    // with them), this map is TMDB's season listings alone - nothing in it
    // depends on this profile's watched state. It is therefore kept ACROSS
    // refreshes, stamped so a stale listing still expires: clearing it on every
    // refresh only made each refresh re-read every season of every Continue
    // Watching show (up to 50 lookups per show, see the walk below) to rebuild
    // data it had just thrown away. The TTL matches TmdbRepository's per-season
    // memory cache, so a listing here never outlives the entry the walk would
    // otherwise have read, and the cap bounds how many shows a session holds.
    //
    // 128, not 60 (2026-12-03): the local next-up walk builds every candidate
    // in the completed history, and the 14:48 paste shows that width - 95
    // candidates over 109 id flavors, with `seasonSrc net:3811` and
    // `evicted=season:4001`. A cap under the history meant the first shows were
    // evicted before the pass ended, so the NEXT pass (the paste had four)
    // re-walked their seasons from the network. The map is TMDB's episode
    // listings only - no watched state, no per-profile data - and a show's map
    // is a few hundred small objects, so 128 still bounds a big history well
    // inside this app's heap budget.
    private val showSeasonEpisodesCache =
        java.util.concurrent.ConcurrentHashMap<Int, Pair<Long, Map<Int, List<ResolvedEpisode>>>>()
    private val showSeasonEpisodesTtlMs = 12L * 60L * 60L * 1000L
    private val maxShowSeasonEpisodesShows = 128

    /** Drops the oldest walked shows once the map is over its cap. */
    private fun pruneShowSeasonEpisodesCache() {
        val over = showSeasonEpisodesCache.size - maxShowSeasonEpisodesShows
        if (over <= 0) return
        showSeasonEpisodesCache.entries
            .sortedBy { it.value.first }
            .take(over)
            .forEach { showSeasonEpisodesCache.remove(it.key) }
    }

    // [hard] is the profile-switch flavor: it drops the resume-suppression
    // snapshot too, because the tracker marks belong to the profile being
    // left. An ordinary refresh keeps the snapshot (see its declaration).
    private suspend fun clearWatchedStateCaches(hard: Boolean = false) {

        watchedStateMutex.withLock {

            if (hard) {

                // The profile-switch flavor: the revalidation clock resets with
                // the marks, so the next profile's first refresh is due at once
                // and never inherits a timer from the profile being left.
                lastSuppressionRevalidationAtMs = 0L
                suppressionBingeCatHistory = null
            }

            resumeSuppressionTrackerMarks =
                if (hard) {

                    emptyMap()

                } else {

                    // Union, not replace: a show dropped by the suppression
                    // never gets re-enriched, so its marks never refill this
                    // working map - snapshotting the working map alone
                    // alternates between having and missing the show, and the
                    // card flickers on every refresh (see
                    // mergeSuppressionMarks). A show that IS re-enriched still
                    // gets its fresh set, which wins the union on a key
                    // collision, so an unmarked episode restores its card on
                    // the next cycle that keeps it.
                    mergeSuppressionMarks(
                        resumeSuppressionTrackerMarks,
                        trackerWatchedEpisodesByShow.toMap()
                    )
                }

            trackerWatchedEpisodesByShow.clear()

            watchedEpisodeKeysByShow.clear()

            watchedStatePreloadInFlight.clear()

            watchedStateIncompleteShows.clear()

            watchedStateColdTrackerLegs.clear()

            showEpisodeTotalsCache.clear()
            // showSeasonEpisodesCache is deliberately NOT cleared here: it is
            // TMDB season listings, independent of watched state, and keeping
            // it is what stops a refresh re-walking every season (see its
            // declaration). Its own TTL governs staleness.
        }

        // Spec 2026-11-29 (G5): the snapshot the NEXT cycle's drop reads is final
        // for this cycle, so this is where a mark that is no longer true gets its
        // chance to lift - the lifted show is visible to the very next
        // dropSupersededResumeRows call, not the one after it.
        if (!hard) maybeRevalidateSuppressionMarks()
    }

    /**
     * The suppression snapshot's bounded revalidation (spec 2026-11-29, G5).
     *
     * Re-reads the tracker marks of ONLY the shows [resumeSuppressionTrackerMarks]
     * is holding down - the up-next cycle never re-enriches them, which is what
     * made a mark removed on another device suppress its local resume card until
     * process death or a profile switch. A positive answer lets the row through on
     * the next drop; a no-answer keeps the marks exactly as they are (see
     * [revalidatedSuppressionMarks] for both invariants).
     *
     * Cadence, named and bounded: at least [SUPPRESSION_REVALIDATION_INTERVAL_MS]
     * between passes, plus one on every explicit refresh of Home
     * ([refreshUpNext] clears the clock). A pass that got no answer from any
     * source does NOT consume the slot - the tracker snapshots these reads use are
     * warmed by the legs earlier in the build, so the next refresh is the one that
     * can answer, and waiting out the interval would hide that.
     *
     * Cost: the set is only the shows with a suppressed local row, never the whole
     * rail, and every read is a tracker's cached-only path - map lookups, not
     * network (the F5g trade the preload already makes). BingeCat has no per-show
     * cached read, so it is answered from the history snapshot the next-episode
     * leg already fetched this cycle, and "not asked" is a no-answer.
     */
    private suspend fun maybeRevalidateSuppressionMarks() {

        // No configured tracker means no source can answer - a no-op, not an
        // unmark (the snapshot may still hold marks from a tracker that has since
        // been disconnected; F2 keeps them). Asked outside the lock: it reads
        // settings and tokens, not watched state.
        if (!hasConfiguredWatchedTracker()) return

        val now = System.currentTimeMillis()

        val marksToRevalidate =
            watchedStateMutex.withLock {

                if (resumeSuppressionTrackerMarks.isEmpty()) return@withLock null

                if (
                    now - lastSuppressionRevalidationAtMs <
                    SUPPRESSION_REVALIDATION_INTERVAL_MS
                ) {
                    return@withLock null
                }

                resumeSuppressionTrackerMarks
            } ?: return

        val fresh =
            LinkedHashMap<String, SuppressionRevalidationAnswer>(
                marksToRevalidate.size
            )
        for (parentId in marksToRevalidate.keys) {
            fresh[parentId] = cachedTrackerMarksForSuppressedShow(parentId)
        }

        val answeredAny = fresh.values.any { answer -> answer.answered }

        // Re-applied to whatever the snapshot holds NOW: a show re-enriched by a
        // cycle that landed during the reads has already been replaced with its
        // own fresh set, and this pass must not resurrect the older one.
        val (before, after) =
            watchedStateMutex.withLock {

                val current = resumeSuppressionTrackerMarks
                val updated = revalidatedSuppressionMarks(current, fresh)

                if (answeredAny) lastSuppressionRevalidationAtMs = now

                resumeSuppressionTrackerMarks = updated

                current to updated
            }

        for ((parentId, oldMarks) in before) {
            val gone = oldMarks - after[parentId].orEmpty()
            if (gone.isEmpty()) continue

            Log.d(
                "HOME_UPNEXT",
                "Suppression lift: '$parentId' no longer marked watched at " +
                    gone
                        .sortedWith(compareBy({ it.first }, { it.second }))
                        .joinToString(", ") { (season, episode) -> "S${season}E$episode" } +
                    " by [${fresh[parentId]?.sources?.joinToString().orEmpty()}]"
            )
        }
    }

    /** Whether any tracker that contributes to the suppression snapshot is connected. */
    private fun hasConfiguredWatchedTracker(): Boolean =
        (simklRepository.isConfigured() && simklRepository.hasToken()) ||
            MdbListClient.isConfigured(getApplication()) ||
            (traktRepository.isConfigured() && traktRepository.hasToken()) ||
            bingecatRepository.isReady()

    /**
     * One suppressed show's marks, from the trackers' CACHED-ONLY reads (spec
     * 2026-11-29, G5).
     *
     * The same read the preload makes under `cacheOnlyTrackers = true`, and the
     * same union: what the sources that answered say the show has watched. The
     * answer is [SuppressionRevalidationAnswer.answered] only when at least one
     * source answered and none failed - a cold cache, a null, a thrown read or an
     * absent BingeCat snapshot all make the whole answer "no answer", so a
     * transient outage cannot lift a row that is genuinely superseded.
     */
    private suspend fun cachedTrackerMarksForSuppressedShow(
        parentId: String
    ): SuppressionRevalidationAnswer {

        // Only the id forms derivable from the row itself: no TMDB id resolution
        // here, because that would be a network call on the refresh path and the
        // trackers' snapshots are keyed by the same flavors local rows carry.
        val tmdbId = suppressionTmdbId(parentId)
        val showKeys =
            localHistoryParentIdsForShow(
                parentId = parentId,
                tmdbShowId = tmdbId
            )

        val marks = LinkedHashSet<Pair<Int, Int>>()
        val sources = LinkedHashSet<String>()
        var failed = false

        val simklKey = showKeys.firstOrNull { key -> key.startsWith("tt") }
        if (simklRepository.isConfigured() && simklRepository.hasToken()) {
            if (simklKey == null) {
                // Simkl's cached read keys on an IMDb id; a show filed under
                // another flavor cannot be asked, so it contributes nothing
                // rather than a false unmark.
            } else {
                val read =
                    runCatchingCancellable {
                        simklRepository.getWatchedEpisodesForShowByImdbCachedOnly(
                            imdbId = simklKey,
                            tmdbId = tmdbId
                        )
                    }.getOrNull()
                if (read == null) {
                    failed = true
                } else {
                    marks += read
                    sources += "simkl"
                }
            }
        }

        if (MdbListClient.isConfigured(getApplication())) {
            val read =
                runCatchingCancellable {
                    MdbListClient.watchedEpisodesForShowCachedOnly(
                        context = getApplication(),
                        showKeys = showKeys
                    )
                }.getOrNull()
            if (read == null) {
                failed = true
            } else {
                marks += read
                sources += "mdblist"
            }
        }

        if (traktRepository.isConfigured() && traktRepository.hasToken()) {
            val read =
                runCatchingCancellable {
                    traktRepository.watchedEpisodesForShowCachedOnly(
                        showKeys = showKeys
                    )
                }.getOrNull()
            if (read == null) {
                failed = true
            } else {
                marks += read
                sources += "trakt"
            }
        }

        if (bingecatRepository.isReady()) {
            when (val history = suppressionBingeCatHistory) {
                is BingeCatHistoryRead.Read -> {
                    marks += history.snapshot.watchedEpisodesFor(showKeys)
                    sources += "bingecat"
                }

                // Configured but not read this cycle: BingeCat did not answer,
                // and a BingeCat-sourced mark is never lifted on another
                // tracker's say-so alone (F2).
                BingeCatHistoryRead.Failed,
                null -> failed = true
            }
        }

        return SuppressionRevalidationAnswer(
            answered = !failed && sources.isNotEmpty(),
            marks = marks,
            sources = sources
        )
    }

    /** The TMDB id a show key names, when the key itself carries one. */
    private fun suppressionTmdbId(parentId: String): Int? {
        val id = upNextIdentifier(parentId) ?: return null
        if (id.startsWith("tt")) return null
        return id.toIntOrNull()
    }

    /**
     * Builds the Upcoming rail from the current Continue Watching items:
     * one entry per show with a FUTURE "next episode to air", sorted by
     * air date. Air dates at/past the current moment are excluded (the
     * episode has aired -> it belongs in Continue Watching, not here).
     */
    private suspend fun buildUpcomingSchedule(
        items: List<UpNextItem>,
        /**
         * The second source's dates, already loaded - or null to load them here.
         *
         * Non-null is the EARLY pass (see [observeUpcomingSchedule]): an empty
         * map builds the rail from TMDB alone, which costs no network at all, so
         * the rail no longer waits 25 seconds for a pass it does not need to
         * draw its first cards. The late pass still loads them, so nothing the
         * source can rescue or correct is lost.
         */
        sourceDatesByParent: Map<String, Map<String, String>>? = null,
        /**
         * Whether this pass writes its per-show verdicts to the diag trace.
         *
         * False for the early pass: it drops every show the second source would
         * rescue, so its per-show verdict lines describe a pass that was never
         * meant to be the answer - and would double the trace for the viewer
         * reading the paste.
         */
        diag: Boolean = true
    ): List<UpcomingEpisode> {
        val now = System.currentTimeMillis()
        val today = LocalDate.now(ZoneId.systemDefault())
        val startOfToday = today
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        // (source card, derived row) pairs. The winner per show is chosen
        // only after every row is built, because one show can reach the rail
        // twice under different id flavors (see selectUpcomingPerShow).
        val rows = ArrayList<Pair<UpNextItem, UpcomingEpisode>>()

        // Second-source air dates for the shows on the rail, fetched up front
        // (concurrently, and failing open per show) so the loop below never
        // waits on the network once per card.
        // F0: the builder's own split - this phase (concurrent, network) from
        // the loop that follows it (the title backfill lives in the rest).
        val sourceDatesStartedAtMs = SystemClock.elapsedRealtime()
        val sourceDatesForItems = sourceDatesByParent
            ?: loadSourceAirDates(items).also { upcomingBuildStats?.sourceDatesMs =
                SystemClock.elapsedRealtime() - sourceDatesStartedAtMs
            }

        for (item in items) {
            val air = item.nextEpisodeAir
            val parentId = item.parentId?.takeIf { it.isNotBlank() } ?: continue
            val parentType = item.parentType?.takeIf { it.isNotBlank() } ?: continue

            val sourceDates = sourceDatesForItems[parentId].orEmpty()
            // F1: TVmaze may SUPPLY the next episode when TMDB has none to
            // name. TMDB lags on shows it has not added the episode to yet
            // (Universal Basic Guys S3: the listing held 6, the declared count
            // was 6, next_episode_to_air was null - while the next two episodes
            // had dates) and the rail used to drop the show for that silence,
            // because the correction below could only ever override a date
            // TMDB already had. [AirDateCorrection.nextAiring] is the same
            // picker the stale-date branch below already uses: the earliest
            // episode dated today or later, or null when the source has nothing
            // ahead either - which is still the drop, exactly as before.
            //
            // Fired HERE, at the one place the air date is read, so all three
            // legs that feed this builder get it. Deliberately not in
            // repairCaughtUpAirDates: that leg derives from TMDB's detail and
            // season list (both stale for this show) and its contract is that
            // it never invents an episode.
            val fallback = if (air == null) {
                AirDateCorrection.nextAiring(sourceDates, today)
            } else {
                null
            }
            if (air == null && fallback == null) {
                // The drop that used to be silent, and the reason three logcat
                // dumps of a broken rail contained no UPCOMING_DIAG line about
                // it: by the time an item reaches here the repair has already
                // run, so a null air now means the derivation could not run or
                // found nothing. Its PRESENCE says that; its absence, for a show
                // the viewer expected, says the show never reached this build.
                if (UPCOMING_DIAGNOSTICS && diag) {
                    // `SnullEnull` on the 17:28 paste is what a null episode
                    // prints, and nineteen such lines said nothing (2026-12-13):
                    // a candidate with no episode named is the COMMON case here
                    // - the tracker feed carries shows, not episodes - so the
                    // line drops the pair instead of printing Kotlin's null.
                    val episodeText =
                        item.season?.let { season ->
                            item.episode?.let { episode -> " S${season}E$episode" }
                        }.orEmpty()
                    val droppedLine =
                        "dropped: no next air for '${item.parentId}'$episodeText"

                    Log.d("UPCOMING_DIAG", droppedLine)
                    UpcomingDiagTrace.note(droppedLine)
                }
                continue
            }
            if (fallback != null && UPCOMING_DIAGNOSTICS && diag) {
                // F3: the fallback fired, and for which episode - the drop line
                // above stays for the still-undated case, so a paste can tell a
                // show the source rescued from one it could not date at all.
                val fallbackLine =
                    "fallback air TVmaze for '$parentId' " +
                        "S${fallback.season}E${fallback.episode} ${fallback.airDate}"

                Log.d("UPCOMING_DIAG", fallbackLine)
                UpcomingDiagTrace.note(fallbackLine)
            }
            var season = air?.seasonNumber ?: fallback?.season ?: continue
            var episode = air?.episodeNumber ?: fallback?.episode ?: continue

            // F1: the same correction as before, with one difference that is
            // now load-bearing. The primary is TMDB's date only when TMDB named
            // the episode; for a fallback item there is no primary, which
            // correctAirDate already answers with the secondary unchanged. The
            // secondary is the source's date for the episode in hand, which for
            // a fallback is the very entry nextAiring picked.
            var airDateText = AirDateCorrection.correctAirDate(
                primary = air?.airDate,
                secondary = sourceDates[
                    AirDateCorrection.episodeKey(season, episode)
                ],
                today = today
            )
            var epochMs = parseTmdbAirDate(airDateText) ?: continue

            if (epochMs < startOfToday && sourceDates.isNotEmpty()) {
                // The episode TMDB still calls "next" has already aired, so its
                // date was stale. The show's real next episode is the earliest
                // one the second source has ahead of today; when it has none,
                // the show has nothing upcoming and belongs in Continue
                // Watching instead.
                val replacement =
                    AirDateCorrection.nextAiring(sourceDates, today) ?: continue
                season = replacement.season
                episode = replacement.episode
                airDateText = replacement.airDate
                epochMs = parseTmdbAirDate(replacement.airDate) ?: continue
            }

            // Air dates carry no time (midnight), so compare against the
            // start of today: an episode airing later today still shows
            // (labeled "Today"); anything before today has aired.
            if (epochMs < startOfToday) continue

            val airLabel = formatAirDateLabel(airDateText)
            val airFull = AirDateCorrection.parse(airDateText)
                ?.format(DateFormats.AIR_DATE)
                ?: ""

            rows.add(
                item to UpcomingEpisode(
                    id = "upcoming:$parentId:s$season:e$episode",
                    parentId = parentId,
                    parentType = parentType,
                    title = item.title,
                    poster = item.poster,
                    backdrop = item.backdrop,
                    season = season,
                    episode = episode,
                    airDateEpochMs = epochMs,
                    airDateLabel = airLabel,
                    // TMDB's next_episode_to_air summary sometimes ships
                    // without a title even when the season detail HAS one;
                    // backfill from the cached season episodes before
                    // giving up (Simkl tracks watched state, it has no
                    // unaired-episode metadata, so TMDB is the only source).
                    // The card may now name an episode later than TMDB's
                    // next_episode_to_air (see the replacement above), so
                    // TMDB's own title only applies while the episode is still
                    // the one it pointed at - and only when TMDB pointed at one
                    // at all: a fallback row has no TMDB episode to name, and
                    // the TVmaze date carries no title, so the card falls back
                    // to the season-detail lookup or the plain S·E line.
                    episodeTitle = air?.name
                        ?.takeIf {
                            it.isNotBlank() && episode == air?.episodeNumber
                        }
                        ?: fallbackUpcomingEpisodeTitle(
                            tmdbId = item.tmdbId,
                            season = season,
                            episode = episode,
                            imdbId = parentId
                        ),
                    // Always populated — render sites de-dupe against
                    // [airDateLabel] where both would say the same thing
                    // (hero). The Upcoming card needs the absolute date even
                    // when the label IS the date, because NEW SEASON cards
                    // replace the label chip with "NEW SEASON".
                    airDateFull = airFull,
                    isSeasonPremiere = episode == 1
                )
            )
        }

        // ONE row per show: a show has exactly one next unaired episode, so a
        // second row for it is the duplicate the rail was showing.
        return selectUpcomingPerShow(rows).sortedBy { it.airDateEpochMs }
    }

    /**
     * Backfills a missing next-episode title from the TMDB season detail
     * (memory/disk cached). Returns null when anything is unavailable so
     * the card just renders the S·E line.
     */
    private suspend fun fallbackUpcomingEpisodeTitle(
        tmdbId: Int?,
        season: Int,
        episode: Int,
        imdbId: String
    ): String? {
        if (tmdbId == null || tmdbId <= 0) return null
        return runCatchingCancellable {
            tmdbRepository.getSeasonEpisodes(tmdbId, season, imdbId)
                .firstOrNull { it.episodeNumber == episode }
                ?.name
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /**
     * Second-source air dates for the shows on the rail that still need one,
     * keyed by the parent id the rail's items already carry, in the
     * `"season:episode"` shape [AirDateCorrection] expects.
     *
     * "Need one" is [sourceCanStillChange]: TMDB is silent about the next
     * episode, or its date is close enough to today that the source could prove
     * it already aired. Asking for the whole rail was the sixteen-second phase
     * in the 2026-12-03 16:39 paste and mostly a rate-limited no-op.
     *
     * Fails open per show: a show the source doesn't know - or a lookup that
     * fails - simply has no entry, and the rail then uses TMDB's own date. The
     * lookups run concurrently because the rail waits on this before it can
     * render; the repository rate-limits them.
     */
    private suspend fun loadSourceAirDates(
        items: List<UpNextItem>
    ): Map<String, Map<String, String>> {
        val targets = LinkedHashMap<String, String>()
        val today = LocalDate.now(ZoneId.systemDefault())

        for (item in items) {
            // F2: a null-air item is a TARGET, not a skip. It cannot be
            // corrected (there is nothing to correct), but it is exactly the
            // case this map exists to rescue: buildUpcomingSchedule asks it for
            // the show's next source date when TMDB has none. Skipping these
            // was what made the fallback unreachable - the machinery was there,
            // the set it ran on never included the items that needed it.
            val parentId =
                item.parentId?.takeIf { it.isNotBlank() } ?: continue
            // F4 (2026-12-03): only the shows whose row this source can still
            // change. The pass used to ask for EVERY item on the rail - 373 of
            // them in the 16:39 paste - and the source answers at most about
            // twenty requests per ten seconds, so a full pass was mostly 429s:
            // `sourceDates=16005ms` on the home build, `tvmaze=754` calls, and
            // the failures are not written to disk, so the next session paid
            // the same sixteen seconds again. The rail only needs a date when
            // TMDB is silent (the fallback) or when TMDB's date could already
            // be stale (the correction) - see [sourceCanStillChange].
            if (!sourceCanStillChange(item, today)) continue
            if (targets.containsKey(parentId)) continue

            // The source is looked up by IMDB id; a "tmdb:<n>" parent has to
            // be resolved, which the resolution table caches.
            val imdbId = parentId
                .takeIf { it.startsWith("tt", ignoreCase = true) }
                ?: item.tmdbId?.let { tmdbId ->
                    runCatchingCancellable {
                        tmdbRepository.resolveImdbId(
                            tmdbId,
                            item.parentType ?: "series"
                        )
                    }.getOrNull()
                }
                ?: continue

            targets[parentId] = imdbId
        }

        if (targets.isEmpty()) return emptyMap()

        // The narrowing's own receipt: the next paste says how much of the rail
        // still needs a second source, which is the number this change is
        // judged by (`sourceDates=` alone cannot tell a fast pass from a small
        // one). Gated and twinned like every other line here.
        if (UPCOMING_DIAGNOSTICS) {
            val sourceScopeLine =
                "source dates: ${targets.size} of ${items.size} shows need the second source"

            Log.d("UPCOMING_DIAG", sourceScopeLine)
            UpcomingDiagTrace.note(sourceScopeLine)
        }

        val resolved =
            java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()
        coroutineScope {
            targets.map { (parentId, imdbId) ->
                async {
                    resolved[parentId] =
                        airDateRepository.episodeAirDates(imdbId)
                }
            }.awaitAll()
        }
        return resolved
    }



    /**
     * Whether [item]'s row can still be changed by the second source.
     *
     * The rail uses those dates in exactly two places, and this is both of
     * them: the builder asks for a date when TMDB names no next episode
     * ([AirDateCorrection.nextAiring]), and it overrides TMDB's date when the
     * source says that episode has already aired ([AirDateCorrection.
     * correctAirDate] - a date TMDB calls future that is really past). So:
     *
     *  - no next-episode air at all, or no season/episode number, or no
     *    parseable date: the source is the only thing that could supply one.
     *  - a date at or before today: the stale-date correction is live.
     *  - a date inside [SECOND_SOURCE_WINDOW_DAYS]: the wrong-future correction
     *    is live. The reported slip (American Horror Story's premiere listed a
     *    week late) is what this window exists for, and a date that far out is
     *    simply not a candidate for "it already aired" - which is why the far
     *    tail of the rail is skipped rather than asked about.
     *  - anything further out: TMDB's own answer stands, unchanged.
     *
     * Skipping costs nothing the rail can see: a show with no entry in the map
     * is passed to [AirDateCorrection.correctAirDate] with a null secondary,
     * and that returns TMDB's date unchanged.
     */
    private fun sourceCanStillChange(
        item: UpNextItem,
        today: LocalDate
    ): Boolean {
        val air = item.nextEpisodeAir ?: return true
        if (air.seasonNumber == null || air.episodeNumber == null) return true
        val date = AirDateCorrection.parse(air.airDate) ?: return true
        return !date.isAfter(today.plusDays(SECOND_SOURCE_WINDOW_DAYS))
    }

    /**
     * Instant Continue Watching seed: publish a lightweight snapshot built
     * ONLY from the local watch-history rows (no TMDB enrichment, no Simkl
     * round-trip) so the rail renders the moment Home composes. The full
     * observeUpNext pipeline later replaces this with enriched cards.
     */
    private suspend fun publishInstantUpNextSnapshot() {
        // The init seed is a load of its own for the trace: on a device that
        // never gets as far as the enriched pass, this line is the whole story.
        beginCwBuild()
        val history = try {
            watchHistoryRepository.getContinueWatchingParentsSnapshot()
        } catch (e: Exception) {
            Log.w("HOME_UPNEXT", "Instant up-next snapshot failed", e)
            return
        }
        seedUpNextFromHistory(history, source = "instant")
    }

    /**
     * Puts the history rows on the rail as they are, with no enrichment.
     *
     * Called from TWO places since the CW-load spec (2026-11-24, F2): the init
     * launch that seeds before Home composes, and the top of each upNext pass.
     *
     * The second caller is the fix. The enriched pass awaits one TMDB lookup per
     * resume row (`localItems`, six permits) before its first publish, and the
     * init seed was the only thing on screen in the meantime - a seed that ran
     * once, before the history DB had necessarily answered, and that does
     * nothing at all once any list is published. On a cold entry with a cold
     * TMDB cache those two together are the rail that paints in a second or not
     * for minutes, which is the field report in one sentence: warm cache, the
     * enriched pass is quick; cold cache under a Home whose own 108 art lookups
     * are already queued, the rail waits for the enrichment with nothing to show.
     *
     * Publishing here costs one history read this pass already did. It never
     * clobbers a list that is on screen - only an empty rail is seeded - so the
     * enriched cards, the tracker arrivals and every later publish replace it
     * normally, and [applyContinueWatchingDismissals] still removes a hidden
     * title from the seed exactly as it does from them.
     */
    private suspend fun seedUpNextFromHistory(
        history: List<com.kennyb1201.kbstream.data.history.WatchHistoryEntity>,
        source: String,
        completedRowsSnapshot: Result<List<CompletedSeriesRow>>? = null
    ) {
        // A resume row a later watched episode has overtaken is stale and
        // must not seed the rail (see supersededResumeRowIds).
        val visibleHistory =
            dropSupersededResumeRows(history, completedRowsSnapshot)

        if (visibleHistory.isEmpty()) return

        // The card itself is [instantContinueWatchingItem]: the widget's
        // background rebuild builds its rows with the same function (spec
        // 2026-11-16, F1), so the rail and the widget cannot disagree about
        // what a history row looks like.
        val items = visibleHistory.mapNotNull(::instantContinueWatchingItem)

        // Only seed when nothing is showing yet (cold start / fresh entry);
        // never clobber a live enriched list with the raw snapshot.
        if (_upNext.value.isEmpty()) {
            val seeded = applyContinueWatchingDismissals(
                dedupeAndSortUpNext(
                    collapseInstantSnapshotItems(items)
                ),
                completedRowsSnapshot = completedRowsSnapshot
            )
            _upNext.value = seeded
            noteCwPublished(seeded, source = source)
        }
    }

    // ── The CW load's trace (spec 2026-11-24, F1) ────────────────────────────

    /**
     * Starts the clock for one upNext pass, and clears the last pass's verdicts.
     *
     * One pass is one load: the history read, its enrichment, the tracker
     * arrivals, and everything the rail does with them until the next emission.
     */
    private fun beginCwBuild() {
        // A new pass closes the marquee gate: the frames from here until the art
        // settles are the saturated ones (spec 2026-11-30).
        _cwSettled.value = false
        cwBuildId += 1
        cwBuildStartedAtMs = android.os.SystemClock.elapsedRealtime()
        cwFirstPublishArt = -1
        cwFirstPaintNoted = false
        cwComposedNoted = false
        cwSettledNoted = false
        cwFirstPublishAtMs = -1L
        cwComposedAtMs = -1L
        cwSettleWatchdog?.cancel()
        cwSettleWatchdog = null
        // The carried-card verdicts and their counts belong to the pass that
        // reached them (spec 2026-12-10, F2/F4): a new build's slot may hold
        // different cards, so neither can be inherited.
        cwProvisionalHolds = null
        cwHeldProvisionalAdvance.clear()
    }

    /** The cards whose art the rail can actually draw (the card's own rule). */
    private fun cwCardsWithArt(items: List<UpNextItem>): Int =
        items.count { item -> upNextCardHasArt(item) }

    /**
     * Records one rail publish for the current load - and, the first time every
     * card has art, the moment the rail settled.
     *
     * `art=` is the number of cards that carry a drawable URL, the count the
     * report asks for: a build that publishes 7 cards with `art=2` is a rail of
     * placeholders, not a rail that never loaded, and the two want different
     * fixes. When the list is still short of art, a watchdog records the
     * timeout instead of leaving the paste silent - "never settled" has to be a
     * fact in the report, not the absence of one.
     */
    /**
     * A publish the rail refused because nothing it draws changed (spec
     * 2026-12-08, F2).
     *
     * Said out loud rather than dropped in silence: without the line a paste
     * cannot tell "the rail stopped republishing" (the fix) from "no pass ran"
     * (a regression), and the late +40 s/+68 s publishes this round removes would
     * simply vanish from the record.
     */
    private fun noteCwPublishSkipped(cards: Int) {
        val buildId = cwBuildId
        if (buildId == 0L) return
        CwLoadTrace.note(
            buildId,
            android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs,
            "publish skipped cards=$cards (identical)"
        )
    }

    private fun noteCwPublished(
        items: List<UpNextItem>,
        source: String,
        /** What this publish changes, for the line below. Empty keeps the old text. */
        change: String = ""
    ) {
        val buildId = cwBuildId
        if (buildId == 0L) return
        val withArt = cwCardsWithArt(items)
        // F5 (spec 2026-11-26): a build publishes SEVERAL times now - the first
        // landing, then one per batch - so `home.cwPublish` must be the FIRST
        // publish or the paste's headline would report the last batch and read
        // as a pass that never improved. The first publish is the number the
        // spec's acceptance asks for ("cwPublish (first enriched publish)
        // within ~2s of the seed"); every later one is a `cwload:` line below.
        val firstPublish = cwFirstPublishArt < 0
        val publishedAtMs = android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs
        if (firstPublish) {
            cwFirstPublishArt = withArt
            cwFirstPublishAtMs = publishedAtMs
        }
        // The spec's own label, on the pinned `home.*` line as well: the paste's
        // headline for one load is `home.cwPublish` / `home.cwFirstPaint` /
        // `home.cwArtSettled`, and the `cwload:` lines below carry the per-build
        // detail the latest-value-per-label view cannot.
        if (firstPublish) {
            PerfTrace.record(
                "home.cwPublish",
                android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs
            )
        }
        PerfTrace.recordCount("home.cwCards", items.size.toLong())
        CwLoadTrace.note(
            buildId,
            publishedAtMs,
            // [source] is the leg that caused this publish now (spec 2026-12-11,
            // F3): `publish`, `advance`, `feed:TRAKT`, `local` - so a late
            // +72s/+82s publish names its feed instead of needing inference.
            "$source cards=${items.size} art=$withArt" +
                cwPositionSuffix(cwFacts) +
                if (change.isBlank()) "" else " changed=$change"
        )
        if (items.isNotEmpty() && withArt >= items.size) {
            noteCwSettled(buildId, items.size, withArt, timedOut = false)
            return
        }
        if (items.isEmpty()) {
            // No cards to wait for: open the gate now, or a Home with an empty
            // rail would hold its marquees for the life of the session.
            _cwSettled.value = true
            return
        }
        if (cwSettledNoted) return
        // Restart the window: the last publish is what the rail is waiting on.
        cwSettleWatchdog?.cancel()
        cwSettleWatchdog = viewModelScope.launch {
            delay(CW_ART_SETTLE_MS)
            noteCwSettled(
                buildId = buildId,
                cards = items.size,
                withArt = withArt,
                timedOut = true
            )
        }
    }

    private fun noteCwSettled(
        buildId: Long,
        cards: Int,
        withArt: Int,
        timedOut: Boolean
    ) {
        if (cwSettledNoted || buildId != cwBuildId) return
        cwSettledNoted = true
        // Art is complete or the watchdog timed out: either way the rail has
        // stopped loading, so the frames can carry a marquee again.
        _cwSettled.value = true
        cwSettleWatchdog?.cancel()
        cwSettleWatchdog = null
        val late = withArt - cwFirstPublishArt.coerceAtLeast(0)
        PerfTrace.record(
            "home.cwArtSettled",
            android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs
        )
        PerfTrace.recordCount("home.cwArtCards", withArt.toLong())
        CwLoadTrace.note(
            buildId,
            android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs,
            if (timedOut) {
                "artTimeout cards=$cards art=$withArt late=$late"
            } else {
                "settled cards=$cards art=$withArt late=$late"
            }
        )
    }

    /**
     * The rail COMPOSED for the first time in this load, before it painted.
     *
     * [noteContinueWatchingFirstPaint] says when the rail had a card to draw and
     * was drawn; this says when the composable first ran at all. The distance
     * between the two is the whole question the 0.9.654 `home.cwFirstPaint
     * total=100185ms` leaves open: a rail that composed at 2s and painted at
     * 100s was starved of frames, and one that composed at 100s was never handed
     * to the screen - and those are fixed in different places.
     *
     * Recorded once per load, from the rail's own entry into composition, so it
     * cannot be confused with a later recomposition of the same rail.
     */
    fun noteContinueWatchingComposed(facts: CwComposeFacts = cwFacts) {
        val buildId = cwBuildId
        if (buildId == 0L || cwComposedNoted) return
        cwComposedNoted = true
        cwFacts = facts
        val atMs = android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs
        cwComposedAtMs = atMs
        // Only a rail the viewer can SEE is a latency this app owns
        // (2026-12-13). A below-fold rail composes when the viewer scrolls to
        // it, which can be a minute later: the 17:28 paste reads
        // `home.cwComposed=57654ms` / `home.cwRepaint=57655ms` as the two
        // slowest spans of the session, and both are timestamps on a build's
        // clock, with `railComposed ... sinceHomeEntry=+586ms` beside them
        // saying the rail composed 0.6 s after Home came back to the front.
        // Recording them made the slowest list name idle time instead of work.
        if (facts.visible) PerfTrace.record("home.cwComposed", atMs)
        // The line the 6898 paste could not produce (spec 2026-12-11, F1): where
        // this rail sat when it composed, so "below the window" and "starved of
        // frames" are different words in the record.
        CwLoadTrace.note(buildId, atMs, "railComposed cards=${_upNext.value.size}")
        CwComposeTrace.note(
            buildId,
            atMs,
            cwComposeLine(
                event = "compose",
                facts = facts,
                cards = _upNext.value.size,
                publishToComposeMs =
                    if (cwFirstPublishAtMs < 0L) -1L else atMs - cwFirstPublishAtMs
            )
        )
    }

    /**
     * The screen's newest position facts, for the publish line (spec
     * 2026-12-11, F1).
     *
     * The publish happens here and the rail's index lives in the composition, so
     * the screen hands over what it knows whenever the merge or the viewport
     * changes. Nothing composes on it: it is only read when a line is built.
     */
    fun noteCwComposeFacts(facts: CwComposeFacts) {
        cwFacts = facts
    }

    /**
     * The rail's first paint, reported by the composition that draws it.
     *
     * One line per load, and only when it landed with cards: a rail that never
     * composed leaves no `firstPaint` behind, which is exactly the "sometimes it
     * never loads" case the report could not see before.
     *
     * @see noteContinueWatchingComposed for the other end of that distance.
     */
    fun noteContinueWatchingFirstPaint(
        cardCount: Int,
        withArt: Int,
        facts: CwComposeFacts = cwFacts
    ) {
        val buildId = cwBuildId
        if (buildId == 0L || cwFirstPaintNoted || cardCount == 0) return
        cwFirstPaintNoted = true
        cwFacts = facts
        val atMs = android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs
        // A paint after an earlier build already painted this rail is a REPAINT
        // (spec 2026-12-11, F2): the pass's clock restarted at zero, so reporting
        // it as `home.cwFirstPaint` would put back the very 44-second number the
        // 6898 paste was read as. `home.cwFirstPaint` therefore means "this
        // process's first draw of the rail", once, and every later entry to Home
        // is its own line.
        if (cwEverPainted) {
            // Same rule as `home.cwComposed`: a repaint of a rail the viewer is
            // not looking at measures when they looked, not how fast the app is
            // (2026-12-13).
            if (facts.visible) PerfTrace.record("home.cwRepaint", atMs)
            CwLoadTrace.note(buildId, atMs, "repaint cards=$cardCount art=$withArt")
            CwComposeTrace.note(
                buildId,
                atMs,
                cwComposeLine(
                    event = "repaint",
                    facts = facts,
                    cards = cardCount,
                    composeToPaintMs =
                        if (cwComposedAtMs < 0L) -1L else atMs - cwComposedAtMs
                )
            )
            return
        }
        cwEverPainted = true
        PerfTrace.record("home.cwFirstPaint", atMs)
        CwLoadTrace.note(buildId, atMs, "firstPaint cards=$cardCount art=$withArt")
        CwComposeTrace.note(
            buildId,
            atMs,
            cwComposeLine(
                event = "paint",
                facts = facts,
                cards = cardCount,
                publishToComposeMs =
                    if (cwFirstPublishAtMs < 0L) -1L else atMs - cwFirstPublishAtMs,
                composeToPaintMs =
                    if (cwComposedAtMs < 0L) -1L else atMs - cwComposedAtMs
            )
        )
    }

    /**
     * The seed decision for one CW pass (spec 2026-11-29, F3).
     *
     * One `cwload:` line per pass, naming the profile it was resolved for, whether
     * that is the profile the rail's tracker cards were built for, and the seed
     * split across the feed slots the arrivals sort them into. Counts come from
     * the seed list already in hand - no extra read - and the `nextup:` slot is
     * counted by id prefix first, exactly as [ContinueWatchingArrivals] sorts it.
     */
    private fun noteCwSeed(
        seedCards: List<UpNextItem>,
        passProfileId: String?
    ) {
        val bySource = HashMap<ResumeSource, Int>()
        var advance = 0
        seedCards.forEach { card ->
            if (isLocalAdvanceCard(card)) {
                advance += 1
                return@forEach
            }
            bySource[card.resumeSource] = (bySource[card.resumeSource] ?: 0) + 1
        }
        CwLoadTrace.note(
            cwBuildId,
            android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs,
            "seed profile=${passProfileId ?: "legacy"} " +
                "match=${upNextTrackerProfileId == passProfileId} " +
                "simkl=${bySource[ResumeSource.SIMKL] ?: 0} " +
                "mdblist=${bySource[ResumeSource.MDBLIST] ?: 0} " +
                "trakt=${bySource[ResumeSource.TRAKT] ?: 0} " +
                "bingecat=${bySource[ResumeSource.BINGECAT] ?: 0} " +
                "anilist=${bySource[ResumeSource.ANILIST] ?: 0} " +
                "kitsu=${bySource[ResumeSource.KITSU] ?: 0} " +
                "mal=${bySource[ResumeSource.MAL] ?: 0} " +
                "nextup=$advance"
        )
    }

    /**
     * Tracker-backed cards from the currently displayed rail (historyRowId is
     * null exactly for items built from a tracker feed). During a refresh
     * the local-first publish used to REPLACE the whole list, so every
     * Simkl card vanished for the seconds-to-minutes the slow Simkl+TMDB
     * re-merge needed after the watched-state caches were cleared on
     * resume. Carrying them over keeps the rail stable: full list -> full
     * list (locally refreshed) -> full list (enriched merge).
     *
     * Only for a SAME-profile pass (spec 2026-11-29, F2). The cards on the rail
     * carry no profile, so this cannot tell whose they are from the list itself;
     * [upNextTrackerProfileId] can. A pass resolved for a different profile is
     * handed nothing, which is what stops a switch's new pass seeding its feed
     * slots from the rail the outgoing profile left behind - and, because a
     * Failed feed preserves whatever it was seeded with, from preserving it
     * indefinitely. The carryover the seed exists for is unchanged: a refresh
     * pass sees its own profile and seeds as it always did.
     */
    private fun previousSimklUpNextItems(
        passProfileId: String?
    ): List<UpNextItem> =
        if (upNextTrackerProfileId == passProfileId) {
            _upNext.value.filter { it.historyRowId == null }
        } else {
            emptyList()
        }

    /**
     * Puts one rail snapshot on screen, and warms hero art for it.
     *
     * The rail now publishes once per tracker arrival (see
     * [ContinueWatchingArrivals]), so an unchanged snapshot is skipped: a feed
     * answering with nothing would otherwise republish the same list and walk
     * the prefetch again for cards that are already warm.
     *
     * Hero art is warmed for the resume rows too: their previews often carry
     * only a poster, so without a prefetch the hero flashes the poster as a
     * zoomed backdrop when the user scrolls up.
     */
    private fun publishUpNext(
        items: List<UpNextItem>,
        passProfileId: String?,
        /** The leg that caused this publish, for the `cwload:` line (F3). */
        source: String = "publish"
    ) {
        // Identical-publish suppression on the DRAWN card (spec 2026-12-08, F2).
        //
        // `items != _upNext.value` was already here, but the list is compared as
        // a data class that carries the ordering clock: a rebuild that re-stamps
        // the same 135 cards in the same order produced a list that was not
        // equal, so the rail republished - and every republish re-ran the marker
        // pass and the art warm behind it (the paste's `publish cards=135` at
        // +40 s and +68 s). Nothing the viewer can see changed either time.
        val previousItems = _upNext.value
        val previousCards = CwCardFingerprint.of(previousItems)
        val nextCards = CwCardFingerprint.of(items)
        if (nextCards == previousCards) {
            noteCwPublishSkipped(previousItems.size)
            return
        }

        // F3 (spec 2026-12-15): name every card an advance/feed publish drops
        // before the new list takes its place (the trace is read from pastes).
        noteCwPublishRemovals(previousItems, items, source)

        _upNext.value = items

        // Which profile the tracker cards now on the rail were built for (spec
        // 2026-11-29, F2). Stamped on every actual assignment, so the next
        // pass can tell "these are mine, carry them" from "these belong to the
        // profile the user just left, drop them".
        upNextTrackerProfileId = passProfileId

        // The load's own timeline (spec 2026-11-24, F1): one line per publish, so
        // the paste can tell a rail that published from one that never did, and
        // a publish with art from one without.
        noteCwPublished(
            items,
            source = source,
            // Every publish names what changed it (spec 2026-12-08): a late one
            // (+40 s, +68 s) is then readable from the paste instead of being an
            // unexplained second publish of the same rail.
            change = CwCardFingerprint.change(previousItems, items)
        )

        publishContinueWatchingWidgetSnapshot(items)

        prefetchHeroArt(
            items.mapNotNull { up ->
                up.parentId?.let { parentId ->
                    MetaPreview(
                        id = parentId,
                        type = up.parentType ?: "movie",
                        name = up.title,
                        poster = up.poster,
                        background = up.backdrop,
                        logo = up.clearLogo
                    )
                }
            }
        )
    }

    /**
     * A STORED episode stream id, re-rooted under the root this show's verified
     * TMDB record says the add-ons know it by (see
     * [rerootedEpisodeStreamId] for why the rail may not hand a history row's
     * own id on as-is).
     *
     * [tmdbId] is the show's TMDB id, which the card's own resolution has
     * already resolved - it is what filled in the episode titles, ratings and
     * stills - so the lookup inside this is a memory- or disk-cache read in
     * every ordinary case, and a network round trip only on a cold first use of
     * a title nothing has resolved yet. The type is "series" because only an id
     * that parses as a `season:episode` request reaches the lookup at all.
     *
     * Nothing is rewritten when the resolution cannot answer (no API key, an
     * offline device, a show TMDB has no record for): [TmdbRepository.streamRootIdFor]
     * answers the stored root there, and the id the caller already had stands -
     * the same rule every other reader of that resolver follows.
     */
    private suspend fun rerootStoredStreamId(
        storedStreamId: String?,
        tmdbId: Int?
    ): String? {
        val stored =
            storedStreamId
                ?.takeIf { it.isNotBlank() }
                ?: return storedStreamId

        val storedRoot =
            EpisodeMatch.seriesRootFrom(stored)
                ?: return storedStreamId

        val resolvedRoot =
            tmdbRepository.streamRootIdFor(
                routeId = storedRoot,
                tmdbId = tmdbId,
                type = "series"
            )

        return rerootedEpisodeStreamId(stored, resolvedRoot)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    /**
     * The Continue Watching rail's one publisher.
     *
     * F2 of the CW-load spec (2026-11-24) asked where this publishes from, and
     * the answer is checked at the call sites rather than assumed:
     *
     *  - NOT inside `railsRefreshMutex`: this pass is started from [init] and owns
     *    its own flow, so neither the rail build nor the fan-out it holds the lock
     *    across can delay a publish.
     *  - NOT waiting on the catalog fan-out, the pinned refine or the landscape
     *    art queue: this pass reads no rail, no art and no catalog.
     *  - BUT its first ENRICHED publish did await `localItems` - one TMDB lookup
     *    per resume row, six at a time - before `arrivals.publishLocal()`, and
     *    those lookups share the repository and the host with Home's own ~108 art
     *    lookups. That gate, and not the mutex, is what held the rail: the seed at
     *    the top of the pass is the fix (see [seedUpNextFromHistory]), and the
     *    per-row cap below bounds what a single lookup can cost the rail.
     */
    private suspend fun awaitPlaybackIdle(maxWaitMs: Long) {
        if (!PlaybackPresence.isActive) return
        withTimeoutOrNull(maxWaitMs) {
            PlaybackPresence.active.filter { !it }.first()
        }
    }

    private fun observeUpNext() {

        viewModelScope.launch {

            // Key the subscription on active-profile + refresh trigger, and
            // RE-RESOLVE the Room flow every cycle (flatMapLatest): a Room
            // flow is bound to the DB instance it was created from, so the
            // old captured-Flow design kept listening to the previous
            // profile's closed database after a switch / first-profile
            // creation. Re-subscribing picks up the active profile's DB -
            // including cloud rows pulled by SupabaseSync.onProfileSwitched.
            var lastAppliedFingerprint: CwMergeFingerprint? = null
            combine(
                com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile,
                _refreshTrigger
            ) { profile, trigger -> profile?.id to trigger }
                .flatMapLatest { (passProfileId, trigger) ->
                    // Resolution and rows travel together (spec 2026-11-29, F2).
                    // The id is the one the flow was re-subscribed FOR, not a
                    // fresh read of the manager: a later switch must not make
                    // this pass's rows look like they belong to the profile
                    // that has just become active.
                    combine(
                        watchHistoryRepository.continueWatchingParentsFlow(),
                        watchHistoryRepository.completedStampFlow()
                    ) { rows, stamp ->
                        cwMergeFingerprint(passProfileId, trigger, rows, stamp)
                    }
                }
                .onEach { CwLoadTrace.noteSeen() }
                .distinctUntilChanged()
                .onEach { CwLoadTrace.noteChanged() }
                .debounce(UP_NEXT_DEBOUNCE_MS)
                .collectLatest { fingerprint ->
                    val passProfileId = fingerprint.profileId
                    val rawHistory = fingerprint.rows
                    if (!cwHoldBypass(lastAppliedFingerprint, fingerprint)) {
                        val holdStartedMs =
                            android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs
                        awaitPlaybackIdle(CW_PLAYER_HOLD_MAX_MS)
                        walkQuiet.awaitQuiet()
                        val heldForMs =
                            (android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs) -
                                holdStartedMs
                        if (heldForMs > 0L) CwLoadTrace.noteHeld(heldForMs)
                    }
                    lastAppliedFingerprint = fingerprint

                    // F7 step 1 (spec 2026-12-16): one completed-rows snapshot
                    // per merge cycle, handed to every consumer below. The
                    // consumers used to each issue SELECT * of the same ~2,595
                    // rows inside one merge.
                    val completedRowsSnapshot =
                        runCatchingCancellable { historyDao.getCompletedSeriesRows() }

                    // Continue Watching follows the furthest point watched:
                    // drop in-progress rows a later completed episode has
                    // overtaken (see supersededResumeRowIds). They would
                    // otherwise win the rail and strand the show on an
                    // abandoned episode.
                    val history =
                        dropSupersededResumeRows(rawHistory, completedRowsSnapshot)

                    // The hidden-titles filter's name leg (see
                    // upNextHiddenIdentity): published from the same rows the
                    // cards are built from, so a card that arrived without a
                    // show title still has the show's name to be matched by.
                    publishContinueWatchingShowNames(rawHistory)

                    val requestVersion =
                        nextUpNextRequestVersion()

                    // One load, one timeline (spec 2026-11-24, F1).
                    beginCwBuild()

                    // PAINT FIRST (spec 2026-11-24, F2): the rows this pass has
                    // just read go on the rail as they are, before the enrichment
                    // below asks TMDB for one lookup per row. The enriched cards
                    // publish over them the moment they land, and the tracker
                    // arrivals after that; this only ever fills an EMPTY rail.
                    if (isLatestUpNextRequest(requestVersion)) {
                        seedUpNextFromHistory(history, source = "seed", completedRowsSnapshot = completedRowsSnapshot)
                    }

                    try {

                    val lookupSemaphore =
                        Semaphore(MAX_CONCURRENT_UP_NEXT_LOOKUPS)

                    // Shows this pass proves are finished locally, in the
                    // rail's own identity vocabulary. Tracked so a tracker
                    // card for one of them can be dropped below without
                    // waiting on the tracker feed to catch up.
                    //
                    // Keyed by each of the show's keys and carrying the
                    // furthest episode the pass proved watched (Slice B), so
                    // the filter can tell "the card points at the episode
                    // just finished" from "the card points at the new one".
                    //
                    // A synchronized wrapper rather than a concurrent map:
                    // it is only written and emptiness-checked here - never
                    // iterated while its concurrent writers are still
                    // running - so the wrapper (API 1) is sufficient and
                    // keeps a newer collection type out of the app.
                    val locallyFinishedShows: MutableMap<String, LocallyFinishedShow> =
                        java.util.Collections.synchronizedMap(
                            HashMap<String, LocallyFinishedShow>()
                        )

                    fun withoutLocallyFinishedTrackerCards(
                        items: List<UpNextItem>
                    ): List<UpNextItem> =
                        if (locallyFinishedShows.isEmpty()) {
                            items
                        } else {
                            items.filterNot { item ->
                                val dropped = trackerCardLocallyFinished(
                                    item,
                                    locallyFinishedShows
                                )
                                if (dropped) {
                                    // F5 (2026-12-11): the reason this show is not
                                    // on the rail, in one line a paste carries.
                                    // The unmark report had none and four causes
                                    // were indistinguishable.
                                    val show = upNextGroupingKeys(item)
                                        .firstNotNullOfOrNull { key ->
                                            locallyFinishedShows[key]
                                        }
                                    val furthest = show?.furthestWatched
                                    val cardEpisode = item.season?.let { season ->
                                        item.episode?.let { episode -> "S${season}E$episode" }
                                    } ?: "unknown"
                                    CwLoadTrace.noteSkip(
                                        "show=${upNextGroupingKeys(item).firstOrNull() ?: "unknown"} " +
                                            "furthest=" + (
                                                furthest?.let { (s, e) -> "S${s}E$e" }
                                                    ?: "unknown"
                                            ) +
                                            " card=$cardEpisode " +
                                            "keys=${show?.keys?.size ?: 0} " +
                                            "reason=tracker-card-locally-finished"
                                    )
                                }
                                dropped
                            }
                        }

                    // Read once per merge: the authority decides which source's
                    // position wins a title, and a change made mid-merge must
                    // not split one pass in two.
                    //
                    // Built BEFORE the local rows are enriched since
                    // 2026-11-26 (CW load F5): the pass publishes through it
                    // as each row answers, so it cannot wait for the last one.
                    val resumeAuthority =
                        AppPreferences.getResumeAuthority(getApplication())

                    // What the arrivals seed starts from (spec 2026-11-29, F2):
                    // the rail's own tracker cards on a same-profile pass, and
                    // NOTHING when this pass was resolved for another profile.
                    // Captured in a local so the trace below counts exactly what
                    // the arrivals were handed.
                    val seedCards =
                        previousSimklUpNextItems(passProfileId)

                    // The last launch's advance cards (spec 2026-12-02).
                    //
                    // A cold process has no rail to carry, so the 45 cards the
                    // last walk built were unreachable and `walk=+12646ms` held
                    // the full rail back on every launch (13:10 paste: 12 cards
                    // at 1.3s, 54 at 15.4s). The stored set is the same carry
                    // the slot already does within one process, across the
                    // process death a cold start is: seeded here, painted with
                    // the first local publish, replaced wholesale when this
                    // pass's walk answers.
                    //
                    // Only when the rail itself has no advance cards - a warm
                    // pass's own (newer) cards win over the file.
                    val snapshotAdvance =
                        if (seedCards.none { card -> isLocalAdvanceCard(card) }) {
                            LocalNextUpSnapshot.load(
                                getApplication(),
                                passProfileId ?: "legacy"
                            )
                        } else {
                            emptyList()
                        }

                    // ONE publisher for the whole rail: the local cards
                    // first, then each tracker feed the moment it answers
                    // (see ContinueWatchingArrivals). Every publish runs the
                    // same locally-finished filter, merge and dismissals the
                    // single merged publish used, so the contents are the
                    // merged publish's contents - only the timing moved.
                    // The tracker feeds' last-good cards (spec 2026-12-11, F3):
                    // the rail's OWN cards always win, and disk is read only for
                    // a slot this process carries nothing for. That is what makes
                    // a cold pass paint near-final contents instead of growing
                    // 49 -> 108 -> 134 by each tracker's arrival.
                    val seedProfile = passProfileId ?: "legacy"
                    val feedSeeds =
                        TrackerUpNextSeed.feedsNeedingSeed(seedCards)
                            .mapNotNull { feed ->
                                val cards = runCatchingCancellable {
                                    TrackerUpNextSeed.load(getApplication(), seedProfile, feed)
                                }.getOrNull().orEmpty()
                                if (cards.isEmpty()) null else feed to cards
                            }
                            .toMap()
                    // Every leg launches at the top of the pass (F3), so this is
                    // the offset each `cwFeed:` line reports.
                    val trackerLaunchedAtMs =
                        android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs
                    val arrivals =
                        ContinueWatchingArrivals(
                            localCards = emptyList(),
                            resumeAuthority = resumeAuthority,
                            previousTrackerCards = seedCards + snapshotAdvance,
                            locallyFinished = ::withoutLocallyFinishedTrackerCards,
                            dismiss = { items ->
                                applyContinueWatchingDismissals(
                                    items,
                                    completedRowsSnapshot = completedRowsSnapshot
                                )
                            },
                            publish = { items, source ->
                                if (isLatestUpNextRequest(requestVersion)) {
                                    publishUpNext(items, passProfileId, source)
                                }
                            },
                            feedSeeds = feedSeeds,
                            launchedAtMs = trackerLaunchedAtMs.let { at ->
                                TrackerFeed.entries.associateWith { at }
                            },
                            trace = { line ->
                                CwComposeTrace.note(
                                    cwBuildId,
                                    android.os.SystemClock.elapsedRealtime() -
                                        cwBuildStartedAtMs,
                                    line
                                )
                            },
                            saveFeed = { feed, cards ->
                                TrackerUpNextSeed.save(
                                    getApplication(),
                                    seedProfile,
                                    feed,
                                    cards
                                )
                            },
                            nowMs = {
                                android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs
                            }
                        )

                    // F3 (spec 2026-11-29): what this pass was handed and
                    // whether that was its own profile's rail. Without it a
                    // paste cannot tell "seeded empty because the rail was
                    // empty" from "seeded empty because the profile changed" -
                    // and a non-zero count on a switched pass is F2 not taking
                    // effect.
                    noteCwSeed(seedCards + snapshotAdvance, passProfileId)

                    // F5 (spec 2026-11-26): the local slice starts as the seed
                    // - every history row's instant card, in history order - and
                    // each row's enrichment upgrades its card IN PLACE as it
                    // lands. So the rail fills instead of collapsing to the
                    // first answer and growing back, and the seed cards of the
                    // rows still in flight stay where they were.
                    val localProgress =
                        CwLocalProgress(
                            seed = history.mapNotNull { entry ->
                                instantContinueWatchingItem(entry)?.let { card ->
                                    entry.id to card
                                }
                            }
                        )

                    // F5f (spec 2026-11-27): shows whose "X of Y" this pass did
                    // not count. The rows resolve near their own position now,
                    // so a show with no cached totals lands as an enriched card
                    // without counts; the background walk below fills them and
                    // republishes the card once it has. Keyed by TMDB id, so two
                    // rows of one show ask for one walk.
                    val deferredTotals =
                        java.util.Collections.synchronizedMap(
                            LinkedHashMap<Int, PendingShowTotals>()
                        )

                    // Local continue-watching rows are already unfinished resume
                    // rows, including movies that were stopped before completion.
                    //
                    // F5d (spec 2026-11-26): ONE clock for the whole pass.
                    //
                    // The row timing used to be stamped from two bases - raw
                    // `elapsedRealtime()` handed to the helper as `nowMs`, and
                    // build-relative offsets computed here - so every field
                    // that subtracts across them was wrong. The 6403 paste is
                    // what that looks like: `firstLand` read as the device's
                    // 13-day uptime, `permitWaitMs` came out negative and was
                    // coerced to 0 (`permitWaitP95=0ms` was an artifact, not a
                    // real wait), and NEXTUP - opened here, closed by the
                    // helper - was always ~1.13e9 ms and always won `slowest`.
                    //
                    // This is the same anchor the `cwload:` `t=+...ms` offsets
                    // use: ms since the build started. Every stamp in the pass
                    // goes through it, so the bases cannot drift again.
                    val cwClockMs: () -> Long = {
                        android.os.SystemClock.elapsedRealtime() - cwBuildStartedAtMs
                    }

                    // F5c (spec 2026-11-26): the row's own step clock, on the
                    // build's clock like every other `cwload:` field.
                    val rowStepAt: (CwRowTiming, CwRowStep) -> Unit = { timing, step ->
                        localProgress.noteStep(timing, step, cwClockMs())
                    }

                    // F5: this is the pass's own bound (see
                    // [cwLocalItemsIncrementally]). Each row still carries the
                    // 8s F3 timeout inside; the deadline caps the pass, which is
                    // what the 6390 paste's +153s was.
                    //
                    // F5c: and it is measured from HERE - the enrichment
                    // start, after the history read and the seed - not from
                    // beginCwBuild, and it is longer than the row timeout by
                    // UP_NEXT_PASS_DEADLINE_MARGIN_MS. The 6400 paste is why:
                    // rows start ~1.3s in, so an 8s deadline from the build's
                    // start arrived at 6.7s of row time, cancelled the whole
                    // scope before any row's own 8s timeout fired, and the F3
                    // fallback never ran (`landed=0/7 deadlineFired=yes
                    // landedAtDeadline=0`). Ordered this way the row timeout
                    // fires first, the row lands as its seed card, and the
                    // deadline only stops a row whose tail never returns.
                    //
                    // F5 (spec 2026-11-28): the local half of the rail had no
                    // clock of its own, so a cold start's tail could not be
                    // split between the row enrichment and the next-up walk
                    // that follows it - the Stick paste showed 8 cards at
                    // +4.2s and the full 33 only at +42s, with every named
                    // segment far shorter than the gap. The span opens HERE,
                    // at the enrichment call (after the history read and the
                    // seed, so neither is in it), and closes at the
                    // `nextupSlot` note below, which carries both legs in one
                    // `cwload:` line. Diagnostic only: nothing here awaits,
                    // reorders or caps anything.
                    val localEnrichStartedMs = cwClockMs()
                    val localItems =
                        cwLocalItemsIncrementally(
                            rows = history,
                            progress = localProgress,
                            deadlineAtMs =
                                cwClockMs() +
                                    UP_NEXT_ROW_ENRICH_TIMEOUT_MS +
                                    UP_NEXT_PASS_DEADLINE_MARGIN_MS,
                            nowMs = cwClockMs,
                            keyOf = { entry -> entry.id },
                            publish = { cards ->
                                if (isLatestUpNextRequest(requestVersion)) {
                                    arrivals.publishLocalCards(cards)
                                }
                            },
                        ) { entry, rowClock ->
            // A row whose enrichment has not answered in
            // UP_NEXT_ROW_ENRICH_TIMEOUT_MS publishes the card it already IS
            // (spec 2026-11-24, F3). The collection below used to await every
            // row's TMDB lookup before the rail's first enriched publish, so one
            // slow lookup - a title TMDB is slow for, or one queued behind
            // Home's own art lookups for the same repository and the same host -
            // held every card on the rail. That is the "sometimes it takes 3 min"
            // half of the field report: the same 7 rows, the same rail, minutes
            // apart, because the wait was never bounded.
            //
            // The fallback is exactly the card the seed publishes, so nothing is
            // invented: a timed-out row keeps its poster/backdrop, its progress
            // and its episode, and loses only the enrichment (next-episode,
            // rating, episode still) the lookup would have added. The next pass
            // asks again.
            //
            // A row this pass DROPS (the zombie card) or fails to name has to
            // leave the row as null, but the row body now sits inside
            // withTimeoutOrNull + withPermit, and a labelled return cannot cross
            // a non-inline lambda. The drop is carried out as a flag and
            // returned at the lambda's own level instead; `run row@` is the inline
            // boundary the two `?: return@row null` sites leave through. (The
            // label is the build function's name - the implicit label of a
            // lambda is the function it is passed to, not the parameter's name.)
            var zombieRow = false
            val enriched =
            lookupSemaphore.withPermit {
                // F5b (spec 2026-11-26): the permit is what the row waits
                // for, so the wait is timed from here, not inferred.
                localProgress.notePermit(rowClock, cwClockMs())
                // The row's own budget starts HERE, after the queue (2026-12-13).
                //
                // It started before the permit until now, so a queued row spent
                // its allowance standing still: the 14:34 paste reads
                // `permitWaitP95=5138ms` inside this 8s timeout, which leaves
                // under three seconds for the detail and the season walk - and a
                // row that waited longer than 8s timed out having done nothing.
                // The season walks hold their permits for seconds and every
                // queued row inherited the wait, so the queue was the pass.
                // The PASS deadline still bounds everything (margins, above), so
                // a permit that never arrives cannot hang the build.
                withTimeoutOrNull(UP_NEXT_ROW_ENRICH_TIMEOUT_MS) {
                run row@ {

        // F5c (spec 2026-11-26): the row's stages, so the summary can name
        // the one a slow row stood in. The detail lookup is the first thing
        // this lambda does for every row.
        rowStepAt(rowClock, CwRowStep.DETAIL)

        val isEpisodePlayback =
            entry.season != null && entry.episode != null

        // A series row is a series whatever it says about one episode, and the
        // app must not read "season 2, episode 0" as "not an episode
        // playback". Such a row used to fall through this builder's whole TMDB
        // path: the next episode was never resolved, the watched count came
        // out as 0, and the rail showed "S02" over "0 of 310 aired episodes
        // watched" for a show the viewer is deep into. Rows that carry an
        // episode pair are still resolved whatever their type - an
        // anime-typed row is still an episode - so this only widens the set.
        val isSeriesRow =
            upNextMediaType(entry.type) == "series"

        val resolvesAsSeries =
            isSeriesRow || isEpisodePlayback

        // The row's episode through the same 0-is-not-an-episode rule the card
        // prints with (see EpisodeNumbering).
        val namedRowEpisode =
            namedEpisodeNumber(entry.episode)

        var episodeRating: Double? = null
        var episodeThumbnail: String? = null
        var backdropUrl: String? = entry.backdropUrl

        // Name resolved from TMDB, used when the stored row's name is missing
        // or is an internal id (see [upNextDisplayTitleOrNull]).
        var resolvedLocalName: String? = null

        // Movie resume rows can predate backdrop persistence or come from a
        // caller that only supplied a poster. Restore the artwork from the
        // cached TMDB metadata so resume cards keep their movie identity.
        if (!isEpisodePlayback && backdropUrl.isNullOrBlank()) {
            val backdropStartedAtMs = cwClockMs()
            val restoredBackdrop = runCatchingCancellable {
                tmdbRepository.fetchEnrichedMetaCached(
                    entry.parentId.trim().ifBlank { entry.id.trim() },
                    entry.type
                )?.backdropPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "https://image.tmdb.org/t/p/w780$it" }
            }.getOrNull()
            // F5h (spec 2026-11-27): the detail step's calls are timed apart,
            // so a paste that still shows `slowStep=detail` names the call.
            localProgress.noteDetailCall(
                rowClock,
                CwDetailCall.BACKDROP,
                cwClockMs() - backdropStartedAtMs
            )
            if (!restoredBackdrop.isNullOrBlank()) {
                historyDao.updateBackdropIfMissing(entry.id, restoredBackdrop)
            }
            backdropUrl = restoredBackdrop
        }

        // Cache completed episode keys per show so we only query the
        // DAO once per parentId instead of once per history row. Read below,
        // once the show's TMDB id is known: the read is flavor-tolerant (see
        // localHistoryParentIdsForShow), so it needs the id twins.
        var localCompletedForParent: Set<Pair<Int, Int>> = emptySet()

        // Whole-show watched/total computed from TMDB aired episodes. Stay
        // null when we can't resolve TMDB so we fall back to the stored
        // per-season total below.
        var tmdbEpisodeTotals: ShowEpisodeTotals? = null
        var tmdbEpisodesRemaining: Int? = null

        // "Next episode to air" captured from the TMDB detail resolved
        // below; threaded onto the built UpNextItem so the Upcoming rail
        // can show it without any extra network calls.
        var capturedNextEpisodeAir: TmdbEpisodeAirInfo? = null

        // TMDB show id resolved with the detail (for the Upcoming title
        // fallback, which looks the next episode up in the season cache).
        var capturedTmdbId: Int? = null

        // Finale flags derived from the shared-watched-state resolution
        // below; default false so movies / unresolvable titles stay plain
        // RESUME cards.
        var localSeasonFinale =
            false

        var localSeriesFinale =
            false

        // The episode the show resolves to continue at; used to complete the
        // pair a card prints when the row itself names no episode.
        var resolvedSeriesTarget: ResolvedHomeSeriesTarget? = null

        // What TMDB said about the row's own id. A 404 is a DEFINITIVE miss and
        // the only kind that may drop the card (see [dropsZombieCard]); every
        // other failure is "we could not ask" and keeps it.
        var detailLookup: TmdbDetailLookup = TmdbDetailLookup.Transient

        if (resolvesAsSeries) {
            try {
                val parentId =
                    entry.parentId
                        .trim()
                        .ifBlank { entry.id.trim() }

                // ONE verdict-producing lookup for every id flavor, instead
                // of a `when` where two branches could answer a detail-or-null
                // without ever recording WHAT the lookup said.
                //
                // That was the hole the first zombie fix fell into: the
                // `tmdb:` and bare-number branches kept the miss kind, the
                // `tt...` branch called the nullable enriched lookup and the
                // `else` branch answered null outright - so on those shapes
                // `detailLookup` stayed at its initial Transient, the drop
                // could never fire, and a row filed under a dead id drew a
                // black tile forever. [lookupDetailForRawId] also marks an id
                // of no known shape Unresolvable, which is a droppable verdict
                // of its own: nothing can ever resolve a title from it.
                // F5h (spec 2026-11-27): the detail lookup is the step's only
                // network call, and the step is what held the median row for
                // 5.6s on the 6419 TV cold start (six of nine rows timed out).
                // The row gets a budget of its own - shorter than its 8s
                // timeout - so a cold or loaded TMDB cannot spend the row's
                // whole life in one lookup: at the budget the row continues
                // WITHOUT a detail (Transient, which never drops a card) and
                // lands as the seed card it already is. Nothing is thrown away
                // that another caller already holds (the fetch is shared, see
                // [TmdbRepository.lookupDetailByExternalId]), and the next pass
                // asks again - the instrument says whether this budget fired
                // (`slowDetail=lookup:4000ms`).
                val lookupStartedAtMs = cwClockMs()
                val lookup =
                    withTimeoutOrNull(CW_DETAIL_LOOKUP_BUDGET_MS) {
                        tmdbRepository.lookupDetailForRawId(
                            parentId,
                            entry.type,
                            // F5b: which cache answered, for the pass's summary.
                            onSource = { source ->
                                localProgress.noteLookupSource(rowClock, source)
                            }
                        )
                    } ?: TmdbDetailLookup.Transient
                localProgress.noteDetailCall(
                    rowClock,
                    CwDetailCall.LOOKUP,
                    cwClockMs() - lookupStartedAtMs
                )

                val tmdbDetail =
                    when (lookup) {
                        is TmdbDetailLookup.Found -> lookup.detail
                        else -> {
                            detailLookup = lookup
                            null
                        }
                    }

                val historyStartedAtMs = cwClockMs()
                localCompletedForParent =
                    try {
                        historyDao
                            .getCompletedForParents(
                                localHistoryParentIds(
                                    parentId,
                                    tmdbDetail?.id ?: 0
                                )
                            )
                            .mapNotNull { e ->
                                e.season?.let { s -> e.episode?.let { ep -> s to ep } }
                            }
                            .toSet()
                    } catch (_: Exception) {
                        emptySet()
                    }
                // F5h: the read above also resolves the show's id twins (two
                // TMDB /external_ids calls on a cold cache), so it is timed as
                // one call - the history leg, twin work included.
                localProgress.noteDetailCall(
                    rowClock,
                    CwDetailCall.HISTORY,
                    cwClockMs() - historyStartedAtMs
                )

                // Only replace stored art with art that actually resolved: a
                // failed detail lookup must not blank a card that already had a
                // backdrop.
                tmdbDetail?.backdropPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { backdropUrl = "https://image.tmdb.org/t/p/w780$it" }

                resolvedLocalName =
                    upNextDisplayTitleOrNull(
                        tmdbDetail?.name,
                        !entry.poster.isNullOrBlank()
                    )
                        ?: upNextDisplayTitleOrNull(
                            tmdbDetail?.title,
                            !entry.poster.isNullOrBlank()
                        )

                // The zombie card: the row's own id names no title at all
                // (TMDB answered 404, or the id is a shape no lookup accepts),
                // it carries no art, and nothing resolved a name for it - so the
                // card could only ever print a raw id over a black tile. Drop
                // it here.
                //
                // The ROW is untouched: it keeps the resume point, it is still
                // resumable from search and the Library, and a fresh correct
                // play supersedes it. Only the card goes.
                //
                // A verdict of Transient is NOT one of those: it means we could
                // not ask, and dropping on it would make Continue Watching empty
                // itself during an outage or a quota trip.
                val rowHasArtForDrop =
                    !entry.poster.isNullOrBlank() || !backdropUrl.isNullOrBlank()

                val rowIsZombie =
                    dropsZombieCard(
                        lookup = detailLookup,
                        hasArtwork = rowHasArtForDrop,
                        resolvedName = resolvedLocalName
                    )

                if (UP_NEXT_DIAGNOSTICS) {
                    Log.d(
                        "HOME_UPNEXT",
                        upNextZombieDiagLine(
                            source = "local",
                            parentId = parentId,
                            lookup = detailLookup,
                            hasArtwork = rowHasArtForDrop,
                            resolvedName = resolvedLocalName,
                            dropped = rowIsZombie
                        )
                    )
                }

                if (rowIsZombie) {
                    zombieRow = true
                    return@row null
                }

                // F5c: the detail lookup and the drop verdict are done; what
                // follows is the show's season/episode resolution.
                rowStepAt(rowClock, CwRowStep.SEASONS)

                // Capture the show's next aired episode for the Upcoming
                // rail — the detail response is already in hand here.
                capturedNextEpisodeAir = tmdbDetail?.nextEpisodeToAir
                capturedTmdbId = tmdbDetail?.id

                val tmdbId = tmdbDetail?.id

                // F5e: the seasons this show actually has, from the detail we
                // already hold. Handing them to the resolution is what stops the
                // walk probing past the end of every show (four 404s per batch,
                // never cached) - see [cwSeasonsToWalk].
                val declaredSeasons =
                    cwSeasonsToWalk(
                        seasons =
                            tmdbDetail?.seasons?.map { season ->
                                CwSeasonDecl(season.seasonNumber, season.episodeCount)
                            },
                        nextEpisodeSeason = tmdbDetail?.nextEpisodeToAir?.seasonNumber
                    )

                if (tmdbId != null && tmdbId > 0) {
                    // Count watched/total/remaining through the SAME shared-watched-state
                    // mechanism the SIMKL path uses (the one that correctly renders
                    // "X of Y episodes watched"), so local history stays consistent with
                    // SIMKL across the hero and the continue-watching cards.
                    val preloadStartedAtMs = cwClockMs()
                    preloadWatchedEpisodeStateForShow(
                        parentId = parentId,
                        tmdbShowId = tmdbId,
                        // F5g: in-memory tracker state only. A cold snapshot is
                        // no evidence, not an 8s wait on the row's clock.
                        cacheOnlyTrackers = true
                    )
                    // F5e: the call-level half of the step's timing, so a paste
                    // that still shows `slowStep=seasons` names which call held
                    // the rows there (`slowCall=`).
                    localProgress.noteSeasonCall(
                        rowClock,
                        CwSeasonCall.PRELOAD,
                        cwClockMs() - preloadStartedAtMs
                    )
                    val cachedTotals = showEpisodeTotalsCache[tmdbId]

                    // Resolve the show's continue point when no earlier row of
                    // this show has walked it in this pass, and whenever THIS
                    // row names no episode: the card has to be able to print
                    // one, and the counted totals come from the shared watched
                    // state the resolution builds. A row that says "season 2,
                    // no episode" therefore resolves to the next unwatched
                    // episode of season 2 instead of falling through with no
                    // episode and a watched count of zero.
                    val needsResolvedEpisode =
                        namedRowEpisode == null || entry.season == null

                    val resolveStartedAtMs = cwClockMs()
                    val target =
                        if (cachedTotals == null || needsResolvedEpisode) {
                            resolveSeriesTargetFromSharedWatchedState(
                                parentId = parentId,
                                tmdbId = tmdbId,
                                simklSeason = entry.season,
                                simklEpisode = entry.episode,
                                declaredSeasons = declaredSeasons,
                                // F5f: the continue point only, from the
                                // seasons around this row's position. The
                                // counts walk used to hold this card for ~1.9s
                                // (`slowCall=resolve`); it runs below, after
                                // the card has landed.
                                nearPositionOnly = true
                            )
                        } else {
                            null
                        }
                    localProgress.noteSeasonCall(
                        rowClock,
                        CwSeasonCall.RESOLVE,
                        cwClockMs() - resolveStartedAtMs
                    )

                    if (target != null) {
                        resolvedSeriesTarget = target
                        localSeasonFinale =
                            target.isSeasonFinale
                        localSeriesFinale =
                            target.isSeriesFinale
                        tmdbEpisodesRemaining = target.episodesRemaining
                    }

                    tmdbEpisodeTotals =
                        target
                            ?.let { resolved ->
                                resolved.episodesWatched?.let { watched ->
                                    resolved.episodesTotal?.let { total ->
                                        ShowEpisodeTotals(watched, total)
                                    }
                                }
                            }
                            ?: cachedTotals

                    tmdbEpisodeTotals?.let { totals ->
                        showEpisodeTotalsCache[tmdbId] = totals
                    }

                    if (tmdbEpisodeTotals == null) {
                        deferredTotals[tmdbId] =
                            PendingShowTotals(
                                parentId = parentId,
                                declaredSeasons = declaredSeasons
                            )
                    }
                }

                // The rating and still exist only for a row that names a real
                // episode; a season-only series row has none to look up, and
                // its episode (and totals) already came from the resolution
                // above.
                if (
                    tmdbId != null &&
                    tmdbId > 0 &&
                    entry.season != null &&
                    namedRowEpisode != null
                ) {
                    // Single season lookup gives us both the episode's
                    // rating and its still image, instead of firing a
                    // second redundant getEpisodeRating call for the
                    // same season detail.
                    val episodesStartedAtMs = cwClockMs()
                    val matchedEpisode =
                        tmdbRepository.getSeasonEpisodes(
                            tvId = tmdbId,
                            season = entry.season,
                            imdbId = parentId,
                            // F3 (spec 2026-12-08): the Continue Watching row leg.
                            leg = "home.cw"
                        ).firstOrNull {
                            it.episodeNumber == namedRowEpisode
                        }
                    localProgress.noteSeasonCall(
                        rowClock,
                        CwSeasonCall.EPISODES,
                        cwClockMs() - episodesStartedAtMs
                    )

                    episodeRating =
                        matchedEpisode
                            ?.voteAverage
                            ?.takeIf { it > 0.0 }

                    episodeThumbnail =
                        matchedEpisode?.thumbnail
                }

                Log.d(
                    "HOME_UPNEXT",
                    "Episode rating: ${entry.name} " +
                        "S${entry.season}E${entry.episode} " +
                        "tmdbId=$tmdbId rating=$episodeRating"
                )

            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(
                    "HOME_UPNEXT",
                    "Failed to resolve episode rating for ${entry.name}",
                    e
                )
            }
        }

        // F5c: the resolved totals are in hand; from here the row computes the
        // watched counts and builds its card.
        rowStepAt(rowClock, CwRowStep.WATCHED)

        // F1b (spec 2026-12-01, CW counts): a target whose counts are UNKNOWN
        // must never be backfilled from this row's own numbers.
        //
        // `localCompletedForParent` is a whole-SHOW completion set read
        // straight from the history DAO, while `entry.totalEpisodesInSeason` is
        // ONE season's stored total: paired, they print a clamped lie ("22 of
        // 22" - hundreds watched against the resume season's count) in place of
        // the confident wrong zero. Before the guard moved ahead of the resume
        // branch these fallbacks could not fire for a resolved row, because the
        // resolver always answered totals; now they would fire for every cold
        // one. Withheld, the card carries no counts and records itself for the
        // deferred pass, exactly like a row that resolved none.
        //
        // Cached totals stay trusted (see [ResolvedHomeSeriesTarget.countsUnknown]):
        // the cache is complete-derived by construction, so it is a real answer
        // even while this show's live state is cold.
        val countsWithheld =
            resolvedSeriesTarget?.countsUnknown == true &&
                tmdbEpisodeTotals == null

        val localWatchedCount: Int? =
            tmdbEpisodeTotals?.watched
                ?: if (countsWithheld) {
                    null
                } else {
                    localCompletedForParent.size
                }

        // Whole-show total from the shared SIMKL-style TMDB count; fall back to the
        // stored per-season total only when that isn't resolvable.
        val localEpisodesTotal: Int? =
            tmdbEpisodeTotals?.total
                ?: if (countsWithheld) {
                    null
                } else {
                    entry.totalEpisodesInSeason
                }

        val localEpisodesRemaining: Int? =
            tmdbEpisodesRemaining
                ?: if (countsWithheld) {
                    null
                } else {
                    localEpisodesTotal?.let { total ->
                        (total - (localWatchedCount ?: 0)).coerceAtLeast(0)
                    }
                }

        // The pair the card prints: the row's own season/episode, with the
        // episode filled from the show's resolved continue point when the row
        // names none (see upNextCardEpisodePair).
        val (cardSeason, cardEpisode) =
            upNextCardEpisodePair(
                rowSeason = entry.season,
                rowEpisode = entry.episode,
                resolvedSeason = resolvedSeriesTarget?.season,
                resolvedEpisode = resolvedSeriesTarget?.episode
            )

        val cardEpisodeTitle =
            entry.episodeTitle
                ?.takeIf { it.isNotBlank() }
                ?: resolvedSeriesTarget?.episodeTitle

        val cardEpisodeDescription =
            entry.overview
                ?.takeIf { it.isNotBlank() }
                ?: resolvedSeriesTarget?.episodeDescription

        // A stream id keys an episode; the row's own is kept only when the row
        // named one, otherwise the resolved episode's stream opens the right
        // thing. A stored id is re-rooted first - it is the id this card's play
        // press names the add-on request by, and the one path that press can
        // take ("Play Manually" from the rail's long-press menu) never opens
        // the detail screen, so nothing downstream of here re-reads it (see
        // [rerootStoredStreamId]).
        val cardEpisodeStreamId =
            rerootStoredStreamId(
                entry.episodeStreamId
                    .takeIf { namedRowEpisode != null },
                capturedTmdbId
            )
                ?: resolvedSeriesTarget?.streamId

        // The card's own art, as the title gate reads it: a bare-number name is
        // an id only when the row has nothing else to identify it. Both the
        // card title and the show line use this one value, so they cannot
        // disagree about whether the row is identifiable.
        val rowHasArt =
            !entry.poster.isNullOrBlank() || !backdropUrl.isNullOrBlank()

        rowStepAt(rowClock, CwRowStep.NEXTUP)

        UpNextItem(
            id = buildString {
                append("history:")
                append(entry.id)
                entry.season?.let { append(":s$it") }
                entry.episode?.let { append(":e$it") }
            },

            title =
                upNextDisplayTitleOrNull(
                    entry.name,
                    rowHasArt
                )
                    ?: resolvedLocalName
                    // No name at all: skip this card. The same show's enriched
                    // twin (Simkl / MDBList) still gets one, and the row stays
                    // resumable from Detail - a card titled with an internal
                    // id is worse than no card.
                    ?: run {
                        zombieRow = true
                        return@row null
                    },
            poster = entry.poster,
            badge = UpNextBadge.CONTINUE_WATCHING,

            // The show line goes through the SAME gate as the card title.
            // It used to copy `entry.name` straight through, so a row whose
            // name field IS an internal id printed the raw id in the big line
            // while the gated title beside it said something else - the
            // "tmdb:3634822" card. Null here means the card falls back to its
            // (already gated) title.
            showTitle =
                if (resolvesAsSeries) {
                    upNextDisplayTitleOrNull(entry.name, rowHasArt)
                } else {
                    null
                },

            episodeTitle = cardEpisodeTitle,
            episodeDescription = cardEpisodeDescription,
            episodesWatched = localWatchedCount?.takeIf { it > 0 },
            episodesTotal = localEpisodesTotal,
            episodesRemaining = localEpisodesRemaining,

            // Episode-specific TMDB rating.
            // Your UI currently calls this field imdbRating.
            tmdbRating = null,
            imdbRating =
                episodeRating ?: resolvedSeriesTarget?.episodeRating,
            episodeThumbnail =
                episodeThumbnail ?: resolvedSeriesTarget?.episodeThumbnail,
            backdrop = backdropUrl,
            clearLogo = entry.clearLogo,

            runtimeMinutes =
                if (entry.durationMs > 0L) {
                    ((entry.durationMs + 30_000L) / 60_000L)
                        .toInt()
                        .coerceAtLeast(1)
                } else {
                    null
                },

            remainingMinutes =
                calculateRemainingMinutes(
                    positionMs = entry.positionMs,
                    durationMs = entry.durationMs
                ),

            subtitle = null,

            progressPercent =
                progressFromHistory(
                    positionMs = entry.positionMs,
                    durationMs = entry.durationMs
                ),

            streamUrl = entry.streamUrl,

            parentId =
                entry.parentId.ifBlank { entry.id },

            parentType = entry.type,

            season = cardSeason,
            episode = cardEpisode,
            // Dropped with the number: a stream id keys an episode, and the
            // source's 0 names none, so keeping it only opened a phantom.
            episodeStreamId = cardEpisodeStreamId,

            startPositionMs = entry.positionMs,
            recencyTimestamp = entry.updatedAt,
            historyRowId = entry.id,

            isSeasonFinale =
                localSeasonFinale,

            isSeriesFinale =
                localSeriesFinale,

            nextEpisodeAir = capturedNextEpisodeAir,

            tmdbId = capturedTmdbId
        )
                }
            }
                }
            if (zombieRow) return@cwLocalItemsIncrementally null
            if (enriched == null) {
                // Counted so the paste can say how many cards the rail got
                // WITHOUT their enrichment, rather than leaving a thin card to
                // be read as a TMDB miss.
                PerfTrace.recordCount("home.cwRowTimeout", 1)
                // And timed (F5b): the row still lands with its seed card, so
                // its outcome has to be the timeout, not the landing. F5c:
                // the stage it timed out in is closed with it.
                localProgress.noteTimedOut(rowClock, cwClockMs())
            }
            enriched ?: instantContinueWatchingItem(entry)
                        }
                        // F5: the first leg, closed the moment the last row's
                        // enrichment is in. The walk's leg is timed below, so
                        // the pair adds up to the span without either one
                        // swallowing the other.
                        val localEnrichMs = cwClockMs() - localEnrichStartedMs

                        // F5b (spec 2026-11-26): ONE line per build, after the
                        // pass ends - the per-row timeline the first publish's
                        // latency has to be read from. Never one line per row:
                        // 108 rows would flush CwLoadTrace's 24-line window and
                        // take the publish lines with them.
                        CwLoadTrace.note(
                            cwBuildId,
                            cwClockMs(),
                            localProgress.summaryLine(rows = history.size)
                        )
                        // The 6880 spec's per-build season budget, as its own
                        // line and its own perf label (spec 2026-12-11, F4):
                        // `net` was buried in the summary text, so "over budget"
                        // could not be read without picking it out.
                        run {
                            val net = localProgress.netLookups()
                            PerfTrace.recordCount("home.cwSeasonNet", net.toLong())
                            CwComposeTrace.note(
                                cwBuildId,
                                cwClockMs(),
                                cwSeasonLine(
                                    net = net,
                                    cards = localProgress.landedCount(),
                                    // The build's own elapsed time, from the
                                    // same stamp every other CW line is offset
                                    // by; there is no per-walk object in this
                                    // scope.
                                    buildMs = if (cwBuildStartedAtMs > 0L) {
                                        cwClockMs()
                                    } else {
                                        0L
                                    }
                                )
                            )
                        }

                        // A series with watched episodes but no in-progress row
                        // still has unwatched aired episodes, so it belongs on the
                        // rail pointing at the next one. Marking episodes watched
                        // (or finishing them) removes the resume rows the rail is
                        // built from, which dropped a show with plenty left to
                        // watch. Caught-up shows resolve to no next episode and are
                        // still kept off the rail - and their names are recorded
                        // so their tracker twins leave too.
                        //
                        // F5 (2026-11-26): the base is the PROGRESS slice, not
                        // the landed rows alone. The pass is bounded now, so a
                        // deadline that takes the remaining rows must not take
                        // their cards with it: the seed cards of the rows that
                        // never answered stay where the incremental publishes
                        // put them, and a row this pass dropped (the zombie)
                        // is already out of the slice. Only the series
                        // extension below runs on the rows that answered,
                        // because it costs a lookup per row.
                        // The walk's answer, kept separate: null (it could not
                        // answer) must leave the rail's carried `nextup:` slot
                        // alone, while an empty list is a real "none left" that
                        // clears it.
                        //
                        // F5 (spec 2026-11-28): the second leg, on the same
                        // clock. The walk's candidate count comes back through
                        // the callback because it is what its season walks
                        // cost - a walk with 3 candidates and one with 25 take
                        // the same shape of time in the paste otherwise.
                        //
                        // Walk breakdown (spec 2026-11-28, second one): the
                        // walk reports its own span times through `onWalk`.
                        // `walk` stays null when the walk answered nothing at
                        // all, and every field then prints 0 rather than
                        // pretending the spans were measured.
                        var localCandidateCount = 0
                        var walk: LocalNextUpWalk? = null
                        val walkStartedMs = cwClockMs()
                        // Input-keyed reuse (spec 2026-12-08, F2): the walk's
                        // answer can only change when the watched set does, so an
                        // unchanged key reuses the previous answer instead of
                        // re-walking 101 candidates and 2,652 rows for it. The
                        // caught-up verdicts are part of the answer, not just
                        // side effects - the tracker cards' locally-finished
                        // filter reads them - so they are restored with it.
                        val walkKey =
                            LocalNextUpWalkKey.of(localItems, locallyFinishedShows.keys)
                        val cachedWalk =
                            localNextUpCache?.takeIf { entry -> entry.key == walkKey }
                        val freshNextUp =
                            if (cachedWalk != null) {
                                locallyFinishedShows.putAll(cachedWalk.caughtUp)
                                CwLoadTrace.note(
                                    cwBuildId,
                                    cwClockMs(),
                                    "walk cached cards=${cachedWalk.cards.size}"
                                )
                                cachedWalk.cards
                            } else {
                                loadLocalNextUpItems(
                                    localItems,
                                    locallyFinishedShows,
                                    onCandidates = { localCandidateCount = it },
                                    onWalk = { walk = it },
                                    clockMs = cwClockMs,
                                    completedRowsSnapshot = completedRowsSnapshot
                                ).also { fresh ->
                                    if (fresh != null) {
                                        localNextUpCache =
                                            LocalNextUpCacheEntry(
                                                key = walkKey,
                                                cards = fresh,
                                                caughtUp = HashMap(locallyFinishedShows)
                                            )
                                    }
                                }
                            }
                        val walkMs = cwClockMs() - walkStartedMs

                        // The answer becomes the NEXT launch's first paint
                        // (spec 2026-12-02). Written only when the walk
                        // answered: a failed walk is not an empty answer, and
                        // storing it would drop cards the viewer still has.
                        // The store clears itself on an empty answer.
                        if (freshNextUp != null) {
                            LocalNextUpSnapshot.save(
                                getApplication(),
                                passProfileId ?: "legacy",
                                freshNextUp
                            )
                        }

                        val localCards =
                            localProgress.cards() + (freshNextUp ?: emptyList())

                        // The publisher carries the tracker cards already on
                        // screen into the local-first publish instead of
                        // replacing the list — replacing it made every Simkl
                        // card vanish on each Home resume until the slow
                        // re-merge finished. A profile switch clears the rail
                        // and bumps the request version in the switch turn
                        // itself (invalidateUpNextRequests, called from
                        // observeProfileSwitches), so a build that was already
                        // past its last suspension when the switch landed can
                        // still be holding the rows of the profile the user
                        // just left; every publish is gated on that version for
                        // exactly this reason.
                        //
                        // F5 (2026-11-26): the final publish of the local half,
                        // now that every row that answered has landed and the
                        // series extension below has run. The incremental
                        // publishes before it carried the partial slice.
                        if (localCards.isNotEmpty()) {
                            publishLocalHalves(
                                arrivals = arrivals,
                                cards = localCards,
                                advanceAnswered = freshNextUp != null
                            )
                        }

                        // F2 (spec 2026-11-28): one line per build, so a paste
                        // can tell a first publish that already carried the
                        // advance cards from one that had to wait for the walk.
                        // `seeded` is what the rail handed this build, `replaced`
                        // what the walk answered; on a steady rail they match,
                        // and a `seeded` that is large while every first
                        // `publish cards=` line is seed-only is the bug this
                        // slot exists to close.
                        //
                        // F5 (spec 2026-11-28): the line the tail is read from.
                        // One line, both legs - `enrich` is the row pass that
                        // publishes incrementally, `walk` is the completed-series
                        // walk that supplies the advance cards; whichever holds
                        // the gap is the segment the fix spec targets. It is a
                        // `cwload:` record like its neighbours, so it carries the
                        // same build id and the same clock.
                        // F1 (spec 2026-11-28, walk breakdown): the same line,
                        // extended in place, so one record answers both "which
                        // leg" and "where inside the walk". `rows`/`flavors`
                        // are the input width and the S2 loop width - neither
                        // is `candidates`, which is the OUTPUT count.
                        CwLoadTrace.note(
                            cwBuildId,
                            cwClockMs(),
                            "localNextUp enrich=+${localEnrichMs}ms " +
                                "walk=+${walkMs}ms candidates=$localCandidateCount " +
                                "rows=${walk?.rows ?: 0} flavors=${walk?.flavors ?: 0} " +
                                "flavorKnown=${walk?.flavorKnown ?: 0} " +
                                "flavorAsked=${walk?.flavorAsked ?: 0} " +
                                "rowsMs=${walk?.rowsMs ?: 0} " +
                                "flavorMs=${walk?.flavorMs ?: 0} " +
                                "selectMs=${walk?.selectMs ?: 0} " +
                                "freshAsks=${walk?.returningFreshCount ?: 0} " +
                                "returningFreshMs=${walk?.returningFreshMs ?: 0} " +
                                "buildMs=${walk?.buildMs ?: 0} " +
                                "buildSlowest=" +
                                localNextUpSlowestBuildsLine(
                                    walk?.slowestBuilds.orEmpty()
                                )
                        )
                        // F4 (spec 2026-12-10): the carried cards' own half of
                        // the line. `provisional` is how many advance cards this
                        // build carried into the wait, `held` how many of them
                        // the evidence gate withheld before paint - and the
                        // split names which class did it. A paste whose publish
                        // lines still show a large drop AFTER first paint is the
                        // ghost this spec closes: the card was carried, not
                        // held, and a later reconcile removed it.
                        val provisionalHoldLine =
                            "provisional=${arrivals.localAdvanceProvisionalCount} " +
                                "held=${cwHeldProvisionalAdvance.size}" +
                                if (cwHeldProvisionalAdvance.isEmpty()) {
                                    ""
                                } else {
                                    " heldCompleted=" +
                                        cwHeldProvisionalAdvance.values.count {
                                            reason -> reason == ProvisionalAdvanceHold.COMPLETED
                                        } +
                                        " heldCaughtUp=" +
                                        cwHeldProvisionalAdvance.values.count {
                                            reason -> reason == ProvisionalAdvanceHold.CAUGHT_UP
                                        } +
                                        " heldUnaired=" +
                                        cwHeldProvisionalAdvance.values.count {
                                            reason -> reason == ProvisionalAdvanceHold.UNAIRED
                                        }
                                }

                        CwLoadTrace.note(
                            cwBuildId,
                            cwClockMs(),
                            (
                                if (freshNextUp != null) {
                                    "nextupSlot seeded=${arrivals.localAdvanceSeededCount} " +
                                        "seedFrom=${if (snapshotAdvance.isNotEmpty()) "snapshot" else "rail"} " +
                                        "replaced=${freshNextUp.size}"
                                } else {
                                    "nextupSlot seeded=${arrivals.localAdvanceSeededCount} " +
                                        "seedFrom=${if (snapshotAdvance.isNotEmpty()) "snapshot" else "rail"} " +
                                        "kept (step failed)"
                                }
                            ) + " " + provisionalHoldLine
                        )

                        // F5f (spec 2026-11-27): the counts half, off the rows'
                        // clock. Each row resolved its continue point from the
                        // seasons around its own position; the full walk - every
                        // declared season, for the hero's "X of Y" - runs here,
                        // once per show, and upgrades the card through the same
                        // incremental publish the rows use. Awaiting it inside a
                        // row is exactly what held the first landing to 3.2s.
                        if (deferredTotals.isNotEmpty() && localCards.isNotEmpty()) {
                            viewModelScope.launch {
                                val filled =
                                    LinkedHashMap<Int, ResolvedHomeSeriesTarget>()

                                deferredTotals.forEach { (showId, pending) ->
                                    // Another row of this show, or an earlier
                                    // pass, may have filled it already.
                                    if (showEpisodeTotalsCache[showId] != null) {
                                        return@forEach
                                    }

                                    val resolved =
                                        try {
                                            resolveSeriesTargetFromSharedWatchedState(
                                                parentId = pending.parentId,
                                                tmdbId = showId,
                                                simklSeason = null,
                                                simklEpisode = null,
                                                declaredSeasons = pending.declaredSeasons
                                            )
                                        } catch (_: Exception) {
                                            null
                                        }

                                    val watched = resolved?.episodesWatched
                                    val total = resolved?.episodesTotal
                                    if (resolved != null && watched != null && total != null) {
                                        showEpisodeTotalsCache[showId] =
                                            ShowEpisodeTotals(watched, total)
                                        filled[showId] = resolved
                                    }
                                }

                                // A newer pass owns the rail now: its rows will
                                // read the cache this job just filled, and this
                                // pass's cards are stale.
                                if (
                                    filled.isEmpty() ||
                                    !isLatestUpNextRequest(requestVersion)
                                ) {
                                    return@launch
                                }

                                val upgraded =
                                    localCards.map { card ->
                                        val resolved =
                                            card.tmdbId?.let { filled[it] }
                                                ?: return@map card
                                        card.copy(
                                            episodesWatched =
                                                resolved.episodesWatched
                                                    ?.takeIf { it > 0 },
                                            episodesTotal = resolved.episodesTotal,
                                            episodesRemaining =
                                                resolved.episodesRemaining
                                                    ?: card.episodesRemaining
                                        )
                                    }
                                // Same two halves as the final local
                                // publish: a counts upgrade may touch a
                                // `nextup:` card too, and it belongs in the
                                // slot rather than being dropped by a
                                // resume-only publish. `advanceAnswered` is the
                                // walk's answer from this pass, so a failed walk
                                // still leaves the carried slot untouched.
                                publishLocalHalves(
                                    arrivals = arrivals,
                                    cards = upgraded,
                                    advanceAnswered = freshNextUp != null
                                )
                            }
                        }

                        // The feeds are read CONCURRENTLY and each publishes on
                        // arrival, so a slow tracker no longer holds the rail.
                        // A feed answering Failed publishes nothing: no answer
                        // is not an empty answer, and its previous cards -
                        // seeded into the publisher above - stay on screen.
                        //
                        // EVERY configured feed is read. The resume authority
                        // is not a feed switch and must never become one: it
                        // picks which card wins a title its sources all know
                        // (see ResumeAuthorityRules), and gating the read on it
                        // left a Trakt-only show with no card at all under the
                        // default LOCAL setting - which is the fallback the
                        // authority rule promises, not a reason to skip the
                        // read.
                        coroutineScope {

                            launch {

                                when (val simklResult = loadSimklUpNextItems()) {

                                    is SimklUpNextResult.Success ->
                                        arrivals.arrive(
                                            TrackerFeed.SIMKL,
                                            simklResult.items
                                        )

                                    SimklUpNextResult.NotConfigured ->
                                        arrivals.arrive(
                                            TrackerFeed.SIMKL,
                                            emptyList()
                                        )

                                    is SimklUpNextResult.Failed -> {
                                        Log.w(
                                            "HOME_UPNEXT",
                                            "SIMKL failed; preserving existing Up Next data",
                                            simklResult.error
                                        )
                                        arrivals.noteNotAnswered(
                                            TrackerFeed.SIMKL,
                                            simklResult.error
                                        )
                                    }
                                }
                            }

                            // Trakt arrives ONCE for its whole slot: the paused
                            // sessions and the next-episode cards are two halves
                            // of the same answer, and two launches into one slot
                            // would replace each other (see TrackerFeed).
                            //
                            // Since spec 2026-11-29 (G6) the paused half can say
                            // it FAILED, and then nothing arrives at all: with
                            // two halves of one answer, a failed paused read
                            // drops this pass's next-episode answer too rather
                            // than wiping the paused cards with it.
                            launch {

                                val paused =
                                    when (val answer = loadTraktUpNextItems()) {
                                        is TraktPausedUpNextResult.Failed -> {
                                            Log.w(
                                                "HOME_UPNEXT",
                                                "TRAKT paused next-up failed; " +
                                                    "preserving existing Up Next data",
                                                answer.error
                                            )
                                            arrivals.noteNotAnswered(
                                                TrackerFeed.TRAKT,
                                                answer.error
                                            )
                                            null
                                        }

                                        // No account: its paused cards are stale
                                        // by definition, and the slot is cleared
                                        // by the next-episode half below.
                                        TraktPausedUpNextResult.NotConfigured ->
                                            emptyList()

                                        is TraktPausedUpNextResult.Success ->
                                            answer.items
                                    }

                                // No answer is not an empty answer: the whole
                                // slot keeps its previous cards, paused ones
                                // included.
                                if (paused == null) return@launch

                                when (val next = loadTraktNextEpisodeUpNextItems()) {

                                    is TraktNextUpResult.Success ->
                                        arrivals.arrive(
                                            TrackerFeed.TRAKT,
                                            paused + next.items
                                        )

                                    TraktNextUpResult.NotConfigured ->
                                        // No Trakt account: its cards are stale
                                        // by definition, so the slot is cleared
                                        // - the paused half is empty too.
                                        arrivals.arrive(
                                            TrackerFeed.TRAKT,
                                            paused
                                        )

                                    is TraktNextUpResult.Failed -> {
                                        // No answer is not an empty answer: the
                                        // whole slot keeps its previous cards,
                                        // paused ones included.
                                        Log.w(
                                            "HOME_UPNEXT",
                                            "TRAKT next-up failed; preserving existing Up Next data",
                                            next.error
                                        )
                                        arrivals.noteNotAnswered(
                                            TrackerFeed.TRAKT,
                                            next.error
                                        )
                                    }
                                }
                            }

                            // BingeCat's watched history, the same shape. Its
                            // slot merges last, so the feeds above keep the
                            // precedence they had before this leg existed.
                            launch {

                                when (val result = loadBingeCatUpNextItems()) {

                                    is BingeCatNextUpResult.Success ->
                                        arrivals.arrive(
                                            TrackerFeed.BINGECAT,
                                            result.items
                                        )

                                    BingeCatNextUpResult.NotConfigured ->
                                        arrivals.arrive(
                                            TrackerFeed.BINGECAT,
                                            emptyList()
                                        )

                                    is BingeCatNextUpResult.Failed -> {
                                        Log.w(
                                            "HOME_UPNEXT",
                                            "BINGECAT next-up failed; preserving existing Up Next data",
                                            result.error
                                        )
                                        arrivals.noteNotAnswered(
                                            TrackerFeed.BINGECAT,
                                            result.error
                                        )
                                    }
                                }
                            }

                            // The anime legs (spec 2026-11-13, F2): read-only
                            // public lists, one slot each, merged after the
                            // trackers they joined. NotConfigured clears the
                            // slot (no username saved), Failed leaves its
                            // previous cards standing, an answer replaces it.
                            launch {
                                val result =
                                    loadAnimeUpNextItems(
                                        read = {
                                            AnimeTrackerLegs.readAniList(
                                                AnimeAccountResolver.ensureAniListUsername(getApplication()),
                                                getApplication()
                                            )
                                        },
                                        idPrefix = "anilist:next:",
                                        resumeSource = ResumeSource.ANILIST,
                                        diagSource = "anilist"
                                    )

                                when (result) {
                                    is AnimeNextUpResult.Success ->
                                        arrivals.arrive(TrackerFeed.ANILIST, result.items)

                                    AnimeNextUpResult.NotConfigured ->
                                        arrivals.arrive(TrackerFeed.ANILIST, emptyList())

                                    is AnimeNextUpResult.Failed -> {
                                        Log.w(
                                            "HOME_UPNEXT",
                                            "ANILIST next-up failed; preserving existing Up Next data",
                                            result.error
                                        )
                                        arrivals.noteNotAnswered(
                                            TrackerFeed.ANILIST,
                                            result.error
                                        )
                                    }
                                }
                            }

                            launch {
                                val kitsuUsername =
                                    AnimeAccountResolver.ensureKitsuUsername(getApplication())
                                // The CURRENT slice, read from the server (spec
                                // 2026-11-29, audit G14): the leg used to read
                                // 40 MIXED rows and filter them here, so an
                                // in-progress anime past position 40 never became
                                // a card. The filter now bounds the walk.
                                val result =
                                    loadKitsuNextUpItems(
                                        kitsuUsername,
                                        KitsuSliceRules.FAST_MAX_PAGES
                                    )

                                when (result) {
                                    is AnimeNextUpResult.Success ->
                                        arrivals.arrive(TrackerFeed.KITSU, result.items)

                                    AnimeNextUpResult.NotConfigured ->
                                        arrivals.arrive(TrackerFeed.KITSU, emptyList())

                                    is AnimeNextUpResult.Failed -> {
                                        Log.w(
                                            "HOME_UPNEXT",
                                            "KITSU next-up failed; preserving existing Up Next data",
                                            result.error
                                        )
                                        arrivals.noteNotAnswered(
                                            TrackerFeed.KITSU,
                                            result.error
                                        )
                                    }
                                }

                                // F3: the two fast pages painted; the rest of
                                // the CURRENT slice is completed HERE, off the
                                // critical path, and the slot republished. Only
                                // a truncated read asks, only once per cooldown,
                                // and a failed pass leaves the cards above
                                // standing (never replace a good set with a
                                // smaller one).
                                if (
                                    result is AnimeNextUpResult.Success &&
                                    !result.complete &&
                                    AnimeTrackerLegs.claimKitsuCompletion(
                                        kitsuUsername,
                                        KitsuSlice.CURRENT
                                    )
                                ) {
                                    val completed =
                                        loadKitsuNextUpItems(
                                            kitsuUsername,
                                            KitsuSliceRules.COMPLETE_MAX_PAGES
                                        )
                                    when (completed) {
                                        is AnimeNextUpResult.Success ->
                                            arrivals.arrive(
                                                TrackerFeed.KITSU,
                                                completed.items
                                            )

                                        AnimeNextUpResult.NotConfigured -> Unit

                                        is AnimeNextUpResult.Failed -> {
                                            Log.w(
                                                "HOME_UPNEXT",
                                                "KITSU next-up completion failed; " +
                                                    "preserving the fast-path cards",
                                                completed.error
                                            )
                                            arrivals.noteNotAnswered(
                                                TrackerFeed.KITSU,
                                                completed.error
                                            )
                                        }
                                    }
                                }
                            }

                            // MAL is the third anime leg (spec 2026-11-29, G4) and
                            // the same shape as the two above: an in-progress
                            // anime on the account becomes a CW card. The read
                            // takes no username - MAL's list is `@me`-only and
                            // has no public one - and a lapsed token answers
                            // Unreadable, which the shared loader treats as
                            // NotConfigured, so the slot clears until reconnect.
                            launch {
                                val result =
                                    loadAnimeUpNextItems(
                                        read = {
                                            com.kennyb1201.kbstream.data.mal.MalLegs.readMyList(getApplication())
                                        },
                                        idPrefix = "mal:next:",
                                        resumeSource = ResumeSource.MAL,
                                        diagSource = "mal"
                                    )

                                when (result) {
                                    is AnimeNextUpResult.Success ->
                                        arrivals.arrive(TrackerFeed.MAL, result.items)

                                    AnimeNextUpResult.NotConfigured ->
                                        arrivals.arrive(TrackerFeed.MAL, emptyList())

                                    is AnimeNextUpResult.Failed -> {
                                        Log.w(
                                            "HOME_UPNEXT",
                                            "MAL next-up failed; preserving existing Up Next data",
                                            result.error
                                        )
                                        arrivals.noteNotAnswered(
                                            TrackerFeed.MAL,
                                            result.error
                                        )
                                    }
                                }
                            }

                            // MDBList arrives ONCE for its whole slot, the
                            // Trakt shape (Slice A extension, X4): the paused
                            // sessions and the next-episode cards are two halves
                            // of one answer, and two launches into one slot
                            // would replace each other. A failed paused half
                            // preserves the whole slot (spec 2026-11-29, G6).
                            launch {

                                val paused =
                                    when (val answer = loadMdbListUpNextItems()) {
                                        is MdbListPausedUpNextResult.Failed -> {
                                            Log.w(
                                                "HOME_UPNEXT",
                                                "MDBLIST paused next-up failed; " +
                                                    "preserving existing Up Next data",
                                                answer.error
                                            )
                                            arrivals.noteNotAnswered(
                                                TrackerFeed.MDBLIST,
                                                answer.error
                                            )
                                            null
                                        }

                                        MdbListPausedUpNextResult.NotConfigured ->
                                            emptyList()

                                        is MdbListPausedUpNextResult.Success ->
                                            answer.items
                                    }

                                // No arrive: the previous paused AND next-episode
                                // cards stay on the rail.
                                if (paused == null) return@launch

                                when (val next = loadMdbListNextEpisodeUpNextItems()) {

                                    is MdbListNextUpResult.Success ->
                                        arrivals.arrive(
                                            TrackerFeed.MDBLIST,
                                            paused + next.items
                                        )

                                    MdbListNextUpResult.NotConfigured ->
                                        // No key: its cards are stale by
                                        // definition, so the slot is cleared -
                                        // the paused half is empty too.
                                        arrivals.arrive(
                                            TrackerFeed.MDBLIST,
                                            paused
                                        )

                                    is MdbListNextUpResult.Failed -> {
                                        // No answer is not an empty answer: the
                                        // whole slot keeps its previous cards,
                                        // paused ones included.
                                        Log.w(
                                            "HOME_UPNEXT",
                                            "MDBLIST next-up failed; preserving existing Up Next data",
                                            next.error
                                        )
                                        arrivals.noteNotAnswered(
                                            TrackerFeed.MDBLIST,
                                            next.error
                                        )
                                    }
                                }
                            }
                        }

                    } catch (e: kotlinx.coroutines.CancellationException) {

                        throw e

                    } catch (e: Exception) {

                        Log.e(
                            "HOME_UPNEXT",
                            "observeUpNext failed: ${e.message}",
                            e
                        )
                    }
                }
        }
    }

    /**
     * Drops in-progress rows a LATER completed episode has already overtaken
     * (see [supersededResumeRowIds]). Continue Watching must follow the
     * furthest point watched - a stale partial row from an early episode must
     * not win the rail while the user is many episodes ahead. On any read
     * failure the rows are returned untouched (show the old behavior rather
     * than hide a show).
     */
    private suspend fun dropSupersededResumeRows(
        resumeRows: List<WatchHistoryEntity>,
        completedRowsSnapshot: Result<List<CompletedSeriesRow>>? = null
    ): List<WatchHistoryEntity> {
        if (resumeRows.isEmpty()) return resumeRows
        val completedRows =
            completedRowsSnapshot?.getOrElse { return resumeRows }
                ?: try {
                    historyDao.getCompletedSeriesRows()
                } catch (_: Exception) {
                    return resumeRows
                }
        // The tracker's own marks for the shows behind these rows, taken from
        // the map the enrichment pass filled (see
        // preloadWatchedEpisodeStateForShow). This is the one input that can
        // condemn a resume row whose episode the tracker watched while the
        // local file was only ever left a minute short - the "mark as watched"
        // path has always cleaned that up (WatchedStatusRepository), and the
        // tracker arriving with the same verdict must reach the same state.
        //
        // Read-side only: the rows are ignored for the rail, never deleted, so
        // a mark that arrives from another device - or is unwound there -
        // costs a card rather than the viewer's actual stop point.
        val trackerWatched =
            watchedStateMutex.withLock {
                resumeSuppressionTrackerMarks
            }
                .mapNotNull { (parentId, episodes) ->
                    supersededResumeShowKey(parentId)
                        ?.let { it to episodes }
                }
                .toMap()
        if (
            completedRows.isEmpty() &&
            trackerWatched.isEmpty()
        ) {
            return resumeRows
        }
        val superseded =
            supersededResumeRowIds(
                resumeRows,
                completedRows,
                trackerWatched
            )
        if (superseded.isEmpty()) return resumeRows
        Log.d(
            "HOME_UPNEXT",
            "Dropping ${superseded.size} superseded resume row(s)"
        )
        // F5 remainder: a locally dropped resume row is a suppression site too,
        // and it used to leave nothing behind - the show simply was not there.
        resumeRows.asSequence()
            .filter { it.id in superseded }
            .take(MAX_CW_SKIP_LINES)
            .forEach { row ->
                val cardEpisode = row.season?.let { season ->
                    row.episode?.let { episode -> "S${season}E${episode}" }
                } ?: "unknown"
                CwLoadTrace.noteSkip(
                    "show=${supersededResumeShowKey(row.parentId) ?: row.parentId} " +
                        "card=$cardEpisode reason=superseded-resume-row"
                )
            }
        return resumeRows.filterNot { it.id in superseded }
    }

    private suspend fun nextUpNextRequestVersion(): Long =
        invalidateUpNextRequests()

    /**
     * Invalidates every in-flight CW pass, without starting one.
     *
     * The next-pass bump (above) is only half the invalidation: a switch has to
     * reject the pass it is superseding BEFORE the new pass begins, because the
     * outgoing pass keeps publishing until the new profile's Room re-subscribe
     * crosses the debounce (spec 2026-11-29, F1). Versions are monotonic, so the
     * new pass's own bump after this one cannot clash with it.
     */
    private suspend fun invalidateUpNextRequests(): Long =
        upNextRequestMutex.withLock {

            upNextRequestVersion += 1

            upNextRequestVersion
        }

    private suspend fun isLatestUpNextRequest(
        requestVersion: Long
    ): Boolean {

        return upNextRequestMutex.withLock {

            requestVersion ==
                upNextRequestVersion
        }
    }

    private suspend fun loadSimklUpNextItems():
        SimklUpNextResult {

        if (
            !simklRepository.isConfigured() ||
            !simklRepository.hasToken()
        ) {

            return SimklUpNextResult.NotConfigured
        }

        return try {                val raw =
                simklRepository
                    .getContinueWatching()

            val lookupSemaphore =
                Semaphore(
                    MAX_CONCURRENT_SIMKL_UP_NEXT_LOOKUPS
                )

            val items =
                coroutineScope {

                    raw
                        .filter { item ->
                            !item.mediaType.trim().equals("movie", ignoreCase = true) ||
                                (item.source == "playback" && (item.progress ?: 0f) > 0f)
                        }
                        .map { item ->

                        async {

                            lookupSemaphore.withPermit {

                                buildSimklUpNextItem(
                                    item,
                                    // Continue Watching only: a show the
                                    // resolver counts as finished is not a
                                    // resume card (spec 2026-11-29, G8).
                                    dropWhenCaughtUp = true
                                )
                            }
                        }
                    }
                        .awaitAll()
                        .filterNotNull()
                }

            Log.d(
                "HOME_UPNEXT",
                "SIMKL load succeeded: " +
                    "raw=${raw.size}, " +
                    "resolved=${items.size}"
            )

            SimklUpNextResult.Success(
                items
            )

        } catch (
            e: kotlinx.coroutines.CancellationException
        ) {

            throw e

        } catch (e: Exception) {

            Log.e(
                "HOME_UPNEXT",
                "SIMKL load failed: ${e.message}",
                e
            )

            SimklUpNextResult.Failed(
                e
            )
        }
    }

    /**
     * Paused MDBList playback sessions (GET /sync/playback), shaped for the
     * same Continue Watching merge as the Simkl cards. Runs alongside the
     * Simkl loader when an MDBList key is set, so progress paused on either
     * tracker (including another device) surfaces here.
     *
     * Tri-state since spec 2026-11-29 (G6), for the Trakt leg's reason: this is
     * the leg's live read, and a failure used to come back as an empty list that
     * the fan-out arrived over the paused cards it was meant to preserve.
     */
    private suspend fun loadMdbListUpNextItems(): MdbListPausedUpNextResult {
        val appContext = getApplication<Application>()

        if (!MdbListClient.isConfigured(appContext)) {
            return MdbListPausedUpNextResult.NotConfigured
        }

        return try {
            // Throw-through since spec 2026-11-29 (G6): the outer catch below
            // turns a failed fetch into Failed, which preserves the slot, rather
            // than into an empty paused half the fan-out arrives over the cards
            // it was meant to keep.
            val sessions = MdbListClient.getPlaybackSessions(appContext)

            // Resolved concurrently, bounded like the local next-up pass:
            // each card now resolves the show's watched/total counts, so a
            // serial pass would put one season walk per session end to end on
            // Home's critical path. The semaphore bounds PARALLELISM; it no
            // longer bounds the count - the leg has no cap (spec 2026-11-29).
            val semaphore =
                Semaphore(MDBLIST_UP_NEXT_CONCURRENCY)

            val items =
                coroutineScope {
                    sessions
                        .map { session ->
                            async {
                                semaphore.withPermit {
                                    runCatchingCancellable {
                                        buildMdbListUpNextItem(
                                            appContext,
                                            session
                                        )
                                    }.getOrNull()
                                }
                            }
                        }
                        .toList()
                        .awaitAll()
                        .filterNotNull()
                }

            Log.d(
                "HOME_UPNEXT",
                "MDBList load succeeded: raw=${sessions.size}, resolved=${items.size}"
            )

            MdbListPausedUpNextResult.Success(items)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // A failed read is no answer: the caller keeps the whole slot
            // (spec 2026-11-29, G6). The line stays the only record of which
            // half failed.
            Log.e("HOME_UPNEXT", "MDBList load failed: ${e.message}", e)
            MdbListPausedUpNextResult.Failed(e)
        }
    }

    /**
     * MDBList's NEXT-EPISODE leg (Slice A extension, X1).
     *
     * The paused leg above only answers `GET /sync/playback`, so a profile whose
     * MDBList history exists but whose local history does not had no
     * next-episode card at all: the local returning-show pass was the only leg
     * on that side and it needs completed rows on this device. A viewer five
     * episodes into a show on another TV got nothing from the tracker that
     * actually knows.
     *
     * This reads the watched snapshot the app already caches for badges and for
     * Upcoming leg (c): every show with at least one watched episode, walked to
     * its next aired unwatched episode. Three things are deliberately absent:
     *
     *  - no `hasLocalProgress` gate (the paused builder has one, and it would
     *    re-create this very hole): the snapshot's own episode set is the
     *    evidence, not this device's history;
     *  - no preload change: preloadWatchedEpisodeStateForShow already unions
     *    MDBList's episodes with local, Simkl and Trakt;
     *  - no `scrobbleClear` and no write of any kind - the paused builder's
     *    server-side cleanup stays on the paused path.
     *
     * Cost: one cached snapshot read per Home build (a memory-cache lookup in
     * the common case; Upcoming leg (c) reads the same cached copy), then the
     * memoized per-show index. No new network call, no new cache, no new
     * endpoint.
     */
    private suspend fun loadMdbListNextEpisodeUpNextItems(): MdbListNextUpResult {
        val appContext = getApplication<Application>()

        if (!MdbListClient.isConfigured(appContext)) {
            return MdbListNextUpResult.NotConfigured
        }

        return try {
            val snapshot =
                runCatchingCancellable { MdbListClient.getWatchedSnapshot(appContext) }
                    .getOrThrow()

            // ONE index for the whole cycle. A per-show prefix scan of the flat
            // key set is fine once and pathological per poster (see
            // MdbListWatched), and the index is memoized on the snapshot object
            // besides.
            //
            // The index is built for THIS leg (spec 2026-11-29, G7): one entry
            // per show, in the tracker's own order. It used to be this leg's
            // own alphabetical sort of the raw key strings, which put every
            // `tmdb:…` form before every `tt…` one and ordered each by id
            // number - an order unrelated to what was watched when, and a cut
            // that fell on it excluded shows for their id, not their age. A
            // dual-form show also used to arrive as TWO rows, its episodes
            // split across them; the index collapses it through the snapshot's
            // own `showIdAliases` and unions both forms' episodes. The order is
            // the tracker's, NOT claimed to be recency: the snapshot carries no
            // per-show time.
            //
            // No cap (spec 2026-11-29): every show with watched episodes is
            // enumerated, and the dedupe below still collapses a show whose
            // pairing this snapshot does not know.
            //
            // Movies are never enumerated: a film has no next episode, and
            // paused movie sessions already keep Continue Watching's movie
            // half.
            val byShow =
                mdbListNextEpisodeShowIndex(
                    episodeKeys = snapshot.episodeKeys,
                    aliases = snapshot.showIdAliases
                )

            val showKeys = byShow.keys.toList()

            val semaphore =
                Semaphore(MDBLIST_UP_NEXT_CONCURRENCY)

            val built =
                coroutineScope {
                    showKeys
                        .map { showKey ->

                            async {

                                semaphore.withPermit {

                                    // One unresolvable show drops that row
                                    // only, as every tracker builder does.
                                    runCatchingCancellable {
                                        buildTrackerNextEpisodeUpNextItem(
                                            parentId = showKey,
                                            watchedEpisodes = byShow.getValue(showKey),
                                            idPrefix = "mdblist:next:",
                                            resumeSource = ResumeSource.MDBLIST,
                                            diagSource = "mdblist"
                                        )
                                    }.getOrNull()
                                }
                            }
                        }
                        .awaitAll()
                        .filterNotNull()
                }

            val items =
                dedupeTrackerNextEpisodeCards(built)

            Log.d(
                "HOME_UPNEXT",
                "MDBList next-up load succeeded: " +
                    "raw=${byShow.size}, " +
                    "resolved=${items.size}"
            )

            MdbListNextUpResult.Success(items)

        } catch (e: kotlinx.coroutines.CancellationException) {

            throw e

        } catch (e: Exception) {

            Log.e(
                "HOME_UPNEXT",
                "MDBList next-up load failed: ${e.message}",
                e
            )

            MdbListNextUpResult.Failed(e)
        }
    }

    /**
     * Builds one Continue Watching card from a paused MDBList session.
     * Drops sessions whose episode is already completed locally (the stale
     * 99%-watched leftover the completion push created), mirrors the same
     * guard the Simkl playback path uses. The TMDB lookup reuses the same
     * enrichment cache the Simkl cards use.
     */
    private suspend fun buildMdbListUpNextItem(
        appContext: Context,
        session: MdbListPlaybackItem
    ): UpNextItem? {

        val navigationId = session.imdbId
            ?: session.tmdbId?.let { "tmdb:$it" }
            ?: return null

        val isExplicitResume = session.progress > 0.0

        if (!session.isMovie &&
            session.season != null &&
            session.episode != null
        ) {
            val parentIds = listOfNotNull(
                session.imdbId,
                session.tmdbId?.let { "tmdb:$it" }
            )
            val stale = parentIds.any { parentId ->
                runCatchingCancellable {
                    historyDao
                        .getCompletedForParent(parentId)
                        .any { row ->
                            row.season == session.season &&
                                row.episode == session.episode
                        }
                }.getOrDefault(false)
            }
            if (stale) {
                // Server-side mirror of the local drop: the completion
                // push already fired, so the leftover paused session would
                // otherwise resurface forever.
                runCatchingCancellable {
                    MdbListClient.scrobbleClear(
                        appContext,
                        isMovie = false,
                        imdbId = session.imdbId,
                        tmdbId = session.tmdbId,
                        season = session.season,
                        episode = session.episode
                    )
                }
                return null
            }
        }

        var posterUrl: String? = null
        var backdropUrl: String? = null
        var showTitle: String? = null
        var episodeTitle: String? = null
        var runtimeMinutes: Int? = session.runtimeMinutes.takeIf { it > 0 }
        var resolvedSeason = session.season
        var resolvedEpisode = session.episode
        var resolvedStartPositionMs = 0L

        // The verdict, not just the detail: an MDBList session for an id that
        // names no title must not become a black card (see dropsZombieCard).
        val lookup = runCatchingCancellable {
            tmdbLookupSemaphore.withPermit {
                tmdbRepository.lookupDetailForRawId(
                    navigationId,
                    if (session.isMovie) "movie" else "series"
                )
            }
        }.getOrNull() ?: TmdbDetailLookup.Transient

        val detail = (lookup as? TmdbDetailLookup.Found)?.detail

        if (detail != null) {
            posterUrl = detail.posterPath
                ?.takeIf { it.isNotBlank() }
                ?.let { "${TmdbRepository.POSTER_BASE}$it" }
            backdropUrl = detail.backdropPath
                ?.takeIf { it.isNotBlank() }
                ?.let { "https://image.tmdb.org/t/p/w780$it" }
            if (!session.isMovie) {
                // Gated, so a placeholder or id-like detail name falls through to
                // the card's own title instead of printing on the show line
                // (spec 2026-11-16).
                showTitle = upNextDisplayTitleOrNull(
                    detail.name,
                    !posterUrl.isNullOrBlank()
                )
                runtimeMinutes = detail.displayRuntimeMinutes()
                    ?: runtimeMinutes
            }
        }

        val mdblistHasArtwork =
            !posterUrl.isNullOrBlank() || !backdropUrl.isNullOrBlank()
        val mdblistResolvedName =
            upNextDisplayTitleOrNull(detail?.name, mdblistHasArtwork)
                ?: upNextDisplayTitleOrNull(detail?.title, mdblistHasArtwork)

        val mdblistIsZombie =
            dropsZombieCard(
                lookup = lookup,
                hasArtwork = mdblistHasArtwork,
                resolvedName = mdblistResolvedName
            )

        if (UP_NEXT_DIAGNOSTICS) {
            Log.d(
                "HOME_UPNEXT",
                upNextZombieDiagLine(
                    source = "mdblist",
                    parentId = navigationId,
                    lookup = lookup,
                    hasArtwork = mdblistHasArtwork,
                    resolvedName = mdblistResolvedName,
                    dropped = mdblistIsZombie
                )
            )
        }

        if (mdblistIsZombie) return null

        // The card's season/episode pair is settled AFTER the resolution below,
        // not here: this is a tracker session, and a session the tracker could
        // not place names no season. `session.season ?: 1` used to stand here,
        // which invented season 1 for it - the same "S1E1 is a lie" class of
        // bug the resolver's floor had, except this one was hardcoded and so
        // could never be corrected by a later resolution. The pair is taken
        // from `upNextCardEpisodePair` further down instead, which is the rule
        // the other rails' cards already print by.

        // The show's watched/total aired counts, its finale flags and the
        // episode the watched state points at, from the resolver the local and
        // Simkl cards already use. Without it an MDBList card carried no
        // episode counts, so its hero showed no "X of Y aired episodes
        // watched" line and it carried no next-episode-to-air either - which is
        // also what kept these cards out of the Upcoming rail. A viewer whose
        // tracker is MDBList had thinner cards than a Simkl one for no reason.
        //
        // Counts are wired only when THIS device has watched something of the
        // show. The gate stays as it was (this card's outputs do not change
        // here), but the reason it was written for is gone: the shared watched
        // state is no longer "this profile's completed rows plus Simkl's" - it
        // is the union of local rows, Simkl, Trakt and MDBList (see
        // preloadWatchedEpisodeStateForShow), so resolving would not invent a
        // "0 of 24" for a viewer part-way through on another TV. What still
        // needs the evidence is this PAUSED card's own pair, which is the
        // session's; the leg that resolves from the tracker's own history is
        // loadMdbListNextEpisodeUpNextItems, and it gates on nothing but the
        // snapshot.
        var episodesWatched: Int? = null
        var episodesTotal: Int? = null
        var episodesRemaining: Int? = null
        var targetIsSeasonFinale = false
        var targetIsSeriesFinale = false

        val tmdbShowId = detail?.id ?: session.tmdbId ?: 0

        val hasLocalProgress =
            !session.isMovie &&
                tmdbShowId > 0 &&
                runCatchingCancellable {
                    historyDao
                        .getCompletedForParents(
                            localHistoryParentIds(
                                navigationId,
                                tmdbShowId
                            )
                        )
                        .isNotEmpty()
                }.getOrDefault(false)

        val resolvedTarget =
            if (hasLocalProgress) {
                preloadWatchedEpisodeStateForShow(
                    parentId = navigationId,
                    tmdbShowId = tmdbShowId
                )

                resolveSeriesTargetFromSharedWatchedState(
                    parentId = navigationId,
                    tmdbId = tmdbShowId,
                    simklSeason = null,
                    simklEpisode = null
                )
            } else {
                null
            }

        if (resolvedTarget != null) {
            episodesWatched = resolvedTarget.episodesWatched
            episodesTotal = resolvedTarget.episodesTotal
            episodesRemaining = resolvedTarget.episodesRemaining
            targetIsSeasonFinale = resolvedTarget.isSeasonFinale
            targetIsSeriesFinale = resolvedTarget.isSeriesFinale
            episodeTitle = episodeTitle ?: resolvedTarget.episodeTitle
        }

        // What this card prints, by the rule the Continue Watching cards use -
        // upNextCardEpisodePair, tested in UpNextCardEpisodePairTest - the
        // session's own episode when it names one, keeping the session's season
        // - which may be absent, and is then left absent rather than guessed -
        // and otherwise the resolved pair. Resolution runs only when this
        // device has watched something of the show, so an MDBList-only viewer
        // still gets the session's own numbers instead of an invented S1.
        if (!session.isMovie) {
            val cardPair =
                upNextCardEpisodePair(
                    rowSeason = session.season,
                    rowEpisode = session.episode,
                    resolvedSeason = resolvedTarget?.season,
                    resolvedEpisode = resolvedTarget?.episode
                )

            resolvedSeason =
                cardPair.first

            resolvedEpisode =
                cardPair.second
        }

        // The finale tags and the arrival chip describe the episode the CARD
        // shows, so the resolved target only speaks for them when the target IS
        // that episode - a session behind the watched frontier would otherwise
        // tag this card with another episode's finale.
        val targetIsCardEpisode =
            resolvedTarget != null &&
                resolvedTarget.season == resolvedSeason &&
                resolvedTarget.episode == resolvedEpisode

        // One shared rule, so a viewer without Simkl sees the same arrival
        // chips the Simkl cards have always had (see upNextArrivalBadge). A
        // film can never be a new season or a new episode.
        val badge =
            if (session.isMovie) {
                UpNextBadge.CONTINUE_WATCHING
            } else {
                upNextArrivalBadge(
                    isResume = isExplicitResume,
                    airDate =
                        resolvedTarget?.airDate
                            ?.takeIf { targetIsCardEpisode },
                    episode = resolvedEpisode
                )
            }

        val progressFraction =
            (session.progress / 100.0).coerceIn(0.0, 1.0)

        val durationMs = runtimeMinutes
            ?.takeIf { it > 0 }
            ?.times(60_000L)
            ?: 0L
        resolvedStartPositionMs =
            (durationMs * progressFraction).toLong()

        // The action word follows the badge, so the chip and the line under
        // the title cannot contradict each other ("NEW SEASON" over "Resume -
        // S2E1" was what a hardcoded prefix produced).
        val subtitle =
            if (session.isMovie) {
                "Resume movie"
            } else {
                upNextTrackerSubtitle(
                    prefix = upNextBadgePrefix(badge),
                    season = resolvedSeason,
                    episode = resolvedEpisode,
                    fallback = null
                )
            }

        // Never fall back to the navigation id, and never accept one as the
        // name either: "tmdb:12345" is not a title. The tracker's own title
        // field carries a raw id when ITS enrichment failed, which is also why
        // these cards arrive with no poster - a blank tile with an internal id
        // on it, sitting next to the same show's real card.
        val hasArtwork = !posterUrl.isNullOrBlank()
        val displayTitle =
            upNextDisplayTitleOrNull(detail?.name, hasArtwork)
                ?: upNextDisplayTitleOrNull(detail?.title, hasArtwork)
                ?: upNextDisplayTitleOrNull(session.title, hasArtwork)
                ?: return null

        return UpNextItem(
            id = "mdblist:${session.sessionId}",
            title = displayTitle,
            poster = posterUrl,
            badge = badge,
            resumeSource = ResumeSource.MDBLIST,
            showTitle = if (session.isMovie) null
            else showTitle ?: displayTitle,
            episodeTitle = episodeTitle,
            episodesWatched = episodesWatched,
            episodesTotal = episodesTotal,
            episodesRemaining = episodesRemaining,
            tmdbRating = detail?.voteAverage?.takeIf { it > 0.0 },
            runtimeMinutes = runtimeMinutes,
            // Time-left belongs to a card with something to resume. A session
            // at 0% is not one: its progress would report the episode's whole
            // runtime as "left" beside a NEXT UP chip (see upNextAdvanceTimes).
            remainingMinutes =
                if (isExplicitResume) {
                    calculateRemainingMinutesFromProgress(
                        runtimeMinutes = runtimeMinutes,
                        progress = session.progress.toFloat()
                    )
                } else {
                    null
                },
            subtitle = subtitle,
            progressPercent = if (isExplicitResume) {
                progressFraction.toFloat()
            } else {
                null
            },
            parentId = navigationId,
            parentType = if (session.isMovie) "movie" else "series",
            season = if (session.isMovie) null else resolvedSeason,
            episode = if (session.isMovie) null else resolvedEpisode,
            startPositionMs = resolvedStartPositionMs,
            recencyTimestamp = session.updatedAtMs,
            backdrop = backdropUrl,
            isSeasonFinale = targetIsCardEpisode && targetIsSeasonFinale,
            isSeriesFinale = targetIsCardEpisode && targetIsSeriesFinale,
            // The show's next UNAIRED episode, so this card can reach the
            // Upcoming rail on the same terms as a local or Simkl one.
            nextEpisodeAir = detail?.nextEpisodeToAir,
            tmdbId = tmdbShowId.takeIf { it > 0 } ?: session.tmdbId,
            playbackId = null
        )
    }

    /**
     * Trakt's paused sessions. Read whenever Trakt is configured - the resume
     * authority decides which card WINS a title, never whether a feed is read
     * (see ResumeAuthorityRules). Unlike Simkl's feed there is no watchlist half
     * here: Trakt's playback read is exactly the resume points.
     *
     * Tri-state since spec 2026-11-29 (G6): the read is the LIVE
     * `/sync/playback` call with no cached fallback, so it fails exactly when the
     * network is flaky - while the next-episode half, reading a cached snapshot,
     * still answers. A swallow-to-empty here therefore replaced the shared slot
     * with the next-episode cards alone and wiped the paused ones. Only the FETCH
     * is Failed; a session that cannot be resolved into a card still drops on its
     * own.
     */
    private suspend fun loadTraktUpNextItems(): TraktPausedUpNextResult {
        if (!traktRepository.isConfigured() || !traktRepository.hasToken()) {
            return TraktPausedUpNextResult.NotConfigured
        }

        // The FETCH decides the arm (spec 2026-11-29, G6). It used to degrade to
        // emptyList(), which the fan-out then arrived as `[] + next.items` -
        // replacing the slot and wiping the paused cards on a read that simply
        // did not answer. The live playback-sessions read has no cached
        // fallback, while the next-episode half serves one, so this happened
        // exactly when the network was flaky.
        val sessions =
            try {
                traktRepository.playbackSessions()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                return TraktPausedUpNextResult.Failed(e)
            }

        // A configured account with nothing paused is an ANSWER, not a failure.
        if (sessions.isEmpty()) return TraktPausedUpNextResult.Success(emptyList())

        val semaphore = Semaphore(TRAKT_UP_NEXT_CONCURRENCY)
        val items =
            coroutineScope {
                sessions
                    .map { session ->
                        async {
                            semaphore.withPermit {
                                runCatchingCancellable { buildTraktUpNextItem(session) }
                                    .getOrNull()
                            }
                        }
                    }
                    .toList()
                    .awaitAll()
                    .filterNotNull()
            }

        return TraktPausedUpNextResult.Success(items)
    }

    /**
     * One Continue Watching card from a paused Trakt session.
     *
     * Trakt reports a percentage, never a position, so the millisecond start is
     * derived from TMDB's runtime exactly as it is for MDBList's sessions. A
     * session for an episode this device has already completed is dropped (and
     * not mirrored back to Trakt - this app never writes progress on a read).
     */
    private suspend fun buildTraktUpNextItem(
        session: TraktPlaybackSession
    ): UpNextItem? {
        val navigationId = session.imdbId
            ?: session.tmdbId?.let { "tmdb:$it" }
            ?: return null

        if (!session.isMovie && session.season != null && session.episode != null) {
            val stale = listOfNotNull(
                session.imdbId,
                session.tmdbId?.let { "tmdb:$it" }
            ).any { parentId ->
                runCatchingCancellable {
                    historyDao.getCompletedForParent(parentId).any { row ->
                        row.season == session.season && row.episode == session.episode
                    }
                }.getOrDefault(false)
            }
            if (stale) return null
        }

        // The verdict, not just the detail: a Trakt session for an id that names
        // no title must not become a black card (see dropsZombieCard).
        val lookup = runCatchingCancellable {
            tmdbLookupSemaphore.withPermit {
                tmdbRepository.lookupDetailForRawId(
                    navigationId,
                    if (session.isMovie) "movie" else "series"
                )
            }
        }.getOrNull() ?: TmdbDetailLookup.Transient

        val detail = (lookup as? TmdbDetailLookup.Found)?.detail

        val posterUrl = detail?.posterPath
            ?.takeIf { it.isNotBlank() }
            ?.let { "${TmdbRepository.POSTER_BASE}$it" }
        val backdropUrl = detail?.backdropPath
            ?.takeIf { it.isNotBlank() }
            ?.let { "https://image.tmdb.org/t/p/w780$it" }
        val runtimeMinutes = detail?.displayRuntimeMinutes()

        val progressFraction = (session.progressPercent / 100.0).coerceIn(0.0, 1.0)
        val durationMs = runtimeMinutes?.takeIf { it > 0 }?.times(60_000L) ?: 0L

        val badge = UpNextBadge.CONTINUE_WATCHING
        val subtitle = if (session.isMovie) {
            "Resume movie"
        } else {
            upNextTrackerSubtitle(
                prefix = upNextBadgePrefix(badge),
                season = session.season,
                episode = session.episode,
                fallback = null
            )
        }

        val traktHasArtwork =
            !posterUrl.isNullOrBlank() || !backdropUrl.isNullOrBlank()
        val traktResolvedName =
            upNextDisplayTitleOrNull(detail?.name, traktHasArtwork)
                ?: upNextDisplayTitleOrNull(detail?.title, traktHasArtwork)

        val traktIsZombie =
            dropsZombieCard(
                lookup = lookup,
                hasArtwork = traktHasArtwork,
                resolvedName = traktResolvedName
            )

        if (UP_NEXT_DIAGNOSTICS) {
            Log.d(
                "HOME_UPNEXT",
                upNextZombieDiagLine(
                    source = "trakt",
                    parentId = navigationId,
                    lookup = lookup,
                    hasArtwork = traktHasArtwork,
                    resolvedName = traktResolvedName,
                    dropped = traktIsZombie
                )
            )
        }

        if (traktIsZombie) return null

        val displayTitle = upNextDisplayTitleOrNull(detail?.name, !posterUrl.isNullOrBlank())
            ?: upNextDisplayTitleOrNull(detail?.title, !posterUrl.isNullOrBlank())
            ?: upNextDisplayTitleOrNull(session.title, !posterUrl.isNullOrBlank())
            ?: return null

        return UpNextItem(
            id = "trakt:${session.sessionId}",
            title = displayTitle,
            poster = posterUrl,
            badge = badge,
            resumeSource = ResumeSource.TRAKT,
            showTitle =
                if (session.isMovie) {
                    null
                } else {
                    // Gated, like every other builder's show line (spec 2026-11-16).
                    upNextDisplayTitleOrNull(detail?.name, !posterUrl.isNullOrBlank())
                        ?: displayTitle
                },
            episodeTitle = session.episodeTitle,
            tmdbRating = detail?.voteAverage?.takeIf { it > 0.0 },
            runtimeMinutes = runtimeMinutes,
            remainingMinutes = calculateRemainingMinutesFromProgress(
                runtimeMinutes = runtimeMinutes,
                progress = session.progressPercent.toFloat()
            ),
            subtitle = subtitle,
            progressPercent = progressFraction.toFloat(),
            parentId = navigationId,
            parentType = if (session.isMovie) "movie" else "series",
            season = if (session.isMovie) null else session.season,
            episode = if (session.isMovie) null else session.episode,
            startPositionMs = (durationMs * progressFraction).toLong(),
            recencyTimestamp = parseTimestampMillis(session.pausedAt),
            backdrop = backdropUrl,
            tmdbId = detail?.id ?: session.tmdbId
        )
    }

    /**
     * Trakt's NEXT-EPISODE leg (Slice A, X1).
     *
     * Fills the half its paused-session leg cannot: a show the account has
     * watched but is not paused in the middle of. Read from the `/sync/watched`
     * snapshot the app already fetches and caches - the same snapshot the Upcoming
     * rail's Trakt half reads - so in the common case this costs a lookup, never
     * a request. Every page failure degrades to the previous snapshot (see
     * `TraktRepository.watchedSnapshot`), which is why [TraktNextUpResult.Failed]
     * only fires when the read could not be made at all.
     *
     * Series only: a movie has no next episode, and paused movie sessions
     * already keep Continue Watching's movie half. Rows are taken in the
     * snapshot's own order (most recently watched first) and trimmed like every
     * other leg; resolution runs under the paused leg's concurrency bound.
     */
    private suspend fun loadTraktNextEpisodeUpNextItems(): TraktNextUpResult {
        if (!traktRepository.isConfigured() || !traktRepository.hasToken()) {
            return TraktNextUpResult.NotConfigured
        }

        return try {
            val snapshot = traktRepository.watchedSnapshot()

            // Started shows with an id we can name: the "started" gate (a show
            // with no watched episode proves nothing) and the identity chain,
            // applied before any TMDB work.
            val rows =
                snapshot.shows
                    .asSequence()
                    .filter { row -> row.episodes.isNotEmpty() }
                    .mapNotNull { row ->
                        traktNextEpisodeParentId(row)?.let { parentId ->
                            parentId to row
                        }
                    }
                    .toList()

            val semaphore = Semaphore(TRAKT_UP_NEXT_CONCURRENCY)
            val items =
                coroutineScope {
                    rows
                        .map { (parentId, row) ->

                            async {

                                semaphore.withPermit {

                                    // One unresolvable show drops that row
                                    // only, as every tracker builder does.
                                    runCatchingCancellable {
                                        buildTrackerNextEpisodeUpNextItem(
                                            parentId = parentId,
                                            watchedEpisodes = row.episodes,
                                            idPrefix = "trakt:next:",
                                            resumeSource = ResumeSource.TRAKT,
                                            diagSource = "trakt"
                                        )
                                    }.getOrNull()
                                }
                            }
                        }
                        .awaitAll()
                        .filterNotNull()
                }

            Log.d(
                "HOME_UPNEXT",
                "TRAKT next-up load succeeded: " +
                    "raw=${snapshot.shows.size}, " +
                    "resolved=${items.size}"
            )

            TraktNextUpResult.Success(items)

        } catch (e: kotlinx.coroutines.CancellationException) {

            throw e

        } catch (e: Exception) {

            Log.e(
                "HOME_UPNEXT",
                "TRAKT next-up load failed: ${e.message}",
                e
            )

            TraktNextUpResult.Failed(e)
        }
    }

    /**
     * The id the rest of the app knows a Trakt row's show by: the IMDb flavour
     * first, then `tmdb:<n>`, then any other canonical form - the same chain
     * `traktCaughtUpCandidates` uses, so the same show arriving from two sources
     * collapses instead of doubling. Null for a row with no usable id: never
     * guessed at.
     */
    private fun traktNextEpisodeParentId(row: TraktShowWatch): String? =
        row.idKeys.firstOrNull { key -> key.startsWith("tt") }
            ?: row.idKeys.firstOrNull { key -> key.startsWith("tmdb:") }
            ?: row.idKeys.firstOrNull()

    /**
     * One anime leg's Continue Watching cards (spec 2026-11-13, F2).
     *
     * Read-only and account-free: a public list, a username, no token. The three
     * answers are the same three the other legs have - NotConfigured clears the
     * slot, Failed leaves its previous cards standing, and an answer (even an
     * empty one) replaces it. That last distinction is the whole reason a private
     * profile is not reported as an empty list.
     *
     * [buildTrackerNextEpisodeUpNextItem] does the rail work itself: the TMDB
     * detail, the watched-state union and the season walk that decides the next
     * episode. This leg only supplies the identity and how much of the show the
     * viewer has watched.
     */
    /**
     * One Kitsu Continue Watching read, at [maxPages] pages (spec 2026-11-29,
     * audit G14).
     *
     * The fast paint and the completion pass are the same read at two budgets, so
     * the CURRENT slice, the card prefix and the source live here once - the
     * other two anime legs keep their own call because they read in one response
     * and never need a second pass.
     */
    private suspend fun loadKitsuNextUpItems(
        username: String?,
        maxPages: Int
    ): AnimeNextUpResult =
        loadAnimeUpNextItems(
            read = {
                AnimeTrackerLegs.readKitsu(
                    username,
                    KitsuSlice.CURRENT,
                    maxPages,
                    getApplication()
                )
            },
            idPrefix = "kitsu:next:",
            resumeSource = ResumeSource.KITSU,
            diagSource = "kitsu"
        )

    private suspend fun loadAnimeUpNextItems(
        read: suspend () -> AnimeTrackerRead,
        idPrefix: String,
        resumeSource: ResumeSource,
        diagSource: String
    ): AnimeNextUpResult {
        val answered =
            try {
                read()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("HOME_UPNEXT", "$diagSource next-up read failed: ${e.message}", e)
                return AnimeNextUpResult.Failed(e)
            }

        return when (answered) {
            AnimeTrackerRead.NotConfigured -> AnimeNextUpResult.NotConfigured

            is AnimeTrackerRead.Unreadable -> {
                // A private profile, an unknown username or a body we cannot read:
                // nothing readable is not the same as nothing tracked, so the
                // slot is cleared rather than replaced with a confident empty.
                Log.i("HOME_UPNEXT", "$diagSource list unreadable: ${answered.reason}")
                AnimeNextUpResult.NotConfigured
            }

            is AnimeTrackerRead.Failed -> AnimeNextUpResult.Failed(answered.error)

            is AnimeTrackerRead.Ok -> {
                val entries =
                    answered.entries
                        .filter { entry ->
                            entry.status == AnimeTrackerStatus.IN_PROGRESS && entry.progress > 0
                        }

                val items =
                    coroutineScope {
                        entries
                            .map { entry ->
                                async {
                                    runCatchingCancellable {
                                        buildAnimeUpNextItem(
                                            entry = entry,
                                            idPrefix = idPrefix,
                                            resumeSource = resumeSource,
                                            diagSource = diagSource
                                        )
                                    }.getOrNull()
                                }
                            }
                            .toList()
                            .awaitAll()
                            .filterNotNull()
                    }

                if (UP_NEXT_DIAGNOSTICS) {
                    Log.d(
                        "HOME_UPNEXT",
                        "$diagSource next-up: entries=${answered.entries.size} " +
                            "in-progress=${entries.size} resolved=${items.size}" +
                            if (answered.complete) "" else " (truncated)"
                    )
                }

                // `complete` rides the answer so the caller can republish the
                // slot after a background completion pass (spec 2026-11-29,
                // audit G14 F3): a truncated read is a first paint, not the
                // slice, and the cards above are still worth showing now.
                AnimeNextUpResult.Success(items, complete = answered.complete)
            }
        }
    }

    /** One anime leg entry as a Continue Watching card, or null. */
    private suspend fun buildAnimeUpNextItem(
        entry: AnimeTrackerEntry,
        idPrefix: String,
        resumeSource: ResumeSource,
        diagSource: String
    ): UpNextItem? {
        val parentId = AnimeTrackerRail.parentIdFor(tmdbRepository, entry.titles) ?: return null
        val watchedEpisodes =
            AnimeTrackerRail.watchedPairs(tmdbRepository, parentId, entry.progress)
        if (watchedEpisodes.isEmpty()) return null

        return buildTrackerNextEpisodeUpNextItem(
            parentId = parentId,
            watchedEpisodes = watchedEpisodes,
            idPrefix = idPrefix,
            resumeSource = resumeSource,
            diagSource = diagSource
        )
    }

    /**
     * The anime legs' caught-up candidates, for the Upcoming rail.
     *
     * A show the viewer has FINISHED on AniList/Kitsu is exactly an Upcoming
     * candidate: there is nothing left to resume, and its next episode is what
     * the viewer is waiting for (the same rule the Simkl caught-up leg applies).
     * Every half fails soft, so a missing username, a private list or a failed
     * read simply contributes no candidates.
     */
    /**
     * Completes Kitsu's COMPLETED slice off the build's path and republishes
     * Upcoming when it lands (spec 2026-11-29, audit G14 F3).
     *
     * Why it is not simply awaited: the crawl is several one-second-spaced
     * requests, and the rail must not wait for it - the fast pages already put
     * this leg's caught-up shows on screen. Why a refresh bump instead of a
     * direct slot: caught-up candidates are an input to the Upcoming build, so
     * "republish the slot" IS the rebuild - and it is cheap, because the
     * completed slice is cached by the leg and the rebuild reads it without a
     * single request.
     *
     * One pass per cooldown window (see `claimKitsuCompletion`), and a failed
     * pass changes nothing: the fast cards stand.
     */
    private fun requestKitsuCaughtUpCompletion() {
        val username = AnimeAccountResolver.kitsuUsername(getApplication())
        if (!AnimeTrackerLegs.claimKitsuCompletion(username, KitsuSlice.COMPLETED)) return

        viewModelScope.launch {
            val completed =
                runCatchingCancellable {
                    AnimeTrackerLegs.readKitsu(
                        username,
                        KitsuSlice.COMPLETED,
                        KitsuSliceRules.COMPLETE_MAX_PAGES,
                        getApplication()
                    )
                }.getOrNull()

            if (completed !is AnimeTrackerRead.Ok || !completed.complete) {
                Log.w(
                    "HOME_UPNEXT",
                    "KITSU caught-up completion did not land; fast-path candidates stand"
                )
                return@launch
            }

            Log.i(
                "HOME_UPNEXT",
                "KITSU caught-up completion: ${completed.entries.size} completed entries; " +
                    "republishing Upcoming"
            )
            _refreshTrigger.value += 1
        }
    }

    private suspend fun loadAnimeCaughtUpCandidates(
        known: Set<String> = emptySet()
    ): List<CaughtUpShowCandidate> {
        val reads =
            listOf(
                "anilist" to suspend {
                    AnimeTrackerLegs.readAniList(
                        AnimeAccountResolver.ensureAniListUsername(getApplication()),
                        getApplication()
                    )
                },
                // The COMPLETED slice, read from the server (spec 2026-11-29,
                // audit G14): the caught-up path filters for COMPLETED, so a
                // 40-row mixed cut is no longer what it reads.
                "kitsu" to suspend {
                    AnimeTrackerLegs.readKitsu(
                        AnimeAccountResolver.ensureKitsuUsername(getApplication()),
                        KitsuSlice.COMPLETED,
                        context = getApplication()
                    )
                },
                // MAL is the third anime leg and the only one that needs an
                // account (its list read is OAuth-only): connected, it feeds the
                // same caught-up candidates; not connected, it contributes
                // nothing and every other leg is unaffected.
                "mal" to suspend {
                    com.kennyb1201.kbstream.data.mal.MalLegs.readMyList(getApplication())
                }
            )

        val candidates = ArrayList<CaughtUpShowCandidate>()
        // The set each service's read is judged against: what the earlier legs
        // admitted, then what each service before this one admitted in turn. A
        // show completed on AniList and Kitsu is admitted once, by the service
        // read first (AniList, Kitsu, MAL - the list above).
        val admitted = known.toMutableSet()

        for ((source, read) in reads) {
            val answered =
                try {
                    read()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("HOME_UPNEXT", "$source caught-up read failed: ${e.message}", e)
                    continue
                }

            val read = answered as? AnimeTrackerRead.Ok ?: continue
            val entries = read.entries

            // A COMPLETED slice that stopped on the fast budget is completed in
            // the background and Upcoming is republished when it lands (G14 F3):
            // the fast cards already on the rail are the first paint, and a
            // completion that fails changes nothing on screen.
            if (source == "kitsu" && !read.complete) {
                requestKitsuCaughtUpCompletion()
            }

            // The covered shows' pairs (spec 2026-11-29, G2): the skip saves
            // this leg a slot, and the merge folds these into the earlier
            // leg's candidate instead of the finale being lost with the
            // duplicate. The calendar's call does not pass this, so its own
            // candidate assembly is unchanged.
            val knownEvidence = ArrayList<CaughtUpShowCandidate>()
            val caughtUp =
                AnimeTrackerRail.caughtUpCandidates(
                    tmdb = tmdbRepository,
                    entries = entries,
                    source = source,
                    max = MAX_ANIME_CAUGHT_UP_CANDIDATES,
                    known = admitted,
                    knownEvidence = knownEvidence
                )
            candidates += caughtUp
            candidates += knownEvidence
            admitted += upNextIdentities(caughtUp)

            // A CURRENT entry advertises its next UNAIRED episode (spec
            // 2026-11-29, F1/F2) - the Continue Watching card beside it keeps
            // offering the next unwatched AIRED one. Derived from the SAME read
            // above: one HTTP read per service per rebuild, never a second one
            // for this list. MAL joins the fold too (spec 2026-11-30): the guard
            // that kept it COMPLETED-only here was scoped on the belief that MAL's
            // writes were unwired, which was already false at that tip.
            candidates +=
                AnimeTrackerRail.inProgressCandidates(
                    tmdb = tmdbRepository,
                    entries = entries,
                    source = source,
                    max = MAX_ANIME_IN_PROGRESS_CANDIDATES
                )
        }

        return candidates
    }

    /**
     * The BingeCat next-episode leg (Slice A, X3).
     *
     * Its three gates, then one paged history read. The ORDER matters: the
     * repository answers `null` both for a gate and for a failed page, so the
     * gates are checked here first - past them a `null` can only mean the read
     * failed, and that is [BingeCatNextUpResult.Failed] rather than an empty
     * history (a partial timeline would hide a card the evidence supports, and
     * an arriving empty list would wipe the slot's previous cards).
     *
     * One read per Continue Watching build: the snapshot is handed to each
     * card's preload so the watched-state union does not re-page the feed per
     * show (see [preloadWatchedEpisodeStateForShow]).
     */
    private suspend fun loadBingeCatUpNextItems(): BingeCatNextUpResult {
        val repository = bingecatRepository

        if (!repository.isReady()) return BingeCatNextUpResult.NotConfigured

        if (!BingeCatWriteRules.hasHistoryReadScope(repository.accountScope())) {
            return BingeCatNextUpResult.NotConfigured
        }

        var readFailure: Throwable? = null
        val snapshot =
            try {
                repository.watchedHistorySnapshot()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                readFailure = e
                null
            }

        if (snapshot == null) {
            val error =
                readFailure ?: IllegalStateException("BingeCat watched history read failed")
            // This cycle's answer is a failure, so the suppression revalidation
            // (spec 2026-11-29, G5) must not reuse an older snapshot as if it
            // were today's: a failed BingeCat read is a no-answer.
            suppressionBingeCatHistory = BingeCatHistoryRead.Failed
            Log.e(
                "HOME_UPNEXT",
                "BINGECAT next-up load failed: ${error.message}",
                error
            )
            return BingeCatNextUpResult.Failed(error)
        }

        // The leg just paid for this read; the suppression revalidation reuses it
        // rather than paging the feed again (spec 2026-11-29, G5).
        suppressionBingeCatHistory = BingeCatHistoryRead.Read(snapshot)

        val semaphore = Semaphore(BINGECAT_UP_NEXT_CONCURRENCY)
        val items =
            coroutineScope {
                snapshot.shows
                    .filter { show -> show.episodes.isNotEmpty() }
                    // The newest shows first, and only so many of them: the
                    // feed is newest-first, and the 19:55 TCL paste shows what
                    // the whole history costs there - `cwFeed: feed=BINGECAT
                    // launched=+724ms arrived=+113544ms cards=227`, 113 seconds
                    // for one leg on a 1.7GB box, while the rail had already
                    // painted its cards 110 seconds earlier.
                    .take(MAX_BINGECAT_UP_NEXT_SHOWS)
                    .map { show ->

                        async {

                            semaphore.withPermit {

                                runCatchingCancellable {
                                    buildTrackerNextEpisodeUpNextItem(
                                        parentId = show.parentId,
                                        watchedEpisodes = show.episodes,
                                        idPrefix = "bingecat:next:",
                                        resumeSource = ResumeSource.BINGECAT,
                                        diagSource = "bingecat",
                                        bingeCatHistory =
                                            BingeCatHistoryRead.Read(snapshot)
                                    )
                                }.getOrNull()
                            }
                        }
                    }
                    .awaitAll()
                    .filterNotNull()
            }

        Log.d(
            "HOME_UPNEXT",
            "BINGECAT next-up load succeeded: " +
                "raw=${snapshot.shows.size}, " +
                "resolved=${items.size}"
        )

        return BingeCatNextUpResult.Success(items)
    }

    /**
     * One Continue Watching "next up" card from a tracker's watched snapshot
     * (Slice A: the Trakt and BingeCat legs share this one shape).
     *
     * Neither snapshot carries a title, art or timestamp (the wire rows are an
     * id plus episodes), so the card is built exactly like the Simkl leg's: a
     * TMDB detail for name/art/rating, the zombie gate, then the shared watched
     * state and the season walk for the target episode. The walk - not the
     * tracker - decides the pair: the snapshot's furthest-watched episode is
     * only where it starts. A null target means the show is caught up (or
     * nothing has aired), and that is Upcoming's card, not Continue Watching's.
     *
     * [recencyTimestamp] is deliberately 0. Neither snapshot carries a per-show
     * time, and inventing one from row order would rank a stale row above a
     * fresh one; the rail's comparator sorts a timestamp-less card last inside
     * its tier, and a twin with a real timestamp lends the cluster its recency.
     */
    private suspend fun buildTrackerNextEpisodeUpNextItem(
        parentId: String,
        watchedEpisodes: Set<Pair<Int, Int>>,
        idPrefix: String,
        resumeSource: ResumeSource,
        diagSource: String,
        bingeCatHistory: BingeCatHistoryRead? = null
    ): UpNextItem? {

        // Where the walk starts from: the furthest episode with a play, exactly
        // as the Simkl leg passes the feed's own (season, episode). The callers
        // already skip rows with nothing watched; this is the same "started"
        // gate stated once more at the read.
        val furthestWatched =
            watchedEpisodes.maxWithOrNull(
                compareBy<Pair<Int, Int>> { pair -> pair.first }
                    .thenBy { pair -> pair.second }
            )
                ?: return null

        val lookup =
            runCatchingCancellable {
                tmdbLookupSemaphore.withPermit {
                    tmdbRepository.lookupDetailForRawId(
                        parentId,
                        "series"
                    )
                }
            }.getOrNull() ?: TmdbDetailLookup.Transient

        val detail = (lookup as? TmdbDetailLookup.Found)?.detail

        val posterUrl = detail?.posterPath
            ?.takeIf { it.isNotBlank() }
            ?.let { "${TmdbRepository.POSTER_BASE}$it" }
        val backdropUrl = detail?.backdropPath
            ?.takeIf { it.isNotBlank() }
            ?.let { "https://image.tmdb.org/t/p/w780$it" }

        val hasArtwork =
            !posterUrl.isNullOrBlank() || !backdropUrl.isNullOrBlank()
        val resolvedName =
            upNextDisplayTitleOrNull(detail?.name, hasArtwork)
                ?: upNextDisplayTitleOrNull(detail?.title, hasArtwork)

        val isZombie =
            dropsZombieCard(
                lookup = lookup,
                hasArtwork = hasArtwork,
                resolvedName = resolvedName
            )

        if (UP_NEXT_DIAGNOSTICS) {
            Log.d(
                "HOME_UPNEXT",
                upNextZombieDiagLine(
                    source = diagSource,
                    parentId = parentId,
                    lookup = lookup,
                    hasArtwork = hasArtwork,
                    resolvedName = resolvedName,
                    dropped = isZombie
                )
            )
        }

        if (isZombie) return null

        // Both snapshots carry no title (F10), so the name has to come from
        // TMDB. No name is no card - the same rule the MDBList builder applies
        // to a row that can name itself only by an internal id.
        val displayTitle =
            upNextDisplayTitleOrNull(detail?.name, !posterUrl.isNullOrBlank())
                ?: upNextDisplayTitleOrNull(detail?.title, !posterUrl.isNullOrBlank())
                ?: return null

        val numericTmdbId = detail?.id ?: 0

        // The tracker's plays go into the same per-show union the local and
        // Simkl legs resolve against - without this the walk would answer S1E1
        // for a show the viewer is part-way through.
        preloadWatchedEpisodeStateForShow(
            parentId = parentId,
            tmdbShowId = numericTmdbId,
            bingeCatHistory = bingeCatHistory
        )

        val resolvedTarget =
            resolveSeriesTargetFromSharedWatchedState(
                parentId = parentId,
                tmdbId = numericTmdbId,
                simklSeason = furthestWatched.first,
                simklEpisode = furthestWatched.second
            ) ?: return null

        // The walk answered, but with nothing left to watch: a show whose
        // queued next episode runs ahead of TMDB's aired set keeps the pair it
        // knows, and the totals are what say it is caught up (X1b).
        if (resolvedTarget.isCaughtUpByTotals()) return null

        val badge =
            upNextArrivalBadge(
                isResume = resolvedTarget.isResume,
                airDate = resolvedTarget.airDate,
                episode = resolvedTarget.episode
            )

        val subtitle =
            upNextTrackerSubtitle(
                prefix = upNextBadgePrefix(badge),
                season = resolvedTarget.season,
                episode = resolvedTarget.episode,
                fallback = null
            )

        // Upcoming reads _upNext, so a stale next_episode_to_air on this card
        // would leak into the schedule: repaired against the final target pair
        // exactly as the Simkl leg repairs its capture.
        val nextAir =
            detail?.let { fetched ->
                nextAirForResolvedTarget(
                    detail = fetched,
                    imdbId = parentId.takeIf { it.startsWith("tt", ignoreCase = true) },
                    resolvedSeason = resolvedTarget.season,
                    resolvedEpisode = resolvedTarget.episode,
                    captured = fetched.nextEpisodeToAir
                )
            }

        return UpNextItem(
            id = "$idPrefix$parentId",
            title = displayTitle,
            poster = posterUrl,
            badge = badge,
            resumeSource = resumeSource,
            // Gated, like every other builder's show line (spec 2026-11-16).
            showTitle = upNextDisplayTitleOrNull(detail?.name, !posterUrl.isNullOrBlank())
                ?: displayTitle,
            episodeTitle = resolvedTarget.episodeTitle,
            episodeDescription = resolvedTarget.episodeDescription,
            tmdbRating = detail?.voteAverage?.takeIf { it > 0.0 },
            imdbRating = resolvedTarget.episodeRating,
            runtimeMinutes =
                resolvedTarget.runtimeMinutes ?: detail?.displayRuntimeMinutes(),
            episodesRemaining = resolvedTarget.episodesRemaining,
            episodesWatched = resolvedTarget.episodesWatched,
            episodesTotal = resolvedTarget.episodesTotal,
            episodeThumbnail = resolvedTarget.episodeThumbnail,
            backdrop = backdropUrl,
            subtitle = subtitle,
            parentId = parentId,
            parentType = "series",
            season = resolvedTarget.season,
            episode = resolvedTarget.episode,
            episodeStreamId = resolvedTarget.streamId,
            startPositionMs = resolvedTarget.startPositionMs,
            isSeasonFinale = resolvedTarget.isSeasonFinale,
            isSeriesFinale = resolvedTarget.isSeriesFinale,
            nextEpisodeAir = nextAir,
            tmdbId = detail?.id,
            recencyTimestamp = 0L
        )
    }

    /**
     * A wordmark for a Simkl card whose tracker carried none (F4).
     *
     * fanart's id spaces differ by kind - movies by TMDB id, shows by TVDB id -
     * and a show's TVDB twin is already resolvable off the same `/external_ids`
     * answer the IMDb resolution uses, so this costs no new id work. Entirely
     * fail-soft: no key, no twin, no art, offline all answer null, which is the
     * card drawing its title text exactly as it did before.
     */
    /**
     * A backdrop for a Simkl card whose tracker and TMDB lookups both left one
     * empty (F5). Same one-call, same cache, same fail-soft answer as
     * [fanartClearlogoFallback] - and the same TMDB-first rule: a card that has
     * a backdrop never reaches it.
     */
    private suspend fun fanartBackdropFallback(
        tmdbId: Int?,
        mediaType: String
    ): String? {
        val isMovie = TmdbRepository.normalizeMediaType(mediaType) != "series"
        val id = if (isMovie) {
            tmdbId
        } else {
            tmdbId?.let { runCatchingCancellable { tmdbRepository.resolveTvdbId(it, "series") }.getOrNull() }
        }
        val fanartUrl = fanartArtRepository.backdrop(
            kind = if (isMovie) FanartKind.Movie else FanartKind.Tv,
            id = id
        )
        if (!fanartUrl.isNullOrBlank()) return fanartUrl
        // F4: TVDB background is the LAST rung, after TMDB and Fanart both miss.
        if (!isMovie && id != null) {
            return runCatchingCancellable {
                TvdbArtworkRepository.backdrop(getApplication(), id)
            }.getOrNull()
        }
        return null
    }

    private suspend fun fanartClearlogoFallback(
        tmdbId: Int?,
        mediaType: String
    ): String? {
        val isMovie = TmdbRepository.normalizeMediaType(mediaType) != "series"
        val id = if (isMovie) {
            tmdbId
        } else {
            tmdbId?.let { runCatchingCancellable { tmdbRepository.resolveTvdbId(it, "series") }.getOrNull() }
        }
        return fanartArtRepository.clearlogo(
            kind = if (isMovie) FanartKind.Movie else FanartKind.Tv,
            id = id
        )
    }

    /**
     * One Simkl item as a Continue Watching card, or null.
     *
     * [dropWhenCaughtUp] is the CONTINUE WATCHING half of the level-simkl rule
     * (spec 2026-11-29, G8). The other caller, `loadCaughtUpUpcomingItems`,
     * builds caught-up candidates on purpose - their pair is null by
     * construction and the card's job is to carry the next UNAIRED episode to
     * the Upcoming rail - so it leaves the flag off and the builder keeps its
     * answer for them. Only Continue Watching passes [dropWhenCaughtUp] = true,
     * where a show the resolver counts as finished is not a resume card.
     */
    private suspend fun buildSimklUpNextItem(
        item: SimklContinueWatchingItem,
        dropWhenCaughtUp: Boolean = false
    ): UpNextItem? {

        val navigationId =
            item.imdbId
                ?: item.tmdbId?.let {
                    "tmdb:$it"
                }
                ?: item.simklId?.let {
                    "simkl:$it"
                }

        if (
            navigationId.isNullOrBlank()
        ) {
            return null
        }

        var posterUrl =
            item.posterUrl

        // Name resolved from TMDB, used when the tracker's own title is
        // missing or is an internal id (see [upNextDisplayTitleOrNull]).
        var resolvedName: String? = null

        val recencyTimestamp =
            parseTimestampMillis(
                item.lastWatchedAt
            )

        val isExplicitResume =
            item.source == "playback" &&
                (item.progress ?: 0f) > 0f

        var badge =
            if (isExplicitResume) {
                UpNextBadge.CONTINUE_WATCHING
            } else {
                UpNextBadge.NEXT_UP
            }

        // Nullable: the resolution below can replace it with the badge's pair,
        // and a card whose pair is unknown keeps the tracker's own line (see
        // upNextTrackerSubtitle).
        var subtitle: String? =
            buildSimklSubtitle(
                item,
                isExplicitResume
            )

        var showTitle: String? = null
        var episodeTitle: String? = null
        var episodeDescription: String? = null
        var tmdbRating: Double? = null
        var episodeThumbnail: String? = null
        var episodeRating: Double? = null
        var backdropUrl: String? = null
        var runtimeMinutes: Int? = null
        var episodesWatched: Int? = null
var episodesTotal: Int? = null
        var episodesRemaining: Int? = null

        var resolvedSeason =
            item.season

        var resolvedEpisode =
            item.episode

        var resolvedStreamId:
            String? = null

        var resolvedStartPositionMs =
            0L

        // Finale flags from the resolved target (last aired episode of its
        // season / of the show). Used to tag the card SEASON/SERIES FINALE
        // instead of the plain resume/next-up tags.
        var targetIsSeasonFinale =
            false

        var targetIsSeriesFinale =
            false

        val needsTmdbLookup =
            true

        // "Next episode to air" captured from the TMDB detail fetched
        // below; threaded onto the built UpNextItem for the Upcoming rail.
        var capturedNextAirInfo: TmdbEpisodeAirInfo? = null

        // The detail itself, kept for the Upcoming rail's stale-field repair
        // (see [nextAirForResolvedTarget]): the capture above happens before
        // the tracker's target pair is resolved, and the repair needs the
        // season list and the show id from the same response.
        var upcomingDetail: TmdbDetail? = null

        // TMDB show id resolved with the detail (Upcoming title fallback).
        var capturedTmdbId: Int? = null

        // What TMDB said about the SESSION's id - kept, not collapsed into a
        // null, so this builder can tell a dead id (drop the card) from an
        // outage (keep it). This is the tracker half of the zombie fix: these
        // cards passed every title gate on the tracker's own name, so a session
        // for an id that names no title rendered as the same black tile the
        // local path drops (see dropsZombieCard).
        var simklLookup: TmdbDetailLookup = TmdbDetailLookup.Transient

        if (needsTmdbLookup) {

            val lookup =
                try {

                    tmdbLookupSemaphore
                        .withPermit {

                            tmdbRepository
                                .lookupDetailForRawId(
                                    navigationId,
                                    item.mediaType
                                )
                        }

                } catch (_: Exception) {
                    TmdbDetailLookup.Transient
                }

            simklLookup = lookup
            val detail = (lookup as? TmdbDetailLookup.Found)?.detail

            // Capture the next aired episode for the Upcoming rail — the
            // detail response is already fetched here.
            capturedNextAirInfo = detail?.nextEpisodeToAir
            capturedTmdbId = detail?.id
            upcomingDetail = detail

            if (
                posterUrl.isNullOrBlank()
            ) {

                posterUrl =
                    detail
                        ?.posterPath
                        ?.let {
                            "${TmdbRepository.POSTER_BASE}$it"
                        }
            }

            // Populate display metadata from TMDB.
            if (detail != null) {

                backdropUrl =
                    detail.backdropPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "https://image.tmdb.org/t/p/w780$it" }

                resolvedName =
                    upNextDisplayTitleOrNull(
                        detail.name,
                        !posterUrl.isNullOrBlank()
                    )
                        ?: upNextDisplayTitleOrNull(
                            detail.title,
                            !posterUrl.isNullOrBlank()
                        )

                showTitle =
                    if (item.mediaType == "series") {
                        // Gated for the same reason as the MDBList leg's: the
                        // show line never prints a blank, an id or the
                        // placeholder when the card has a real title.
                        upNextDisplayTitleOrNull(
                            detail.name,
                            !posterUrl.isNullOrBlank()
                        )
                    } else {
                        null
                    }

                tmdbRating =
                    detail.voteAverage
                        ?.takeIf {
                            it > 0.0
                        }

                runtimeMinutes =
                    detail.displayRuntimeMinutes()
            }

            // The zombie gate: a dead id, no art on the session and nothing
            // TMDB resolved is a card that can only print the tracker's own
            // title over a black tile. The tracker's title does NOT save it -
            // it is the same stored string the local zombie rows carry.
            val simklHasArtwork =
                !posterUrl.isNullOrBlank() || !backdropUrl.isNullOrBlank()

            val simklIsZombie =
                dropsZombieCard(
                    lookup = simklLookup,
                    hasArtwork = simklHasArtwork,
                    resolvedName = resolvedName
                )

            if (UP_NEXT_DIAGNOSTICS) {
                Log.d(
                    "HOME_UPNEXT",
                    upNextZombieDiagLine(
                        source = "simkl",
                        parentId = navigationId,
                        lookup = simklLookup,
                        hasArtwork = simklHasArtwork,
                        resolvedName = resolvedName,
                        dropped = simklIsZombie
                    )
                )
            }

            if (simklIsZombie) return null

            if (
                item.mediaType == "series" &&
                (
                    detail?.id != null ||
                        !item.imdbId.isNullOrBlank()
                    )
            ) {

                val showLookupKey =
                    item.imdbId
                        ?: navigationId

                val numericTmdbId =
                    detail?.id ?: 0

                preloadWatchedEpisodeStateForShow(
                    parentId =
                        showLookupKey,

                    tmdbShowId =
                        numericTmdbId
                )

                val resolvedTarget =
                    resolveSeriesTargetFromSharedWatchedState(
                        parentId =
                            showLookupKey,

                        tmdbId =
                            numericTmdbId,

                        simklSeason =
                            item.season,

                        simklEpisode =
                            item.episode
                    )

                if (
                    resolvedTarget == null
                ) {

                    // Gate 1 (spec 2026-11-29, G8): the resolver answered
                    // nothing, and it only ever does that for a show it
                    // COUNTED - a failed season walk falls through to the known
                    // pair instead (see
                    // resolveSeriesTargetFromSharedWatchedState). For Continue
                    // Watching that verdict is "nothing left to watch", so the
                    // card goes. The Upcoming caller leaves the flag off and
                    // still gets its card, which is why this is a flag and not a
                    // rule of the builder: its candidates are caught up BY
                    // CONSTRUCTION and exist to carry a next UNAIRED episode.
                    if (dropWhenCaughtUp) {
                        if (UP_NEXT_DIAGNOSTICS) {
                            Log.d(
                                "HOME_UPNEXT",
                                upNextSimklGateDiagLine(
                                    sourceId = navigationId,
                                    title = item.title,
                                    season = item.season,
                                    episode = item.episode,
                                    gate = "resolver-null"
                                )
                            )
                        }

                        return null
                    }
                } else {

                    // Gate 2: the same call the shared tracker builder makes
                    // (see buildTrackerNextEpisodeUpNextItem). With an AIRED
                    // hint the resolver answers the known pair and the totals
                    // that say nothing is left rather than null (an unaired
                    // hint is refused outright, spec 2026-11-30) - so THIS is
                    // the gate a finished Simkl show actually hits, and without
                    // it the card advertised the episode just watched. Null
                    // totals keep the card: an unreadable state cannot prove a
                    // backlog is finished.
                    if (dropWhenCaughtUp && resolvedTarget.isCaughtUpByTotals()) {
                        if (UP_NEXT_DIAGNOSTICS) {
                            Log.d(
                                "HOME_UPNEXT",
                                upNextSimklGateDiagLine(
                                    sourceId = navigationId,
                                    title = item.title,
                                    season = item.season,
                                    episode = item.episode,
                                    gate = "caught-up"
                                )
                            )
                        }

                        return null
                    }

                    resolvedSeason =
                        resolvedTarget.season

                    resolvedEpisode =
                        resolvedTarget.episode

                    resolvedStreamId =
                        resolvedTarget.streamId

                    resolvedStartPositionMs =
                        resolvedTarget.startPositionMs

         runtimeMinutes =
    resolvedTarget.runtimeMinutes
        ?: detail?.displayRuntimeMinutes()
        
        episodesRemaining =
    resolvedTarget.episodesRemaining
                    
                    episodeTitle =
    resolvedTarget.episodeTitle

episodeDescription =
    resolvedTarget.episodeDescription

episodeThumbnail =
    resolvedTarget.episodeThumbnail

episodeRating =
    resolvedTarget.episodeRating

episodesWatched =
    resolvedTarget.episodesWatched

episodesTotal =
    resolvedTarget.episodesTotal

                    targetIsSeasonFinale =
                        resolvedTarget.isSeasonFinale

                    targetIsSeriesFinale =
                        resolvedTarget.isSeriesFinale

                    // Shared with the local and MDBList builders: a resume
                    // wins over news, a recently aired episode is the arrival
                    // it is, and anything older is just what is up next.
                    badge =
                        upNextArrivalBadge(
                            isResume =
                                resolvedTarget.isResume || isExplicitResume,
                            airDate =
                                resolvedTarget.airDate,
                            episode =
                                resolvedEpisode
                        )

                    // The pair is printed only when it is known; a card
                    // whose resolution came back with nothing keeps the
                    // tracker's own line instead of a dangling "Up Next - ",
                    // or the invented "S1 E1" the empty walk used to leave.
                    subtitle =
                        upNextTrackerSubtitle(
                            prefix =
                                upNextBadgePrefix(badge),
                            season =
                                resolvedSeason,
                            episode =
                                resolvedEpisode,
                            fallback =
                                subtitle
                        )
                }
            }
        }

        // The tracker leg keys its card's AIR INFO off this capture while its
        // card's PAIR is Simkl's own resolved target - two answers to one
        // question, and the detail's answer can be a week stale (see
        // [nextAirForResolvedTarget]). Repair it here, after the target pair is
        // final and before the card is assembled, so the schedule builder is
        // not asked to hide a card whose only "next" claim is an episode that
        // already aired.
        val capturedDetail = upcomingDetail
        if (capturedDetail != null && item.mediaType == "series") {
            capturedNextAirInfo =
                nextAirForResolvedTarget(
                    detail = capturedDetail,
                    imdbId = item.imdbId,
                    resolvedSeason = resolvedSeason,
                    resolvedEpisode = resolvedEpisode,
                    captured = capturedNextAirInfo
                )
        }

        if (
            posterUrl?.isBlank() == true
        ) {
            posterUrl = null
        }

        // The tracker's own name, then whatever TMDB resolved for the same item,
        // or no card at all (spec 2026-11-16). A Simkl item whose title is a bare
        // id is the same phantom the MDBList builder drops - and one carrying the
        // placeholder ([UNKNOWN_SHOW_NAME]) is a title the feed failed to fill
        // in, so
        // [resolvedName], the detail the card's art and label already come from,
        // gets its turn.
        // [upcomingDetail] is this builder's own capture of the detail (the
        // nested `detail` further up is scoped to the lookup branch): the name
        // chain needs the same one [resolvedName] was built from.
        val displayTitle =
            upNextCardNameOrNull(
                sourceName = item.title,
                detailName = upcomingDetail?.name,
                detailTitle = upcomingDetail?.title,
                sourceHasArtwork = !posterUrl.isNullOrBlank()
            )
                ?: resolvedName
                ?: return null

        return UpNextItem(

            id =
                "simkl:${item.id}",

            title =
                displayTitle,

            poster =
                posterUrl,

            badge =
                badge,

            // Picks which source wins this title when the viewer has chosen a
            // resume authority (see ResumeAuthorityRules).
            resumeSource =
                ResumeSource.SIMKL,

            // Display metadata
            showTitle =
                showTitle
                    ?: if (item.mediaType == "series") {
                        // Gated, like every other builder's show line: the
                        // fallback is a name, not the tracker's raw field.
                        upNextDisplayTitleOrNull(
                            item.title,
                            !posterUrl.isNullOrBlank()
                        )
                    } else {
                        null
                    },

            episodeTitle =
                episodeTitle,

            episodeDescription =
                episodeDescription,

            tmdbRating =
                tmdbRating,

            // Episode-specific TMDB rating (falls back to the show's
            // overall rating in the UI only when this is null).
            // Your UI currently calls this field imdbRating.
            imdbRating =
                episodeRating,

            episodeThumbnail =
                episodeThumbnail,
            backdrop =
                backdropUrl
                    ?: fanartBackdropFallback(
                        tmdbId = capturedTmdbId ?: item.tmdbId,
                        mediaType = item.mediaType
                    ),

            // Simkl items carry no clear-logo artwork of their own, and the
            // TMDB lookups above resolve posters/backdrops only. fanart fills
            // exactly that gap (F4): TMDB has nothing here to override, so this
            // is the fallback step and never a competing source. Cached per
            // title, one call at most, and null in a build with no key - which
            // is the card falling back to its title text, as before.
            clearLogo =
                fanartClearlogoFallback(
                    tmdbId = capturedTmdbId ?: item.tmdbId,
                    mediaType = item.mediaType
                ),


            runtimeMinutes =
                runtimeMinutes,

            episodesRemaining =
    episodesRemaining,

            episodesWatched =
    episodesWatched,

episodesTotal =
    episodesTotal,

            // Only meaningful for items with an actual watched position.
            // The badge is a resume exactly when isExplicitResume says so, and
            // the time-left has to agree with it: a playback entry at 0% used
            // to be a NEXT UP card reporting the episode's whole runtime as
            // "left" (see upNextAdvanceTimes).
            remainingMinutes =
                if (isExplicitResume) {
                    calculateRemainingMinutesFromProgress(
                        runtimeMinutes = runtimeMinutes,
                        progress = item.progress
                    )
                } else {
                    null
                },
            
            subtitle =
                subtitle,

            progressPercent =
                if (item.source == "playback") {

                    item.progress
                        ?.takeIf {
                            it > 0f
                        }
                        ?.let {
                            (it / 100f)
                                .coerceIn(
                                    0f,
                                    1f
                                )
                        }

                } else {
                    null
                },

            streamUrl =
                null,

            parentId =
                navigationId,

            parentType =
                item.mediaType,

            season =
                resolvedSeason,

            episode =
                resolvedEpisode,

            episodeStreamId =
                resolvedStreamId,

            startPositionMs =
                resolvedStartPositionMs,

            isSeasonFinale =
                targetIsSeasonFinale,

            isSeriesFinale =
                targetIsSeriesFinale,

            nextEpisodeAir = capturedNextAirInfo,

            tmdbId = capturedTmdbId,

            recencyTimestamp =
                recencyTimestamp,

            playbackId =
                item.playbackId
        )
    }

    /**
     * Local-history parent ids that describe THIS show: the id the card is keyed
     * by plus the twins the same show is stored under (see
     * [localHistoryParentIdsForShow]). The IMDB twin is resolved from the TMDB
     * id the caller already has; that lookup is memory + disk cached after the
     * first call.
     *
     * Continue Watching used to read only its own flavor, so a show whose
     * episodes were completed under the other id looked unwatched here - the
     * card fell back to "season 1 episode 1" while the detail screen, which has
     * this same twin list, showed the markers correctly.
     */
    private suspend fun localHistoryParentIds(
        parentId: String,
        tmdbId: Int
    ): List<String> = localHistoryParentIdsWithTwinState(parentId, tmdbId).first

    /**
     * The same id list, plus whether either id twin (IMDb, TVDB) is UNKNOWN.
     *
     * The list itself is unchanged, so every caller that only reads history
     * keeps its behavior. The flag exists for the watched-state preload, which
     * cannot otherwise tell a show with nothing watched from a show whose
     * "tt..."-filed rows were never read because the twin lookup failed: the
     * narrowed list looks exactly like a complete one, the read succeeds, and
     * the resolver walks against half the evidence (see [isImdbTwinUnknown]
     * for the failure this produced).
     *
     * A proven "TMDB has no IMDb id" answer is NOT blindness - TMDB said the
     * twin adds nothing - so the flag stays false for a show that genuinely has
     * no mapping, and such a show keeps its card.
     */
    private suspend fun localHistoryParentIdsWithTwinState(
        parentId: String,
        tmdbId: Int
    ): Pair<List<String>, Boolean> {
        if (parentId.isBlank()) return emptyList<String>() to false

        val imdbId =
            if (tmdbId > 0) {
                runCatchingCancellable {
                    tmdbRepository.resolveImdbId(tmdbId, "series")
                }.getOrNull()
            } else {
                null
            }

        // The TVDB twin, off the SAME `/external_ids` response the IMDb id came
        // from (see TmdbRepository.resolveTvdbId): ask it second, while that
        // answer is in memory, so the pair costs one request.
        val tvdbId =
            if (tmdbId > 0) {
                runCatchingCancellable {
                    tmdbRepository.resolveTvdbId(tmdbId, "series")
                }.getOrNull()
            } else {
                null
            }

        // Read AFTER the lookups, so a blank answer this very call recorded counts
        // as proven-absent rather than unknown.
        val imdbMissRecorded =
            imdbId.isNullOrBlank() &&
                tmdbRepository.hasProvenNoImdbMapping(tmdbId, "series")
        val tvdbMissRecorded =
            tvdbId == null &&
                tmdbRepository.hasProvenNoTvdbMapping(tmdbId, "series")

        return localHistoryParentIdsForShow(
            parentId = parentId,
            tmdbShowId = tmdbId,
            imdbId = imdbId,
            tvdbId = tvdbId
        ) to isIdTwinReadIncomplete(
            tmdbId = tmdbId,
            imdbId = imdbId,
            tvdbId = tvdbId,
            parentId = parentId,
            imdbMissRecorded = imdbMissRecorded,
            tvdbMissRecorded = tvdbMissRecorded
        )
    }

    private suspend fun preloadWatchedEpisodeStateForShow(
        parentId: String,
        tmdbShowId: Int,
        // BingeCat's history for THIS merge, when the caller already read it
        // (the next-episode leg does). Null means "not asked" - every other
        // caller - so a profile that merely HAS BingeCat connected is never
        // marked incomplete by a read nobody made.
        bingeCatHistory: BingeCatHistoryRead? = null,
        // F5g (spec 2026-11-27): read the tracker sources from what is already
        // in memory, and treat a cold cache as NO ANSWER instead of loading it.
        // On a cold TV the ordinary reads fall through to a full Simkl library
        // fetch (serialised for every row on one mutex), MDBList's whole
        // watched history and Trakt's paged snapshot - 8.1s inside the seasons
        // step, which pushed all 9 rows past the 8s row timeout (6415:
        // `slowCall=preload:8137ms timeouts=9`). The rail must not wait on it:
        // the tracker-arrival legs warm those caches with their own reads, and
        // a later pass then resolves the row with the full state.
        cacheOnlyTrackers: Boolean = false
    ) {

        while (true) {

            val shouldLoad =
                watchedStateMutex.withLock {

                    // ...and no tracker leg was cold on the pass that wrote
                    // them (spec 2026-12-01, CW counts): a partial state (the
                    // local rows plus the legs that answered) is never
                    // "loaded", so the show stays re-enterable until every
                    // leg it asks has answered.
                    val alreadyLoaded =
                        watchedEpisodeKeysByShow
                            .containsKey(parentId) &&
                            trackerWatchedEpisodesByShow
                                .containsKey(parentId) &&
                            watchedStateColdTrackerLegs[parentId]
                                .isNullOrEmpty()

                    val alreadyLoading =
                        parentId in
                            watchedStatePreloadInFlight

                    if (alreadyLoaded) {

                        false

                    } else if (alreadyLoading) {

                        null

                    } else {

                        watchedStatePreloadInFlight +=
                            parentId

                        true
                    }
                }

            if (shouldLoad == null) {

                delay(50)

                continue

            } else if (!shouldLoad) {

                return

            } else {

                break
            }
        }

        try {

            // The id forms THIS show is stored under (card id + its TMDB and
            // IMDB twins). Reused to read local rows and to look the show up
            // in the MDBList snapshot, whose keys carry the same id forms.
            //
            // The flag rides along because a list MISSING the IMDb flavor is
            // indistinguishable from a complete one downstream: the local read
            // still succeeds, it just never sees the "tt..."-filed rows. That
            // silent half-read is the cold-build ghost's second cause.
            val (showParentIds, imdbTwinUnknown) =
                localHistoryParentIdsWithTwinState(
                    parentId,
                    tmdbShowId
                )

            // Whether each source actually answered. A swallowed exception is
            // "no evidence", and the write below has to say so, or an empty
            // map reads downstream as "this show has nothing watched".
            var localReadFailed = false
            var trackerReadFailed = false

            // F5g / F2 (spec 2026-12-01, CW counts): the tracker legs this
            // cache-only pass could not read. A cold leg is NO ANSWER, not an
            // empty history - but it is also not a reason to throw the LOCAL
            // rows away with it (see the cold path below).
            //
            // Named per leg so the retry can be scoped: the loaded check below
            // treats a show with a pending cold leg as not loaded, and a leg
            // that answers on the next pass simply stops being in this set.
            val coldTrackerLegs = mutableSetOf<String>()

            val localCompletedEntries =
                try {

                    historyDao
                        .getCompletedForParents(
                            showParentIds
                        )

                } catch (_: Exception) {
                    localReadFailed = true
                    emptyList()
                }

            val simklCompletedEpisodes =
                if (
                    simklRepository.isConfigured() &&
                    simklRepository.hasToken()
                ) {

                    try {

                        (if (cacheOnlyTrackers) {
                            simklRepository
                                .getWatchedEpisodesForShowByImdbCachedOnly(
                                    imdbId = parentId,
                                    tmdbId = tmdbShowId
                                )
                        } else {
                            simklRepository
                                .getWatchedEpisodesForShowByImdb(
                                    imdbId = parentId,
                                    tmdbId = tmdbShowId
                                )
                        })
                            // A null read did not answer (spec 2026-11-23, F1):
                            // this merge takes it as no evidence, the same as a
                            // failed read, rather than as an empty history.
                            ?: run {
                                trackerReadFailed = true
                                if (cacheOnlyTrackers) coldTrackerLegs += "simkl"
                                emptySet()
                            }

                    } catch (_: Exception) {
                        trackerReadFailed = true
                        emptySet()
                    }

                } else {
                    emptySet()
                }

            /*
             * MDBList's watched episodes for this show, so a viewer who runs
             * MDBList but no Simkl gets the same watched-state treatment
             * Simkl users already had. Guarded on isConfigured and read from
             * the same cached snapshot the badges use, so it normally costs a
             * map lookup; an unset key, an offline fetch or a spent request
             * budget come back as NO ANSWER (null, spec 2026-11-23 F1), which
             * the merge below reads as "no evidence" rather than "nothing
             * watched" (the local rows and Simkl's set still answer).
             */
            val mdbListCompletedEpisodes =
                if (MdbListClient.isConfigured(getApplication())) {

                    try {

                        (if (cacheOnlyTrackers) {
                            MdbListClient
                                .watchedEpisodesForShowCachedOnly(
                                    context = getApplication(),
                                    showKeys = showParentIds
                                )
                        } else {
                            MdbListClient
                                .watchedEpisodesForShow(
                                    context = getApplication(),
                                    showKeys = showParentIds
                                )
                        })
                            ?: run {
                                trackerReadFailed = true
                                if (cacheOnlyTrackers) coldTrackerLegs += "mdblist"
                                emptySet()
                            }

                    } catch (_: Exception) {
                        trackerReadFailed = true
                        emptySet()
                    }

                } else {
                    emptySet()
                }

            /*
             * Trakt's watched episodes for this show. Guarded on its own
             * client id and token, and read from its cached /sync/watched
             * snapshot, so it normally costs a lookup. A failed read is
             * "no evidence" - the same trackerReadFailed distinction Simkl and
             * MDBList already make - rather than "nothing watched".
             */
            val traktCompletedEpisodes =
                if (
                    traktRepository.isConfigured() &&
                    traktRepository.hasToken()
                ) {

                    try {

                        (if (cacheOnlyTrackers) {
                            traktRepository
                                .watchedEpisodesForShowCachedOnly(
                                    showKeys = showParentIds
                                )
                        } else {
                            traktRepository
                                .watchedEpisodesForShow(
                                    showKeys = showParentIds
                                )
                        })
                            ?: run {
                                trackerReadFailed = true
                                if (cacheOnlyTrackers) coldTrackerLegs += "trakt"
                                emptySet()
                            }

                    } catch (_: Exception) {
                        trackerReadFailed = true
                        emptySet()
                    }

                } else {
                    emptySet()
                }

            /*
             * BingeCat's watched episodes for this show, taken from the history
             * snapshot the next-episode leg already fetched this cycle (Slice A,
             * X3c). Only that leg passes one; every other caller leaves it null
             * and this contributes nothing, so the preload never pages the feed
             * on its own - one read per Continue Watching build, not one per
             * show. A read that did not answer is NO EVIDENCE, marked exactly
             * like a failed Simkl/MDBList/Trakt read.
             */
            val bingeCatCompletedEpisodes =
                when (bingeCatHistory) {

                    is BingeCatHistoryRead.Read ->
                        bingeCatHistory.snapshot.watchedEpisodesFor(showParentIds)

                    BingeCatHistoryRead.Failed -> {
                        trackerReadFailed = true
                        emptySet()
                    }

                    null -> emptySet()
                }

            // The union of all four trackers. Everything downstream - the
            // episode counts, the next-episode resolution and the caught-up
            // rules - reads this one set, which is the whole point of tracker
            // parity.
            val trackerCompletedEpisodes =
                simklCompletedEpisodes +
                    mdbListCompletedEpisodes +
                    traktCompletedEpisodes +
                    bingeCatCompletedEpisodes

            val mergedWatchedKeys =
                WatchedEpisodeState
                    .buildMergedWatchedKeys(
                        parentId =
                            parentId,

                        localCompletedEntries =
                            localCompletedEntries,

                        simklCompletedEpisodes =
                            trackerCompletedEpisodes
                    )

            /*
             * F4 (2026-12-13): the viewer's own unmark outranks a tracker leg's
             * tally.
             *
             * The union above counts what the legs say was watched, and a leg
             * that cannot refresh keeps saying it forever: on the 887 paste
             * MDBList had spent 0/1000 requests that morning, its snapshot was
             * still the pre-unmark one, and the walk's totals therefore proved
             * "nothing aired is left" for a show whose episodes 2-4 the viewer
             * had cleared. The resolver answers null for such a show, so the
             * seed leg never offered a card at all - which is exactly the paste:
             * in the caught-up leg (local+mdb), absent from `cw.filter` and
             * `cw.skip`.
             *
             * So when this title carries an explicit unmark stamp, the legs'
             * watched sets are not this walk's evidence; the device's own rows
             * are. That is the durable form of F4 - it does not need any leg to
             * answer, and a spent budget cannot hold a show off the rail.
             */
            val explicitlyUnmarked =
                runCatching {
                    watchedStatusRepository.explicitlyUnmarkedAt(
                        forms = showParentIds,
                        type = "series"
                    )
                }.getOrNull() != null ||
                runCatching {
                    com.kennyb1201.kbstream.data.trackers.PendingTrackerRemovesStore
                        .hasPendingForShow(getApplication(), showParentIds)
                }.getOrDefault(false)

            val watchedEpisodesForShow =
                if (explicitlyUnmarked) emptySet() else trackerCompletedEpisodes

            val watchedKeysForShow =
                if (explicitlyUnmarked) {
                    WatchedEpisodeState.buildMergedWatchedKeys(
                        parentId = parentId,
                        localCompletedEntries = localCompletedEntries,
                        simklCompletedEpisodes = emptySet()
                    )
                } else {
                    mergedWatchedKeys
                }

            // F5g, rewritten by F2 (spec 2026-12-01, CW counts): a cold tracker
            // leg is not a watched state, but the LOCAL rows just read are real
            // evidence - Detail markers prove them - and the old early return
            // threw that evidence away with the miss. The rule now:
            //
            //   a PARTIAL state is written, never an EMPTY one, and a partial
            //   show is never treated as loaded.
            //
            // So this pass writes the local rows merged with the legs that did
            // answer, marks the show incomplete (so the resolver's guard
            // answers no counts - a cold leg may hold watches the local rows do
            // not, and F2 preserves evidence, it does not upgrade it), and
            // records WHICH legs were cold. That record is what keeps the show
            // re-enterable: the loaded check requires no pending cold leg, so
            // the next preload re-reads the legs (memory lookups while they are
            // warm) and rebuilds the union from a fresh local read. A leg that
            // still does not answer stays cold and the show stays partial.
            // Nothing is upgraded to counts here - only the resolver's guard
            // and the deferred totals pass can do that, once the state warms.
            if (coldTrackerLegs.isNotEmpty()) {

                // Never cache a state with no evidence at all: that is the F5g
                // trap ("no evidence" filed as "nothing watched"). An empty
                // union has nothing to preserve, so the maps stay unwritten and
                // only the retry record is kept.
                val hasEvidence =
                    trackerCompletedEpisodes.isNotEmpty() ||
                        mergedWatchedKeys.isNotEmpty()

                watchedStateMutex.withLock {

                    if (hasEvidence) {

                        trackerWatchedEpisodesByShow[parentId] =
                            watchedEpisodesForShow

                        watchedEpisodeKeysByShow[parentId] =
                            watchedKeysForShow
                    }

                    watchedStateIncompleteShows.add(parentId)

                    watchedStateColdTrackerLegs[parentId] =
                        coldTrackerLegs.toSet()
                }

                return
            }

            watchedStateMutex.withLock {

                trackerWatchedEpisodesByShow[
                    parentId
                ] =
                    watchedEpisodesForShow

                watchedEpisodeKeysByShow[
                    parentId
                ] =
                    watchedKeysForShow

                // This pass asked every leg it has and none came back cold
                // (spec 2026-12-01): the partial-state retry no longer applies.
                watchedStateColdTrackerLegs.remove(parentId)

                // Three ways this can be "no evidence" rather than "nothing
                // watched": a local read that threw, a configured tracker
                // whose read threw, and a local read that answered with an
                // incomplete flavor list because the IMDb twin did not resolve.
                if (localReadFailed || trackerReadFailed || imdbTwinUnknown) {

                    watchedStateIncompleteShows.add(
                        parentId
                    )

                } else {

                    watchedStateIncompleteShows.remove(
                        parentId
                    )
                }
            }

        } finally {

            watchedStateMutex.withLock {

                watchedStatePreloadInFlight
                    .remove(parentId)
            }
        }
        
    }

/**
 * A show whose "X of Y" a Continue Watching row left to the deferred totals
 * walk (spec 2026-11-27, CW load F5f).
 *
 * The row resolves only the continue point now, near where the viewer is, so a
 * show with no cached totals lands without its counts and this pass records what
 * the background walk needs to fill them and upgrade the card.
 */
private data class PendingShowTotals(
    val parentId: String,
    val declaredSeasons: List<Int>?
)

private suspend fun resolveSeriesTargetFromSharedWatchedState(
    parentId: String,
    tmdbId: Int,
    simklSeason: Int?,
    simklEpisode: Int?,
    // F5e: the seasons the caller's show detail declares (see [cwSeasonsToWalk]).
    // Null means the detail named none and the walk keeps its old probe; the
    // Continue Watching row passes the detail it already holds, which is what
    // turned the walk's ~8 season requests per show into the seasons that exist.
    declaredSeasons: List<Int>? = null,
    // F5f (spec 2026-11-27): resolve ONLY the continue point, from the seasons
    // near where the viewer is. The full call walks every declared season to
    // build the hero's "X of Y" counts, and that walk held the row's card for
    // 1.9s (6409: `slowCall=resolve:1873ms` inside a 2.35s seasons step). With
    // this set the walk is the window [cwNearSeasons] names, the counts are
    // left null, and the caller publishes them from its totals cache or fills
    // them in the background. See the Continue Watching row.
    nearPositionOnly: Boolean = false,
    // Walk build phase (spec 2026-11-29): the same F5g road as the caller's own
    // preload. Without it a cache-only caller re-enters here and the full
    // snapshot load lands anyway, on that candidate's clock. Defaults false so
    // every other caller is untouched.
    cacheOnlyTrackers: Boolean = false
): ResolvedHomeSeriesTarget? {

    // Reading this show's watched state is only meaningful once the preload has
    // PUT it there. A show that has not been preloaded and a show with nothing
    // watched are indistinguishable from inside this function - both read as
    // "no episodes watched" - and the walks below cannot tell them apart: every
    // candidate episode passes the not-watched test, so the S1E1 floor they
    // search from comes back as the answer. That is the reported "S1E1 card for
    // a show I am part-way through": not a stale resolution, but a confident
    // one made against an empty map.
    //
    // Every caller here already preloads first, but the guarantee belongs at
    // the read, not at each call site - a fifth caller that forgets it would
    // reproduce the bug silently. The preload is idempotent and shares one
    // in-flight load per show, so a caller that has already done it pays
    // nothing; and with no TMDB id there is nothing to preload or to walk, so
    // the floor cannot escape either way.
    //
    // Deliberately NOT "return null when the state is not loaded": null is not
    // neutral here. buildLocalNextUpItem reads it as "the profile finished the
    // show", records it as caught up and drops the card from Continue
    // Watching - so answering null for a state we merely failed to read would
    // hide a show the viewer is in the middle of. An unloaded state must be
    // impossible, not answered around.
    if (tmdbId > 0) {
        preloadWatchedEpisodeStateForShow(
            parentId = parentId,
            tmdbShowId = tmdbId,
            // F5g: the near-position resolve is the rail's path, and it must not
            // wait on a cold tracker snapshot. Without this flag the resolver's
            // own preload would load the very cache the row just declined to
            // wait for, and put the 8s back on the row's clock.
            //
            // The walk build phase asks for it explicitly (spec 2026-11-29),
            // so the flag has two reasons rather than one.
            cacheOnlyTrackers = cacheOnlyTrackers || nearPositionOnly
        )
    }

    val (
        simklWatchedEpisodes,
        watchedEpisodeKeys,
        watchedStateIsIncomplete
    ) =
        watchedStateMutex.withLock {
            Triple(
                trackerWatchedEpisodesByShow[parentId].orEmpty(),
                watchedEpisodeKeysByShow[parentId].orEmpty(),
                // A preload that could not read a complete state (see
                // watchedStateIncompleteShows) wrote "no evidence" for this
                // show, which the walks below cannot distinguish from "nothing
                // watched".
                parentId in watchedStateIncompleteShows
            )
        }

    // F5f: the near-position half takes the viewer's position from the watched
    // state itself (season/episode pairs and keys), so it can bound the walk
    // before paying for any season. Null in the full call: there the walk's own
    // totals loop is what finds the furthest watched episode.
    val nearPosition =
        if (nearPositionOnly) {
            cwFurthestWatchedEpisode(
                parentId = parentId,
                simklWatchedEpisodes = simklWatchedEpisodes,
                watchedEpisodeKeys = watchedEpisodeKeys
            )
        } else {
            null
        }

    var totalAiredEpisodes = 0
    var watchedAiredEpisodes = 0

    // Furthest episode actually watched (season, then episode). Continue
    // Watching follows the furthest point, the way Simkl and MDBList do, so a
    // stale resume row for an episode long since passed (a partial S1E5 while
    // the user is on S3E15) cannot win over where the user actually is.
    var furthestWatchedSeason: Int? = null
    var furthestWatchedEpisode: Int = 0

    if (nearPositionOnly) {
        furthestWatchedSeason = nearPosition?.first
        furthestWatchedEpisode = nearPosition?.second ?: 0
    }

    /*
     * Calculate the full watched/total episode count for the show.
     *
     * This intentionally covers every season the walk holds rather than
     * MAX_FORWARD_SEASON_LOOKAHEAD, because this is for the hero's
     * "X of Y episodes watched" display.
     */
    // Reuse the full season map another row of the SAME show already walked
    // (local and Simkl paths share this cache by TMDB id): the resolver's
    // next-episode target, finale flags and "X of Y" totals all derive from
    // this map, so a cache hit skips the entire TMDB season walk.
    val cachedSeasonEpisodesBySeason =
        showSeasonEpisodesCache[tmdbId]
            ?.takeIf {
                System.currentTimeMillis() - it.first <
                    showSeasonEpisodesTtlMs
            }
            ?.second

    val seasonEpisodesBySeason: MutableMap<Int, List<ResolvedEpisode>> =
        cachedSeasonEpisodesBySeason?.toMutableMap()
            ?: mutableMapOf()

    // F5e: the last season the caller's detail declared, when it declared any.
    // It bounds the forward scan and the remaining-episode count below as well
    // as the walk itself: a season past it has no episode list to fetch.
    val lastDeclaredSeason =
        declaredSeasons
            ?.maxOrNull()

    // F5f: the near-position half walks only the seasons around the viewer's
    // position - the next unwatched episode cannot be past them, and a season
    // the detail did not declare has no episode list to fetch anyway. A cached
    // map is already the whole show, so the counts below can still be counted
    // from it at no cost (the row then needs no deferred totals pass).
    val seasonsToWalk =
        if (nearPositionOnly) {
            cwNearSeasons(
                from = simklSeason ?: nearPosition?.first ?: 1,
                declaredSeasons = declaredSeasons
            )
        } else {
            declaredSeasons
        }

    val countingFromWalk = !nearPositionOnly || cachedSeasonEpisodesBySeason != null

    // Set when ANY season of this walk could not be fetched (see the null in
    // walk.failed). A walk with a hole in it is not evidence about the show.
    var seasonWalkFailed = false

    // F2 (spec 2026-12-15): also covers a season read that failed OUTSIDE the
    // near/full walk (the inline current/future scans below, or a declared
    // season that came back empty). A hole in the season data is never proof
    // that nothing is left to watch, so caught-up cannot fire on it.
    var seasonReadFailed = false

    // F5e: the walk asks for the seasons the detail declared, in small
    // concurrent batches, and never probes past them. The old probe (1..50,
    // stopping when a whole batch came back empty) spent four requests per
    // batch past the end of every show on seasons that do not exist, which the
    // 6407 paste charged to `slowStep=seasons` at a 7.4s p50. A season the
    // detail did not declare has no episode list to fetch; the detail is the
    // same source that names the show's next episode to air.
    if (cachedSeasonEpisodesBySeason == null) {

    // A SEASON THAT FAILED IS NOT A SEASON WITH NO EPISODES (spec audit
    // 2026-11-18, Data H4). The catch used to fold a transient TMDB failure
    // into `emptyList()`, which the walk then read as "the show has no more
    // seasons" - and the map it built said "finished" for the whole TTL, so
    // one blip at the wrong moment took the show out of Continue Watching
    // and Upcoming for twelve hours. Null now means UNKNOWN: it breaks the
    // walk (nothing beyond it can be judged either) and it keeps the walk
    // out of the cache below.
    val walk: CwSeasonWalk<ResolvedEpisode> =
        cwWalkSeasons(
            declaredSeasons = seasonsToWalk,
            batchSize = UP_NEXT_SEASON_BATCH,
            probeThrough = 50
        ) { s ->
            try {
                tmdbLookupSemaphore.withPermit {
                    tmdbRepository.getSeasonEpisodes(
                        tmdbId,
                        s,
                        parentId,
                        // F3 (spec 2026-12-08): the next-up season walk.
                        leg = "home.cw"
                    )
                }
            } catch (_: Exception) {
                null
            }
        }

    seasonEpisodesBySeason.putAll(walk.episodesBySeason)
    seasonWalkFailed = walk.failed
    if (seasonWalkFailed) seasonReadFailed = true


    // Publish the walked season map for other rows of the same show. Only
    // self-walked maps get stored (a cache-seeded call must not re-store a map
    // it didn't build), and only the seasons that actually carry episodes are:
    // TMDB answers an empty season while a listing lags (a new season announced
    // but not yet populated), and caching those empties made the show resolve
    // to "nothing left to watch" for the whole TTL - so it was recorded as
    // locally finished and its tracker card suppressed even though a new
    // episode exists. An all-empty walk carries no populated season and is
    // therefore not stored at all; the next call re-walks and sees the season
    // once TMDB catches up. (TmdbRepository's own season cache never stores an
    // empty answer either - see seasonEpisodesAreAnAnswer.)
    val populatedSeasons =
        seasonEpisodesBySeason.filterValues { it.isNotEmpty() }
    // F5f: a near-position walk holds only the seasons around the viewer, so it
    // must never be published as the show's full map - the next resolve would
    // read it as one and lose every season the window did not cover.
    if (populatedSeasons.isNotEmpty() && !seasonWalkFailed && !nearPositionOnly) {
        showSeasonEpisodesCache[tmdbId] =
            System.currentTimeMillis() to populatedSeasons
        pruneShowSeasonEpisodesCache()
    }
    }

    // F5e: walk the seasons the map HOLDS, in order, rather than 1..50 until a
    // gap. The declared walk records exactly the seasons TMDB lists, so a show
    // with no season 3 (numbering gaps are real) would otherwise stop counting
    // at the gap and report a total short of the seasons after it.
    //
    // F5f: and when this call walked only the near window, the map is not the
    // show - counting it would report a partial "X of Y" as the whole truth.
    val seasonsToCount: Map<Int, List<ResolvedEpisode>> =
        if (countingFromWalk) seasonEpisodesBySeason else emptyMap()

    for (season in seasonsToCount.keys.sorted()) {

        val seasonEpisodes =
            seasonEpisodesBySeason[season].orEmpty()

        if (seasonEpisodes.isEmpty()) {
            continue
        }

        val watchedEpisodesForSeason =
            WatchedEpisodeState
                .effectiveWatchedEpisodesForSeason(
                    parentId = parentId,
                    season = season,
                    simklWatchedEpisodes =
                        simklWatchedEpisodes,
                    watchedEpisodeKeys =
                        watchedEpisodeKeys
                )

        for (episode in seasonEpisodes) {

            // Spec 2026-11-30, F3: the Gate 2 totals are AIRED episodes only.
            // An undated episode used to count as aired, so a show whose next
            // episode had no date could never read as caught up.
            if (!isKnownAired(episode.airDate)) {
                continue
            }

            totalAiredEpisodes++

            if (
                episode.episodeNumber in
                    watchedEpisodesForSeason
            ) {
                watchedAiredEpisodes++

                val reachedSeason = furthestWatchedSeason
                if (
                    reachedSeason == null ||
                    season > reachedSeason ||
                    (
                        season == reachedSeason &&
                            episode.episodeNumber > furthestWatchedEpisode
                        )
                ) {
                    furthestWatchedSeason = season
                    furthestWatchedEpisode = episode.episodeNumber
                }
            }
        }
    }

    // Episode runtime fallback: TMDB often leaves per-episode runtime empty
    // for TV. Without a runtime the Simkl playback card can't render
    // time-left from its progress percentage. Fall back to the most common
    // non-zero runtime across the show's own episode listings (already
    // fetched above, so this costs nothing).
    val fallbackEpisodeRuntimeMinutes =
        seasonEpisodesBySeason.values
            .asSequence()
            .flatMap { episodes -> episodes.asSequence() }
            .mapNotNull { it.runtimeMinutes }
            .filter { it > 0 }
            .groupBy { it }
            .maxByOrNull { it.value.size }
            ?.key

    // Shared per-pass TMDB detail lookup for one show. Declared BEFORE the
    // finale helpers below: local functions can only reference earlier
    // declarations in the same scope, and seasonFinaleFor needs this.
    val showDetailCache =
        java.util.concurrent.ConcurrentHashMap<Int, TmdbDetail?>()

    suspend fun showDetailFor(
        tmdbId: Int
    ): TmdbDetail? {

        showDetailCache[tmdbId]?.let {
            return it
        }

        val detail =
            try {
                tmdbLookupSemaphore.withPermit {
                    tmdbRepository.getDetailByTmdbId(
                        tmdbId,
                        "tv"
                    )
                }
            } catch (_: Exception) {
                null
            }

        // Only a real answer is memoised: this map is a ConcurrentHashMap, and
        // its put() throws NullPointerException on a null VALUE rather than
        // storing it - a failed lookup here used to be able to take the pass
        // down (the same defect as TitlePosterArt's memo). A failed fetch is
        // simply not cached; the next call asks again.
        if (detail != null) showDetailCache[tmdbId] = detail
        return detail
    }

    // Finale detection helpers: a season finale is the LAST EPISODE of its
    // season — not merely the most recently AIRED one. The old "last aired"
    // rule wrongly tagged mid-air seasons: when the newest aired episode was
    // 5 of 10 (the rest scheduled with future air dates), episode 5 rendered
    // as "SEASON FINALE". The season length is the higher of the last
    // LISTED episode and TMDB's declared episode count (the declared count
    // guards against a lagging season listing). Both of those numbers come
    // from the same lagging source, though, so a NEXT EPISODE TO AIR in the
    // same season vetoes the tag outright - that is the one signal that can
    // see past TMDB not having added the rest of the season yet (see the
    // veto below). An unaired last episode
    // still never renders as a finale — the watchable-target guard below
    // refuses to tag it.
    //
    // A season whose listing holds a single episode is a new season part-way
    // through arriving, not a one-episode season, so it is never a finale
    // either -- the floor in SeasonRules says so, and that is what stops a
    // premiere wearing the SEASON FINALE badge.
    suspend fun seasonFinaleFor(
        season: Int,
        episode: Int
    ): Boolean {

        val episodes =
            seasonEpisodesBySeason[season].orEmpty()

        if (episodes.isEmpty()) {
            return false
        }

        // Short-circuit before any TMDB detail lookup: only the season's
        // highest listed episode can possibly be the finale.
        val lastListedEpisode =
            episodes.maxOfOrNull {
                it.episodeNumber
            }
                ?: return false

        if (episode < lastListedEpisode) {
            return false
        }

        // The target must BE the last listed episode and must be watchable:
        // aired on a known past date (spec 2026-11-30). "Or with no air date on
        // record" is gone for the target rule - an undated episode is not
        // evidence of anything, and the finale badge must not ride on it.
        val targetEpisode =
            episodes.firstOrNull {
                it.episodeNumber == episode
            }
                ?: return false

        if (!isKnownAired(targetEpisode.airDate)) {
            return false
        }

        // Both numbers the guard below reads come from that same fetch, so it
        // is taken ONCE: the declared count and the next-episode veto after it
        // must not each pay a lookup, and a failed lookup is the "no answer"
        // both have always treated it as.
        val showDetail =
            try {
                showDetailFor(tmdbId)
            } catch (_: Exception) {
                null
            }

        // Declared count guards a lagging listing: TMDB may have created
        // only the first episodes of a 10-episode season so far, in which
        // case the last LISTED episode (say 5) must not count as the finale
        // when the season's declared length is 10.
        val declaredEpisodeCount =
            showDetail
                ?.episodeCountForSeason(season)
                ?: 0

        val seasonLength =
            maxOf(lastListedEpisode, declaredEpisodeCount)

        // Neither of those numbers can see past TMDB lagging EVERYWHERE, which
        // is the reported Universal Basic Guys S3E6: the season listing held 6
        // and TMDB's declared count for the season was 6, so maxOf(6, 6) said
        // finale while E7 and E8 were still on their way. One signal is not
        // from those two: the show's next episode to air, in the SAME detail
        // this scope already fetched. A later episode of this season still to
        // air - whatever the listing or the declared count say - means this one
        // is not where the season ends, so the tag is vetoed outright. A pointer
        // that is missing, points at another season, or is not after this
        // episode leaves the guard above exactly as it was.
        val nextToAir = showDetail?.nextEpisodeToAir
        if (
            nextToAir?.seasonNumber == season &&
            (nextToAir.episodeNumber ?: 0) > episode
        ) {
            return false
        }

        // Only a card the two TMDB numbers already call a finale needs a third
        // opinion, so the read below is paid on the handful of cards that were
        // about to wear the badge - not on every row.
        if (
            !SeasonRules.isSeasonFinale(
                episodeNumber = episode,
                seasonLength = seasonLength
            )
        ) {
            return false
        }

        // F2, the third declared count. The veto above cannot fire when TMDB
        // lags EVERYWHERE - not just its season listing but the episodes
        // themselves - because then there is no next episode to air: on
        // Universal Basic Guys S3 the listing held 6, the declared count was 6
        // and the show's nextEpisodeToAir was null while E7-E13 were dated on
        // the network's own schedule. No max of two TMDB numbers can see past
        // that, so the card's own tracker is asked for its season length: the
        // Simkl record does not share TMDB's lag. It is read from the SAME
        // cached body this scope's watched-state preload already loaded, so it
        // is normally a walk over memory and never a second request.
        val simklDeclaredEpisodeCount =
            try {
                if (
                    simklRepository.isConfigured() &&
                    simklRepository.hasToken()
                ) {
                    simklRepository.getDeclaredSeasonEpisodeCount(
                        imdbId = parentId,
                        tmdbId = tmdbId.takeIf { it > 0 },
                        season = season
                    )
                } else {
                    null
                }
            } catch (_: Exception) {
                // "No answer" is not "length 0": a failed read leaves the two
                // TMDB numbers standing exactly as they were.
                null
            }

        val finaleSeasonLength =
            maxOf(
                seasonLength,
                simklDeclaredEpisodeCount ?: 0
            )

        // The counts each source returned, together in one line: when a tag is
        // still wrong the next report can say WHICH source was behind, which
        // is the question the last two reads could not answer.
        if (UP_NEXT_DIAGNOSTICS) {
            Log.d(
                "HOME_UPNEXT",
                "finale sources parent=$parentId s=${season}e$episode " +
                    "lastListed=$lastListedEpisode " +
                    "tmdbDeclared=$declaredEpisodeCount " +
                    "simklDeclared=${simklDeclaredEpisodeCount ?: "none"} " +
                    "nextToAir=${nextToAir ?: "none"} " +
                    "seasonLength=$finaleSeasonLength"
            )
        }

        return SeasonRules
            .isSeasonFinale(
                episodeNumber = episode,
                seasonLength = finaleSeasonLength
            )
    }

    suspend fun seriesFinaleFor(
        season: Int,
        episode: Int
    ): Boolean {

        if (
            !seasonFinaleFor(
                season,
                episode
            )
        ) {
            return false
        }

        val lastSeasonWithAiredEpisodes =
            seasonEpisodesBySeason
                .filterValues { episodes ->
                    episodes.any {
                        isAiredOrUnknown(
                            it.airDate
                        )
                    }
                }
                .keys
                .maxOrNull()
                ?: return false

        return season >= lastSeasonWithAiredEpisodes
    }

    /**
     * Whether the series itself has concluded, per TMDB's series-level status.
     * A season finale of a still-running show (Returning Series, In
     * Production, Planned, or status unknown) must NOT be labeled "Series
     * Finale" — the show may air more seasons. Only Ended/Canceled qualifies.
     * Cached per show for the lifetime of this resolution pass.
     */
    val seriesEndedCache =
        java.util.concurrent.ConcurrentHashMap<Int, Boolean>()

    suspend fun isSeriesEnded(
        tmdbId: Int
    ): Boolean {

        seriesEndedCache[tmdbId]?.let {
            return it
        }

        val ended =
            try {

                val status =
                    showDetailFor(tmdbId)?.status

                status == "Ended" ||
                    status == "Canceled"

            } catch (_: Exception) {
                // Unknown status must never claim the series has ended.
                false
            }

        seriesEndedCache[tmdbId] = ended
        return ended
    }

    val episodesTotal =
        totalAiredEpisodes
            .takeIf { it > 0 }

    val episodesWatched =
        watchedAiredEpisodes
            .coerceAtMost(
                totalAiredEpisodes
            )
            .takeIf {
                episodesTotal != null
            }

    // ── the incomplete-state guard goes FIRST (spec 2026-12-01, CW counts) ──
    //
    // This block - the known continue point and the guard on it - used to sit
    // AFTER the resume branch below, and that ordering WAS the defect: a cold
    // watched state (the preload could not read a tracker leg, so the maps
    // were empty) reached the resume branch, which returned the counts it had
    // computed from those empty maps. The hero and the card then printed a
    // confident "0 of 810" for a show with hundreds watched; a show with no
    // resume row at all answered nulls by accident instead of the guard's
    // non-null, counts-unknown target.
    //
    // The pair is IDENTICAL in the moved position: knownSeason is the
    // tracker's own season or the furthest one the counts loop above already
    // found, and knownEpisode derives from the same two sources - nothing here
    // reads the resume row. What the guard now deliberately skips is the
    // resume branch's TMDB season fetch and its finale calls: a cold card
    // carries the pair and no counts, and the deferred totals pass fills the
    // counts in once the state warms. Any return path added later is below
    // this point, so it can only be reached with a state complete enough to
    // count - the guard kills the class, not one instance of it.
    //
    // Null is still forbidden here (see this function's opening comment):
    // buildLocalNextUpItem reads null as "the profile finished the show" and
    // drops the card. The guard answers a non-null target whose counts are
    // null, flagged [ResolvedHomeSeriesTarget.countsUnknown].

    // The continue point, when one is actually KNOWN: the tracker's own
    // episode, or the furthest episode this profile has watched. With no
    // tracker-provided point that is the furthest watched episode rather than
    // S1E1 - Continue Watching is "continue", not "backfill every gap", and
    // it must not snap back to an abandoned episode. Both are real data;
    // neither is a guess.
    //
    // Null matters. The pair used to fall back to season 1 / episode 1 so the
    // walks below always had a floor, and the fall-through at the end of this
    // function then handed that invented floor back as the show's continue
    // point. For a show whose season walk resolved NOTHING - an episode list
    // that never answered, a tracker id TMDB has no show for - the card read
    // "season 1 episode 1" for a show the viewer was part-way through, which
    // is what was reported. A pair this function cannot know is now null.
    val knownSeason =
        simklSeason ?: furthestWatchedSeason

    // A tracker episode number of 0 is "no episode": see
    // EpisodeNumbering. Kept as one, it was returned verbatim below - the
    // card read "S02 · E00", the player "Season 2 Episode 00", for a
    // show whose next episode TMDB knows perfectly well. Dropping it here
    // lets the furthest-watched walk pick the right one.
    val knownEpisode =
        namedEpisodeNumber(
            simklEpisode
        )
            ?: if (
                knownSeason != null &&
                knownSeason == furthestWatchedSeason &&
                furthestWatchedEpisode > 0
            ) {
                furthestWatchedEpisode
            } else {
                null
            }

    // The state could not be read completely, so it must not be walked: every
    // candidate passes the not-watched test against an empty map, and the S1
    // floor the walk starts from would come back as the answer - the "S1E1
    // card for a show I am part-way through" this set exists to prevent. Hand
    // back only the pair actually known (the tracker's own episode or the
    // furthest one watched), which is null when nothing is; the caller prints
    // the card from its own numbers then, rather than a fabricated S1E1. The
    // counts stay null for the same reason - unknown, not zero - and
    // [ResolvedHomeSeriesTarget.countsUnknown] tells the row build to withhold
    // its own local fallbacks too.
    if (watchedStateIsIncomplete) {
        return ResolvedHomeSeriesTarget(
            season = knownSeason,
            episode = knownEpisode,
            episodesWatched = null,
            episodesTotal = null,
            episodesRemaining = null,
            countsUnknown = true
        )
    }

    /*
     * First preference:
     * an actual local playback resume.
     */
    val resume =
        try {
            // Flavor-tolerant read: the in-progress row can live under this
            // show's other id flavor, and a resume this resolution cannot see
            // is a resume the card cannot print.
            historyDao.getResumeForParents(
                localHistoryParentIds(
                    parentId,
                    tmdbId
                )
            )
        } catch (_: Exception) {
            null
        }

    // Ignore a resume row a LATER watched episode has already overtaken: the
    // show resumes from the furthest point below, not from the abandoned
    // episode. This is the "Continue S1E5 while on S3E15" report.
    //
    // The episode is read through namedEpisodeNumber for the same reason the
    // card's label is: a row written before the 0-is-not-an-episode rule
    // carries the source's 0, and 0 is a number the season list below used to
    // contain, so the match succeeded and the season resolved straight back to
    // E00 - which is how a resume row outlived the fix and kept the rail
    // reading "S02 · E00" over a blank episode line.
    val resumeSeason = resume?.season
    val resumeEpisode = namedEpisodeNumber(resume?.episode)
    val furthestWatched = furthestWatchedSeason
    val resumeIsSuperseded =
        furthestWatched != null &&
            resumeSeason != null &&
            resumeEpisode != null &&
            (
                furthestWatched > resumeSeason ||
                    (
                        furthestWatched == resumeSeason &&
                            furthestWatchedEpisode > resumeEpisode
                        )
                )

    if (
        resume != null &&
        resume.season != null &&
        resumeEpisode != null &&
        resume.positionMs > 0L &&
        !resumeIsSuperseded
    ) {

        val resumeEpisodes =
            try {
                tmdbLookupSemaphore.withPermit {
                    tmdbRepository.getSeasonEpisodes(
                        tmdbId,
                        resume.season,
                        parentId
                    )
                }
            } catch (_: Exception) {
                emptyList()
            }

        val matchedResumeEpisode =
            resumeEpisodes.firstOrNull {
                it.episodeNumber ==
                    resumeEpisode
            }

        if (matchedResumeEpisode != null) {

            return ResolvedHomeSeriesTarget(

                season =
                    resume.season,

                episode =
                    matchedResumeEpisode
                        .episodeNumber,

                // The row's own id, re-rooted: a resume filed before the root
                // was verified carries the catalog's instead of TMDB's, and
                // this is the id the card hands the player and the streams
                // picker (see [rerootStoredStreamId]). The listing's own id is
                // the fallback, and it is already rooted in the verified id.
                streamId =
                    rerootStoredStreamId(
                        resume.episodeStreamId,
                        tmdbId
                    )
                        ?: matchedResumeEpisode
                            .streamId,

                startPositionMs =
                    resume.positionMs,

                isResume =
                    true,

                airDate =
                    matchedResumeEpisode.airDate,

                episodeTitle =
                    matchedResumeEpisode.name,

                episodeDescription =
                    matchedResumeEpisode.overview,

                runtimeMinutes =
                    matchedResumeEpisode.runtimeMinutes
                        ?: fallbackEpisodeRuntimeMinutes,

                episodeThumbnail =
                    matchedResumeEpisode.thumbnail,

                episodeRating =
                    matchedResumeEpisode.voteAverage
                        ?.takeIf { it > 0.0 },

                episodesWatched =
                    episodesWatched,

                episodesTotal =
                    episodesTotal,

                // F5f: the remaining count is its own season walk (see
                // [calculateEpisodesRemaining]), so the near-position half
                // leaves it to the deferred totals pass.
                episodesRemaining =
                    if (!countingFromWalk) {
                        null
                    } else {
                        calculateEpisodesRemaining(
                            parentId = parentId,
                            tmdbId = tmdbId,
                            startingSeason =
                                resume.season,
                            startingEpisode =
                                resumeEpisode,
                            lastDeclaredSeason = lastDeclaredSeason
                        )
                    },

                isSeasonFinale =
                    seasonFinaleFor(
                        resume.season,
                        matchedResumeEpisode
                            .episodeNumber
                    ),

                isSeriesFinale =
                    isSeriesEnded(tmdbId) &&
                        seriesFinaleFor(
                            resume.season,
                            matchedResumeEpisode
                                .episodeNumber
                        )
            )
        }
    }

    /*
     * Find the next unwatched episode in the current season.
     */
    // Where the walks below START. A missing pair still needs a floor - season
    // 1, episode 1 is "search from the beginning" - but a floor is not a
    // finding: it never leaves this function as an answer.
    val startingSeason =
        knownSeason ?: 1

    val startingEpisode =
        knownEpisode ?: 1

    val currentSeasonEpisodes =
        try {
            tmdbLookupSemaphore.withPermit {
                tmdbRepository.getSeasonEpisodes(
                    tmdbId,
                    startingSeason,
                    parentId
                )
            }
        } catch (_: Exception) {
            seasonReadFailed = true
            emptyList()
        }

    val watchedEpisodesForCurrentSeason =
        WatchedEpisodeState
            .effectiveWatchedEpisodesForSeason(
                parentId = parentId,
                season = startingSeason,
                simklWatchedEpisodes =
                    simklWatchedEpisodes,
                watchedEpisodeKeys =
                    watchedEpisodeKeys
            )

    // F2 (spec 2026-11-30): the first unwatched episode is the ONLY candidate,
    // and if it has not aired on a known past date the walk stops - it does not
    // continue to a later episode that happens to have aired. Episodes air in
    // order, so a later one cannot genuinely have aired while this one has not;
    // when the data says otherwise the data is wrong.
    val firstUnwatchedInSeason =
        currentSeasonEpisodes
            .firstOrNull { episode ->

                episode.episodeNumber >=
                    startingEpisode &&

                    episode.episodeNumber !in
                        watchedEpisodesForCurrentSeason
            }

    if (firstUnwatchedInSeason != null && !isKnownAired(firstUnwatchedInSeason.airDate)) {
        // F2 (spec 2026-12-15): an episode with NO date at all is incomplete
        // season data, not proof the show is caught up. Hold at that episode.
        // A real future date still stops the walk (Animal Control's E10).
        if (!hasKnownAirDateSchedule(firstUnwatchedInSeason.airDate)) {
            return ResolvedHomeSeriesTarget(
                season = startingSeason,
                episode = firstUnwatchedInSeason.episodeNumber
            )
        }
        // Animal Control's case: the first unwatched is E10, three weeks out.
        // Nothing later (in this season or a later one) can be next up.
        return null
    }

    val nextUnwatchedInSeason = firstUnwatchedInSeason

    if (nextUnwatchedInSeason != null) {

        return ResolvedHomeSeriesTarget(

            season =
                startingSeason,

            episode =
                nextUnwatchedInSeason
                    .episodeNumber,

            streamId =
                nextUnwatchedInSeason
                    .streamId,

            airDate =
                nextUnwatchedInSeason
                    .airDate,

            episodeTitle =
                nextUnwatchedInSeason
                    .name,

            episodeDescription =
                nextUnwatchedInSeason
                    .overview,

            runtimeMinutes =
                nextUnwatchedInSeason
                    .runtimeMinutes
                    ?: fallbackEpisodeRuntimeMinutes,

            episodeThumbnail =
                nextUnwatchedInSeason
                    .thumbnail,

            episodeRating =
                nextUnwatchedInSeason
                    .voteAverage
                        ?.takeIf { it > 0.0 },

            episodesWatched =
                episodesWatched,

            episodesTotal =
                episodesTotal,

            episodesRemaining =
                if (!countingFromWalk) {
                    null
                } else {
                    calculateEpisodesRemaining(
                        parentId = parentId,
                        tmdbId = tmdbId,
                        startingSeason =
                            startingSeason,
                        startingEpisode =
                            nextUnwatchedInSeason
                                .episodeNumber,
                        lastDeclaredSeason = lastDeclaredSeason
                    )
                },

                isSeasonFinale =
                    seasonFinaleFor(
                        startingSeason,
                        nextUnwatchedInSeason
                            .episodeNumber
                    ),

                isSeriesFinale =
                    isSeriesEnded(tmdbId) &&
                        seriesFinaleFor(
                            startingSeason,
                            nextUnwatchedInSeason
                                .episodeNumber
                        )
        )
    }

    /*
     * Search future seasons for the next unwatched aired episode.
     */
    val knownWatchedSeasons =
        watchedEpisodeKeys
            .mapNotNull(::parseEpisodeKey)
            .map {
                (_, season, _) ->
                season
            }

    val highestKnownSeason =
        maxOf(
            startingSeason,

            simklWatchedEpisodes
                .maxOfOrNull {
                    (season, _) ->
                    season
                }
                ?: startingSeason,

            knownWatchedSeasons
                .maxOfOrNull {
                    it
                }
                ?: startingSeason
        )

    // F5e: the scan stops at the last season TMDB declares. Probing past it
    // was a 404 per row per pass (never cached, because an empty answer is not
    // an answer) for a season that cannot exist. A tracker record naming a
    // later season than the detail does keeps the old ceiling: that is a stale
    // detail, not a finished show.
    // F5f: the near-position half does not scan past the seasons it walked -
    // the next unwatched episode is at most [CW_NEAR_SEASON_LOOKAHEAD] away
    // from the viewer's position, and a scan to the end of a 20-season show is
    // exactly the wait this call took off the row.
    val lastSeasonToCheck =
        minOf(
            if (nearPositionOnly) {
                startingSeason + CW_NEAR_SEASON_LOOKAHEAD
            } else {
                maxOf(
                    highestKnownSeason + 2,
                    startingSeason +
                        MAX_FORWARD_SEASON_LOOKAHEAD
                )
            },
            maxOf(lastDeclaredSeason ?: Int.MAX_VALUE, startingSeason)
        )

    for (
        futureSeason in
        (startingSeason + 1)..lastSeasonToCheck
    ) {

        val seasonEpisodes =
            try {
                tmdbLookupSemaphore.withPermit {
                    tmdbRepository.getSeasonEpisodes(
                        tmdbId,
                        futureSeason,
                        parentId
                    )
                }
            } catch (_: Exception) {
                seasonReadFailed = true
                emptyList()
            }

        if (seasonEpisodes.isEmpty()) {
            // A declared season that came back empty is incomplete data (F2,
            // spec 2026-12-15), not proof the show ended before it.
            if (lastDeclaredSeason != null && futureSeason <= lastDeclaredSeason) {
                seasonReadFailed = true
            }
            // First empty season = end of the show (TMDB season
            // listings are contiguous). The old continue kept
            // scanning up to MAX_FORWARD_SEASON_LOOKAHEAD empty
            // seasons per row, which made Continue Watching crawl.
            break
        }

        val watchedEpisodesForSeason =
            WatchedEpisodeState
                .effectiveWatchedEpisodesForSeason(
                    parentId = parentId,
                    season = futureSeason,
                    simklWatchedEpisodes =
                        simklWatchedEpisodes,
                    watchedEpisodeKeys =
                        watchedEpisodeKeys
                )

        // F2 (spec 2026-11-30): same rule as the current-season scan - the
        // first unwatched episode is the only candidate, and an unaired one ends
        // the search (every later season is later episodes still).
        val firstUnwatched =
            seasonEpisodes.firstOrNull {
                episode ->

                episode.episodeNumber !in
                    watchedEpisodesForSeason
            }

        if (firstUnwatched != null && !isKnownAired(firstUnwatched.airDate)) {
            if (!hasKnownAirDateSchedule(firstUnwatched.airDate)) {
                return ResolvedHomeSeriesTarget(
                    season = futureSeason,
                    episode = firstUnwatched.episodeNumber
                )
            }
            return null
        }

        val firstUnwatchedAired = firstUnwatched

        if (firstUnwatchedAired != null) {

            return ResolvedHomeSeriesTarget(

                season =
                    futureSeason,

                episode =
                    firstUnwatchedAired
                        .episodeNumber,

                streamId =
                    firstUnwatchedAired
                        .streamId,

                airDate =
                    firstUnwatchedAired
                        .airDate,

                episodeTitle =
                    firstUnwatchedAired
                        .name,

                episodeDescription =
                    firstUnwatchedAired
                        .overview,

                runtimeMinutes =
                    firstUnwatchedAired
                        .runtimeMinutes
                        ?: fallbackEpisodeRuntimeMinutes,

                episodesWatched =
                    episodesWatched,

                episodesTotal =
                    episodesTotal,

                episodesRemaining =
                    if (!countingFromWalk) {
                        null
                    } else {
                        calculateEpisodesRemaining(
                            parentId = parentId,
                            tmdbId = tmdbId,
                            startingSeason =
                                futureSeason,
                            startingEpisode =
                                firstUnwatchedAired
                                    .episodeNumber,
                            lastDeclaredSeason = lastDeclaredSeason
                        )
                    },

                isSeasonFinale =
                    seasonFinaleFor(
                        futureSeason,
                        firstUnwatchedAired
                            .episodeNumber
                    ),

                isSeriesFinale =
                    isSeriesEnded(tmdbId) &&
                        seriesFinaleFor(
                            futureSeason,
                            firstUnwatchedAired
                                .episodeNumber
                        )
            )
        }
    }

    /*
     * Nothing to continue.
     *
     * Every aired episode this profile has is watched - the current-season
     * scan and the future-season scan both came up empty - and the caller
     * passed no next-episode hint of its own. The fall-through below used to
     * hand back the position it STARTED from instead: the last episode the
     * viewer watched (or E1 of the season they are on), with
     * episodesRemaining = 0. Callers read a non-null target as "there is
     * something here", so a show that was completely finished kept a
     * "next up" card labeled with the very episode just watched - while the
     * detail page said "caught up". There is no episode to continue to, so
     * say so: null leaves a caught-up show off Continue Watching, and what is
     * left for it (a next UNAIRED episode) is the Upcoming rail's job (see
     * loadCaughtUpUpcomingItems).
     *
     * Guarded on the walk having actually counted the show, and on there being
     * no hint: a tracker's queued next episode can run ahead of TMDB's aired
     * set, and the Simkl feed deliberately keeps exactly that show on the rail
     * (ShowCompletionRules.isContinueWatchingCandidate), while a season walk
     * that failed to load must keep today's behavior rather than hide the
     * show. Since spec 2026-11-30 that hint must itself have aired, so a
     * tracker-ahead pair is refused above instead of being handed back here.
     */

    // Spec 2026-11-30, F1: the hint is not a way around the aired gate. A
    // tracker can queue an episode with no air date at all (Animal Control's
    // S5E13), and the "tracker runs ahead" fall-through below then handed that
    // pair back as next up - the bug this spec exists for. A hint whose own
    // episode is in the walked listing but has not aired on a known past date
    // is not a target, and the resolver does not fall through to the known pair
    // for it either: that pair IS the hint. A hint season the walk never loaded
    // cannot be judged here and keeps the old behavior.
    val hintEpisodeNotAired =
        simklSeason
            ?.let { season ->
                simklEpisode
                    ?.let { episode ->
                        seasonEpisodesBySeason[season]
                            ?.firstOrNull {
                                it.episodeNumber == episode
                            }
                            ?.let {
                                !isKnownAired(it.airDate)
                            }
                    }
            }
            ?: false

    if (hintEpisodeNotAired) {
        return null
    }

    if (nearPositionOnly) {
        // F5f: the near window held no unwatched aired episode, and this call
        // has no totals to prove the show finished - so it cannot say "there is
        // something here" either. Null is the caught-up answer the counted walk
        // gives a finished show, and the deferred totals pass publishes its
        // counts if the full walk disagrees. A window with a hole in it is not
        // evidence, so a failed season keeps the known pair below.
        if (!seasonWalkFailed) return null
    } else if (
        !seasonReadFailed &&
        hasNothingLeftToWatch(
            simklSeason = simklSeason,
            simklEpisode = simklEpisode,
            watchedAiredEpisodes = watchedAiredEpisodes,
            totalAiredEpisodes = totalAiredEpisodes
        )
    ) {
        // F5 (2026-12-13): this is the gate that answers "caught up" for a show
        // with no card, and it wrote nothing at all - the 887 paste could not
        // name it or rule it out. One line, the same shape every other skip
        // line has, so the next paste says whether the walk or a later gate is
        // holding the show.
        CwLoadTrace.noteSkip(
            "show=$parentId watched=$watchedAiredEpisodes " +
                "aired=$totalAiredEpisodes reason=caught-up-walk"
        )
        return null
    }

    // Nothing was resolved to continue AT, so the pair comes from what is
    // actually known - the tracker's own episode or the furthest one watched
    // - and stays null when nothing is. This is the fall-through that made a
    // show whose season walk came back empty read "season 1 episode 1": the
    // invented floor was returned as if it were a finding.
    return ResolvedHomeSeriesTarget(

        season =
            knownSeason,

        episode =
            knownEpisode,

        episodesWatched =
            episodesWatched,

        episodesTotal =
            episodesTotal,

        episodesRemaining =
            if (countingFromWalk) 0 else null
    )
}


private suspend fun calculateEpisodesRemaining(
    parentId: String,
    // PROBE2
    tmdbId: Int,
    startingSeason: Int,
    startingEpisode: Int,
    // F5e: the last season the show's detail declares, when known. Without it
    // this count probed up to MAX_FORWARD_SEASON_LOOKAHEAD seasons past the
    // end of every show - a 404 each, on the row's own clock.
    lastDeclaredSeason: Int? = null
): Int? {

    if (tmdbId <= 0) {
        return null
    }

    val (
        simklWatchedEpisodes,
        watchedEpisodeKeys
    ) = watchedStateMutex.withLock {
        Pair(
            trackerWatchedEpisodesByShow[parentId].orEmpty(),
            watchedEpisodeKeysByShow[parentId].orEmpty()
        )
    }

    var remaining = 0

    val lastSeasonToCheck =
        minOf(
            startingSeason +
                MAX_FORWARD_SEASON_LOOKAHEAD,
            // Never below the starting season: a tracker record beyond the
            // declared list means the detail is stale, not that the season is
            // missing, and the count must still walk forward from there.
            maxOf(lastDeclaredSeason ?: Int.MAX_VALUE, startingSeason)
        )

    for (
        season in
        startingSeason..lastSeasonToCheck
    ) {

        val seasonEpisodes =
            try {
                tmdbLookupSemaphore.withPermit {
                    tmdbRepository.getSeasonEpisodes(
                        tmdbId,
                        season,
                        parentId
                    )
                }
            } catch (_: Exception) {
                emptyList()
            }

        if (seasonEpisodes.isEmpty()) {
            // First empty season = end of the show (TMDB season
            // listings are contiguous). The old continue kept
            // scanning up to MAX_FORWARD_SEASON_LOOKAHEAD empty
            // seasons per row, which made Continue Watching crawl.
            break
        }

        val watchedEpisodesForSeason =
            WatchedEpisodeState
                .effectiveWatchedEpisodesForSeason(
                    parentId = parentId,
                    season = season,
                    simklWatchedEpisodes =
                        simklWatchedEpisodes,
                    watchedEpisodeKeys =
                        watchedEpisodeKeys
                )

        // Spec 2026-11-30, F3: "N left" follows the same aired-only rule as
        // the Gate 2 totals it is printed beside. The rule itself lives in
        // EpisodeRemainingRules so the mid-season-break case can be pinned
        // without a season walk.
        remaining +=
            remainingAiredEpisodesInSeason(
                season = season,
                startingSeason = startingSeason,
                startingEpisode = startingEpisode,
                episodes =
                    seasonEpisodes.map { episode ->
                        EpisodeAirRecord(
                            episodeNumber = episode.episodeNumber,
                            airDate = episode.airDate
                        )
                    },
                watchedEpisodes = watchedEpisodesForSeason
            )
    }

    return remaining
}

  private fun buildSimklSubtitle(
        item: SimklContinueWatchingItem,
        isExplicitResume: Boolean
    ): String {

        return when {

            item.mediaType == "series" &&
                item.season != null &&
                item.episode != null -> {

                if (isExplicitResume) {

                    "Resume - ${
                        formatSeasonEpisode(
                            item.season,
                            item.episode
                        )
                    }"

                } else {

                    "Up Next - ${
                        formatSeasonEpisode(
                            item.season,
                            item.episode
                        )
                    }"
                }
            }

            item.mediaType == "series" &&
                item.season != null -> {

                if (isExplicitResume) {
                    "Resume - S${item.season}"
                } else {
                    "Up Next - S${item.season}"
                }
            }

            isExplicitResume ->
                "Resume"

            else ->
                "Up Next"
        }
    }












    fun loadRails(
        forceRefresh: Boolean = false
    ) {

        viewModelScope.launch {

            loadRailsInternal(
                forceRefresh =
                    forceRefresh
            )
        }
    }

    /**
     * Landscape artwork (backdrop + clearlogo) for a rail's items, through the
     * shared vocabulary in `ui/components/LandscapeArt.kt` - the same key and
     * the same merge rule the KB folder layouts use, so the two screens cannot
     * spell either differently. What is Home's own here is the cache in front
     * of the lookups, below.
     */
    private suspend fun resolveLandscapeArt(
        metas: List<MetaPreview>,
        tmdbOnly: Boolean = false
    ): Map<String, Pair<String?, String?>> =
        landscapeArtFor(
            requests = metas.map { meta ->
                LandscapeArtRequest(
                    id = meta.id,
                    type = meta.type,
                    addonBackdrop = meta.background,
                    tmdbOnly = tmdbOnly
                )
            },
            tmdbArtOf = { request -> homeLandscapeArt(request) }
        )

    /**
     * The TMDB artwork for one item, through this build's memo and the artwork
     * semaphore.
     *
     * No fast-path on the addon's own fields: the addon background is typically
     * the same primary backdrop the hero shows, so returning it early made
     * landscape cards mirror the hero. TMDB is always consulted; the addon
     * fields stay as fallbacks in the shared merge.
     */
    private suspend fun homeLandscapeArt(
        request: LandscapeArtRequest
    ): Pair<String?, String?> {

        val key = request.key

        landscapeLookupMemo[key]?.let { remembered ->

            // An empty pair is a remembered answer too: this title is already
            // known to have no TMDB artwork, and asking again is a round trip
            // for nothing.
            PerfTrace.record("home.artReuse", 0L)
            return remembered
        }

        // F5: an answer this device already learned across builds. Checked
        // before the semaphore, because the whole point is never to queue for
        // a lookup that is known to come back empty.
        loadLandscapeEmptyAnswers()
        if (
            com.kennyb1201.kbstream.data.memory.LandscapeArtEmptyStore.isRemembered(
                landscapeEmptyAnswers,
                key,
                System.currentTimeMillis()
            )
        ) {
            PerfTrace.record("home.artEmptyReuse", 0L)
            val empty: Pair<String?, String?> = null to null
            rememberLandscapeLookup(key, empty)
            return empty
        }

        val startedAtMs =
            android.os.SystemClock.elapsedRealtime()

        // F1 (spec 2026-11-15): the parts of the 493ms, timed apart. `startedAt`
        // to `acquiredAt` is the SEMAPHORE QUEUE - a rail of cards behind six
        // permits - and `acquiredAt` to the answer is the lookup itself. Those
        // two want different fixes, and the average in the paste could not tell
        // them apart.
        var acquiredAtMs = startedAtMs
        var lookupSource = "unknown"

        val fetched =
            landscapeArtSemaphore.withPermit {
                acquiredAtMs = android.os.SystemClock.elapsedRealtime()

                runCatchingCancellable {

                    tmdbRepository.fetchEnrichedMetaCached(
                        imdbId = request.id,
                        type = request.type,
                        // Where the answer came from - mem, disk, net, or another
                        // card's fetch already in flight - counted at the one
                        // place that knows (see the parameter's own note).
                        onSource = { lookupSource = it }
                    )
                }
            }

        val detail = fetched.getOrNull()

        PerfTrace.record("home.artWait", acquiredAtMs - startedAtMs)
        PerfTrace.recordCount("home.artSrc.$lookupSource", 1)

        val art =
            resolveFanartLandscapeArt(
                fanart = fanartArtRepository,
                detail = detail,
                request = request,
                tmdbArt = detail.landscapeArtUrls(overrides = emptyMap())
            )

        val elapsedMs =
            android.os.SystemClock.elapsedRealtime() - startedAtMs

        PerfTrace.record("home.artLookup", elapsedMs)

        if (art.first == null && art.second == null) {

            // Named on its own so the report can say how many empty answers
            // were remembered rather than asked for again - the misses the
            // repository deliberately does not cache.
            PerfTrace.record("home.artEmpty", elapsedMs)
            // F5: so the next session does not pay it again - but only an
            // ANSWER is evidence. A fetch that failed says nothing about the
            // title's art, and remembering it for a fortnight would keep the
            // backdrop off a card that has one.
            if (fetched.isSuccess) rememberLandscapeEmptyAnswer(key)
        }

        rememberLandscapeLookup(key, art)
        return art
    }


    /**
     * Stage 2 of the digital-release filter: titles that survived the cheap
     * catalog-date pass get verified against TMDB's release_dates payload
     * (digital type 4, physical type 5, theatrical type 2/3), scoped to the
     * US block when the payload carries one. Television airings (type 6) are
     * not a home release and never make a title available (spec 2026-11-28,
     * F1/F2; see `TmdbDetail.isAvailableAtHome`). A movie still inside its
     * theatrical window with no home release — or one that hasn't released
     * at all — is dropped. A SERIES is dropped when its first episode has not
     * aired yet (2026-12-07, Kenny's billboard report: an unreleased show was
     * dealt onto the hero); a returning show keeps passing, because it has
     * started. Unknown results keep the title.
     * Lookups go through the repository's 12h/30d cache and are throttled
     * so a cold first load doesn't stampede TMDB.
     */
    private suspend fun applyDigitalAvailabilityFilter(
        metas: List<MetaPreview>,
        pinnedLeg: Boolean = false,
        // What the pass did, for the paste ([AvailabilityPassStats]). Only Home
        // supplies it: its rows are already on screen, so the split is the one
        // thing that can say whether the behind-pass is waiting on the count,
        // the store or the queue.
        onStats: ((AvailabilityPassStats) -> Unit)? = null
    ): List<MetaPreview> =
        // One implementation with the KB folders and add-on search
        // (TmdbRepository.filterByHomeAvailabilityById), so an un-released movie
        // is hidden the same way on every surface. The semaphore that used to
        // live here moved with it.
        tmdbRepository.filterByHomeAvailabilityById(
            items = metas,
            id = { meta -> meta.id },
            type = { meta -> meta.type },
            // The catalog already says when a title came out, and a movie
            // released in an earlier calendar year cannot be "not available at
            // home yet" - so it is kept without a TMDB detail fetch. That fetch
            // was the whole cost of this pass: `detailSrc net:436` on the
            // 0.9.393 paste, against a 150-entry detail cache that cannot hold
            // a Home screen, so every cold load re-asked about ~440 movies it
            // had asked about minutes earlier.
            releasedYear = { meta -> meta.yearOrNull },
            // Its own permits: this leg's answer is what the pinned snapshot
            // keeps, so it must not wait out the catalog rows' backlog.
            pinnedLeg = pinnedLeg,
            // Only Home's behind-the-row passes pass this: their rows are
            // already drawn, so a verdict landing in three seconds instead of
            // one is invisible, while the walk's frames are not. Every other
            // caller (KB folders, add-on search) keeps the blocking behaviour
            // and the latency it expects.
            //
            // The shared gate, not this pass's own timer (2026-12-10, F3): the
            // pass used to poll `UiFrameTrace.inWalkWindow()` every 60 ms and
            // read anyway after a second, which put a read per tick inside a
            // held glide - and left `walkQuiet: yields` at zero, the number the
            // paste is judged by. Now one item stands aside through
            // [yieldToWalk], which waits for the walk (or its 2.5 s cap) and
            // counts the wait where the report reads it.
            standAside = { yieldToWalk() },
            onStats = onStats
        )

    /** Per-leg running totals for [recordVerdictPassStats]: label → summed stats. */
    private val verdictPassTotals =
        java.util.concurrent.ConcurrentHashMap<String, AvailabilityPassStats>()

    /**
     * The build epoch [verdictPassTotals] belongs to. A new build (or a profile
     * switch, which is a new epoch) starts the totals over, so a paste never
     * reads two profiles' passes as one.
     */
    @Volatile
    private var verdictPassTotalsEpoch = Long.MIN_VALUE

    /**
     * Records one availability pass's split, per leg and as a running total.
     *
     * `home.catalogFilter` is ONE rail's pass and a cold Home runs one per
     * catalog - six or more behind six shared permits - so the per-leg figure
     * alone cannot say what the whole screen cost. The totals are what the paste
     * reads for that: `home.catalogFilter.all.fetched` is every payload the cold
     * start read, `.all.net` how many of them went to TMDB, and `.all.fetchAvg`
     * the read latency that `all.fetched / permits` multiplies out. Labels are a
     * fixed set (two legs × seven), so the pinned `home.*` map stays bounded.
     *
     * Counts go through [PerfTrace.recordCount], not [PerfTrace.record]: a
     * 4,000-title count is not a 4-second stall and must not be forwarded as one.
     */
    private fun recordVerdictPassStats(
        label: String,
        stats: AvailabilityPassStats,
        buildEpoch: Long
    ) {
        // A pass that belongs to the profile the viewer has left must not land
        // in this profile's line at all (spec 2026-11-29, F5): the managed pass
        // runs behind its build, so a switch mid-pass used to file the old
        // profile's numbers - and the 2026-11-29 paste read a kids build's
        // `pinnedVerdicts` as 5,571ms it had never spent.
        if (buildEpoch != railBuildEpoch) return
        val totals = synchronized(verdictPassTotals) {
            if (verdictPassTotalsEpoch != buildEpoch) {
                verdictPassTotals.clear()
                verdictPassTotalsEpoch = buildEpoch
            }
            (verdictPassTotals[label] ?: AvailabilityPassStats.Zero)
                .plus(stats)
                .also { summed -> verdictPassTotals[label] = summed }
        }

        listOf("$label.all" to totals, label to stats).forEach { (prefix, legs) ->
            PerfTrace.recordCount("$prefix.movies", legs.movies.toLong())
            // Series are examined by the same pass since 2026-12-07, and they are
            // a separate counter so `movies` keeps meaning films.
            PerfTrace.recordCount("$prefix.series", legs.series.toLong())
            PerfTrace.recordCount("$prefix.yearSkipped", legs.yearSkipped.toLong())
            PerfTrace.recordCount("$prefix.store", legs.storeAnswered.toLong())
            PerfTrace.recordCount("$prefix.fetched", legs.fetched.toLong())
            PerfTrace.recordCount("$prefix.net", legs.netFetches.toLong())
            PerfTrace.record("$prefix.fetchAvg", legs.fetchAvgMs)
            PerfTrace.record("$prefix.fetchMax", legs.fetchMaxMs)
        }
    }

    /**
     * Remaining auto-retries for an all-failed cold-start rail build (see the
     * retry block inside [loadRailsInternal]). A successful non-empty build
     * resets the budget; each all-failed attempt consumes one so a device
     * that boots with no network stops instead of retrying forever.
     */
    /**
     * Puts one streamed catalog [rail] into its catalog slot.
     *
     * Its slot is the position of the first rail already on screen that belongs
     * LATER in the catalog order. Appending after the last rail that had
     * resolved (what this did before) put the rows on screen in resolution
     * order, and the rows then had to be re-ordered under the viewer when the
     * build finished.
     *
     * A rail the order does not name - a pinned/app-built row from the previous
     * build, or a row for a catalog that is no longer loaded - never triggers
     * the insert, so the new rail lands after it. That keeps the app-built rows
     * at the head of Home, exactly as the final publish draws them.
     *
     * Extracted so a batch of rails held back by [RailStreamGate] can be folded
     * into the list in arrival order (perf spec 2026-11-22, item 3).
     */
    private fun insertStreamedRail(
        current: List<Rail>,
        rail: Rail,
        catalogOrder: Map<String, Int>
    ): List<Rail> {
        val without =
            current.filterNot { existing ->
                railKeyOf(existing) == railKeyOf(rail)
            }
        val mine =
            catalogOrder[railKeyOf(rail)]
        val insertAt = if (mine == null) {
            -1
        } else {
            without.indexOfFirst { existing ->
                val theirs =
                    catalogOrder[railKeyOf(existing)]
                theirs != null && theirs > mine
            }
        }
        return if (insertAt < 0) {
            without + rail
        } else {
            without.subList(0, insertAt) +
                listOf(rail) +
                without.subList(
                    insertAt,
                    without.size
                )
        }
    }

    /**
     * Fills in landscape-card artwork for rails that are already on screen.
     *
     * Artwork used to be resolved inside each rail's own load, before that rail
     * could be published, so every item of every row had to come back from TMDB
     * before the viewer saw anything - a per-item lookup, at six concurrent
     * requests, standing directly in front of a build whose entire job is to
     * show rows. The rail is what the viewer is waiting for; its card art is
     * not. Rails now publish straight away and this fills the art in behind
     * them, one rail at a time (the items within a rail still resolve in
     * parallel), which also holds the warm to a rail's worth of requests rather
     * than a burst of every rail's at once.
     *
     * Pinned "Top ... Today" rails take TMDB art or nothing - their own
     * backgrounds carry burned-in promo text - which is the `tmdbOnly` flag, and
     * why [RailInfo.pinned] is read here rather than passed down.
     *
     * [buildEpoch] is the profile this build belonged to. A rail whose profile
     * has since been switched away from is left alone, for the same reason the
     * publish path refuses to repaint it.
     */
    private fun warmLandscapeArt(rails: List<Rail>, buildEpoch: Long) {
        if (rails.isEmpty()) return
        viewModelScope.launch {
            for (rail in rails) {
                applyLandscapeArt(
                    railKey = railKeyOf(rail),
                    items = rail.items,
                    buildEpoch = buildEpoch
                )
            }
        }
    }

    /**
     * Resolves artwork for [items] and merges it into the rail [railKey], if that
     * rail is still on screen and still this profile's.
     *
     * [items] is deliberately the items whose art is missing rather than the
     * whole rail: a page needs only its own cards resolved, and the rest are
     * already done - the first page by the build's warm, earlier pages by
     * theirs.
     *
     * The merge is a union rather than a replacement because more than one of
     * these can be in flight for the same rail (a page arriving while the
     * build's warm is still resolving, or two pages in quick succession) and
     * each holds only its own items' art. Replacing would drop whichever arrived
     * first.
     */
    private suspend fun applyLandscapeArt(
        railKey: String,
        items: List<MetaPreview>,
        buildEpoch: Long
    ) {
        // Both routes count as known: the art this build already resolved
        // ([_railArt]) and the art inherited from the screen it replaced
        // (`Rail.landscapeArt`). Without the second, a rebuild re-resolved every
        // card the previous screen had already answered.
        val known =
            _railArt.value[railKey].orEmpty() +
                _rails.value
                    .firstOrNull { rail ->
                        railKeyOf(rail) == railKey
                    }
                    ?.landscapeArt
                    .orEmpty()

        // Only what is genuinely unknown. A rebuild inherits the art its
        // predecessor resolved (see previousLandscapeArt) and a page brings its
        // own new items, so a whole rail arriving here is the ordinary case -
        // and reducing it to the unseen items is the difference between one
        // lookup and a rail's worth of them.
        val missing =
            items.filter { meta -> meta.landscapeArtKey() !in known }

        if (missing.isEmpty()) return

        val art =
            resolveLandscapeArt(
                metas = missing,
                tmdbOnly = railInfo[railKey]?.pinned == true
            )

        if (art.isEmpty()) return

        // The profile this belonged to has been switched away from, so its art
        // must not land on the new profile's rail of the same key.
        if (buildEpoch != railBuildEpoch) return

        // Beside the rails, not inside them (item 3b): the list identity is what
        // every screen-side derivation is keyed on, and one rail's artwork
        // arriving must not re-run the hidden-titles and hide-watched passes.
        _railArt.update { current ->
            val railArt = current[railKey].orEmpty()
            if (art.all { (key, value) -> railArt[key] == value }) current
            else current + (railKey to (railArt + art))
        }
    }

    private var railLoadRetriesLeft = RAIL_LOAD_RETRY_MAX_ATTEMPTS

    /**
     * Cancels the rail build still running for the profile the viewer just left
     * (spec 2026-11-29, F1).
     *
     * Only the build's own job is cancelled - never a lock, never a permit -
     * because the job IS the thing holding them: kotlinx's `withLock` releases
     * on cancellation and the build's `finally` hands [railBuildInFlight] back,
     * so the incoming profile's build starts at once instead of queueing behind
     * work whose answer the epoch guard will refuse anyway.
     */
    private fun cancelStaleRailBuild() {
        val stale = railBuildJob ?: return
        railBuildJob = null
        Log.d("HOME_VM", "cancelling the previous profile's rail build")
        stale.cancel()
    }

    private suspend fun loadRailsInternal(
        forceRefresh: Boolean,
        clearCatalogCache: Boolean = forceRefresh,
        coalesce: Boolean = false
    ) {

        if (
            !forceRefresh &&
            _rails.value.isNotEmpty()
        ) {
            return
        }

        // A background caller that wants a rebuild while one is already running
        // does not queue a second full build behind it. It records that a rebuild
        // is wanted and returns; the build that is running runs it once, at the
        // end (see the tail of this function). Every add-on change, dynamic-
        // catalog refresh and resume used to queue its own full build, so a cold
        // start whose add-on state changed mid-build paid for all of them.
        //
        // Only the fire-and-forget callers pass this. A caller that has to know
        // its rebuild happened - a manual refresh, a profile switch, a retry -
        // leaves it false and still waits for a build of its own.
        if (coalesce && railBuildInFlight) {
            railRebuildQueued = true
            railRebuildClearCache = railRebuildClearCache || clearCatalogCache
            return
        }

        val hideUpcoming =
            AppPreferences.getHomeRailHideUpcoming(
                getApplication()
            )

        val landscapeCards =
            AppPreferences.homeLandscapeActive(
                getApplication()
            )

        lastAppliedHideUpcoming =
            hideUpcoming

        lastAppliedLandscape =
            landscapeCards

        _isLoading.value =
            _rails.value.isEmpty()

        // Claim the build slot before the first suspension. With the immediate
        // main dispatcher this runs as the coroutine starts, so a resume later in
        // the same frame already sees it (see railBuildInFlight).
        railBuildInFlight = true
        // The build's own coroutine, registered so a profile switch can cancel
        // it instead of waiting it out (spec 2026-11-29, F1).
        val buildJob = currentCoroutineContext()[Job]
        railBuildJob = buildJob
        val buildStartedAtMs =
            android.os.SystemClock.elapsedRealtime()

        // Profile guard for this build: a profile switch bumps
        // [railBuildEpoch] and empties the rail list, so a build that
        // started for the profile the user just left must not publish — it
        // would repaint the old rows over the new profile's Home for as
        // long as the load keeps streaming.
        val buildEpochAtStart = railBuildEpoch
        val profileIdAtStart =
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id

        // Keep any previous error on screen until THIS attempt succeeds or
        // fails - the old code nulled it up front, so any automatic reload
        // (launch refresh, addon change, resume) instantly erased the
        // message before the user could read it. It "flashed" on open.

        if (clearCatalogCache) {
            repository.clearCatalogCache()
        }

        // Set by the all-catalogs-failed retry below when it decides to try
        // again. That retry deliberately runs AFTER the rail mutex is released
        // rather than from inside it - see there for why that is not a detail.
        var retryAfterMs = -1L

        // This build's own failure collection, not the previous build's: the
        // notice Home draws is about the rows that are on screen now.
        failedAddonsThisBuild.clear()

        try {

            // PAINT FIRST, AND BEFORE THE MUTEX (spec 2026-11-29, F1). This
            // paint used to sit INSIDE [railsRefreshMutex], so a build that had
            // to wait for a predecessor - a profile switch, a manual refresh, a
            // retry: every caller that has to know its rebuild happened, so
            // every caller that passes `coalesce = false` - painted nothing
            // until it got the lock. The 2026-11-29 paste is exactly that:
            // `firstRail=15785ms`, `mutexWait=15780ms`, `snapshotLoad=383ms`.
            // The snapshot is one preferences read and the publish refuses a
            // stale epoch on its own ([publishPinnedInPlace]), so nothing about
            // it needs the lock - only the fan-out and the live publish do.
            //
            // The homeload line's pinned section starts over here too, so the
            // report cannot mix this build's legs with the last one's (F5).
            PerfTrace.startHomeBuild(buildEpochAtStart, profileIdAtStart)

            // What is on screen before this build starts replacing it. Its
            // artwork is what the replacements inherit (previousLandscapeArt),
            // and its rows are the best stale answer for a rail whose refresh
            // fails (see snapshotOnlyRails). Captured before the pinned
            // snapshot paints, so "was the screen empty" stays meaningful.
            val railsOnScreenAtStart = _rails.value
            // The art is filed beside the rails now (item 3b), so the
            // inherited snapshot is the union of both: what the flow holds
            // for the rails on screen, over the art those rails carry.
            val artOnScreen = _railArt.value
            previousLandscapeArt =
                railsOnScreenAtStart.associate { rail ->
                    val key = railKeyOf(rail)
                    key to (rail.landscapeArt + artOnScreen[key].orEmpty())
                }

            // Keep the HITS, drop the MISSES (spec 2026-11-24, F4a).
            //
            // The memo used to be cleared whole, so every build asked TMDB
            // again for every card on Home - `home.artLookup n=108
            // total=56991ms` on the field paste, re-paid on each entry and on
            // every rebuild, on a box that had already evicted its image
            // cache under trim pressure. The clear existed for one reason, and
            // it is still honoured: the repository deliberately does not cache
            // a miss, and a lookup that came back empty while Wi-Fi was still
            // coming up has to be retried. A MISS is an empty answer, and empty
            // answers are exactly what this drops; a hit is an answer the
            // device already holds, and re-asking for it is a round trip that
            // can only come back the same. The 30-day disk row is what makes
            // that safe across a restart - the memo only spares the re-ask
            // within one session.
            landscapeLookupMemo.entries.removeAll { entry ->
                entry.value.first == null && entry.value.second == null
            }

            // PAINT FIRST (spec 2026-11-15, Home cold start F1): the pinned
            // rails as the previous session left them, on screen before a
            // single request goes out. This is the Detail pattern applied to
            // Home - what is already known is painted, the network refines it
            // in place below (`pinnedDeferred`).
            //
            // It is the whole cold-start fix: in 0.9.329 a cold Home spent
            // 35.5s resolving this batch over the network and painted nothing
            // until it landed (`homeload: pinned=35490ms`,
            // `railsReady=37764ms`). The snapshot is one synchronous
            // preferences read - no request, no wait - so what it paints
            // costs the first frame nothing.
            //
            // Nothing here gates on the warm either (see
            // `startup.pinnedWarm`): the snapshot is used as it stands, and a
            // launch with nothing cached paints skeletons instead of waiting
            // 35 seconds for a better answer.
            val pinnedSnapshotScope =
                HomePinnedSnapshot.scopeOf(
                    profileId = profileIdAtStart.orEmpty(),
                    kidsCeiling = tmdbRepository.kidsMaxAge() != null
                )
            val cachedPinnedRails =
                HomePinnedSnapshot.load(
                    getApplication<Application>(),
                    pinnedSnapshotScope
                )
            // The keys the snapshot owns, so the refine can replace exactly
            // those rails (a rail that no longer exists disappears with
            // them) and never touch a catalog rail.
            val cachedPinnedKeys =
                cachedPinnedRails.map { rail -> railKeyOf(rail) }.toSet()

            // The first rail on screen, whichever publish gets there first
            // (spec 2026-11-21 F2): the pinned snapshot, the catalog
            // snapshot, or - with no snapshot at all - the first live catalog
            // row. One-shot, and atomic because the live fan-out resolves
            // several rails on different threads.
            val firstRailRecorded =
                java.util.concurrent.atomic.AtomicBoolean(false)
            if (cachedPinnedRails.isNotEmpty()) {
                publishPinnedInPlace(
                    pinnedRails = cachedPinnedRails,
                    buildEpochAtStart = buildEpochAtStart
                )
                // The first catalog row cannot arrive before this, so the
                // pinned paint is the earliest thing this build can show.
                if (firstRailRecorded.compareAndSet(false, true)) {
                    PerfTrace.record(
                        "home.firstRail",
                        android.os.SystemClock.elapsedRealtime() - buildStartedAtMs
                    )
                }
                // home.pinned is the CACHED publish now - the moment rails
                // are on screen without the network. home.pinnedRefined (see
                // pinnedDeferred below) is the deepened batch landing.
                PerfTrace.record(
                    "home.pinned",
                    android.os.SystemClock.elapsedRealtime() - buildStartedAtMs
                )
                // The rows are on screen; make their first cards' hero URLs
                // known before the viewer can focus one (F3).
                warmHeroArtUrls(cachedPinnedRails)
            }

            railsRefreshMutex.withLock {

                // How long this build waited for the one before it (spec
                // 2026-11-24, F5). Every stage the paste showed was measured from
                // buildStartedAtMs, which is taken BEFORE this lock - so a minute
                // spent waiting for a predecessor's fan-out is indistinguishable
                // from a minute spent decoding a snapshot, and the homeload line
                // cannot say which. This one line settles it.
                PerfTrace.record(
                    "home.mutexWait",
                    android.os.SystemClock.elapsedRealtime() - buildStartedAtMs
                )

                val catalogSnapshotBuildAtStart = ++catalogSnapshotBuild

                // Rebuilding rails invalidates pagination bookkeeping: rail
                // identities are stable, but their item offsets are not.
                railInfo.clear()
                loadingRails.clear()
                exhaustedRails.clear()
                railSourceOffset.clear()
                closeCatalogGrid()

                // The pinned "Top ... Today" rails are loaded inside the
                // fan-out's own scope, BESIDE the catalog requests rather than
                // before them. They used to be awaited here, which put their
                // whole latency ahead of the first catalog request ever being
                // made - on a cold start, seconds of a fast network doing
                // nothing. No catalog rail waits for them any more either (the
                // paint-first publish above already put them on screen), so the
                // first catalog row is limited by its own fetch alone.
                var pinned: List<Rail> = emptyList()

                // The fan-out is timed from HERE, before the pinned rails are
                // launched, so home.catalogRails covers the overlap.
                val fanOutStartedAtMs =
                    android.os.SystemClock.elapsedRealtime()

                val addonsById =
                    addonManager
                        .installedAddons
                        .value
                        .associateBy { it.id }

                val pendingCatalogs =
                    addonManager
                        .getHomeCatalogConfigurations()
                        .asSequence()
                        // Some manifests (e.g. AIOStreams) list the same catalog
                        // more than once; dedupe so Home never builds two rails
                        // with the same UI key (duplicate LazyColumn keys crash
                        // the rail list, which is why catalogs showed in the
                        // add-on screen but never appeared on Home).
                        .distinctBy { configuration ->
                            configuration.addonId + "::" +
                                configuration.catalog.type.trim().lowercase() + "::" +
                                configuration.catalog.id.trim().lowercase()
                        }
                        .mapNotNull { configuration ->

                            val addon =
                                addonsById[configuration.addonId]
                                    ?: return@mapNotNull null

                            if (
                                "catalog" !in addon.resources ||
                                addon.manifestUrl == PinnedRailsSpec.MANIFEST_URL
                            ) {
                                return@mapNotNull null
                            }

                            val baseUrl =
                                addon.manifestUrl
                                    .removeSuffix("manifest.json")
                                    .removeSuffix("/")

                            PendingCatalogLoad(
                                addonName = addon.displayName,
                                baseUrl = baseUrl,
                                catalogId = configuration.catalog.id,
                                catalogType = configuration.catalog.type,
                                catalogRawName = configuration.catalog.displayName,
                                // A name the viewer set is shown verbatim, not
                                // title-cased: "AI" must not become "Ai".
                                catalogUserNamed = configuration.catalog.customName?.isNotBlank() == true
                            )
                        }
                        .toList()

                // CATALOG ORDER, by the rail key each load will publish under
                // (see catalogOrderByKey). This is the order the viewer set in
                // the add-ons screen, and it is the order Home has to draw its
                // rails in - but the fan-out below fetches concurrently, so
                // the order the rails RESOLVE in is a property of the network.
                // Both the progressive insert and the final publish read this
                // map, so the rail list is the catalog order throughout and
                // never settles into fetch-completion order. Without it every
                // rebuild (a manual add-on refresh rebuilds the whole list)
                // reshuffled the catalogs on Home, which is the "catalog order
                // on Home is switched up after Refresh all" report.
                val catalogOrder =
                    PerfTrace.timed("home.catalogOrder") {
                        catalogOrderByKey(pendingCatalogs)
                    }

                // PAINT SECOND (spec 2026-11-21 F2): the catalog rails as the
                // last completed build left them, on screen before the fan-out
                // below sends a single request. Pinned rows already painted from
                // their own snapshot; without this the catalog slots stayed
                // skeletons for `firstRail=1968ms` / `railsReady=4401ms` on the
                // 0.9.440 paste even though the viewer had seen every one of
                // these rows on the previous launch.
                //
                // Only rails still in the viewer's catalog order are painted: a
                // catalog they removed since the file was written must not come
                // back. The snapshot was filtered when it was written (kids
                // ceiling, upcoming, digital availability), and the scope is the
                // profile + ceiling - so what paints is already the set the live
                // rows would have produced. `hideUpcoming` is re-applied because
                // it can change between sessions.
                val catalogSnapshotScope =
                    HomeCatalogSnapshot.scopeOf(
                        profileId = profileIdAtStart.orEmpty(),
                        kidsCeiling = tmdbRepository.kidsMaxAge() != null
                    )
                // Timed, and OFF the main thread (spec 2026-11-24, F5). This is
                // the one segment between the pinned paint and the catalog
                // publish whose cost is not fixed by construction: it reads a
                // preferences string, decodes up to 32 rails x 40 items, and yes
                // - runs the upcoming filter over every one of them. Everything
                // else in the window is a prefs read or an in-memory filter; this
                // ran on the ViewModel's Main dispatcher, where a trimmed box
                // (`frame: p95=149ms max=999ms` on the same paste) turns a
                // 1000-item decode into a stalled frame and then into a paint
                // nobody sees. `home.snapshotLoad` now carries its own duration, so
                // the next paste says whether this segment is the residue of the
                // 59.7s or whether it is the mutex wait above.
                val cachedCatalogRails =
                    PerfTrace.timedSuspend("home.snapshotLoad") {
                        withContext(Dispatchers.Default) {
                            HomeCatalogSnapshot.load(
                                getApplication<Application>(),
                                catalogSnapshotScope
                            )
                                .filter { rail -> catalogOrder.containsKey(railKeyOf(rail)) }
                                .map { rail ->
                                    if (hideUpcoming) {
                                        rail.copy(items = filterUpcoming(rail.items))
                                    } else {
                                        rail
                                    }
                                }
                                .filter { rail -> rail.items.isNotEmpty() }
                        }
                    }
                if (
                    cachedCatalogRails.isNotEmpty() &&
                    // A refresh already has rows on screen; replacing them with
                    // the file would be a regression for the seconds the fresh
                    // fan-out takes. The snapshot is for a launch with nothing
                    // to show.
                    railsOnScreenAtStart.isEmpty()
                ) {
                    publishCatalogSnapshotInPlace(
                        catalogRails = cachedCatalogRails,
                        buildEpochAtStart = buildEpochAtStart
                    )
                    if (firstRailRecorded.compareAndSet(false, true)) {
                        PerfTrace.record(
                            "home.firstRail",
                            android.os.SystemClock.elapsedRealtime() - buildStartedAtMs
                        )
                    }
                    PerfTrace.record(
                        "home.catalogPaint",
                        android.os.SystemClock.elapsedRealtime() - buildStartedAtMs
                    )
                    // Same reason as the pinned paint: the snapshot is the screen
                    // until the fan-out answers, so its near field gets the URL
                    // warm now (F3).
                    warmHeroArtUrls(cachedCatalogRails)
                }

                // Progressive publication: each catalog rail lands in the
                // UI the moment it resolves, in catalog order — the screen
                // no longer waits for the slowest addon before painting.
                val collected =
                    java.util.Collections.synchronizedList(
                        mutableListOf<Rail>()
                    )

                // A rail whose FETCH failed (as opposed to one that answered
                // empty) means the fresh catalog set is incomplete, so the
                // snapshot must not be rewritten from it.
                val catalogFetchFailures =
                    java.util.concurrent.atomic.AtomicInteger(0)

                // The verdict passes the catalog rails launched behind their
                // publish. The snapshot is written after these answer, so the
                // next launch paints the filtered set rather than the raw rows.
                val catalogVerdictJobs =
                    java.util.Collections.synchronizedList(
                        mutableListOf<kotlinx.coroutines.Job>()
                    )

                // Streaming publishes go through a cadence (perf spec
                // 2026-11-22, item 3). The first rail still lands at once; the
                // rest of a cold load's 60-90 rows publish together at most
                // every [RAIL_STREAM_PUBLISH_MS], instead of each one replacing
                // the whole list (and re-running the screen's hides and
                // hide-watched passes) on its own.
                val streamGate =
                    RailStreamGate<Rail>(RAIL_STREAM_PUBLISH_MS) {
                        android.os.SystemClock.elapsedRealtime()
                    }

                coroutineScope {

                    val pinnedDeferred =
                        async {

                            // Hidden built-in rows are skipped HERE, not after the
                            // fetch (spec 2026-11-29). The render filter in
                            // KBHomeSlots still drops a hidden key, but by then the
                            // row has already cost its catalog request, its TMDB
                            // pages, and its place in this batch's await. One read
                            // per batch, so a toggle mid-build cannot make the
                            // three legs disagree: a toggle takes effect on the
                            // next build (the render filter covers the current
                            // paint), and the set is read live every batch, so
                            // unhiding needs no state cleared.
                            val hidden =
                                com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                                    .get(getApplication<Application>())
                                    .hiddenSet

                            // Diagnostic only (F5): the built-in keys the legs
                            // skipped, so a ~0ms `home.pinnedTopToday` reads as
                            // "every row in this leg is hidden" instead of like a
                            // fast fetch. Filled by the loaders, logged once.
                            val skippedPinnedKeys =
                                mutableListOf<String>()

                            val rails =
                                mutableListOf<Rail>()

                            // The "Top ... Today" rows the batch publishes without
                            // their availability verdicts (0.9.397). Written from
                            // the rows' own async blocks, hence the synchronized
                            // list - the same shape as the catalog collector.
                            val verdictsBehind =
                                java.util.Collections.synchronizedList(
                                    mutableListOf<PinnedVerdictsBehind>()
                                )

                            // The three legs of the pinned batch, timed apart
                            // (0.9.394). `home.pinnedRefined` said what the batch
                            // cost but not what it was made of, and the 17:47
                            // paste made that the last unattributed number on
                            // Home: `pinned=10849ms` with `catalogFetch=0ms`,
                            // `http.toptoday` at 134ms and the rail filter at
                            // 3.1s, so ~10s belonged to the batch itself and the
                            // paste could not say which call owned it. A leg with
                            // nothing to fetch records ~0ms, which is the useful
                            // answer there too.
                            val pinnedRailsStartedAtMs =
                                android.os.SystemClock.elapsedRealtime()

                            if (tmdbRepository.kidsMaxAge() != null) {
                                // Kids profile: the general-audience "Top
                                // ... Today" rails don't belong here - after
                                // ceiling filtering they are usually
                                // near-empty (today's top titles are mostly
                                // adult fare). Hardcoded kids rails replace
                                // them.
                                //
                                // The rows this leg has already published, in
                                // the order they landed (F2a): each arrival is
                                // re-merged as the head block, so the six rails
                                // paint one at a time instead of all at the
                                // speed of the slowest deepen loop.
                                val streamedKidsRails =
                                    java.util.Collections.synchronizedList(
                                        mutableListOf<Rail>()
                                    )
                                loadPinnedKidsRails(
                                    rails,
                                    hideUpcoming,
                                    landscapeCards,
                                    hidden = hidden,
                                    skipped = skippedPinnedKeys,
                                    verdictsBehind = verdictsBehind,
                                    onRailReady = { rail ->
                                        val ordered =
                                            synchronized(streamedKidsRails) {
                                                streamedKidsRails += rail
                                                streamedKidsRails.toList()
                                            }
                                        publishPinnedInPlace(
                                            pinnedRails = ordered,
                                            buildEpochAtStart = buildEpochAtStart
                                        )
                                        // A kids profile with no snapshot has
                                        // nothing on screen until this: the
                                        // first rail here IS home.firstRail.
                                        if (firstRailRecorded.compareAndSet(false, true)) {
                                            PerfTrace.record(
                                                "home.firstRail",
                                                android.os.SystemClock.elapsedRealtime() -
                                                    buildStartedAtMs
                                            )
                                        }
                                        warmHeroArtUrls(listOf(rail))
                                    }
                                )
                            } else if (
                                com.kennyb1201.kbstream.data.sync.ProfileManager
                                    .activeIsGuest()
                            ) {
                                // Guest profile: the EXACT same two "Top ...
                                // Today" rails every other profile leads with
                                // (the add-on feed, fetched directly - it does
                                // not have to be installed), then a fixed set
                                // of built-in TMDB rails behind them (see
                                // loadPinnedGuestRails) so a profile with no
                                // add-ons still opens onto a full screen. Kids
                                // Mode wins above - a profile that is both gets
                                // the ceiling-filtered kids rails.
                                loadPinnedTopTodayRails(
                                    rails,
                                    hideUpcoming,
                                    landscapeCards,
                                    verdictsBehind,
                                    hidden = hidden,
                                    skipped = skippedPinnedKeys
                                )
                                loadPinnedGuestRails(
                                    rails,
                                    hideUpcoming,
                                    landscapeCards,
                                    hidden = hidden,
                                    skipped = skippedPinnedKeys
                                )
                            } else {
                                loadPinnedTopTodayRails(
                                    rails,
                                    hideUpcoming,
                                    landscapeCards,
                                    verdictsBehind,
                                    hidden = hidden,
                                    skipped = skippedPinnedKeys
                                )
                            }
                            if (skippedPinnedKeys.isNotEmpty()) {
                                Log.d(
                                    "HOME_RAILS",
                                    "pinned skip hidden: " +
                                        skippedPinnedKeys.sorted().joinToString(", ")
                                )
                            }
                            PerfTrace.record(
                                "home.pinnedTopToday",
                                android.os.SystemClock.elapsedRealtime() -
                                    pinnedRailsStartedAtMs
                            )

                            // The viewer's own catalogs (the Catalog Builder's
                            // rule sets) load with the pinned batch. They are
                            // app-built TMDB rows like the guest rails above,
                            // and KBHomeSlots places them by their own
                            // arrangement key, so they are appended after the
                            // branches rather than woven into one.
                            val customCatalogsStartedAtMs =
                                android.os.SystemClock.elapsedRealtime()
                            loadCustomCatalogRails(
                                rails,
                                hideUpcoming,
                                landscapeCards
                            )
                            PerfTrace.record(
                                "home.pinnedCustomCatalogs",
                                android.os.SystemClock.elapsedRealtime() -
                                    customCatalogsStartedAtMs
                            )

                            // The refined pinned batch is in hand: publish it in
                            // place (same slots, same order, same keys, no rail
                            // moving down) and record the landing the viewer did
                            // not wait for. The gap between home.pinned and
                            // home.pinnedRefined is the refine time paint-first
                            // bought back.
                            //
                            // Stale-profile guard: a batch built for the profile
                            // the viewer just left is never published.
                            val pinnedPublishStartedAtMs =
                                android.os.SystemClock.elapsedRealtime()
                            if (buildEpochAtStart == railBuildEpoch) {
                                publishPinnedInPlace(
                                    pinnedRails = rails,
                                    buildEpochAtStart = buildEpochAtStart,
                                    replacing = cachedPinnedKeys
                                )
                                // The refined rows have replaced the snapshot's
                                // cards; resolve their head cards' URLs too (F3).
                                warmHeroArtUrls(rails)
                                // The next cold start paints from THIS batch, not
                                // from the one before it - once the rows that are
                                // still owed their verdicts have answered.
                                //
                                // A snapshot is written to be painted BEFORE any
                                // verdict exists, so saving the unverified batch
                                // would put a title that is not out yet back in
                                // "Top ... Today" on every launch until the next
                                // pass caught it. The behind pass writes it from
                                // its answer instead ([deferPinnedVerdicts]); here
                                // there is nothing owed, so the batch is final.
                                if (verdictsBehind.isEmpty()) {
                                    HomePinnedSnapshot.save(
                                        getApplication<Application>(),
                                        pinnedSnapshotScope,
                                        rails
                                    )
                                }
                            }
                            // The publish and the snapshot write are one leg on
                            // purpose: they are the only two things here that
                            // touch the screen and the disk, and a snapshot save
                            // that blocks the landing would read as "the rows
                            // were slow" in every other number. When a row is
                            // owed its verdicts the write happens in
                            // [deferPinnedVerdicts] instead - not before them.
                            PerfTrace.record(
                                "home.pinnedPublish",
                                android.os.SystemClock.elapsedRealtime() -
                                    pinnedPublishStartedAtMs
                            )

                            // The verdicts the Top Today rows did not wait for,
                            // and the snapshot they owe: behind the batch, the
                            // shape the catalog rows already use.
                            deferPinnedVerdicts(
                                rails = rails,
                                owed = verdictsBehind.toList(),
                                hideUpcoming = hideUpcoming,
                                buildEpochAtStart = buildEpochAtStart,
                                snapshotScope = pinnedSnapshotScope
                            )

                            // With nothing cached there was no paint-first publish
                            // above, so this landing IS the pinned paint: it
                            // carries home.pinned as well, and the paste has the
                            // number either way (negatively: it is the old
                            // behaviour's figure, which is the one that has to
                            // fall).
                            if (cachedPinnedRails.isEmpty()) {
                                PerfTrace.record(
                                    "home.pinned",
                                    android.os.SystemClock.elapsedRealtime() -
                                        buildStartedAtMs
                                )
                            }

                            PerfTrace.record(
                                "home.pinnedRefined",
                                android.os.SystemClock.elapsedRealtime() -
                                    buildStartedAtMs
                            )

                            rails
                        }

                    pendingCatalogs
                        .map { pending ->
                            async {
                                loadCatalogRail(
                                    pending,
                                    hideUpcoming,
                                    landscapeCards,
                                    buildEpochAtStart,
                                    onFetchFailure = { catalogFetchFailures.incrementAndGet() },
                                    verdictJobs = catalogVerdictJobs
                                )?.let { rail ->

                                    // No wait on the pinned batch any more: it
                                    // is already on screen (the cached publish at
                                    // the top of this build) and the refined batch
                                    // REPLACES ITS OWN SLOTS in place
                                    // (publishPinnedInPlace), so a catalog row
                                    // streaming now is never moved down by it.
                                    //
                                    // This wait is what put the first catalog row
                                    // behind a cold pinned batch - 35.5s on the
                                    // 0.9.329 report - even though the row's own
                                    // fetch had long since returned.
                                    //
                                    // Stale-profile guard (see the final
                                    // publish below): never stream a
                                    // previous profile's rows back in.
                                    if (buildEpochAtStart != railBuildEpoch) {
                                        return@let
                                    }
                                    collected.add(rail)
                                    // The first row on screen: the number a
                                    // "Home is slow" report is really about,
                                    // since rails publish as they resolve -
                                    // here, once the pinned batch above is in
                                    // hand (see the wait above).
                                    // Atomic because the fan-out resolves
                                    // several rails on different threads.
                                    if (
                                        firstRailRecorded.compareAndSet(
                                            false,
                                            true
                                        )
                                    ) {
                                        PerfTrace.record(
                                            "home.firstRail",
                                            android.os.SystemClock.elapsedRealtime() -
                                                buildStartedAtMs
                                        )
                                    }
                                    // Stream just this rail into its CATALOG
                                    // slot, so rails appear progressively in
                                    // catalog order without republishing the
                                    // whole batch (the earlier shared-list
                                    // append made rails jump/duplicate
                                    // visually).
                                    //
                                    // Its slot is the position of the first
                                    // rail already on screen that belongs
                                    // LATER in the catalog order. Appending it
                                    // after the last rail that had resolved
                                    // (what this did) put the rows on screen
                                    // in resolution order, and the rows then
                                    // had to be re-ordered under the viewer
                                    // when the build finished.
                                    //
                                    // A rail the order does not name - a
                                    // pinned/app-built row from the previous
                                    // build, or a row for a catalog that is no
                                    // longer loaded - never triggers the
                                    // insert, so the new rail lands after it.
                                    // That keeps the app-built rows at the head
                                    // of Home, exactly as the final publish
                                    // draws them.
                                    streamGate.offer(rail) { batch ->
                                        _rails.update { current ->
                                            batch.fold(current) { next, streamed ->
                                                insertStreamedRail(
                                                    current = next,
                                                    rail = streamed,
                                                    catalogOrder = catalogOrder
                                                )
                                            }
                                        }
                                    }
                                    // The rail just resolved: get its head cards'
                                    // hero URLs resolved while the viewer is still
                                    // on the row above it (F3). Bounded per rail
                                    // and cache-first, the same repository and
                                    // semaphore the hero uses. Warmed on arrival,
                                    // not on publish: the cadence is about paint
                                    // cost, and a warm held back would only land
                                    // later.
                                    warmHeroArtUrls(listOf(rail))
                                }
                            }
                        }
                        .awaitAll()

                    // Where the fan-out's own number ends (field paste
                    // 2026-11-19). `home.catalogRails` used to include the pinned
                    // batch's await, so `catalogRails=19938ms` could be a slow
                    // catalog or a slow pinned refine (`pinnedRefined=12462ms`)
                    // and the paste could not tell them apart. The fan is the last
                    // catalog row resolved; the await below is the pinned batch's
                    // own tail, recorded separately.
                    PerfTrace.record(
                        "home.catalogFan",
                        android.os.SystemClock.elapsedRealtime() - fanOutStartedAtMs
                    )
                    val pinnedAwaitStartedAtMs = android.os.SystemClock.elapsedRealtime()
                    pinned = pinnedDeferred.await()
                    PerfTrace.record(
                        "home.catalogAwaitPinned",
                        android.os.SystemClock.elapsedRealtime() - pinnedAwaitStartedAtMs
                    )
                }

                // The catalog fan-out, timed from before the pinned rails were
                // launched to the point where everything this build publishes is
                // in hand - which includes the pinned batch's await. It OVERLAPS
                // home.pinned now, so the two no longer add up to the build -
                // which is the point: this is the half the viewer waits on, and
                // it starts at once instead of after the pinned rows.
                //
                // The total is kept for every paste that already reads it; what
                // it is made of is now recorded beside it (home.catalogFan and
                // home.catalogAwaitPinned), because a 20-second figure that
                // cannot be attributed to a fetch, a filter or the pinned batch
                // is a number no fix can be aimed at.
                PerfTrace.record(
                    "home.catalogRails",
                    android.os.SystemClock.elapsedRealtime() - fanOutStartedAtMs
                )

                // Everything this build publishes, on screen. It sits between
                // home.firstRail (the first row) and home.refreshAll (which ends
                // with bookkeeping the viewer never sees).
                //
                // It is the figure that says whether the overlap above bought
                // anything, but NOT by being compared with home.pinned alone:
                // home.pinned and home.catalogRails are both measured from
                // before the pinned launch, so their SUM is the total a build
                // that fetched the pinned rails before starting the fan-out
                // would have cost. A railsReady below that sum is the overlap's
                // saving; a railsReady level with it means the shared request
                // throttle was the real limit and the overlap bought nothing,
                // in which case the fan-out should go back to starting after
                // the pinned rows.
                PerfTrace.record(
                    "home.railsReady",
                    android.os.SystemClock.elapsedRealtime() - buildStartedAtMs
                )

                // The persistent order: the pinned/app-built rows Home leads
                // with, then the catalog rails in CATALOG order. `collected`
                // holds them in fetch-completion order, which is a property of
                // the network rather than of the viewer's arrangement - and
                // this list is what Home lays the unarranged rails out by
                // (see KBHomeSlots.buildMergedEntries: the rail list IS the
                // default order).
                // A rail whose refresh failed keeps its snapshot row for this
                // session (stale beats empty - the same rule as the rate-limit
                // spec). Only keys still in the viewer's catalog order are
                // eligible, and a fresh rail always wins its slot.
                val freshCatalogRails = orderCatalogRails(collected, catalogOrder)
                val freshCatalogKeys =
                    freshCatalogRails.map { rail -> railKeyOf(rail) }.toSet()
                // A failed refresh keeps what is on screen; only a launch that
                // painted the snapshot needs the file's rows instead. On-screen
                // wins the dedupe, because it can be newer than the file.
                val staleCatalogRails =
                    (railsOnScreenAtStart + cachedCatalogRails)
                        .filter { rail -> catalogOrder.containsKey(railKeyOf(rail)) }
                        .distinctBy { rail -> railKeyOf(rail) }
                val snapshotOnlyRails = staleCatalogRails.filter { rail ->
                    railKeyOf(rail) !in freshCatalogKeys
                }

                // Re-applied here because this assignment REPLACES the whole
                // rail list: a verdict pass that landed while the build was still
                // collecting would otherwise be overwritten by the rail the
                // build collected before it. A row the pass emptied is dropped,
                // the same end state the blocking filter produced.
                val finalRails =
                    (
                        pinned +
                            orderCatalogRails(
                                freshCatalogRails + snapshotOnlyRails,
                                catalogOrder
                            )
                        )
                        .mapNotNull { rail ->
                            val items = withCatalogVerdicts(railKeyOf(rail), rail.items)
                            if (items.isEmpty()) null else rail.copy(items = items)
                        }

                // Stale-profile guard: the profile changed while this build
                // was in flight, so these rows belong to the profile the user
                // just left. Drop the build instead of repainting them — the
                // new profile's own build owns the rail list now.
                if (buildEpochAtStart != railBuildEpoch) {
                    Log.d(
                        "HOME_RAILS",
                        "dropping stale rail build (profile switched mid-load)"
                    )
                    return
                }

                _railsProfileId.value = profileIdAtStart

                _rails.value =
                    finalRails.distinctBy { railKeyOf(it) }

                // Drop the art filed for rails this build no longer has, so the
                // flow cannot grow a key per build for the life of the session.
                // Every surviving rail carries the art it inherited, so pruning
                // here cannot blink a row: the screen falls back to the rail.
                val publishedRailKeys = _rails.value.mapTo(HashSet()) { railKeyOf(it) }
                _railArt.update { art ->
                    if (art.keys.all { it in publishedRailKeys }) art
                    else art.filterKeys { it in publishedRailKeys }
                }

                // The next cold start's paint-first catalog set, written only
                // from a COMPLETE fresh set: every catalog answered, none failed
                // to fetch. A partial file is worse than an old one - it would
                // paint some rails fresh and forget the rest on the next launch
                // - and a rail that failed keeps the previous snapshot.
                //
                // Behind the screen and behind the verdicts, because the file
                // exists to be painted BEFORE any verdict exists: saving the raw
                // rows would put a title that is not out yet back on Home next
                // launch. `withCatalogVerdicts` applies the pass's recorded hides
                // after every launched pass has answered; a pass that could not
                // answer keeps its row, which is the keep-on-failure rule.
                if (catalogFetchFailures.get() == 0) {
                    val completedCatalogSet = freshCatalogRails
                    viewModelScope.launch {
                        catalogVerdictJobs.toList().forEach { job -> job.join() }
                        if (buildEpochAtStart != railBuildEpoch) return@launch
                        if (catalogSnapshotBuildAtStart != catalogSnapshotBuild) return@launch
                        HomeCatalogSnapshot.save(
                            getApplication<Application>(),
                            catalogSnapshotScope,
                            completedCatalogSet.mapNotNull { rail ->
                                val items = withCatalogVerdicts(railKeyOf(rail), rail.items)
                                if (items.isEmpty()) null else rail.copy(items = items)
                            }
                        )
                    }
                }

                // The rows are on screen; now fill in their landscape art. This
                // used to happen inside each rail's own load, before the rail
                // could be published at all (see warmLandscapeArt).
                if (landscapeCards) {
                    warmLandscapeArt(
                        _rails.value,
                        buildEpochAtStart
                    )
                }

                // Freshness stamp for onHomeResumed()'s stale-rails guard.
                railsBuiltAtMs = System.currentTimeMillis()

                // Warm the hero-art caches for everything on screen BEFORE
                // the user focuses it: focusing then becomes a cache hit and
                // the hero swaps art in one frame instead of flashing the
                // raw addon backdrop + plain title for the resolve time.
                prefetchHeroArt(
                    // The first screenful, not the first sixty items of the
                    // whole page. A cold load used to start up to 60 detail +
                    // artwork chains while the rails were still filling; a card
                    // below this window still resolves on focus through the
                    // dwell/lookahead path (perf audit, home #5).
                    finalRails
                        .take(HERO_ART_PREFETCH_RAILS)
                        .flatMap { it.items }
                )

                // Success: NOW clear any stale error (was previously done at
                // attempt START, which wiped the message before it could be
                // read - the "flashing error" on open).
                _error.value =
                    null

                // ...and publish which add-ons, if any, dropped a row in THIS
                // build. Set here, from the build's own collection, so a
                // recovered add-on goes quiet on the next build rather than
                // leaving a notice nobody can clear.
                _failedAddons.value =
                    failedAddonsThisBuild.toList().sorted()

                // Cold-start resilience: when every catalog fetch fails
                // simultaneously (network not yet up when the TV launcher
                // restores the app, DNS briefly unresolved, Wi-Fi still
                // associating) Home used to stay empty until some other
                // event (opening the home manager, toggling a setting)
                // happened to fire a rebuild. Detect the all-failed build
                // and retry the whole load a couple of times with backoff.
                if (
                    finalRails.isEmpty() &&
                    pendingCatalogs.isNotEmpty() &&
                    !forceRefresh &&
                    railLoadRetriesLeft > 0
                ) {
                    railLoadRetriesLeft -= 1
                    val backoffMs =
                        RAIL_LOAD_RETRY_BASE_DELAY_MS *
                            (RAIL_LOAD_RETRY_MAX_ATTEMPTS - railLoadRetriesLeft)

                    Log.w(
                        "HOME_RAILS",
                        "rail load produced 0 rails from " +
                            "${pendingCatalogs.size} catalogs - retrying in ${backoffMs}ms " +
                            "($railLoadRetriesLeft retries left)"
                    )

                    _isLoading.value = true
                    // Handed to the caller instead of run from here. This block
                    // is INSIDE railsRefreshMutex, and the retry is a whole
                    // loadRailsInternal - which takes that same mutex. A kotlinx
                    // Mutex is not reentrant, so recursing from here waited on a
                    // lock this very coroutine was holding: the retry never ran,
                    // the lock was never handed back, and Home stayed empty for
                    // the life of the process. It hit on exactly the cold start
                    // the retry was written for - the launcher restoring the app
                    // before Wi-Fi is up, so every catalog fails once - which is
                    // how a "No catalogs available" Home could survive every
                    // later rebuild, refresh and resume.
                    retryAfterMs = backoffMs
                    return@withLock
                }

                if (finalRails.isNotEmpty()) {
                    railLoadRetriesLeft = RAIL_LOAD_RETRY_MAX_ATTEMPTS
                } else if (
                    pendingCatalogs.isNotEmpty() &&
                    railLoadRetriesLeft == 0
                ) {
                    // Every attempt failed and the budget is spent: show a
                    // readable error INSTEAD of silently leaving Home empty.
                    // The next successful load clears it.
                    _error.value =
                        "Couldn't reach your add-ons. Check the network " +
                            "connection, then press OK to retry."
                }

                _isLoading.value =
                    false

                refreshWatchedStatus(
                    finalRails
                )

                Log.d(
                    "HOME_RAILS",
                    "rail load complete: " +
                        "pinned=${pinned.size}, " +
                        "catalogs=${pendingCatalogs.size}, " +
                        "rails=${finalRails.size}"
                )
            }

            // Out here the mutex is free, so the retry can take it. The backoff
            // is still paid before the second attempt, exactly as before.
            if (retryAfterMs >= 0L) {
                delay(retryAfterMs)
                loadRailsInternal(
                    forceRefresh = false,
                    clearCatalogCache = true
                )
            }

            // ...and the rebuild a background caller asked for while this one was
            // running. Once, here, outside the lock - the same shape as the retry
            // above, and for the same reason: what the queue used to hold was one
            // full build list per caller.
            if (railRebuildQueued) {
                railRebuildQueued = false
                val clearCache = railRebuildClearCache
                railRebuildClearCache = false
                loadRailsInternal(
                    forceRefresh = true,
                    clearCatalogCache = clearCache
                )
            }

        } catch (
            e: kotlinx.coroutines.CancellationException
        ) {

            throw e

        } catch (e: Exception) {

            Log.e(
                "HOME_RAILS",
                "loadRails failed: ${e.message}",
                e
            )

            // Cold-start races (TV launcher restoring the app before Wi-Fi/DNS
            // settle) throw hard here, then the retry below succeeds a second
            // later - showing the message immediately just flashes it. Stay
            // silent while the retry budget still has attempts; surface the
            // error only when the failure is final (or the user explicitly
            // triggered this load and deserves immediate feedback).
            val retriesStillPending = railLoadRetriesLeft > 0 && !forceRefresh

            if (
                _rails.value.isEmpty() &&
                !retriesStillPending
            ) {

                _error.value =
                    "Failed to load: ${e.message}"
            }

        } finally {

            // Unconditional, unlike the spinner below: the build slot belongs to
            // THIS call, and a build that lost its profile still has to hand it
            // back. Leaving it claimed would retire the empty-Home rebuild (see
            // railBuildInFlight) for the rest of the session.
            railBuildInFlight = false
            // Only the job the slot still points at is this build's to clear -
            // a newer build may have registered its own by now (F1).
            if (railBuildJob === buildJob) railBuildJob = null

            // Only the build that still owns the active profile may lower the
            // spinner; a build that lost the profile must leave the flag to
            // the newer build, so Home can't flash its "no catalogs" card
            // while the new profile's rails stream in.
            if (buildEpochAtStart == railBuildEpoch) {
                _isLoading.value =
                    false
            }
        }
    }

    private suspend fun loadCatalogRail(
        pending: PendingCatalogLoad,
        hideUpcoming: Boolean,
        landscapeCards: Boolean,
        buildEpoch: Long,
        /**
         * Called when the catalog could not be FETCHED (never for an empty
         * answer, which is a completed rail). The build uses it to decide
         * whether its fresh set is complete enough to replace the snapshot.
         */
        onFetchFailure: (() -> Unit)? = null,
        /** The verdict pass this row launches behind its publish, collected by
         *  the build so the snapshot can be written from its answer. */
        verdictJobs: MutableList<kotlinx.coroutines.Job>? = null
    ): Rail? {

        // First page: whatever the addon returns for skip=0 (its own page
        // size - 20, 50, 100, ...). The rest of the catalog streams in via
        // loadMoreForRail as the user scrolls, so a 1000-item catalog is
        // never fetched up front but is still fully reachable.
        //
        // The row's cost, in the two pieces it actually has (field paste
        // 2026-11-19): `homeload: catalogRails=19938ms` sat beside
        // `addon.catalog n=2 total=530ms` and `home.artLookup n=9 total=9629ms`,
        // and those three numbers do not add up to the 20 seconds - so most of a
        // cold Home load was attributed to nothing. The addon fetch is timed on
        // its own (it queues behind [catalogRequestSemaphore]), and the filter
        // pass after it is timed too, because it is not free: the kids-mode
        // verdict is a TMDB call per row and the availability filter walks all of
        // them.
        val fetchStartedAtMs = android.os.SystemClock.elapsedRealtime()
        val metas =
            try {
                fetchCatalogThrottled(
                    baseUrl = pending.baseUrl,
                    type = pending.catalogType,
                    catalogId = pending.catalogId,
                    skip = 0
                )
            } catch (e: Exception) {

                Log.e(
                    "HOME_RAILS",
                    "catalog load failed " +
                        "addon=${pending.addonName}, " +
                        "catalog=${pending.catalogId}: " +
                        e.message,
                    e
                )

                // Named for the screen, not just for logcat: this is the only
                // place a catalog failure is known, and a rail that never
                // appears is otherwise indistinguishable from a catalog that
                // is simply empty (see HomeViewModel.failedAddons).
                if (pending.addonName.isNotBlank()) {
                    failedAddonsThisBuild.add(pending.addonName)
                }
                onFetchFailure?.invoke()

                // A rail that never appears is exactly the case a fetch timer
                // has to cover, so this path records too - including the time it
                // spent queued behind the catalog semaphore.
                PerfTrace.record(
                    "home.catalogFetch",
                    android.os.SystemClock.elapsedRealtime() - fetchStartedAtMs
                )

                return null
            }

                PerfTrace.record(
            "home.catalogFetch",
            android.os.SystemClock.elapsedRealtime() - fetchStartedAtMs
        )

        if (
            metas.isEmpty()
        ) {
            return null
        }

        // The row publishes on the LOCAL filters only.
        //
        // `filterUpcoming` is a date comparison and the distinct-by is a set.
        // The verdicts behind them are neither: the digital-release check is one
        // TMDB detail fetch per MOVIE, six at a time, and the 15:52 paste
        // measured exactly that - `home.catalogFilter=27757ms` inside
        // `catalogRails=28347ms`, with the addon fetch at 0ms (snapshots) and the
        // art at 327ms. Six catalogs' first pages were ~600 movies whose release
        // date TMDB had never been asked for.
        //
        // A row does not need a verdict to be DRAWN, so the verdicts now land
        // behind the row, the shape the landscape art already uses
        // ([applyLandscapeArt]): publish with what is known, then replace the
        // rail's items in place when the pass answers - if the rail is still on
        // screen and still this profile's ([filterCatalogRowBehind]).
        //
        // What that costs: a title that is not out yet can sit in a row for the
        // seconds until its verdict lands. It is always a row the viewer has not
        // reached yet (the first row is on screen in ~0.4s), the END state is
        // identical to the blocking version, and the alternative is what this
        // paste says is too expensive: six concurrent TMDB fetches per movie
        // standing between the viewer and every row on Home.
        //
        // One card per title, as the paging append and the pinned-rail path
        // already guarantee. The LazyRow keys its cards by `type:id`, so a
        // first page that repeats one throws on the duplicate key and takes
        // Home down with it - a crash, not a duplicated poster.
        val distinct =
            (if (hideUpcoming) filterUpcoming(metas) else metas).distinctBy { it.id }

        val railKey = railKeyOf(pending.addonName, pending.catalogId, pending.catalogType)
        val visible = withCatalogVerdicts(railKey, distinct)

        if (
            visible.isEmpty()
        ) {
            return null
        }

        val rail =
            Rail(
                addonName = pending.addonName,
                catalogName = catalogDisplayName(
                    pending.catalogRawName,
                    pending.catalogUserNamed
                ),
                type = pending.catalogType,
                items = visible,
                catalogId = pending.catalogId,
                baseUrl = pending.baseUrl,
                // Inherited from the rail this replaces, and filled in behind
                // the row for whatever is still unknown: see
                // previousLandscapeArt and warmLandscapeArt.
                landscapeArt = previousLandscapeArt[
                    railKeyOf(pending.addonName, pending.catalogId, pending.catalogType)
                ] ?: emptyMap()
            )

        railInfo[railKeyOf(rail)] =
            RailInfo(
                addonName = pending.addonName,
                catalogId = pending.catalogId,
                catalogType = pending.catalogType,
                catalogRawName = pending.catalogRawName,
                baseUrl = pending.baseUrl,
                hideUpcoming = hideUpcoming,
                landscapeCards = landscapeCards,
                pinned = false
            )

        // Record where this page ended so the next scroll asks for exactly
        // the following items. A short page is NOT treated as exhausted -
        // that assumption is what capped small-page addons at their first
        // batch. The catalog is only considered done when a page comes back
        // empty (see loadMoreForRail).
        railSourceOffset[railKeyOf(rail)] = metas.size

        // The verdicts, off the row's critical path (see the comment above).
        // Launched here because the pass is suspending: the catalog rows never
        // read its answer, they only want the screen corrected - and the
        // snapshot, which must not remember a title this pass hid.
        val verdictJob = viewModelScope.launch {
            filterCatalogRowBehind(
                railKey = railKey,
                metas = metas,
                hideUpcoming = hideUpcoming,
                buildEpoch = buildEpoch
            )
        }
        verdictJobs?.add(verdictJob)

        return rail
    }

    /**
     * Resolves a published catalog row's verdicts - upcoming, digital
     * availability, kids ceiling - and replaces the row's items if any of them
     * hid something.
     *
     * The pass is unchanged; only its position moved. It used to run inside
     * [loadCatalogRail], so every row waited for a TMDB detail fetch per movie in
     * it: `home.catalogFilter=27757ms` of a `catalogRails=28347ms` cold load, on a
     * box where the first row itself was on screen in 409ms.
     *
     * Three guards:
     *
     *  - the profile this build belonged to is still active ([railBuildEpoch]), or
     *    a previous profile's verdicts could hide titles on the new one's row;
     *  - the hides are recorded by rail KEY before the screen is touched, so the
     *    row may not exist yet and the build's own publishes still honour them
     *    ([withCatalogVerdicts]);
     *  - only a pass that actually hid something records or rewrites anything, so
     *    the ordinary case (nothing un-released, no ceiling) publishes once and
     *    stays put.
     *
     * A failure is not a failure to show: an unavailable-or-unresolvable title is
     * kept by the filter itself, and a pass that throws leaves the row exactly as
     * published.
     *
     * SUSPENDING, and it returns the ids it kept (0.9.397). The pinned "Top ...
     * Today" rows owe the same pass behind their publish
     * ([deferPinnedVerdicts]), and what they have to persist - the pinned
     * snapshot - is the pass's ANSWER, not the row on screen. Callers that only
     * want the screen updated launch it ([loadCatalogRail]). Null means the pass
     * could not answer, and the caller must leave what it has alone.
     */
    private suspend fun filterCatalogRowBehind(
        railKey: String,
        metas: List<MetaPreview>,
        hideUpcoming: Boolean,
        buildEpoch: Long,
        // Which leg's cost this is. The catalogs keep the field number they have
        // always had; the pinned rows record their own, so a paste can say which
        // of the two asked TMDB and which one stalled Home.
        label: String = "home.catalogFilter"
    ): Set<String>? {
        val startedAtMs = android.os.SystemClock.elapsedRealtime()

        // The pinned rows' answers are PERSISTED (the pinned snapshot), so their
        // lookups get their own permits instead of queueing behind every catalog
        // row's backlog - the 0.9.422 paste put `pinnedVerdicts=10944ms` behind
        // `catalogFilter=11603ms` for no reason but the queue they shared.
        val pinnedLeg = label == "home.pinnedVerdicts"

        // Prior verdicts for unchanged rows (spec 2026-12-08, F4). The pass is
        // the same question asked of the same titles on every build - the paste
        // read `catalogFilter=3070ms` and `pinnedVerdicts=3339ms` inside one
        // 6.07 s reconcile - so a rail whose id set and hide-upcoming switch are
        // what they were last time reuses the answer instead of asking TMDB
        // again. Any change to the set (a new title, one gone) misses.
        val askedNow =
            (if (hideUpcoming) filterUpcoming(metas) else metas).distinctBy { it.id }
        val askedIds = askedNow.map { meta -> meta.id }.toSet()
        val verdictKey = "$railKey|$hideUpcoming"
        catalogVerdictAsked[verdictKey]?.let { prior ->
            if (prior == askedIds) {
                PerfTrace.recordCount("home.catalogVerdictReuse", 1L)
                return askedIds - catalogHiddenIds[railKey].orEmpty()
            }
        }

        val verdicts =
            try {
                if (hideUpcoming) {
                    tmdbRepository.kidsFilterMetas(
                        applyDigitalAvailabilityFilter(
                            filterUpcoming(metas),
                            pinnedLeg = pinnedLeg,
                            onStats = { stats ->
                                recordVerdictPassStats(label, stats, buildEpoch)
                            }
                        )
                    )
                } else {
                    tmdbRepository.kidsFilterMetas(metas)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(
                    "HOME_RAILS",
                    "catalog verdicts failed for $railKey: " +
                        e.message, e
                )
                return null
            }

        PerfTrace.record(
            label,
            android.os.SystemClock.elapsedRealtime() - startedAtMs
        )

        if (buildEpoch != railBuildEpoch) return null

        val kept = verdicts.distinctBy { it.id }
        val keptIds = kept.map { meta -> meta.id }.toSet()
        val asked = askedNow
        val hidden = askedIds - keptIds
        catalogVerdictAsked[verdictKey] = askedIds

        // The filters only ever remove, so nothing hidden means the row is
        // already what this pass would publish.
        if (hidden.isEmpty()) return keptIds

        /*
         * Recorded BEFORE the screen is consulted, because the row may not
         * have been inserted yet: the build streams each rail as it resolves
         * and publishes the whole list at the end, and either of those would
         * otherwise put back a title this pass just hid. The map is what
         * [withCatalogVerdicts] reads in both places.
         */
        catalogHiddenIds.compute(railKey) { _, existing ->
            existing.orEmpty() + hidden
        }

        _rails.update { current ->
            if (kept.isEmpty()) {
                // Every title was filtered: the blocking version never
                // published this row at all, so neither does this one.
                current.filterNot { rail -> railKeyOf(rail) == railKey }
            } else {
                current.map { rail ->
                    if (railKeyOf(rail) == railKey) {
                        rail.copy(items = withCatalogVerdicts(railKey, rail.items))
                    } else {
                        rail
                    }
                }
            }
        }

        return keptIds
    }

    /**
     * Titles a behind-row verdict pass has hidden, by rail key.
     *
     * Only the IDS the pass removed, never a replacement item list, because ids
     * compose with everything else that touches a row: a page appended later
     * keeps its own items, and a rebuild of the same catalog publishes the row
     * already filtered instead of resurrecting a title the pass hid. The final
     * publish replaces the whole rail list (`_rails.value = finalRails`), so
     * without this a verdict that landed mid-build would be undone by the build's
     * own last write.
     */
    private val catalogHiddenIds =
        java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    /**
     * The id set each rail owed its verdicts for, the last time the pass ran
     * (spec 2026-12-08, F4).
     *
     * A rail whose ids did not move cannot have a different verdict, so the pass
     * is skipped for it and `catalogHiddenIds` is handed back as the answer. The
     * key carries the hide-upcoming switch, because that switch changes the
     * question.
     */
    private val catalogVerdictAsked =
        java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    /** [items] with the verdict pass's hides applied, when it has any for [railKey]. */
    private fun withCatalogVerdicts(
        railKey: String,
        items: List<MetaPreview>
    ): List<MetaPreview> {
        val hidden = catalogHiddenIds[railKey] ?: return items
        if (hidden.isEmpty()) return items
        return items.filterNot { meta -> meta.id in hidden }
    }

    private suspend fun fetchCatalogThrottled(
        baseUrl: String,
        type: String,
        catalogId: String,
        skip: Int = 0,
        maxItems: Int = Int.MAX_VALUE,
        // The pinned batch spends its own reserved permits (see
        // [pinnedCatalogSemaphore]); every other caller shares the fan-out's.
        pinned: Boolean = false
    ): List<MetaPreview> {

        val permits = if (pinned) pinnedCatalogSemaphore else catalogRequestSemaphore

        return permits
            .withPermit {

                repository.getCatalog(
                    baseUrl = baseUrl,
                    type = type,
                    catalogId = catalogId,
                    skip = skip
                ).take(maxItems)
            }
    }

    /**
     * Stable identity for a rail across pagination updates: same value as
     * the LazyColumn key built in HomeScreen (minus the type prefix). Both
     * sides must stay in sync.
     */
    private fun railKeyOf(rail: Rail): String {

        return railKeyOf(rail.addonName, rail.catalogId, rail.type)
    }

    /**
     * The same identity, from its parts.
     *
     * Exists so a rail's identity is knowable before the rail is built, which is
     * what [previousLandscapeArt] needs to hand a rebuilding rail the artwork of
     * the one it is replacing - and what the catalog-order map is keyed by
     * before any rail exists at all (see [catalogOrderByKey]). One spelling, in
     * [catalogRailKey], so a rail's published order can never be computed
     * against a different identity than the rail itself carries.
     */
    private fun railKeyOf(addonName: String, catalogId: String?, type: String): String =
        catalogRailKey(addonName, catalogId, type)

    /**
     * Publishes [pinnedRails] as the head of Home, in their own slots, without
     * disturbing anything else on screen (spec 2026-11-15, Home cold start F1).
     *
     * Called twice per build: once with the CACHED batch at the start (the
     * paint-first publish), once with the deepened batch when `pinnedDeferred`
     * lands (the refine). Both times the pinned rows are the head of the list -
     * that is where the final publish draws them too (`pinned + catalog rails`) -
     * so "in place" means the same slots in the same order, filled with better
     * items. The refine also passes the keys it is replacing, which is how a rail
     * that no longer exists in the new batch stops being drawn instead of being
     * left behind as a stale head row.
     *
     * [buildEpochAtStart] is the build's own epoch: a batch that resolves for the
     * profile the viewer just left never reaches the screen.
     */
    private fun publishPinnedInPlace(
        pinnedRails: List<Rail>,
        buildEpochAtStart: Long,
        replacing: Set<String> = emptySet()
    ) {
        if (buildEpochAtStart != railBuildEpoch) return
        if (pinnedRails.isEmpty()) return
        _rails.update { current ->
            PinnedRailMerge.merge(
                current = current,
                pinned = pinnedRails,
                replacing = replacing,
                keyOf = { rail -> railKeyOf(rail) }
            )
        }
    }

    /**
     * Publishes the catalog snapshot into its slots (spec 2026-11-21 F2).
     *
     * Unlike the pinned refine this does not touch the rails already on screen:
     * the snapshot is the CATALOG half only, so it appends after the pinned
     * paint and replaces any same-key row (a previous session's row still held
     * in memory on a same-process rebuild). The live fan-out then replaces each
     * slot as its fresh rail resolves, and the final publish orders the lot.
     */
    private fun publishCatalogSnapshotInPlace(
        catalogRails: List<Rail>,
        buildEpochAtStart: Long
    ) {
        if (buildEpochAtStart != railBuildEpoch) return
        if (catalogRails.isEmpty()) return
        _rails.update { current ->
            val byKey = current.associateBy { rail -> railKeyOf(rail) }
            // Same identity rule as the pinned merge (spec 2026-12-08, F4): an
            // unchanged rail keeps the instance on screen so its row does not
            // recompose for a publish that changed nothing.
            val reused = catalogRails.map { rail ->
                val existing = byKey[railKeyOf(rail)]
                if (existing != null && existing == rail) existing else rail
            }
            val incoming = reused.map { rail -> railKeyOf(rail) }.toSet()
            current.filterNot { rail -> railKeyOf(rail) in incoming } + reused
        }
    }

    /**
     * A pinned row published without its availability verdicts (0.9.397).
     *
     * [metas] is what the row was BUILT from, after the addon answered and
     * before any filter: the behind pass has to see what the local filters took
     * out as well as what they kept, or the two sets cannot be compared.
     */
    private class PinnedVerdictsBehind(
        val railKey: String,
        val metas: List<MetaPreview>
    )

    /**
     * The pinned rows' verdicts, behind the batch they belong to.
     *
     * [loadPinnedTopTodayRails] publishes on the local filters so the rows land
     * at the speed of the addon feed, and hands the items it published to this
     * pass. It runs the same filter the blocking version ran, through the same
     * one implementation the catalog rows use ([filterCatalogRowBehind]) - so
     * the profile guard, the pre-publish hide record and the empty-row drop are
     * not re-stated here - and then writes the pinned snapshot.
     *
     * The snapshot is the reason this is not simply the catalog call: it is what
     * the NEXT cold start paints, and that paint happens before any verdict
     * exists. It is therefore written from the ANSWER, and only when every row
     * owed one answered - an older snapshot is a row that was right when it was
     * written, while a partial one would resurrect the very titles the pass hid.
     *
     * Nothing about the snapshot's timing is lost against 0.9.396: there the
     * batch could not be saved before `pinnedRefined`, which was this pass's own
     * cost (17.1s in the 2026-11-19 paste), so the file was written at the same
     * moment it is written here - with the screen now up 17s earlier.
     */
    private fun deferPinnedVerdicts(
        rails: List<Rail>,
        owed: List<PinnedVerdictsBehind>,
        hideUpcoming: Boolean,
        buildEpochAtStart: Long,
        // The snapshot key this build resolved (HomePinnedSnapshot.scopeOf) -
        // the same one the paint-first load came from, so the pass writes the
        // file this profile reads.
        snapshotScope: String
    ) {
        if (owed.isEmpty()) return
        viewModelScope.launch {
            // In PARALLEL, the way the rows were fetched: the two legs used to
            // run side by side inside the batch, and serialising them here would
            // put the snapshot a second leg's latency after where it lands today.
            val answers =
                coroutineScope {
                    owed.map { entry ->
                        async {
                            entry.railKey to
                                filterCatalogRowBehind(
                                    railKey = entry.railKey,
                                    metas = entry.metas,
                                    hideUpcoming = hideUpcoming,
                                    buildEpoch = buildEpochAtStart,
                                    label = "home.pinnedVerdicts"
                                )
                        }
                    }.awaitAll()
                }

            // Every owed row has to answer before the snapshot is replaced: a
            // partial file is the one thing worse than an old one.
            if (answers.any { (_, kept) -> kept == null }) return@launch
            val keptById =
                answers.mapNotNull { (key, kept) -> kept?.let { key to it } }.toMap()

            if (buildEpochAtStart != railBuildEpoch) return@launch

            // A row the pass emptied is dropped here too, so the snapshot cannot
            // hold a rail the screen no longer draws.
            val snapshot =
                rails.mapNotNull { rail ->
                    val kept = keptById[railKeyOf(rail)] ?: return@mapNotNull rail
                    val items = rail.items.filter { meta -> meta.id in kept }
                    if (items.isEmpty()) null else rail.copy(items = items)
                }

            HomePinnedSnapshot.save(
                getApplication<Application>(),
                snapshotScope,
                snapshot
            )
        }
    }


    /**
     * Reads [fetchPage] until [target] items have SURVIVED [filter], the feed
     * runs out, or [maxPage] pages have been read (default [PINNED_RAIL_MAX_PAGE],
     * the kids rails pass [KIDS_RAIL_MAX_PAGE] because their English-original
     * filter shrinks the raw pool).
     *
     * The filters are what make the loop necessary rather than greedy: a TMDB
     * page is twenty raw rows, and the digital-release and kids-ceiling passes
     * can drop most of them - which is how a rail built from a single page
     * ended up six items long (or empty, for "New Kids Shows"). Filtering each
     * page as it arrives and stopping as soon as enough has survived keeps the
     * cost proportional to what is actually used.
     *
     * Deduplicated by id across pages: a popularity-sorted discover page shifts
     * as titles gain votes, so page two can repeat a row page one already had.
     *
     * A page that comes back EMPTY ends the read - that is TMDB saying there is
     * nothing past it. A page that comes back short does not, deliberately: a
     * caller may have already filtered rows out of the raw page (the guest rows
     * drop non-English titles), so "fewer than twenty" is not a reliable last-
     * page signal. Continuing costs at most one extra request per rail.
     */
    private suspend fun deepenPinnedRail(
        target: Int,
        fetchPage: suspend (Int) -> List<TmdbDiscoverItem>?,
        toMeta: (TmdbDiscoverItem) -> MetaPreview,
        // Suspending because the ceiling pass ([kidsFilterMetas]) and the
        // digital-availability pass are both suspending lookups.
        filter: suspend (List<MetaPreview>) -> List<MetaPreview>,
        // The raw-row budget. Only the six kids rails raise it; every other
        // caller keeps the shared default.
        maxPage: Int = PINNED_RAIL_MAX_PAGE,
    ): List<MetaPreview> {
        val kept = LinkedHashMap<String, MetaPreview>()
        var page = 1
        while (page <= maxPage && kept.size < target) {
            val items = runCatchingCancellable { fetchPage(page) }.getOrNull().orEmpty()
            if (items.isEmpty()) break
            filter(items.map(toMeta)).forEach { meta -> kept.putIfAbsent(meta.id, meta) }
            page++
        }
        return kept.values.toList()
    }

    /**
     * Kids-profile replacement for the pinned "Top ... Today" rails: six
     * hardcoded rails sourced from TMDB discover — the two standing rows
     * ("Top Kids Movies" / "Top Kids Shows": popular family + animation,
     * certified-release floor), then two recency rows ("New Kids Movies" /
     * "New Kids Shows": the same genre sets and age ceiling over a rolling
     * ninety-day release window — see [KidsNewRailRules]), then two trending
     * rows ("Trending Kids Movies" / "Trending Kids Shows": the same genres
     * and ceiling, sorted by popularity over a wider window — see
     * [KidsTrendingRailRules]) so kids get a real, always-populated version of
     * the rows the main profile sees, something actually new in it, and what
     * is popular in it right now. Every item still runs through the ceiling
     * filter (TMDB certification check) before it lands on the rail.
     */
    private suspend fun loadPinnedKidsRails(
        result: MutableList<Rail>,
        hideUpcoming: Boolean,
        landscapeCards: Boolean,
        /** The built-in keys the viewer hid (read once per batch, see the caller). */
        hidden: Set<String>,
        /** Diagnostic only: this leg's skipped keys, for the batch's log line. */
        skipped: MutableList<String>,
        /**
         * The rows this leg publishes BEFORE their digital-release verdicts
         * (spec 2026-11-29, F2b).
         *
         * Until this spec the kids leg paid the verdicts inline, inside the
         * batch the screen awaits - so a rail was six deepen loops deep before
         * any of it could be drawn, and the whole batch landed at once
         * (`home.catalogAwaitPinned=5058ms`, `home.railsReady=21408ms`). The
         * Top Today leg has published this way since 0.9.397 (its rows land on
         * the local filters and owe their verdicts to [deferPinnedVerdicts]);
         * the kids leg was the one batch left. The ceiling does NOT move: it is
         * inline in the fetch (discoverKB's kidsFilterItems), because a kids
         * profile must never show an above-ceiling title even for a frame.
         */
        verdictsBehind: MutableList<PinnedVerdictsBehind>,
        /**
         * Called with each rail as its own deepen loop finishes (F2a), so the
         * screen paints rails one by one instead of waiting for all six.
         */
        onRailReady: suspend (Rail) -> Unit
    ) {
        // The six queries this profile draws where the Top Today rows would
        // be: the two standing popularity rows, then the two recency rows
        // (see [KidsNewRailRules] for what makes those "new"), then the two
        // trending rows (see [KidsTrendingRailRules]). Only the query differs
        // between them — the TMDB mapping, the digital-release/ceiling
        // pipeline and the Rail build below are one block for all six.
        val queries = listOf(
            KidsRailQuery(
                mediaType = "movie",
                sortBy = "popularity.desc",
                catalogId = "top_kids_movies",
                catalogName = "Top Kids Movies",
                filters = com.kennyb1201.kbstream.data.kb.KBFilters(
                    // Animation OR Family. The PIPE is the OR: TMDB reads a
                    // COMMA as an AND, so "16,10751" was asking for titles that
                    // are animated AND family-tagged at once, which is a far
                    // smaller pool than the row was written for. (The kids
                    // ceiling below still drops anything adult-tagged, so
                    // widening the genre set cannot leak one in.)
                    withGenres = "16|10751",
                    voteCountGte = 20,
                    releaseDateGte = "1970-01-01",
                    // English-original only, server-side (with_original_language):
                    // a French animated film with an English dub is still a
                    // foreign title in this row, and filtering at the discover
                    // level means it never enters the pipeline at all.
                    withOriginalLanguage = "en"
                )
            ),
            KidsRailQuery(
                mediaType = "tv",
                sortBy = "popularity.desc",
                catalogId = "top_kids_shows",
                catalogName = "Top Kids Shows",
                filters = com.kennyb1201.kbstream.data.kb.KBFilters(
                    // Kids OR Animation, the series twin of the list above - a
                    // pipe, for the reason spelled out there.
                    withGenres = "10762|16",
                    voteCountGte = 20,
                    releaseDateGte = "1970-01-01",
                    // English-original only - see the movie query above.
                    withOriginalLanguage = "en"
                )
            )
        ) + KidsNewRailRules.queries(LocalDate.now()) +
            KidsTrendingRailRules.queries(LocalDate.now())

        // A hidden row is skipped before any request, so all six hidden means the
        // leg makes no TMDB discover call at all (spec 2026-11-29). A visible row
        // fetches, deepens and filters exactly as it did.
        val visibleQueries =
            queries.filter { query ->
                val key = com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                    .builtinKeyForCatalogId(query.catalogId)
                if (key != null && key in hidden) {
                    skipped.add(key)
                    false
                } else {
                    true
                }
            }
        if (visibleQueries.isEmpty()) return

        coroutineScope {
            visibleQueries.map { query ->
                async {
                    try {
                        // Read pages until enough rows have SURVIVED the
                        // filters - see [deepenPinnedRail]. A single page is
                        // twenty raw rows, and the digital and ceiling passes
                        // can cut that to a handful (or to nothing at all:
                        // "New Kids Shows" came back empty).
                        val filtered = deepenPinnedRail(
                            target = PINNED_RAIL_TARGET_ITEMS,
                            // Six kids rails only, and their own budget: the
                            // English-original filter shrinks the raw pool, so
                            // the kids path does not inherit the loop's default
                            // silently. Since spec 2026-11-30 F2 that budget is
                            // the shared eight pages (it was twelve), so one
                            // cold kids build is at most 48 discover calls.
                            // The loop still stops early when full.
                            maxPage = KIDS_RAIL_MAX_PAGE,
                            fetchPage = { page ->
                                tmdbRepository.discoverKB(
                                    mediaType = query.mediaType,
                                    page = page,
                                    sortBy = query.sortBy,
                                    filters = query.filters
                                )
                            },
                            toMeta = { item ->
                                MetaPreview(
                                    id = "tmdb:" + item.id,
                                    type = query.type,
                                    name = item.name ?: item.title.orEmpty(),
                                    poster = item.posterPath
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let { TmdbRepository.POSTER_BASE + it },
                                    background = item.backdropPath
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let { TmdbRepository.BACKDROP_BASE + it },
                                    releaseInfo = (item.firstAirDate ?: item.releaseDate)
                                        ?.takeIf { it.length >= 4 }
                                        ?.take(4),
                                    // The star caption's own score. These rows come
                                    // straight from TMDB, so the discover item's
                                    // vote average is all there is - without it
                                    // every built-in rail drew no stars while an
                                    // add-on rail beside it did (see tmdbRating).
                                    tmdbRating = item.voteAverage?.takeIf { it > 0.0 }
                                )
                            },
                            // Upcoming only (spec 2026-11-29, F2b/F2c).
                            //
                            // The ceiling re-check that used to be here was
                            // belt-and-braces over what [discoverKB] already
                            // did: it runs `kidsFilterItems` over every page it
                            // returns when kids mode is on, so every meta in
                            // this list has passed the ceiling - and that is
                            // still the inline gate, not a deferred one.
                            // Re-running it resolved a US certification per
                            // title under the shared six permits, twenty titles
                            // a page, six rails deep: the paste's
                            // `catalogFilter=2558ms` average was mostly this.
                            //
                            // The digital-release verdict is the one pass that
                            // moves behind: it goes into [verdictsBehind] below
                            // and is paid after the rows are on screen, through
                            // the same ById/year-gated/memoised path every other
                            // behind pass uses. Upcoming stays here because it
                            // is a date compare on the item itself - a page
                            // whose not-yet-released rows still counted would
                            // just fetch pages for titles it then drops.
                            filter = { metas ->
                                if (hideUpcoming) filterUpcoming(metas) else metas
                            }
                        )

                        if (filtered.isEmpty()) return@async null

                        val rail = Rail(
                            addonName = KIDS_ADDON_NAME,
                            catalogName = query.catalogName,
                            type = query.type,
                            items = filtered,
                            catalogId = query.catalogId,
                            baseUrl = null,
                            landscapeArt = previousLandscapeArt[
                                railKeyOf(
                                    KIDS_ADDON_NAME,
                                    query.catalogId,
                                    query.type
                                )
                            ] ?: emptyMap(),
                            // "Top Kids Movies" is a standing, and its two new
                            // siblings are the same kind of app-built row.
                            ranked = true
                        )

                        railInfo[railKeyOf(rail)] = RailInfo(
                            addonName = KIDS_ADDON_NAME,
                            catalogId = rail.catalogId ?: "",
                            catalogType = rail.type,
                            catalogRawName = rail.catalogName,
                            baseUrl = "",
                            hideUpcoming = hideUpcoming,
                            landscapeCards = landscapeCards,
                            pinned = true
                        )

                        // The source is one fixed TMDB page — no pagination.
                        exhaustedRails.add(railKeyOf(rail))

                        // The verdicts this row owes (F2b): its own items, after
                        // the ceiling (inline in the fetch) and the upcoming
                        // compare, before the digital-release pass. Owed only
                        // when that filter is on at all, so the leg records
                        // nothing - and the paste records nothing for it - when
                        // there is no pass to run.
                        if (hideUpcoming) {
                            verdictsBehind += PinnedVerdictsBehind(
                                railKeyOf(rail),
                                filtered
                            )
                        }

                        // Stream it (F2a): this rail is finished, so it goes on
                        // screen now rather than when the slowest of the six
                        // lands. The batch still awaits it below for
                        // `railsReady`, and the refined publish still replaces
                        // the whole head block from the same list.
                        onRailReady(rail)

                        rail
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        // A profile switch cancels this build (spec 2026-11-29,
                        // F1): a leg that swallowed that would finish a deepen
                        // loop the switch exists to stop.
                        throw e
                    } catch (e: Exception) {
                        Log.e(
                            "HOME_RAILS",
                            "kids pinned rail load failed ${query.catalogId}: " + e.message,
                            e
                        )
                        null
                    }
                }
            }
                .awaitAll()
                .filterNotNull()
                .forEach { rail -> result += rail }
        }
    }

    /** Item source of a guest-profile rail (see [loadPinnedGuestRails]). */
    private enum class GuestRailSource { DISCOVER, ON_THE_AIR, TRENDING }

    /**
     * Guest-profile replacement for the pinned "Top ... Today" rails: a fixed
     * set of built-in, TMDB-backed rows so a profile with no add-ons installed
     * still opens onto a full screen.
     *
     * The two "Top ... Today" rails are NOT built here: the caller runs
     * [loadPinnedTopTodayRails] first, so a guest leads with the exact same
     * ranked rows every other profile does. This builds what follows them, in
     * order:
     *   Latest Digital Releases
     *   Airing Now
     *   Trending This Week
     *   Popular Movies / Popular Shows
     *   Top Rated Movies / Top Rated Shows
     * "Continue Watching" leads them all and is NOT built here either - it comes
     * from the profile's own history, like every other profile.
     *
     * Every row is the app's own /discover query through [TmdbRepository], so
     * there is no add-on to install and nothing to keep in sync. Each still runs
     * the app-wide digital-release filter and the kids ceiling before it lands,
     * exactly as the add-on rails do.
     *
     * Source notes: "Airing Now" and "Trending This Week" are TMDB's real
     * feeds (/tv/on_the_air and /trending/{movie,tv}/week) rather than discover
     * windows, so both stay distinct from the evergreen "Popular" rows.
     */
    private suspend fun loadPinnedGuestRails(
        result: MutableList<Rail>,
        hideUpcoming: Boolean,
        landscapeCards: Boolean,
        /** The built-in keys the viewer hid (read once per batch, see the caller). */
        hidden: Set<String>,
        /** Diagnostic only: this leg's skipped keys, for the batch's log line. */
        skipped: MutableList<String>
    ) {
        val todayIso = java.time.LocalDate.now().toString()

        // English-only browse filter (Settings' switch, on by default). The
        // guest rows are browse surfaces, so they honour it like every other
        // discover rail - a guest previously saw every region's top titles
        // ("a lot of foreign stuff"). The discover rows filter server-side and
        // then again in the fetch below; the two FEED rows (/tv/on_the_air,
        // /trending/*/week) have no with_original_language parameter, so that
        // pass is the only filter they get. Null when the switch is off.
        val language = tmdbRepository.browseLanguage()

        // One row's query. No built-in row is ranked - the ranked rows a guest
        // leads with are the shared Top Today ones from
        // [loadPinnedTopTodayRails]. A row either runs a discover query
        // ([sortBy] + [filters]) or comes from one of the dedicated feeds
        // ([GuestRailSource.ON_THE_AIR] / [GuestRailSource.TRENDING]).
        data class Spec(
            val catalogId: String,
            val title: String,
            val mediaType: String,  // discover: "movie" | "tv"
            val railType: String,   // rail: "movie" | "series"
            val source: GuestRailSource = GuestRailSource.DISCOVER,
            val sortBy: String = "popularity.desc",
            val filters: com.kennyb1201.kbstream.data.kb.KBFilters? = null,
            val ranked: Boolean = false
        )

        fun filters(
            voteCountGte: Int,
            releaseDateGte: String? = null,
            releaseDateLte: String? = null
        ) = com.kennyb1201.kbstream.data.kb.KBFilters(
            voteCountGte = voteCountGte,
            releaseDateGte = releaseDateGte,
            releaseDateLte = releaseDateLte,
            // Server-side English-only, so a discover row still fills with
            // real titles instead of being filtered down to a handful here.
            withOriginalLanguage = language
        )

        val specs = listOf(
            Spec(
                catalogId = "guest_latest_digital",
                title = "Latest Digital Releases",
                mediaType = "movie",
                railType = "movie",
                sortBy = "primary_release_date.desc",
                filters = filters(voteCountGte = 5, releaseDateLte = todayIso)
            ),
            // The two real feeds: TMDB's on-the-air and weekly-trending
            // endpoints, not discover windows (see TmdbRepository.onTheAir /
            // trendingWeek).
            Spec(
                catalogId = "guest_airing_now",
                title = "Airing Now",
                mediaType = "tv",
                railType = "series",
                source = GuestRailSource.ON_THE_AIR
            ),
            Spec(
                catalogId = "guest_trending_week",
                title = "Trending This Week",
                mediaType = "movie",
                railType = "movie",
                source = GuestRailSource.TRENDING
            ),
            Spec(
                catalogId = "guest_popular_movies",
                title = "Popular Movies",
                mediaType = "movie",
                railType = "movie",
                sortBy = "popularity.desc",
                filters = filters(voteCountGte = 50)
            ),
            Spec(
                catalogId = "guest_popular_shows",
                title = "Popular Shows",
                mediaType = "tv",
                railType = "series",
                sortBy = "popularity.desc",
                filters = filters(voteCountGte = 20)
            ),
            Spec(
                catalogId = "guest_top_rated",
                title = "Top Rated Movies",
                mediaType = "movie",
                railType = "movie",
                sortBy = "vote_average.desc",
                filters = filters(voteCountGte = 500)
            ),
            // The TV half of the ranking, directly under the movie one. The
            // id stays "guest_top_rated" for the movies row so a saved rail
            // arrangement (order/pin/hide, keyed by catalogId) survives the
            // title change; the show row gets its own id.
            Spec(
                catalogId = "guest_top_rated_shows",
                title = "Top Rated Shows",
                mediaType = "tv",
                railType = "series",
                sortBy = "vote_average.desc",
                filters = filters(voteCountGte = 500)
            )
        )

        // A hidden row is skipped before any request, so all seven hidden means
        // the leg makes no discover / on-the-air / trending call at all (spec
        // 2026-11-29). The English-only filter and the per-row deepening below
        // are untouched for a visible row.
        val visibleSpecs =
            specs.filter { spec ->
                val key = com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                    .builtinKeyForCatalogId(spec.catalogId)
                if (key != null && key in hidden) {
                    skipped.add(key)
                    false
                } else {
                    true
                }
            }
        if (visibleSpecs.isEmpty()) return

        coroutineScope {
            visibleSpecs.map { spec ->
                async {
                    try {
                        // Same page-deepening the kids rails get: one page is
                        // twenty raw rows, and a guest row that read a single
                        // page rendered barely a dozen items once the language
                        // and digital-availability filters had run. Read until
                        // enough has survived.
                        val filtered = deepenPinnedRail(
                            target = PINNED_RAIL_TARGET_ITEMS,
                            fetchPage = { page ->
                                when (spec.source) {
                                    GuestRailSource.ON_THE_AIR ->
                                        tmdbRepository.onTheAir(page = page)
                                    GuestRailSource.TRENDING ->
                                        tmdbRepository.trendingWeek(spec.mediaType, page = page)
                                    GuestRailSource.DISCOVER -> tmdbRepository.discoverKB(
                                        mediaType = spec.mediaType,
                                        page = page,
                                        sortBy = spec.sortBy,
                                        filters = spec.filters
                                    )
                                }.orEmpty()
                                    .let { list ->
                                        if (language == null) {
                                            list
                                        } else {
                                            // Fails open on a missing language:
                                            // only a title that positively names
                                            // a different one is dropped.
                                            list.filter { item ->
                                                item.originalLanguage == null ||
                                                    item.originalLanguage.equals(
                                                        language,
                                                        ignoreCase = true
                                                    )
                                            }
                                        }
                                    }
                            },
                            toMeta = { item ->
                                MetaPreview(
                                    id = "tmdb:" + item.id,
                                    type = spec.railType,
                                    name = item.name ?: item.title.orEmpty(),
                                    poster = item.posterPath
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let { TmdbRepository.POSTER_BASE + it },
                                    background = item.backdropPath
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let { TmdbRepository.BACKDROP_BASE + it },
                                    releaseInfo = (item.firstAirDate ?: item.releaseDate)
                                        ?.takeIf { it.length >= 4 }
                                        ?.take(4),
                                    tmdbRating = item.voteAverage?.takeIf { it > 0.0 }
                                )
                            },
                            // Same two filters the add-on rails run: the app-wide
                            // digital-release filter (when "hide upcoming" is on)
                            // and the kids ceiling (a no-op unless the profile is
                            // also a kids profile).
                            filter = { metas ->
                                if (hideUpcoming) {
                                    tmdbRepository.kidsFilterMetas(
                                        applyDigitalAvailabilityFilter(filterUpcoming(metas))
                                    )
                                } else {
                                    tmdbRepository.kidsFilterMetas(metas)
                                }
                            }
                        )

                        if (filtered.isEmpty()) return@async null

                        val rail = Rail(
                            addonName = GUEST_ADDON_NAME,
                            catalogName = spec.title,
                            type = spec.railType,
                            items = filtered,
                            catalogId = spec.catalogId,
                            // Null base URL = a row this app builds itself, so
                            // it has no manifest to key against and can never be
                            // arranged (exactly like the kids rails). See
                            // KBHomeSlots.buildMergedEntries.
                            baseUrl = null,
                            landscapeArt = previousLandscapeArt[
                                railKeyOf(GUEST_ADDON_NAME, spec.catalogId, spec.railType)
                            ] ?: emptyMap(),
                            ranked = spec.ranked
                        )

                        railInfo[railKeyOf(rail)] = RailInfo(
                            addonName = GUEST_ADDON_NAME,
                            catalogId = spec.catalogId,
                            catalogType = spec.railType,
                            catalogRawName = spec.title,
                            baseUrl = "",
                            hideUpcoming = hideUpcoming,
                            landscapeCards = landscapeCards,
                            pinned = true
                        )

                        // One fixed TMDB page - no pagination.
                        exhaustedRails.add(railKeyOf(rail))

                        rail
                    } catch (e: Exception) {
                        Log.e(
                            "HOME_RAILS",
                            "guest rail ${spec.catalogId} load failed: " + e.message,
                            e
                        )
                        null
                    }
                }
            }
                .awaitAll()
                .filterNotNull()
                .forEach { rail -> result += rail }
        }
    }

    /**
     * Rails for the viewer's own catalogs — the rule sets composed in the
     * Catalog Builder.
     *
     * Every row is the app's own /discover query, re-run on each build, so a
     * catalog of "Action + Netflix + 8.0+" is as fresh as the day it was saved
     * and nothing has to be refreshed. They load with the pinned batch, beside
     * the catalog fan-out, because they are the same kind of thing the guest
     * rails are: app-built TMDB rows with no add-on behind them.
     *
     * A catalog the viewer hid is skipped here rather than filtered later, so a
     * hidden row costs no TMDB request at all — the hide switch and this read
     * are the same arrangement store, so the two cannot disagree.
     *
     * One discover page per catalog ([CUSTOM_CATALOG_RAIL_LIMIT] items) and the
     * rail is marked exhausted: a built catalog is a browse shelf, not a
     * paginated feed, and the grid falls back to what the rail already had.
     */
    private suspend fun loadCustomCatalogRails(
        result: MutableList<Rail>,
        hideUpcoming: Boolean,
        landscapeCards: Boolean
    ) {
        val context = getApplication<Application>()
        val hidden =
            com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                .get(context)
                .hiddenSet
        val catalogs =
            com.kennyb1201.kbstream.data.catalogs.CustomCatalogStore
                .list(context)
                .filterNot { catalog ->
                    com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                        .customCatalogKey(catalog.id) in hidden
                }
        if (catalogs.isEmpty()) return

        // Same English-only browse filter the guest rows honour (null when the
        // setting is off). /discover filters it server-side; this pass is what
        // covers a title whose original_language the query could not exclude.
        val language = tmdbRepository.browseLanguage()

        coroutineScope {
            catalogs.map { catalog ->
                async {
                    try {
                        val items = tmdbRepository.discoverKB(
                            mediaType = catalog.mediaType,
                            page = 1,
                            sortBy = catalog.tmdbSortKey(),
                            filters = catalog.effectiveFilters()
                        ).orEmpty()
                            .let { list ->
                                if (language == null) {
                                    list
                                } else {
                                    list.filter { item ->
                                        item.originalLanguage == null ||
                                            item.originalLanguage.equals(
                                                language,
                                                ignoreCase = true
                                            )
                                    }
                                }
                            }
                            .take(CUSTOM_CATALOG_RAIL_LIMIT)

                        if (items.isEmpty()) return@async null

                        val metas = items.map { item ->
                            MetaPreview(
                                id = "tmdb:" + item.id,
                                type = catalog.railType,
                                name = item.name ?: item.title.orEmpty(),
                                poster = item.posterPath
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { TmdbRepository.POSTER_BASE + it },
                                background = item.backdropPath
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { TmdbRepository.BACKDROP_BASE + it },
                                releaseInfo = (item.firstAirDate ?: item.releaseDate)
                                    ?.takeIf { it.length >= 4 }
                                    ?.take(4),
                                tmdbRating = item.voteAverage?.takeIf { it > 0.0 }
                            )
                        }

                        // Exactly the two filters the guest rails run: the
                        // app-wide digital-release filter (when "hide upcoming"
                        // is on) and the kids ceiling (discoverKB already ran its
                        // own pass; this one covers the metas as drawn).
                        val filtered =
                            if (hideUpcoming) {
                                tmdbRepository.kidsFilterMetas(
                                    applyDigitalAvailabilityFilter(filterUpcoming(metas))
                                )
                            } else {
                                tmdbRepository.kidsFilterMetas(metas)
                            }

                        if (filtered.isEmpty()) return@async null

                        val rail = Rail(
                            addonName =
                            com.kennyb1201.kbstream.data.catalogs
                                .CUSTOM_CATALOG_ADDON_NAME,
                            catalogName = catalog.name,
                            type = catalog.railType,
                            items = filtered,
                            catalogId = catalog.id,
                            // Null base URL = a row this app builds itself, and
                            // the custom id is what tells the merge apart from a
                            // HARDCODED one (see KBHomeSlots).
                            baseUrl = null,
                            customCatalogId = catalog.id,
                            landscapeArt = previousLandscapeArt[
                                railKeyOf(
                                    com.kennyb1201.kbstream.data.catalogs
                                        .CUSTOM_CATALOG_ADDON_NAME,
                                    catalog.id,
                                    catalog.railType
                                )
                            ] ?: emptyMap()
                        )

                        railInfo[railKeyOf(rail)] = RailInfo(
                            addonName =
                            com.kennyb1201.kbstream.data.catalogs
                                .CUSTOM_CATALOG_ADDON_NAME,
                            catalogId = catalog.id,
                            catalogType = catalog.railType,
                            catalogRawName = catalog.name,
                            baseUrl = "",
                            hideUpcoming = hideUpcoming,
                            landscapeCards = landscapeCards,
                            // TMDB-art row: read by warmLandscapeArt as
                            // "resolve this rail's landscape art from TMDB",
                            // the same as the guest and kids rows.
                            pinned = true
                        )

                        // One fixed TMDB page - no pagination.
                        exhaustedRails.add(railKeyOf(rail))

                        rail
                    } catch (e: Exception) {
                        Log.e(
                            "HOME_RAILS",
                            "custom catalog ${catalog.id} load failed: " + e.message,
                            e
                        )
                        null
                    }
                }
            }
                .awaitAll()
                .filterNotNull()
                .forEach { rail -> result += rail }
        }
    }

    private suspend fun loadPinnedTopTodayRails(
        result: MutableList<Rail>,
        hideUpcoming: Boolean,
        landscapeCards: Boolean,
        // The rows whose availability verdicts this batch does NOT wait for
        // (0.9.397). Handed back to the batch, which runs them behind the
        // publish and writes the snapshot from their answer
        // ([deferPinnedVerdicts]).
        verdictsBehind: MutableList<PinnedVerdictsBehind>,
        /** The built-in keys the viewer hid (read once per batch, see the caller). */
        hidden: Set<String>,
        /** Diagnostic only: this leg's skipped keys, for the batch's log line. */
        skipped: MutableList<String>
    ) {

        val baseUrl = PinnedRailsSpec.baseUrl

        // A hidden row is skipped before the catalog fetch (spec 2026-11-29), so
        // it costs no request AND registers no [PinnedVerdictsBehind]: nothing is
        // owed for it, which is also what lets the snapshot rewrite (see
        // [deferPinnedVerdicts]) instead of being vetoed by a row nobody sees.
        val visibleCatalogs =
            PinnedRailsSpec.catalogs.filter { (catalogId, _, _) ->
                val key = com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
                    .builtinKeyForCatalogId(catalogId)
                if (key != null && key in hidden) {
                    skipped.add(key)
                    false
                } else {
                    true
                }
            }

        // Pinned rails load in parallel (previously sequential — with the
        // request semaphore tightened this serialized the whole home load),
        // preserving PinnedRailsSpec.catalogs order in the result list.
        coroutineScope {

            visibleCatalogs
                .map {
                    (
                        catalogId,
                        type,
                        catalogName
                    ) ->
                    async {

                        try {

                            val metas =
                                fetchCatalogThrottled(
                                    baseUrl = baseUrl,
                                    type = type,
                                    catalogId = catalogId,
                                    skip = 0,
                                    pinned = true
                                )

                            if (
                                metas.isEmpty()
                            ) {
                                return@async null
                            }

                            // The row publishes the feed AS SENT (spec
                            // 2026-12-08): no upcoming-date pass, no verdicts -
                            // the row is a ranking, and a filter that removes one
                            // of the ten misreports it rather than tightening it.
                            // See [PinnedTopToday] for the field report and the
                            // one cut that remains (a repeated id, which is a
                            // crash guard, not a content decision).
                            //
                            // The verdicts this row used to owe - digital
                            // availability (one TMDB detail fetch per movie) and
                            // the kids ceiling - are not owed any more, so
                            // nothing is registered in `verdictsBehind`. That
                            // also retires the cost the 2026-11-19 paste
                            // attributed to this leg (`pinnedTopToday=17090ms`
                            // against `http.toptoday=104ms`): it was one TMDB
                            // detail call per row item, and the row no longer
                            // asks for one.
                            val published = PinnedTopToday.publish(metas)

                            // A repeated id is the one remaining way this row
                            // can publish fewer than ten, so it is said out
                            // loud: the feed sent it, dedupe took it.
                            if (published.repeated.isNotEmpty()) {
                                Log.w(
                                    "HOME_RAILS",
                                    "pinnedTopToday rail=$catalogId repeated ids " +
                                        "dropped: " + published.repeated.joinToString(",")
                                )
                            }

                            if (
                                published.items.isEmpty()
                            ) {
                                return@async null
                            }

                            // No verdict pass and no catalog-hide pass: both are
                            // content filters, and this row is exempt.
                            val visible = published.items
                            // Feed count against published count, per row: the
                            // next short rail is then either "the feed sent
                            // fewer" or "dedupe took one" from one paste.
                            Log.i(
                                "HOME_RAILS",
                                "pinnedTopToday rail=$catalogId feed=" +
                                    "${metas.size} published=${visible.size}"
                            )

                            val rail =
                                Rail(
                                    addonName = PinnedRailsSpec.ADDON_NAME,
                                    catalogName = formatCatalogName(catalogName),
                                    type = type,
                                    items = visible,
                                    catalogId = catalogId,
                                    baseUrl = baseUrl,
                                    landscapeArt = previousLandscapeArt[
                                        railKeyOf(PinnedRailsSpec.ADDON_NAME, catalogId, type)
                                    ] ?: emptyMap(),
                                    // The row is a ranking - "Top Movies
                                    // Today" - and the add-on states it in
                                    // the order it sends.
                                    ranked = true
                                )

                            railInfo[railKeyOf(rail)] =
                                RailInfo(
                                    addonName = PinnedRailsSpec.ADDON_NAME,
                                    catalogId = catalogId,
                                    catalogType = type,
                                    catalogRawName = catalogName,
                                    baseUrl = baseUrl,
                                    hideUpcoming = hideUpcoming,
                                    landscapeCards = landscapeCards,
                                    pinned = true
                                )

                            railSourceOffset[railKeyOf(rail)] = metas.size

                            // The ranking is the ten the feed sent, so there is no
                            // page two: without this, scrolling past the row would
                            // load #11+ (through the very filters this row no
                            // longer runs), which is neither "the original ten"
                            // nor the ranking's order.
                            exhaustedRails.add(railKeyOf(rail))

                            rail
                        } catch (e: Exception) {

                            Log.e(
                                "HOME_RAILS",
                                "pinned Top Today load failed " +
                                    "catalog=$catalogId: " +
                                    e.message,
                                e
                            )

                            null
                        }
                    }
                }
                .awaitAll()
                .filterNotNull()
                .forEach { rail ->
                    result += rail
                }
        }
    }

    /**
     * The rows on the viewer's pinned Library rails, as the Home screens last
     * reported them (see [setLibraryRailItems]).
     *
     * The rails themselves are loaded by the SCREENS (`rememberLibraryHomeRails`
     * in LibraryHomeRailLoader, deliberately the one loader both Home surfaces
     * use), so this ViewModel holds no reference to them: nothing in
     * [refreshWatchedStatus] ever walked their items, which is why a watched
     * title that existed only on a pinned Trakt / MDBList list wore no eye or
     * checkmark while every catalog card did - the same hole Top Picks had.
     *
     * Stored rather than passed per refresh for the same reason the picks are: a
     * later refresh (the periodic tick, a profile switch, a mark/unmark) must
     * keep the markers without depending on the UI to re-report on every
     * trigger. Empty is the ordinary state - most profiles pin no list - and it
     * clears the store, so a profile without pins cannot keep the previous
     * profile's rows in the marker pass.
     */
    private val _libraryRailItems =
        MutableStateFlow<List<MetaPreview>>(emptyList())

    /**
     * Reports the rows the pinned Library rails are drawing.
     *
     * Called from both Home screens' `LaunchedEffect` over the loader's state,
     * so it fires when the load lands and whenever the pinned set changes -
     * pinning a list in Library and backing out to Home badges it without a
     * restart.
     *
     * The comparison is by CONTENT (`type`, `id` pairs, see
     * [libraryRailItemKeys]), never by list identity: a recompose re-delivers
     * the same rows in fresh list instances, and treating that as a change
     * would start a marker refresh per frame. The refresh is version-guarded
     * anyway ([watchedRefreshVersion] + [watchedRefreshMutex]), so a report that
     * lands beside a catalog refresh is safe.
     */
    fun setLibraryRailItems(items: List<MetaPreview>) {

        if (
            libraryRailItemKeys(items) ==
            libraryRailItemKeys(_libraryRailItems.value)
        ) {
            return
        }

        _libraryRailItems.value = items

        refreshWatchedStatus(_rails.value)
    }

    private fun refreshWatchedStatus(
        rails: List<Rail>
    ) {

        viewModelScope.launch {

            val requestVersion =
                watchedRefreshMutex.withLock {

                    watchedRefreshVersion += 1

                    watchedRefreshVersion
                }

            try {

                // ONE item set, from all three sources that draw a Home card.
                // It feeds the preload AND the ownership filter below: the two
                // must cover the same titles, or a title that exists only on a
                // pinned Library list could carry a sibling profile's eye with
                // no id in the ownership set to strip it.
                //
                // Top Picks is here because the row is not a [Rail], so nothing
                // in the rails below ever saw its picks - which is exactly why
                // its cards wore no watched markers while every catalog card
                // did. The pinned Library rails are here for the same reason:
                // the screens load them (see [setLibraryRailItems]) and this
                // ViewModel never held them, so a title that existed only on a
                // pinned Trakt / MDBList list was never preloaded either.
                // This pass walks every item on every rail (1,000+ on a full
                // Home) and used to allocate the deduped list plus the preload
                // pairs on Main, in the same window as the load frames. The
                // inputs are already-published state; only the derivation
                // moves off Main.
                val markerMetas = withContext(Dispatchers.Default) {
                    watchedMarkerMetas(
                        railItems =
                            rails.flatMap { rail ->
                                rail.items
                            },
                        topPickItems =
                            _topPicks.value.mapNotNull { pick ->
                                val mediaType = normalizeMediaType(pick.type)
                                if (pick.tmdbId <= 0 || mediaType == null) {
                                    null
                                } else {
                                    // The same "tmdb:<n>" form the
                                    // TMDB-built rails use, so a pick and a
                                    // catalog card of the same title are one
                                    // row here.
                                    MetaPreview(
                                        id = "tmdb:${pick.tmdbId}",
                                        type = mediaType,
                                        name = pick.name
                                    )
                                }
                            },
                        libraryItems = _libraryRailItems.value
                    )
                }

                val preloadItems = watchedMarkerPreload(markerMetas)

                if (
                    preloadItems.isEmpty()
                ) {

                    val isCurrent =
                        watchedRefreshMutex
                            .withLock {

                                requestVersion ==
                                    watchedRefreshVersion
                            }

                    if (isCurrent) {

                        _watchedKeys.value =
                            emptySet()
                    }

                    return@launch
                }

                // F4 (spec 2026-12-16): paint from disk (including stale
                // positives) before the slow tracker legs run.
                val (seededWatched, seededPartial) =
                    watchedStatusRepository.seedWatchedKeysFromCache(preloadItems)
                val seedCurrent =
                    watchedRefreshMutex
                        .withLock {
                            requestVersion ==
                                watchedRefreshVersion
                        }
                if (seedCurrent) {
                    _watchedKeys.value = seededWatched
                    _partialWatchedKeys.value = seededPartial - seededWatched
                }

                // F2 (spec 2026-12-01, the movies-pair gate): ONE preload for
                // both badge halves. The two sequential calls each ran a full
                // preload - two remote-set decisions, two activities polls, and
                // on a throwing failure two movies pairs for one Home pass.
                val (resolvedWatchedKeys, resolvedPartialWatchedKeys) =
                    watchedStatusRepository
                        .preloadAndGetWatchedAndPartialKeys(
                            preloadItems
                        )

                val isCurrent =
                    watchedRefreshMutex
                        .withLock {

                            requestVersion ==
                                watchedRefreshVersion
                        }

                if (
                    !isCurrent
                ) {
                    return@launch
                }

                // The completed checkmark wins over the eye badge when a
                // show resolves to both. NO ownership filter (spec
                // 2026-12-01): the watched cache is profile-scoped and every
                // tracker leg behind it resolves per ACTIVE profile, so these
                // keys can only come from the account signed in here. The
                // filter used to strip a sibling-owned title's badge, which
                // hid this profile's OWN state - the Paw Patrol eye report was
                // a stale premise, not a leak.
                _watchedKeys.value = resolvedWatchedKeys

                _partialWatchedKeys.value =
                    resolvedPartialWatchedKeys - resolvedWatchedKeys

                Log.d(
                    "HOME_WATCHED",
                    "marker refresh complete: " +
                        "input=${preloadItems.size}, " +
                        "watched=${resolvedWatchedKeys.size}, " +
                        "rails=${rails.size}, " +
                        "library=${_libraryRailItems.value.size}"
                )

            } catch (
                e: kotlinx.coroutines.CancellationException
            ) {

                throw e

            } catch (e: Exception) {

                Log.e(
                    "HOME_WATCHED",
                    "marker refresh failed: ${e.message}",
                    e
                )
            }
        }
    }


    override fun onCleared() {

        periodicRefreshJob?.cancel()

        super.onCleared()
    }

    private suspend fun probeInstalledAddonsForMeta(
    id: String,
    type: String
): Meta? {
    // Same ordering as DetailViewModel: idPrefix-declaring addons that match
    // the id first, then legacy accept-all addons, then the rest.
    val candidates =
        addonManager.orderMetaAddonsForId(
            addons = addonManager.installedAddons.value,
            rawId = id,
            type = type
        )

    for (addon in candidates) {
        val baseUrl =
            addon.manifestUrl
                .removeSuffix("manifest.json")
                .removeSuffix("/")

        val meta = safeSuspend {
            repository.getMeta(
                baseUrl = baseUrl,
                type = type,
                id = id
            )
        }

        if (meta != null) return meta
    }
    return null
    }

    // NOTE: this init block MUST sit below every property declaration in
    // this class. Kotlin initializes properties top-down, and with
    // Dispatchers.Main.immediate a collector/launch started in init can
    // run DURING the constructor - touching any property declared below
    // init would NPE (same initialization-order crash as SearchViewModel,
    // Sentry ANDROID-9). loadRails()/observeUpNext() read late-declared
    // state, so the block was relocated above companion object.
    init {

        Log.e(
            "HOME_VM",
            "HomeViewModel init"
        )

        observeAddonChanges()

        observeCustomCatalogChanges()

        loadRails()

        observeUpNext()

        observeUpcomingSchedule()

        // The personalized row, built beside the rails rather than inside
        // them: Home's first paint, hero and every other rail never wait for
        // it (see refreshTopPicks).
        refreshTopPicks()

        // A finished title leaves the rail only when the tracker feeds are
        // read again after the completion has been pushed (see
        // ContinueWatchingRefreshBus). Home's ON_RESUME refresh can beat that
        // push, so the player asks for one more merge once the push has
        // actually landed - otherwise the card lingers until the next resume.
        viewModelScope.launch {
            ContinueWatchingRefreshBus.requests.collect {

                // The completion invalidated Simkl's feed, but Home's own
                // resume refresh may already have re-cached it (see
                // SimklCacheKeys.mayPublishContinueWatchingFetch): drop the
                // feed here as well, so this merge cannot read the
                // pre-completion list from its TTL cache and leave the
                // finished show on the rail for the rest of the window.
                runCatchingCancellable {
                    simklRepository.clearContinueWatchingCache()
                }

                // The completion is already in the local history database when
                // this fires, so the card for what was just finished comes off
                // the rail HERE - before the re-merge below, and whatever the
                // tracker feeds (or a failed fetch) still say about it.
                _upNext.value =
                    dropJustCompletedTrackerCards(
                        _upNext.value
                    )

                refreshUpNext()

                // A lagging Simkl feed: the re-merge above may have read the
                // pre-completion list (the push had resolved on OUR side, but
                // Simkl's feed had not caught up yet) and re-cached it. Drop
                // the feed and re-merge a few more times over the next couple
                // of minutes so the finished title leaves without the viewer
                // bouncing out of Home and back. A second completion restarts
                // the window rather than stacking one.
                completionRefreshRetryJob?.cancel()
                completionRefreshRetryJob =
                    launch {
                        // The schedule holds ABSOLUTE offsets from this moment,
                        // so the waits are the gaps between them - delaying by
                        // each entry directly would make every retry wait for
                        // the sum of all the entries before it.
                        var retriedAtMs = 0L
                        for (retryAtMs in COMPLETION_REFRESH_RETRY_MS) {
                            delay(retryAtMs - retriedAtMs)
                            retriedAtMs = retryAtMs
                            // F3 (spec 2026-12-01, the daily budget): a retry past
                            // the read budget does not fire - the re-merge is a CW
                            // read, and spending a refused quota to look for a
                            // feed that cannot answer only burns the reset. It
                            // also takes no retry slot: the schedule is absolute,
                            // so the next offset still tries.
                            if (
                                !com.kennyb1201.kbstream.data.simkl.SimklDailyBudget.allows(
                                    com.kennyb1201.kbstream.data.simkl.SimklBudgetLeg.CW_CORE
                                )
                            ) {
                                continue
                            }
                            runCatchingCancellable {
                                simklRepository.clearContinueWatchingCache()
                            }
                            refreshUpNext()
                        }
                    }
            }
        }

        observeProfileSwitches()

        // Instant Continue Watching: seed the rail from the warm watch
        // history right away so the UI has cards the moment Home renders;
        // the full enriched pipeline in observeUpNext replaces this
        // snapshot when it finishes (TMDB enrichments + Simkl merge).
        viewModelScope.launch {
            publishInstantUpNextSnapshot()
        }

        startPeriodicSimklRefresh()

        viewModelScope.launch {
            launchWatchStateUpdates(
                profileChanges =
                    com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile,
                onBatch = { updates ->
                    val applied = applyWatchStateBatch(
                        watched = _watchedKeys.value,
                        partial = _partialWatchedKeys.value,
                        updates = updates
                    ) ?: return@launchWatchStateUpdates

                    val current = applied.first
                    val partial = applied.second

                    // Applied as it arrived: no ownership filter (spec
                    // 2026-12-01) - the write and the badge both belong to the
                    // ACTIVE profile's own state.
                    _watchedKeys.value = current

                    // The badge state as the write resolved it - not "anything
                    // that is not watched is bare". A manual whole-title mark
                    // resolves to the checkmark (no eye); unmarking PART of a
                    // series resolves to the eye, and this batch paints it
                    // within the coalescing window instead of leaving the tile
                    // bare until the next marker preload.
                    _partialWatchedKeys.value = partial

                    // Dynamic addon catalogs (BingeCat "Because you watched …",
                    // collections that grow as you watch) are computed from the
                    // watch history server-side. Rail items were fetched once
                    // and otherwise stay frozen until a profile switch — so
                    // schedule ONE debounced catalog refetch per burst of watch
                    // writes (marking a whole season emits hundreds of events).
                    scheduleDynamicCatalogRefresh()
                }
            )
        }
    }

    /**
     * Debounced rebuild of the addon catalog rails after watch-state
     * changes. The delay lets a burst of bus events (bulk season mark,
     * binge playback writing progress) settle so the rebuild runs once,
     * not per event. clearCatalogCache=true forces actual network fetches:
     * a warm cache would just re-serve the pre-watch list and the whole
     * exercise would be pointless.
     */
    private var dynamicCatalogRefreshJob: kotlinx.coroutines.Job? = null

    private fun scheduleDynamicCatalogRefresh() {
        dynamicCatalogRefreshJob?.cancel()
        dynamicCatalogRefreshJob = viewModelScope.launch {
            delay(DYNAMIC_CATALOG_REFRESH_DELAY_MS)

            // Every bus event is an explicit watched-state change (mark /
            // unmark / partial), and those change what Continue Watching
            // should hold: a show whose season was just unmarked has
            // something to resume again, while one just marked watched does
            // not. Bump the trigger so the up-next rail re-merges against a
            // FRESH Simkl feed instead of the list built before the change
            // (the debounce keeps a burst of writes to one recompute).
            // Hold this rebuild out of a playing video's way (see
            // EpgWriteGate). The event behind it is a watch write, and a
            // session files one as it starts - the first seconds of playback -
            // so the three-second debounce in front of this lands exactly in
            // the window a viewer reports as "started playing, then buffered
            // for a second or two". What runs then is a FULL rails rebuild:
            // clearCatalogCache forces real network fetches, up to
            // MAX_CONCURRENT_CATALOG_REQUESTS of them at once, plus the TMDB
            // enrichment each rail resolves through - all of it on the link
            // the video's own loader is filling from. The gate is what already
            // keeps guide writes out of a starting player for the same reason
            // (it is named in EpgWriteGate's own file after a 6.9s rebuffer
            // stall from exactly this overlap); the rebuild now waits with
            // them. A HOLD, not a skip: the marks that triggered it still have
            // to show, and Home's ON_RESUME path is where the viewer sees it.
            EpgWriteGate.holdWhilePlaying()

            _refreshTrigger.value += 1

            runCatchingCancellable {
                loadRailsInternal(
                    forceRefresh = true,
                    clearCatalogCache = true,
                    coalesce = true
                )
            }
        }
    }

    companion object {

        /**
         * How far ahead the second source may still correct TMDB (F4,
         * 2026-12-03): the wrong-future slip it fixes is about a week old (the
         * reported premiere was listed seven days late), so a rail date beyond
         * a fortnight is not a candidate for "this already aired".
         */
        private const val SECOND_SOURCE_WINDOW_DAYS = 14L

        /**
         * Ceiling on the per-build artwork memo (see landscapeLookupMemo),
         * sized for the rail items one build resolves. Paging far past it drops
         * the memo and pays for a repeated lookup, which is what every lookup
         * cost before the memo existed.
         */
        private const val LANDSCAPE_MEMO_MAX_KEYS = 2_000

        /**
         * How often the Continue Watching suppression snapshot is revalidated
         * from cached tracker reads (spec 2026-11-29, G5).
         *
         * The snapshot is a union that never forgets, and the up-next cycle never
         * re-enriches a show the suppression is holding down - so without a pass
         * of its own, an episode unmarked on another device leaves its local
         * resume card hidden until process death or a profile switch. Fifteen
         * minutes is the bound the spec suggests: long enough that a rail being
         * refreshed in a loop cannot re-read anything it just read, short enough
         * that a viewer who unmarks an episode sees the card again in one sitting.
         * An explicit refresh of Home bypasses the wait (see refreshUpNext), and a
         * pass that got no answer from any tracker does not consume it.
         */
        private const val SUPPRESSION_REVALIDATION_INTERVAL_MS = 15 * 60 * 1000L

        /**
         * The persisted empty-art answers' prefs file and row (spec 2026-11-15,
         * F5). Profile-scoped, like every other small home pref, so one
         * profile's learned empties cannot answer for another's rails.
         */
        private const val PREFS_LANDSCAPE_EMPTY = "landscape_art_empty"
        private const val PREFS_LANDSCAPE_EMPTY_ROWS = "empty_rows"

        // Dwell before hero network resolution kicks in (see resolveHeroMeta).
        // 150ms: still rides out fast D-pad scrolls (one focus event per
        // card), but 100ms less dead time per resolve than the old 250ms —
        // artwork+detail are cached/aggressive enough to absorb the extra
        // in-flight requests.
        //
        // NOT DELAYED HERE ANY MORE (2026-12-10, F1). Both hosts already wait
        // this window before calling [resolveHeroMeta], so the ViewModel's own
        // copy of it made every hero switch pay the settle twice.

        /**
         * How long the art readiness wait may hold the publish (2026-12-10, F1).
         *
         * [awaitHeroArtReady] decodes the backdrop before publishing its URL so
         * the hero can drawn it instead of holding the old art through an unseen
         * decode. A warm hit answers in about a frame. A cold title's decode is the
         * box's own number, and the only case this bounds is a fetch that will not
         * finish at all: past this window the URL publishes anyway and the draw
         * takes over, which is what the hero did before this change. Sized at two
         * measured warm decodes (~500 ms each) so a slow-but-working box still
         * gets the readiness path, while a dead host cannot pin the previous
         * title's art to the screen.
         */
        private const val HERO_ART_READY_TIMEOUT_MS = 1_200L

        /**
         * Cards after the focused one that the EPISODE-ROW warm covers (F3).
         *
         * Card-size art only: ~0.1MB per card, so three is cheap. The hero-size
         * warm is not on this number and never was - it warms one card, the one
         * focus settled on ([warmHeroLookahead]), because a 1280x720 entry is
         * 3.5MB and thirty-five of these.
         */
        private const val HERO_LOOKAHEAD_CARDS = 3

        /**
         * Cards after the focused one whose art URL the focus event resolves
         * ahead (spec 2026-11-21 F3).
         *
         * One of them - the immediate next - is also decoded at hero size. The
         * rest are URL resolution only: cache-first JSON, no bitmap memory, so
         * the walk arrives on a title whose URL is known without refilling the
         * 48MB image cache with art it may never draw.
         */
        private const val HERO_WALK_URL_AHEAD = 3

        /**
         * The head of each freshly painted rail whose hero URL is resolved at
         * paint time (F3). Bounded: the cards a viewer can focus without
         * stepping deeper into the row, not the whole rail.
         */
        private const val HERO_URL_RAIL_WINDOW = 4
        private const val HERO_URL_WARM_LIMIT = 24

        /**
         * How long the hero-size warm waits after a focus step before it decodes
         * anything (spec 2026-11-19 churn F2, re-aimed 0.9.400, 2026-11-27).
         *
         * Two jobs in one number. It gives the step's own work - the rail's
         * tiles, then the meta resolve - the box first, which is why it is not
         * fired inline. And because every further step CANCELS this timer, it is
         * also the walk's settle window: only the card the viewer stopped on is
         * still owed a warm 80ms later.
         *
         * The upper bound is the arithmetic the hit rate is made of, and it is
         * tight: the warm's decode alone measured `warmP50=499ms` on the 6390
         * walk, against a window that used to be a fixed 600 ms art dwell. At
         * 250ms that left ~350ms for a 499ms decode - every settle warm landed
         * after its draw, which is the 6395 walk's `hits=1 misses=6 rate=14%`.
         * The publish is a readiness wait today rather than a dwell, so a warm
         * that lands after the decode has started joins that decode instead of
         * losing to it. So the delay can be at most
         * ~100ms; 80 leaves a frame or two of margin and is still several times
         * the measured step cadence (169 arrivals over 216 frames), so a walk
         * that is still moving cancels the timer before it ever decodes.
         */
        private const val HERO_WARM_AFTER_ART_MS = 80L

        /**
         * The head card of the row above and of the row below: the card a
         * vertical move lands on (F3). One each, as the rail-tile warm does.
         *
         * Used by the episode-row warm only since 2026-11-19 - the hero-size
         * bitmap warm left the neighbouring rails to [warmRailTiles], which warms
         * the same head cards at the size those cards draw.
         */
        private const val HERO_LOOKAHEAD_RAIL_HEAD = 1

        /**
         * At most this many cards warmed per focus event, for either warm (F3).
         *
         * The episode-row warm fills it - three forward, one back and one head
         * card of the neighbouring row - because its art is card-size. The
         * hero-size warm is one card and does not go through this cap.
         */
        private const val HERO_LOOKAHEAD_MAX_CARDS = 6

        /** Rail tiles warmed each way along the focused card's own rail (F3). */
        private const val RAIL_TILE_LOOKAHEAD_FORWARD = 4
        private const val RAIL_TILE_LOOKAHEAD_BACK = 2

        /** Cards warmed at the head of the rails above and below (F3). */
        private const val RAIL_TILE_LOOKAHEAD_RAIL_HEAD = 2

        /**
         * The size the hero actually draws at - the same `Size(1280, 720)`
         * [HeroBackdropArt] asks for. The lookahead must write the SAME cache
         * entry, or the hero re-decodes anyway.
         */
        private const val HERO_LOOKAHEAD_BITMAP_WIDTH = 1280
        private const val HERO_LOOKAHEAD_BITMAP_HEIGHT = 720

        /** The two rows the episode warm covers, as the index names them. */
        private const val EPISODE_ROW_UP_NEXT = 0
        private const val EPISODE_ROW_UPCOMING = 1

        /**
         * The art size the Continue Watching and Upcoming cards draw, in dp.
         *
         * Both rows lay a card in a 224 dp slot with HomeScreen's 12 dp end gap,
         * so their art is 212 dp wide - and the Upcoming row insets the slot
         * itself as well as the card, which is the second 12 dp: its art is
         * 200 dp. 146 dp is the card height in both rows.
         *
         * These are the numbers Coil keys its memory cache by, so they are the
         * numbers the warm must ask for ([ArtWarm]): a 1280x720 entry answered
         * no card in either row (diagnosis 2026-11-18, §6). The paste's
         * `asked at:` line reports what the cards really ask for - if it ever
         * disagrees with these, this is the constant that is wrong.
         */
        private const val CONTINUE_WATCHING_ART_WIDTH_DP = 212f
        private const val UPCOMING_ART_WIDTH_DP = 200f
        private const val EPISODE_ROW_ART_HEIGHT_DP = 146f

        /**
         * The size the BILLBOARD draws at (spec 2026-11-18, Billboard Warm F1).
         *
         * [MobileHero](com.kennyb1201.kbstream.ui.mobile.MobileHero) asks for
         * `Size(1280, 800)` - 16:10, the phone hero's frame - while the Modern
         * hero and Detail ask for 1280x720. A warm writes the cache entry of the
         * size it asked for and no other, so the billboard needs its own pair.
         * The draw site is the source of truth for these two numbers; if that
         * frame ratio changes, this must change with it.
         */
        /**
         * Gap between billboard page resolves, so page 1 starts alone and the
         * remaining pages spread out instead of competing with first paint.
         */
        private const val BILLBOARD_RESOLVE_STAGGER_MS = 120L

        /** Pages resolved at the fast cadence: the one on screen plus its next two. */
        private const val BILLBOARD_RESOLVE_EAGER_PAGES = 3

        /**
         * Gap between the remaining page resolves.
         *
         * The 120 ms cadence is for the pages a viewer can reach in the first
         * few swipes; the rest are not competing with Home's first paint, so
         * they can arrive at a browsing pace (the whole 20-page pool still
         * settles, in order, within a handful of seconds).
         */
        private const val BILLBOARD_RESOLVE_TAIL_MS = 500L

        /** Rails whose cards are warmed at publish time; the rest wait for focus. */
        private const val HERO_ART_PREFETCH_RAILS = 3

        /**
         * How often a cold load's streaming rail publishes may replace the rail
         * list (perf spec 2026-11-22, item 3).
         *
         * A cold load resolves 60-90 catalog rows. Publishing each one replaced
         * the whole list, and every derivation on the screen re-ran with it
         * (hidden titles, hide-watched, the remembered rail list): that is the
         * during-load frame cost, while a steady walk measured p50 16 ms. The
         * first rail still publishes at once (see [RailStreamGate]); this is the
         * floor for the rest, short enough that rows still appear to stream and
         * long enough to turn a per-row repaint into a per-frame one.
         */
        private const val RAIL_STREAM_PUBLISH_MS = 90L

        private const val BILLBOARD_LOOKAHEAD_BITMAP_WIDTH = 1280
        private const val BILLBOARD_LOOKAHEAD_BITMAP_HEIGHT = 800

        private const val TMDB_MAX_CONCURRENT_LOOKUPS =
            5

        /**
         * How many distinct completed shows one drop may resolve for the TMDB
         * badge on its mark (see resolveCompletedRowTmdbIds).
         *
         * A cap, not an optimisation: the resolver caches both answers and
         * definitive misses, so a second merge pays nothing - but the FIRST one
         * on a library with hundreds of finished shows would otherwise run
         * hundreds of /find calls inline, before the rail can publish. Rows past
         * the cap keep today's keys exactly.
         */
        private const val COMPLETED_ROW_RESOLUTION_CAP = 40

        /** Lookups in flight at once, so the capped pass is a second or two. */
        private const val COMPLETED_ROW_RESOLUTION_PARALLELISM = 4

        /**
         * Concurrent catalog requests a rail build keeps in flight.
         *
         * Sized to the add-on client's own per-host budget
         * (com.kennyb1201.kbstream.data.addon.ADDON_MAX_REQUESTS_PER_HOST), not
         * below it. While this sat at 6 the transport could run twice as many
         * catalog fetches as the app would ever hand it, so the build - not the
         * network - was the queue: on a field report addon.catalog averaged
         * 603ms over 117 calls, and 23 catalogs per Home six at a time is four
         * waves where two will do. It covers pagination too.
         *
         * This is the TOTAL in flight. Two of these permits belong to the pinned
         * batch and are not the fan-out's to spend (see
         * [PINNED_CATALOG_RESERVED_REQUESTS]).
         */
        internal const val MAX_CONCURRENT_CATALOG_REQUESTS =
            12

        /**
         * Permits held back from the fan-out for the pinned "Top ... Today" batch.
         *
         * Two, because that batch is exactly two catalogs (movies and series) and
         * it is the first row on screen. Reserving them costs the fan-out nothing
         * it was not already losing: the fan-out's own ceiling is
         * [MAX_CONCURRENT_CATALOG_REQUESTS] minus these, so the device's total
         * add-on concurrency is unchanged - it is only no longer possible for a
         * wave of background catalogs to stand in front of the row the viewer is
         * looking at (`pinnedTopToday=4030ms` against 122ms of actual fetch on the
         * 10:35 paste).
         */
        internal const val PINNED_CATALOG_RESERVED_REQUESTS =
            2

        // How many items an app-built TMDB rail (the kids and guest picks)
        // aims to KEEP once its filters have run, and how many TMDB pages it
        // may read to get there.
        //
        // One page was the old rule, and one page is twenty raw rows - which
        // the digital-availability and kids-ceiling passes routinely cut to a
        // handful ("New Kids Shows" came back empty, "Trending Kids Shows"
        // two rows long). Reading more pages makes those filters thin a long
        // list instead of a short one.
        //
        // Addon catalogs are deliberately NOT capped here: they page by the
        // addon's own batch size via railSourceOffset, so a small-page addon
        // still reaches its whole catalog.
        private const val PINNED_RAIL_TARGET_ITEMS =
            120

        /**
         * Ceiling on the pages one app-built rail reads. Eight pages is a
         * hundred and sixty raw rows - enough that even a filter dropping four
         * in five still leaves the row full at the target above - while keeping
         * one screen's fan-out to a bounded few requests per rail.
         *
         * The pages are read one after another (each can end the read early), so
         * this is also a ceiling on the rail's first paint: a rail that keeps
         * hitting the cap is one whose filters are thin, and it costs its own
         * round trips rather than the screen's.
         */
        private const val PINNED_RAIL_MAX_PAGE =
            8

        /**
         * The kids rails' own raw-row budget: 8 pages = 160 raw rows.
         *
         * The six kids queries add `with_original_language=en`, a smaller pool
         * than the unfiltered one, so this path names its own budget instead of
         * inheriting the shared default silently. It was raised to twelve for
         * that reason; spec F2 (2026-11-30) brings it back to the shared eight,
         * because six rails x twelve pages was up to 72 discover calls for ONE
         * cold kids build - the single deepest TMDB path in the app, and the
         * only one this cut touches. Eight pages is still 160 raw rows against a
         * 120-item target, and a rail that fills early stops at the same page it
         * always did; only the thinnest pools lose the last four pages, and only
         * on a cold build.
         */
        private const val KIDS_RAIL_MAX_PAGE =
            8

        // Hard ceiling on how many items one rail / grid accumulates. Real
        // addons page far below this; it exists only so a misbehaving addon
        // that never reports the end cannot exhaust memory. The identical-
        // page check in loadMoreForRail still ends a skip-ignoring addon at
        // its second page, long before this.
        private const val MAX_RAIL_ITEMS =
            4000

        // Paging 3's bookkeeping for the catalog grid. Batch addons serve
        // their own page size anyway (the source forwards the raw count, not
        // this), so this only has to be a sane non-zero page for Paging's
        // initial-load arithmetic.
        private const val CATALOG_GRID_PAGE_SIZE =
            100

        // How far from the end the grid asks for its next page. The rails
        // size their runway in items from the viewport, capped at
        // PREFETCH_MAX_ITEMS because a wall-to-wall grid lays out far more
        // cells per screen than a rail lays out cards.
        private const val CATALOG_GRID_PREFETCH_DISTANCE =
            16

        private const val UP_NEXT_DEBOUNCE_MS =
            100L

        /** The longest a CW merge waits for fullscreen playback before running anyway. */
        private const val CW_PLAYER_HOLD_MAX_MS =
            60_000L

        /**
         * How long the Upcoming rail waits for [upNext] to settle before it
         * rebuilds.
         *
         * A profile switch republishes upNext several times in quick
         * succession - emptied, then the new profile's instant snapshot, then
         * the enriched pass - and every emission otherwise re-runs the whole
         * build, including its per-show next-air-date lookups. Debouncing the
         * burst turns that into one build; the steady-state publish is delayed
         * by the same fraction of a second, invisible on a rail.
         */
        private const val UPCOMING_REBUILD_DEBOUNCE_MS =
            300L

        /** How many completed titles the Top Picks row is built from. */
        private const val TOP_PICKS_SEEDS = 5

        /**
         * The types a seed list has to cover when the history carries them, in
         * the blend's own spelling (see pickTopPicksSeeds).
         */
        private val SEED_MEDIA_TYPES = listOf("movie", "series")

        /**
         * How far down the completion list the seed pass may look.
         *
         * Much deeper than the seed count, for two reasons: an unresolvable or
         * disliked completion is skipped rather than emptying a seed slot, and
         * the type-coverage pass has to see past a binge run of one show to find
         * the film the viewer finished last week.
         */
        private const val TOP_PICKS_SEED_SCAN = 40

        /**
         * How many candidates the IMDB-id resolution is worth.
         *
         * The resolution is one TMDB `/external_ids` request per title (cached
         * after the first). The scan window is 40 rows, so resolving all of them
         * would put up to forty sequential requests in the row's build for
         * candidates that only exist to be the newest film or the newest show -
         * a tmdb id and a title match the same signals for those.
         */
        private const val TOP_PICKS_TASTE_SCAN = 12

        /**
         * Picks per seed, and cards in the row (see mergeTopPicksSeeds).
         *
         * Five seeds at eight each, capped at forty: the row is a LazyRow a
         * viewer scrolls, and the old 3x6/18 filled barely a screen and a half
         * (field 2026-10-28). Dedupe across seeds means the row rarely reaches
         * the cap, which is the point of setting it generously.
         */
        private const val TOP_PICKS_PER_SEED = 8
        private const val TOP_PICKS_ROW_CAP = 40

        private const val MAX_FORWARD_SEASON_LOOKAHEAD =
            50

        private const val MAX_CONCURRENT_SIMKL_UP_NEXT_LOOKUPS =
            3

        private const val MAX_CONCURRENT_UP_NEXT_LOOKUPS =
            6

        /**
         * How many `cw.skip` lines one gate may write (F5 remainder,
         * 2026-12-13). The ring that carries them is shared with `cwload`, and a
         * kids profile filtering an account-wide feed could otherwise fill it
         * with drops and lose the load timeline beside them.
         */
        private const val MAX_CW_SKIP_LINES = 6

        /**
         * How long one resume row's enrichment may hold its card (spec 2026-11-24,
         * F3).
         *
         * The rail publishes when every row has answered, so this is also the
         * longest the enriched cards can be later than the seed. Eight seconds is
         * three times the worst CW-relevant lookup the field paste recorded
         * (`home.artLookup max=2906ms`), so `home.cwRowTimeout` firing means a
         * request that is stuck rather than one that is merely slow.
         *
         * Cancelling it is deliberate, and it is what the repository already does
         * for a cancelled caller: the in-flight entry is removed and anyone
         * SHARING that fetch (`onSource = "shared"`) is unblocked with a miss
         * rather than left awaiting a request that is not coming. A miss is not
         * cached, so every surface retries on its own next pass.
         */
        /**
         * How long one Continue Watching row may stand in its detail lookup
         * (spec 2026-11-27, CW load F5h).
         *
         * Half the row's own timeout, so the lookup cannot spend the row's whole
         * life: a cold or loaded TMDB path (6419 TV: `slowStep=detail:5670ms`,
         * six of nine rows timed out) answers a row with the seed card instead
         * of timing it out. The row is not dropped (a spent budget is
         * Transient, never a 404), the same fetch is shared with any caller
         * already waiting on it (see [TmdbRepository.lookupDetailByExternalId]),
         * and the next pass asks again - the summary's
         * `slowDetail=lookup:4000ms` says this budget fired.
         */
        private const val CW_DETAIL_LOOKUP_BUDGET_MS =
            4_000L

        private const val UP_NEXT_ROW_ENRICH_TIMEOUT_MS =
            8_000L

        /**
         * How long the upNext PASS may keep enriching after the F3 row timeout
         * has had its say (spec 2026-11-26, CW load F5/F5c).
         *
         * The F3 per-row timeout bounds a row, not the pass: the rows run six
         * at a time, so ~108 resume rows are ~18 waves, and on a cold TMDB
         * cache sharing the repository with Home's own art lookups every wave
         * can spend its whole 8s. That multiplication is the 6390 paste's
         * `publish +153856ms` - the pass deadline is what stops it.
         *
         * It is a MARGIN, not a total: the deadline is
         * `enrichment start + UP_NEXT_ROW_ENRICH_TIMEOUT_MS + this`, so a row's
         * own timeout always fires first and its seed card lands. F5 measured
         * it from `beginCwBuild` at the same 8s as the row timeout, which put
         * the pass's deadline ~1.3s BEFORE the rows' own timeouts (the history
         * read and the seed) - the 6400 paste's all-timeout, nothing-landed
         * pass. Two seconds keeps the deadline a real bound (it also covers a
         * row whose fallback is slow) without ever pre-empting a row.
         */
        private const val UP_NEXT_PASS_DEADLINE_MARGIN_MS =
            2_000L

        /**
         * How long the rail may stay short of art before the report says so
         * (spec 2026-11-24, F1).
         *
         * The acceptance is "every card with art within 5s", so ten seconds is
         * the point at which a load is worth reporting as unsettled rather than
         * as slow - and `cwload: ... artTimeout` is a fact the paste can read,
         * where a missing line was indistinguishable from a load that settled.
         */
        private const val CW_ART_SETTLE_MS =
            10_000L

        private const val UP_NEXT_SEASON_BATCH =
            4

        private const val TRAKT_UP_NEXT_CONCURRENCY =
            4

        /**
         * BingeCat's next-episode leg: the same concurrency as the other legs,
         * so a large history cannot burst TMDB.
         */
        private const val BINGECAT_UP_NEXT_CONCURRENCY =
            4

        /**
         * How many shows this leg builds per pass (2026-12-13, F5).
         *
         * It used to have no cap (spec 2026-11-29): every show with watched
         * episodes was enumerated, four at a time. That is right for a history
         * of thirty shows and wrong for this account's: the 19:55 TCL paste is
         * `cwFeed: feed=BINGECAT launched=+724ms arrived=+113544ms cards=227`
         * on a 1.7GB box - 113 seconds of TMDB work for a rail whose other
         * four feeds had filled 69 cards at +3.6s.
         *
         * Forty is more than the rail can show after those feeds have their
         * precedence, and the history is newest-first, so the forty built are
         * the forty most recently watched. A show past forty keeps its row in
         * the history; it simply does not buy a lookup this pass.
         */
        private const val MAX_BINGECAT_UP_NEXT_SHOWS =
            40

        private const val PERIODIC_SIMKL_REFRESH_MS =
            15 * 60 * 1000L

        /**
         * How long after a completion Home keeps re-merging Continue Watching.
         *
         * Simkl's Continue Watching feed can lag the watched-push we send on
         * completion by a minute or more server-side. The completion asks for
         * one immediate re-merge, but if that read lands before the feed has
         * caught up it re-caches the pre-completion list - and the next read
         * is served from that copy for the feed's whole 3-minute TTL, which is
         * exactly how a finished episode "stays" on the rail for a couple of
         * minutes. These are the delays of a few follow-up re-merges, each of
         * which drops the cached feed first, so a lagging feed is picked up on
         * its own. Bounded (the periodic refresh and the TTL cover anything
         * after this) and monotonic.
         */
        private val COMPLETION_REFRESH_RETRY_MS =
            longArrayOf(
                15_000L,
                40_000L,
                75_000L,
                120_000L,
                180_000L,
                // The window used to stop here, and a Simkl feed lagging past
                // three minutes outlived every retry - the card held until a
                // restart. One more at five minutes covers that tail without
                // retrying forever; the periodic refresh and the feed TTL take
                // over after it.
                300_000L
            )

        /** Watch-write burst settle time before dynamic catalog rails refetch. */
        private const val DYNAMIC_CATALOG_REFRESH_DELAY_MS = 3_000L

        /**
         * On Home resume, rails older than this force a network refetch:
         * the app may have sat backgrounded for hours while the addon's
         * dynamic catalogs (BingeCat because-you-watched, etc.) changed.
         */
        private const val RAILS_STALE_RESUME_MS = 10 * 60 * 1000L

        /** Cold-start rail retry tuning: 2 retries at +4s / +8s. */
        private const val RAIL_LOAD_RETRY_MAX_ATTEMPTS = 2

        private const val RAIL_LOAD_RETRY_BASE_DELAY_MS = 4_000L

        private const val KIDS_ADDON_NAME =
            "KBStream Kids Picks"

        /**
         * Identity of the guest profile's built-in rows (see
         * [loadPinnedGuestRails]). A null base URL on their [Rail]s is what
         * marks them as app-built rather than add-on catalogs.
         */
        private const val GUEST_ADDON_NAME =
            "KBStream Guest Picks"

        /**
         * Items one built catalog rail draws. A single discover page, capped
         * here so a catalog whose rules are deliberately broad ("anything
         * popular") still draws a row of the same length as every other rail.
         */
        private const val CUSTOM_CATALOG_RAIL_LIMIT = 20

    }
}
