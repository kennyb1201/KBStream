package com.kennyb1201.kbstream.ui.kb

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.Meta
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.kb.KBContentItem
import com.kennyb1201.kbstream.data.kb.KBContentLoader
import com.kennyb1201.kbstream.data.kb.KBBadgeCandidate
import com.kennyb1201.kbstream.data.kb.KBBadgeTarget
import com.kennyb1201.kbstream.data.kb.KB_BADGE_TARGET_LIMIT
import com.kennyb1201.kbstream.data.kb.kbBadgeItemKey
import com.kennyb1201.kbstream.data.kb.planKbBadgePass
import com.kennyb1201.kbstream.data.kb.KBFolder
import com.kennyb1201.kbstream.data.kb.KBFilters
import com.kennyb1201.kbstream.data.kb.KBRail
import com.kennyb1201.kbstream.data.kb.kbMostVotedSort
import com.kennyb1201.kbstream.data.kb.kbDiscoverFilters
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.tmdb.BrowseRailCache
import com.kennyb1201.kbstream.data.tmdb.HeroArtwork
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbDiscoverItem
import com.kennyb1201.kbstream.data.tmdb.TmdbHeroArtworkRepository
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.alternatePosterPath
import com.kennyb1201.kbstream.data.tmdb.displayDescription
import com.kennyb1201.kbstream.data.tmdb.displayRating
import com.kennyb1201.kbstream.data.tmdb.displayRuntime
import com.kennyb1201.kbstream.data.tmdb.director
import com.kennyb1201.kbstream.data.tmdb.releaseYear
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import com.kennyb1201.kbstream.ui.components.LandscapeArtRequest
import com.kennyb1201.kbstream.ui.components.landscapeArtFor
import com.kennyb1201.kbstream.ui.components.landscapeArtKey
import com.kennyb1201.kbstream.ui.components.landscapeArtUrls
import com.kennyb1201.kbstream.ui.components.resolveFanartLandscapeArt
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.kb.KBRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Per-rail load-more state, mirroring StudioScreen's paging model. */
data class KBRailPagingState(
    val hasMore: Boolean = false,
    val isLoadingMore: Boolean = false,
    // A load-more that did not land stops the automatic sentinel (otherwise
    // the next composition re-fires it in a loop) and paints a retry tail.
    val loadFailed: Boolean = false,
    // True for a TMDB-backed rail (discover/list), i.e. one that pages. Fixed
    // single-page sources do not paint an end-of-list tail.
    val isPaged: Boolean = false
)

/**
 * Loads one KB folder: every source becomes a rail; the hero mirrors
 * Home's exactly (TMDB meta + clearlogo/backdrop artwork + inline trailer)
 * so a FOLLOW_LAYOUT folder is a true replica of the home screen.
 */
@HiltViewModel
class KBFolderViewModel @Inject constructor(
    application: Application,
    private val tmdbRepository: TmdbRepository,
    private val repository: KBRepository,
    private val heroArtworkRepository: TmdbHeroArtworkRepository,
    // Constructed by the graph now (spec 2026-11-22, item 3): it used to build
    // its own TMDB/addon/Trakt accessors from the Application it was handed.
    private val contentLoader: KBContentLoader
) : AndroidViewModel(application) {

    private val watchedStatusRepository = WatchedStatusRepository(application)

    init {
        observeProfileSwitches()
    }

    data class UiState(
        val folder: KBFolder? = null,
        val showAllTab: Boolean = false,
        val rails: List<KBRail> = emptyList(),
        val pagingStates: Map<String, KBRailPagingState> = emptyMap(),
        val isLoading: Boolean = true,
        val error: String? = null,
        /** Labels of sources that failed while the rest of the folder answered. */
        val failedSources: List<String> = emptyList(),
        /** True once every source has answered (rails can still page after). */
        val railsComplete: Boolean = false
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    // Selected source tab: null = "All" (every rail) when showAllTab is on.
    private val _selectedSourceId = MutableStateFlow<String?>(null)
    val selectedSourceId: StateFlow<String?> = _selectedSourceId.asStateFlow()

    // TMDB id -> imdb id, filled as rails load so watched badges and the
    // context menu key off the same imdb ids the rest of the app uses.
    private val _resolvedIds = MutableStateFlow<Map<String, String>>(emptyMap())
    val resolvedIds: StateFlow<Map<String, String>> = _resolvedIds.asStateFlow()

    /**
     * Addon item key (`<type>::<raw id>`) -> the TMDB id its raw id resolved to
     * (spec 2026-11-30, F1.1).
     *
     * An addon item reaches this screen with `tmdbId = null` and an id the two
     * badge branches cannot read, so a purely addon-sourced folder drew no
     * markers - on its first screen included - while the same films badged on a
     * TMDB folder. The id is filed here under the item's OWN key and read by
     * [watchedKeys] / [partialWatchedKeys] in place of `item.tmdbId`, which puts
     * the item through the same `WatchedStatusKeys.watchedKeysOf` rule, the same
     * `tmdb:` preload and the same resolved-IMDb twin as a TMDB item.
     *
     * Keyed by the item, not by TMDB id, because that is the lookup the badge
     * flows have in hand; the TMDB id is what they then file the resolved keys
     * under (see [lookupKey]).
     */
    private val _resolvedTmdbIds = MutableStateFlow<Map<String, Int>>(emptyMap())

    /** Published resolved raw-id -> TMDB id map, for badge and menu lookups. */
    val resolvedTmdbIds: StateFlow<Map<String, Int>> = _resolvedTmdbIds.asStateFlow()

    // Reactive watched keys. TMDB items resolve through _resolvedIds; Stremio
    // addon items key directly when they carry an imdb id ("tt…"), and through
    // _resolvedTmdbIds when their raw id names a TMDB id some other way (F1).
    val watchedKeys: StateFlow<Set<String>> = combine(
        _state,
        _resolvedIds,
        _resolvedTmdbIds,
        watchedStatusRepository.observeWatchUpdates()
    ) { state: UiState, resolved: Map<String, String>, resolvedTmdb: Map<String, Int>, _: Long ->
        if (state.rails.isEmpty()) {
            emptySet()
        } else {
            val keys = mutableSetOf<String>()
            for (rail in state.rails) {
                for (item in rail.items) {
                    val normalized = normalizeType(item.type) ?: continue
                    // Branch A: the IMDB id an add-on item carries as its raw
                    // id. A TMDB item has TWO keys: the resolved IMDB flavor
                    // when the capped resolution pass reached it, and its own
                    // `tmdb:<n>` one always - the only key it has when that
                    // pass never ran or answered nothing (see
                    // [WatchedStatusKeys]).
                    val imdbId = item.id.takeIf { it.startsWith("tt") }
                    if (imdbId != null &&
                        watchedStatusRepository.isWatchedCached(imdbId, normalized)
                    ) {
                        keys += watchedKey(imdbId, normalized)
                    }
                    // Branch B: the TMDB id the item has, or the one the badge
                    // pass resolved from its raw id (F1.1) - which is what an
                    // addon item had none of. Both branches are read, not one
                    // or the other: a `tt` item whose id is stale still badges
                    // through the id TMDB resolves it to (spec F1.5), and an
                    // item with neither still contributes nothing.
                    val tmdbId = item.tmdbId
                        ?: resolvedTmdb[kbBadgeItemKey(item.id, normalized)]
                    if (tmdbId != null) {
                        keys += WatchedStatusKeys.watchedKeysOf(
                            tmdbId = tmdbId,
                            mediaType = normalized,
                            resolvedImdbId = resolved[lookupKey(tmdbId, normalized)],
                            matches = watchedStatusRepository::isWatchedCached
                        )
                    }
                }
            }
            keys
        }
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptySet()
    )

    // Eye-badge twin of watchedKeys: shows started-but-not-finished, from
    // the same cached watch state. The completed checkmark wins when a key
    // resolves to both.
    val partialWatchedKeys: StateFlow<Set<String>> = combine(
        _state,
        _resolvedIds,
        _resolvedTmdbIds,
        watchedStatusRepository.observeWatchUpdates()
    ) { state: UiState, resolved: Map<String, String>, resolvedTmdb: Map<String, Int>, _: Long ->
        if (state.rails.isEmpty()) {
            emptySet()
        } else {
            val keys = mutableSetOf<String>()
            for (rail in state.rails) {
                for (item in rail.items) {
                    val normalized = normalizeType(item.type) ?: continue
                    // Same two candidates as watchedKeys, against the
                    // partially-watched state - and the same resolved TMDB id
                    // (F1.4): the eye twin must not be left half-fixed.
                    val imdbId = item.id.takeIf { it.startsWith("tt") }
                    if (imdbId != null &&
                        watchedStatusRepository.isPartiallyWatchedCached(imdbId, normalized)
                    ) {
                        keys += watchedKey(imdbId, normalized)
                    }
                    val tmdbId = item.tmdbId
                        ?: resolvedTmdb[kbBadgeItemKey(item.id, normalized)]
                    if (tmdbId != null) {
                        keys += WatchedStatusKeys.watchedKeysOf(
                            tmdbId = tmdbId,
                            mediaType = normalized,
                            resolvedImdbId = resolved[lookupKey(tmdbId, normalized)],
                            matches = watchedStatusRepository::isPartiallyWatchedCached
                        )
                    }
                }
            }
            keys - watchedKeys.value
        }
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptySet()
    )

    // ------------------------------------------------------------------
    // Home-identical hero: TMDB detail + hero artwork + trailer for the
    // focused item, mirroring HomeViewModel.resolveHeroMeta (250ms dwell +
    // cancel-on-refocus) so folder screens behave exactly like Home.
    // ------------------------------------------------------------------
    private var heroResolveJob: Job? = null

    // The focused item as a Home-style preview: published immediately on
    // focus so the hero shows the item's own art while TMDB enrichment runs.
    private val _heroPreview = MutableStateFlow<MetaPreview?>(null)
    val heroPreview: StateFlow<MetaPreview?> = _heroPreview.asStateFlow()

    private val _heroMeta = MutableStateFlow<Meta?>(null)
    val heroMeta: StateFlow<Meta?> = _heroMeta.asStateFlow()

    private val _heroTmdbDetail = MutableStateFlow<TmdbDetail?>(null)
    val heroTmdbDetail: StateFlow<TmdbDetail?> = _heroTmdbDetail.asStateFlow()

    private val _heroBackdropUrl = MutableStateFlow<String?>(null)
    val heroBackdropUrl: StateFlow<String?> = _heroBackdropUrl.asStateFlow()

    private val _heroLogoUrl = MutableStateFlow<String?>(null)
    val heroLogoUrl: StateFlow<String?> = _heroLogoUrl.asStateFlow()

    private val _heroTrailerKey = MutableStateFlow<String?>(null)
    val heroTrailerKey: StateFlow<String?> = _heroTrailerKey.asStateFlow()

    fun resolveHero(item: KBContentItem) {
        heroResolveJob?.cancel()

        val type = normalizeType(item.type) ?: item.type.lowercase()
        _heroPreview.value = MetaPreview(
            id = item.id,
            type = type,
            name = item.title ?: "",
            poster = item.posterUrl,
            background = item.backdropUrl,
            description = item.overview
        )
        _heroMeta.value = null
        _heroTmdbDetail.value = null
        _heroBackdropUrl.value = null
        _heroLogoUrl.value = null
        _heroTrailerKey.value = null

        heroResolveJob = viewModelScope.launch {
            try {
                // Same 250ms dwell as Home: D-pad scrolling fires one focus
                // event per card, and a resolve per transitively-focused
                // title would starve the network. Focus that survives the
                // dwell is a deliberate stop — resolve it fully.
                delay(HERO_RESOLVE_DWELL_MS)

                coroutineScope {
                    val tmdbDetailDeferred = async {
                        runCatchingCancellable {
                            when {
                                item.tmdbId != null && item.tmdbId > 0 ->
                                    tmdbRepository.getDetailByTmdbId(item.tmdbId, type)

                                item.id.startsWith("tt", ignoreCase = true) ->
                                    // full = true: the folder hero reads
                                    // tmdb.credits and detail.videos below.
                                    tmdbRepository.fetchEnrichedMetaCached(
                                        item.id,
                                        type,
                                        full = true
                                    )

                                else -> null
                            }
                        }.getOrNull()
                    }

                    val artworkDeferred = async {
                        val tmdbId = item.tmdbId?.takeIf { it > 0 }
                            ?: tmdbDetailDeferred.await()?.id
                        if (tmdbId == null || tmdbId <= 0) {
                            return@async null
                        }
                        runCatchingCancellable {
                            heroArtworkRepository.resolve(
                                id = "tmdb:$tmdbId",
                                type = type,
                                tmdbId = tmdbId
                            )
                        }.getOrNull()
                    }

                    val detail = tmdbDetailDeferred.await()
                    val artwork = artworkDeferred.await()

                    val resolvedBackdrop =
                        artwork?.backdropUrl?.takeIf { it.isNotBlank() }
                            ?: detail?.backdropPath?.takeIf { it.isNotBlank() }
                                ?.let { TmdbRepository.BACKDROP_BASE + it }
                            ?: item.backdropUrl?.takeIf { it.isNotBlank() }
                            // Poster fallback for backdrop-less titles: prefer
                            // an ALTERNATE TMDB poster so the hero doesn't
                            // show the exact image the focused card shows.
                            ?: detail?.alternatePosterPath()?.takeIf { it.isNotBlank() }
                                ?.let { "https://image.tmdb.org/t/p/original$it" }
                            ?: item.posterUrl

                    val resolvedLogo =
                        artwork?.logoUrl?.takeIf { it.isNotBlank() }

                    _heroTmdbDetail.value = detail
                    _heroBackdropUrl.value = resolvedBackdrop
                    _heroLogoUrl.value = resolvedLogo
                    _heroMeta.value = detail?.let { tmdb ->
                        Meta(
                            id = item.id,
                            type = type,
                            name = tmdb.name?.trim()?.takeIf { it.isNotEmpty() }
                                ?: tmdb.title?.trim()?.takeIf { it.isNotEmpty() }
                                ?: item.title ?: "",
                            poster = tmdb.posterPath?.takeIf { it.isNotBlank() }
                                ?.let { TmdbRepository.POSTER_BASE + it }
                                ?: item.posterUrl,
                            background = resolvedBackdrop,
                            logo = resolvedLogo,
                            description = tmdb.displayDescription(),
                            releaseInfo = tmdb.releaseYear(),
                            imdbRating = tmdb.displayRating(),
                            runtime = tmdb.displayRuntime(),
                            genres = tmdb.genres
                                .map { it.name.trim() }
                                .filter { it.isNotEmpty() }
                                .takeIf { it.isNotEmpty() },
                            cast = tmdb.credits?.cast
                                ?.map { it.name.trim() }
                                ?.filter { it.isNotEmpty() }
                                ?.distinct()
                                ?.take(12)
                                ?.takeIf { it.isNotEmpty() },
                            director = tmdb.credits?.director()
                                ?.name?.trim()?.takeIf { it.isNotEmpty() }
                                ?.let(::listOf)
                        )
                    }
                    _heroTrailerKey.value = detail?.videos?.results
                        ?.asSequence()
                        ?.filter { video ->
                            video.site.equals("YouTube", ignoreCase = true) &&
                                video.type.equals("Trailer", ignoreCase = true) &&
                                video.key.isNotBlank()
                        }
                        ?.firstOrNull()
                        ?.key
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Expected when focus moves before enrichment finishes; the
                // newly-focused item's own job takes over. Same as Home.
                throw e
            } catch (e: Exception) {
                Log.w("KB_FOLDER_HERO", "Hero enrichment failed: ${e.message}")
                _heroMeta.value = null
                _heroTmdbDetail.value = null
                _heroBackdropUrl.value = null
                _heroLogoUrl.value = null
                _heroTrailerKey.value = null
            }
        }
    }

    /**
     * Drops the hero immediately when the focused title is hidden or filtered
     * out (Drilldowns F4), so the hero can never keep featuring a title that is
     * no longer in the visible rails.
     */
    fun clearHero() {
        heroResolveJob?.cancel()
        heroResolveJob = null
        _heroPreview.value = null
        _heroMeta.value = null
        _heroTmdbDetail.value = null
        _heroBackdropUrl.value = null
        _heroLogoUrl.value = null
        _heroTrailerKey.value = null
    }

    // ------------------------------------------------------------------
    // Landscape-card artwork (backdrop + clearlogo) for folder rails while
    // the global "Landscape Cards" toggle is on — same model as Home.
    // ------------------------------------------------------------------
    private val landscapeArtSemaphore = Semaphore(permits = 6)

    /**
     * The IMDb resolution batch, capped like the collection sibling
     * (`CollectionViewModel`) and the calendar. Opening a folder used to launch
     * every missing id at once - up to 300 - which on a cold cache is a
     * 300-wide burst of DAO reads and TMDB calls competing with the paint and
     * the rail artwork. Eight at a time is the same budget those surfaces
     * already use.
     */
    private val imdbResolveSemaphore = Semaphore(permits = 8)
    private var lastLandscapeWanted: Boolean? = null

    private val _landscapeArt = MutableStateFlow<Map<String, HeroArtwork>>(emptyMap())
    val landscapeArt: StateFlow<Map<String, HeroArtwork>> = _landscapeArt.asStateFlow()

    /**
     * Resolve landscape art for the folder's TMDB-backed items while the
     * toggle is on. Safe to call on every rails change: already-resolved
     * items are skipped, so repeated calls only fetch newly appended pages
     * (or fetch nothing when nothing is new). Calling with `false` clears
     * the map.
     */
    fun ensureLandscapeArt(wanted: Boolean) {
        if (!wanted) {
            if (lastLandscapeWanted != false) {
                lastLandscapeWanted = false
                _landscapeArt.value = emptyMap()
            }
            return
        }

        if (lastLandscapeWanted != true) lastLandscapeWanted = true

        val alreadyResolved = _landscapeArt.value
        val items = _state.value.rails
            .flatMap { it.items }
            .distinctBy { "${it.type}:${it.id}" }
            // Keyed exactly as the resolver files them: the old check spelled
            // the key with a third normalizer, so an item filed as "no TMDB
            // artwork" was not recognized as resolved and was re-attempted on
            // every rails change.
            .filterNot { item ->
                alreadyResolved.containsKey(
                    landscapeArtKey(item.type, item.id)
                )
            }
            .take(200)
        if (items.isEmpty()) return

        viewModelScope.launch {
            // Resolved through the shared vocabulary the Home rails use (see
            // ui/components/LandscapeArt.kt): one key, one merge rule, one
            // implementation. What is the folder screen's own is the lookup
            // below it.
            val resolved = landscapeArtFor(
                requests = items.map { item ->
                    LandscapeArtRequest(
                        id = item.id,
                        type = item.type,
                        addonBackdrop = item.backdropUrl
                    )
                },
                tmdbArtOf = { request -> folderLandscapeArt(request) }
            ).mapValues { (_, art) ->
                HeroArtwork(
                    backdropUrl = art.first,
                    logoUrl = art.second
                )
            }

            if (resolved.isNotEmpty()) {
                _landscapeArt.value = _landscapeArt.value + resolved
            }
        }
    }

    /**
     * The TMDB artwork for one folder item, or a pair of nulls when its type is
     * not one TMDB can answer for (see [kbArtworkLookupType]).
     *
     * Returning nulls rather than skipping the item is the point: the caller
     * files an entry for it either way, and that entry is what stops the same
     * fruitless item being re-attempted on every rails change.
     */
    private suspend fun folderLandscapeArt(
        request: LandscapeArtRequest
    ): Pair<String?, String?> {

        val type = kbArtworkLookupType(request.type)
            ?: return null to null

        // Home's exact lookup path: numeric id = TMDB id, "tt…" = imdb id - so
        // add-on rails get TMDB art too.
        val detail = runCatchingCancellable {
            landscapeArtSemaphore.withPermit {
                tmdbRepository.fetchEnrichedMetaCached(request.id, type)
            }
        }.getOrNull()

        val tmdbArt = detail.landscapeArtUrls(overrides = emptyMap())
        return resolveFanartLandscapeArt(
            fanart = com.kennyb1201.kbstream.data.fanart.FanartArtRepository
                .getInstance(getApplication()),
            detail = detail,
            request = request,
            tmdbArt = tmdbArt
        )
    }

    // Only TMDB-backed rails (discover / list) paginate; addon sources render
    // their first page.
    private val tmdbRailSources = mutableMapOf<String, TmdbRailPageSource>()
    private var currentFolderId: String? = null

    /** The profile/language/kids-ceiling scope [load] built the current rails under. */
    private var loadedScopeKey: String? = null

    /**
     * The folder load currently in flight, if any.
     *
     * A folder's rails stream in (see `KBContentLoader.loadFolderRails`), so a
     * load outlives the call that started it: opening a second folder while the
     * first is still filling in starts a new load over a screen nobody is
     * looking at any more. Cancelling the old one stops that work.
     */
    private var loadJob: Job? = null

    /**
     * Which load owns the state. Bumped by every [load]; a rail that arrives
     * from an older load is dropped instead of being appended to the newer
     * folder's rows.
     */
    private var loadGeneration = 0

    private data class TmdbRailPageSource(
        val kind: Kind,
        val tmdbId: Int?,
        val mediaType: String,
        val sortBy: String?,
        val filters: KBFilters?,
        var nextPage: Int = 2
    ) {
        enum class Kind { DISCOVER, LIST }
    }

    fun watchedKey(id: String, type: String): String = "${type.lowercase()}::$id"

    fun lookupKey(tmdbId: Int, type: String): String =
        "${type.lowercase()}::$tmdbId"

    /**
     * Whether "Open in Grid" forced this folder into its GRID layout for the
     * visit, held as the folder it was raised for (null = the manifest's own
     * layout wins).
     *
     * Visit-level display state, but NOT the screen's own `remember`: a tile
     * press opens a title's Detail page, which disposes this screen entirely,
     * so the override was gone on the way back - the folder came back in the
     * layout its manifest asks for, and the grid's own return record (which
     * names a card and a position and no rail) then had no rail layout that
     * could honour it. This ViewModel outlives the trip, so the override does
     * too, and the screen reads it on its FIRST frame - which is what keeps a
     * return from drawing the rails layout and then flipping to the grid.
     */
    private var gridOverrideFolderId: String? = null

    // In-grid tools (Drilldowns G1): retained by the ViewModel across the Detail
    // detour, and reset when this folder or profile changes so another
    // profile's/folder's tools never leak in.
    private val _tools = MutableStateFlow(
        com.kennyb1201.kbstream.ui.components.DrilldownTools()
    )
    val tools: StateFlow<com.kennyb1201.kbstream.ui.components.DrilldownTools> =
        _tools.asStateFlow()

    fun setTools(tools: com.kennyb1201.kbstream.ui.components.DrilldownTools) {
        _tools.value = tools
    }

    // Negative IMDb/TMDB resolutions this profile already proved absent. The
    // repository has its own short miss cache; keeping the folder's keys too
    // stops every appended page from re-asking for the same failed add-on ids
    // (Drilldowns G4). Cleared on a profile switch.
    private val failedImdbKeys = HashSet<String>()
    private val failedAddonTmdbKeys = HashSet<String>()

    /**
     * Bumped on every profile switch.
     *
     * The drop itself is handled here (see [observeProfileSwitches]), but the
     * page may or may not be composed when a switch lands: the picker always
     * lands Home, so the folder screen is disposed and its own entry effect is
     * what reloads the folder - while a switch driven from elsewhere (a synced
     * profile list that no longer holds the active one) can arrive with the page
     * still open. The screens key their load effect on this, so that case
     * re-resolves the folder against the incoming profile immediately instead of
     * leaving the page on an emptied state nothing reloads.
     */
    private val _profileEpoch = MutableStateFlow(0)
    val profileEpoch: StateFlow<Int> = _profileEpoch.asStateFlow()

    /**
     * "Open in Grid" for [folderId]; null restores the manifest's layout.
     *
     * Recorded in preferences, not just here (audit KBFolder I1): the press
     * used to last as long as this ViewModel did, so leaving the folder - Back
     * to Browse, or a relaunch - brought the rails layout back, and the same
     * folder had to be asked for the grid again. The pin is the viewer's
     * choice for that folder, so it is written on every press and read on every
     * load ([load]); clearing it is the viewer turning it off.
     */
    fun setGridOverride(folderId: String?) {
        gridOverrideFolderId = folderId
        val target = folderId ?: currentFolderId
        if (target != null) {
            AppPreferences.setKbFolderGridPin(getApplication(), target, folderId != null)
        }
        com.kennyb1201.kbstream.data.reporting.DrilldownsTrace.recordPinScope(
            profile = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id,
            folder = target,
            pinned = folderId != null
        )
    }

    /**
     * Whether the grid override is on for the folder the screen is showing.
     *
     * Falls back to the STORE when memory holds nothing: the screen seeds its
     * layout from this on its first composition, which can run before [load]
     * has read the pin - and a remembered choice that only arrives after the
     * first frame is a folder that draws its rails and then flips to the grid.
     */
    fun gridOverrideActive(folderId: String): Boolean =
        (gridOverrideFolderId ?: AppPreferences.getKbFolderGridPin(getApplication(), folderId)) == folderId

    /**
     * Route entry: resolve the folder by id (survives process-death restore
     * where only the folder id is persisted), then load it.
     */
    fun loadById(folderId: String) {
        val scopeKey = BrowseRailCache.currentScopeKey()
        if (_state.value.folder?.id == folderId &&
            !_state.value.isLoading &&
            loadedScopeKey == scopeKey
        ) return
        viewModelScope.launch {
            val folder = runCatchingCancellable { repository.findFolder(folderId) }.getOrNull()
            if (folder == null) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    error = getApplication<Application>().getString(R.string.kb_folder_not_found)
                )
            } else {
                // Re-entry after a same-profile ceiling or language change must
                // re-gate the folder, not answer with the old scope's rails.
                load(
                    folder,
                    folder.showAllTab,
                    force = loadedScopeKey != null && loadedScopeKey != scopeKey
                )
            }
        }
    }

    /**
     * Re-runs this folder's load, for the folder screen's RETRY.
     *
     * Neither existing entry point can be used for it: [loadById] answers
     * immediately for a folder it already has, and [load] treats "same folder,
     * not loading" as nothing to do - which is exactly the state a failed load
     * leaves behind (the folder is set, its rails are not). A retry that went
     * through either would be a button that does nothing, which is the defect
     * the retry exists to fix; only a folder that never resolved at all takes
     * the route's own resolve again.
     */
    fun retry(folderId: String) {
        val folder = _state.value.folder
        val folderKey = folder?.let { it.id ?: it.title }
        // The route names a folder by id when it has one and by title when it
        // does not (the same pair loadById's own guard reads), so either match
        // means this is the folder the screen is showing.
        if (folder != null && (folderKey == folderId || folder.title == folderId)) {
            load(folder, folder.showAllTab, force = true)
        } else {
            loadById(folderId)
        }
    }

    fun load(folder: KBFolder, showAllTab: Boolean, force: Boolean = false) {
        val folderKey = folder.id ?: folder.title
        val scopeKey = BrowseRailCache.currentScopeKey()
        val isSameRoute = currentFolderId == folderKey &&
            _state.value.folder === folder &&
            loadedScopeKey == scopeKey
        if (!force && isSameRoute && !_state.value.isLoading) return

        if (currentFolderId != null && currentFolderId != folderKey) {
            _tools.value = com.kennyb1201.kbstream.ui.components.DrilldownTools()
        }
        currentFolderId = folderKey
        loadedScopeKey = scopeKey
        // Read the stored per-folder pin BEFORE the first publish: the screen
        // reads gridOverrideActive on its first frame, so a pin restored after
        // the rails landed would draw the rails layout and then flip to grid.
        gridOverrideFolderId = if (
            AppPreferences.getKbFolderGridPin(getApplication(), folderKey) != null
        ) {
            folderKey
        } else {
            null
        }
        tmdbRailSources.clear()
        _selectedSourceId.value = null
        _landscapeArt.value = emptyMap()
        lastLandscapeWanted = null
        _state.value = UiState(
            folder = folder,
            showAllTab = showAllTab,
            isLoading = true
        )

        loadJob?.cancel()
        val generation = ++loadGeneration

        loadJob = viewModelScope.launch {
            try {
                // Rails stream in: each one is appended the moment its source
                // answers, so the folder draws its first rail instead of
                // holding the whole screen behind its slowest source. They are
                // announced in source order (see OrderedRailPublisher), so a
                // late rail never lands above one that is still loading.
                val loaded = contentLoader.loadFolderRails(folder) { rail ->
                    publishRail(folder, rail, generation)
                }

                if (generation != loadGeneration) return@launch

                _state.value = _state.value.copy(
                    rails = loaded.rails,
                    isLoading = false,
                    railsComplete = true,
                    failedSources = loaded.failedSources,
                    // No rails is two different states: every source failed (a
                    // load error, and the card carries the same RETRY as the
                    // thrown route below), or the folder answered nothing (an
                    // empty collection). The rails alone cannot tell them apart
                    // - a failing source degrades to no rail by design - so the
                    // loader says which (spec 2026-11-30, audit L4).
                    error = if (loaded.rails.isEmpty()) {
                        kbFolderEmptyCopy(folder.title, loaded.allSourcesFailed, getApplication())
                    } else {
                        null
                    }
                )
                com.kennyb1201.kbstream.data.reporting.DrilldownsTrace.recordFolder(
                    railsPainted = loaded.rails.size,
                    railsFailed = loaded.failedSources.size,
                    pagingDepth = tmdbRailSources.values.maxOfOrNull {
                        (it.nextPage - 1).coerceAtLeast(1)
                    } ?: 0,
                    pinScope = if (gridOverrideActive(folderKey)) {
                        "profile-folder"
                    } else {
                        "manifest"
                    },
                    sourceFanOut = folder.sources.size
                )
                // No resolve pass over the finished set: every rail already
                // resolved its own ids as it landed (see [publishRail]), and
                // re-running the whole folder here would ask TMDB again for
                // whatever was still mid-flight.
            } catch (e: Exception) {
                if (generation != loadGeneration) return@launch
                Log.e("KB_FOLDER_VM", "load failed: ${e.message}", e)
                _state.value = _state.value.copy(
                    isLoading = false,
                    error = getApplication<Application>().getString(R.string.kb_folder_load_failed)
                )
            }
        }
    }

    /**
     * One streamed rail: append it, register its paging source and let the
     * skeleton clear, then resolve the ids it needs in the background.
     *
     * Deliberately cheap and free of suspension: it runs while the loader holds
     * the ordering lock, so anything awaited here would hold up the rails behind
     * it - which is the wait this whole path exists to remove.
     */
    private fun publishRail(folder: KBFolder, rail: KBRail, generation: Int) {
        if (generation != loadGeneration) return

        registerTmdbRailSources(folder, listOf(rail))

        _state.value = _state.value.copy(
            rails = _state.value.rails + rail,
            isLoading = false,
            pagingStates = _state.value.pagingStates +
                (
                    rail.sourceId to KBRailPagingState(
                        hasMore = tmdbRailSources.containsKey(rail.sourceId) &&
                            rail.hasMore,
                        isPaged = tmdbRailSources.containsKey(rail.sourceId)
                    )
                    )
        )

        // Off the publish path: the badges for this rail fill in behind the
        // viewer while the rails after it are still being fetched.
        viewModelScope.launch {
            if (generation == loadGeneration) resolveAndPreload(listOf(rail))
        }
    }

    private fun registerTmdbRailSources(folder: KBFolder, rails: List<KBRail>) {
        folder.sources.forEachIndexed { index, source ->
            val railId = source.id ?: "${folder.id}:$index"
            if (rails.none { it.sourceId == railId }) return@forEachIndexed
            val mediaType = when (source.provider?.lowercase()) {
                "tmdb" -> when (source.mediaType?.uppercase()) {
                    "MOVIE" -> "movie"
                    "TV" -> "tv"
                    else -> if (source.tmdbSourceType.equals("NETWORK", true)) "tv" else "movie"
                }
                else -> return@forEachIndexed
            }
            when {
                source.tmdbSourceType.equals("LIST", true) && source.tmdbId != null ->
                    tmdbRailSources[railId] = TmdbRailPageSource(
                        kind = TmdbRailPageSource.Kind.LIST,
                        tmdbId = source.tmdbId,
                        mediaType = mediaType,
                        sortBy = null,
                        filters = null
                    )

                source.tmdbSourceType.equals("COLLECTION", true) ||
                    source.tmdbSourceType.equals("COMPANY", true) ||
                    source.tmdbSourceType.equals("NETWORK", true) -> Unit // single-page sources

                else ->
                    tmdbRailSources[railId] = TmdbRailPageSource(
                        kind = TmdbRailPageSource.Kind.DISCOVER,
                        tmdbId = null,
                        mediaType = mediaType,
                        sortBy = kbMostVotedSort(source.sortBy) ?: "popularity.desc",
                        filters = kbDiscoverFilters(source.sortBy, source.filters, mediaType)
                    )
            }
        }
    }

    /** Load the next discover/list page for one rail. */
    fun loadMoreRail(railId: String) {
        val paging = _state.value.pagingStates[railId] ?: return
        val source = tmdbRailSources[railId] ?: return
        if (!paging.hasMore || paging.isLoadingMore) return

        _state.value = _state.value.copy(
            pagingStates = _state.value.pagingStates +
                (railId to paging.copy(isLoadingMore = true, loadFailed = false))
        )

        // Captured, and checked before every write: load()/loadById() bump
        // loadGeneration and guard their own writes, but this launch did not -
        // so a page from the folder the viewer just left could merge into the
        // new folder's rail (matched by sourceId) and overwrite its paging
        // state. Even without a same-source collision, the failure branch below
        // reset the paging state of whatever folder was current.
        val generation = loadGeneration
        viewModelScope.launch {
            val page = source.nextPage
            // A page that did not land - a throw, or the null a failed fetch
            // returns - is deliberately NOT a page that does not exist. The two
            // used to be indistinguishable here: a repository throw skipped the
            // state write entirely, leaving `isLoadingMore = true` forever, and
            // the guard above (`if (!paging.hasMore || paging.isLoadingMore)
            // return`) then rejected every later request - a folder rail has no
            // retry UI, so it simply stopped where it was for the session. The
            // null route was quieter still: `newItems.size >= PAGE_SIZE` read a
            // failed fetch as an empty one and set `hasMore = false`, so one
            // transient error ended the rail. Both now leave the rail open, the
            // loading flag clear, and the sentinel free to re-ask on the next
            // scroll delta (the Tag/Studio/Decade contract, which also keeps
            // its own page pointer). Cancellation still propagates.
            val newItems = runCatchingCancellable {
                when (source.kind) {
                    TmdbRailPageSource.Kind.DISCOVER ->
                        tmdbRepository.discoverKB(
                            mediaType = source.mediaType,
                            page = page,
                            sortBy = source.sortBy,
                            filters = source.filters
                        )?.map { it.toContentItem(source.mediaType) }

                    TmdbRailPageSource.Kind.LIST ->
                        source.tmdbId?.let { listId ->
                            tmdbRepository.getKBListItems(listId, page)
                                ?.map { it.toContentItem(source.mediaType) }
                        }
                }
            }.getOrNull()

            if (newItems == null) {
                Log.w("KB_FOLDER_VM", "loadMoreRail page $page did not land for $railId")
                if (generation == loadGeneration) {
                    _state.value = _state.value.copy(
                        pagingStates = _state.value.pagingStates +
                            (railId to KBRailPagingState(
                                hasMore = true,
                                loadFailed = true,
                                isPaged = true
                            ))
                    )
                }
                return@launch
            }

            if (generation != loadGeneration) return@launch

            source.nextPage = page + 1
            com.kennyb1201.kbstream.data.reporting.DrilldownsTrace.recordFolderPaging(
                pagingDepth = tmdbRailSources.values.maxOfOrNull {
                    (it.nextPage - 1).coerceAtLeast(1)
                } ?: 0
            )
            val hasMore = newItems.size >= PAGE_SIZE

            _state.value = _state.value.copy(
                rails = _state.value.rails.map { rail ->
                    if (rail.sourceId == railId) {
                        rail.copy(
                            // Deduped like every other append in the app
                            // (Tag/Studio/Decade all do this): an overlapping
                            // source page would otherwise put duplicate keys in
                            // a keyed rail, which throws at composition.
                            items = (rail.items + newItems).distinctBy {
                                "${it.type.lowercase()}:${it.id}"
                            }
                        )
                    } else {
                        rail
                    }
                },
                pagingStates = _state.value.pagingStates +
                    (railId to KBRailPagingState(
                        hasMore = hasMore,
                        isPaged = true
                    ))
            )

            resolveAndPreload(
                listOf(KBRail(railId, "", "", newItems))
            )
        }
    }

    private fun TmdbDiscoverItem.toContentItem(
        mediaType: String?
    ): KBContentItem {
        // Same vocabulary as KBContentLoader: TMDB's "tv" becomes
        // "series" so appended pages match the initially loaded rails and
        // the rail-type suffix always displays "Series".
        val resolvedType = when (mediaType?.lowercase()) {
            "series", "show", "tv" -> "series"
            else -> mediaType?.lowercase()
                ?: if (firstAirDate != null) "series" else "movie"
        }
        return KBContentItem(
            id = id.toString(),
            type = resolvedType,
            title = title ?: name,
            posterUrl = posterPath?.takeIf { it.isNotBlank() }
                ?.let { "https://image.tmdb.org/t/p/w500$it" },
            backdropUrl = backdropPath?.takeIf { it.isNotBlank() }
                ?.let { "https://image.tmdb.org/t/p/w1280$it" },
            year = releaseDate?.take(4)?.takeIf { it.isNotBlank() }
                ?: firstAirDate?.take(4)?.takeIf { it.isNotBlank() },
            rating = voteAverage,
            tmdbId = id
        )
    }

    fun selectSource(sourceId: String?) {
        _selectedSourceId.value = sourceId
    }

    private suspend fun resolveAndPreload(rails: List<KBRail>) {
        val items = rails.flatMap { it.items }

        // The addon half of the badge pass (spec 2026-11-30, F1). An addon item
        // arrives with `tmdbId = null` and an id the two badge branches cannot
        // read, so a purely addon-sourced folder drew no markers at all - on its
        // first screen included. The plan says which raw ids name a TMDB id
        // directly (no network), which need one `/find`, and which `tt` ids can
        // be warmed as they are.
        val addonCandidates = items.mapNotNull { item ->
            val normalized = normalizeType(item.type) ?: return@mapNotNull null
            // A TMDB item already carries its id; only addon items need this.
            if (item.tmdbId != null) return@mapNotNull null
            KBBadgeCandidate(rawId = item.id, mediaType = normalized)
        }
        val badgePass = planKbBadgePass(
            candidates = addonCandidates,
            limit = KB_BADGE_TARGET_LIMIT
        )
        // Continuation past the per-pass cap: every later chunk is planned
        // and resolved too, so a rail with >300 add-on titles still badges.
        val continuationTargets = addonCandidates
            .drop(KB_BADGE_TARGET_LIMIT)
            .chunked(KB_BADGE_TARGET_LIMIT)
            .flatMap { chunk ->
                planKbBadgePass(candidates = chunk, limit = KB_BADGE_TARGET_LIMIT).targets
            }
            .distinctBy { it.itemKey }

        // F1.3: the `tt` ids an addon item already carries, warmed for Branch A.
        // `isWatchedCached` is flavor-blind (key "type::id"), so this is only a
        // matter of the folder's own cache holding the key - nothing ever stored
        // an addon item's. It badges even when the resolution below is capped
        // out, fails, or is still in flight.
        if (badgePass.imdbKeys.isNotEmpty()) {
            watchedStatusRepository.preload(badgePass.imdbKeys.distinct())
        }

        // F1.1/F1.2: the TMDB ids those ids name, under the same 8-permit
        // semaphore and the same 300-target cap the TMDB→IMDb batch lives under.
        val addonTmdbIds = resolveAddonTmdbIds(badgePass.targets)
        if (addonTmdbIds.isNotEmpty()) {
            // Cache first, publish second: the badge flow recomputes the moment
            // the map changes, and a `tmdb:` key that is not in the cache yet
            // would read as unwatched.
            watchedStatusRepository.preload(
                badgePass.targets
                    .mapNotNull { target ->
                        addonTmdbIds[target.itemKey]?.let { tmdbId ->
                            WatchedStatusKeys.tmdbKeyId(tmdbId) to target.mediaType
                        }
                    }
                    .distinct()
            )
            _resolvedTmdbIds.value = _resolvedTmdbIds.value + addonTmdbIds
        }

        if (continuationTargets.isNotEmpty()) {
            val continuationTmdbIds = resolveAddonTmdbIds(continuationTargets)
            if (continuationTmdbIds.isNotEmpty()) {
                watchedStatusRepository.preload(
                    continuationTargets.mapNotNull { target ->
                        continuationTmdbIds[target.itemKey]?.let { tmdbId ->
                            WatchedStatusKeys.tmdbKeyId(tmdbId) to target.mediaType
                        }
                    }
                    .distinct()
                )
                _resolvedTmdbIds.value = _resolvedTmdbIds.value + continuationTmdbIds
            }
        }

        val resolvedTmdbIds = _resolvedTmdbIds.value

        // The badge preload first, and UNCAPPED: every item's own `tmdb:<n>`
        // flavor, over the whole rail list rather than the `.take(300)`
        // resolution batch below - the addon items resolved above included. It
        // costs local DB plus the already-cached Simkl snapshot - no network -
        // and it is what lets an item past the cap, or one whose resolution comes
        // back null, badge at all. (Same rule, and same order, as
        // Tag/Studio/Decade/Collection.)
        watchedStatusRepository.preload(
            items
                .mapNotNull { item ->
                    val normalized = normalizeType(item.type) ?: return@mapNotNull null
                    val tmdbId = item.tmdbId
                        ?: resolvedTmdbIds[kbBadgeItemKey(item.id, normalized)]
                        ?: return@mapNotNull null
                    WatchedStatusKeys.tmdbKeyId(tmdbId) to normalized
                }
                .distinct()
        )

        val allTargets = items
            .mapNotNull { item ->
                val normalized = normalizeType(item.type) ?: return@mapNotNull null
                val tmdbId = item.tmdbId
                    ?: resolvedTmdbIds[kbBadgeItemKey(item.id, normalized)]
                    ?: return@mapNotNull null
                lookupKey(tmdbId, normalized) to normalized
            }
            .distinctBy { it.first }
        val targets = allTargets.take(300)

        if (allTargets.isEmpty()) return

        // The first batch keeps the 300-ID guard; later batches continue the
        // pass so titles past the old cap still resolve their IMDb keys.
        val batches = if (allTargets.size <= 300) {
            listOf(targets)
        } else {
            listOf(targets) + allTargets.drop(300).chunked(300)
        }
        for (batch in batches) {
            val alreadyResolved = _resolvedIds.value
            val missing = batch.filterNot {
                alreadyResolved.containsKey(it.first) || it.first in failedImdbKeys
            }
            if (missing.isEmpty()) continue

            try {
                val resolvedPairs = supervisorScope {
                    missing.map { (key, normalizedType) ->
                        async {
                            val tmdbId = key.substringAfter("::").toIntOrNull()
                            val imdbId = tmdbId?.let {
                                runCatchingCancellable {
                                    imdbResolveSemaphore.withPermit {
                                        tmdbRepository.resolveImdbId(it, normalizedType)
                                    }
                                }.getOrNull()
                            }
                            key to imdbId
                        }
                    }.map { it.await() }
                }.filter { (_, imdbId) -> !imdbId.isNullOrBlank() }

                // Remember the negative resolutions so the next page does not
                // ask for the same missing keys again (Drilldowns G4).
                missing.forEach { (key, _) ->
                    if (resolvedPairs.none { it.first == key }) failedImdbKeys += key
                }
                if (resolvedPairs.isEmpty()) continue

                val resolved = resolvedPairs.mapNotNull { (key, imdbId) ->
                    imdbId?.let { key to it }
                }.toMap()

                _resolvedIds.value = alreadyResolved + resolved

                watchedStatusRepository.preload(
                    resolvedPairs.mapNotNull { (key, imdbId) ->
                        val type = missing.firstOrNull { it.first == key }?.second
                        if (imdbId != null && type != null) imdbId to type else null
                    }.distinct()
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Cancellation is not a failure: rethrow so the scope that was
                // canceled stops here instead of logging it as one.
                throw e
            } catch (e: Exception) {
                Log.e("KB_FOLDER_VM", "resolveAndPreload failed: ${e.message}", e)
            }
        }
    }

    /**
     * The TMDB ids an addon item's raw id names (spec 2026-11-30, F1.1).
     *
     * Direct ids (`tmdb:<n>`, a bare number) never touch the network. The rest
     * (`tt…`, `tvdb:<n>`) go through the repository's own cached resolvers under
     * [imdbResolveSemaphore] - the same eight-permit budget the TMDB→IMDb batch
     * uses - over a list the caller has already capped at
     * [KB_BADGE_TARGET_LIMIT]. A null answer is fail-closed: the item keeps no
     * TMDB id and draws no badge, and a stale `tt` that resolves to a different
     * title is the accepted limit documented by the spec (the id alone carries
     * nothing to correct it with).
     *
     * Only NEW answers are returned: re-publishing a known id would re-trigger
     * the badge flow, and its preload, for nothing.
     */
    private suspend fun resolveAddonTmdbIds(targets: List<KBBadgeTarget>): Map<String, Int> {
        if (targets.isEmpty()) return emptyMap()
        val known = _resolvedTmdbIds.value
        val direct = targets.mapNotNull { target ->
            val tmdbId = target.tmdbId ?: known[target.itemKey] ?: return@mapNotNull null
            target.itemKey to tmdbId
        }.toMap()
        val pending = targets.filter { target ->
            direct[target.itemKey] == null && target.itemKey !in failedAddonTmdbKeys
        }
        val resolved = if (pending.isEmpty()) {
            emptyMap()
        } else {
            try {
                supervisorScope {
                    pending.map { target ->
                        async {
                            val tmdbId = runCatchingCancellable {
                                imdbResolveSemaphore.withPermit {
                                    when (target.externalSource) {
                                        "tvdb_id" -> tmdbRepository.resolveTvdbIdToTmdb(
                                            target.externalId.orEmpty(),
                                            target.mediaType
                                        )
                                        else -> tmdbRepository.resolveTmdbId(
                                            target.externalId.orEmpty(),
                                            target.mediaType
                                        )
                                    }
                                }
                            }.getOrNull()
                            target.itemKey to tmdbId
                        }
                    }.map { it.await() }
                }.mapNotNull { (itemKey, tmdbId) ->
                    tmdbId?.takeIf { it > 0 }?.let { itemKey to it }
                }.toMap()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // A failed batch is not a failed folder: the items it was for
                // simply stay unbadged, exactly as a null answer leaves them.
                Log.e("KB_FOLDER_VM", "addon badge resolve failed: ${e.message}", e)
                emptyMap()
            }
        }
        pending.forEach { target ->
            if (resolved[target.itemKey] == null) failedAddonTmdbKeys += target.itemKey
        }
        return (direct + resolved).filterKeys { known[it] == null }
    }

    /**
     * A tile press (and the menu's "Go to Details"): resolve the card's TMDB id
     * to an IMDb id where there is one, then open its Detail page.
     *
     * The page opens even when the resolution comes back empty. The Detail route
     * resolves a TMDB id itself, so a title TMDB has no IMDb id for - or one
     * whose resolution failed offline, or one the folder's capped `.take(300)`
     * pass never reached - still has a page to open; navigating only on a
     * non-blank IMDb id swallowed the press instead, which is the sibling browse
     * pages' rule (see TagViewModel.resolveAndNavigate). An add-on rail's card
     * has no TMDB id to fall back to, but its own id is already a route id when
     * it is a `tmdb:` one or a bare number, and the route reads both.
     *
     * And when its raw id is neither - a `tvdb:<n>` add-on item - the TMDB id the
     * badge pass resolved from that id is the route (spec 2026-11-30, audit L3).
     * The pass already filed it under the item's own key (see
     * [resolvedTmdbId]), so the press reads it rather than resolving again: an
     * item the pass never reached is still a no-op, which is the honest answer
     * for an id nothing has resolved.
     */
    private var lastNavigateKey: String? = null
    private var lastNavigateAtMs = 0L

    fun resolveAndNavigate(
        item: KBContentItem,
        onUnresolvable: () -> Unit = {},
        onNavigateDetail: (String, String) -> Unit
    ) {
        val pressKey = "${item.type}:${item.id}"
        val nowMs = System.currentTimeMillis()
        if (pressKey == lastNavigateKey && nowMs - lastNavigateAtMs < 650L) return
        lastNavigateKey = pressKey
        lastNavigateAtMs = nowMs
        val normalized = normalizeType(item.type)
        if (normalized == null) {
            onUnresolvable()
            return
        }
        viewModelScope.launch {
            val imdbId = item.tmdbId?.let { tmdbId ->
                _resolvedIds.value[lookupKey(tmdbId, normalized)]
                    ?: runCatchingCancellable {
                        tmdbRepository.resolveImdbId(tmdbId, normalized)
                    }.getOrNull()
            } ?: item.id.takeIf { it.startsWith("tt") }

            val routeId =
                kbFolderRouteId(
                    imdbId = imdbId,
                    tmdbId = item.tmdbId,
                    resolvedTmdbId = resolvedTmdbId(item, normalized),
                    rawId = item.id
                )

            if (routeId != null) {
                onNavigateDetail(normalized, routeId)
            } else {
                onUnresolvable()
            }
        }
    }

    fun markAsWatched(item: KBContentItem) {
        viewModelScope.launch {
            val normalized = normalizeType(item.type) ?: return@launch
            val imdbId = resolveForWatchAction(item, normalized) ?: return@launch
            runCatchingCancellable {
                watchedStatusRepository.markWatchedLocal(imdbId, normalized)
            }
        }
    }

    fun markUnwatched(item: KBContentItem) {
        viewModelScope.launch {
            val normalized = normalizeType(item.type) ?: return@launch
            val imdbId = resolveForWatchAction(item, normalized) ?: return@launch
            runCatchingCancellable {
                watchedStatusRepository.markUnwatchedLocal(imdbId, normalized)
            }
        }
    }

    /**
     * The id a menu watch action keys its write under.
     *
     * The resolved IMDb id when there is one; otherwise the title's own
     * `tmdb:<n>` flavor, which the badges consult too (see [WatchedStatusKeys]).
     * Returning null there made the toggle a silent no-op on a row the viewer had
     * just pressed - the same fallback the sibling browse pages' marks write, so
     * a title whose resolution never ran or answered nothing still takes the
     * mark it was asked for. An add-on card with neither an IMDb id nor a TMDB
     * id has no key the badges know, and stays a no-op rather than writing a mark
     * nothing can read back.
     *
     * The TMDB id is the item's own or the one the badge pass resolved from its
     * raw id (spec 2026-11-30, audit L3): without the fallback a badged
     * `tvdb:<n>` item's toggle was the same silent no-op its tap was, and a mark
     * made here now lands under the very key the badge reads.
     */
    private suspend fun resolveForWatchAction(
        item: KBContentItem,
        normalizedType: String
    ): String? {
        val tmdbId = item.tmdbId ?: resolvedTmdbId(item, normalizedType)
        val imdbId = tmdbId?.let { id ->
            _resolvedIds.value[lookupKey(id, normalizedType)]
                ?: runCatchingCancellable {
                    tmdbRepository.resolveImdbId(id, normalizedType)
                }.getOrNull()
                ?.also { resolved ->
                    _resolvedIds.value =
                        _resolvedIds.value + (lookupKey(id, normalizedType) to resolved)
                }
        } ?: item.id.takeIf { it.startsWith("tt") }
        return kbFolderWatchKeyId(imdbId, tmdbId)
    }

    /**
     * The TMDB id the badge pass filed for this item, or null when it resolved
     * none.
     *
     * The pass (`resolveAddonTmdbIds`) resolves `tvdb:<n>` and `tt…` raw ids and
     * files the answers in [_resolvedTmdbIds] under the item's own key - the key
     * [watchedKeys] reads. Navigation and the watch menu read the same entry
     * rather than resolving again: a tap-time `/find` would duplicate the pass's
     * work under its own semaphore and could race its filing, and no entry means
     * the item is unresolvable right now, so the press stays a no-op.
     */
    private fun resolvedTmdbId(item: KBContentItem, normalizedType: String): Int? =
        _resolvedTmdbIds.value[kbBadgeItemKey(item.id, normalizedType)]

    private fun normalizeType(raw: String?): String? =
        when (raw?.lowercase()) {
            "movie" -> "movie"
            "tv", "series" -> "series"
            else -> null
        }

    /**
     * Profile-switch isolation.
     *
     * Everything this page draws is built from the ACTIVE profile: its imported
     * KB collection URLs, its installed add-ons, its connected Trakt account,
     * its kids ceiling, and its own watch-history file (which is what the badges
     * read). This ViewModel is activity-scoped, so it survives the switch - and
     * [loadById] answers immediately for a folder it already holds, so reopening
     * the same folder id showed the profile being LEFT: its rails and its paging
     * pointers, with badges that no longer had a preload behind them (Home's own
     * reload clears the watched cache, and nothing on this page refilled it).
     *
     * Dropping the folder is what makes the next entry reload it: the screen's
     * own `LaunchedEffect(folderId)` runs on every fresh composition, and the
     * picker always lands Home (see MainActivity), so the folder screen is
     * disposed by the time a switch lands. The rails are then fetched against
     * the profile the viewer is about to look at, instead of one they have not
     * opened - and that load runs the badge preload again, which is the half
     * that had no trigger at all here.
     */
    private fun observeProfileSwitches() {
        viewModelScope.launch {
            var first = true
            var lastProfileId: String? = null
            ProfileManager.activeProfile.collect { profile ->
                if (first) {
                    // Skip the initial emission: whatever state this ViewModel
                    // holds was built under the profile active at creation.
                    first = false
                    lastProfileId = profile?.id
                    return@collect
                }
                // Editing a profile - rename, avatar, PIN, kids ceiling -
                // re-emits the active profile with the SAME id; only a
                // genuinely different profile is a switch.
                if (profile?.id == lastProfileId) return@collect
                lastProfileId = profile?.id
                dropForProfileSwitch()
            }
        }
        // E1: a language/region change that arrives while this page is open
        // (synced from another device, or a same-process locale tick) drops
        // and reloads the same folder so the localized titles and posters
        // repaint instead of serving the old language until process death.
        viewModelScope.launch {
            var lastScope = BrowseRailCache.currentScopeKey()
            AppLanguage.localeArrivals.collect {
                val current = BrowseRailCache.currentScopeKey()
                if (current == lastScope) return@collect
                lastScope = current
                dropForProfileSwitch()
            }
        }
    }

    /** Drops everything this ViewModel built from the profile being left. */
    private fun dropForProfileSwitch() {
        loadJob?.cancel()
        // Bumped FIRST: a rail still streaming from the profile we just left is
        // stale and must not publish into the cleared state below.
        loadGeneration += 1
        heroResolveJob?.cancel()
        tmdbRailSources.clear()
        currentFolderId = null
        loadedScopeKey = null
        // Cleared in memory only: the pin belongs to the profile being left, so
        // the next load reads the incoming profile's own value (see [load]).
        gridOverrideFolderId = null
        _tools.value = com.kennyb1201.kbstream.ui.components.DrilldownTools()
        failedImdbKeys.clear()
        failedAddonTmdbKeys.clear()
        _profileEpoch.value = _profileEpoch.value + 1
        _selectedSourceId.value = null
        _resolvedIds.value = emptyMap()
        // The addon item -> TMDB id mapping goes with it (spec 2026-11-30, F1):
        // it is identity, not watch state, but it belongs to the folder being
        // dropped and nothing below would ever expire it.
        _resolvedTmdbIds.value = emptyMap()
        _landscapeArt.value = emptyMap()
        lastLandscapeWanted = null
        _heroPreview.value = null
        _heroMeta.value = null
        _heroTmdbDetail.value = null
        _heroBackdropUrl.value = null
        _heroLogoUrl.value = null
        _heroTrailerKey.value = null
        // No folder held: the next entry resolves it by id against the incoming
        // profile - reporting "Couldn't find this collection." when that profile
        // does not import it - and loads its rails and badges from its own
        // configuration. Nothing is loaded here, because the viewer is on Home
        // by the time this runs.
        _state.value = UiState()
    }

    companion object {
        private const val PAGE_SIZE = 20

        // Same dwell as HomeViewModel before hero network work starts.
        private const val HERO_RESOLVE_DWELL_MS = 250L
    }
}
