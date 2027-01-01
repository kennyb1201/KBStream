package com.kennyb1201.kbstream.ui.detail

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.AddonRepository
import com.kennyb1201.kbstream.data.addon.Meta
import com.kennyb1201.kbstream.data.anime.AnimeIdHub
import com.kennyb1201.kbstream.data.anime.AnimeIdentity
import com.kennyb1201.kbstream.data.anime.AnimeProgressReader
import com.kennyb1201.kbstream.data.animethemes.AnimeTheme
import com.kennyb1201.kbstream.data.animethemes.AnimeThemeRules
import com.kennyb1201.kbstream.data.animethemes.AnimeThemesClient
import com.kennyb1201.kbstream.data.addon.VideoEntry
import com.kennyb1201.kbstream.data.airdates.AirDateCorrection
import com.kennyb1201.kbstream.data.airdates.AirDateCorrections
import com.kennyb1201.kbstream.data.airdates.TvmazeAirDateRepository
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.history.LocalHistoryIdForms
import com.kennyb1201.kbstream.data.history.WatchHistoryDao
import com.kennyb1201.kbstream.data.namedEpisodeNumber
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.reporting.DetailPresenceTrace
import com.kennyb1201.kbstream.data.reporting.DetailTagsDiagnostics
import com.kennyb1201.kbstream.data.reporting.DetailTagsSnapshot
import com.kennyb1201.kbstream.data.reporting.PerfTrace
import com.kennyb1201.kbstream.data.reporting.ReviewsTrace
import com.kennyb1201.kbstream.data.reporting.TvdbTrace
import com.kennyb1201.kbstream.data.reporting.WatchedKeysTrace
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.simkl.simklItemUrl
import com.kennyb1201.kbstream.data.sync.KidsMode
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.player.EpisodePanelStore
import com.kennyb1201.kbstream.data.player.EpisodeSchemeStore
import com.kennyb1201.kbstream.data.player.fileEpisodeStreamId
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.SeasonEpisodesShape
import com.kennyb1201.kbstream.data.tmdb.SeasonEpisodesAnswer
import com.kennyb1201.kbstream.data.tmdb.SEASON_NEGATIVE_TTL_MS
import com.kennyb1201.kbstream.data.tmdb.tmdbReadParkRemainingMs
import com.kennyb1201.kbstream.data.tmdb.DetailGenreResolution
import com.kennyb1201.kbstream.data.tmdb.DetailGenreResolver
import com.kennyb1201.kbstream.data.tmdb.TmdbCollectionDetail
import com.kennyb1201.kbstream.data.tmdb.DetailCompleteness
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbLanguage
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonDetail
import com.kennyb1201.kbstream.data.tmdb.tmdbReadParked
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.render
import com.kennyb1201.kbstream.data.tmdb.WatchProviders
import com.kennyb1201.kbstream.data.tmdb.WatchProvidersTelemetry
import com.kennyb1201.kbstream.data.library.TasteProfileStore
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.library.TrackerRatingReadBack
import com.kennyb1201.kbstream.data.tmdb.BlendParams
import com.kennyb1201.kbstream.data.tmdb.BlendWatchedMode
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.tmdb.TmdbRecommendationItem
import com.kennyb1201.kbstream.ui.screensaver.DETAIL_SCREENSAVER_SIMILAR_PAGES
import com.kennyb1201.kbstream.data.tmdb.TmdbRecommendations
import com.kennyb1201.kbstream.data.tmdb.TmdbReview
import com.kennyb1201.kbstream.data.tmdb.TmdbVideos
import com.kennyb1201.kbstream.data.tmdb.buildRecommendationBlend
import com.kennyb1201.kbstream.data.tmdb.UNSCRIPTED_TV_GENRES
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import com.kennyb1201.kbstream.data.mdblist.MdbListRatings
import com.kennyb1201.kbstream.data.mdblist.MdbListRatingsCache
import com.kennyb1201.kbstream.data.omdb.OmdbRepository
import com.kennyb1201.kbstream.data.omdb.alignOmdbRatingsToEpisodes
import com.kennyb1201.kbstream.data.seriesgraph.SeriesGraphRepository
import com.kennyb1201.kbstream.data.tmdb.TmdbSeasonSummary
import com.kennyb1201.kbstream.data.tvdb.TvdbArt
import com.kennyb1201.kbstream.data.tvdb.TvdbArtworkRepository
import com.kennyb1201.kbstream.data.tvdb.allowedTvdbSeasonPosters
import com.kennyb1201.kbstream.data.tvdb.TvdbConfig
import com.kennyb1201.kbstream.data.tvdb.TvdbContentRating
import com.kennyb1201.kbstream.data.tvdb.TvdbEpisodeGapRepository
import com.kennyb1201.kbstream.data.tvdb.TvdbExtrasRepository
import com.kennyb1201.kbstream.data.tvdb.TvdbOrderOption
import com.kennyb1201.kbstream.data.tvdb.TvdbOrderRepository
import com.kennyb1201.kbstream.data.tvdb.TvdbBingeEpisode
import com.kennyb1201.kbstream.data.tvdb.TvdbSeriesExtras
import com.kennyb1201.kbstream.data.tvdb.applyTvdbExtrasToDetail
import com.kennyb1201.kbstream.data.tvdb.tvdbArtLanguage
import com.kennyb1201.kbstream.data.tvdb.tvdbBingeLabelFor
import com.kennyb1201.kbstream.data.tvdb.tvdbDetailScore
import com.kennyb1201.kbstream.data.tvdb.tvdbStrictestRating
import com.kennyb1201.kbstream.data.settings.AppRegion
import com.kennyb1201.kbstream.data.tmdb.certificationUsOnly
import com.kennyb1201.kbstream.data.watched.ContinueWatchingRefreshBus
import com.kennyb1201.kbstream.data.watched.WatchedEpisodeState
import com.kennyb1201.kbstream.data.watched.WatchedKeysRebuild
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import com.kennyb1201.kbstream.data.watched.WatchedTickFallback
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import com.kennyb1201.kbstream.data.tmdb.keepRecommendedGenre
import com.kennyb1201.kbstream.data.tmdb.list
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import com.kennyb1201.kbstream.data.runCatchingCancellable
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * Ceiling on the add-on meta probe, which stands between the Detail screen and
 * its first paint (see the probe loop in `DetailViewModel.load`).
 *
 * A meta document is one cached JSON lookup and a healthy add-on answers in
 * well under a second, so both of these are far above any honest response. They
 * exist because the candidates are walked IN ORDER and each one rides the
 * shared add-on client's 25s call timeout: without a ceiling, a single add-on
 * that accepted the connection and then went quiet held the whole screen for
 * its timeout, and several of them for the sum of them.
 *
 * Running out of either lands on the same soft fallback — the add-on meta only
 * refines TMDB's own detail (clearlogo, IMDb rating, website), so the screen
 * still paints.
 */
// Named, shorter meta-probe deadline: Detail paints from TMDB without waiting
// on a slow add-on; a timed-out probe falls back to the add-on's cached meta.
private const val META_PROBE_CALL_TIMEOUT_MS = 4_000L
private const val GENRE_VOCABULARY_TIMEOUT_MS = 10_000L

/** Batch D (fifth sweep): stagger meta probes; at most two in flight at once. */
private const val META_PROBE_MAX_CONCURRENT = 2

/**
 * How long a COMPLETED load keeps ownership of this screen's state.
 *
 * Re-entering a detail page - back from the stream picker or the player, back
 * from an actor/studio/tag page, or simply re-opening the same card - used to
 * tear the whole screen down and fetch everything again, which put the spinner
 * back in front of a title the user had just been looking at. Inside this
 * window the remote phases are skipped and the retained state is reused
 * instead (see [DetailViewModel.load]).
 *
 * The LOCAL watch state is deliberately not skipped: the fast path still
 * re-reads the Room rows (resume, per-episode progress, completed ids). Those
 * are the one thing playback can change while this screen is away, and they
 * are what makes the checkmarks and the RESUME row correct on the way back
 * from the player. Remote documents - the TMDB detail and the add-on meta -
 * do not move in a minute, so gating them costs nothing.
 */
private const val DETAIL_FRESH_WINDOW_MS = 60_000L

/**
 * How long a play action waits for the resolved stream root id.
 *
 * [DetailViewModel.streamRootId] is blank until the load's TMDB external-ids
 * lookup answers, and the screen paints from that blank state on purpose. A
 * play press is the one reader that may not: it is the reader that NAMES the
 * request. The lookup is memory- and disk-cached after the first open, so a
 * title already visited answers instantly; a cold lookup has one TMDB
 * round-trip to make, and this is the ceiling on a slow one.
 */
private const val STREAM_ROOT_WAIT_MS = 5_000L

/**
 * The resolved stream root id, WAITED FOR, falling back to [routeId].
 *
 * Every other reader of the published root treats blank as "use the route
 * id", which is right for painting and wrong for a play: the run that
 * reported this bug tapped Play before the lookup finished, so the request
 * was named by the catalog id (`tt3121722`) and every episode of the show
 * asked for another title's streams. So the play paths wait for the first
 * non-blank value - bounded by [timeoutMs], because a title with no TMDB
 * record, a missing API key and an unreachable TMDB are all cases where no
 * resolution is coming - and a wait that runs out answers exactly what the
 * blank state would have: better to play something than to hang.
 */
internal suspend fun waitForStreamRootId(
    rootId: StateFlow<String>,
    routeId: String,
    timeoutMs: Long = STREAM_ROOT_WAIT_MS
): String {
    val resolved = withTimeoutOrNull(timeoutMs) {
        rootId.first { it.isNotBlank() }
    }
    return resolved ?: routeId
}

fun computeEpisodeWatched(
    parentId: String,
    season: Int?,
    episode: Int?,
    episodeStreamId: String?,
    completedIds: Set<String>,
    watchedKeys: Set<String>
): Boolean {
    val streamMatch = !episodeStreamId.isNullOrBlank() && episodeStreamId in completedIds
    if (streamMatch) return true

    if (parentId.isBlank() || season == null || episode == null) return false
    val key = WatchedEpisodeState.buildEpisodeKey(parentId, season, episode) ?: return false
    return key in watchedKeys
}

/**
 * In-progress rows keyed the way an episode card looks its progress up.
 *
 * Rows arrive newest-first; iterating them oldest-first over a single map lets
 * the newest row win per key, which matters when a title holds several rows for
 * one episode (a re-watch, or a row written under each id flavor). Each row is
 * filed under BOTH its own episodeStreamId and the route-flavored
 * "<parentId>:<season>:<episode>", because a row written under the title's
 * other id flavor carries a streamId the card on this flavor never matches (see
 * [refreshLocalWatchState]).
 */
internal fun indexInProgressByStreamId(
    parentId: String,
    rows: List<WatchHistoryEntity>
): Map<String, WatchHistoryEntity> =
    rows.reversed()
        .flatMap { row ->
            buildList {
                row.episodeStreamId
                    ?.takeIf { it.isNotBlank() }
                    ?.let { add(it to row) }

                val season = row.season
                val episode = row.episode
                if (season != null && episode != null) {
                    add("$parentId:$season:$episode" to row)
                }
            }
        }
        .toMap()

/**
 * True when [resume] names an episode that [completedEntries] shows finished.
 *
 * A cloud-derived RESUME (a Simkl/MDBList paused session) outlives the local
 * progress it was standing in for once that episode is finished: the completion
 * the player wrote is the newer truth, and the paused-session row the tracker
 * still hands back is what leaves the hero's RESUME bar and the card's progress
 * bar on an episode that is already ticked. The two sides name the episode
 * differently depending on where the row came from - the player keys on
 * episodeStreamId, cloud rows may only carry season/episode - so either match
 * counts.
 */
internal fun resumeMatchesCompletedEpisode(
    resume: WatchHistoryEntity,
    completedEntries: List<WatchHistoryEntity>
): Boolean {
    val streamId = resume.episodeStreamId?.takeIf { it.isNotBlank() }

    return completedEntries.any { entry ->
        (streamId != null && entry.episodeStreamId == streamId) ||
            (
                entry.season != null &&
                    entry.episode != null &&
                    entry.season == resume.season &&
                    entry.episode == resume.episode
                )
    }
}

/**
 * How many picks More Like This paints on the TV rail (the phone takes the
 * first 20 of the same list, as it always has).
 *
 * The blend builds the TV rail's size and both screens trim from it, so the
 * two surfaces describe the same list.
 */
private const val MLT_PICK_COUNT = 30

/**
 * How many times one badge pass may re-run against a rail that moved under it
 * (2026-12-13, F2).
 *
 * Two rounds answer the observed race - the blend swaps its picks in once after
 * the page is up, and the collection landing publishes once beside it. Four is
 * room for a third swap without letting a rail that never settles hold the pass
 * open: the LAST round publishes the sets it computed whatever the rail does
 * next, because a pass that gives up leaves the rail bare.
 */
private const val POSTER_REFRESH_MAX_ROUNDS = 4

/**
 * The episode card's drawn size, in dp (dig four §2a).
 *
 * [DetailScreen] sizes an episode card 260dp wide, 170dp tall, with 10dp of end
 * padding, so the still itself is 250x170. The warm decodes at exactly that size
 * or it writes a second, useless cache entry beside the one the card reads.
 */
private const val EPISODE_STILL_WIDTH_DP = 250f
private const val EPISODE_STILL_HEIGHT_DP = 170f

/** Batch 3: stills warmed on each side of the aimed episode. */
private const val EPISODE_STILL_WARM_RADIUS = 6

internal const val REVIEW_PAGE_SIZE = 20

/** D2: one review source's loading/loaded/failed state. */
data class ReviewLegState(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val failed: Boolean = false
)

@HiltViewModel
class DetailViewModel @Inject constructor(
    private val app: Application,
    // The graph's instances, which are the ones the accessors own: this screen
    // shares its caches with every screen that has not moved yet.
    private val repository: AddonRepository,
    private val addonManager: AddonManager,
    internal val tmdbRepository: TmdbRepository,
    internal val simklRepository: SimklRepository,
    // Trakt is read-only on this screen for the watched union; comments are
    // POSTED now (spec 2026-11-29, E2) through
    // DetailRatingEnrichment.postTraktReview. The READ leg still treats "not
    // connected" as a no-op, never an error - a post the viewer asked for is
    // the opposite case and reports what happened.
    internal val traktRepository: TraktRepository,
    // Second-source air dates (see [AirDateCorrection]). Display-only: it
    // never writes back to history, watch state or the metadata caches.
    private val airDateRepository: TvmazeAirDateRepository,
    // The watched union's writer: push/remove season and episode marks.
    private val bingecatRepository: BingeCatRepository,
    // Awards text from OMDB (see [OmdbRepository]), built by the graph now.
    // Display-only, and fetched concurrently with the rest of the load rather
    // than as a dependency of anything the screen paints with.
    internal val omdbRepository: OmdbRepository,
    // Episode scores for the seasons TMDB left blank (see
    // [SeriesGraphRepository]). First fallback ahead of OMDB: no key of the
    // viewer's own, and one answer covers the whole show.
    internal val seriesGraphRepository: SeriesGraphRepository
) : AndroidViewModel(app) {

    // ── The season's episode stills, warmed ahead of the row's scroll ────
    //
    // Dig four (2026-11-16, §2a): Detail had no lookahead at all. An episode's
    // still is drawn by [PosterCard], whose request carries no explicit size, so
    // each newly-visible episode is decoded from disk on the frame it appears -
    // 24 of them for a 24-episode season. The stills are known as soon as the
    // season's listing lands, so they can be decoded into the memory cache
    // before the row is scrolled, in parallel and at the size the card draws
    // (260dp wide less its 10dp end padding, 170dp tall), so the cache entry the
    // warm writes is the one the card reads.
    //
    // Best-effort and bounded: three at a time, each URL once per pass, and a
    // warm that hits the memory cache costs nothing (Coil answers from it).
    private val episodeStillWarmInFlight =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private val episodeStillWarmSemaphore = Semaphore(permits = 3)
    private var lastEpisodeWarmKey: List<String>? = null
    private var lastEpisodeWarmCenter: Int = Int.MIN_VALUE

    fun warmEpisodeStills(
        urls: List<String>,
        widthDp: Float = EPISODE_STILL_WIDTH_DP,
        heightDp: Float = EPISODE_STILL_HEIGHT_DP,
        centerIndex: Int = -1
    ) {
        if (urls.isEmpty()) return
        // Batch 3: warm only the stills within +/-6 of the aimed episode, not
        // the whole season. A 24-episode season was paying 24 decodes on entry.
        val scoped = if (centerIndex in urls.indices) {
            val from = (centerIndex - EPISODE_STILL_WARM_RADIUS).coerceAtLeast(0)
            val to = (centerIndex + EPISODE_STILL_WARM_RADIUS)
                .coerceAtMost(urls.lastIndex)
            urls.subList(from, to + 1)
        } else {
            urls
        }
        // Coalesce re-fired emissions of the same season/target.
        if (scoped == lastEpisodeWarmKey && centerIndex == lastEpisodeWarmCenter) return
        lastEpisodeWarmKey = scoped
        lastEpisodeWarmCenter = centerIndex
        val density = app.resources.displayMetrics.density
        val widthPx = (widthDp * density).roundToInt()
        val heightPx = (heightDp * density).roundToInt()
        if (widthPx <= 0 || heightPx <= 0) return

        val fresh = scoped
            .asSequence()
            .filter { it.isNotBlank() }
            .distinct()
            .filter { episodeStillWarmInFlight.add(it) }
            .toList()
        if (fresh.isEmpty()) return

        viewModelScope.launch {
            fresh.map { url ->
                async {
                    try {
                        // Batch 3: walk gate. Stills stand aside while the
                        // viewer is moving the row instead of decoding under
                        // the focus frames.
                        com.kennyb1201.kbstream.ui.components.walkQuiet.awaitQuiet(
                            "episode-stills",
                            com.kennyb1201.kbstream.ui.components.SettlePriority.RAIL
                        )
                        episodeStillWarmSemaphore.withPermit {
                            runCatchingCancellable {
                                com.kennyb1201.kbstream.ui.components.decodeAs(
                                    "episode-stills",
                                    com.kennyb1201.kbstream.ui.components.DecodePriority.PREFETCH
                                ) {
                                    coil3.SingletonImageLoader.get(app).execute(
                                        coil3.request.ImageRequest.Builder(app)
                                            .data(url)
                                            .size(widthPx, heightPx)
                                            .build()
                                    )
                                }
                            }
                        }
                    } finally {
                        // Released after the pass: a later season load (or the same
                        // season after a trim) may warm it again, and by then the
                        // answer is a memory hit.
                        episodeStillWarmInFlight.remove(url)
                    }
                }
            }.awaitAll()
        }
    }

    // Resolved per access: the scoped DB instance is bound to the ACTIVE
    // profile. Capturing the DAO once meant a Detail page opened before a
    // profile switch kept writing resume/watch progress into the previous
    // profile's (closed) database after the switch.
    private val historyDao: WatchHistoryDao
        get() = WatchHistoryDatabase.getInstanceScoped(app).watchHistoryDao()
    private val watchedStatusRepository = WatchedStatusRepository(app)
    private val _meta = MutableStateFlow<Meta?>(null)
    val meta: StateFlow<Meta?> = _meta.asStateFlow()

    private val _tmdbDetail = MutableStateFlow<TmdbDetail?>(null)

    /** Batch B (spec 2026-12-18): clickable genre chips resolved in the VM. */
    private val _genreTags =
        MutableStateFlow<List<com.kennyb1201.kbstream.data.tmdb.DetailGenreTag>>(emptyList())
    val genreTags: StateFlow<List<com.kennyb1201.kbstream.data.tmdb.DetailGenreTag>> =
        _genreTags.asStateFlow()
    private val _genreSource = MutableStateFlow("none")
    val genreSource: StateFlow<String> = _genreSource.asStateFlow()
    private var genreResolveGeneration = 0L
    private var genreResolveJob: Job? = null
    private var detailRepairGeneration = 0L
    private var lastGenreDetailCount = 0
    private var lastGenreMetaCount = 0
    private var lastDetailSource = "none"
    private var lastDetailCompleteness: DetailCompleteness? = null
    private var lastDetailTab = "details"

    /**
     * "More Like This", on its own flow (perf spec 2026-11-22, item 7a).
     *
     * The rail's list is trimmed by three rules and then replaced by the taste
     * blend, and both publishes used to copy the WHOLE [TmdbDetail] just to swap
     * `recommendations`. A new TmdbDetail is a new instance, so every
     * `remember(tmdbDetail)` derivation on the page - people, media, seasons,
     * keywords, the meta line, the trailer - re-ran because one rail changed.
     * The page is the app's busiest composition, so that copy was the
     * structural driver behind its busy windows.
     *
     * The rail now has its own flow: a trim or a blend publish touches this and
     * nothing else. Detail is published once, whole.
     */
    private val _recommendations = MutableStateFlow<TmdbRecommendations?>(null)

    /**
     * The rail the screen draws: null until a detail answers, then the trimmed
     * list (and, once it has run, the blend's picks).
     *
     * Readers fall back to `tmdbDetail.recommendations` when this is null, so a
     * cached detail that never went through this flow still draws its own list.
     */
    val recommendations: StateFlow<TmdbRecommendations?> = _recommendations.asStateFlow()

    /**
     * The screensaver's FALLBACK rung: TMDB's `/similar` list, filtered by the
     * same three rules the rail gets (spec 2026-11-30, screensaver rotation F5).
     *
     * The page's screensaver pool used to be fixed at the current title plus at
     * most thirty recommendations, so every show on a Detail page was the same
     * <=31 titles reshuffled. Rotation needs a pool to rotate through; this is
     * it. The rail itself never reads this list - it stays "More Like This" -
     * and the pool appends it AFTER the rail, never before.
     *
     * Loaded only when the screensaver pref is on: two uncached `/similar`
     * requests are not something a phone or a viewer who switched the overlay
     * off should pay for. Empty until it answers (or forever, when it does not).
     */
    private val _screensaverSimilar = MutableStateFlow<List<TmdbRecommendationItem>>(emptyList())
    val screensaverSimilar: StateFlow<List<TmdbRecommendationItem>> =
        _screensaverSimilar.asStateFlow()

    // Full review list = the page bundled with the detail payload plus every
    // additional page from the standalone paginated reviews endpoint. Kept
    // separate so the UI can render page 1 immediately while the rest loads.
    private val _allReviews = MutableStateFlow<List<TmdbReview>>(emptyList())
    val allReviews: StateFlow<List<TmdbReview>> = _allReviews.asStateFlow()

    // D1: sort, paging cap and count for the reviews rail.
    private val _reviewSort = MutableStateFlow(ReviewSort.NEWEST)
    val reviewSort: StateFlow<ReviewSort> = _reviewSort.asStateFlow()
    private val _reviewVisibleLimit = MutableStateFlow(60)
    val reviewVisibleLimit: StateFlow<Int> = _reviewVisibleLimit.asStateFlow()
    private val _reviewTotalCount = MutableStateFlow(0)
    val reviewTotalCount: StateFlow<Int> = _reviewTotalCount.asStateFlow()

    // A2/A4: language fence state - how many rows the filter dropped (for
    // diagnostics and the honest filtered-empty state), and whether the
    // filtered list has published (so the UI must not fall back to raw
    // bundled reviews when every row was filtered out).
    private val _reviewFilteredCount = MutableStateFlow(0)
    val reviewFilteredCount: StateFlow<Int> = _reviewFilteredCount.asStateFlow()
    private val _reviewListPublished = MutableStateFlow(false)
    val reviewListPublished: StateFlow<Boolean> = _reviewListPublished.asStateFlow()
    private var reviewEnglishOnlySeen = AppPreferences.getBrowseEnglishOnly(app)

    // D2: per-leg loading/loaded/failed state (Detail A5-style retarget safe).
    private val _tmdbReviewLeg = MutableStateFlow(ReviewLegState())
    val tmdbReviewLeg: StateFlow<ReviewLegState> = _tmdbReviewLeg.asStateFlow()
    private val _traktReviewLeg = MutableStateFlow(ReviewLegState())
    val traktReviewLeg: StateFlow<ReviewLegState> = _traktReviewLeg.asStateFlow()

    /**
     * True when [_tmdbDetail] is a synthetic stand-in built from the addon's
     * Meta.videos list (TVDB/anime titles with no TMDB match) rather than a
     * real TMDB record. Episodes then come from the addon data instead of
     * TMDB season endpoints.
     */
    private val _isSyntheticDetail = MutableStateFlow(false)
    val isSyntheticDetail: StateFlow<Boolean> = _isSyntheticDetail
    val tmdbDetail: StateFlow<TmdbDetail?> = _tmdbDetail.asStateFlow()

    /**
     * The title's AnimeThemes openings and endings, for the Media row's fourth
     * page (see [loadAnimeThemes]).
     *
     * Empty is the ordinary answer and always a no-op: the Themes tab is only
     * offered when there is something on it (see
     * [com.kennyb1201.kbstream.ui.detail.DetailMediaRow.tabs]), so a non-anime
     * title, an unresolved MyAnimeList id and an empty archive all look the
     * same - three tabs and no error.
     */
    private val _animeThemes = MutableStateFlow<List<AnimeTheme>>(emptyList())
    internal val animeThemes: StateFlow<List<AnimeTheme>> = _animeThemes.asStateFlow()

    /**
     * The anime ID hub's answer for this title (spec 2026-11-13, F1/F3).
     *
     * Filled by the same one lookup the Themes tab already makes, because the hub
     * is what that lookup starts with: one AniList `Media` query returns the
     * AniList id, the MAL id, the community score and the next airing episode
     * together. Empty is the ordinary answer for anything not anime, and the
     * Detail header simply draws nothing for it.
     */
    private val _animeIdentity = MutableStateFlow(AnimeIdentity())
    internal val animeIdentity: StateFlow<AnimeIdentity> = _animeIdentity.asStateFlow()

    /**
     * C1: the same known-anime detection truth the anime spec consumes
     * (AnimeDetect). Used to gate the Kitsu/AniList/MAL rating legs.
     */
    fun knownAnimeTitle(): Boolean {
        val detail = _tmdbDetail.value ?: return false
        return com.kennyb1201.kbstream.data.player.AnimeDetect.isAnime(
            parentType = _meta.value?.type ?: loadedDetailType,
            genreIds = detail.genres.map { genre -> genre.id },
            originalLanguage = detail.originalLanguage,
            keywordNames = (detail.keywords?.keywords.orEmpty() + detail.keywords?.results.orEmpty())
                .map { keyword -> keyword.name }
        )
    }

    /** Season-entry progress read from the connected anime legs (F2.5). */
    private val _animeWatchedEpisodes = MutableStateFlow<Set<Pair<Int, Int>>>(emptySet())
    internal val animeWatchedEpisodes: StateFlow<Set<Pair<Int, Int>>> =
        _animeWatchedEpisodes.asStateFlow()
    private var animeKeysReadFor: String? = null

    // Presence settles separately from watched-keys completeness (Batch A):
    // a failed or parked leg settles the tab-default answer but must never
    // stamp `*KeysReadFor` (the hold-don't-drop rule for ticks).
    private var animePresenceSettledFor: String? = null

    /**
     * Whether this ViewModel has already asked for the themes.
     *
     * One lookup per Detail open, never one per recomposition or per tab switch
     * (the row's page swaps by tab, and the screen asks from a `LaunchedEffect`
     * that re-runs whenever the detail payload re-emits). Kept on the ViewModel
     * rather than keyed on the title: the instance is the title.
     */
    private var animeThemesRequested = false

    /**
     * Fetches the themes for this title, once, in the background.
     *
     * Gated on TMDB's Animation genre - AnimeThemes is keyed by MyAnimeList id,
     * and finding one costs a Jikan search before the theme query, so a
     * live-action title must not pay for either. The MAL id comes from the same
     * cached resolver the intro-skip chain uses, so a show whose anime episode
     * already resolved one pays no second Jikan call.
     *
     * Nothing here is awaited by the screen: the row fills its fourth page when
     * the answer lands, and a failure at any step (no genre, no MAL id, a 429, an
     * empty archive) simply leaves the page off.
     */
    fun loadAnimeThemes() {
        if (animeThemesRequested) return
        val detail = _tmdbDetail.value ?: return
        // C5: reconcile this title's score with connected legs on Detail open
        // (bounded, cached, stamp-ordered).
        val reconcileTitle = listOfNotNull(detail.name, detail.title, _meta.value?.name)
            .firstOrNull { it.isNotBlank() }
        if (!reconcileTitle.isNullOrBlank()) {
            val year = (detail.releaseDate ?: detail.firstAirDate)
                ?.take(4)?.toIntOrNull()
            val ids = listOfNotNull(
                imdbId.takeIf { it.startsWith("tt") },
                detail.id.takeIf { it > 0 }?.let { "tmdb:$it" }
            )
            val anime = knownAnimeTitle()
            val mediaType = loadedDetailType
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    TrackerRatingReadBack.reconcileTitle(
                        context = getApplication(),
                        title = reconcileTitle,
                        mediaType = mediaType,
                        year = year,
                        ids = ids,
                        isAnime = anime
                    )
                }
            }
        }

        // A title that is not animation has nothing to ask for, and saying so
        // once is what keeps a viewer walking in and out of a live-action page
        // from re-testing the genre every time.
        if (!AnimeThemeRules.isAnime(detail.genres.map { genre -> genre.id })) {
            animeThemesRequested = true
            return
        }

        animeThemesRequested = true

        val title = listOfNotNull(detail.name, detail.title, _meta.value?.name)
            .firstOrNull { it.isNotBlank() }

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                // One hub answer per Detail open: it is the MAL id the themes
                // need AND the score/next-airing the header shows, and the hub
                // caches it per title so the intro-skip leg pays nothing for it.
                val identity = AnimeIdHub.resolve(title)
                _animeIdentity.value = identity
                val animeParentId = imdbId
                if (identity.hasAnyId && animeParentId.isNotBlank()) {
                    // The identity now names an anime leg this title waits on.
                    // Republish so the wait is visible, then settle it below
                    // even when the progress read does not answer (Batch A).
                    animePresenceSettledFor = null
                    publishHistoryPresence(animeParentId)
                    DetailPresenceTrace.noteLeg("anime", "pending")
                }
                val progressSeason = _loadedSeason.value ?: 1
                val evidence = runCatching {
                    AnimeProgressReader.read(
                        context = getApplication(),
                        identity = identity,
                        title = title,
                        season = progressSeason
                    )
                }.getOrNull()
                // F1.3 (spec 2026-12-16): a configured anime leg that did not
                // answer holds the previous ticks. Only an answered read moves
                // the set and marks the leg complete; an unconfigured leg is
                // answered (nothing to ask) and contributes an empty set.
                if (evidence != null && evidence.answered) {
                    _animeWatchedEpisodes.value = evidence.pairs
                    animeKeysReadFor = imdbId.ifBlank {
                        _tmdbDetail.value?.id?.takeIf { it > 0 }?.let { id -> "tmdb:$id" }.orEmpty()
                    }
                    if (imdbId.isNotBlank() && imdbId == this@DetailViewModel.imdbId) {
                        val localCompleted =
                            runCatching {
                                refreshLocalWatchState(
                                    parentId = imdbId,
                                    normalizedType = "series",
                                    tmdbId = _tmdbDetail.value?.id,
                                    cloudResumeFallback = false
                                )
                            }.getOrNull()
                        if (localCompleted != null) {
                            publishWatchedEpisodeKeys(imdbId, localCompleted)
                        }
                    }
                }
                if (animeParentId.isNotBlank()) {
                    animePresenceSettledFor = animeParentId
                    DetailPresenceTrace.noteLeg(
                        "anime",
                        when {
                            !identity.hasAnyId -> "skipped"
                            evidence?.answered == true -> "answered"
                            else -> "parked"
                        }
                    )
                    publishHistoryPresence(animeParentId)
                }
                val malId = identity.malId ?: return@withContext
                val themes = AnimeThemesClient.fetchThemes(malId, title)
                if (themes.isNotEmpty()) _animeThemes.value = themes
            }
        }
    }

    /**
     * Air dates a second metadata source has that disagree with TMDB's - see
     * [AirDateCorrection]. Empty until (and unless) that lookup answers, and
     * empty is always a no-op: the screen renders exactly as it did before.
     */
    private val _airDateCorrections = MutableStateFlow(AirDateCorrections.NONE)
    val airDateCorrections: StateFlow<AirDateCorrections> =
        _airDateCorrections.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _episodes = MutableStateFlow<List<ResolvedEpisode>>(emptyList())
    val episodes: StateFlow<List<ResolvedEpisode>> = _episodes.asStateFlow()

    /**
     * OMDb's episode scores for the seasons the viewer has opened, keyed by
     * season and then by TMDB episode number (2026-12-06).
     *
     * The episode cards' fallback when TMDB's `vote_average` is null - specials,
     * a brand-new episode, some anime - which used to show no score at all.
     * Empty is a no-op, so a title without an IMDb id or a viewer without an
     * OMDb key renders exactly as before. Keyed by season rather than a single
     * map because an episode number repeats across seasons.
     */
    private val _episodeRatings = MutableStateFlow<Map<Int, Map<Int, Double>>>(emptyMap())
    val episodeRatings: StateFlow<Map<Int, Map<Int, Double>>> =
        _episodeRatings.asStateFlow()

    /**
     * MyAnimeList scores for the same episodes, keyed the same way
     * (2026-12-06). Anime only: SeriesGraph sends them only for anime, and no
     * other source the app has carries a per-episode MAL figure. They are NOT a
     * fallback for [episodeRatings] - they are a second plate on the card.
     */
    private val _episodeMalRatings = MutableStateFlow<Map<Int, Map<Int, Double>>>(emptyMap())
    val episodeMalRatings: StateFlow<Map<Int, Map<Int, Double>>> =
        _episodeMalRatings.asStateFlow()

    /**
     * Resolved episodes the Ratings tab asked for lazily, keyed by season.
     * Only the season the focused cell settles on is fetched, one cached call
     * per season visited, never all seasons up front.
     */
    private val _ratingsSeasonEpisodes =
        MutableStateFlow<Map<Int, List<ResolvedEpisode>>>(emptyMap())
    val ratingsSeasonEpisodes: StateFlow<Map<Int, List<ResolvedEpisode>>> =
        _ratingsSeasonEpisodes.asStateFlow()

    /** E1: per-season score loading and retry state for the Ratings tab. */
    private val _ratingsSeasonLoading = MutableStateFlow<Set<Int>>(emptySet())
    val ratingsSeasonLoading: StateFlow<Set<Int>> =
        _ratingsSeasonLoading.asStateFlow()
    private val _ratingsSeasonFailed = MutableStateFlow<Set<Int>>(emptySet())
    val ratingsSeasonFailed: StateFlow<Set<Int>> =
        _ratingsSeasonFailed.asStateFlow()
    private val _ratingsSeasonLoaded = MutableStateFlow<Set<Int>>(emptySet())
    val ratingsSeasonLoaded: StateFlow<Set<Int>> =
        _ratingsSeasonLoaded.asStateFlow()
    private val _ratingsSeasonEpisodesLoading = MutableStateFlow<Set<Int>>(emptySet())
    val ratingsSeasonEpisodesLoading: StateFlow<Set<Int>> =
        _ratingsSeasonEpisodesLoading.asStateFlow()
    private val _ratingsSeasonEpisodesFailed = MutableStateFlow<Set<Int>>(emptySet())
    val ratingsSeasonEpisodesFailed: StateFlow<Set<Int>> =
        _ratingsSeasonEpisodesFailed.asStateFlow()
    private val _ratingsDroppedScores = MutableStateFlow(0)
    val ratingsDroppedScores: StateFlow<Int> =
        _ratingsDroppedScores.asStateFlow()

    private val _episodesLoading = MutableStateFlow(false)
    val episodesLoading: StateFlow<Boolean> = _episodesLoading.asStateFlow()

    private val _episodeError = MutableStateFlow<String?>(null)
    val episodeError: StateFlow<String?> = _episodeError.asStateFlow()

    /** Typed shape of the latest season listing answer (Batch A2/B1). */
    private val _episodeListingState = MutableStateFlow<EpisodeListingState?>(null)
    val episodeListingState: StateFlow<EpisodeListingState?> =
        _episodeListingState.asStateFlow()

    /** The season the load owner was last asked for, for the paste line. */
    private val _episodeRequestedSeason = MutableStateFlow<Int?>(null)
    val episodeRequestedSeason: StateFlow<Int?> = _episodeRequestedSeason.asStateFlow()

    /** Which entry point made the latest request, for the paste line. */
    private val _episodeLoadTrigger = MutableStateFlow<EpisodeLoadTrigger?>(null)
    val episodeLoadTrigger: StateFlow<EpisodeLoadTrigger?> = _episodeLoadTrigger.asStateFlow()

    private val _resumeInfo = MutableStateFlow<WatchHistoryEntity?>(null)
    val resumeInfo: StateFlow<WatchHistoryEntity?> = _resumeInfo.asStateFlow()

    /** In-progress rows for the loaded parent, keyed by episodeStreamId. */
    private val _inProgressByStreamId =
        MutableStateFlow<Map<String, WatchHistoryEntity>>(emptyMap())
    val inProgressByStreamId: StateFlow<Map<String, WatchHistoryEntity>> =
        _inProgressByStreamId.asStateFlow()

    private val _completedEpisodeIds = MutableStateFlow<Set<String>>(emptySet())
    val completedEpisodeIds: StateFlow<Set<String>> = _completedEpisodeIds.asStateFlow()

    private val _simklWatchedEpisodes = MutableStateFlow<Set<Pair<Int, Int>>>(emptySet())
    val simklWatchedEpisodes: StateFlow<Set<Pair<Int, Int>>> = _simklWatchedEpisodes.asStateFlow()

    private val _simklSeriesWatched = MutableStateFlow(false)
    val simklSeriesWatched: StateFlow<Boolean> = _simklSeriesWatched.asStateFlow()

    /**
     * This title's page on Simkl, when Simkl has a record for it.
     *
     * Simkl's API rules make attribution a PER-ITEM link, and this screen is
     * where their data is most visible: the watched ticks on the season chips
     * and episode cards are the account's Simkl record. The id arrives with the
     * same cached all-items read the watched set comes from, so this costs one
     * state, not one request.
     */
    private val _simklPageUrl = MutableStateFlow<String?>(null)
    val simklPageUrl: StateFlow<String?> = _simklPageUrl.asStateFlow()

    private val _watchedEpisodeKeys = MutableStateFlow<Set<String>>(emptySet())
    val watchedEpisodeKeys: StateFlow<Set<String>> = _watchedEpisodeKeys.asStateFlow()

    /**
     * Which title [watchedEpisodeKeys] holds the keys OF, and whether every
     * tracker leg that can answer for it has answered (spec 2026-11-12, F1).
     *
     * Detail draws every season's markers from this one set. A rebuild that
     * has only heard from local history is a partial set, and replacing the
     * complete one with it is what showed a show watched to the end with only
     * its last season ticked on the way back from the player - the tracker
     * legs had not answered yet. So the last complete set is held until a
     * rebuild really is complete.
     */
    private var watchedKeysParentId: String? = null
    private var watchedKeysComplete = false
    private var lastLocalCompletedEntries: List<WatchHistoryEntity> = emptyList()

    /**
     * Local marks made while a rebuild is in flight (F2). The rebuild's read of
     * the history table can predate the write the player just made, so a
     * rebuild is unioned with these rather than allowed to overwrite them - the
     * episode just finished never flickers off.
     */
    private val watchedKeyAddsInFlight = mutableSetOf<String>()
    private val watchedKeyRemovalsInFlight = mutableSetOf<String>()

    /**
     * The tracker legs that have answered for [watchedKeysParentId].
     *
     * Kept per show so the "complete" question is about THIS title: another
     * show's legs must never count. A leg whose read fails does not set its
     * marker - the set it would produce is exactly the partial one F1 is about.
     */
    private var trackerSetsFor: String? = null
    private var simklKeysReadFor: String? = null
    private var mdbListKeysReadFor: String? = null
    private var traktKeysReadFor: String? = null
    private var simklPresenceSettledFor: String? = null
    private var mdbListPresenceSettledFor: String? = null
    private var traktPresenceSettledFor: String? = null

    private val _watchedKeys = MutableStateFlow<Set<String>>(emptySet())
    val watchedKeys: StateFlow<Set<String>> = _watchedKeys.asStateFlow()

    // Keys of shows started-but-not-finished (the eye badge) for the poster
    // rails. Filled by the same refresh as watchedKeys; the completed
    // checkmark wins when a key is in both sets.
    private val _partialWatchedKeys = MutableStateFlow<Set<String>>(emptySet())
    val partialWatchedKeys: StateFlow<Set<String>> = _partialWatchedKeys.asStateFlow()

    private val _resolvedPosterIds = MutableStateFlow<Map<String, String>>(emptyMap())
    val resolvedPosterIds: StateFlow<Map<String, String>> = _resolvedPosterIds.asStateFlow()

    private val _collection = MutableStateFlow<TmdbCollectionDetail?>(null)
    val collection: StateFlow<TmdbCollectionDetail?> = _collection.asStateFlow()

    /**
     * Watch providers for the loaded title (spec 2026-12-16, F1; 2026-12-17,
     * F1/F3). Null means no cluster: toggle off, no TMDB id, empty, failed or
     * parked. Fetched lazily
     * after the Detail's own details are published, never appended to the
     * Detail request.
     */
    private val _watchProviders = MutableStateFlow<WatchProviders?>(null)
    val watchProviders: StateFlow<WatchProviders?> = _watchProviders.asStateFlow()

    private val _mdbListRatings = MutableStateFlow<MdbListRatings?>(null)
    val mdbListRatings: StateFlow<MdbListRatings?> = _mdbListRatings.asStateFlow()

    /**
     * Awards text from OMDB for the loaded title, or null when there is none
     * (no key saved, no IMDb id, a failed lookup, or a title nobody has
     * awarded). The Detail screen shows its Awards fact only when this is
     * non-blank — there is no placeholder.
     */
    private val _awards = MutableStateFlow<String?>(null)
    val awards: StateFlow<String?> = _awards.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _selectedPersonDetail = MutableStateFlow<TmdbPersonDetail?>(null)
    val selectedPersonDetail: StateFlow<TmdbPersonDetail?> = _selectedPersonDetail.asStateFlow()

    private val _selectedPersonLoading = MutableStateFlow(false)
    val selectedPersonLoading: StateFlow<Boolean> = _selectedPersonLoading.asStateFlow()

    private val _selectedPersonError = MutableStateFlow<String?>(null)
    val selectedPersonError: StateFlow<String?> = _selectedPersonError.asStateFlow()

    private val _targetEpisode = MutableStateFlow<ResolvedEpisode?>(null)
    val targetEpisode: StateFlow<ResolvedEpisode?> = _targetEpisode.asStateFlow()

    private val _loadedSeason = MutableStateFlow<Int?>(null)
    val loadedSeason: StateFlow<Int?> = _loadedSeason.asStateFlow()

    /**
     * The alternate episode orders this show offers, aired order first - empty
     * when there is no picker to draw (spec 2026-11-13, F2).
     *
     * Empty covers every honest reason: no TVDB key in the build, no TVDB id for
     * the show, a series with no alternate order, and TVDB being unreachable.
     * The viewer is meant to see the same thing in all of them - no row at all
     * (F4).
     */
    private val _episodeOrders = MutableStateFlow<List<TvdbOrderOption>>(emptyList())
    // Internal: TvdbOrderOption is a module-private type, and the row it feeds
    // is a screen in this same module.
    internal val episodeOrders: StateFlow<List<TvdbOrderOption>> = _episodeOrders.asStateFlow()

    /** The chosen season type, or null for the aired order. */
    private val _episodeOrder = MutableStateFlow<String?>(null)
    internal val episodeOrder: StateFlow<String?> = _episodeOrder.asStateFlow()

    /** True while a pick is being fetched and joined. */
    private val _episodeOrderBusy = MutableStateFlow(false)
    internal val episodeOrderBusy: StateFlow<Boolean> = _episodeOrderBusy.asStateFlow()

    // The alternate-order setup and a later pick both need this show's TVDB id.
    // The repository cache makes the second lookup cheap, but it is still a
    // disk/memory read on a path a viewer can trigger while the first is in
    // flight; one positive answer for this Detail instance is enough. Only a
    // positive result is kept, so an outage at setup is retried rather than
    // becoming this show's permanent verdict.
    private val tvdbIdMutex = Mutex()
    private var resolvedTvdbId: Int? = null

    /** The stable show key TVDB caches are filed under for this Detail (F2/F6). */
    private var resolvedStableShowId: String? = null

    init {
        // Profile isolation: a retained Detail VM must never keep the outgoing
        // profile's tracker ticks, anime latch, cloud resume or badges when the
        // active profile changes. Yield first so every late property is built.
        viewModelScope.launch {
            kotlinx.coroutines.yield()
            var seenProfileId = ProfileManager.activeProfile.value?.id
            ProfileManager.activeProfile.collect { profile ->
                val id = profile?.id
                if (id != seenProfileId) {
                    seenProfileId = id
                    resetDetailProfileState()
                }
            }
        }
        // A synced episode-order choice pulled from another device must re-resolve
        // the show currently on Detail (spec 2026-12-16, F4). Local picks already
        // update the flow in selectEpisodeOrder, so the busy guard skips those.
        viewModelScope.launch {
            com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier.revision.collect {
                if (_episodeOrderBusy.value) return@collect
                val stable = resolvedStableShowId ?: return@collect
                val chosen = TvdbOrderRepository.chosen(getApplication(), stable)
                if (chosen == _episodeOrder.value) return@collect
                val detail = _tmdbDetail.value
                val tmdbId = detail?.id?.takeIf { it > 0 }
                val seasons = detail?.seasons?.map { it.seasonNumber }?.filter { it > 0 }.orEmpty()
                if (chosen != null && tmdbId != null) {
                    val tvdbId = resolveTvdbIdOnce(tmdbId)
                    TvdbOrderRepository.ensureCatalogue(
                        getApplication(),
                        stable,
                        tvdbId,
                        tmdbId,
                        seasons
                    )
                }
                _episodeOrder.value = chosen
                reloadEpisodesAfterOrderArrival()
                _loadedSeason.value?.let { season -> loadEpisodesForSeason(season) }
            }
        }
    }

    /** TVDB series artwork fallback, only where TMDB poster/backdrop are missing (F4). */
    private val _tvdbArt = MutableStateFlow<TvdbArt?>(null)
    internal val tvdbArt: StateFlow<TvdbArt?> = _tvdbArt.asStateFlow()

    /** True when TVDB carries specials (S0) for this show (F2). */
    private val _tvdbSpecials = MutableStateFlow(false)
    internal val tvdbSpecials: StateFlow<Boolean> = _tvdbSpecials.asStateFlow()

    /** True when TVDB metadata is on screen, so the attribution line is drawn. */
    private val _tvdbAttribution = MutableStateFlow(false)
    internal val tvdbAttribution: StateFlow<Boolean> = _tvdbAttribution.asStateFlow()

    /** The extended TVDB record gap-filling this Detail (F7-F21). */
    private val _tvdbExtras = MutableStateFlow<TvdbSeriesExtras?>(null)
    internal val tvdbExtras: StateFlow<TvdbSeriesExtras?> = _tvdbExtras.asStateFlow()

    /** F10 season poster URLs from TVDB (season number -> URL). */
    private val _tvdbSeasonPosters = MutableStateFlow<Map<Int, String>>(emptyMap())
    internal val tvdbSeasonPosters: StateFlow<Map<Int, String>> = _tvdbSeasonPosters.asStateFlow()

    /** F14: TVDB's score, shown as an extra Detail-only chip when present. */
    private val _tvdbScore = MutableStateFlow<Double?>(null)
    internal val tvdbScore: StateFlow<Double?> = _tvdbScore.asStateFlow()

    /** F20: labelled season runtime estimate from episode runtimes. */
    private val _tvdbBingeLabel = MutableStateFlow<String?>(null)
    internal val tvdbBingeLabel: StateFlow<String?> = _tvdbBingeLabel.asStateFlow()

    private val _playButtonText = MutableStateFlow("Play")
    val playButtonText: StateFlow<String> = _playButtonText.asStateFlow()
    private val _playButtonResumes = MutableStateFlow(false)
    val playButtonResumes: StateFlow<Boolean> = _playButtonResumes.asStateFlow()

    /**
     * The root id stream requests for this title are named by: TMDB's own IMDB
     * id for this title's verified TMDB record, not the catalog id the screen
     * was opened with - see [TmdbRepository.streamRootIdFor] for why that id
     * cannot be trusted.
     *
     * Blank until the lookup answers, which the screen reads as "use the route
     * id": a title whose TMDB record carries no IMDB id, an offline device and a
     * missing key all request sources exactly as they did before this existed.
     */
    private val _streamRootId = MutableStateFlow("")
    val streamRootId: StateFlow<String> = _streamRootId.asStateFlow()

    /**
     * [streamRootId], waited for: what a play action calls before it builds its
     * request, so a press that lands while the resolution is still in flight
     * is named by the resolved root instead of the catalog id (see
     * [waitForStreamRootId], and [STREAM_ROOT_WAIT_MS] for the bound).
     */
    suspend fun awaitStreamRootId(
        routeId: String,
        timeoutMs: Long = STREAM_ROOT_WAIT_MS
    ): String = waitForStreamRootId(_streamRootId, routeId, timeoutMs)

    internal var imdbId: String = ""
    private var latestEpisodeSeasonRequest: Int? = null
    private val episodeLoadOwner = EpisodeLoadOwner()
    private var episodeLoadJob: Job? = null
    private var episodeRetryJob: Job? = null
    private var pendingEpisodeSeason: Int? = null
    private var pendingEpisodeTrigger: EpisodeLoadTrigger? = null

    /** Makes the next load effect a real fetch instead of a fresh revisit. */
    fun invalidateDetailFreshnessForRetry() {
        loadedDetailKey = null
        loadedDetailAtMs = 0L
    }

    /** One-shot latch for the Ratings tab's SeriesGraph leg. */
    private var ratingsTabRequested = false

    /** Seasons already asked for by the Ratings tab's lazy info-panel fetch. */
    private val ratingsSeasonEpisodesRequested = mutableSetOf<Int>()

    /**
     * The listings this screen has already healed (spec 2026-11-23, F4), keyed
     * `parentId:season`, so switching seasons back and forth does not re-run
     * the same read.
     */
    private val healedFutureMarkSeasons = mutableSetOf<String>()

    /** Normalized media type of the loaded detail ("movie"/"series"), used
     *  to resolve the title's IMDB twin for local-history lookups. */
    private var mediaType: String = "movie"

    /**
     * The (normalized type, id) whose completed load put the state currently
     * in the flows there, and when that load finished (elapsedRealtime).
     * Together with [_error] and [_isLoading] these are the freshness gate's
     * inputs - see [isFreshDetailLoad] and [DETAIL_FRESH_WINDOW_MS].
     */
    private var loadedDetailKey: String? = null
    private var loadedDetailAtMs: Long = 0L
    private var loadedDetailLanguage: String? = null
    private var loadedDetailRegion: String? = null
    private var loadedDetailCeiling: Int? = null

    /**
     * When this load's loading card came down (elapsedRealtime), or -1 before
     * the first paint of a load.
     *
     * This exists because `detail.tail` cannot answer the question the
     * episode-ordering change raised: the tail is measured when the LOAD
     * returns, and the load still ends on the add-on probes and the recs
     * filter, so it reads the same whether the episode row arrived early or
     * last. `detail.episodes` is timed from this instead - first paint to the
     * moment the season listing is published - which is the only figure that
     * can say whether the row still waits behind an add-on.
     */
    @Volatile
    private var detailFirstPaintAtMs: Long = -1L

    /**
     * True when [_resumeInfo] was read from local history rather than from the
     * Simkl/MDBList cloud sessions. The freshness gate's fast path re-reads
     * local rows only, so it has to know whether a row that is now missing
     * means "finished or cleared elsewhere" (drop the RESUME row) or "was
     * never local" (leave the cloud-derived row alone).
     */
    private var resumeFromLocalHistory = false

    /**
     * MDBList's watched-episode set for the loaded title (the snapshot read in
     * [load]). Kept as a field so a local-only refresh can rebuild the merged
     * episode keys without paying for the cloud snapshot again.
     */
    private var mdbListWatchedEpisodes: Set<Pair<Int, Int>> = emptySet()

    /**
     * Trakt's watched-episode set for the loaded title, on the same terms as
     * [mdbListWatchedEpisodes]: read once in [load], kept so a local-only
     * refresh can rebuild the merged episode keys without another network
     * read. Trakt watched state is part of the union on this screen too, not
     * only on Home - otherwise an episode watched on Trakt would show its
     * tick on a poster but not in the season list.
     */
    private var traktWatchedEpisodes: Set<Pair<Int, Int>> = emptySet()

    /**
     * BingeCat's watched-episode set for the loaded title, on the same terms as
     * [mdbListWatchedEpisodes]: read once in [load] (and by the bounded refresh),
     * kept so a local-only rebuild unions it without another history walk.
     *
     * The Detail union had no BingeCat term at all (spec 2026-11-29, audit G9
     * F1): an episode watched only on BingeCat showed no tick on the season
     * chips or the episode cards, while the same episode watched on Simkl,
     * Trakt or MDBList did. The read is the WALKED timeline
     * ([BingeCatRepository.watchedHistorySnapshot]) folded by show, not the
     * one-page badge hint: a title's plays can be months of history behind the
     * last row, and a tick that is only true for the last ~100 rows is not a
     * watch history. A null answer (not ready, no `history:read`, a failed or
     * truncated page) contributes nothing and keeps the held set, exactly as
     * the other legs' failed reads do.
     */
    private var bingecatWatchedEpisodes: Set<Pair<Int, Int>> = emptySet()

    private var bingecatKeysReadFor: String? = null
    private var bingecatPresenceSettledFor: String? = null

    /**
     * The load's old try/catch, for the tracker legs (spec 2026-12-14, F2).
     *
     * The legs no longer run inside the load coroutine, so a throw in one of
     * them can no longer abort a load that has nothing left to do: the page is
     * painted and its episode list is started before they run. What it can do
     * is escape a `launch` and take the process down, so it is caught here and
     * logged. The page keeps the ticks it had - which is the same "a failed read
     * is not an answer" posture as every leg's own `runCatchingCancellable`.
     */
    private val trackerLegFailure = CoroutineExceptionHandler { _, error ->
        Log.e("KBStream", "detail tracker legs failed", error)
    }

    /**
     * Where the BingeCat set just applied came from, when it was not a live
     * walk, so the trace says how the leg answered instead of claiming a read
     * it did not make (2026-12-02).
     *
     * `cached` is [WatchedTickFallback]'s last good set; `partial` is the pages
     * an unfinished walk landed ([BingeCatRepository.watchedHistoryPartial]);
     * null is a live walk.
     */
    private var bingecatAnswerOrigin: String? = null

    /**
     * The per-title tick cache this page reads when the leg cannot answer.
     *
     * Built per call, not cached in a field: the store is profile-scoped, and
     * one object per read is cheaper than defending against a profile switch
     * that leaves the old file bound to a live ViewModel.
     */
    private fun bingecatTickFallback(): WatchedTickFallback =
        WatchedTickFallback(
            dir = java.io.File(app.filesDir, "watched_ticks"),
            profileId = ProfileStorage.activeProfileId(app)
        )

    /**
     * Collects this title's in-progress rows so the RESUME bar and the episode
     * cards' progress bars follow the watch-history table instead of a snapshot
     * of it. Restarted per load (the ViewModel is shared across titles and
     * outlives the composable), cancelled when a fresh load tears the page down.
     */
    private var watchProgressJob: Job? = null

    // Hot reactive StateFlow checking if stream addons are configured and present globally
    val hasStreamAddons: StateFlow<Boolean> = addonManager.streamAddons
        .map { addons -> addons.isNotEmpty() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = addonManager.streamAddons.value.isNotEmpty()
        )

    /**
     * The ACTIVE profile's kids ceiling, or null when kids mode is off
     * (spec 2026-11-18, F2).
     *
     * The keywords row prints keyword NAMES, and a keyword is a content
     * descriptor rather than a label - a kids-allowed title can carry an adult
     * one. Vetting the row by its titles cannot help here: the title being
     * viewed is one of each keyword's titles and it already passed, so every
     * chip would clear. The row is dropped instead, and this is the flag the
     * screen reads. Reactive so a profile switch while the page is open cannot
     * leave the row up.
     */
    val kidsCeiling: StateFlow<Int?> = ProfileManager.activeProfile
        .map { profile -> profile?.kidsMaxAge }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = ProfileManager.activeProfile.value?.kidsMaxAge
        )

    /**
     * B2: the profile identity detail UI state is keyed by. A profile switch
     * closes overlays/composer and stops one profile inheriting another's
     * remembered tab, scroll or draft.
     */
    val activeProfileKey: StateFlow<String> = ProfileManager.activeProfile
        .map { profile -> profile?.id?.takeIf { it.isNotBlank() } ?: "default" }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = ProfileManager.activeProfile.value?.id?.takeIf { it.isNotBlank() }
                ?: "default"
        )

    /** The active profile key read directly (no flow subscription required). */
    internal fun currentProfileKey(): String =
        ProfileManager.activeProfile.value?.id?.takeIf { it.isNotBlank() } ?: "default"

    /** True only when the kids gate actually blocked THIS page (Batch B4). */
    private val _kidsBlocked = MutableStateFlow(false)
    val kidsBlocked: StateFlow<Boolean> = _kidsBlocked.asStateFlow()

    /** B1: a kids profile retains zero bundled review bodies in the VM. */
    private fun sanitizedDetailForProfile(detail: TmdbDetail?): TmdbDetail? =
        if (detail != null && tmdbRepository.kidsMaxAge() != null) {
            detail.copy(reviews = null)
        } else {
            detail
        }

    fun watchedKey(id: String, type: String): String = "${type.lowercase()}::$id"

    fun posterLookupKey(tmdbId: Int, mediaType: String): String = "${mediaType.lowercase()}::$tmdbId"

    /**
     * Local-history parent ids that describe THIS title: the id the screen was
     * opened with plus every twin its history can be stored under.
     *
     * The same title arrives under more than one id flavor - TMDB search
     * results and the hardcoded kids rails carry "tmdb:<n>", add-on catalogs
     * and Continue Watching carry "tt..." - and playback history is written
     * under whichever flavor started it. Reading (and clearing) only the
     * route's own flavor is what made a half-watched title look untouched
     * when opened from its other flavor, so every local history lookup goes
     * through this list.
     *
     * The twin is resolved OFFLINE first, from the same `imdb_resolution_cache`
     * the poster badges read (field report 2026-12-02: "shows that ive
     * previously watched have the eye marker on the posters but the details are
     * missing watch markers on episodes"). This used to be the live TMDB
     * lookup ONLY, and that call answers null whenever it fails or its TTL has
     * run out - so a "tt..." route could read just its own rows while the eye
     * on the very same title was lit from its `tmdb:<n>` twin's completed rows.
     * One screen then said "started" and the episode cards had nothing to tick.
     * The live answer still runs: it reaches a title the offline cache has not
     * recorded yet, and it is the only source of an IMDb twin on a `tmdb:<n>`
     * route opened before that twin was ever cached.
     */
    private suspend fun localHistoryParentIds(parentId: String): List<String> {
        if (parentId.isBlank()) return emptyList()

        // The save path's own rule (the resolution cache's `parentIdFlavors`)
        // - the query that keeps both flavors of one title together. Offline by
        // construction, so a flaky network cannot take the ticks with it.
        //
        // Read through [WatchHistoryDatabase.resolutionCacheDao], the GLOBAL
        // cache the writer fills. `historyDao` here belongs to the ACTIVE
        // PROFILE's file, whose copy of that table is empty, so asking it for
        // the twin answered "none" on every profiled install (2026-12-02).
        val cachedFlavors =
            runCatchingCancellable {
                WatchHistoryDatabase.resolutionCacheDao(app)
                    .parentIdFlavors(parentId)
            }.getOrDefault(emptyList())

        // Synthetic addon-videos details carry a -1 sentinel instead of a
        // real TMDB id and must not be turned into a fake "tmdb:-1" key.
        val tmdbId = _tmdbDetail.value?.id?.takeIf { it > 0 }

        val liveImdbId =
            tmdbId?.let { id ->
                runCatchingCancellable {
                    tmdbRepository.resolveImdbId(id, mediaType)
                }.getOrNull()
            }

        return LocalHistoryIdForms.of(
            routeId = parentId,
            cachedFlavors = cachedFlavors,
            tmdbId = tmdbId,
            liveImdbId = liveImdbId
        )
    }

    private fun normalizeMediaType(type: String): String = when (type.lowercase()) {
        "tv", "show" ->
            "series"
        // Anime catalogs emit type "anime" (and movies "anime.movie"); TMDB
        // and most meta addons serve them under series/movie, so normalize
        // before building meta/episode endpoints. Ids are unaffected.
        "anime", "anime.series" ->
            "series"
        "anime.movie" ->
            "movie"
        else ->
            type.lowercase()
    }

    // Hot reactive check to observe if the current item is marked watched in real-time
    /**
     * The series-level watched flag, ONE flow per (id, type).
     *
     * The episode rail remembered a flow per EPISODE CARD, but every one of
     * those calls had the series' id and type - so a 24-episode season built 24
     * distinct `stateIn(WhileSubscribed)` upstreams that all re-ran the same
     * mutex-guarded lookup on each watched-state bump, and recomposed 24 cards
     * for one Boolean. Serving the same instance makes it one upstream and one
     * collection, whatever the rail does. Only the current title is kept: the
     * screen has exactly one, and a navigation replaces it.
     */
    private var watchedFlowKey: String? = null
    private var watchedFlow: StateFlow<Boolean>? = null

    fun observeIsWatched(id: String, type: String): StateFlow<Boolean> {
        val key = "$type:$id"
        watchedFlow
            ?.takeIf { watchedFlowKey == key }
            ?.let { return it }
        return watchedStatusRepository.observeIsWatched(id, type).also { flow ->
            watchedFlowKey = key
            watchedFlow = flow
        }
    }

    /**
     * Re-resolves this screen's poster rows (More Like This / collection)
     * after a watched-state write.
     *
     * Those rows read a ONE-SHOT snapshot of the watched state taken when the
     * page loaded, so a season unmark left every one of them showing the
     * completed checkmark it had resolved earlier - the eye never appeared
     * until the page was reloaded. Re-running the (cached, no extra network)
     * resolution against the repository - which the write has already
     * updated - repaints them: checkmark for a fully watched title, eye for
     * one that is now only partly watched.
     */
    private fun refreshPostersAfterWatchedChange() {
        val type =
            mediaType.ifBlank {
                normalizeMediaType(
                    _meta.value?.type.orEmpty()
                )
            }

        if (type.isBlank()) return

        refreshPosterWatchedStatus(type)
    }

    /**
     * Every poster this page can badge, in draw order: the collection's parts
     * and the More Like This rail's current list.
     *
     * Read twice per refresh pass - once as the source, once before publishing -
     * because the rail is replaced wholesale after the page is up (the blend
     * publishes its own picks), and a set computed from the previous list must
     * not repaint the new one.
     */
    private fun posterWatchItems(normalizedType: String): List<PosterWatchItem> =
        buildList {
            _collection.value?.parts.orEmpty().forEach { part ->
                add(PosterWatchItem(part.id, "movie"))
            }
            // The rail's current list, from its own flow when it has one: the
            // blend publishes there, not into the detail (perf spec item 7a).
            val rail = _recommendations.value ?: _tmdbDetail.value?.recommendations
            rail?.results.orEmpty().forEach { rec ->
                add(PosterWatchItem(rec.id, normalizedType))
            }
        }.distinct()

    /**
     * One pass at a time, and every caller leaves with a published set
     * (2026-12-13, F2).
     *
     * The pass used to abandon itself when the rail changed while it resolved -
     * it logged a superseded line and returned - and trust the caller that
     * swapped the rail to run a newer one. Four callers do - the blend publish, the
     * collection landing, the fresh-load path and the after-watched-change - and
     * every one of them is another race against the next swap, so a pass that
     * lost the last race left the whole rail on screen with the previous sets or
     * with none. That is the field shape this spec opened with: eye, show
     * checkmark and movie checkmark all missing together, on both surfaces, for
     * a rail whose ids never changed.
     *
     * Now the pass [LOOPS][POSTER_REFRESH_MAX_ROUNDS] against the list that is
     * actually on screen and publishes the last round's sets either way, and the
     * lock means a caller that arrives mid-pass waits for that pass instead of
     * running a second one beside it. A resolved id is memoised across rounds,
     * so re-running costs no extra network.
     */
    private val posterRefreshLock = Mutex()

    private fun refreshPosterWatchedStatus(type: String) {
        viewModelScope.launch {
            try {
                posterRefreshLock.withLock { runPosterWatchedRefresh(type) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Cancellation is not a failure: rethrow so the scope that was
                // canceled stops here instead of clearing the poster badges as
                // if the refresh had failed.
                throw e
            } catch (e: Exception) {
                _watchedKeys.value = emptySet()
                _resolvedPosterIds.value = emptyMap()
                Log.e("KBStream", "poster watched refresh failed", e)
            }
        }
    }

    private suspend fun runPosterWatchedRefresh(type: String) {
        val normalizedType = normalizeMediaType(type)
        // Memoised across this pass's rounds: a rail that swaps mid-pass pays for
        // the picks it ADDED, not for the ones it kept.
        val resolvedPosterIds = HashMap<PosterWatchItem, String>()
        var round = 0
        while (true) {
            round++
            val lookAgain = posterWatchedRound(normalizedType, resolvedPosterIds, round)
            if (!lookAgain || round >= POSTER_REFRESH_MAX_ROUNDS) return
        }
    }

    /**
     * One round of the poster badge pass. True means the rail moved while it ran
     * and the pass must look at the list now on screen.
     */
    private suspend fun posterWatchedRound(
        normalizedType: String,
        resolvedPosterIds: MutableMap<PosterWatchItem, String>,
        round: Int
    ): Boolean {
        // Every poster this page draws, in draw order. There is no ownership
        // filter on this pass any more (spec 2026-12-01): every leg behind the
        // watched state resolves per ACTIVE profile (per-profile Simkl and Trakt
        // tokens, a profile-scoped MDBList key, a BingeCat mapping resolved from
        // the active profile), so a poster can only carry the account signed in
        // here. Withholding a sibling-owned poster's badge therefore withheld
        // this profile's OWN state - the episode-card bug one level up.
        val rawItems = posterWatchItems(normalizedType)

        if (rawItems.isEmpty()) {
            _watchedKeys.value = emptySet()
            _resolvedPosterIds.value = emptyMap()
            Log.i("KBStream", "poster watched refresh: no items")
            return false
        }

        val resolvedItems = rawItems.mapNotNull { item ->
            val imdb = resolvedPosterIds[item] ?: runCatchingCancellable {
                resolveImdbId(item.tmdbId, item.mediaType)
            }.getOrNull()?.also { found ->
                if (found.isNotBlank()) resolvedPosterIds[item] = found
            }

            if (imdb.isNullOrBlank()) {
                null
            } else {
                Triple(item.tmdbId, item.mediaType, imdb)
            }
        }.distinct()

        // Only the RESOLVED posters can navigate (a detail press needs the IMDB
        // id), so the lookup map stays filtered on it.
        _resolvedPosterIds.value = resolvedItems.associate { (tmdbId, mediaType, imdbId) ->
            posterLookupKey(tmdbId, mediaType) to imdbId
        }

        val resolvedMap = _resolvedPosterIds.value

        // The badges come from EVERY poster, through both id flavors: the IMDB
        // one when resolution produced it, and the poster's own raw `tmdb:<n>`
        // one always. That flavor needs no network, and it is the only key a
        // poster TMDB has no `imdb_id` for will ever have - which is why those
        // posters used to stay bare (see [WatchedStatusKeys]). The tmdb preload
        // below is uncapped for the same reason: local DB plus the
        // already-cached Simkl snapshot, not a request.
        val preloadItems = buildList {
            addAll(
                rawItems.map { item ->
                    WatchedStatusKeys.tmdbKeyId(item.tmdbId) to item.mediaType
                }
            )
            addAll(
                resolvedItems.map { (_, mediaType, imdbId) ->
                    imdbId to mediaType
                }
            )
        }.distinct()

        watchedStatusRepository.preload(preloadItems)

        val watchedKeys = rawItems
            .flatMap { item ->
                WatchedStatusKeys.watchedKeysOf(
                    tmdbId = item.tmdbId,
                    mediaType = item.mediaType,
                    resolvedImdbId =
                    resolvedMap[posterLookupKey(item.tmdbId, item.mediaType)],
                    matches = watchedStatusRepository::isWatchedCached
                )
            }
            .toSet()

        // A rail that changed while this round was resolving needs this pass to
        // look at the list it now holds (2026-12-13, F2). The old shape returned
        // here and trusted another caller to run a newer refresh; when that
        // newer caller lost its own race, the rail on screen kept the previous
        // sets or none at all - the bare-rail report this spec opened with.
        // The bound is part of the condition, not the caller: on the LAST round
        // this falls through and publishes, because a pass that gives up is the
        // bare rail this change exists to remove.
        if (posterWatchItems(normalizedType) != rawItems && round < POSTER_REFRESH_MAX_ROUNDS) {
            Log.i(
                "KBStream",
                "poster watched refresh re-runs items=${rawItems.size} round=$round"
            )
            return true
        }

        _watchedKeys.value = watchedKeys

        _partialWatchedKeys.value = rawItems
            .flatMap { item ->
                WatchedStatusKeys.watchedKeysOf(
                    tmdbId = item.tmdbId,
                    mediaType = item.mediaType,
                    resolvedImdbId =
                    resolvedMap[posterLookupKey(item.tmdbId, item.mediaType)],
                    matches = watchedStatusRepository::isPartiallyWatchedCached
                )
            }
            .toSet() - watchedKeys

        Log.i(
            "KBStream",
            "poster watched refresh items=${rawItems.size} " +
                "resolved=${resolvedItems.size} watched=${_watchedKeys.value.size}" +
                if (round > 1) " rounds=$round" else ""
        )
        return false
    }

    /**
     * Whether the state already in the flows was produced by a completed load
     * of this exact (type, id) and is recent enough to reuse.
     *
     * Everything here is a reason NOT to reuse: a different title, a load
     * still in flight (a second entry must not read half-written state), a
     * failed one (the error screen has to be able to retry), a load that never
     * produced a TMDB detail (the kids-mode block clears it deliberately), and
     * the window itself, which re-anchors on every real load so a page that
     * stays open still revalidates once a minute.
     */
    /**
     * Age-aware stale-while-revalidate: cached Detail paints first, then an
     * aged entry (disk, or any series from memory) is refreshed behind it.
     * Only a changed payload publishes, and focus/scroll are never touched.
     * Failures are silent: the cached paint stays, with no error surface.
     */
    private fun revalidateCachedDetail(
        detailKey: String,
        id: String,
        normalizedType: String,
        shown: TmdbDetail
    ) {
        viewModelScope.launch {
            val fresh = runCatchingCancellable {
                tmdbRepository.fetchEnrichedMetaCached(
                    id,
                    normalizedType,
                    full = true,
                    forceRefresh = true
                )
            }.getOrNull() ?: return@launch
            if (fresh == shown) return@launch
            if (loadedDetailKey != detailKey) return@launch
            if (_tmdbDetail.value?.id != shown.id) return@launch
            val safeFresh = sanitizedDetailForProfile(fresh) ?: return@launch
            _tmdbDetail.value = safeFresh
            EpisodePanelStore.publishDetail(id, safeFresh)
            refreshGenreTags(safeFresh, _meta.value)
            refreshPosterWatchedStatus(normalizedType)
        }
    }

    private fun isFreshDetailLoad(detailKey: String): Boolean {
        if (loadedDetailKey != detailKey) return false
        if (_isLoading.value || _error.value != null) return false
        if (_tmdbDetail.value == null) return false
        if (loadedDetailLanguage != TmdbLanguage.cacheTag()) return false
        if (loadedDetailRegion != tmdbRepository.currentRegion()) return false
        if (loadedDetailCeiling != tmdbRepository.kidsMaxAge()) return false

        return SystemClock.elapsedRealtime() - loadedDetailAtMs < DETAIL_FRESH_WINDOW_MS
    }

    /**
     * Reads this title's LOCAL watch state and publishes it: the resume row,
     * the per-episode in-progress map, the completed-episode ids.
     *
     * Extracted from the load body because there are two callers now - the
     * full load and the freshness gate's fast path - and they must not drift:
     * the fast path's whole claim to correctness is that it refreshes exactly
     * the half of the screen playback can change. Everything it touches is a
     * Room read, which is what makes that claim affordable.
     *
     * @param cloudResumeFallback when local history has no in-progress row,
     *   derive a display-only resume row from the paused Simkl/MDBList cloud
     *   session (a network read the fast path deliberately skips).
     * @return the completed rows, for rebuilding the merged episode keys.
     */
    private suspend fun refreshLocalWatchState(
        parentId: String,
        normalizedType: String,
        tmdbId: Int?,
        cloudResumeFallback: Boolean
    ): List<WatchHistoryEntity> {
        /*
         * Ids this title is reachable under: the route's own flavor plus the
         * twin the TMDB detail just resolved ("tmdb:<n>" for an imdb route,
         * the imdb id for a tmdb route). Playback history is written under
         * whichever flavor started it, so reading only the route's flavor hid
         * progress, resume rows and episode checkmarks made from the other one
         * - the same show opened from Search ("tmdb:<n>") looked untouched
         * next to the copy opened from an add-on catalog ("tt...").
         */
        val historyParentIds = localHistoryParentIds(parentId)
        // What the four legs below are about to be asked with (2026-12-02).
        // One id and two ids are different faults: with the twin missing, every
        // tracker leg answers nothing and the line reads the same as a title
        // nobody has watched. Counts and kinds only.
        WatchedKeysTrace.noteIds(historyParentIds)

        // The per-episode map the cards draw their bars from, and the local
        // RESUME row the hero's bar falls back to. One reader for both, so the
        // one-shot load and the reactive observer that follows it cannot
        // disagree about what is in progress.
        val inProgressRows = runCatchingCancellable {
            historyDao.getInProgressForParents(historyParentIds)
        }.getOrDefault(emptyList())

        publishLocalProgress(parentId, inProgressRows)

        // Simkl cloud-session fallback: when local history has no in-progress
        // position for this title, derive a display-only resume row from the
        // paused Simkl playback session so Detail shows RESUME + progress for
        // cloud-tracked progress too.
        if (_resumeInfo.value == null && cloudResumeFallback) {
            // All three tracker sessions are asked in parallel; the first
            // answer in source order wins. They no longer add their latency in
            // series before the play label can show RESUME.
            val cloudResumes = coroutineScope {
                val simkl = async {
                    simklPlaybackResumeFor(
                        id = parentId,
                        type = normalizedType,
                        tmdbId = tmdbId
                    )
                }
                val mdbList = async {
                    mdbListPlaybackResumeFor(
                        id = parentId,
                        type = normalizedType,
                        tmdbId = tmdbId
                    )
                }
                val trakt = async {
                    traktPlaybackResumeFor(
                        id = parentId,
                        type = normalizedType,
                        tmdbId = tmdbId
                    )
                }
                listOf(simkl, mdbList, trakt).awaitAll()
            }
            _resumeInfo.value = cloudResumes.firstOrNull { it != null }
            // A cloud session is a resume too: the button has to offer RESUME
            // for it, exactly as it does for a local row.
            publishPlayButtonLabel()
        }

        val localCompletedEntries = runCatchingCancellable {
            historyDao.getCompletedForParents(historyParentIds)
        }.getOrDefault(emptyList())

        // First frame of the checkmarks; the collector started at the end of
        // this    function keeps them following the table from here on.
        publishLocalWatchedMarkers(parentId, localCompletedEntries)

        /*
         * Drop a cloud-derived RESUME whose episode the local history now
         * shows COMPLETED.
         *
         * The branch above only clears a resume that was itself read locally,
         * so when the viewer finished the very episode a Simkl/MDBList paused
         * session was standing in for, that stale cloud row stayed: the hero's
         * RESUME bar and the episode card's progress bar (both fall back to
         * this row) kept pointing at an episode the checkmark already said was
         * done, until the screen was reopened past the freshness window - a
         * full load then re-derives the cloud session, which by then is gone
         * because finishing scrobbles a stop. Matching on the episode keeps a
         * resume for a DIFFERENT episode intact.
         */
        val heldResume = _resumeInfo.value
        if (
            heldResume != null &&
            !resumeFromLocalHistory &&
            resumeMatchesCompletedEpisode(heldResume, localCompletedEntries)
        ) {
            _resumeInfo.value = null
            publishPlayButtonLabel()
        }

        // Follow the table from here on: the one-shot read above is only the
        // first frame, and a progress write that lands after it must not leave
        // a bar behind on an episode that is already done.
        startWatchProgressObserver(parentId, historyParentIds)

        // The persisted show-level answer beside it (2026-12-02): the rows the
        // poster's eye is drawn from, read for the tab default. A tracker leg
        // that cannot answer at all - parked on a spent quota, no token, no
        // network - left presence UNKNOWN forever, so every series kept the
        // first-frame Episodes default even with no history anywhere, which is
        // the field report. A typed row answers durably; a failed read is null
        // (UNKNOWN), never a claim.
        cachedHistoryEvidence =
            runCatchingCancellable {
                watchedStatusRepository.cachedHistoryEvidence(
                    // Every flavor the poster could have been badged under,
                    // including the TMDB id the detail just resolved: the eye
                    // and this answer have to be drawn from the same rows.
                    ids = historyParentIds + listOfNotNull(tmdbId?.let { "tmdb:$it" }),
                    type = normalizedType
                )
            }.getOrNull()

        // F6 (spec 2026-11-27): the local half of the watch history is read, so
        // the Detail tab's default can be decided (see
        // [publishHistoryPresence]).
        _watchHistoryRead.value = true
        publishHistoryPresence(parentId)

        return localCompletedEntries
    }

    /**
     * Re-reads the tracker episode sets for this show and keeps whichever
     * reads succeeded.
     *
     * The 60-second freshness gate used to re-read ONLY local history, on the
     * reasoning that playback is what changed while the page was away. A mark
     * made on the web, or on another device, changes tracker state too, so a
     * revisit could show stale ticks for up to a minute. This is the bounded
     * fix: three cached/guarded reads, each of them the same call the full
     * load makes, and a failure leaves the previous set alone rather than
     * clearing ticks that were already right.
     */
    private suspend fun refreshTrackerEpisodeSets(
        parentId: String,
        normalizedType: String,
        tmdbId: Int?
    ) {
        if (normalizedType != "series") return

        // All configured legs run concurrently and each applies as soon as it
        // lands, so a slow leg never delays the ticks another leg already
        // answered. Every apply keeps the hold-don't-drop and unmark rules.
        coroutineScope {
            val simklLeg = if (simklRepository.isConfigured() && simklRepository.hasToken()) {
                async {
                    runCatchingCancellable {
                        simklRepository.getWatchedEpisodesForShowByImdb(
                            imdbId = parentId,
                            tmdbId = tmdbId
                        )
                    }.fold(
                        onSuccess = { episodes -> applySimklLeg(parentId, episodes) },
                        onFailure = { error -> applySimklLeg(parentId, null, error) }
                    )
                }
            } else {
                null
            }
            val mdbListLeg = if (MdbListClient.isConfigured(getApplication())) {
                async {
                    runCatchingCancellable {
                        MdbListClient.watchedEpisodesForShow(
                            context = getApplication(),
                            showKeys = localHistoryParentIds(parentId)
                        )
                    }.fold(
                        onSuccess = { episodes -> applyMdbListLeg(parentId, episodes) },
                        onFailure = { error -> applyMdbListLeg(parentId, null, error) }
                    )
                }
            } else {
                null
            }
            val traktLeg = if (traktRepository.isConfigured() && traktRepository.hasToken()) {
                async {
                    runCatchingCancellable {
                        traktRepository.watchedEpisodesForShow(
                            showKeys = localHistoryParentIds(parentId)
                        )
                    }.fold(
                        onSuccess = { episodes -> applyTraktLeg(parentId, episodes) },
                        onFailure = { error -> applyTraktLeg(parentId, null, error) }
                    )
                }
            } else {
                null
            }
            // BingeCat's leg, the fourth (spec 2026-11-29, audit G9 F1): the same
            // bounded refresh door as the other three, so a mark made on another
            // device lands on a revisit too. Guarded on `isReady` - an
            // unconfigured install, or one whose grant lacks `history:read`, does
            // no request at all.
            val bingecatLeg = if (bingecatRepository.isReady()) {
                async {
                    runCatchingCancellable {
                        readBingeCatWatchedEpisodes(parentId)
                    }.fold(
                        onSuccess = { episodes -> applyBingeCatLeg(parentId, episodes) },
                        onFailure = { error -> applyBingeCatLeg(parentId, null, error) }
                    )
                }
            } else {
                null
            }
            listOfNotNull(simklLeg, mdbListLeg, traktLeg, bingecatLeg).awaitAll()
        }
    }

    /**
     * Applies ONE tracker leg's answer (spec 2026-11-23, F1/F2).
     *
     * A leg moves state only when it actually answered. A read that did not
     * answer - a parked body, a dead network, a spent budget - keeps the
     * previous set AND the read marker, so [trackerLegsComplete] still reports
     * the rebuild incomplete and [WatchedKeysRebuild.shouldReplace] keeps the
     * complete set on screen instead of replacing it with the local slice.
     *
     * The same call is the diagnostics line, so the next field paste says which
     * leg went quiet instead of needing this code read again.
     */
    private fun applySimklLeg(
        parentId: String,
        episodes: Set<Pair<Int, Int>>?,
        cause: Throwable? = null
    ) {
        // F2 (spec 2026-12-14): the legs run beside the load now, so one can
        // answer after the viewer has opened another title. `imdbId` is what
        // this ViewModel's page is showing; a stale leg is logged and dropped
        // rather than written over the new title's slices.
        if (parentId != imdbId) {
            logWatchedLeg("simkl", parentId, episodes, cause)
            return
        }
        if (episodes != null) {
            _simklWatchedEpisodes.value = episodes
            _simklSeriesWatched.value = episodes.isNotEmpty()
            simklKeysReadFor = parentId
        }
        simklPresenceSettledFor = parentId
        DetailPresenceTrace.noteLeg("simkl", presenceLegOutcome(episodes, cause))
        logWatchedLeg("simkl", parentId, episodes, cause)
        publishHistoryPresence(parentId)
        republishForLeg(parentId)
    }

    private fun applyMdbListLeg(
        parentId: String,
        episodes: Set<Pair<Int, Int>>?,
        cause: Throwable? = null
    ) {
        if (parentId != imdbId) {
            logWatchedLeg("mdblist", parentId, episodes, cause)
            return
        }
        if (episodes != null) {
            mdbListWatchedEpisodes = episodes
            mdbListKeysReadFor = parentId
        }
        mdbListPresenceSettledFor = parentId
        DetailPresenceTrace.noteLeg("mdblist", presenceLegOutcome(episodes, cause))
        logWatchedLeg("mdblist", parentId, episodes, cause)
        publishHistoryPresence(parentId)
        republishForLeg(parentId)
    }

    private fun applyTraktLeg(
        parentId: String,
        episodes: Set<Pair<Int, Int>>?,
        cause: Throwable? = null
    ) {
        if (parentId != imdbId) {
            logWatchedLeg("trakt", parentId, episodes, cause)
            return
        }
        if (episodes != null) {
            traktWatchedEpisodes = episodes
            traktKeysReadFor = parentId
        }
        traktPresenceSettledFor = parentId
        DetailPresenceTrace.noteLeg("trakt", presenceLegOutcome(episodes, cause))
        logWatchedLeg("trakt", parentId, episodes, cause)
        publishHistoryPresence(parentId)
        republishForLeg(parentId)
    }

    /** BingeCat's leg, on the four legs' one rule: an answered read moves state. */
    private fun applyBingeCatLeg(
        parentId: String,
        episodes: Set<Pair<Int, Int>>?,
        cause: Throwable? = null
    ) {
        if (parentId != imdbId) {
            logWatchedLeg(
                "bingecat",
                parentId,
                episodes,
                cause,
                origin = if (episodes != null) bingecatAnswerOrigin else null
            )
            return
        }
        if (episodes != null) {
            bingecatWatchedEpisodes = episodes
            bingecatKeysReadFor = parentId
        }
        bingecatPresenceSettledFor = parentId
        DetailPresenceTrace.noteLeg(
            "bingecat",
            presenceLegOutcome(
                episodes,
                cause,
                detail = if (episodes != null) bingecatAnswerOrigin else null
            )
        )
        logWatchedLeg(
            "bingecat",
            parentId,
            episodes,
            cause,
            origin = if (episodes != null) bingecatAnswerOrigin else null
        )
        publishHistoryPresence(parentId)
        republishForLeg(parentId)
    }

    /** One leg's outcome for the presence paste: answered, failed or parked. */
    private fun presenceLegOutcome(
        episodes: Set<Pair<Int, Int>>?,
        cause: Throwable?,
        detail: String? = null
    ): String =
        when {
            episodes != null ->
                "answered" + (detail?.takeIf { it.isNotBlank() }?.let { "($it)" } ?: "")
            cause != null -> "failed(${cause.javaClass.simpleName})"
            else -> "parked"
        }

    /** F1.4: each answering leg republishes immediately, not on the slowest leg. */
    private fun republishForLeg(parentId: String) {
        if (parentId == imdbId && watchedKeysParentId == parentId) {
            publishWatchedEpisodeKeys(parentId, lastLocalCompletedEntries)
        }
    }

    /**
     * BingeCat's watched pairs for ONE title, from the walked timeline.
     *
     * Null is the leg's no-answer (not ready, no `history:read` scope, a failed
     * or truncated walk with nothing to draw on), which keeps whatever set is
     * already held - the same posture the other tracker legs take. An answer
     * that did not come from a live walk is labelled by [bingecatAnswerOrigin]:
     * `cached` for this title's last good set, `partial` for the pages an
     * unfinished walk landed. The key spellings are the ones the snapshot's own
     * `watchedEpisodesFor` canonicalises (`tt…`, `tmdb:<n>`, an `imdb:`
     * prefix), so [localHistoryParentIds] feeds it unchanged.
     */
    private suspend fun readBingeCatWatchedEpisodes(
        parentId: String
    ): Set<Pair<Int, Int>>? {
        val fallback = bingecatTickFallback()
        val ids = localHistoryParentIds(parentId)
        // The pages an unfinished walk landed, asked FIRST - before the snapshot,
        // which is the call that may run a walk (2026-12-02). A prefix exists only
        // while there is no complete timeline (`watchedHistorySnapshot` clears it
        // when one lands), so on this account - where the walk is past its
        // 5,000-entry ceiling and can never finish - the old order made every
        // Detail open buy thirteen pages of `last_error=429` before it could tick
        // anything. The prefix is newer than any complete timeline it could be
        // read beside, and a title it does not mention falls through unchanged.
        val landed = runCatching { bingecatRepository.watchedHistoryPartial() }
            .getOrNull()
            ?.let { partial ->
                if (partial.shows.isEmpty()) emptySet()
                else partial.watchedEpisodesFor(ids)
            }
            .orEmpty()
        if (landed.isNotEmpty()) {
            // Unioned with this title's last answered set, not replaced by it. A
            // prefix is newest-first, so what it knows about a long show is the
            // RECENT episodes: read alone it would drop the older tick this title
            // already had, which is the barer page this leg exists to avoid. Both
            // halves are answers about this one title, so the union is the honest
            // set - absence from either proves nothing.
            val answer = landed + runCatching { fallback.load(parentId) }.getOrNull().orEmpty()
            bingecatAnswerOrigin = "partial"
            runCatching { fallback.save(parentId, answer) }
            return answer
        }
        val snapshot = bingecatRepository.watchedHistorySnapshot()
        if (snapshot == null) {
            // The leg could not answer - a 429 park, no walked timeline cached
            // for this profile, a failed page. Until 2026-12-02 that was the
            // end of it: the merge got null, kept whatever it held, and a cold
            // page had nothing to keep, so a show watched only here rendered
            // with bare cards beside a lit eye. The last ANSWERED set for this
            // exact title is a real answer, and it is the one the eye's own
            // cache already trusts for the poster.
            val held = runCatching { fallback.load(parentId) }.getOrNull()
            if (held != null) {
                bingecatAnswerOrigin = "cached"
                return held
            }
            bingecatAnswerOrigin = null
            return null
        }
        val episodes =
            if (snapshot.shows.isEmpty()) emptySet()
            else snapshot.watchedEpisodesFor(ids)
        bingecatAnswerOrigin = null
        // Only an ANSWERED read writes: a failed walk must not stamp its
        // emptiness over a set this title already has.
        runCatching { fallback.save(parentId, episodes) }
        return episodes
    }

    /**
     * One line per tracker leg per rebuild, in the "poster watched refresh"
     * family: `watched leg simkl answered=780` or `watched leg simkl no-answer`.
     * A paste of the log then answers "which leg left the set holding" without
     * re-reading the merge.
     */
    private fun logWatchedLeg(
        leg: String,
        parentId: String,
        episodes: Set<Pair<Int, Int>>?,
        cause: Throwable?,
        origin: String? = null
    ) {
        // The paste's copy (spec 2026-12-02). These lines used to stop at
        // logcat, which a release APK does not carry - so a report of "the eye
        // is lit but the cards are bare" could not say whether a leg answered,
        // and the merge's own line (see [publishWatchedEpisodeKeys]) could not
        // say what it published.
        WatchedKeysTrace.noteLeg(leg, episodes, cause, detail = origin)

        val line = when {
            episodes != null -> "watched leg $leg answered=${episodes.size}" +
                (origin?.let { " ($it)" } ?: "") + " parent=$parentId"
            cause != null ->
                "watched leg $leg no-answer (${cause.javaClass.simpleName}) parent=$parentId"
            else -> "watched leg $leg no-answer parent=$parentId"
        }
        Log.i("KBStream", line)
    }

    /**
     * Publishes the local in-progress snapshot: the per-episode map the cards
     * draw their bars from, and the RESUME row (which the hero's bar falls back
     * to). Shared by the one-shot read in [refreshLocalWatchState] and the
     * reactive observer that follows it, so the two cannot disagree.
     *
     * The rows arrive newest-first, which is what makes "the first in-progress
     * row" the same row [WatchHistoryDao.getResumeForParents] would return.
     */
    private fun publishLocalProgress(
        parentId: String,
        inProgressRows: List<WatchHistoryEntity>
    ) {
        _inProgressByStreamId.value =
            indexInProgressByStreamId(parentId, inProgressRows)

        val localResume = inProgressRows.firstOrNull { it.positionMs > 0L }
        if (localResume != null) {
            _resumeInfo.value = localResume
            resumeFromLocalHistory = true
        } else if (resumeFromLocalHistory) {
            // The row this screen was showing is gone - the episode was
            // finished or cleared while the screen was away - so drop it rather
            // than leave a RESUME row pointing at a position the device no
            // longer has.
            _resumeInfo.value = null
            resumeFromLocalHistory = false
        }

        // The Play button is labelled from the resume row this just published:
        // a movie that now has a position says RESUME, not PLAY, and one whose
        // row was finished while the page was away goes back to PLAY. Doing it
        // here means the one-shot read AND every later history emission move
        // the label, so the button cannot describe a state the cards beside it
        // have already left behind.
        publishPlayButtonLabel()
    }

    /**
     * Re-derives [playButtonText] from the state the Play press would act on.
     *
     * The label is a promise about the press (see [detailPlayLabel]): "Resume"
     * only when the press really continues something, with the episode pair the
     * screens will start, printed unpadded. Called wherever an input changes -
     * the resume row, the loaded season, its target episode, the title type -
     * rather than only where the label used to be assigned, which is why a
     * half-watched movie used to keep saying "Play".
     */
    private fun publishPlayButtonLabel() {
        val resume = _resumeInfo.value?.takeIf { it.positionMs > 0L }

        if (mediaType != "series") {
            _playButtonResumes.value = resume != null
            _playButtonText.value = detailPlayLabel(
                isMovie = true,
                resuming = resume != null
            )
            return
        }

        // The episode the Play press would start: the resume episode while the
        // season on screen is its own, else the season's target episode (see
        // the screens' playCurrent). A resume for ANOTHER season is not this
        // button's, so it must not label it.
        val season = _loadedSeason.value
        val target = _targetEpisode.value
        val resumeEpisode = namedEpisodeNumber(resume?.episode)
        val resumingHere = target != null &&
            resume != null &&
            resumeEpisode != null &&
            resume.season == season

        // The target episode's OWN paused row. A show can hold several
        // in-progress episodes, and the newest row is not always the one this
        // press starts - the play paths resume from the target's own row
        // (see `openEpisode` on both screens), so the label has to read the
        // same row or a paused episode is still offered as "Play S2 E3".
        val targetProgress =
            target?.let { episode ->
                _inProgressByStreamId.value[episode.streamId]
                    ?.takeIf { it.positionMs > 0L }
            }

        _playButtonResumes.value = resumingHere || (target != null && targetProgress != null)
        _playButtonText.value = when {
            resumingHere ->
                detailPlayLabel(
                    isMovie = false,
                    resuming = true,
                    season = resume.season,
                    episode = resumeEpisode
                )

            target != null && targetProgress != null ->
                detailPlayLabel(
                    isMovie = false,
                    resuming = true,
                    season = season,
                    episode = target.episodeNumber
                )

            else ->
                detailPlayLabel(
                    isMovie = false,
                    resuming = false,
                    season = season,
                    episode = target?.episodeNumber
                )
        }
    }

    /**
     * Watches this title's rows in the watch-history table for as long as the
     * title is loaded, so the screen follows the database instead of a snapshot
     * taken at load time.
     *
     * Both halves of the table are followed, because both were wrong while only
     * the first was:
     *
     *  - IN-PROGRESS rows drive the hero's RESUME bar and every episode card's
     *    progress bar. Without this the bar outlived the episode it belonged to,
     *    because the player writes the completion after the load's one-shot read
     *    has already run.
     *  - COMPLETED rows drive the episode checkmarks and [completedEpisodeIds].
     *    They had the same defect and were missed by that fix: finishing an
     *    episode as the viewer left it left its card unticked until the page was
     *    reopened, even though the progress bar beside it had already cleared.
     *
     * Restarted per load because the ViewModel outlives the composable and is
     * shared across titles: without the cancel, a previous title's rows would
     * keep being published into the new page.
     */
    private fun startWatchProgressObserver(
        parentId: String,
        historyParentIds: List<String>
    ) {
        watchProgressJob?.cancel()

        watchProgressJob = viewModelScope.launch {
            launch {
                historyDao.observeInProgressForParents(historyParentIds)
                    .collect { rows ->
                        publishLocalProgress(parentId, rows)
                    }
            }

            launch {
                historyDao.observeCompletedForParents(historyParentIds)
                    .collect { rows ->
                        publishLocalWatchedMarkers(parentId, rows)
                    }
            }
        }
    }

    /**
     * Publishes the local watched markers for [parentId]: the completed-episode
     * id set the episode cards stream-match on, and the merged watched-episode
     * keys they tick from.
     *
     * Shared by the one-shot read in [refreshLocalWatchState] and the reactive
     * collector above, so the first frame and every frame after it agree.
     * Merging reads the CURRENT Simkl/MDBList sets, so a later emission - a
     * write from the player, by then past the cloud lists' arrival - publishes
     * the fuller set rather than a stale local-only one.
     */
    private fun publishLocalWatchedMarkers(
        parentId: String,
        completedEntries: List<WatchHistoryEntity>
    ) {
        // These ids are LOCAL rows of this profile's own history database -
        // per profile by construction - and they publish beside the tracker
        // legs, which are per active profile too (see
        // [publishWatchedEpisodeKeys] for why nothing is withheld any more).
        _completedEpisodeIds.value = completedEntries.map { it.id }.toSet()
        lastLocalCompletedEntries = completedEntries

        publishWatchedEpisodeKeys(parentId, completedEntries)
    }

    /**
     * The merged watched-episode key set (local history + Simkl + MDBList +
     * Trakt + BingeCat) for [parentId]. Shared by the full load and the
     * freshness gate's fast path so both publish the same keys from the same
     * inputs.
     *
     * NO ownership gate (spec 2026-12-01). There used to be one: a title
     * another profile owned published this page's local rows only, on the
     * theory that the tracker legs were shared and a show finished on the kids
     * profile would tick its episodes here. That premise is gone - every leg
     * resolves per ACTIVE profile (Simkl and Trakt tokens live in
     * `<profileId>.…` stores, MDBList's key is profile-scoped, BingeCat's
     * mapping is resolved through the active profile), and the cross-profile
     * leak that actually bit was a fetch outliving a profile switch, fixed by
     * owner-stamping the CW snapshot, not by an ownership filter here.
     *
     * What the gate did do was withhold the active profile's own signed-in
     * tracker state. Field report: History's Greatest Warriors showed the eye
     * on Dad (fed by Dad's own Simkl blob, never gated) with bare episode cards
     * beside it (the same account's episode keys, gated), while the phone on
     * main ticked them. A gate cannot tell "another profile's data" from "this
     * profile's own account" when the account itself is per profile.
     *
     * If the SAME account is signed in on two profiles the keys tick on both,
     * which is the intended model - the account is signed in there. Kids
     * isolation holds by sign-in: Willow's own Simkl/Trakt/MDBList accounts
     * cannot return Dad's watches, so her page cannot borrow them.
     */
    private fun publishWatchedEpisodeKeys(
        parentId: String,
        localCompletedEntries: List<WatchHistoryEntity>
    ) {
        // The local slice on its own: every key this profile's own history rows
        // derive. It is the part that keeps moving while a rebuild is in
        // flight, so the HOLD below can take its new keys without waiting for
        // every tracker leg to answer.
        val localSlice = WatchedEpisodeState.buildMergedWatchedKeys(
            parentId = parentId,
            localCompletedEntries = localCompletedEntries,
            simklCompletedEpisodes = emptySet()
        )

        val sameTitle = watchedKeysParentId == parentId
        if (!sameTitle) {
            // In-flight marks belong to the show they were made on.
            watchedKeyAddsInFlight.clear()
            watchedKeyRemovalsInFlight.clear()
        }

        val rebuildComplete = trackerLegsComplete(parentId)

        // Parked removes cover every id-form twin and whole-title removes.
        // One store read per publish, then every branch (HOLD and replace)
        // subtracts the masked keys.
        val parkedEntries =
            runCatching {
                com.kennyb1201.kbstream.data.trackers.PendingTrackerRemovesStore
                    .entries(getApplication())
                    .filter { entry ->
                        !entry.isReadd && parentId in entry.allShowIds
                    }
            }.getOrDefault(emptyList())
        val parkedShowForms = (listOf(parentId) + parkedEntries.flatMap { it.allShowIds }).distinct()
        val wholeTitleParked = parkedEntries.any { it.isWholeTitle }
        val parkedEpisodeKeys = buildSet {
            parkedEntries.filterNot { it.isWholeTitle }.forEach { entry ->
                entry.episodes.forEach { ep ->
                    parkedShowForms.forEach { form -> add("$form:${entry.season}:$ep") }
                }
            }
        }
        fun withoutParkedParked(keys: Set<String>): Set<String> =
            if (parkedEntries.isEmpty()) keys
            else keys.filterNot { key ->
                (wholeTitleParked && parkedShowForms.any { form -> key.startsWith("$form:") }) ||
                    key in parkedEpisodeKeys
            }.toSet()

        // HOLD (F1): a rebuild that has not heard from every tracker leg has
        // the local slice and nothing else. Swapping it in is the bug this
        // fixes, so while a complete set is already on screen the only thing
        // this publish does is take the local slice's new keys - a row the
        // player just wrote has to appear immediately.
        if (
            !WatchedKeysRebuild.shouldReplace(
                sameTitle = sameTitle,
                holdingComplete = watchedKeysComplete,
                rebuildComplete = rebuildComplete
            )
        ) {
            // The local slice's new keys still land (the row the player just
            // wrote), and an un-watch made in flight still wins over a history
            // read that predates the delete.
            _watchedEpisodeKeys.value =
                withoutParkedParked(_watchedEpisodeKeys.value + localSlice) -
                    watchedKeyRemovalsInFlight
            updateBingeEstimate()
            WatchedKeysTrace.notePublish(
                localRows = localCompletedEntries.size,
                mergedKeys = _watchedEpisodeKeys.value.size,
                replaced = false,
                complete = rebuildComplete
            )
            return
        }

        val built = WatchedEpisodeState.buildMergedWatchedKeys(
            parentId = parentId,
            localCompletedEntries = localCompletedEntries,
            simklCompletedEpisodes = _simklWatchedEpisodes.value
        ) + mdbListWatchedEpisodes.map { (season, episode) -> "$parentId:$season:$episode" } +
            traktWatchedEpisodes.map { (season, episode) -> "$parentId:$season:$episode" } +
            bingecatWatchedEpisodes.map { (season, episode) -> "$parentId:$season:$episode" } +
            _animeWatchedEpisodes.value.map { (season, episode) -> "$parentId:$season:$episode" }

        /*
         * F2 of the CW unmark spec (2026-12-13): an episode whose remove is
         * still parked is NOT watched, whatever a leg's snapshot still says.
         *
         * The 0.9.888 paste is the case: E03-E05 were cleared, the local rows
         * were gone (`local=0`), and the page re-ticked them on reopen from the
         * legs that had not accepted the remove yet - `bingecat=5(cached)` with
         * `deleted=0 unresolved=1`. The parked entry is that leg's own record
         * that it still owes the clear, so it masks the key here until the
         * remove lands (see PendingTrackerRemovesDrain).
         */
        val builtAfterParkedRemoves = withoutParkedParked(built)

        // F2: the build can predate a local write that landed while it was
        // running, so the marks made meanwhile are unioned in, not overwritten.
        _watchedEpisodeKeys.value = WatchedKeysRebuild.merge(
            built = builtAfterParkedRemoves,
            addedInFlight = watchedKeyAddsInFlight,
            removedInFlight = watchedKeyRemovalsInFlight
        )
        watchedKeysParentId = parentId
        watchedKeysComplete = rebuildComplete
        updateBingeEstimate()
        // The paste's answer to "which leg went quiet": the counts here plus
        // the legs above are enough to tell a bare card set that came from a
        // leg that could not read from one the merge held back.
        WatchedKeysTrace.notePublish(
            localRows = localCompletedEntries.size,
            mergedKeys = _watchedEpisodeKeys.value.size,
            replaced = true,
            complete = rebuildComplete
        )
        if (watchedKeysComplete) {
            // The build has taken them in (the local slice is in `built`), so
            // they are no longer "in flight".
            watchedKeyAddsInFlight.clear()
            // A REMOVAL IS NOT TAKEN IN HERE (F1, 2026-11-12). "Every tracker
            // leg has answered" is a statement about READS, and the reads this
            // rebuild just unioned can predate the un-watch's own writes - so
            // clearing the fence on them is what put the key back: A un-watched,
            // B un-watched a moment later, and A's marker returned from a
            // snapshot that still had it. A removal is settled by its own
            // fan-out returning (settleRemovedKeys), never by a rebuild that
            // merely happened to run.
        }
    }

    /**
     * True when no tracker leg still has something to say about [parentId] -
     * because it has already answered for this show, or because it is not
     * configured at all.
     */
    /**
     * What this page knows about the title's watch history (spec 2026-11-27).
     *
     * The Detail tab's default is decided from it: a series with no history
     * opens on Details, one with any history on Episodes. Tri-state on purpose -
     * "not read yet" and "nothing watched" are different answers. Opening a
     * half-watched show on Details because a tracker has not answered is the
     * failure this rules out, and so is moving a tab the page cannot call yet.
     */
    private val _historyPresence = MutableStateFlow(DetailHistoryPresence.UNKNOWN)
    internal val historyPresence: StateFlow<DetailHistoryPresence> = _historyPresence.asStateFlow()

    /** Whether this title's LOCAL watch state has been read (spec 2026-11-27). */
    private val _watchHistoryRead = MutableStateFlow(false)

    /**
     * The persisted show-level answer for this title (spec 2026-12-02): true
     * when the cache marks it watched or partially watched, false when it holds
     * a row that marks neither, null when this profile has never statused it.
     *
     * Read beside the local history in [refreshLocalWatchState], and cleared
     * with the tracker sets when the ViewModel moves to another title.
     */
    private var cachedHistoryEvidence: Boolean? = null

    /**
     * Recomputes [historyPresence] for [parentId] after a read that could
     * change it (spec 2026-11-27, the Detail tab default).
     *
     * SOME is certain the moment any source names a watched episode, an
     * in-progress row or a resume point: one real mark is enough, and waiting
     * for the other sources would delay a tab the page already knows.
     *
     * NONE needs the local read AND every configured tracker leg to have
     * answered for this show. A tracker that has not answered is UNKNOWN, not
     * empty - answering NONE early would open a show the viewer watches
     * elsewhere on Details, which is the one case this rule must not get wrong.
     */
    private fun publishHistoryPresence(parentId: String) {
        val some =
            _resumeInfo.value?.positionMs?.let { it > 0L } == true ||
                _inProgressByStreamId.value.isNotEmpty() ||
                _completedEpisodeIds.value.isNotEmpty() ||
                _watchedEpisodeKeys.value.isNotEmpty() ||
                _simklWatchedEpisodes.value.isNotEmpty() ||
                _simklSeriesWatched.value ||
                mdbListWatchedEpisodes.isNotEmpty() ||
                traktWatchedEpisodes.isNotEmpty() ||
                bingecatWatchedEpisodes.isNotEmpty() ||
                _animeWatchedEpisodes.value.isNotEmpty()

        if (loadedDetailType == "series") {
            if (simklRepository.isConfigured() && simklRepository.hasToken()) {
                DetailPresenceTrace.ensureLeg("simkl")
            }
            if (MdbListClient.isConfigured(getApplication())) {
                DetailPresenceTrace.ensureLeg("mdblist")
            }
            if (traktRepository.isConfigured() && traktRepository.hasToken()) {
                DetailPresenceTrace.ensureLeg("trakt")
            }
            if (bingecatRepository.isReady()) {
                DetailPresenceTrace.ensureLeg("bingecat")
            }
            if (_animeIdentity.value.hasAnyId) {
                DetailPresenceTrace.ensureLeg("anime")
            }
        }
        val verdict =
            detailHistoryPresence(
                hasHistory = some,
                localRead = _watchHistoryRead.value,
                trackersComplete = trackerLegsPresenceSettled(parentId),
                cachedHistory = cachedHistoryEvidence
            )
        _historyPresence.value = verdict
        DetailPresenceTrace.noteLocal(_watchHistoryRead.value)
        DetailPresenceTrace.noteCache(cachedHistoryEvidence)
        DetailPresenceTrace.noteVerdict(verdict.name.lowercase())
    }

    /**
     * Whether every configured tracker leg has SETTLED for this show's tab
     * default (Batch A): an answered leg, a failed leg and a parked leg all
     * settle it, while the watched-keys completeness markers stay answered-only
     * so the hold-don't-drop rule for ticks is unchanged.
     */
    private fun trackerLegsPresenceSettled(parentId: String): Boolean {
        if (loadedDetailType != "series") return true
        if (
            simklRepository.isConfigured() &&
            simklRepository.hasToken() &&
            simklPresenceSettledFor != parentId
        ) {
            return false
        }
        if (
            MdbListClient.isConfigured(getApplication()) &&
            mdbListPresenceSettledFor != parentId
        ) {
            return false
        }
        if (
            traktRepository.isConfigured() &&
            traktRepository.hasToken() &&
            traktPresenceSettledFor != parentId
        ) {
            return false
        }
        if (
            bingecatRepository.isReady() &&
            bingecatPresenceSettledFor != parentId
        ) {
            return false
        }
        if (
            _animeIdentity.value.hasAnyId &&
            animePresenceSettledFor != parentId
        ) {
            return false
        }
        return true
    }

    private fun trackerLegsComplete(parentId: String): Boolean {
        if (
            simklRepository.isConfigured() &&
            simklRepository.hasToken() &&
            simklKeysReadFor != parentId
        ) {
            return false
        }
        if (
            MdbListClient.isConfigured(getApplication()) &&
            mdbListKeysReadFor != parentId
        ) {
            return false
        }
        if (
            traktRepository.isConfigured() &&
            traktRepository.hasToken() &&
            traktKeysReadFor != parentId
        ) {
            return false
        }
        // BingeCat is the fourth leg that feeds this set, and it was the one
        // leg this check did not ask (2026-12-02). The field paste showed the
        // cost: `watched: ... bingecat=no-answer | local=0 keys=8 swap=yes
        // all-legs=yes` - the leg that carries this viewer's own marks could
        // not read (a 429 park, no snapshot, a profile-scoped cache miss), the
        // merge declared itself complete, and [WatchedKeysRebuild.shouldReplace]
        // then swapped the set on screen for the one WITHOUT that leg's ticks.
        // The hold rule exists for exactly this: a leg that did not answer is
        // not an answer.
        //
        // This cannot hold a first paint: both read doors await this leg
        // before their publish (the cold load's fan-out and the revisit
        // refresh, which republishes after its reads), so requiring it only
        // stops a COMPLETE set being trimmed. The leg stamps the marker when it
        // was deliberately not launched for a title (a movie), which is the
        // "nothing to say" case the doc above describes.
        if (
            _animeIdentity.value.hasAnyId &&
            animeKeysReadFor != parentId
        ) {
            return false
        }
        return !(
            bingecatRepository.isReady() &&
                bingecatKeysReadFor != parentId
            )
    }

    /**
     * Points the three tracker legs at ONE show. They are single fields, so a
     * different title must clear them: otherwise the first publish of the new
     * page - which happens before its own tracker reads - would union another
     * show's episodes into its keys. Same title is a no-op, which is what lets
     * a return to Detail keep the complete set it already holds.
     */
    private fun adoptTrackerSetsFor(parentId: String) {
        if (trackerSetsFor == parentId) return
        trackerSetsFor = parentId
        _simklWatchedEpisodes.value = emptySet()
        mdbListWatchedEpisodes = emptySet()
        traktWatchedEpisodes = emptySet()
        bingecatWatchedEpisodes = emptySet()
        _animeWatchedEpisodes.value = emptySet()
        // F6 (spec 2026-11-27): a different title's history is a different
        // answer for the tab default - back to unknown until its own reads
        // land, so the previous show's presence cannot open this one.
        cachedHistoryEvidence = null
        _watchHistoryRead.value = false
        simklPresenceSettledFor = null
        mdbListPresenceSettledFor = null
        traktPresenceSettledFor = null
        bingecatPresenceSettledFor = null
        animePresenceSettledFor = null
        _historyPresence.value = DetailHistoryPresence.UNKNOWN
    }

    /** Wipes every per-profile latch and state when the active profile changes. */
    private fun resetDetailProfileState() {
        trackerSetsFor = null
        simklKeysReadFor = null
        mdbListKeysReadFor = null
        traktKeysReadFor = null
        bingecatKeysReadFor = null
        animeKeysReadFor = null
        simklPresenceSettledFor = null
        mdbListPresenceSettledFor = null
        traktPresenceSettledFor = null
        bingecatPresenceSettledFor = null
        animePresenceSettledFor = null
        _simklWatchedEpisodes.value = emptySet()
        _simklSeriesWatched.value = false
        mdbListWatchedEpisodes = emptySet()
        traktWatchedEpisodes = emptySet()
        bingecatWatchedEpisodes = emptySet()
        _animeWatchedEpisodes.value = emptySet()
        _watchedKeys.value = emptySet()
        _partialWatchedKeys.value = emptySet()
        _resumeInfo.value = null
        cachedHistoryEvidence = null
        _watchHistoryRead.value = false
        _historyPresence.value = DetailHistoryPresence.UNKNOWN
        _playButtonText.value = "Play"
        _playButtonResumes.value = false
        watchedKeyAddsInFlight.clear()
        watchedKeyRemovalsInFlight.clear()
        // B1/B2/B4: a profile switch takes the outgoing profile's reviews,
        // strip/grid scores and blocked flag with it; the new profile never
        // inherits them, and a kids profile retains no bundled review bodies.
        tmdbReviewsSource = emptyList()
        traktReviewsSource = emptyList()
        _allReviews.value = emptyList(); _reviewVisibleLimit.value = 60; _reviewTotalCount.value = 0; _tmdbReviewLeg.value = ReviewLegState(); _traktReviewLeg.value = ReviewLegState()
        _reviewFilteredCount.value = 0
        _reviewListPublished.value = false
        _mdbListRatings.value = null
        _tvdbScore.value = null
        _awards.value = null
        _episodeRatings.value = emptyMap()
        _episodeMalRatings.value = emptyMap()
        _ratingsSeasonEpisodes.value = emptyMap()
        _ratingsSeasonLoading.value = emptySet()
        _ratingsSeasonFailed.value = emptySet()
        _ratingsSeasonLoaded.value = emptySet()
        _ratingsSeasonEpisodesLoading.value = emptySet()
        _ratingsSeasonEpisodesFailed.value = emptySet()
        _ratingsDroppedScores.value = 0
        deferredReviewsRequested = false
        ratingsTabRequested = false
        ratingsSeasonEpisodesRequested.clear()
        _kidsBlocked.value = false
        _tmdbDetail.value = sanitizedDetailForProfile(_tmdbDetail.value)
    }

    /** Records a local mark made while a rebuild may be in flight (F2). */
    private fun noteAddedKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        watchedKeyRemovalsInFlight -= keys
        watchedKeyAddsInFlight += keys
    }

    /** Records a local un-watch made while a rebuild may be in flight (F2). */
    private fun noteRemovedKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        watchedKeyAddsInFlight -= keys
        watchedKeyRemovalsInFlight += keys
    }

    /**
     * Forgets a removal once every write it started has returned (F1,
     * 2026-11-12).
     *
     * The fence is what keeps a rebuild from resurrecting an un-watch whose
     * delete / tracker fan-out is still in flight, so it has to outlive the
     * rebuilds it fences - the field bug was exactly a rebuild that consumed it
     * while a tracker snapshot still listed the episode. It is dropped here, at
     * the end of the marking coroutine, because by then the local row is gone
     * and Simkl / MDBList / Trakt / BingeCat have all answered: a rebuild from
     * that point reads the removal, not a pre-removal snapshot.
     *
     * A re-watch of the same key already dropped it ([noteAddedKeys]), so this
     * can never un-do the viewer's newer mark.
     */
    private fun settleRemovedKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        watchedKeyRemovalsInFlight -= keys
    }

    /**
     * Drops [pairs] from every in-memory tracker slice (F1, 2026-11-12).
     *
     * The local keys were the only slice an un-watch brought in line: Simkl's
     * pairs were removed by hand while MDBList's and Trakt's kept the episode,
     * so the very next rebuild unioned it straight back as watched. All three
     * are cleaned here, together, before anything consults them.
     */
    private fun forgetTrackerPairs(pairs: Set<Pair<Int, Int>>) {
        if (pairs.isEmpty()) return
        _simklWatchedEpisodes.value = _simklWatchedEpisodes.value - pairs
        _simklSeriesWatched.value = _simklWatchedEpisodes.value.isNotEmpty()
        mdbListWatchedEpisodes = mdbListWatchedEpisodes - pairs
        traktWatchedEpisodes = traktWatchedEpisodes - pairs
        bingecatWatchedEpisodes = bingecatWatchedEpisodes - pairs
        _animeWatchedEpisodes.value = _animeWatchedEpisodes.value - pairs
    }

    /** The watched-episode keys of [episodes] in one season (F1, 2026-11-12). */
    private fun watchedKeysFor(
        parentId: String,
        season: Int,
        episodes: List<Int>
    ): Set<String> =
        episodes.mapNotNull { episode ->
            WatchedEpisodeState.buildEpisodeKey(
                parentId = parentId,
                season = season,
                episode = episode
            )
        }.toSet()

    fun load(
        type: String,
        id: String,
        initialSeason: Int? = null,
        initialMeta: Meta? = null,
        // True for a Continue Watching / Up Next deep link, which auto-plays
        // as soon as its target is ready.
        //
        // It no longer decides whether the page paints early (spec 2026-12-14,
        // F2): holding the paint back for a deep link held ITS SPLASH back, and
        // the splash was waiting on this load's tracker legs. The screen is
        // covered either way, so the page paints on the cached TMDB answer and
        // the hand-off follows. Kept as the route's own name for that launch,
        // and read by the load's diagnostics.
        isDeepLinkAutoPlay: Boolean = false
    ) {
        val normalizedType = normalizeMediaType(type)
        loadedDetailType = normalizedType
        // The active profile is part of the key: the state being reused is
        // profile-scoped (watched badges, and the Kids Mode gate that decides
        // whether the title may be open at all), so a profile switch has to
        // invalidate it instead of letting a stricter profile reuse a looser
        // one's page. Legacy/global stores (- no profile yet) share a bucket.
        val profileKey = ProfileStorage.activeProfileId(app) ?: "default"
        val detailKey = "$profileKey|$normalizedType|$id"

        /*
         * Freshness gate: a page reopened inside the window repaints from the
         * state this ViewModel already holds. The ViewModel is keyed per
         * (type, id) and outlives the composable, so that state is this
         * title's own - the wipe below is what made a revisit as slow as a
         * first visit, and it is what is skipped here.
         *
         * The local watch state is re-read (Room, no network) because
         * playback is the one thing that plausibly changed while the screen
         * was away; everything remote keeps until the window expires.
         */
        // Toggle OFF = no fetch, no row, no attribution (F2 invariant). Checked
        // on every load, including the fresh-revisit fast path, so toggling in
        // Settings takes effect on the next Detail open without a restart.
        if (!AppPreferences.getWatchProvidersEnabled(app)) {
            _watchProviders.value = null
            WatchProvidersTelemetry.noteOff()
        }

        if (isFreshDetailLoad(detailKey)) {
            Log.e(
                "KBStream",
                "detail load skipped (fresh " +
                    "${SystemClock.elapsedRealtime() - loadedDetailAtMs}ms) " +
                    "type=$normalizedType id=$id"
            )
            _tmdbDetail.value?.let { detail ->
                maybeRepairCachedGenres(
                    detail = detail,
                    normalizedType = normalizedType,
                    routeId = id,
                    fallbackName = initialMeta?.name
                        ?.takeIf { it.isNotBlank() && it.trim() != id.trim() }
                )
            }
            viewModelScope.launch {
                // Same title in practice; a no-op unless another show's page
                // was the last thing this ViewModel loaded.
                adoptTrackerSetsFor(id)
                val localCompletedEntries = refreshLocalWatchState(
                    parentId = id,
                    normalizedType = normalizedType,
                    tmdbId = _tmdbDetail.value?.id,
                    cloudResumeFallback = false
                )
                publishWatchedEpisodeKeys(id, localCompletedEntries)
                refreshPosterWatchedStatus(normalizedType)
                // Bounded tracker refresh: the reason the fast path existed
                // was to avoid the full network load, not to lie about
                // tracker state. Three guarded reads, then the merged keys
                // are rebuilt from whatever landed.
                refreshTrackerEpisodeSets(
                    parentId = id,
                    normalizedType = normalizedType,
                    tmdbId = _tmdbDetail.value?.id
                )
                publishWatchedEpisodeKeys(id, localCompletedEntries)
            }
            if (AppPreferences.getWatchProvidersEnabled(app) &&
                _watchProviders.value == null &&
                !_isSyntheticDetail.value
            ) {
                _tmdbDetail.value?.id
                    ?.takeIf { it > 0 }
                    ?.let { tmdbId ->
                        loadWatchProviders(normalizedType, tmdbId, id)
                    }
            }
            return
        }

        imdbId = id
        _kidsBlocked.value = false
        _streamRootId.value = ""
        // m6 (audit): the caller's poster/title/blurb is published only when the
        // profile has no ceiling. On a kids profile this pre-gate publish was a
        // full-width adult-poster flash on the way to the blocked state - the
        // page drew the art from `initialMeta` for as long as the load took
        // (reachable from a notification tap, where nothing had been tapped to
        // hint at what was coming). With a ceiling the page keeps its loading
        // state until the gate above has answered and a merged meta is built
        // from the result.
        val ceilingAtLoad = tmdbRepository.kidsMaxAge()
        _meta.value = initialMeta.takeIf { ceilingAtLoad == null }
        _tmdbDetail.value = null
        genreResolveGeneration += 1
        genreResolveJob?.cancel()
        detailRepairGeneration += 1
        _genreTags.value = emptyList()
        _genreSource.value = "none"
        lastGenreDetailCount = 0
        lastGenreMetaCount = 0
        // The rail belongs to the title being left, like the detail itself.
        _recommendations.value = null
        _screensaverSimilar.value = emptyList()
        _isSyntheticDetail.value = false
        lastDetailSource = "none"
        lastDetailCompleteness = null
        recordDetailTagsDiagnostics()
        _airDateCorrections.value = AirDateCorrections.NONE
        _episodes.value = emptyList()
        _tvdbBingeLabel.value = null
        // The scores belong to the titles being left, like the rail does.
        _episodeRatings.value = emptyMap()
        _episodeMalRatings.value = emptyMap()
        _ratingsSeasonEpisodes.value = emptyMap()
        _ratingsSeasonLoading.value = emptySet()
        _ratingsSeasonFailed.value = emptySet()
        _ratingsSeasonLoaded.value = emptySet()
        _ratingsSeasonEpisodesLoading.value = emptySet()
        _ratingsSeasonEpisodesFailed.value = emptySet()
        _ratingsDroppedScores.value = 0
        ratingsSeasonEpisodesRequested.clear()
        ratingsTabRequested = false
        _episodeError.value = null
        _episodeListingState.value = null
        _episodeRequestedSeason.value = initialSeason
        _episodeLoadTrigger.value = null
        _episodesLoading.value = false
        episodeLoadOwner.reset()
        episodeLoadJob?.cancel()
        episodeLoadJob = null
        episodeRetryJob?.cancel()
        episodeRetryJob = null
        pendingEpisodeSeason = initialSeason
        pendingEpisodeTrigger = if (initialSeason != null) {
            EpisodeLoadTrigger.DETAIL_ARRIVAL
        } else {
            null
        }
        _inProgressByStreamId.value = emptyMap()
        // Stop the previous title's progress observer with the state it was
        // feeding; a new one starts once this load knows the id twins.
        watchProgressJob?.cancel()
        latestEpisodeSeasonRequest = initialSeason
        _collection.value = null
        _watchProviders.value = null
        // Ratings the last visit fetched are painted on the FIRST frame, not
        // after this load's own round trip (spec 2026-12-06, see
        // [MdbListRatingsCache]). The fetch below still runs and replaces them,
        // so this is a paint cache and a stale figure lasts one request at most.
        // Gated exactly like the caller's meta above: a kids profile keeps the
        // loading state until its ceiling has answered, and must not be handed a
        // rating from a page it may be about to block.
        _mdbListRatings.value = if (ceilingAtLoad == null) {
            MdbListRatingsCache.lookup(id, normalizedType)
        } else {
            null
        }
        _awards.value = null
        // Both review sources belong to the title being left: a new load must
        // not let the previous title's Trakt comments merge into this one's
        // first publish (spec 2026-11-22, F1).
        tmdbReviewsSource = emptyList()
        traktReviewsSource = emptyList()
        deferredReviewsRequested = false
        ReviewsTrace.beginLoad()
        // The watched-episode legs and their merge belong to the title being
        // loaded for the same reason the review legs do.
        WatchedKeysTrace.beginLoad()
        DetailPresenceTrace.beginLoad()
        _allReviews.value = emptyList(); _reviewVisibleLimit.value = 60; _reviewTotalCount.value = 0; _tmdbReviewLeg.value = ReviewLegState(); _traktReviewLeg.value = ReviewLegState()
        _reviewFilteredCount.value = 0
        _reviewListPublished.value = false
        _simklSeriesWatched.value = false
        _simklPageUrl.value = null
        _resolvedPosterIds.value = emptyMap()
        _targetEpisode.value = null
        _loadedSeason.value = null
        _playButtonText.value = "Play"
        _playButtonResumes.value = false
        _selectedPersonDetail.value = null
        _selectedPersonLoading.value = false
        _selectedPersonError.value = null

        viewModelScope.launch {
            // Timed for the diagnostics perf block. "The detail screen
            // sometimes takes a while" is otherwise only a feeling, and the
            // numbers are what turn it into a phase worth fixing.
            val loadStartedAt = SystemClock.elapsedRealtime()
            // F1 (spec 2026-11-15): first paint, beside `detail.load`. The
            // existing figure times the WHOLE load - refine tail, Simkl, tracker
            // sets and episode orders included - so a 2.5s open reads the same
            // whether the page appeared in 200ms and then filled in, or sat on
            // its loading card for the lot. This is the moment the loading card
            // comes down (the best proxy a ViewModel has for "the viewer can see
            // the title"), recorded once per load, and the tail is measured as
            // whatever is left after it.
            var firstPaintAt = -1L
            detailFirstPaintAtMs = -1L
            fun markFirstPaint() {
                if (firstPaintAt >= 0) return
                firstPaintAt = SystemClock.elapsedRealtime() - loadStartedAt
                detailFirstPaintAtMs = SystemClock.elapsedRealtime()
                PerfTrace.record(
                    "detail.firstPaint",
                    firstPaintAt,
                    ok = _error.value == null
                )
            }
            _isLoading.value = true
            _error.value = null

            try {
                fun buildMergedMeta(
                    tmdbDetail: TmdbDetail?,
                    addonMeta: Meta?,
                    initialMeta: Meta?
                ): Meta {
                    val tmdbMeta = tmdbDetail?.let { detail ->
                        Meta(
                            id = id,
                            type = normalizedType,
                            name = detail.name ?: detail.title ?: id,
                            poster = detail.posterPath?.let { TmdbRepository.POSTER_BASE + it },
                            background = detail.backdropPath?.let { TmdbRepository.BACKDROP_BASE + it },
                            logo = null,
                            description = detail.overview,
                            releaseInfo = if (normalizedType == "series") {
                                detail.firstAirDate?.takeIf { it.isNotBlank() }?.take(4)
                            } else {
                                detail.releaseDate?.takeIf { it.isNotBlank() }?.take(4)
                            },
                            // Deliberately no imdbRating here. TMDB's vote_average is
                            // not an IMDb score, and the meta line renders this field as
                            // "IMDb x.x" — which then disagreed with the MDBList IMDb
                            // chip on the same screen. A real IMDb rating only ever comes
                            // from the add-on meta (see the merge below); TMDB's own
                            // score is already shown as its own chip in the RATINGS
                            // strip.
                            runtime = if (normalizedType == "series") {
                                detail.episodeRunTime.firstOrNull()?.toString()
                            } else {
                                detail.runtime?.toString()
                            },
                            language = detail.originalLanguage,
                            country = detail.originCountries.firstOrNull(),
                            awards = detail.awards,
                            website = null,
                            genres = detail.genres.map { it.name },
                            cast = detail.credits?.cast?.map { it.name },
                            director = detail.credits?.crew
                                ?.filter { it.job.equals("Director", ignoreCase = true) }
                                ?.map { it.name },
                            videos = detail.videos?.results?.map { video ->
                                VideoEntry(
                                    id = video.key,
                                    title = video.name,
                                    description = video.site,
                                    thumbnail = video.thumbnail
                                )
                            }
                        )
                    }

                    val releaseFromAddon = addonMeta?.releaseInfo?.takeIf { it.isNotBlank() }
                    val releaseFromTmdb = tmdbMeta?.releaseInfo?.takeIf { it.isNotBlank() }

                    return Meta(
                        id = id,
                        type = normalizedType,
                        name = tmdbMeta?.name ?: addonMeta?.name ?: initialMeta?.name ?: id,
                        poster = tmdbMeta?.poster ?: addonMeta?.poster ?: initialMeta?.poster,
                        background = tmdbMeta?.background ?: addonMeta?.background ?: initialMeta?.background,
                        logo = addonMeta?.logo ?: initialMeta?.logo,
                        description = tmdbMeta?.description ?: addonMeta?.description ?: initialMeta?.description,
                        releaseInfo = releaseFromAddon ?: releaseFromTmdb,
                        // The meta add-on's rating is the only genuine IMDb figure in
                        // this merge; initialMeta is the poster/blurb the caller passed
                        // in and carries no rating.
                        imdbRating = addonMeta?.imdbRating ?: initialMeta?.imdbRating,
                        runtime = tmdbMeta?.runtime ?: addonMeta?.runtime,
                        language = tmdbMeta?.language ?: addonMeta?.language,
                        country = tmdbMeta?.country ?: addonMeta?.country,
                        awards = tmdbMeta?.awards ?: addonMeta?.awards,
                        website = addonMeta?.website ?: initialMeta?.website,
                        genres = tmdbMeta?.genres?.takeIf { it.isNotEmpty() }
                            ?: addonMeta?.genres?.takeIf { it.isNotEmpty() }
                            ?: initialMeta?.genres,
                        cast = tmdbMeta?.cast?.takeIf { it.isNotEmpty() }
                            ?: addonMeta?.cast?.takeIf { it.isNotEmpty() }
                            ?: initialMeta?.cast,
                        director = tmdbMeta?.director?.takeIf { it.isNotEmpty() }
                            ?: addonMeta?.director?.takeIf { it.isNotEmpty() }
                            ?: initialMeta?.director,
                        videos = tmdbMeta?.videos?.takeIf { it.isNotEmpty() }
                            ?: addonMeta?.videos?.takeIf { it.isNotEmpty() }
                            ?: initialMeta?.videos
                    )
                }

                mediaType = normalizedType
                Log.e(
                    "KBStream",
                    "detail load start type=$normalizedType id=$id " +
                        "initialSeason=$initialSeason deepLink=$isDeepLinkAutoPlay"
                )

                val addonsDeferred = async {
                    val startedAt = SystemClock.elapsedRealtime()
                    val addons = addonManager.getEnabledAddons()
                    PerfTrace.record(
                        "detail.addons",
                        SystemClock.elapsedRealtime() - startedAt,
                        ok = true
                    )
                    addons
                }
                // Cached (12h memory / 30d disk), like every other screen's
                // TMDB fetch. This call was UNCACHED, so a revisit after the
                // 60s freshness window redid the whole TMDB round-trip - and
                // for an "tt..." id that is the extra find-then-detail hop -
                // before the spinner could come down. The freshness gate only
                // ever spared a reopen inside its own minute; the cache is what
                // makes later revisits instant too.
                var tmdbAnswerSource = "none"
                var tmdbAnswerCompleteness: DetailCompleteness? = null
                val tmdbDeferred = async {
                    val fetchStartedAt = SystemClock.elapsedRealtime()
                    val fetched = runCatchingCancellable {
                        // full = true: THIS is the screen that reads the bulk
                        // (cast, trailer, keywords, reviews), and the object
                        // published to _tmdbDetail is what every one of those
                        // surfaces draws from.
                        // fallbackName is the one recovery a wrong catalog id
                        // has: when TMDB knows this id only under the OTHER
                        // type (PAW Patrol's tt3121722 is the Dino Movie's),
                        // the repository re-finds the title by name and
                        // resolves the right id. initialMeta is the name this
                        // screen was opened with; the add-on meta has not been
                        // fetched yet. The != id guard keeps a raw id from
                        // being searched for as if it were a title.
                        tmdbRepository.fetchEnrichedMetaCached(
                            id,
                            normalizedType,
                            full = true,
                            fallbackName = initialMeta?.name
                                ?.takeIf { it.isNotBlank() && it.trim() != id.trim() },
                            onSource = { source -> tmdbAnswerSource = source },
                            onCompleteness = { completeness ->
                                tmdbAnswerCompleteness = completeness
                            }
                        )
                    }
                    val tmdbFetchMs = SystemClock.elapsedRealtime() - fetchStartedAt
                    // F1's dominant leg, timed where it happens: a memory hit is
                    // a millisecond, a disk row is a JSON parse, and a network
                    // fetch is the only one that can be seconds. The cache's own
                    // counters (TmdbRepository.cacheStats) say which it was.
                    PerfTrace.record(
                        "detail.tmdb",
                        tmdbFetchMs,
                        ok = fetched.getOrNull() != null
                    )
                    fetched
                }

                // 1. Await structural and history components first so watched data is guaranteed ready
                val tmdbDetailResult = tmdbDeferred.await()
                lastDetailSource =
                    if (tmdbDetailResult.getOrNull() != null) tmdbAnswerSource else "none"
                lastDetailCompleteness =
                    if (tmdbDetailResult.getOrNull() != null) {
                        tmdbAnswerCompleteness
                    } else {
                        null
                    }

                // Paint first, refine second: publish the TMDB detail the
                // moment it lands so the hero/poster/overview render
                // immediately, instead of waiting for the Simkl round-trip
                // and the serial addon-meta probes below. Watched badges and
                // the resume row merge in afterwards when those resolve —
                // they write to their own state flows, so nothing is lost.
                tmdbDetailResult.onSuccess { earlyDetail ->
                    if (
                        earlyDetail != null &&
                        _tmdbDetail.value == null &&
                        ceilingAtLoad == null
                    ) {
                        val safeEarly = sanitizedDetailForProfile(earlyDetail) ?: earlyDetail
                        _tmdbDetail.value = safeEarly
                        EpisodePanelStore.publishDetail(id, safeEarly)
                    }
                }
                recordDetailTagsDiagnostics()

                // The id this title's stream requests will be named by. Fired
                // BESIDE the early paint, never in front of it: the lookup is
                // TMDB's external-ids endpoint (memory- and disk-cached, so it
                // is free after the first open) and first paint may not wait on
                // it. It publishes only while this load is still the one on
                // screen, or a slow answer for a title the viewer has already
                // left would rename the next title's requests.
                val streamRootRouteId = id
                viewModelScope.launch {
                    val root = tmdbRepository.streamRootIdFor(
                        streamRootRouteId,
                        tmdbDetailResult.getOrNull()?.id,
                        normalizedType
                    )
                    if (imdbId == streamRootRouteId) {
                        _streamRootId.value = root
                    }
                }

                // Second-source air dates, fired right behind the early
                // publish so the lookup can never sit in front of first
                // paint. It lands whenever it lands: episodes already on
                // screen are re-dated when it arrives.
                if (normalizedType == "series") {
                    val airDateParentId = id
                    viewModelScope.launch {
                        loadAirDateCorrections(airDateParentId)
                    }
                }

                // Kids Mode gate: once the TMDB detail (with US
                // certifications) is in hand, a kids profile may not open a
                // title rated above its ceiling.
                //
                // C6 (audit 2026-10-18): this used to read `ceiling != null &&
                // gatedDetail != null`, and that second term was a hole big
                // enough to walk a kid through - a title TMDB has no record for
                // (an add-on-only entry) has no certification, so the gate was
                // skipped ENTIRELY and the page drew the full poster, overview,
                // episode list and trailer button for a title the lists had
                // only kept because of the known-unknown rule. The rating is now
                // read through the same rule as everywhere else, with null for
                // a title that has no certification to read: strict ceilings
                // (PG/G) DROP it, and PG-13 keeps it - which is that ceiling's
                // documented unrated pass, made explicit here instead of
                // arriving as a skipped check.
                val ceiling = tmdbRepository.kidsMaxAge()
                val gatedDetail = tmdbDetailResult.getOrNull()
                if (ceiling != null) {
                    val isSeriesType = normalizedType == "series"
                    val tmdbCert = gatedDetail?.certificationUsOnly(
                        isMovie = !isSeriesType,
                        region = AppRegion.selected(app)
                    )
                    // F7 (spec 2026-12-14): TVDB's content rating fills the
                    // kids gate when TMDB/BingeCat have none, and the strictest
                    // known rating wins. Lazy: only a kids profile asks.
                    val tvdbRating = runCatching {
                        gatedDetail?.id?.takeIf { it > 0 }?.let { tmdbId ->
                            TvdbExtrasRepository.kidsRating(
                                app,
                                normalizedType,
                                tmdbId
                            )
                        }
                    }.getOrNull()
                    val effectiveCert = tvdbStrictestRating(
                        tmdbCert,
                        listOfNotNull(
                            tvdbRating?.rating?.takeIf { it.isNotBlank() }?.let {
                                TvdbContentRating(country = "usa", rating = it)
                            }
                        )
                    )?.rating ?: tmdbCert
                    if (!KidsMode.allowed(ceiling, effectiveCert)) {
                        _kidsBlocked.value = true
                        clearKidsBlockedRatingsSurface()
                        _meta.value = null
                        _tmdbDetail.value = null
                        lastDetailSource = "none"
                        lastDetailCompleteness = null
                        recordDetailTagsDiagnostics()
                        _recommendations.value = null
                        _screensaverSimilar.value = emptyList()
                        _error.value = app.getString(R.string.detail_kids_blocked)
                        Log.i(
                            "KBStream",
                            "detail blocked by kids mode type=$normalizedType id=$id"
                        )
                        return@launch
                    }
                }

                // Paint first, refine second: TMDB has already answered, so
                // publish a meta built from it and bring the spinner down NOW,
                // without waiting for the Simkl/MDBList round-trips or the
                // add-on meta probes below. The add-on meta still refines the
                // page when it lands (logo, IMDb rating, extra art). Skipped
                // for a synthetic addon-videos detail (TMDB had no record).
                val earlyTmdbDetail = tmdbDetailResult.getOrNull()
                if (earlyTmdbDetail != null && !_isSyntheticDetail.value) {
                    if (_meta.value == null) {
                        _meta.value = buildMergedMeta(
                            tmdbDetail = earlyTmdbDetail,
                            addonMeta = null,
                            initialMeta = initialMeta
                        )
                    }
                    refreshGenreTags(earlyTmdbDetail, _meta.value)
                    // F2 (spec 2026-12-14): a deep-link auto-play open paints
                    // here too. It used to be excluded on the reasoning that
                    // its loading splash covered this page and the player
                    // replaced it "the moment metadata lands" - but the
                    // hand-off that replaces the splash returns early while
                    // `isLoading` is true, so holding the paint back made the
                    // SPLASH wait for the whole load. That is the field paste:
                    // `detailload: bingecat=158277ms firstPaint=82404ms
                    // load=82404ms` - first paint equal to the whole load - and
                    // the third press only showed art because by then the page
                    // had loaded. Painting here hands the player its target as
                    // soon as TMDB answers; the legs below refine the page
                    // underneath it, and the splash the viewer is looking at
                    // has its own art read (MainActivity, F1).
                    _isLoading.value = false
                    markFirstPaint()
                }

                // MDBList ratings: fire EARLY, not buried behind the Simkl
                // round-trip and the add-on meta probes below. The row
                // renders as soon as its own fetch answers; a blank IMDb id
                // (TMDB-only titles) retries via the enrich pass once the
                // external-ids lookup resolves.
                fetchMdbListRatings(normalizedType)

                // OMDB awards: fired EARLY and concurrently, exactly like the
                // ratings above, and never awaited by this load. The fact row
                // recomposes when the answer lands, so a slow, absent or
                // keyless OMDB leaves the screen looking exactly as it does
                // today and can never delay the TMDB detail paint.
                fetchAwards(normalizedType)

                // The tracker legs are per show: clear another title's before
                // anything publishes, so this page's first keys cannot carry
                // its episodes.
                adoptTrackerSetsFor(id)

                // Local watch state for this title (resume row, per-episode
                // in-progress map, completed ids) plus the Simkl/MDBList cloud
                // fallbacks for the resume row. Read through the shared reader
                // because the freshness gate's fast path re-runs exactly this
                // half of the load and nothing else.
                val localCompletedEntries = refreshLocalWatchState(
                    parentId = id,
                    normalizedType = normalizedType,
                    tmdbId = tmdbDetailResult.getOrNull()?.id,
                    cloudResumeFallback = true
                )

                // 2. Fetch Simkl watch states utilizing the resolved TMDB show ID safely.
                //
                // A failed read KEEPS the set already held instead of emptying
                // it (spec 2026-11-12, F1). This used to be
                // `.getOrDefault(emptySet())`: one timed-out call on the way
                // back from the player replaced a fully watched show's set with
                // nothing, the merge then published the local slice only, and
                // the screen showed "only the last season ticked" until some
                // later entry read Simkl successfully again - which is exactly
                // the report, down to the self-correction. adoptTrackerSetsFor
                // above is what makes the held set safe to keep: it belongs to
                // this show.
                // All four tracker reads are independent: Simkl's watched
                // episodes, Simkl's attribution ids, MDBList and Trakt. They
                // used to be awaited one after another, so a page's badges and
                // episode start waited for the SUM of four network round trips.
                // Launch them together and only then apply the results in the
                // original order - every assignment runs on the same UI
                // dispatcher, so the "a failure keeps the held set" rule is
                // unchanged.
                //
                // F2 (spec 2026-12-14): the legs are LAUNCHED, not awaited.
                // They used to sit in front of steps 3-5 - the merged keys, the
                // episode start and the season resolution - so a BingeCat walk
                // that took 158 s (the 11:08 paste) held the page's own episode
                // list, and with it the deep-link hand-off, behind four tracker
                // queries that only draw ticks. The paint is already up by now
                // (see the early publish above); the legs refine the page when
                // they answer, exactly as the freshness gate's bounded refresh
                // does.
                //
                // The exception handler is the load's old catch: a leg that
                // throws can no longer abort a load that has already painted,
                // so it is logged and the page keeps the ticks it had.
                viewModelScope.launch(trackerLegFailure) {
                    val simklWatched = if (
                        normalizedType == "series" &&
                        simklRepository.isConfigured() &&
                        simklRepository.hasToken()
                    ) {
                        val tmdbShowId = tmdbDetailResult.getOrNull()?.id
                        async {
                            val started = SystemClock.elapsedRealtime()
                            val result = runCatchingCancellable {
                                simklRepository.getWatchedEpisodesForShowByImdb(
                                    imdbId = id,
                                    tmdbId = tmdbShowId
                                )
                            }
                            result to (SystemClock.elapsedRealtime() - started)
                        }
                    } else {
                        null
                    }

                    val simklIds = if (
                        normalizedType == "series" &&
                        simklRepository.isConfigured() &&
                        simklRepository.hasToken()
                    ) {
                        val tmdbShowId = tmdbDetailResult.getOrNull()?.id
                        async {
                            runCatchingCancellable {
                                simklRepository.getShowIdsByImdb(imdbId = id, tmdbId = tmdbShowId)
                            }.getOrNull()
                        }
                    } else {
                        null
                    }

                    val mdbListWatched = if (
                        normalizedType == "series" &&
                        MdbListClient.isConfigured(getApplication())
                    ) {
                        val showKeys = localHistoryParentIds(id)
                        async {
                            runCatchingCancellable {
                                MdbListClient.watchedEpisodesForShow(
                                    context = getApplication(),
                                    showKeys = showKeys
                                )
                            }
                        }
                    } else {
                        null
                    }

                    val traktWatched = if (
                        normalizedType == "series" &&
                        traktRepository.isConfigured() &&
                        traktRepository.hasToken()
                    ) {
                        val showKeys = localHistoryParentIds(id)
                        async {
                            runCatchingCancellable {
                                traktRepository.watchedEpisodesForShow(showKeys = showKeys)
                            }
                        }
                    } else {
                        null
                    }

                    // BingeCat's watched episodes, launched with the others so
                    // the page's ticks do not wait on a fifth round trip after
                    // them (spec 2026-11-29, audit G9 F1).
                    val bingecatWatched = if (
                        normalizedType == "series" &&
                        bingecatRepository.isReady()
                    ) {
                        async {
                            val started = SystemClock.elapsedRealtime()
                            val result = runCatchingCancellable {
                                readBingeCatWatchedEpisodes(id)
                            }
                            result to (SystemClock.elapsedRealtime() - started)
                        }
                    } else {
                        null
                    }

                    // Every leg applies the moment it answers, not in a fixed
                    // await order: a slow Simkl read must not hold ticks that
                    // Trakt or MDBList already returned. Each apply still
                    // preserves the hold-don't-drop and unmark rules through
                    // the leg's own answer and read marker.
                    val simklApply = simklWatched?.let { leg ->
                        async {
                            val (read, elapsedMs) = leg.await()
                            read.fold(
                                onSuccess = { episodes -> applySimklLeg(id, episodes) },
                                onFailure = { error -> applySimklLeg(id, null, error) }
                            )
                            PerfTrace.record("detail.simkl", elapsedMs, ok = read.isSuccess)
                        }
                    }
                    if (simklWatched == null) {
                        _simklWatchedEpisodes.value = emptySet()
                        _simklSeriesWatched.value = false
                    }

                    // The attribution link for this screen, from the same cached
                    // body: Simkl's rules want the Simkl page for the exact title
                    // their data is showing on, and a series this account has no
                    // Simkl record for has nothing to point at.
                    val simklUrl = simklIds?.let { ids -> async { ids.await() } }

                    // MDBList watched episodes for this show, merged alongside
                    // the Simkl set so episode badges reflect both trackers.
                    // Failed reads keep the previous set (the apply helper).
                    val mdbListApply = mdbListWatched?.let { leg ->
                        async {
                            leg.await().fold(
                                onSuccess = { episodes -> applyMdbListLeg(id, episodes) },
                                onFailure = { error -> applyMdbListLeg(id, null, error) }
                            )
                        }
                    }
                    if (mdbListWatched == null) {
                        mdbListWatchedEpisodes = emptySet()
                    }

                    val traktApply = traktWatched?.let { leg ->
                        async {
                            leg.await().fold(
                                onSuccess = { episodes -> applyTraktLeg(id, episodes) },
                                onFailure = { error -> applyTraktLeg(id, null, error) }
                            )
                        }
                    }
                    if (traktWatched == null) {
                        traktWatchedEpisodes = emptySet()
                    }

                    val bingecatApply = bingecatWatched?.let { leg ->
                        async {
                            val (read, elapsedMs) = leg.await()
                            read.fold(
                                onSuccess = { episodes -> applyBingeCatLeg(id, episodes) },
                                onFailure = { error -> applyBingeCatLeg(id, null, error) }
                            )
                            PerfTrace.record("detail.bingecat", elapsedMs, ok = read.isSuccess)
                        }
                    }
                    if (bingecatWatched == null) {
                        bingecatWatchedEpisodes = emptySet()
                        // Not launched for this title (a movie, or BingeCat not
                        // ready), so it has nothing to say and
                        // [trackerLegsComplete] must not wait on it.
                        bingecatKeysReadFor = id
                    }

                    val attributedIds = simklUrl?.await()
                    _simklPageUrl.value = simklItemUrl(
                        mediaType = "series",
                        simklId = attributedIds?.simkl,
                        slug = attributedIds?.slug
                    )
                    listOfNotNull(simklApply, mdbListApply, traktApply, bingecatApply)
                        .awaitAll()

                    // F2: the legs have now answered (or failed), so the ticks
                    // they carry merge into the keys already on screen. Step 3
                    // below published them while the legs were still out, and
                    // the HOLD rule deliberately would not swap an incomplete
                    // rebuild in - this is the publish that completes it. Only
                    // for the title this page is still showing: a read that
                    // outlived its load must not touch the next title's keys.
                    if (imdbId == id) {
                        publishWatchedEpisodeKeys(id, localCompletedEntries)
                    }
                }

                // 3. Build merged keys *before* evaluating target episodes or seasons
                publishWatchedEpisodeKeys(id, localCompletedEntries)

                // 3b. Episodes start HERE, not behind the add-on probes.
                //
                // The 14:29 paste on 0.9.405: `detailload: addons=0ms tmdb=31ms
                // firstPaint=32ms simkl=1ms load=3479ms tail=3447ms` - the page
                // was up in 32 ms and the episode row sat empty for the other
                // 3.4 s, while `http.addon.penguplay=2253ms` ran as one of the
                // META PROBES this load awaits below. The episode list needs
                // none of those: its inputs are the TMDB season list, the local
                // watch state, the resume row and the tracker sets, and every
                // one of them is in hand at step 3. Starting it here takes the
                // probes off its critical path - the row fills ~2 s sooner on a
                // show whose add-ons are slow - and the probes still refine the
                // page when they answer.
                //
                // The SYNTHETIC case is deliberately not here: a title with no
                // TMDB record builds its episodes out of the add-on meta's
                // videos, so it cannot start until the probe below has answered
                // (see step 5).
                if (normalizedType == "series" && tmdbDetailResult.getOrNull() != null) {
                    autoLoadRelevantSeason(
                        detail = tmdbDetailResult.getOrNull(),
                        localCompletedEntries = localCompletedEntries,
                        initialSeason = initialSeason
                    )
                }

                // 4. Handle Meta addon loading asynchronously in background
                val addons = addonsDeferred.await()

// Probe order: addons whose manifest idPrefixes match this id first
// (a TVDB addon for "tvdb:...", a Cinemeta-style IMDB addon for "tt..."),
// then legacy manifests that declare no prefixes, then declared-but-
// non-matching addons as a last resort. Prevents an IMDB-only addon from
// winning the probe race for TVDB-sourced titles and vice versa.
val metaAddons = addonManager.orderMetaAddonsForId(addons, id, normalizedType)

Log.e(
    "KBStream",
    "detail meta: type=$normalizedType id=$id candidates=${metaAddons.map { it.name }}"
)

var resolvedMeta: Meta? = null
var lastMetaError: Throwable? = null

// Every candidate is probed CONCURRENTLY and the results are then considered
// in preference order, so the winner is still the best-ranked add-on that
// answered. The wait used to be `awaitAll()` - the slowest single probe - even
// after a higher-ranked add-on had already answered, so every lower-ranked
// probe (or its full timeout) still held the load tail. Now the loop stops at
// the first answer and cancels the probes below it. Each call keeps its own
// timeout, and withTimeoutOrNull sits INSIDE runCatching so a timeout's own
// cancellation turns into a null response here instead of escaping this scope
// as a cancellation of the whole load.
val probeResults = coroutineScope {
    val probeGate = Semaphore(META_PROBE_MAX_CONCURRENT)
    val probes = metaAddons.map { metaAddon ->
        metaAddon to async {
            probeGate.withPermit {
                val baseUrl = metaAddon.manifestUrl.substringBeforeLast("/manifest.json")
                val result = runCatchingCancellable {
                    withTimeoutOrNull(META_PROBE_CALL_TIMEOUT_MS) {
                        repository.getMeta(baseUrl, normalizedType, id)
                    }
                }
                Triple(metaAddon, result.getOrNull(), result.exceptionOrNull())
            }
        }
    }
    val considered = mutableListOf<
        Triple<com.kennyb1201.kbstream.data.addon.InstalledAddon, Meta?, Throwable?>
        >()
    for ((_, probe) in probes) {
        val outcome = probe.await()
        considered += outcome
        if (outcome.second != null) break
    }
    probes.forEach { (_, probe) -> probe.cancel() }
    considered
}

for ((metaAddon, response, error) in probeResults) {
    if (response != null) {
        resolvedMeta = response
        Log.e(
            "KBStream",
            "detail meta resolved addon=${metaAddon.name} id=$id"
        )
        break
    } else if (error != null) {
        lastMetaError = error
        Log.e(
            "KBStream",
            "detail meta failed addon=${metaAddon.name} id=$id",
            error
        )
    } else {
        Log.e(
            "KBStream",
            "detail meta empty or timed out addon=${metaAddon.name} id=$id"
        )
    }
}

    if (resolvedMeta != null) {
        val savedMeta = initialMeta
        _meta.value = buildMergedMeta(
            tmdbDetail = tmdbDetailResult.getOrNull(),
            addonMeta = resolvedMeta,
            initialMeta = savedMeta
        )
    } else {
        val fallbackDetail = tmdbDetailResult.getOrNull()

        if (fallbackDetail != null) {
            _meta.value = buildMergedMeta(
                tmdbDetail = fallbackDetail,
                addonMeta = null,
                initialMeta = initialMeta
            )
        } else if (initialMeta != null) {
            _meta.value = initialMeta
        }

        Log.e(
            "KBStream",
            "detail meta unresolved type=$normalizedType id=$id",
            lastMetaError
        )

        if (_meta.value == null) {
            _error.value = app.getString(R.string.detail_load_unavailable)
        }
    }

    refreshGenreTags(_tmdbDetail.value, _meta.value)

    // TVDB / anime fallback: when TMDB has no record for this id (find
    // returned nothing) but the addon meta carries the Stremio-standard
    // Meta.videos episode list, synthesize a minimal TmdbDetail stand-in
    // from it. The existing season/episode pipeline (autoLoadRelevantSeason,
    // season picker, episode browser, watch markers) then works unchanged
    // for titles TMDB does not know; loadEpisodesForSeason checks the
    // synthetic flag and serves addon videos instead of calling TMDB.
    if (tmdbDetailResult.getOrNull() == null && normalizedType == "series") {
        // A video numbered 0 is not an episode - see EpisodeNumbering.
        // Left in, a whole season list built this way read "EPISODE 0" with
        // no title and no still, which is what prompted the report.
        val addonVideos = _meta.value?.videos.orEmpty()
            .filter {
                it.season != null &&
                    namedEpisodeNumber(it.episode) != null
            }
        if (addonVideos.isNotEmpty()) {
            val seasons = addonVideos
                .mapNotNull { it.season }
                .distinct()
                .sorted()
            // A synthetic detail has no recommendations at all: clear the rail
            // so the previous title's list cannot stand in for this one.
            _recommendations.value = null
            _screensaverSimilar.value = emptyList()
            _tmdbDetail.value = TmdbDetail(
                id = -1,
                name = _meta.value?.name,
                overview = _meta.value?.description,
                seasons = seasons.map { seasonNum ->
                    TmdbSeasonSummary(
                        seasonNumber = seasonNum,
                        name = "Season $seasonNum",
                        episodeCount = addonVideos.count { it.season == seasonNum }
                    )
                }
            )
            EpisodePanelStore.publishDetail(id, _tmdbDetail.value)
            _isSyntheticDetail.value = true
            lastDetailSource = "none"
            lastDetailCompleteness = null
            recordDetailTagsDiagnostics()
            Log.e(
                "KBStream",
                "detail meta: synthesized seasons from addon videos " +
                    "id=$id seasons=${seasons.size}"
            )
        }
    }

                tmdbDetailResult.onSuccess { rawDetail ->
                    val fetchedDetail = if (
                        rawDetail != null &&
                        rawDetail.id > 0 &&
                        TmdbLanguage.railLanguageTag() != null &&
                        rawDetail.videos?.results.isNullOrEmpty()
                    ) {
                        val englishVideos = tmdbRepository.videosFor(
                            rawDetail.id,
                            normalizedType
                        )
                        rawDetail.copy(videos = TmdbVideos(results = englishVideos))
                    } else {
                        rawDetail
                    }
                    val detail = sanitizedDetailForProfile(fetchedDetail)
                    if (_isSyntheticDetail.value) {
                        // A synthetic addon-videos detail is already in place
                        // (TMDB had no match); never clobber it with a null.
                        refreshGenreTags(_tmdbDetail.value, _meta.value)
                        recordDetailTagsDiagnostics()
                        return@onSuccess
                    }

                    // "More Like This" trimming, three filters composed.
                    // Unscripted formats (talk / news / reality / soap) are
                    // always dropped — a nightly talk show is not "more like
                    // this" for a scripted series — unless this title is
                    // itself unscripted. Then Kids Mode drops recs rated
                    // above the active profile's ceiling (no-op otherwise),
                    // then the app-wide digital-release filter trims movies
                    // not yet available at home when the Settings toggle is
                    // on. Recs inherit this screen's media type.
                    val parentIsUnscripted =
                        detail?.genres?.any { it.id in UNSCRIPTED_TV_GENRES } == true

                    val shownRecommendations =
                        if (
                            detail != null &&
                            detail.recommendations?.results.orEmpty().isNotEmpty()
                        ) {
                            detail.recommendations?.copy(
                                results = trimRecommendations(
                                    items = detail.recommendations?.results.orEmpty(),
                                    parentIsUnscripted = parentIsUnscripted,
                                    type = normalizedType
                                )
                            )
                        } else {
                            detail?.recommendations
                        }

                    // One whole-detail publish (perf spec 2026-11-22, item 7b):
                    // the trimmed rail rides its own flow, so cast, media,
                    // seasons, keywords and the meta line are not invalidated by
                    // a change to one rail.
                    _tmdbDetail.value = detail
                    EpisodePanelStore.publishDetail(id, detail)
                    refreshGenreTags(detail, _meta.value)
                    recordDetailTagsDiagnostics()
                    _recommendations.value = shownRecommendations
                    if (
                        detail != null &&
                        fetchedDetail != null &&
                        detail.id > 0 &&
                        !_isSyntheticDetail.value &&
                        (tmdbAnswerSource == "disk" ||
                            (tmdbAnswerSource == "mem" && normalizedType == "series"))
                    ) {
                        revalidateCachedDetail(detailKey, id, normalizedType, fetchedDetail)
                    }
                    // Watch providers ride their own lazy per-title request
                    // after the page paints. Add-on-only/synthetic details have
                    // no TMDB id, so they never attempt a lookup.
                    if (detail != null && detail.id > 0 && !_isSyntheticDetail.value) {
                        if (AppPreferences.getWatchProvidersEnabled(app)) {
                            loadWatchProviders(normalizedType, detail.id, id)
                        } else {
                            _watchProviders.value = null
                            WatchProvidersTelemetry.noteOff()
                        }
                    }
                    // F7-F21: the extended record gap-fills the Detail (series
                    // and movies), lazy and cached; never blocks first paint.
                    if (detail != null) loadTvdbExtras(detail, normalizedType)
                    // The alternate-order row, once the page is up: its whole
                    // worth is "this show has more than one numbering", and a
                    // show with one must not pay for the question.
                    loadEpisodeOrders()
                    Log.e(
                        "KBStream",
                        "tmdbDetail populated type=$normalizedType id=${detail?.id} " +
                            "genres=${detail?.genres?.size} keywords=${detail?.keywords?.list()?.size} " +
                            "cast=${detail?.credits?.cast?.size} crew=${detail?.credits?.crew?.size} " +
                            "companies=${detail?.productionCompanies?.size} " +
                            "reviews=${detail?.reviews?.results?.size} " +
                            "recs=${detail?.recommendations?.results?.size} " +
                            "recsShown=${shownRecommendations?.results?.size} " +
                            // Whether TMDB returned any video at all decides
                            // whether the trailer button can exist; logging it
                            // separates "no video on TMDB" from "we hid it".
                            "videos=${detail?.videos?.results?.size}"
                    )
                    // "More Like This", from the shared recommendation blend.
                    //
                    // The trimmed list set above is now the FALLBACK: it paints
                    // the rail at once and stays exactly where it is if the
                    // blend answers nothing, so a thin TMDB payload never
                    // leaves the rail empty. The blend itself runs after the
                    // page is up, so the header, the episodes, the people and
                    // the collection never wait for it.
                    //
                    // Franchise is deliberately OFF here: the Collections rail
                    // sits directly above this one and already carries the
                    // saga, so a franchise tier in More Like This would repeat
                    // the same posters a rail higher up.
                    val blendSeed = detail ?: return@onSuccess
                    maybeRepairCachedGenres(
                        detail = blendSeed,
                        normalizedType = normalizedType,
                        routeId = id,
                        fallbackName = initialMeta?.name
                            ?.takeIf { it.isNotBlank() && it.trim() != id.trim() }
                    )
                    viewModelScope.launch {
                        // The profile's affinities for this rail, gathered
                        // lazily and off the page's critical path (the blend
                        // runs here precisely because nothing above waits for
                        // it). Null when this profile has no signals at all.
                        val profile = runCatchingCancellable {
                            TasteProfileStore.current(app, tmdbRepository)
                        }.getOrNull()
                        val blended = runCatchingCancellable {
                            buildRecommendationBlend(
                                BlendParams(
                                    context = app,
                                    repo = tmdbRepository,
                                    detail = blendSeed,
                                    mediaType = normalizedType,
                                    seedName = blendSeed.title
                                        ?: blendSeed.name.orEmpty(),
                                    pickCount = MLT_PICK_COUNT,
                                    includeFranchise = false,
                                    watchedMode = BlendWatchedMode.DEMOTE,
                                    browseLanguage = AppLanguage.browseFilter(app),
                                    // The profile's taste signals, so a title
                                    // this viewer thumbed down is not served
                                    // back to them on this rail. Local and
                                    // profile-scoped, read here rather than
                                    // pushed in.
                                    taste = TasteSignals.snapshot(app),
                                    // The affinities the signals imply, so this
                                    // rail leans toward what this profile
                                    // actually likes beyond the seed itself.
                                    profile = profile
                                )
                            )
                        }.getOrNull().orEmpty()
                        if (blended.isEmpty()) return@launch

                        // The children's ceiling and the digital-release filter
                        // are this screen's own rules, applied ONCE to the
                        // whole blend - the same two rules the trimming above
                        // applied to the recommendations list, not a per-tier
                        // copy of them.
                        var items = blended.map { pick ->
                            TmdbRecommendationItem(
                                id = pick.tmdbId,
                                title = pick.name.takeIf { pick.type != "series" },
                                name = pick.name.takeIf { pick.type == "series" },
                                posterPath = pick.posterPath,
                                backdropPath = pick.backdropPath,
                                overview = pick.overview,
                                releaseDate = pick.releaseDate,
                                firstAirDate = pick.firstAirDate,
                                voteAverage = pick.voteAverage,
                                genreIds = pick.genreIds,
                                originalLanguage = pick.originalLanguage,
                                reason = pick.reason?.render(app)
                            )
                        }
                        if (tmdbRepository.kidsMaxAge() != null) {
                            items = tmdbRepository.kidsFilter(items) {
                                it.id to normalizedType
                            }
                        }
                        if (tmdbRepository.isDigitalFilterEnabled()) {
                            items = tmdbRepository.filterByHomeAvailability(items) {
                                it.id to normalizedType
                            }
                        }
                        val hiddenKeys = HiddenTitles.keys(app)
                        items = items.filterNot { item ->
                            HiddenTitles.hides(
                                hiddenKeys,
                                normalizedType,
                                item.title ?: item.name,
                                null,
                                "tmdb:${item.id}",
                                item.id.toString()
                            )
                        }
                        AppLanguage.browseFilter(app)?.let { onlyLanguage ->
                            items = items.filter {
                                it.originalLanguage.equals(onlyLanguage, ignoreCase = true)
                            }
                        }
                        // A load the viewer has already left (or a newer one
                        // for another title) owns the page now: an answer that
                        // lands late must not repaint it.
                        if (detailKey != loadedDetailKey) return@launch
                        val current = _tmdbDetail.value ?: return@launch
                        if (current.id != blendSeed.id) return@launch
                        if (items.isEmpty()) return@launch
                        // The rail only (perf spec 2026-11-22, item 7a): the
                        // blend used to copy the whole detail to swap this list,
                        // re-running every `remember(tmdbDetail)` on the page.
                        val baseRecommendations =
                            _recommendations.value
                                ?: current.recommendations
                                ?: TmdbRecommendations()
                        _recommendations.value = baseRecommendations.copy(results = items)
                        // The rail's badge set was built against the list this
                        // just replaced, so the blend's own picks - backfilled
                        // similar titles included - came up with neither the
                        // checkmark nor the eye. Re-run the refresh against the
                        // list now on screen; it is the cached, no-extra-
                        // network pass, and it re-resolves only what the first
                        // one already asked for.
                        refreshPosterWatchedStatus(normalizedType)
                        Log.e(
                            "KBStream",
                            "recs blend type=$normalizedType id=${blendSeed.id} " +
                                "picks=${items.size} franchise=off"
                        )
                    }

                    // The screensaver's fallback rung, after the page is up and
                    // only with the overlay switched on (spec 2026-11-30,
                    // screensaver rotation F5). A late answer for a title the
                    // viewer has left is dropped by the same key guard the
                    // blend uses, so it cannot repaint another page's pool.
                    viewModelScope.launch {
                        if (!AppPreferences.getScreensaverEnabled(app)) return@launch
                        val seed = detail ?: return@launch
                        val similar = loadScreensaverSimilar(
                            tmdbId = seed.id,
                            parentIsUnscripted = parentIsUnscripted,
                            type = normalizedType
                        )
                        if (similar.isEmpty()) return@launch
                        if (detailKey != loadedDetailKey) return@launch
                        if (_tmdbDetail.value?.id != seed.id) return@launch
                        _screensaverSimilar.value = similar
                    }

                    val collectionId = detail?.belongsToCollection?.id
                    // The collection row is the only thing this call feeds,
                    // and nothing else on the load path reads it - so it runs
                    // in the background instead of holding the spinner for
                    // another round trip. The poster-watched refresh DOES read
                    // the collection's parts, so it moves in here behind it
                    // rather than being left behind to race it.
                    viewModelScope.launch {
                        if (collectionId != null) {
                            runCatchingCancellable { tmdbRepository.getCollection(collectionId) }
                                .onSuccess { collection ->
                                    val loaded = collection ?: return@onSuccess
                                    val hiddenKeys = HiddenTitles.keys(app)
                                    val onlyLanguage = AppLanguage.browseFilter(app)
                                    var parts = loaded.parts.filter { part ->
                                        val title = part.title ?: part.name.orEmpty()
                                        val hidden = HiddenTitles.hides(
                                            hiddenKeys,
                                            "movie",
                                            title,
                                            part.releaseDate?.take(4)?.toIntOrNull(),
                                            "tmdb:${part.id}",
                                            part.id.toString()
                                        )
                                        val languageOk = onlyLanguage == null ||
                                            part.originalLanguage.equals(
                                                onlyLanguage,
                                                ignoreCase = true
                                            )
                                        !hidden && languageOk
                                    }
                                    if (tmdbRepository.kidsMaxAge() != null) {
                                        parts = tmdbRepository.kidsFilter(parts) {
                                            it.id to "movie"
                                        }
                                    }
                                    _collection.value = loaded.copy(parts = parts)
                                }
                        }
                        refreshPosterWatchedStatus(normalizedType)
                    }
                }

                // 5. The synthetic fallback only. A TMDB-backed series already
                // started at step 3b, on the strength of the season list it had
                // then; this path is the one that could not - TMDB has no record
                // for the id, so the episode list comes from the add-on meta's
                // videos, which the probe above has now resolved into
                // `_isSyntheticDetail` + `_meta.videos`.
                if (normalizedType == "series" && tmdbDetailResult.getOrNull() == null) {
                    autoLoadRelevantSeason(
                        detail = _tmdbDetail.value,
                        localCompletedEntries = localCompletedEntries,
                        initialSeason = initialSeason
                    )
                }
                
            } catch (e: kotlinx.coroutines.CancellationException) {
                // A load the user navigated away from is canceled, not
                // failed: rethrow rather than putting an error on a screen
                // nobody is looking at.
                throw e
            } catch (e: Exception) {
                _error.value = e.message?.takeIf { it.isNotBlank() }?.let { reason ->
                    app.getString(R.string.detail_load_failed, reason)
                } ?: app.getString(R.string.detail_load_failed_plain)
                Log.e("KBStream", "detail load failed", e)
            } finally {
                _isLoading.value = false
                // A load that never reached the early paint (no TMDB record, a
                // kids block, a failure) still stops being a spinner here, so
                // this is the fallback first paint - and the only one on those
                // paths.
                markFirstPaint()
                // Hand the state to the freshness gate - but only if this load
                // produced a usable page. A failed one has to retry, and the
                // kids-mode block deliberately empties the detail.
                loadedDetailKey = if (_error.value == null) detailKey else null
                loadedDetailAtMs = SystemClock.elapsedRealtime()
                loadedDetailLanguage = TmdbLanguage.cacheTag()
                loadedDetailRegion = tmdbRepository.currentRegion()
                loadedDetailCeiling = tmdbRepository.kidsMaxAge()
                val loadTotalMs = SystemClock.elapsedRealtime() - loadStartedAt
                PerfTrace.record(
                    label = "detail.load",
                    ms = loadTotalMs,
                    ok = _error.value == null
                )
                // What the page spent AFTER it was visible: episodes, tracker
                // sets, episode orders, Simkl, the hero art. F1's second half -
                // "the page feels slow after it paints" - is this number, and
                // it is the only one that can say whether the tail or the paint
                // is the thing to fix.
                if (firstPaintAt >= 0) {
                    PerfTrace.record(
                        "detail.tail",
                        loadTotalMs - firstPaintAt,
                        ok = _error.value == null
                    )
                }
                Log.e("KBStream", "detail load finished type=$type id=$id")
            }
        }
    }

    /**
     * Lazy watch-provider lookup. Gate checked here again so a toggle flipped
     * off after the Detail load started can never paint the cluster; the
     * repository caches per (type, id, region) and rides the shared TMDB 429
     * park.
     */
    private fun loadWatchProviders(
        mediaType: String,
        tmdbId: Int,
        loadId: String
    ) {
        if (tmdbId <= 0) return
        if (!AppPreferences.getWatchProvidersEnabled(app)) {
            _watchProviders.value = null
            WatchProvidersTelemetry.noteOff()
            return
        }
        viewModelScope.launch {
            val result = runCatchingCancellable {
                tmdbRepository.watchProviders(mediaType, tmdbId)
            }.getOrNull()
            if (imdbId != loadId) return@launch
            if (!AppPreferences.getWatchProvidersEnabled(app)) {
                _watchProviders.value = null
                WatchProvidersTelemetry.noteOff()
                return@launch
            }
            _watchProviders.value = result
        }
    }

    /**
     * MDBList ratings (IMDb / TMDB / Rotten Tomatoes / Metacritic / Trakt /
     * Letterboxd / MyAnimeList). Key comes from the Settings screen (stored
     * in prefs) first, falling back to the MDBLIST_API_KEY BuildConfig
     * field; blank in both = feature silently off. IMDb id: addon meta ids
     * are already tt-id based for movies/series; for TMDB-only ids fall back
     * to the external_ids lookup.
     */
    /** MDBList ratings + the full review list (see [DetailRatingEnrichment]). */
    private fun fetchMdbListRatings(normalizedType: String) =
        DetailRatingEnrichment.ratings(this, normalizedType)

    /** OMDB awards text (display-only; see [awards]). */
    private fun fetchAwards(normalizedType: String) =
        DetailRatingEnrichment.awards(this, normalizedType)

    private fun fetchExtraReviews(normalizedType: String) =
        DetailRatingEnrichment.extraReviews(this, normalizedType)

    /** Trakt comments, merged into the same review rail as TMDB's. */
    private fun fetchTraktComments(normalizedType: String) =
        DetailRatingEnrichment.traktComments(this, normalizedType)

    internal fun setMdbListRatings(value: MdbListRatings?) {
        if (_kidsBlocked.value) return
        _mdbListRatings.value = value
    }

    internal fun setAwards(value: String?) {
        if (_kidsBlocked.value) return
        _awards.value = value
    }

    /** B4: a kids-blocked page keeps no strip, grid scores or review bodies. */
    private fun clearKidsBlockedRatingsSurface() {
        _mdbListRatings.value = null
        _tvdbScore.value = null
        _awards.value = null
        tmdbReviewsSource = emptyList()
        traktReviewsSource = emptyList()
        _allReviews.value = emptyList(); _reviewVisibleLimit.value = 60; _reviewTotalCount.value = 0; _tmdbReviewLeg.value = ReviewLegState(); _traktReviewLeg.value = ReviewLegState()
        _reviewFilteredCount.value = 0
        _reviewListPublished.value = false
        _episodeRatings.value = emptyMap()
        _episodeMalRatings.value = emptyMap()
        _ratingsSeasonEpisodes.value = emptyMap()
        _ratingsSeasonLoading.value = emptySet()
        _ratingsSeasonFailed.value = emptySet()
        _ratingsSeasonLoaded.value = emptySet()
        _ratingsSeasonEpisodesLoading.value = emptySet()
        _ratingsSeasonEpisodesFailed.value = emptySet()
        _ratingsDroppedScores.value = 0
        ratingsSeasonEpisodesRequested.clear()
        ratingsTabRequested = false
    }

    /**
     * The rail's two sources, kept apart so arrival order cannot decide the
     * result (spec 2026-11-22, F1).
     *
     * They used to publish with different semantics - TMDB REPLACED
     * `_allReviews`, Trakt appended to it - so a Trakt-first open had its
     * comments wiped by the TMDB publish that landed after it. Both legs now
     * record their own list and one publish combines them, TMDB first.
     *
     * Plain vars are safe: every write happens on the main dispatcher, from the
     * legs' own `viewModelScope` launches.
     */
    private var tmdbReviewsSource: List<TmdbReview> = emptyList()
    private var traktReviewsSource: List<TmdbReview> = emptyList()

    /** G2: load-more keeps the labelled English fallback language. */
    internal fun tmdbReviewsEnglishFallbackActive(): Boolean =
        tmdbReviewsSource.any { it.language.equals("en", ignoreCase = true) } ||
            _tmdbDetail.value?.reviews?.results.orEmpty()
                .any { it.language.equals("en", ignoreCase = true) }
    private var loadedDetailType: String = "movie"
    private var deferredReviewsRequested: Boolean = false
    private var tmdbReviewsTotalKnown: Int? = null
    private var tmdbReviewsPagesLoaded: Int = 1
    private var tmdbReviewsTotalPages: Int = 1

    /** Reviews + Trakt comments are fetched when the Reviews tab first opens. */
    fun loadDeferredReviews() {
        if (kidsCeiling.value != null || _kidsBlocked.value) return
        if (!deferredReviewsRequested) {
            deferredReviewsRequested = true
            fetchExtraReviews(loadedDetailType)
            fetchTraktComments(loadedDetailType)
            return
        }
        // D2: failed legs re-fire on tab re-entry regardless of the revisit
        // gate; loaded legs are not re-fetched.
        if (_tmdbReviewLeg.value.failed) fetchExtraReviews(loadedDetailType)
        if (_traktReviewLeg.value.failed) fetchTraktComments(loadedDetailType)
    }

    /** D2: explicit retry from the failed rail state. */
    fun retryReviews() {
        if (kidsCeiling.value != null || _kidsBlocked.value) return
        if (_tmdbReviewLeg.value.failed || !_tmdbReviewLeg.value.loaded) {
            _tmdbReviewLeg.value = ReviewLegState(loading = true)
            fetchExtraReviews(loadedDetailType)
        }
        if (_traktReviewLeg.value.failed || !_traktReviewLeg.value.loaded) {
            _traktReviewLeg.value = ReviewLegState(loading = true)
            fetchTraktComments(loadedDetailType)
        }
    }

    internal fun tmdbReviewLoading() {
        _tmdbReviewLeg.value = _tmdbReviewLeg.value.copy(loading = true, failed = false)
    }

    internal fun tmdbReviewLoaded(empty: Boolean = false) {
        _tmdbReviewLeg.value = ReviewLegState(loading = false, loaded = true, failed = false)
    }

    internal fun tmdbReviewFailed() {
        _tmdbReviewLeg.value = _tmdbReviewLeg.value.copy(loading = false, failed = true)
    }

    internal fun traktReviewLoading() {
        _traktReviewLeg.value = _traktReviewLeg.value.copy(loading = true, failed = false)
    }

    internal fun traktReviewLoaded() {
        _traktReviewLeg.value = ReviewLegState(loading = false, loaded = true, failed = false)
    }

    internal fun traktReviewFailed() {
        _traktReviewLeg.value = _traktReviewLeg.value.copy(loading = false, failed = true)
    }

    /** A2: re-reads the English-only toggle when the screen resumes. */
    fun refreshReviewLanguageFence() {
        val enabled = AppPreferences.getBrowseEnglishOnly(app)
        if (enabled != reviewEnglishOnlySeen) {
            reviewEnglishOnlySeen = enabled
            publishReviews()
        }
    }

    /** D1: the sort control changes order without dropping loaded pages. */
    fun setReviewSort(sort: ReviewSort) {
        if (_reviewSort.value == sort) return
        _reviewSort.value = sort
        publishReviews()
    }

    /** D1: load-more advances the TMDB cursor and the visible window. */
    fun loadMoreReviews() {
        val limit = _reviewVisibleLimit.value + REVIEW_PAGE_SIZE
        _reviewVisibleLimit.value = limit
        if (tmdbReviewsPagesLoaded < tmdbReviewsTotalPages) {
            DetailRatingEnrichment.moreReviews(this, loadedDetailType, tmdbReviewsPagesLoaded + 1)
        }
    }

    /** D2: true only when every leg loaded and every loaded leg is empty. */
    fun reviewsSettledEmpty(): Boolean =
        _tmdbReviewLeg.value.loaded && !_tmdbReviewLeg.value.failed &&
            _traktReviewLeg.value.loaded && !_traktReviewLeg.value.failed &&
            _allReviews.value.isEmpty()

    /** The TMDB leg published: its pages, or the bundled page when it has none. */
    internal fun setAllReviews(value: List<TmdbReview>, totalResults: Int? = null) {
        if (_kidsBlocked.value || kidsCeiling.value != null) {
            tmdbReviewsSource = emptyList()
            publishReviews()
            return
        }
        tmdbReviewsSource = value
        if (totalResults != null) tmdbReviewsTotalKnown = totalResults
        tmdbReviewLoaded(empty = value.isEmpty())
        publishReviews()
        ReviewsTrace.noteTmdb(value.size)
    }

    internal fun setTmdbReviewPageInfo(page: Int, totalPages: Int, totalResults: Int?) {
        tmdbReviewsPagesLoaded = maxOf(tmdbReviewsPagesLoaded, page)
        tmdbReviewsTotalPages = maxOf(tmdbReviewsTotalPages, totalPages)
        if (totalResults != null) tmdbReviewsTotalKnown = totalResults
    }

    internal fun appendTmdbReviews(extra: List<TmdbReview>) {
        if (_kidsBlocked.value || kidsCeiling.value != null) return
        if (extra.isEmpty()) return
        tmdbReviewsSource = (tmdbReviewsSource + extra).distinctBy { it.id }
        tmdbReviewLoaded(empty = tmdbReviewsSource.isEmpty())
        publishReviews()
    }

    /**
     * The Trakt leg published its comments.
     *
     * Still named for the rail it merges INTO rather than for a write to the
     * flow: it must never replace the TMDB pages, whichever leg answered
     * first. It replaces only the PREVIOUS Trakt answer, so a retry of the same
     * load cannot double the row.
     */
    internal fun addAllReviews(extra: List<TmdbReview>) {
        if (_kidsBlocked.value || kidsCeiling.value != null) {
            traktReviewsSource = emptyList()
            publishReviews()
            return
        }
        traktReviewsSource = extra
        traktReviewLoaded()
        publishReviews()
        ReviewsTrace.noteTrakt(extra.size)
    }

    /**
     * The viewer's own review, posted and shown before the server answers again
     * (spec 2026-11-29, E2 step 1).
     *
     * PREPENDS rather than replaces: the row has to join the Trakt source the
     * read leg already filled, or pressing Post would wipe every other Trakt
     * comment until the re-read lands ([addAllReviews] is the wrong door - it
     * assigns the slot). It still publishes through [publishReviews], the rail's
     * only writer, so TMDB's reviews stay ahead of it.
     *
     * The id is the server's own (`"trakt:<id>"`), so the re-read that follows
     * de-dupes this row against its server copy instead of doubling it. It is
     * de-duped here too, so a second prepend of the same comment cannot stack.
     */
    internal fun prependTraktReview(review: TmdbReview) {
        if (_kidsBlocked.value || kidsCeiling.value != null) {
            traktReviewsSource = emptyList()
            publishReviews()
            return
        }
        val own = review.copy(
            own = true,
            sources = (review.sources + "Trakt").distinct()
        )
        traktReviewsSource = (listOf(own) + traktReviewsSource).distinctBy { it.id }
        publishReviews()
        ReviewsTrace.noteTrakt(traktReviewsSource.size)
    }

    /**
     * The rail's ONLY writer: TMDB's reviews first, Trakt's comments after,
     * de-duped by id (see [mergeReviewSources]).
     *
     * The bundled page is the TMDB fallback while the paginated read has not
     * published yet, so a Trakt-first answer never shows the rail as
     * Trakt-only.
     */
    private fun publishReviews() {
        if (_kidsBlocked.value || kidsCeiling.value != null) {
            _allReviews.value = emptyList(); _reviewVisibleLimit.value = 60; _reviewTotalCount.value = 0; _tmdbReviewLeg.value = ReviewLegState(); _traktReviewLeg.value = ReviewLegState()
            _reviewTotalCount.value = 0
            _reviewFilteredCount.value = 0
            _reviewListPublished.value = true
            return
        }
        val bundled = _tmdbDetail.value?.reviews?.results.orEmpty()
        val rawTmdb = tmdbReviewsSource.ifEmpty { bundled }
        val rawTrakt = traktReviewsSource
        val targetLanguage = ReviewLanguageRules.targetLanguage(
            AppPreferences.getAppLanguage(app)
        )
        val englishOnly = AppPreferences.getBrowseEnglishOnly(app)
        reviewEnglishOnlySeen = englishOnly
        val tmdbFilter = ReviewLanguageRules.filterReviews(
            rawTmdb,
            targetLanguage,
            englishOnly
        )
        val traktFilter = ReviewLanguageRules.filterReviews(
            rawTrakt,
            targetLanguage,
            englishOnly
        )
        val merged = ReviewRailRules.mergeReviews(
            tmdb = tmdbFilter.kept,
            trakt = traktFilter.kept,
            sort = _reviewSort.value
        )
        _allReviews.value = merged
        val knownTotal = tmdbReviewsTotalKnown
        val estimated = if (knownTotal != null) {
            maxOf(0, knownTotal - tmdbReviewsSource.size) +
                (if (tmdbReviewsSource.isNotEmpty()) merged.size else 0) +
                if (tmdbReviewsSource.isEmpty()) traktFilter.kept.size else 0
        } else {
            merged.size
        }
        _reviewTotalCount.value = maxOf(merged.size, estimated)
        val filteredCount = tmdbFilter.filteredCount + traktFilter.filteredCount
        _reviewFilteredCount.value = filteredCount
        _reviewListPublished.value = true
        ReviewsTrace.noteLanguageFence(
            language = TmdbLanguage.reviewLanguage(),
            targetLanguage = targetLanguage,
            englishOnly = englishOnly,
            filtered = filteredCount
        )
        ReviewsTrace.noteLegCounts(
            tmdbPre = rawTmdb.size,
            tmdbPost = tmdbFilter.kept.size,
            traktPre = rawTrakt.size,
            traktPost = traktFilter.kept.size
        )
    }

    /**
     * The Trakt leg answered nothing, and why - the other half of F3.
     *
     * A silent empty is indistinguishable from a leg that never ran in every
     * paste taken before this existed. Reasons are short tokens, never text.
     */
    internal fun noteTraktReviewsEmpty(reason: String) {
        ReviewsTrace.noteTraktEmpty(reason)
    }

    private fun autoLoadRelevantSeason(
        detail: TmdbDetail?,
        localCompletedEntries: List<WatchHistoryEntity>,
        initialSeason: Int?
    ) {
        if (detail == null) return

        val allSeasons = detail.seasons
            ?.mapNotNull { it.seasonNumber }
            ?.distinct()
            ?.sorted()
            .orEmpty()

        if (allSeasons.isEmpty()) {
            // The detail arrived without seasons: stop the requested loading
            // state and let the seasons-empty placeholder offer RETRY, instead
            // of parking forever on an empty list.
            episodeLoadOwner.settleAwaitingDetailWithoutSeasons()
            episodeLoadJob?.cancel()
            episodeLoadJob = null
            _episodesLoading.value = false
            pendingEpisodeSeason = null
            pendingEpisodeTrigger = null
            return
        }
        val seasons = allSeasons.filter { it > 0 }.ifEmpty { allSeasons }

        val pendingTarget = pendingEpisodeSeason?.takeIf { it in allSeasons || it == 0 }
        val pendingT = pendingEpisodeTrigger
        val resumeSeason = _resumeInfo.value?.season?.takeIf { it > 0 && it in seasons }
        val targetSeason = when {
            pendingTarget != null -> pendingTarget
            initialSeason != null && (initialSeason in seasons || initialSeason == 0) -> initialSeason
            resumeSeason != null -> resumeSeason
            else -> {
                val latestLocal = localCompletedEntries
                    .mapNotNull { entry ->
                        val s = entry.season
                        val ep = entry.episode
                        if (s != null && ep != null && s in seasons) s to ep else null
                    }
                    .maxWithOrNull(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })
                    ?.first

                val latestSimkl = _simklWatchedEpisodes.value
                    .filter { it.first in seasons }
                    .maxWithOrNull(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })
                    ?.first

                // No history at all: the show's FIRST season, so the screen
                // opens on S1E1 rather than on whatever TMDB happened to list
                // first (its seasons array is not sorted by contract).
                val latestWatched =
                    listOfNotNull(latestLocal, latestSimkl).maxOrNull() ?: seasons.min()

                advancePastWatchedSeasons(
                    startSeason = latestWatched,
                    seasons = seasons
                )
            }
        }

        // This was previously computed and discarded - nothing ever told the
        // UI or the episodes list which season to actually load. Without this
        // call, episodes only ever loaded once something else (e.g. the
        // screen's own season-selection effect) independently decided on a
        // season, which is why episodes could show empty until the user
        // manually switched seasons.
        val trigger = pendingT ?: EpisodeLoadTrigger.DETAIL_ARRIVAL
        pendingEpisodeSeason = null
        pendingEpisodeTrigger = null
        requestEpisodes(targetSeason, trigger)
    }

    /**
     * Picks the season to open, from the season the history points at. The rule
     * itself — leave a season only once it is FINISHED — lives in
     * [DetailSeasonTarget], where it can be tested without a repository or a
     * running coroutine; this supplies it with the live watched state.
     */
    private fun advancePastWatchedSeasons(
        startSeason: Int,
        seasons: List<Int>
    ): Int {
        val completedIds = _completedEpisodeIds.value
        val watchedKeys = _watchedEpisodeKeys.value

        fun isWatched(season: Int, episode: Int): Boolean =
            computeEpisodeWatched(
                parentId = imdbId,
                season = season,
                episode = episode,
                episodeStreamId = null,
                completedIds = completedIds,
                watchedKeys = watchedKeys
            )

        fun isSeasonReleased(season: Int): Boolean {
            val detail = _tmdbDetail.value
            val premiere = detail?.seasons
                ?.firstOrNull { it.seasonNumber == season }
                ?.airDate
                ?: return true
            val seasonDate = runCatching { java.time.LocalDate.parse(premiere) }
                .getOrNull()
                ?: return true

            // TMDB's per-season air_date can lag behind the show's own
            // next_episode_to_air (American Horror Story: 13 carried Oct 1
            // while the pointer said Sep 25 - the date the Home Upcoming rail
            // showed). Believe whichever is earlier, which can only make a
            // season count as released, never the reverse.
            val pointerDate = detail.nextEpisodeToAir
                ?.takeIf { it.seasonNumber == season }
                ?.airDate
                ?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
            val effective = when {
                pointerDate != null && pointerDate.isBefore(seasonDate) -> pointerDate
                else -> seasonDate
            }

            return !effective.isAfter(java.time.LocalDate.now())
        }

        fun seasonEpisodeNumbers(season: Int): List<Int> {
            val summary = _tmdbDetail.value?.seasons
                ?.firstOrNull { it.seasonNumber == season }
                ?: return emptyList()
            val count = summary.episodeCount ?: return emptyList()
            return if (count > 0) (1..count).toList() else emptyList()
        }

        return DetailSeasonTarget.pick(
            startSeason = startSeason,
            seasons = seasons,
            episodeNumbers = { season -> seasonEpisodeNumbers(season) },
            isWatched = { season, episode -> isWatched(season, episode) },
            isReleased = { season -> isSeasonReleased(season) }
        )
    }

    /**
     * Simkl playback fallback for the Detail screen.
     *
     * The resume row above only reflects LOCAL watch history. When progress
     * lives in a Simkl cloud playback session instead (paused mid-episode on
     * this or another device), synthesize a display-only history row from it
     * so the UI lights up RESUME + progress bar + position. Estimated
     * position = progress% x episode runtime (Simkl exposes only a
     * percentage). Never written back to the local database.
     */
    /** Tracker playback-resume rows (see [DetailPlaybackResume]). */
    private suspend fun simklPlaybackResumeFor(
        id: String,
        type: String,
        tmdbId: Int?
    ): WatchHistoryEntity? = DetailPlaybackResume.simkl(this, id, type, tmdbId)

    private suspend fun mdbListPlaybackResumeFor(
        id: String,
        type: String,
        tmdbId: Int?
    ): WatchHistoryEntity? = DetailPlaybackResume.mdbList(this, id, type, tmdbId)

    private suspend fun traktPlaybackResumeFor(
        id: String,
        type: String,
        tmdbId: Int?
    ): WatchHistoryEntity? = DetailPlaybackResume.trakt(this, id, type, tmdbId)

    /**
     * Asks TVDB which orders this show has and refreshes a chosen one's join.
     *
     * Lazy by construction: it runs when a Detail page for a TV show has painted,
     * never for a movie, never on a library sweep, and never twice for the same
     * show while its answers are cached. A failure leaves the picker empty and
     * the screens exactly as they were.
     */
    /**
     * The three filters "More Like This" composes, in the order the rail has
     * always applied them: genre (unscripted formats), the active profile's
     * kids ceiling (cached certification lookups; a no-op with no ceiling), and
     * the digital-release filter when the Settings toggle is on.
     *
     * Shared with the screensaver's fallback rung (spec 2026-11-30, F5): a pool
     * built from `/similar` must obey exactly what the rail obeys, or a kids
     * profile could be shown a slide the rail would never draw.
     */
    private suspend fun trimRecommendations(
        items: List<TmdbRecommendationItem>,
        parentIsUnscripted: Boolean,
        type: String
    ): List<TmdbRecommendationItem> {
        var recs = items.filter { keepRecommendedGenre(it.genreIds, parentIsUnscripted) }
        if (tmdbRepository.kidsMaxAge() != null) {
            recs = tmdbRepository.kidsFilter(recs) { it.id to type }
        }
        if (tmdbRepository.isDigitalFilterEnabled()) {
            recs = tmdbRepository.filterByHomeAvailability(recs) { it.id to type }
        }
        val hiddenKeys = HiddenTitles.keys(app)
        recs = recs.filterNot { item ->
            HiddenTitles.hides(
                hiddenKeys,
                type,
                item.title ?: item.name,
                (item.releaseDate ?: item.firstAirDate)?.take(4)?.toIntOrNull(),
                "tmdb:${item.id}",
                item.id.toString()
            )
        }
        AppLanguage.browseFilter(app)?.let { onlyLanguage ->
            recs = recs.filter {
                it.originalLanguage.equals(onlyLanguage, ignoreCase = true)
            }
        }
        return recs
    }

    /**
     * TMDB's `/similar` list over [DETAIL_SCREENSAVER_SIMILAR_PAGES] pages, as
     * the screensaver pool's fallback rung (spec 2026-11-30, screensaver
     * rotation F5).
     *
     * Deliberately a different list from the rail's `recommendations`: on titles
     * whose recommendation blob is thin it is what still fills the row (the
     * blend's own fill-only tier), so it is a genuine second rung rather than a
     * copy of the same titles. Deduped by TMDB id; a failed or empty page ends
     * the read rather than costing another request.
     */
    private suspend fun loadScreensaverSimilar(
        tmdbId: Int,
        parentIsUnscripted: Boolean,
        type: String
    ): List<TmdbRecommendationItem> {
        val seen = LinkedHashMap<Int, TmdbRecommendationItem>()
        for (page in 1..DETAIL_SCREENSAVER_SIMILAR_PAGES) {
            val answer = tmdbRepository.getSimilar(tmdbId, type, page) ?: break
            if (answer.results.isEmpty()) break
            answer.results.forEach { item -> seen.putIfAbsent(item.id, item) }
        }
        if (seen.isEmpty()) return emptyList()
        return trimRecommendations(seen.values.toList(), parentIsUnscripted, type)
    }

    /** F20: refreshes the labelled season runtime estimate. */
    private fun updateBingeEstimate() {
        val episodes = _episodes.value
        if (episodes.isEmpty()) {
            _tvdbBingeLabel.value = null
            return
        }
        val season = _loadedSeason.value ?: 0
        val completed = _completedEpisodeIds.value
        val keys = _watchedEpisodeKeys.value
        val rows = episodes.map { episode ->
            TvdbBingeEpisode(
                runtimeMinutes = episode.runtimeMinutes,
                watched = computeEpisodeWatched(
                    parentId = imdbId,
                    season = season,
                    episode = episode.episodeNumber,
                    episodeStreamId = episode.streamId,
                    completedIds = completed,
                    watchedKeys = keys
                )
            )
        }
        _tvdbBingeLabel.value = tvdbBingeLabelFor(rows)
    }

    /**
     * F7-F21: fetches the extended TVDB record and gap-fills the Detail title
     * model in place (copy), keeping every existing TMDB value.
     */
    /**
     * Batch B: resolve genre names to real TMDB ids off the paint path. The
     * generation guard drops an answer for a title the viewer already left.
     */
    private fun refreshGenreTags(detail: TmdbDetail?, meta: Meta?) {
        val detailGenres = detail?.genres.orEmpty()
        val metaGenres = meta?.genres.orEmpty()
        val detailInputCount = detailGenres.count { it.name.isNotBlank() }
        val metaInputCount = metaGenres.count { it.isNotBlank() }
        if (detailGenres.isEmpty() && metaGenres.isEmpty()) {
            genreResolveGeneration += 1
            genreResolveJob?.cancel()
            if (_genreTags.value.isEmpty()) {
                _genreSource.value = "none"
                lastGenreDetailCount = 0
                lastGenreMetaCount = 0
            }
            recordDetailTagsDiagnostics()
            return
        }
        val generation = ++genreResolveGeneration
        genreResolveJob?.cancel()
        val immediate = DetailGenreResolver.immediateResolution(detailGenres, metaGenres)
        if (immediate.tags.isNotEmpty()) {
            publishGenreTags(immediate, detailInputCount, metaInputCount)
        }
        // Positive TMDB ids are already clickable: no vocabulary leg needed.
        if (DetailGenreResolver.positiveTags(detailGenres) != null) return
        genreResolveJob = viewModelScope.launch {
            val resolved = withTimeoutOrNull(GENRE_VOCABULARY_TIMEOUT_MS) {
                runCatchingCancellable {
                    tmdbRepository.resolveDetailGenres(detailGenres, metaGenres)
                }.getOrNull()
            } ?: return@launch
            if (generation != genreResolveGeneration) return@launch
            publishGenreTags(resolved, detailInputCount, metaInputCount)
        }
    }

    private fun publishGenreTags(
        candidate: DetailGenreResolution,
        detailInputCount: Int,
        metaInputCount: Int
    ) {
        val current = _genreTags.value
        val published = if (current.isEmpty()) {
            candidate.takeIf { it.tags.isNotEmpty() }
        } else {
            DetailGenreResolver.monotonicPublish(current, _genreSource.value, candidate)
        } ?: return
        _genreTags.value = published.tags
        _genreSource.value = published.source
        lastGenreDetailCount = detailInputCount
        lastGenreMetaCount = metaInputCount
        recordDetailTagsDiagnostics()
    }

    /**
     * Batch B (spec 2026-12-18): a cached FULL row with keywords/overview but
     * no genres asks TMDB once for that title in this session, off the paint
     * path. Parked reads skip without marking the attempt so a later unparked
     * open can still repair. The answer only publishes while the viewer is on
     * the same title/load generation.
     */
    private fun maybeRepairCachedGenres(
        detail: TmdbDetail,
        normalizedType: String,
        routeId: String,
        fallbackName: String?
    ) {
        val metaGenres = _meta.value?.genres.orEmpty()
        val qualifies = DetailGenreRepairRules.qualifies(
            completeness = lastDetailCompleteness,
            source = lastDetailSource,
            detailGenres = detail.genres.size,
            metaGenres = metaGenres.size,
            hasKeywords = detail.keywords?.list().orEmpty().isNotEmpty(),
            hasOverview = !detail.overview.isNullOrBlank(),
            parked = tmdbReadParked()
        )
        if (!qualifies) return
        val key = DetailGenreRepairRules.key(normalizedType, detail.id, routeId)
        if (!DetailGenreRepairAttempts.claim(key)) return
        val generation = detailRepairGeneration
        val seedId = detail.id
        viewModelScope.launch {
            val rawRepaired = runCatchingCancellable {
                tmdbRepository.fetchEnrichedMetaCached(
                    imdbId = routeId,
                    type = normalizedType,
                    full = true,
                    fallbackName = fallbackName,
                    forceRefresh = true
                )
            }.getOrNull() ?: return@launch
            if (generation != detailRepairGeneration || imdbId != routeId) return@launch
            if (seedId > 0 && _tmdbDetail.value?.id != seedId) return@launch
            val repaired = sanitizedDetailForProfile(rawRepaired) ?: return@launch
            _tmdbDetail.value = repaired
            EpisodePanelStore.publishDetail(imdbId, repaired)
            refreshGenreTags(repaired, _meta.value)
            recordDetailTagsDiagnostics()
        }
    }

    /** Batch D: the Detail screen names its active tab for the diagnostics line. */
    fun noteDetailTab(tab: String) {
        lastDetailTab = tab.trim().lowercase()
        recordDetailTagsDiagnostics()
    }

    /** Batch D: re-record after a kids/profile or page-state change. */
    fun refreshDetailTagsDiagnostics() {
        recordDetailTagsDiagnostics()
    }

    private fun recordDetailTagsDiagnostics() {
        val tags = _genreTags.value
        val kids = kidsCeiling.value != null
        val keywords = if (kids) {
            0
        } else {
            _tmdbDetail.value?.keywords?.list().orEmpty().distinctBy { it.id }.size
        }
        val synthetic = _isSyntheticDetail.value
        DetailTagsDiagnostics.record(
            DetailTagsSnapshot(
                genres = tags.size,
                resolved = tags.count { it.navigable },
                unresolved = tags.count { !it.navigable },
                keywords = keywords,
                source = if (synthetic) "none" else lastDetailSource,
                completeness = if (synthetic) {
                    "none"
                } else {
                    lastDetailCompleteness?.label ?: "none"
                },
                tab = lastDetailTab,
                kids = kids,
                parked = tmdbReadParked(),
                synthetic = synthetic,
                genreSrc = _genreSource.value,
                detailGenres = lastGenreDetailCount,
                metaGenres = lastGenreMetaCount
            )
        )
    }

    private fun loadTvdbExtras(detail: TmdbDetail, mediaType: String) {
        val tmdbId = detail.id.takeIf { it > 0 } ?: return
        viewModelScope.launch {
            val language = runCatching { AppPreferences.getPreferredAudioLanguage(app) }.getOrNull()
            val extras = runCatching {
                TvdbExtrasRepository.extrasForDetail(app, mediaType, tmdbId)
            }.getOrNull() ?: return@launch
            if (_tmdbDetail.value?.id != tmdbId) return@launch
            _tvdbExtras.value = extras
            _tvdbSeasonPosters.value = allowedTvdbSeasonPosters(
                seasonImages = extras.seasonImages,
                artworks = extras.artworks,
                preferred = tvdbArtLanguage(language),
                seasonIds = extras.seasonIds
            )
            _tvdbScore.value = tvdbDetailScore(extras)
            // F16/F17: artwork rows carried by the extended record fill the
            // same last-rung slot (movies have no separate series-art read).
            if (_tvdbArt.value == null && extras.artworks.isNotEmpty()) {
                runCatching {
                    TvdbArtworkRepository.pickForProfile(
                        app,
                        extras.artworks,
                        movie = mediaType == "movie"
                    )
                }.getOrNull()?.let { art ->
                    if (!art.isEmpty) {
                        _tvdbArt.value = art
                        _tvdbAttribution.value = true
                    }
                }
            }
            val current = _tmdbDetail.value ?: return@launch
            val filled = applyTvdbExtrasToDetail(
                detail = current,
                extras = extras,
                language = language,
                isMovie = mediaType == "movie",
                region = AppRegion.selected(app)
            )
            val safeFilled = sanitizedDetailForProfile(filled) ?: filled
            if (safeFilled != current) _tmdbDetail.value = safeFilled
            if (safeFilled != current) refreshGenreTags(filled, _meta.value)
            if (safeFilled != current) recordDetailTagsDiagnostics()
            if (filled != current || tvdbDetailScore(extras) != null || extras.seasonImages.isNotEmpty()) {
                _tvdbAttribution.value = true
            }
        }
    }

    /**
     * An alternate order arrived after a listing failed/empty: retry the
     * requested season with the new numbering. If the listing already
     * succeeded, the order's new numbers still need one reload so they apply
     * now rather than on the next open.
     */
    private fun reloadEpisodesAfterOrderArrival() {
        val season = episodeLoadOwner.currentRequestedSeason
            ?: episodeLoadOwner.currentPendingSeason
            ?: _loadedSeason.value
            ?: return
        if (episodeDetailIdForOwner() == null) return
        requestEpisodes(season, EpisodeLoadTrigger.ORDER_ARRIVAL, force = true)
    }

    private fun loadEpisodeOrders() {
        // Movies have no episodes; a synthetic (addon-videos) detail has no TMDB
        // season list to join to, so it has no order to offer either. Both are
        // named in the diagnostics line, so a paste can tell "not a series" from
        // "the feature is dead" (spec 2026-12-14, F0).
        val notSeries = _isSyntheticDetail.value || mediaType != "series"
        val detail = _tmdbDetail.value
        val tmdbId = detail?.id?.takeIf { it > 0 }
        val seasons = detail?.seasons?.map { it.seasonNumber }?.filter { it > 0 }.orEmpty()
        _tvdbArt.value = null
        _tvdbSpecials.value = false
        _tvdbAttribution.value = false
        _tvdbExtras.value = null
        _tvdbSeasonPosters.value = emptyMap()
        _tvdbScore.value = null
        _tvdbBingeLabel.value = null
        resolvedStableShowId = null

        viewModelScope.launch {
            // The device's answer, not the build's: a viewer who pasted their own
            // TVDB key gets the picker on a build that shipped without one. Read
            // off the main thread - the credential store is a disk-backed shim,
            // and the Detail paint must not pay for it.
            val credentials = withContext(Dispatchers.IO) { TvdbConfig.credentials(app) }
            val configured = credentials.apiKey.isNotBlank()
            val leg = if (credentials.isUser) "user" else "builtin"

            if (notSeries) {
                logOrders(configured, leg, null, 0, "not-series")
                return@launch
            }
            if (detail == null || tmdbId == null) {
                logOrders(configured, leg, null, 0, "no-id")
                return@launch
            }

            // The store key must be the RESOLVED stream root (`tt...`), not the
            // route id: the add-on request is named by that root, so that is the
            // root the translation looks the catalogue up under (see
            // AddonRepository.orderTranslatedId).
            //
            // The root wait and the TVDB id resolve are independent, so they run
            // TOGETHER: the row used to pay for both in series, and a slow Detail
            // leg (a 100 s episode load in the field report) must not be able to
            // hold it back (spec 2026-12-14, F0).
            val rootDeferred = async {
                runCatching { awaitStreamRootId(imdbId) }
                    .getOrDefault(imdbId)
                    .ifBlank { imdbId }
            }
            val tvdbId = resolveTvdbIdOnce(tmdbId)
            val rootId = rootDeferred.await()
            val stable = EpisodeSchemeStore.stableShowId(rootId, tmdbId) ?: return@launch
            resolvedStableShowId = stable

            _episodeOrder.value = TvdbOrderRepository.chosen(getApplication(), stable)

            // F4/F16: TVDB series artwork is the LAST rung for poster,
            // banner, background and clearlogo. It is fetched lazily for this
            // Detail open (cached); the screens use it only where TMDB and
            // Fanart both missed.
            if (tvdbId != null) {
                viewModelScope.launch {
                    val art = runCatching {
                        TvdbArtworkRepository.art(getApplication(), tvdbId)
                    }.getOrNull()
                    if (art != null && _tmdbDetail.value?.id == tmdbId) {
                        _tvdbArt.value = art
                        if (!art.isEmpty) {
                            _tvdbAttribution.value = true
                            TvdbArtworkRepository.noteUsed(
                                tvdbId,
                                art.poster != null,
                                art.background != null
                            )
                        }
                    }
                }
            }

            // Published the moment TVDB answers: the join below is a second
            // round trip, and the row must not wait for it.
            val lookup = TvdbOrderRepository.lookup(getApplication(), stable, tvdbId)
            _episodeOrders.value = lookup.options

            val chosen = TvdbOrderRepository.chosen(getApplication(), stable)
            // A choice older than its cached join is rebuilt here rather than on
            // the read path: a season list must never wait on TVDB.
            TvdbOrderRepository.ensureCatalogue(getApplication(), stable, tvdbId, tmdbId, seasons)
            if (chosen != null) {
                _episodeOrder.value = chosen
                // The join may be NEW (this call just built it), and the list on
                // screen was numbered before it existed. One reload is the
                // difference between "the order applies" and "the order applies
                // the next time you open the show".
                reloadEpisodesAfterOrderArrival()
                _loadedSeason.value?.let { season -> loadEpisodesForSeason(season) }
            }
        }
    }

    /**
     * The F0 diagnostics line: one per Detail open, and never a key or a PIN.
     *
     * The picker's silent failure was that every leg answered the same nothing,
     * so this names the leg. The repository writes the same line for a series;
     * this one covers the opens that never reach it.
     */
    private fun logOrders(
        configured: Boolean,
        leg: String,
        tvdbId: Int?,
        options: Int,
        reason: String
    ) {
        val line = "tvdb.orders configured=${if (configured) "yes" else "no"} key=$leg " +
            "tvdbId=${tvdbId ?: "none"} options=$options reason=$reason"
        Log.i("TvdbOrders", line)
        // Into the diagnostics ring COPY DIAGNOSTICS prints: logcat never
        // reaches a paste, so the opens that never reach the repository used
        // to leave no trace in a report (F0, follow-up 3).
        TvdbTrace.note(line)
    }

    /** One positive TVDB id for this Detail instance; an outage is not remembered. */
    private suspend fun resolveTvdbIdOnce(tmdbId: Int): Int? = tvdbIdMutex.withLock {
        resolvedTvdbId?.let { return@withLock it }
        val id = runCatching {
            tmdbRepository.resolveTvdbId(tmdbId, "series")
        }.getOrNull()?.takeIf { it > 0 }
        if (id != null) resolvedTvdbId = id
        id
    }

    /**
     * Applies [seasonType] to this show (null = the aired order) and re-resolves
     * the season on screen.
     *
     * No restart and no reimport (F2): the season in view is fetched again the
     * moment the join is stored, so the numbers change under the viewer's eyes.
     * A pick that cannot be built changes NOTHING - the previous order stays, and
     * the screens keep the numbers they had.
     */
    fun selectEpisodeOrder(seasonType: String?) {
        val detail = _tmdbDetail.value ?: return
        val tmdbId = detail.id.takeIf { it > 0 } ?: return
        val seasons = detail.seasons.map { it.seasonNumber }.filter { it > 0 }
        if (_episodeOrderBusy.value) return

        _episodeOrderBusy.value = true
        viewModelScope.launch {
            try {
                val rootId = runCatching { awaitStreamRootId(imdbId) }
                    .getOrDefault(imdbId)
                    .ifBlank { imdbId }
                val stable = EpisodeSchemeStore.stableShowId(rootId, tmdbId) ?: return@launch

                val tvdbId = resolveTvdbIdOnce(tmdbId)

                val ok = TvdbOrderRepository.select(
                    context = getApplication(),
                    stableShowId = stable,
                    tvdbId = tvdbId,
                    tmdbId = tmdbId,
                    seasons = seasons,
                    seasonType = seasonType
                )
                if (!ok) return@launch

                _episodeOrder.value = TvdbOrderRepository.chosen(getApplication(), stable)
                reloadEpisodesAfterOrderArrival()
                _loadedSeason.value?.let { season -> loadEpisodesForSeason(season) }
            } finally {
                _episodeOrderBusy.value = false
            }
        }
    }

    private fun episodeDetailIdForOwner(): String? {
        if (_isSyntheticDetail.value) return "synthetic:$imdbId"
        val tvId = _tmdbDetail.value?.id?.takeIf { it > 0 } ?: return null
        return "tmdb:$tvId"
    }

    /** The single error-string producer for both Detail surfaces. */
    private fun episodeFailureMessage(reason: String?): String {
        val base = app.getString(R.string.detail_couldnt_load_episodes)
        val duplicate = app.getString(R.string.detail_episodes_load_failed)
        val cleaned = reason?.trim()?.takeIf {
            it.isNotBlank() && it != base && it != duplicate
        }
        return episodeErrorText(base, cleaned)
    }

    fun loadEpisodesForSeason(season: Int) {
        requestEpisodes(season, EpisodeLoadTrigger.SEASON_CHANGE)
    }

    /** Explicit retry: bypasses the repository's short negative window. */
    fun retryEpisodesForSeason(season: Int) {
        requestEpisodes(season, EpisodeLoadTrigger.RETRY, force = true)
    }

    private fun requestEpisodes(
        season: Int,
        trigger: EpisodeLoadTrigger,
        force: Boolean = false
    ) {
        val synthetic = _isSyntheticDetail.value
        val detail = _tmdbDetail.value
        // Validate the selected rung against the detail's own seasons. An
        // unknown season is ignored rather than painted as an empty answer;
        // season 0 (TVDB specials) is always allowed.
        if (!synthetic && detail != null) {
            val known = detail.seasons.mapNotNull { it.seasonNumber }.distinct()
            if (known.isNotEmpty() && season != 0 && season !in known) {
                Log.w("KBStream", "episodes request ignored: season=$season not in $known")
                return
            }
        }

        val detailId = episodeDetailIdForOwner()
        val decision = episodeLoadOwner.request(detailId, season, trigger, force)
        _episodeRequestedSeason.value = season
        _episodeLoadTrigger.value = trigger

        when (decision.start) {
            EpisodeLoadStart.DEDUPED_IN_FLIGHT,
            EpisodeLoadStart.ALREADY_ANSWERED -> return

            EpisodeLoadStart.AWAITING_DETAIL -> {
                // Reported synchronously and never as MISSING_TMDB_DETAIL: the
                // detail has not arrived, so a terminal empty here is the false
                // empty a CW open used to show.
                episodeRetryJob?.cancel()
                episodeRetryJob = null
                if (decision.cancelInFlight) {
                    episodeLoadJob?.cancel()
                    episodeLoadJob = null
                }
                latestEpisodeSeasonRequest = season
                pendingEpisodeSeason = season
                pendingEpisodeTrigger = trigger
                _episodeError.value = null
                _episodeListingState.value = EpisodeListingState.REQUESTED
                _episodesLoading.value = true
                Log.i("KBStream", "episodes pending detail season=$season trigger=${trigger.traceName}")
                return
            }

            EpisodeLoadStart.STARTED -> Unit
        }

        val key = decision.key ?: return
        val generation = decision.generation
        episodeRetryJob?.cancel()
        episodeRetryJob = null
        if (decision.cancelInFlight || episodeLoadJob?.isActive == true) {
            episodeLoadJob?.cancel()
        }
        latestEpisodeSeasonRequest = season
        // Synchronous requested state: loading=true and error=null happen
        // BEFORE the coroutine starts. The previous list and loadedSeason are
        // kept so a season switch never flashes empty; the render checks
        // loadedSeason == effectiveSeason so the old list cannot paint under
        // the new season.
        _episodeError.value = null
        _episodeListingState.value = EpisodeListingState.REQUESTED
        _episodesLoading.value = true

        if (synthetic) {
            episodeLoadJob = viewModelScope.launch {
                try {
                    val videos = _meta.value?.videos.orEmpty()
                        .filter {
                            it.season == season &&
                                namedEpisodeNumber(it.episode) != null
                        }
                        .sortedBy { it.episode ?: 0 }
                    val parentId = imdbId
                    val syntheticEpisodes = videos.mapNotNull { v ->
                        val episodeNumber =
                            namedEpisodeNumber(v.episode)
                                ?: return@mapNotNull null
                        ResolvedEpisode(
                            streamId = fileEpisodeStreamId(
                                context = getApplication(),
                                rootId = parentId,
                                tmdbId = _tmdbDetail.value?.id,
                                season = season,
                                tmdbEpisode = episodeNumber
                            ),
                            episodeNumber = episodeNumber,
                            name = v.title,
                            overview = v.overview ?: v.description,
                            thumbnail = v.thumbnail,
                            runtimeMinutes = null,
                            airDate = v.released,
                            voteAverage = null
                        )
                    }
                    if (!episodeLoadOwner.isCurrent(generation, key)) return@launch
                    val corrected = applyAirDateCorrections(syntheticEpisodes, season)
                    val state = if (corrected.isEmpty()) {
                        EpisodeListingState.SYNTHETIC_EMPTY
                    } else {
                        EpisodeListingState.ANSWERED
                    }
                    if (!episodeLoadOwner.complete(generation, key, state, corrected.isNotEmpty())) {
                        return@launch
                    }
                    _episodes.value = corrected
                    _loadedSeason.value = season
                    _episodeListingState.value = state
                    _episodeError.value = null
                    _episodesLoading.value = false
                    EpisodePanelStore.publishSeason(parentId, season, corrected)
                    updateBingeEstimate()
                    loadEpisodeRatings(season = season, parentId = parentId)
                    val targetEp = corrected.firstOrNull { ep ->
                        val isWatched = computeEpisodeWatched(
                            parentId = imdbId,
                            season = season,
                            episode = ep.episodeNumber,
                            episodeStreamId = ep.streamId,
                            completedIds = _completedEpisodeIds.value,
                            watchedKeys = _watchedEpisodeKeys.value
                        )
                        !isWatched
                    } ?: corrected.firstOrNull()
                    _targetEpisode.value = targetEp
                    publishPlayButtonLabel()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("KBStream", "episodes synthetic load failed season=$season imdbId=$imdbId", e)
                    if (!episodeLoadOwner.isCurrentGeneration(generation)) return@launch
                    publishEpisodeFailure(
                        generation = generation,
                        key = key,
                        season = season,
                        message = episodeFailureMessage(e.message)
                    )
                } finally {
                    if (episodeLoadOwner.isCurrentGeneration(generation)) {
                        _episodesLoading.value = false
                    }
                }
            }
            return
        }

        val tvId = _tmdbDetail.value?.id?.takeIf { it > 0 }
        if (tvId == null) {
            // The detail owner is present but has no usable TMDB id: publish
            // the honest typed shape with RETRY, never a silent return.
            if (episodeLoadOwner.complete(
                    generation,
                    key,
                    EpisodeListingState.MISSING_TMDB_DETAIL,
                    false
                )
            ) {
                _episodes.value = emptyList()
                _loadedSeason.value = season
                _episodeError.value = episodeFailureMessage(null)
                _episodeListingState.value = EpisodeListingState.MISSING_TMDB_DETAIL
                _episodesLoading.value = false
            }
            return
        }

        episodeLoadJob = viewModelScope.launch {
            try {
                val answer = tmdbRepository.getSeasonEpisodesAnswer(
                    tvId,
                    season,
                    imdbId,
                    forceRefresh = decision.forceRepository
                )
                if (!episodeLoadOwner.isCurrent(generation, key)) {
                    Log.e("KBStream", "episodes ignored stale result for season=$season imdbId=$imdbId")
                    return@launch
                }
                publishTmdbAnswer(generation, key, tvId, season, answer)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Cancellation is not a failure and must never publish a
                // failure over a newer load or stamp a negative answer.
                throw e
            } catch (e: Exception) {
                Log.e("KBStream", "episodes load failed for season=$season imdbId=$imdbId", e)
                if (!episodeLoadOwner.isCurrentGeneration(generation)) return@launch
                // F2: a show TMDB has no S0 row for still gets TVDB's
                // specials instead of an error screen.
                val tmdbId = _tmdbDetail.value?.id
                val tvdbSpecialsOnly = if (season == 0 && tmdbId != null) {
                    try {
                        loadTvdbSpecialsOnly(imdbId, tmdbId)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
                if (tvdbSpecialsOnly.isNotEmpty()) {
                    val corrected = applyAirDateCorrections(tvdbSpecialsOnly, season)
                    if (!episodeLoadOwner.complete(
                            generation,
                            key,
                            EpisodeListingState.ANSWERED,
                            true
                        )
                    ) return@launch
                    _tvdbSpecials.value = true
                    _tvdbAttribution.value = true
                    _episodes.value = corrected
                    _loadedSeason.value = season
                    _episodeError.value = null
                    _episodeListingState.value = EpisodeListingState.ANSWERED
                    _episodesLoading.value = false
                    updateBingeEstimate()
                    _targetEpisode.value = corrected.firstOrNull()
                    publishPlayButtonLabel()
                } else {
                    publishEpisodeFailure(
                        generation = generation,
                        key = key,
                        season = season,
                        message = episodeFailureMessage(e.message)
                    )
                }
            } finally {
                if (episodeLoadOwner.isCurrentGeneration(generation)) {
                    _episodesLoading.value = false
                }
            }
        }
    }

    private fun publishEpisodeFailure(
        generation: Long,
        key: EpisodeLoadKey,
        season: Int,
        message: String
    ) {
        val stale = _loadedSeason.value == season && _episodes.value.isNotEmpty()
        val published = if (stale) _episodes.value else emptyList()
        if (!episodeLoadOwner.complete(
                generation,
                key,
                EpisodeListingState.FAILED,
                published.isNotEmpty()
            )
        ) return
        _loadedSeason.value = season
        _episodes.value = published
        _episodeListingState.value = EpisodeListingState.FAILED
        // A stale list is better than a hard empty for the same season, but a
        // failure on a new season must not leave the previous season's rows up.
        _episodeError.value = if (stale) null else message
        _episodesLoading.value = false
        if (!stale) {
            _tvdbBingeLabel.value = null
            _targetEpisode.value = null
            publishPlayButtonLabel()
        }
        updateBingeEstimate()
    }

    private fun publishTmdbAnswer(
        generation: Long,
        key: EpisodeLoadKey,
        tvId: Int,
        season: Int,
        answer: SeasonEpisodesAnswer
    ) {
        val seasonEpisodes = applyAirDateCorrections(answer.episodes, season)
        val state = when (answer.shape) {
            SeasonEpisodesShape.READ_PARKED -> EpisodeListingState.READ_PARKED
            SeasonEpisodesShape.NEGATIVE_CACHE -> EpisodeListingState.NEGATIVE_CACHE
            SeasonEpisodesShape.ZERO_NAMED -> EpisodeListingState.ZERO_NAMED
            SeasonEpisodesShape.FAILED -> EpisodeListingState.FAILED
            SeasonEpisodesShape.ANSWERED ->
                if (seasonEpisodes.isEmpty()) {
                    EpisodeListingState.ZERO_NAMED
                } else {
                    EpisodeListingState.ANSWERED
                }
        }
        val stale = _loadedSeason.value == season && _episodes.value.isNotEmpty()
        val nonDefinitive = state == EpisodeListingState.READ_PARKED ||
            state == EpisodeListingState.NEGATIVE_CACHE ||
            state == EpisodeListingState.FAILED
        val keepStale = nonDefinitive && stale
        val publishedEpisodes = when {
            state == EpisodeListingState.ANSWERED && seasonEpisodes.isNotEmpty() -> seasonEpisodes
            keepStale -> _episodes.value
            else -> emptyList()
        }
        if (!episodeLoadOwner.complete(
                generation,
                key,
                state,
                publishedEpisodes.isNotEmpty()
            )
        ) {
            Log.e("KBStream", "episodes ignored stale completion for season=$season imdbId=$imdbId")
            return
        }
        _episodes.value = publishedEpisodes
        _loadedSeason.value = season
        _episodeListingState.value = state
        _episodeError.value = if (state == EpisodeListingState.FAILED && !keepStale) {
            episodeFailureMessage(null)
        } else {
            null
        }
        _episodesLoading.value = false
        EpisodePanelStore.publishSeason(imdbId, season, publishedEpisodes)
        if (state == EpisodeListingState.FAILED && !keepStale) {
            _tvdbBingeLabel.value = null
            _targetEpisode.value = null
            publishPlayButtonLabel()
        }
        updateBingeEstimate()

        if (publishedEpisodes.isNotEmpty()) {
            loadEpisodeRatings(season = season, parentId = imdbId)
            if (state == EpisodeListingState.ANSWERED &&
                healedFutureMarkSeasons.add("$imdbId:$season")
            ) {
                viewModelScope.launch {
                    healFutureDatedMarks(
                        parentId = imdbId,
                        season = season,
                        episodes = publishedEpisodes
                    )
                }
            }
        }

        val paintedAt = detailFirstPaintAtMs
        if (paintedAt >= 0) {
            PerfTrace.record(
                "detail.episodes",
                SystemClock.elapsedRealtime() - paintedAt,
                ok = state == EpisodeListingState.ANSWERED
            )
        }

        val resume = _resumeInfo.value
        val resumeEpisode = namedEpisodeNumber(resume?.episode)
        val targetEp = if (
            resume != null &&
            resumeEpisode != null &&
            resume.season == season
        ) {
            publishedEpisodes.firstOrNull { it.episodeNumber == resumeEpisode }
        } else {
            publishedEpisodes.firstOrNull { ep ->
                val eNum = ep.episodeNumber
                val isWatched = computeEpisodeWatched(
                    parentId = imdbId,
                    season = season,
                    episode = eNum,
                    episodeStreamId = ep.streamId,
                    completedIds = _completedEpisodeIds.value,
                    watchedKeys = _watchedEpisodeKeys.value
                )
                !isWatched
            } ?: publishedEpisodes.firstOrNull()
        }
        _targetEpisode.value = targetEp
        publishPlayButtonLabel()

        val retryAfterMs = when (answer.shape) {
            SeasonEpisodesShape.READ_PARKED ->
                answer.retryAfterMs
                    ?: tmdbReadParkRemainingMs().takeIf { it > 0L }
                    ?: 5_000L
            SeasonEpisodesShape.NEGATIVE_CACHE ->
                answer.retryAfterMs ?: SEASON_NEGATIVE_TTL_MS
            else -> null
        }
        if (retryAfterMs != null &&
            (state == EpisodeListingState.READ_PARKED ||
                state == EpisodeListingState.NEGATIVE_CACHE)
        ) {
            scheduleEpisodeRetry(season, retryAfterMs, generation)
        }

        if (state == EpisodeListingState.ANSWERED && publishedEpisodes.isNotEmpty()) {
            // F2: TVDB gap-fill / specials run after the row is already
            // published, so the episode list never waits on TVDB. A cached
            // TVDB answer was already applied by the season reader (for
            // CW/Upcoming date decisions too).
            viewModelScope.launch {
                val stableId = resolvedStableShowId
                    ?: runCatching { awaitStreamRootId(imdbId) }
                        .getOrDefault(imdbId)
                        .ifBlank { imdbId }
                        .let { EpisodeSchemeStore.stableShowId(it, tvId) }
                    ?: return@launch
                val fillTvdbId = resolveTvdbIdOnce(tvId) ?: return@launch
                val chosen = TvdbOrderRepository.chosen(getApplication(), stableId)
                if (season == 0) {
                    val specials = loadTvdbSpecialsOnly(imdbId, tvId)
                    if (specials.isNotEmpty() && latestEpisodeSeasonRequest == season) {
                        if (episodeLoadOwner.isCurrentGeneration(generation)) {
                            _tvdbSpecials.value = true
                            val existing = _episodes.value
                            val numbers = existing.map { it.episodeNumber }.toSet()
                            val missing = specials.filter { it.episodeNumber !in numbers }
                            if (missing.isNotEmpty()) {
                                _tvdbAttribution.value = true
                                _episodes.value = applyAirDateCorrections(
                                    (existing + missing).sortedBy { it.episodeNumber },
                                    season
                                )
                                updateBingeEstimate()
                            }
                        }
                    }
                    return@launch
                }
                val filled = runCatching {
                    TvdbEpisodeGapRepository.fillSeason(
                        context = getApplication(),
                        stableShowId = stableId,
                        tvdbId = fillTvdbId,
                        season = season,
                        seasonType = chosen,
                        episodes = publishedEpisodes
                    )
                }.getOrNull() ?: return@launch
                if (latestEpisodeSeasonRequest == season) {
                    if (episodeLoadOwner.isCurrentGeneration(generation)) {
                        if (!TvdbEpisodeGapRepository.cachedSpecials(getApplication(), stableId).isNullOrEmpty()) {
                            _tvdbSpecials.value = true
                        }
                        if (filled != publishedEpisodes) {
                            _tvdbAttribution.value = true
                            _episodes.value = applyAirDateCorrections(filled, season)
                            updateBingeEstimate()
                        }
                    }
                }
                // F11/F8: episode credits and translations fill lazily after
                // the row is painted, bounded and cached.
                val language = runCatching {
                    AppPreferences.getPreferredAudioLanguage(getApplication())
                }.getOrNull()
                val hydrated = runCatching {
                    TvdbEpisodeGapRepository.fillSeasonExtras(
                        context = getApplication(),
                        stableShowId = stableId,
                        tvdbId = fillTvdbId,
                        season = season,
                        seasonType = chosen,
                        episodes = _episodes.value,
                        language = language
                    )
                }.getOrNull()
                if (
                    hydrated != null &&
                    hydrated != _episodes.value &&
                    latestEpisodeSeasonRequest == season &&
                    episodeLoadOwner.isCurrentGeneration(generation)
                ) {
                    _tvdbAttribution.value = true
                    _episodes.value = applyAirDateCorrections(hydrated, season)
                    updateBingeEstimate()
                }
            }
        }
    }

    private fun scheduleEpisodeRetry(season: Int, retryAfterMs: Long, generation: Long) {
        episodeRetryJob?.cancel()
        val waitMs = retryAfterMs.coerceAtLeast(1L) + 250L
        episodeRetryJob = viewModelScope.launch {
            delay(waitMs)
            if (!episodeLoadOwner.isCurrentGeneration(generation)) return@launch
            requestEpisodes(season, EpisodeLoadTrigger.TIMER, force = true)
        }
    }

    /** TVDB specials as row models for this Detail (F2), best effort. */
    private suspend fun loadTvdbSpecialsOnly(imdbId: String, tmdbId: Int): List<ResolvedEpisode> {
        val stableId = resolvedStableShowId
            ?: runCatching { awaitStreamRootId(imdbId) }
                .getOrDefault(imdbId)
                .ifBlank { imdbId }
                .let { EpisodeSchemeStore.stableShowId(it, tmdbId) }
            ?: return emptyList()
        val fillTvdbId = resolveTvdbIdOnce(tmdbId) ?: return emptyList()
        val chosen = TvdbOrderRepository.chosen(getApplication(), stableId)
        return runCatching {
            TvdbEpisodeGapRepository.specialsResolved(
                context = getApplication(),
                stableShowId = stableId,
                tvdbId = fillTvdbId,
                rootId = imdbId,
                tmdbId = tmdbId,
                seasonType = chosen
            )
        }.getOrDefault(emptyList())
    }

    /**
     * Files episode scores for [season] once its listing is on screen
     * (2026-12-06).
     *
     * Two sources, in order, and both are silent about failure by design - an
     * empty answer leaves the cards exactly as TMDB's own listing drew them:
     *
     *  1. **SeriesGraph** ([SeriesGraphRepository]) needs only the TMDB id, no
     *     key, and answers the whole show in one request, so it goes first and
     *     its seasons are filed together.
     *  2. **OMDb** ([OmdbRepository]) is the second leg, for what SeriesGraph did
     *     not answer: the specials it omits, a season it has no data for, or a
     *     route with no TMDB id at all. It is also asked when SeriesGraph's
     *     answer leaves gaps in the season on screen, so the viewer's OMDb quota
     *     is spent only on an episode that would otherwise show nothing.
     *
     * The IMDb id is the route's own when it is one; a TMDB route resolves it
     * through the same lookup the ratings strip uses - and only if the OMDb leg
     * is actually needed. The `requestedFor` capture is the retarget guard: a
     * slow answer for the title being left is dropped rather than filed under
     * the one now on screen.
     */
    /**
     * Opening the Ratings tab may trigger the SAME SeriesGraph leg once for
     * the current season when no season listing has run it yet. Never fans
     * OMDb out across seasons: the leg itself only gap-fills the season asked.
     */
    fun ensureRatingsLoaded() {
        if (_kidsBlocked.value) return
        val detail = _tmdbDetail.value ?: return
        val seasons = detail.seasons
            .filter { (it.episodeCount ?: 0) > 0 }
            .map { it.seasonNumber }
            .distinct()
            .sortedWith(compareBy({ it != 0 }, { it }))
        if (seasons.isEmpty()) return
        val season = _loadedSeason.value
            ?: seasons.firstOrNull { it > 0 }
            ?: seasons.first()
        if (!ratingsTabRequested) {
            ratingsTabRequested = true
            loadEpisodeRatings(season = season, parentId = imdbId)
            // E1: fetch every aired season's scores. Only the season on screen
            // may spend OMDb; other seasons wait for SeriesGraph or a visit.
            seasons.filter { it != season }.forEach { other ->
                if (other !in _ratingsSeasonLoaded.value &&
                    other !in _ratingsSeasonLoading.value &&
                    other !in _ratingsSeasonFailed.value
                ) {
                    loadRatingsScoresForSeason(
                        season = other,
                        parentId = imdbId,
                        allowOmdbFallback = false
                    )
                }
            }
        } else {
            // E1: failed seasons retry on tab re-entry, over the revisit gate.
            val retry = seasons.filter { s ->
                s in _ratingsSeasonFailed.value ||
                    (s !in _ratingsSeasonLoaded.value &&
                        s !in _ratingsSeasonLoading.value)
            }
            if (retry.isNotEmpty()) {
                _ratingsSeasonFailed.value = _ratingsSeasonFailed.value - retry.toSet()
                retry.forEach { s ->
                    loadRatingsScoresForSeason(
                        season = s,
                        parentId = imdbId,
                        allowOmdbFallback = s == season || s == _loadedSeason.value
                    )
                }
            }
        }
    }

    /**
     * Lazy per-season episode fetch for the Ratings info panel. One cached
     * getSeasonEpisodes call per season visited, with a retarget guard so a
     * slow answer for a title already left is dropped.
     */
    fun loadRatingsSeasonEpisodes(season: Int) {
        if (_kidsBlocked.value) return
        if (!ratingsSeasonEpisodesRequested.add(season)) return
        val requestedFor = imdbId
        val synthetic = _isSyntheticDetail.value
        _ratingsSeasonEpisodesLoading.value = _ratingsSeasonEpisodesLoading.value + season
        _ratingsSeasonEpisodesFailed.value = _ratingsSeasonEpisodesFailed.value - season
        viewModelScope.launch {
            val resolved = if (synthetic) {
                val parentId = imdbId
                _meta.value?.videos.orEmpty()
                    .filter { it.season == season && namedEpisodeNumber(it.episode) != null }
                    .sortedBy { it.episode ?: 0 }
                    .mapNotNull { v ->
                        val episodeNumber = namedEpisodeNumber(v.episode) ?: return@mapNotNull null
                        ResolvedEpisode(
                            streamId = fileEpisodeStreamId(
                                context = getApplication(),
                                rootId = parentId,
                                tmdbId = _tmdbDetail.value?.id,
                                season = season,
                                tmdbEpisode = episodeNumber
                            ),
                            episodeNumber = episodeNumber,
                            name = v.title,
                            overview = v.overview ?: v.description,
                            thumbnail = v.thumbnail,
                            runtimeMinutes = null,
                            airDate = v.released,
                            voteAverage = null
                        )
                    }
            } else {
                val tvId = _tmdbDetail.value?.id?.takeIf { it > 0 } ?: run {
                    ratingsSeasonEpisodesRequested.remove(season)
                    _ratingsSeasonEpisodesLoading.value =
                        _ratingsSeasonEpisodesLoading.value - season
                    _ratingsSeasonEpisodesFailed.value =
                        _ratingsSeasonEpisodesFailed.value + season
                    return@launch
                }
                runCatchingCancellable {
                    tmdbRepository.getSeasonEpisodes(tvId, season, imdbId)
                }.getOrNull() ?: run {
                    // E1: failed listing is retryable on the next press.
                    ratingsSeasonEpisodesRequested.remove(season)
                    _ratingsSeasonEpisodesLoading.value =
                        _ratingsSeasonEpisodesLoading.value - season
                    _ratingsSeasonEpisodesFailed.value =
                        _ratingsSeasonEpisodesFailed.value + season
                    return@launch
                }
            }
            if (imdbId != requestedFor || _kidsBlocked.value) return@launch
            val resolvedSeason = applyAirDateCorrections(resolved, season)
            EpisodePanelStore.publishSeason(imdbId, season, resolvedSeason)
            _ratingsSeasonEpisodes.value = _ratingsSeasonEpisodes.value +
                (season to resolvedSeason)
            _ratingsSeasonEpisodesLoading.value = _ratingsSeasonEpisodesLoading.value - season
            _ratingsSeasonEpisodesFailed.value = _ratingsSeasonEpisodesFailed.value - season
        }
    }

    private fun markRatingsSeasonLoaded(season: Int) {
        _ratingsSeasonLoading.value = _ratingsSeasonLoading.value - season
        _ratingsSeasonFailed.value = _ratingsSeasonFailed.value - season
        _ratingsSeasonLoaded.value = _ratingsSeasonLoaded.value + season
    }

    private fun markRatingsSeasonFailed(season: Int) {
        _ratingsSeasonLoading.value = _ratingsSeasonLoading.value - season
        _ratingsSeasonFailed.value = _ratingsSeasonFailed.value + season
    }

    private fun loadEpisodeRatings(season: Int, parentId: String) {
        loadRatingsScoresForSeason(season, parentId, allowOmdbFallback = true)
    }

    private fun loadRatingsScoresForSeason(
        season: Int,
        parentId: String,
        allowOmdbFallback: Boolean
    ) {
        if (_kidsBlocked.value) return
        if (season in _ratingsSeasonLoading.value) return
        _ratingsSeasonLoading.value = _ratingsSeasonLoading.value + season
        _ratingsSeasonFailed.value = _ratingsSeasonFailed.value - season
        val requestedFor = imdbId
        viewModelScope.launch {
            val tmdbId = _tmdbDetail.value?.id?.takeIf { it > 0 }
            val routeImdb = parentId.takeIf { it.startsWith("tt") }
            if (tmdbId == null && routeImdb == null) {
                markRatingsSeasonFailed(season)
                return@launch
            }

            var seriesGraphSeason: Map<Int, Double> = emptyMap()
            var seriesGraphFailed = false
            var seriesGraphAnswered = false
            if (tmdbId != null) {
                val graphOutcome = runCatchingCancellable {
                    seriesGraphRepository.scoresForShow(tmdbId)
                }
                if (imdbId != requestedFor || _kidsBlocked.value) return@launch
                val scores = graphOutcome.getOrNull()
                if (scores == null) {
                    seriesGraphFailed = graphOutcome.isFailure
                } else {
                    seriesGraphAnswered = true
                    if (!scores.isEmpty) {
                        val mergedImdb = _episodeRatings.value.toMutableMap()
                        for ((s, map) in scores.imdb) {
                            mergedImdb[s] = mergedImdb[s].orEmpty() + map
                            markRatingsSeasonLoaded(s)
                        }
                        _episodeRatings.value = mergedImdb
                        val mergedMal = _episodeMalRatings.value.toMutableMap()
                        for ((s, map) in scores.mal) {
                            mergedMal[s] = mergedMal[s].orEmpty() + map
                            markRatingsSeasonLoaded(s)
                        }
                        _episodeMalRatings.value = mergedMal
                        seriesGraphSeason = scores.imdb[season].orEmpty()
                    }
                }
                // A season with no episode left blank needs no second leg.
                val seasonEpisodes = _ratingsSeasonEpisodes.value[season]
                    ?: _episodes.value.takeIf { _loadedSeason.value == season }
                    ?: emptyList()
                val hasGap = seasonEpisodes.any {
                    it.episodeNumber !in seriesGraphSeason
                }
                if (seriesGraphSeason.isNotEmpty() && !hasGap) {
                    markRatingsSeasonLoaded(season)
                    return@launch
                }
            }
            if (!allowOmdbFallback) {
                // Other aired seasons load from SeriesGraph only; OMDb stays
                // scoped to the visited/on-screen season (E1).
                if (seriesGraphFailed) markRatingsSeasonFailed(season)
                else markRatingsSeasonLoaded(season)
                return@launch
            }

            val imdb = routeImdb
                ?: tmdbId?.let { id ->
                    runCatchingCancellable {
                        tmdbRepository.resolveImdbId(id, "tv")
                    }.getOrNull()
                }
            if (imdb.isNullOrBlank() || imdbId != requestedFor || _kidsBlocked.value) {
                if (imdbId == requestedFor && !_kidsBlocked.value) {
                    markRatingsSeasonFailed(season)
                }
                return@launch
            }
            val omdbOutcome = runCatchingCancellable {
                omdbRepository.episodeRatingsFor(imdb, season)
            }
            val ratings = omdbOutcome.getOrDefault(emptyMap())
            if (ratings.isEmpty() && imdbId == requestedFor && !_kidsBlocked.value) {
                if (omdbOutcome.isFailure || seriesGraphFailed) {
                    markRatingsSeasonFailed(season)
                } else {
                    markRatingsSeasonLoaded(season)
                }
            }
            if (ratings.isEmpty() || imdbId != requestedFor) return@launch
            if (_kidsBlocked.value) return@launch
            // E3: align OMDb's sequential numbers to the TMDB episode identity
            // the Episodes tab paints. Unmappable scores are dropped and counted.
            val seasonEpisodes = _ratingsSeasonEpisodes.value[season]
                ?: _episodes.value.takeIf { _loadedSeason.value == season }
                ?: emptyList()
            val aligned = alignOmdbRatingsToEpisodes(ratings, seasonEpisodes)
            if (aligned.dropped > 0) {
                _ratingsDroppedScores.value =
                    _ratingsDroppedScores.value + aligned.dropped
            }
            // SeriesGraph's answer for an episode wins; OMDb fills the blanks,
            // and scores already held outside both maps are kept.
            run {
                val ratings = aligned.byEpisode
                val existing = _episodeRatings.value[season].orEmpty()
                _episodeRatings.value = _episodeRatings.value +
                    (season to (existing + ratings + seriesGraphSeason))
            }
            markRatingsSeasonLoaded(season)
        }
    }

    /**
     * Fetches the second source's air dates for this show and re-dates the
     * episode list already on screen.
     *
     * Silent about failure by design: the repository answers an empty map for
     * an unknown show, a blocked network or an outage, and an empty map leaves
     * TMDB's dates in place (see [AirDateCorrection]).
     */
    private suspend fun loadAirDateCorrections(parentId: String) {
        if (imdbId != parentId) return

        val detail = _tmdbDetail.value ?: return
        if (detail.id <= 0) return

        // This source is looked up by IMDB id, while the screen's parent id is
        // usually the "tmdb:<n>" form; resolveImdbId caches its answer in the
        // resolution table, so this is free after the first open.
        val imdbIdForSource = imdbId
            .takeIf { it.startsWith("tt", ignoreCase = true) }
            ?: runCatchingCancellable { tmdbRepository.resolveImdbId(detail.id, "series") }
                .getOrNull()
        if (imdbIdForSource.isNullOrBlank()) return

        val dates = airDateRepository.episodeAirDates(imdbIdForSource)
        // The load may have moved on to another title while this was in
        // flight; publishing then would re-date the wrong screen.
        if (dates.isEmpty() || imdbId != parentId) return

        _airDateCorrections.value = AirDateCorrections(
            episodeDates = dates,
            seasonPremieres = AirDateCorrection.seasonPremieresFrom(dates)
        )

        val season = _loadedSeason.value
        if (season != null && _episodes.value.isNotEmpty()) {
            _episodes.value = applyAirDateCorrections(_episodes.value, season)
            updateBingeEstimate()
        }
    }

    /**
     * TMDB's dates for [episodes] with the second source's corrections applied.
     *
     * Idempotent, so it is safe to run again once corrections arrive after the
     * episodes do: a date that has already been corrected is no longer in the
     * future, so the second pass leaves it alone.
     */
    private fun applyAirDateCorrections(
        episodes: List<ResolvedEpisode>,
        season: Int
    ): List<ResolvedEpisode> {
        val corrections = _airDateCorrections.value
        if (corrections.episodeDates.isEmpty()) return episodes

        val today = java.time.LocalDate.now()
        return episodes.map { episode ->
            val corrected = AirDateCorrection.correctAirDate(
                primary = episode.airDate,
                secondary = corrections.episodeDates[
                    AirDateCorrection.episodeKey(season, episode.episodeNumber)
                ],
                today = today
            )
            if (corrected == episode.airDate) {
                episode
            } else {
                episode.copy(airDate = corrected)
            }
        }
    }

    /**
     * Long-press "Mark as Watched" on a More Like This / collection rail
     * poster: resolves the TMDB id to an IMDB id, records the persistent
     * local watched override (mirrored to SIMKL when connected) and updates
     * the reactive poster keys so the checkmark appears immediately.
     */
    fun markPosterWatched(
        tmdbId: Int,
        mediaType: String
    ) {
        viewModelScope.launch {
            val normalizedType = mediaType.lowercase().takeIf {
                it == "movie" || it == "series" || it == "tv"
            } ?: return@launch

            val lookup = posterLookupKey(tmdbId, normalizedType)
            val imdbId = _resolvedPosterIds.value[lookup]
                ?: runCatchingCancellable {
                    resolveImdbId(tmdbId, normalizedType)
                }.getOrNull()
                    ?: return@launch

            if (_resolvedPosterIds.value[lookup] == null) {
                _resolvedPosterIds.value = _resolvedPosterIds.value + (lookup to imdbId)
            }

            val posterMeta = runCatchingCancellable {
                tmdbRepository.fetchEnrichedMetaCached(
                    imdbId = "tmdb:$tmdbId",
                    type = normalizedType,
                    full = false
                )
            }.getOrNull()
            val posterTitle = posterMeta?.title?.takeIf { it.isNotBlank() }
                ?: posterMeta?.name?.takeIf { it.isNotBlank() }
            val posterUrl = posterMeta?.posterPath?.let {
                com.kennyb1201.kbstream.data.tmdb.TmdbRepository.POSTER_BASE + it
            }
            runCatchingCancellable {
                watchedStatusRepository.markWatchedLocal(
                    id = imdbId,
                    type = normalizedType,
                    title = posterTitle,
                    posterUrl = posterUrl
                )
            }.onFailure { e ->
                Log.e("KBStream", "markPosterWatched failed tmdb=$tmdbId type=$normalizedType", e)
            }

            _watchedKeys.value = _watchedKeys.value + watchedKey(imdbId, normalizedType)
            // A manual mark resolves the tile to fully-watched: drop the eye.
            _partialWatchedKeys.value =
                _partialWatchedKeys.value - watchedKey(imdbId, normalizedType)
        }
    }

    /**
     * Long-press "Mark as Unwatched" on a More Like This / collection rail
     * poster: resolves the TMDB id to an IMDB id, removes the persistent
     * local watched override (mirrored as a Simkl history delete when
     * connected) and drops the poster key so the checkmark clears.
     */
    fun markPosterUnwatched(
        tmdbId: Int,
        mediaType: String
    ) {
        viewModelScope.launch {
            val normalizedType = mediaType.lowercase().takeIf {
                it == "movie" || it == "series" || it == "tv"
            } ?: return@launch

            val lookup = posterLookupKey(tmdbId, normalizedType)
            val imdbId = _resolvedPosterIds.value[lookup]
                ?: runCatchingCancellable {
                    resolveImdbId(tmdbId, normalizedType)
                }.getOrNull()
                    ?: return@launch

            if (_resolvedPosterIds.value[lookup] == null) {
                _resolvedPosterIds.value = _resolvedPosterIds.value + (lookup to imdbId)
            }

            runCatchingCancellable {
                watchedStatusRepository.markUnwatchedLocal(imdbId, normalizedType)
            }.onFailure { e ->
                Log.e("KBStream", "markPosterUnwatched failed tmdb=$tmdbId type=$normalizedType", e)
            }

            _watchedKeys.value = _watchedKeys.value - watchedKey(imdbId, normalizedType)
            // Reset state entirely: the tile goes back to unwatched.
            _partialWatchedKeys.value =
                _partialWatchedKeys.value - watchedKey(imdbId, normalizedType)
        }
    }

    /**
     * Long-press "Mark as Watched" on a season chip: writes one local
     * completed history row per episode (keyed by the derived
     * "parent:season:episode" key so the watched keys / episode badges
     * update immediately and survive restarts; positionMs=0 keeps them out
     * of Continue Watching / Recent) and mirrors the season to SIMKL
     * episode-by-episode when connected.
     */
    fun markSeasonWatched(
        season: Int,
        episodeNumbers: List<Int>,
        /**
         * [WatchHistoryEntity.episodeStreamId] values for the marked
         * episodes, when the caller knows them (an episode card does; a
         * season chip only has numbers). See
         * [WatchHistoryDao.deleteResumeRowsForParentsStreamIds] for why they
         * are the stronger identity for the progress-row cleanup below.
         */
        episodeStreamIds: List<String> = emptyList()
    ) {
        val parentId = imdbId
        if (parentId.isBlank() || season < 0) return

        val validEpisodes =
            airedEpisodeNumbers(season, episodeNumbers)
                .filter { it > 0 }
                .distinct()
        if (validEpisodes.isEmpty()) return

        viewModelScope.launch {
            val showName =
                _meta.value?.name?.ifBlank {
                    _tmdbDetail.value?.name
                        ?: _tmdbDetail.value?.title
                        ?: ""
                } ?: _tmdbDetail.value?.name
                ?: _tmdbDetail.value?.title
                ?: ""
            val posterUrl =
                _meta.value?.poster?.takeIf {
                    it.isNotBlank()
                } ?: _tmdbDetail.value?.posterPath
                ?.let {
                    TmdbRepository.POSTER_BASE + it
                }
            // Synthetic addon-videos detail carries a -1 sentinel id; it is
            // not a real TMDB id and must never reach Simkl.
            val showTmdbId =
                _tmdbDetail.value?.id?.takeIf { it > 0 }

            val now =
                System.currentTimeMillis()

            // 1. Local: one completed row per episode so the next load()
            // re-derives the watched keys from Room.
            validEpisodes.forEach { episode ->
                val key =
                    WatchedEpisodeState.buildEpisodeKey(
                        parentId = parentId,
                        season = season,
                        episode = episode
                    )

                if (key == null) {
                    return@forEach
                }

                // Preserve the ORIGINAL completion stamp on a re-mark: see
                // WatchedStatusRepository. A fresh stamp here re-ordered
                // "recently watched" every time a season was re-marked.
                val existingCompletedAt =
                    runCatchingCancellable {
                        historyDao.getById(key)?.completedAt
                    }.getOrNull()

                val row =
                    WatchHistoryEntity(
                        id = key,
                        parentId = parentId,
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
                        completedAt = existingCompletedAt ?: now,
                        // A MARK, not a watch (see WatchHistoryEntity.markedWatched).
                        markedWatched = true
                    )

                runCatchingCancellable {
                    historyDao.upsert(row)
                }.onSuccess {
                    // Mirror the marker itself. The player keys its resume row
                    // for an episode the same way, so when the cloud still
                    // holds that resume write the marker has to reach it too,
                    // or a pull applies the resume row back OVER this marker.
                    runCatching { SupabaseSync.enqueueHistory(row) }
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "markSeasonWatched row failed s=$season e=$episode",
                        e
                    )
                }
            }

            // 1b. A watched episode has nothing left to resume, so drop the
            // progress row too - the completed marker written above is what
            // keeps the badge. Marking a season (or one episode) watched used
            // to leave the resume bar sitting there, because the progress row
            // is a different row from the marker.
            runCatchingCancellable {
                val parents = localHistoryParentIds(parentId)

                // Captured BEFORE the deletes: these are the rows whose CLOUD
                // copies have to end too (see [endCloudResumeRows]).
                val resumeRowsBefore =
                    historyDao.getInProgressForParents(parents)

                var removedByNumber = 0
                validEpisodes.forEach { episode ->
                    removedByNumber +=
                        historyDao.deleteResumeRowsForParentsSeasonEpisode(
                            parentIds = parents,
                            season = season,
                            episode = episode
                        )
                }

                // Second pass, by the identity the UI actually keys progress
                // on (inProgressByStreamId[ep.streamId]). A row whose
                // season/episode numbers disagree with the card's never
                // matched the loop above, so the bar outlived the mark.
                val streamIds =
                    episodeStreamIds
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .distinct()
                val removedByStreamId =
                    if (streamIds.isEmpty()) {
                        0
                    } else {
                        historyDao.deleteResumeRowsForParentsStreamIds(
                            parentIds = parents,
                            streamIds = streamIds
                        )
                    }

                Log.i(
                    "KBStream",
                    "markSeasonWatched resume cleanup s=$season " +
                        "eps=$validEpisodes streams=${streamIds.size} " +
                        "byNumber=$removedByNumber byStreamId=$removedByStreamId"
                )

                endCloudResumeRows(resumeRowsBefore)
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "markSeasonWatched resume cleanup failed s=$season",
                    e
                )
            }

            // Home hears about the local write HERE, not after the tracker
            // pushes at the end of this coroutine (spec 2026-12-07): the page's
            // viewModelScope is cancelled by a Back press, and a cancelled scope
            // took the only refresh signal with it - so Continue Watching kept
            // the card the viewer had just marked, resolved from the watched
            // state its previous pass had cached. The tail call stays: it is
            // what starts the feed-lag retry window once the pushes land.
            ContinueWatchingRefreshBus.requestRefresh()

            // The hero's RESUME bar and the per-card progress bars read these
            // in-memory copies, so they have to lose the marked episodes too.
            _inProgressByStreamId.value =
                _inProgressByStreamId.value.filterValues { row ->
                    !(row.season == season && (row.episode ?: -1) in validEpisodes)
                }
            _resumeInfo.value =
                _resumeInfo.value?.takeUnless { row ->
                    row.season == season && (row.episode ?: -1) in validEpisodes
                }
            publishPlayButtonLabel()

            // 2. Optimistic in-memory state so badges light up instantly.
            val addedKeys =
                validEpisodes.mapNotNull { episode ->
                    WatchedEpisodeState.buildEpisodeKey(
                        parentId = parentId,
                        season = season,
                        episode = episode
                    )
                }.toSet()
            _watchedEpisodeKeys.value = _watchedEpisodeKeys.value + addedKeys
            updateBingeEstimate()
            // F2: a rebuild already in flight may have read the history table
            // before this write landed, so the mark is remembered and unioned
            // into that rebuild instead of being overwritten by it.
            noteAddedKeys(addedKeys)

            val newSimklPairs =
                _simklWatchedEpisodes.value +
                    validEpisodes.map { episode ->
                        season to episode
                    }
            _simklWatchedEpisodes.value = newSimklPairs
            _simklSeriesWatched.value =
                newSimklPairs.isNotEmpty()

            // 3. Mirror to SIMKL when connected.
            if (
                simklRepository.isConfigured() &&
                simklRepository.hasToken()
            ) {
                runCatchingCancellable {
                    simklRepository.pushWatchedSeason(
                        showImdbId = parentId,
                        season = season,
                        episodes = validEpisodes,
                        title = showName.takeIf {
                            it.isNotBlank()
                        },
                        tmdbId = showTmdbId
                    )
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "markSeasonWatched simkl failed s=$season",
                        e
                    )
                }
            }

            // 3b. Close the paused SIMKL sessions for the marked episodes.
            // pushWatchedSeason's own cleanup only closes a session already
            // past 95% - it is shared with the player's completion path,
            // where a mostly-unwatched session must survive - but an EXPLICIT
            // mark makes that episode's session stale whatever its progress.
            // A session paused short of that threshold was therefore never
            // closed, and it kept feeding the rail a Continue Watching card
            // at its old position. Scoped to these episodes: a paused session
            // on another episode of the same show is still in progress and
            // belongs on the rail.
            if (
                simklRepository.isConfigured() &&
                simklRepository.hasToken()
            ) {
                runCatchingCancellable {
                    simklRepository.deletePlaybackSessionsForParent(
                        parentId = parentId,
                        title = showName.takeIf { it.isNotBlank() },
                        seasonsEpisodes =
                            validEpisodes
                                .map { episode -> season to episode }
                                .toSet()
                    )
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "markSeasonWatched simkl session cleanup failed s=$season",
                        e
                    )
                }
            }

            // 4. Mirror to MDBList when a key is set: one bulk
            // /sync/watched call per batch, episode-level via the nested
            // shows payload.
            if (MdbListClient.isConfigured(getApplication())) {
                runCatchingCancellable {
                    MdbListClient.pushWatchedEpisodes(
                        getApplication(),
                        imdbId = parentId.takeIf { it.startsWith("tt") },
                        tmdbId = showTmdbId,
                        season = season,
                        episodes = validEpisodes
                    )
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "markSeasonWatched mdblist failed s=$season",
                        e
                    )
                }
            }

            // 5. Trakt, the third tracker. One write per episode (Trakt's
            // history endpoint takes a whole season, but this app already
            // addresses episodes individually everywhere else).
            val trakt = traktRepository
            if (trakt.isConfigured() && trakt.hasToken()) {
                runCatchingCancellable {
                    validEpisodes.forEach { episode ->
                        trakt.pushWatchedEpisode(
                            showId = parentId,
                            season = season,
                            episode = episode,
                            tmdbId = showTmdbId
                        )
                    }
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "markSeasonWatched trakt failed s=$season",
                        e
                    )
                }
            }

            // 6. BingeCat, step 2's fourth leg: the season long-press is one
            // `seasons[]` entry, so the whole season is one write. Its gate
            // (ready + history:write) decides whether a request is attempted
            // at all, and its failures are swallowed like the legs above.
            runCatchingCancellable {
                bingecatRepository.pushWatchedSeason(
                    showImdbId = parentId,
                    season = season,
                    title = showName.takeIf { it.isNotBlank() },
                    tmdbId = showTmdbId
                )
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "markSeasonWatched bingecat failed s=$season",
                    e
                )
            }

            // Anime progress fan-out through the same queue the player uses
            // (spec 2026-12-16, F2.4), gated on the Animation genre.
            runCatchingCancellable {
                val isAnime = com.kennyb1201.kbstream.data.animethemes.AnimeThemeRules.isAnime(
                    _tmdbDetail.value?.genres.orEmpty().map { genre -> genre.id }
                )
                if (isAnime) {
                    com.kennyb1201.kbstream.data.anime.AnimeProgressFanout.recordEpisodes(
                        context = getApplication(),
                        showTitle = showName,
                        season = season,
                        episodes = validEpisodes,
                        isAnime = true
                    )
                }
            }.onFailure { e ->
                Log.w("KBStream", "markSeasonWatched anime fanout failed s=$season", e)
            }

            refreshPostersAfterWatchedChange()

            // This path writes its own DB rows and pushes its own tracker
            // records - it never runs through WatchedStatusRepository, which
            // is the only other place that could signal Home. Home does not
            // ON_RESUME for in-app navigation, so without this the marked
            // episodes' Continue Watching cards sat on the rail until the
            // next incidental refresh. Fire-and-forget; the feed-lag retry
            // window covers Simkl's own lag behind this push.
            ContinueWatchingRefreshBus.requestRefresh()
        }
    }

    /**
     * Long-press "Mark as Unwatched" on a season chip: deletes every local
     * completed row for that season, drops the derived watched keys from
     * memory so the badges clear instantly, and mirrors the removal to
     * SIMKL episode-by-episode when connected.
     */
    fun markSeasonUnwatched(
        season: Int,
        episodeNumbers: List<Int>
    ) {
        val parentId = imdbId
        if (parentId.isBlank() || season < 0) return

        val validEpisodes =
            episodeNumbers.filter { it > 0 }.distinct()
        if (validEpisodes.isEmpty()) return

        // The keys this un-watch clears, taken out and fenced BEFORE the first
        // write starts (F1, 2026-11-12): the delete below lands on another
        // thread and its collector rebuilds the set the moment it does, so a
        // fence raised afterwards loses the race it has to win.
        val removeKeys = watchedKeysFor(parentId, season, validEpisodes)
        _watchedEpisodeKeys.value = _watchedEpisodeKeys.value - removeKeys
        updateBingeEstimate()
        noteRemovedKeys(removeKeys)

        viewModelScope.launch {
            val showName =
                _meta.value?.name?.ifBlank {
                    _tmdbDetail.value?.name
                        ?: _tmdbDetail.value?.title
                        ?: ""
                } ?: _tmdbDetail.value?.name
                ?: _tmdbDetail.value?.title
                ?: ""
            // Synthetic addon-videos detail carries a -1 sentinel id; it is
            // not a real TMDB id and must never reach Simkl.
            val showTmdbId =
                _tmdbDetail.value?.id?.takeIf { it > 0 }

            // 1. One unmark funnel (spec 2026-12-16, F1): local tombstone +
            // delete, override clear + stamp, whole-show rewrite, and the
            // four-leg park-before-send all live in the repository, the same
            // core the player picker uses.
            runCatchingCancellable {
                watchedStatusRepository.markEpisodesUnwatchedLocal(
                    id = parentId,
                    type = "series",
                    season = season,
                    episodes = validEpisodes,
                    showName = showName,
                    tmdbId = showTmdbId
                )
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "markSeasonUnwatched repository unmark failed s=$season",
                    e
                )
            }

            // 2. The keys are already out of the set and fenced by the caller;
            // bring the stale tracker slices in line with the same removal.
            val removePairs =
                validEpisodes.map { episode ->
                    season to episode
                }.toSet()
            forgetTrackerPairs(removePairs)

            // The show is no longer completed but still has watched
            // episodes, so record started-but-unfinished: the badge becomes
            // the eye at once - on this screen and on every poster - instead
            // of keeping the completed checkmark from the cached Simkl
            // snapshot / the old on-disk row.
            if (_simklWatchedEpisodes.value.isNotEmpty() ||
                _watchedEpisodeKeys.value.isNotEmpty()
            ) {
                runCatchingCancellable {
                    watchedStatusRepository.markPartiallyWatchedLocal(
                        parentId,
                        "series"
                    )
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "markPartiallyWatchedLocal failed after unmark",
                        e
                    )
                }
            }

            refreshPostersAfterWatchedChange()
            ContinueWatchingRefreshBus.requestRefresh()

            // Confirmed (F1, 2026-11-12): the unmark funnel has returned and
            // the owed removes are durably parked, so a rebuild can no longer
            // read the cleared episodes back from a stale snapshot.
            settleRemovedKeys(removeKeys)
        }
    }

    /**
     * Re-writes the trackers after part of a manually whole-show-marked
     * series is unmarked.
     *
     * A "Mark as Watched" / "Mark Entire Series as Watched" on a series
     * stores the show on Simkl and MDBList as ONE show-level record (ids
     * only; the trackers expand it across every episode themselves). Neither
     * tracker can clear that record with an episode-level removal - which is
     * why unmarking a single season cleared the app while Simkl and MDBList
     * kept showing the whole show as watched. The record has to be rewritten
     * the way it was written: drop the whole show, then re-add exactly the
     * episodes that are still marked watched ([removed] excluded).
     */
    private suspend fun rewriteTrackersAfterPartialUnmark(
        parentId: String,
        showTmdbId: Int?,
        title: String,
        removed: Set<Pair<Int, Int>>
    ) {
        // What is still watched: this device's completed rows merged with
        // Simkl's per-episode snapshot (a cached read, no extra round trip),
        // minus the episodes just unmarked.
        val localPairs =
            runCatchingCancellable {
                historyDao.getCompletedForParents(
                    localHistoryParentIds(parentId)
                )
            }.getOrDefault(
                emptyList()
            ).mapNotNull { row ->
                val season =
                    row.season
                val episode =
                    row.episode

                if (season != null && episode != null) {
                    season to episode
                } else {
                    null
                }
            }

        val simklPairs =
            runCatchingCancellable {
                simklRepository.getWatchedEpisodesForShowByImdb(
                    imdbId = parentId,
                    tmdbId = showTmdbId
                )
            }.getOrNull()

        // This rewrite REPLACES what the account holds with the list built
        // below, so it may only run on an answered read: rebuilding "still
        // watched" from a read that did not answer would clear episodes Simkl
        // still has (spec 2026-11-23, F1). The local unmark already happened;
        // leaving the tracker records alone is the recoverable outcome.
        if (
            simklPairs == null &&
            simklRepository.isConfigured() &&
            simklRepository.hasToken()
        ) {
            Log.w(
                "KBStream",
                "rewriteTrackers skipped: simkl no-answer parent=$parentId"
            )
            refreshPostersAfterWatchedChange()
            return
        }

        val remainingBySeason =
            (localPairs + simklPairs.orEmpty())
                .filterNot { pair -> pair in removed }
                .groupBy(
                    keySelector = { pair -> pair.first },
                    valueTransform = { pair -> pair.second }
                )
                .mapValues { (_, episodes) ->
                    episodes.distinct().sorted()
                }

        val imdbId =
            parentId.takeIf { it.startsWith("tt") }
        val titleOrNull =
            title.takeIf { it.isNotBlank() }
        val appContext =
            getApplication<Application>()

        if (
            simklRepository.isConfigured() &&
            simklRepository.hasToken()
        ) {
            runCatchingCancellable {
                simklRepository.removeWatchedShow(
                    showImdbId = parentId,
                    title = titleOrNull,
                    tmdbId = showTmdbId
                )
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "rewriteTrackers unmark simkl failed",
                    e
                )
            }

            remainingBySeason.forEach { (season, episodes) ->
                runCatchingCancellable {
                    simklRepository.pushWatchedSeason(
                        showImdbId = parentId,
                        season = season,
                        episodes = episodes,
                        title = titleOrNull,
                        tmdbId = showTmdbId
                    )
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "rewriteTrackers re-mark simkl failed s=$season",
                        e
                    )
                }
            }
        }

        // BingeCat is rewritten the same way, because a whole-show mark is one
        // ids-only entry there too: drop the show, then re-add the episodes
        // that are still watched.
        runCatchingCancellable {
            val bingecat = bingecatRepository
            bingecat.removeWatchedShow(
                showImdbId = parentId,
                tmdbId = showTmdbId
            )
            remainingBySeason.forEach { (season, episodes) ->
                bingecat.pushWatchedEpisodes(
                    showImdbId = parentId,
                    season = season,
                    episodes = episodes,
                    title = titleOrNull,
                    tmdbId = showTmdbId
                )
            }
        }.onFailure { e ->
            Log.e(
                "KBStream",
                "rewriteTrackers bingecat rewrite failed",
                e
            )
        }

        if (MdbListClient.isConfigured(appContext)) {
            runCatchingCancellable {
                MdbListClient.removeWatchedShow(
                    appContext,
                    imdbId = imdbId,
                    tmdbId = showTmdbId
                )
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "rewriteTrackers unmark mdblist failed",
                    e
                )
            }

            remainingBySeason.forEach { (season, episodes) ->
                runCatchingCancellable {
                    MdbListClient.pushWatchedEpisodes(
                        appContext,
                        imdbId = imdbId,
                        tmdbId = showTmdbId,
                        season = season,
                        episodes = episodes
                    )
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "rewriteTrackers re-mark mdblist failed s=$season",
                        e
                    )
                }
            }
        }

        // Trakt: drop the whole-show record, then re-mark only what is still
        // watched - the same two-step rewrite as the other trackers.
        val trakt = traktRepository
        if (trakt.isConfigured() && trakt.hasToken()) {
            runCatchingCancellable {
                trakt.removeWatchedShow(showId = parentId, tmdbId = showTmdbId)
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "rewriteTrackers unmark trakt failed",
                    e
                )
            }

            remainingBySeason.forEach { (season, episodes) ->
                runCatchingCancellable {
                    episodes.forEach { episode ->
                        trakt.pushWatchedEpisode(
                            showId = parentId,
                            season = season,
                            episode = episode,
                            tmdbId = showTmdbId
                        )
                    }
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "rewriteTrackers re-mark trakt failed s=$season",
                        e
                    )
                }
            }
        }

        Log.i(
            "KBStream",
            "rewriteTrackers finished parent=$parentId seasons=${remainingBySeason.size} removed=${removed.size}"
        )

        // This path returns early from the unmark flows, so it has to repaint
        // the poster rows itself.
        refreshPostersAfterWatchedChange()
    }

    /**
     * The subset of [numbers] that has provably aired in [season] - the
     * fail-closed write rule of spec 2026-11-23 (F3).
     *
     * The menu builders hand in aired-only numbers already, but they are three
     * separate readers of the same rule (TV chip, TV episode card, phone menus)
     * and this is the one place every mark passes through before it becomes a
     * local row and a tracker push. "Cannot prove it aired" now removes the
     * episode instead of keeping it: no detail payload, no provable range, a
     * missing date, or a season past the show's next-episode pointer all mark
     * nothing. That last one is what swept next week's episode into every
     * tracker from "Mark Entire Series as Watched".
     */
    private fun airedEpisodeNumbers(
        season: Int,
        numbers: List<Int>
    ): List<Int> {
        // Fail CLOSED (spec 2026-11-23, F3). This is the one place every mark
        // passes through, and a mark writes a local row and fans out to the
        // trackers - so an episode is written only when something proves it
        // aired. No detail payload, or no provable range for this season, marks
        // nothing rather than everything.
        val detail = _tmdbDetail.value ?: return emptyList()
        val summary = detail.seasons
            .firstOrNull { it.seasonNumber == season }
        val aired = DetailSeasonEpisodes.numbers(
            season = season,
            loadedSeason = _loadedSeason.value,
            episodes = _episodes.value,
            episodeCount = summary?.episodeCount,
            seasonAirDate = summary?.airDate,
            nextEpisodeToAir = detail.nextEpisodeToAir,
            airDatesTrusted = season !in DetailSeasonEpisodes.staleSeasons(detail),
            finished = DetailSeasonEpisodes.isFinished(
                status = detail.status,
                lastEpisodeAirDate = detail.lastEpisodeToAir?.airDate
            )
        ) ?: return emptyList()
        val airedSet = aired.toSet()
        return numbers.filter { it in airedSet }
    }

    /**
     * Cleans the (season -> episode numbers) map the episode/season chip
     * menus hand in: drops invalid entries and sorts/dedupes the numbers so
     * a whole-series mark cannot write the same row twice.
     *
     * It also drops episodes that have not aired, season by season, for the
     * same reason the per-season action does: a whole-series mark is the
     * widest sweep this screen offers, and a currently-airing (or unloaded,
     * still-airing) season must not be pushed to the trackers as finished.
     */
    private fun normalizeSeasonEpisodes(
        seasonEpisodes: List<Pair<Int, List<Int>>>
    ): List<Pair<Int, List<Int>>> =
        seasonEpisodes
            .map { (season, episodes) ->
                season to airedEpisodeNumbers(season, episodes)
                    .filter { it > 0 }
                    .distinct()
                    .sorted()
            }
            .filter { (season, episodes) ->
                season >= 0 && episodes.isNotEmpty()
            }
            .distinctBy { it.first }

    /**
     * Long-press "Mark Entire Series as Watched" (episode / season chip
     * menus): the one-shot answer for shows with a lot of seasons. Writes a
     * completed local row for every episode the caller could enumerate,
     * drops the title's resume rows so nothing is left half-watched in
     * Continue Watching, and records the whole-show watched override — which
     * is also what mirrors the mark to SIMKL and MDBList (one call each),
     * syncs it to the other devices, and paints the poster checkmark.
     *
     * An empty [seasonEpisodes] still marks the show on the trackers and the
     * poster; it just cannot paint per-episode state locally.
     */
    fun markSeriesWatched(
        seasonEpisodes: List<Pair<Int, List<Int>>>
    ) {
        val parentId = imdbId
        if (parentId.isBlank()) return

        val seasonsToMark =
            normalizeSeasonEpisodes(seasonEpisodes)

        // Nothing provably aired (F3): write nothing at all - no local rows, no
        // whole-show override on the poster, no tracker record. The old filter
        // failed open here and marked everything it could not date.
        if (seasonsToMark.isEmpty()) {
            Log.i(
                "KBStream",
                "markSeriesWatched skipped: no provably aired episodes parent=$parentId"
            )
            return
        }

        // Did the aired filter actually take episodes out? If it did, this is
        // a show with episodes still to come, and the tracker half below must
        // not use the whole-show endpoint - it expands server-side across the
        // show's whole run, including next week's episode. The per-season
        // pushes cover exactly what was marked locally instead.
        val sweptUnaired =
            seasonEpisodes.sumOf { (_, episodes) -> episodes.count { it > 0 } } >
                seasonsToMark.sumOf { (_, episodes) -> episodes.size }

        viewModelScope.launch {
            val showName =
                _meta.value?.name?.ifBlank {
                    _tmdbDetail.value?.name
                        ?: _tmdbDetail.value?.title
                        ?: ""
                } ?: _tmdbDetail.value?.name
                ?: _tmdbDetail.value?.title
                ?: ""
            val posterUrl =
                _meta.value?.poster?.takeIf {
                    it.isNotBlank()
                } ?: _tmdbDetail.value?.posterPath
                ?.let {
                    TmdbRepository.POSTER_BASE + it
                }
            // Synthetic addon-videos detail carries a -1 sentinel id; it is
            // not a real TMDB id and must never reach Simkl.
            val showTmdbId =
                _tmdbDetail.value?.id?.takeIf { it > 0 }

            val now =
                System.currentTimeMillis()

            // 1. Local: one completed row per episode, so the season and
            // episode badges survive the next load()/restart. One bulk write,
            // not one transaction per episode.
            //
            // Existing completion stamps are read in one batch first, so a
            // re-mark of a season the viewer already finished keeps each
            // episode's original "recently watched" position instead of
            // jumping the whole show to the top of the rail.
            val existingCompletedAtByKey =
                runCatchingCancellable {
                    historyDao.getByIds(
                        seasonsToMark.flatMap { (season, episodes) ->
                            episodes.mapNotNull { episode ->
                                WatchedEpisodeState.buildEpisodeKey(
                                    parentId = parentId,
                                    season = season,
                                    episode = episode
                                )
                            }
                        }
                    )
                }.getOrDefault(emptyList())
                    .mapNotNull { entity ->
                        entity.completedAt?.let { entity.id to it }
                    }
                    .toMap()

            val rows =
                seasonsToMark.flatMap { (season, episodes) ->
                    episodes.mapNotNull { episode ->
                        WatchedEpisodeState
                            .buildEpisodeKey(
                                parentId = parentId,
                                season = season,
                                episode = episode
                            )
                            ?.let { key ->
                                WatchHistoryEntity(
                                    id = key,
                                    parentId = parentId,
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
                                    // A MARK, not a watch (see WatchHistoryEntity.markedWatched).
                                    markedWatched = true
                                )
                            }
                    }
                }

            if (rows.isNotEmpty()) {
                runCatchingCancellable {
                    historyDao.upsertAll(
                        rows
                    )
                }.onSuccess {
                    // Same mirror as the per-episode mark: the markers have to
                    // reach the cloud, or a stale resume write for the same
                    // episode key outranks them on the next pull.
                    rows.forEach { row ->
                        runCatching { SupabaseSync.enqueueHistory(row) }
                    }
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "markSeriesWatched rows failed count=${rows.size}",
                        e
                    )
                }
            }

            // 2. The show has nothing left to resume: drop the resume rows and
            // the in-memory copies the hero / episode chips read, so the page
            // stops offering "Resume S5E3" on an episode that is now watched.
            runCatchingCancellable {
                val parents = localHistoryParentIds(parentId)

                // Every in-progress row for the show, captured before the
                // delete so their cloud copies can end with them.
                val resumeRowsBefore =
                    historyDao.getInProgressForParents(parents)

                historyDao.deleteResumeRowsForParents(parents)

                endCloudResumeRows(resumeRowsBefore)
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "markSeriesWatched resume cleanup failed",
                    e
                )
            }

            _inProgressByStreamId.value =
                emptyMap()
            _resumeInfo.value =
                null
            publishPlayButtonLabel()

            // The local half is DONE - rows written, resume rows gone - so Home
            // is told now, not after the tracker pushes below.
            //
            // Field 2026-12-07 (TV Home rail): a whole-show mark from the
            // episode list wrote its rows and dropped its resume rows, but the
            // only signal Home could get was the whole-show override's
            // repository call further down this same coroutine - late, and lost
            // outright when a Back press cancelled this viewModelScope first. A
            // per-season mark had the same shape, with its one signal after the
            // Simkl/MDBList/Trakt/BingeCat pushes. The write was never the
            // problem: the Continue Watching pass the history table's own
            // invalidation started reused the watched state its previous pass
            // had cached (cleared only by a refresh) and resolved the show at
            // the episode the viewer had just watched.
            ContinueWatchingRefreshBus.requestRefresh()

            // 3. Optimistic in-memory state so the badges light up instantly.
            val pairs =
                seasonsToMark
                    .flatMap { (season, episodes) ->
                        episodes.map { episode ->
                            season to episode
                        }
                    }
                    .toSet()

            val addedKeys =
                pairs.mapNotNull { (season, episode) ->
                    WatchedEpisodeState.buildEpisodeKey(
                        parentId = parentId,
                        season = season,
                        episode = episode
                    )
                }.toSet()
            _watchedEpisodeKeys.value = _watchedEpisodeKeys.value + addedKeys
            updateBingeEstimate()
            noteAddedKeys(addedKeys)
            _simklWatchedEpisodes.value =
                _simklWatchedEpisodes.value + pairs
            _simklSeriesWatched.value = true

            // Anime progress fan-out per marked season (F2.4), Animation gate.
            runCatchingCancellable {
                val isAnime = com.kennyb1201.kbstream.data.animethemes.AnimeThemeRules.isAnime(
                    _tmdbDetail.value?.genres.orEmpty().map { genre -> genre.id }
                )
                if (isAnime) {
                    seasonsToMark.forEach { (markedSeason, markedEpisodes) ->
                        com.kennyb1201.kbstream.data.anime.AnimeProgressFanout.recordEpisodes(
                            context = getApplication(),
                            showTitle = showName,
                            season = markedSeason,
                            episodes = markedEpisodes,
                            isAnime = true
                        )
                    }
                }
            }.onFailure { e ->
                Log.w("KBStream", "markSeriesWatched anime fanout failed", e)
            }

            // 4. Whole-show mark: local override (poster checkmark) + SIMKL
            // whole-show push + MDBList whole-show push + cross-device sync.
            runCatchingCancellable {
                watchedStatusRepository.markWatchedLocal(
                    id = parentId,
                    type = "series",
                    title = showName,
                    posterUrl = posterUrl
                )
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "markSeriesWatched override failed",
                    e
                )
            }

            // 5. Drop any paused SIMKL session for the show, or the remote
            // feed re-adds it to Continue Watching on the next refresh.
            runCatchingCancellable {
                simklRepository.deletePlaybackSessionsForParent(
                    parentId = parentId,
                    title = showName.takeIf { it.isNotBlank() }
                )
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "markSeriesWatched simkl session cleanup failed",
                    e
                )
            }

            // 6. Whole-show push to the trackers. Closing the paused session
            // above is NOT enough: Simkl's Continue Watching feed is built
            // from two tables, and for a series the card normally comes from
            // the "watching" library (getContinueWatching's
            // source = "watching", carrying a next-episode pointer) rather
            // than from the playback table this    function used to be the only
            // one to touch. So a fully-marked show stayed in "watching" and
            // came straight back on the next rail refresh. The whole-show
            // write moves it to Simkl's completed list, and its impl closes
            // any open playback session too - leaving step 5 as the
            // belt-and-braces for a push that fails.
            if (
                simklRepository.isConfigured() &&
                simklRepository.hasToken()
            ) {
                runCatchingCancellable {
                    if (sweptUnaired) {
                        seasonsToMark.forEach { (season, episodes) ->
                            simklRepository.pushWatchedSeason(
                                showImdbId = parentId,
                                season = season,
                                episodes = episodes,
                                title = showName.takeIf { it.isNotBlank() },
                                tmdbId = showTmdbId
                            )
                        }
                    } else {
                        simklRepository.pushWatchedShow(
                            showImdbId = parentId,
                            title = showName.takeIf { it.isNotBlank() },
                            tmdbId = showTmdbId
                        )
                    }
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "markSeriesWatched simkl show push failed",
                        e
                    )
                }
            }

            // BingeCat, the same whole-show write (or the same per-season
            // episode lists when unaired seasons were swept). One batch per
            // season/list: the action is one mark, not one call per episode.
            runCatchingCancellable {
                val bingecat = bingecatRepository
                val markTitle = showName.takeIf { it.isNotBlank() }
                if (sweptUnaired) {
                    seasonsToMark.forEach { (season, episodes) ->
                        bingecat.pushWatchedEpisodes(
                            showImdbId = parentId,
                            season = season,
                            episodes = episodes,
                            title = markTitle,
                            tmdbId = showTmdbId
                        )
                    }
                } else {
                    bingecat.pushWatchedShow(
                        showImdbId = parentId,
                        title = markTitle,
                        tmdbId = showTmdbId
                    )
                }
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "markSeriesWatched bingecat show push failed",
                    e
                )
            }

            if (MdbListClient.isConfigured(getApplication())) {
                runCatchingCancellable {
                    if (sweptUnaired) {
                        seasonsToMark.forEach { (season, episodes) ->
                            MdbListClient.pushWatchedEpisodes(
                                context = getApplication(),
                                imdbId = parentId.takeIf { it.startsWith("tt") },
                                tmdbId = showTmdbId,
                                season = season,
                                episodes = episodes
                            )
                        }
                    } else {
                        MdbListClient.pushWatchedShow(
                            getApplication(),
                            imdbId = parentId.takeIf { it.startsWith("tt") },
                            tmdbId = showTmdbId
                        )
                    }
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "markSeriesWatched mdblist show push failed",
                        e
                    )
                }
            }

            refreshPostersAfterWatchedChange()
        }
    }

    /**
     * Ends the CLOUD copies of resume rows a mark-watched just deleted
     * locally.
     *
     * A local delete used to be invisible to the sync layer, and the pull
     * merge rules the other way: `applyHistoryRow` lets the remote row win
     * whenever it is newer than the local one, and a DELETED local row has no
     * timestamp at all - so any surviving cloud copy came straight back on the
     * next pull or realtime event. That is how an episode the user had just
     * marked watched came back with its progress bar (and with its Continue
     * Watching card), while the completed marker stayed put: the marker is a
     * different row, so the checkmark and the bar showed at once.
     *
     * Only ids that are GONE locally are sent: when the completed marker
     * reused the resume row's id, the row still exists and its cloud copy must
     * stay - the caller has just republished it as the completed version.
     */
    private suspend fun endCloudResumeRows(candidates: List<WatchHistoryEntity>) {
        if (candidates.isEmpty()) return

        val removedIds =
            candidates
                .map { it.id }
                .distinct()
                .filter { id ->
                    runCatchingCancellable { historyDao.getById(id) }
                        .getOrNull() == null
                }

        if (removedIds.isEmpty()) return

        SupabaseSync.deleteHistoryRows(removedIds)
        Log.i(
            "KBStream",
            "resume cleanup: ended ${removedIds.size} cloud row(s)"
        )
    }

    /**
     * Long-press "Mark Entire Series as Unwatched" (episode / season chip
     * menus): deletes every local completed row for the show, clears the
     * in-memory episode state so the badges clear instantly, and removes the
     * whole show from SIMKL history / MDBList via the same whole-show
     * unmark the poster menu uses.
     */
    fun markSeriesUnwatched() {
        val parentId = imdbId
        if (parentId.isBlank()) return

        // Fenced before the first delete, for the same reason as the per-episode
        // and per-season paths (F1, 2026-11-12).
        val removedSeriesKeys =
            _watchedEpisodeKeys.value
                .filter { key -> key.startsWith("$parentId:") }
                .toSet()
        _watchedEpisodeKeys.value =
            _watchedEpisodeKeys.value - removedSeriesKeys
        updateBingeEstimate()
        noteRemovedKeys(removedSeriesKeys)

        viewModelScope.launch {
            // 1. Local: every completed row for this show, whatever season or
            // episode numbers they were written with.
            runCatchingCancellable {
                historyDao.deleteCompletedForParents(
                    localHistoryParentIds(parentId)
                )
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "markSeriesUnwatched delete failed",
                    e
                )
            }

            // 2. The keys are already out and fenced (the caller did that
            // before the delete); the slices the rebuild unions still hold the
            // show, so they go too (F1, 2026-11-12).
            _completedEpisodeIds.value =
                emptySet()
            _simklWatchedEpisodes.value =
                emptySet()
            _simklSeriesWatched.value = false
            mdbListWatchedEpisodes =
                emptySet()
            traktWatchedEpisodes =
                emptySet()

            // 3. Whole-show unmark: override removed + SIMKL history delete +
            // MDBList removal.
            runCatchingCancellable {
                watchedStatusRepository.markUnwatchedLocal(
                    parentId,
                    "series"
                )
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "markSeriesUnwatched override failed",
                    e
                )
            }

            refreshPostersAfterWatchedChange()

            // Confirmed (F1, 2026-11-12).
            settleRemovedKeys(removedSeriesKeys)
        }
    }

    /**
     * Long-press "Mark as Watched" on an episode card: marks exactly one
     * episode locally and on SIMKL (reuses the season machinery with a
     * single-episode list).
     */
    fun markEpisodeWatched(
        season: Int,
        episode: Int,
        episodeStreamId: String? = null
    ) {
        markSeasonWatched(
            season = season,
            episodeNumbers = listOf(episode),
            episodeStreamIds =
                episodeStreamId?.let { listOf(it) }.orEmpty()
        )
    }

    /**
     * Long-press "Mark as Unwatched" on an episode card: clears exactly one
     * episode locally and on SIMKL, leaving the rest of the season alone.
     */
    fun markEpisodeUnwatched(
        season: Int,
        episode: Int
    ) {
        markSpecificEpisodesUnwatched(
            season = season,
            episodeNumbers = listOf(episode)
        )
    }

    /**
     * Self-heal for marks that were never aired (spec 2026-11-23, F4).
     *
     * A bulk mark used to sweep an episode into the local rows and every
     * tracker before its air date, and nothing afterwards took it back out:
     * Kenny's Simpsons page carried next week's episodes as watched. The one
     * case a date can PROVE wrong is a local completed row whose episode air
     * date is strictly in the future, so those rows are unmarked through
     * exactly the fan-out a manual unmark uses - local delete, tracker slices
     * and tracker removal together, fenced by `settleRemovedKeys` so a rebuild
     * cannot read the mark straight back.
     *
     * Null-dated episodes are never touched: a date that does not parse is the
     * one thing that cannot prove anything either way. Only the loaded season is
     * checked, because it holds the only listing whose dates are in hand - the
     * heal costs no fetch. One line per healed show, so a paste shows it ran.
     */
    private suspend fun healFutureDatedMarks(
        parentId: String,
        season: Int?,
        episodes: List<ResolvedEpisode>
    ) {
        if (parentId.isBlank() || season == null || season < 0 || episodes.isEmpty()) return

        val futureNumbers =
            episodes
                .filter { DetailSeasonEpisodes.provablyFuture(it.airDate) }
                .map { it.episodeNumber }
                .filter { it > 0 }
                .toSet()
        if (futureNumbers.isEmpty()) return

        val completed =
            runCatchingCancellable {
                historyDao.getCompletedForParents(localHistoryParentIds(parentId))
            }.getOrDefault(emptyList())

        val healed =
            completed
                .filter { row ->
                    val rowSeason = row.season
                    val rowEpisode = row.episode
                    rowSeason == season && rowEpisode != null && rowEpisode in futureNumbers
                }
                .mapNotNull { row -> row.episode }
                .distinct()
                .sorted()
        if (healed.isEmpty()) return

        Log.i(
            "KBStream",
            "healed ${healed.size} future-dated marks parent=$parentId s=$season numbers=$healed"
        )
        markSpecificEpisodesUnwatched(
            season = season,
            episodeNumbers = healed
        )
    }

    /**
     * Long-press "Mark Previous as Watched" on an episode card: marks every
     * episode before the pressed one in the same season (1..episode-1).
     */
    fun markPreviousWatched(
        season: Int,
        episode: Int
    ) {
        if (episode <= 1) return
        markSeasonWatched(
            season = season,
            episodeNumbers = (1 until episode).toList()
        )
    }

    /**
     * Long-press "Mark Previous as Unwatched" on an episode card: clears
     * every episode before the pressed one in the same season.
     */
    fun markPreviousUnwatched(
        season: Int,
        episode: Int
    ) {
        if (episode <= 1) return
        markSpecificEpisodesUnwatched(
            season = season,
            episodeNumbers = (1 until episode).toList()
        )
    }

    /**
     * Shared core for un-marking an arbitrary set of episodes: deletes the
     * matching local completed rows, drops the derived watched keys / SIMKL
     * pairs from memory so the badges clear instantly, and mirrors the
     * removal to SIMKL when connected.
     */
    private fun markSpecificEpisodesUnwatched(
        season: Int,
        episodeNumbers: List<Int>
    ) {
        val parentId = imdbId
        if (parentId.isBlank() || season < 0) return

        val validEpisodes =
            episodeNumbers.filter { it > 0 }.distinct()
        if (validEpisodes.isEmpty()) return

        // Out of the set and fenced BEFORE the first write (F1, 2026-11-12):
        // the deletes below land on another thread, and the collector that
        // rebuilds the set fires the moment the first one does.
        val removeKeys = watchedKeysFor(parentId, season, validEpisodes)
        _watchedEpisodeKeys.value = _watchedEpisodeKeys.value - removeKeys
        updateBingeEstimate()
        noteRemovedKeys(removeKeys)

        viewModelScope.launch {
            val showName =
                _meta.value?.name?.ifBlank {
                    _tmdbDetail.value?.name
                        ?: _tmdbDetail.value?.title
                        ?: ""
                } ?: _tmdbDetail.value?.name
                ?: _tmdbDetail.value?.title
                ?: ""
            // Synthetic addon-videos detail carries a -1 sentinel id; it is
            // not a real TMDB id and must never reach Simkl.
            val showTmdbId =
                _tmdbDetail.value?.id?.takeIf { it > 0 }

            // 1. One unmark funnel (spec 2026-12-16, F1): the repository owns
            // the tombstone + local delete, the override clear + stamp, the
            // whole-show rewrite, and the four-leg park-before-send.
            runCatchingCancellable {
                watchedStatusRepository.markEpisodesUnwatchedLocal(
                    id = parentId,
                    type = "series",
                    season = season,
                    episodes = validEpisodes,
                    showName = showName,
                    tmdbId = showTmdbId
                )
            }.onFailure { e ->
                Log.e(
                    "KBStream",
                    "markSpecificEpisodesUnwatched repository unmark failed s=$season",
                    e
                )
            }

            // 2. The keys are already out of the set and fenced by the caller;
            // bring the stale tracker slices in line with the same removal.
            val removePairs =
                validEpisodes.map { episode ->
                    season to episode
                }.toSet()
            forgetTrackerPairs(removePairs)

            // The show is no longer completed but still has watched
            // episodes, so record started-but-unfinished: the badge becomes
            // the eye at once - on this screen and on every poster - instead
            // of keeping the completed checkmark from the cached Simkl
            // snapshot / the old on-disk row.
            if (_simklWatchedEpisodes.value.isNotEmpty() ||
                _watchedEpisodeKeys.value.isNotEmpty()
            ) {
                runCatchingCancellable {
                    watchedStatusRepository.markPartiallyWatchedLocal(
                        parentId,
                        "series"
                    )
                }.onFailure { e ->
                    Log.e(
                        "KBStream",
                        "markPartiallyWatchedLocal failed after unmark",
                        e
                    )
                }
            }

            refreshPostersAfterWatchedChange()

            // Unmark is symmetric: the title must return to Continue Watching
            // promptly rather than minutes later.
            ContinueWatchingRefreshBus.requestRefresh()

            // Confirmed (F1, 2026-11-12): the unmark funnel has returned and
            // the owed removes are durably parked.
            settleRemovedKeys(removeKeys)
        }
    }

    suspend fun resolveImdbId(tmdbId: Int, type: String): String? =
        tmdbRepository.resolveImdbId(tmdbId, type.lowercase())

    /** Full poster URL for the loaded title (null when unavailable). */
    fun currentPosterUrl(): String? =
        _tmdbDetail.value?.posterPath
            ?.takeIf { it.isNotBlank() }
            ?.let { TmdbRepository.POSTER_BASE + it }

}

/**
 * One poster row this page resolves watched state for.
 *
 * Identity is the TMDB id plus the media type - the same pair the badge key
 * math resolves ([WatchedStatusKeys]) - which is all the pass needs to
 * de-duplicate its list and compare it before publishing.
 */
private data class PosterWatchItem(
    val tmdbId: Int,
    val mediaType: String
)
