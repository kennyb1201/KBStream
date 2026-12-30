package com.kennyb1201.kbstream.ui.studio

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.tmdb.BrowseRailCache
import com.kennyb1201.kbstream.data.tmdb.CrossBase
import com.kennyb1201.kbstream.data.tmdb.canonicalGenreId
import com.kennyb1201.kbstream.data.tmdb.StudioItem
import com.kennyb1201.kbstream.data.tmdb.StudioSection
import com.kennyb1201.kbstream.data.tmdb.TmdbGenre
import com.kennyb1201.kbstream.data.tmdb.TagRailPage
import com.kennyb1201.kbstream.data.tmdb.TmdbCompanyDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.refreshedSlots
import com.kennyb1201.kbstream.data.tmdb.sectionsInRailOrder
import com.kennyb1201.kbstream.ui.search.KIDS_GENRES
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.supervisorScope
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import java.util.concurrent.ConcurrentHashMap
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

data class StudioRailPagingState(
    val nextPage: Int = 2,
    val hasMore: Boolean = true,
    val isLoadingMore: Boolean = false,
    /** A load-more attempt failed; the tail offers an explicit retry (F2). */
    val loadFailed: Boolean = false
)

@HiltViewModel
class StudioViewModel @Inject constructor(
    application: Application,
    private val tmdbRepository: TmdbRepository
) : AndroidViewModel(application) {
    private val watchedStatusRepository = WatchedStatusRepository(application)

    private val _scopeEpoch = MutableStateFlow(0)
    val scopeEpoch: StateFlow<Int> = _scopeEpoch.asStateFlow()

    private val _sections = MutableStateFlow<List<StudioSection>>(emptyList())
    val sections: StateFlow<List<StudioSection>> = _sections.asStateFlow()

    // Persistent, synced with Home's rails and every Browse surface (batch I).
    private val _hideWatched =
        MutableStateFlow(AppPreferences.getHomeRailHideWatched(getApplication()))
    val hideWatched: StateFlow<Boolean> = _hideWatched.asStateFlow()

    /** Toggles the UNWATCHED chip: hides tiles already marked watched. */
    fun toggleHideWatched() {
        val next = !_hideWatched.value
        _hideWatched.value = next
        AppPreferences.setHomeRailHideWatched(getApplication(), next)
    }

    private val _resolvedIds = MutableStateFlow<Map<String, String>>(emptyMap())
    val resolvedIds: StateFlow<Map<String, String>> = _resolvedIds.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    // Surfaced to the screen so a failed load reads as a failure instead of
    // an empty company (same contract as TagViewModel/ActorViewModel).
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    // True when this page painted only SOME rails because the others failed
    // (F3): the page flags itself as partial instead of looking complete.
    private val _partialFailure = MutableStateFlow(false)
    val partialFailure: StateFlow<Boolean> = _partialFailure.asStateFlow()

    private val _pagingStates = MutableStateFlow<Map<String, StudioRailPagingState>>(emptyMap())
    val pagingStates: StateFlow<Map<String, StudioRailPagingState>> = _pagingStates.asStateFlow()

    // Every logo the header may draw, best first (see
    // TmdbRepository.getEntityLogoUrls). More than one because the top-ranked
    // mark for a brand is not always drawable - TMDB ships some networks only
    // as a plate the header cannot read - and the screen walks the list.
    private val _logoUrls = MutableStateFlow<List<String>>(emptyList())
    val logoUrls: StateFlow<List<String>> = _logoUrls.asStateFlow()

    private val _companyInfo = MutableStateFlow<TmdbCompanyDetail?>(null)
    val companyInfo: StateFlow<TmdbCompanyDetail?> = _companyInfo.asStateFlow()

    // True when this screen is a streaming SERVICE page (watch-provider
    // rails for movies + series) rather than a plain network/company page.
    private val _isService = MutableStateFlow(false)
    val isService: StateFlow<Boolean> = _isService.asStateFlow()

    // Reactive watched keys pipeline combining resolved IDs with the repository's hot update flow
    val watchedKeys: StateFlow<Set<String>> = combine(
        _sections,
        _resolvedIds,
        watchedStatusRepository.observeWatchUpdates()
    ) { sections: List<StudioSection>, resolvedMap: Map<String, String>, _ ->
        // No `resolvedMap.isEmpty()` guard: the badges no longer depend on the
        // resolution pass at all (see the tmdb-flavored candidate below), so a
        // load whose every resolution came back null still badges its rails.
        if (sections.isEmpty()) {
            emptySet()
        } else {
            // No ownership filter (spec 2026-12-01). The watched cache is
            // profile-scoped and every tracker leg behind it resolves per
            // ACTIVE profile, so a title on this page can only carry the
            // account signed in here; withholding a sibling-owned title's
            // badge withheld this profile's OWN state (the Detail episode-card
            // bug, one screen over).
            sections.flatMap { it.items }
                .flatMap { studioItem ->
                    val tmdbId = studioItem.item.id
                    val mediaType = normalizeMediaType(studioItem.mediaType) ?: return@flatMap emptyList()
                    // The keys this title has: the resolved IMDB flavor first,
                    // the raw `tmdb:<n>` one second (see [WatchedStatusKeys],
                    // which owns the rule and is where the past-the-cap and
                    // no-resolution cases are tested). Both are emitted when both
                    // match, so the tile's own IMDB check still hits first.
                    WatchedStatusKeys.watchedKeysOf(
                        tmdbId = tmdbId,
                        mediaType = mediaType,
                        resolvedImdbId = resolvedMap[lookupKey(tmdbId, mediaType)],
                        matches = watchedStatusRepository::isWatchedCached
                    )
                }
                .toSet()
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
        _sections,
        _resolvedIds,
        watchedStatusRepository.observeWatchUpdates()
    ) { sections: List<StudioSection>, resolvedMap: Map<String, String>, _ ->
        // Same two candidates as watchedKeys, against the partially-watched
        // state, and the same dropped `resolvedMap.isEmpty()` guard.
        if (sections.isEmpty()) {
            emptySet()
        } else {
            // Same rule as the checkmark set above: no ownership filter, and
            // the subtraction stays a SET on both sides.
            sections.flatMap { it.items }
                .flatMap { studioItem ->
                    val tmdbId = studioItem.item.id
                    val mediaType = normalizeMediaType(studioItem.mediaType) ?: return@flatMap emptyList()
                    WatchedStatusKeys.watchedKeysOf(
                        tmdbId = tmdbId,
                        mediaType = mediaType,
                        resolvedImdbId = resolvedMap[lookupKey(tmdbId, mediaType)],
                        matches = watchedStatusRepository::isPartiallyWatchedCached
                    )
                }
                .toSet() - watchedKeys.value
        }
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptySet()
    )

    // Caps parallel TMDB imdb-id lookups (same rationale as TagViewModel).
    private val imdbResolveSemaphore = Semaphore(permits = 8)
    private val studioResolutionLimit = 300

    private var currentId: Int? = null
    private var currentScopeKey: String? = null
    private var currentIsNetwork: Boolean = false
    private val appendedItemsByTitle = ConcurrentHashMap<String, MutableList<StudioItem>>()

    init {
        BrowseRailCache.observeScopeChanges(viewModelScope) { profileChanged ->
            resetForScopeChange(profileChanged)
        }
    }

    private fun resetForScopeChange(profileChanged: Boolean = true) {
        loadJob?.cancel()
        loadGeneration += 1
        currentId = null
        currentScopeKey = null
        currentIsNetwork = false
        currentProviderId = null
        currentNetworkOrCompanyId = null
        currentNetworkIsCompany = false
        currentOriginalsCompanyId = null
        currentName = null
        // A language/ceiling change on the SAME profile keeps the canonical
        // genre selection (Drilldowns B3); a profile switch clears it (A5).
        if (profileChanged) {
            currentGenreId = null
            _selectedGenreId.value = null
        }
        currentRouteKey = null
        _hideWatched.value = AppPreferences.getHomeRailHideWatched(getApplication())
        _browseGenres.value = emptyList()
        _sections.value = emptyList()
        _resolvedIds.value = emptyMap()
        _pagingStates.value = emptyMap()
        appendedItemsByTitle.clear()
        _logoUrls.value = emptyList()
        _companyInfo.value = null
        _isLoading.value = true
        _error.value = null
        _partialFailure.value = false
        _scopeEpoch.value = _scopeEpoch.value + 1
    }

    /** Blank TMDB key reads as unconfigured, not "Nothing found" (F3). */
    private fun tmdbUnconfiguredMessage(): String = getApplication<Application>().getString(
        R.string.anime_row_not_configured,
        getApplication<Application>().getString(R.string.ratings_source_tmdb)
    )

    private var currentProviderId: Int? = null
    private var currentNetworkOrCompanyId: Int? = null
    private var currentNetworkIsCompany: Boolean = false
    private var currentOriginalsCompanyId: Int? = null

    // The route's own label for the brand. Read by the logo lookup: a brand
    // TMDB holds no artwork for is looked for under its name, and a twin id is
    // only trusted when its entry carries the same name (see
    // TmdbRepository.getEntityLogoUrls).
    private var currentName: String? = null

    /**
     * The route this ViewModel last loaded, as the session cache keys it.
     *
     * Only used to tell a re-entry (same route, header art still valid) from a
     * route change (chip click, another brand), which now matters because a
     * cache hit no longer clears state.
     */
    private var currentRouteKey: String? = null

    /**
     * The rail load currently in flight, if any.
     *
     * A browse screen's rails stream in (see `streamBrowseSections`), which
     * means a load outlives the call that started it: tapping a genre chip, or
     * opening a second network while the first is still filling in, starts a
     * new load while the old one is still mid-flight. Cancelling the old one
     * stops work for a screen nobody is looking at any more.
     */
    private var loadJob: Job? = null

    /**
     * Which load owns the state. Bumped by every [load]; a rail or a header
     * fragment that arrives from an older load is dropped instead of being
     * written over the newer load's rails (every write in [load] checks this).
     */
    private var loadGeneration = 0

    // Genre chip filter: when non-null, rails re-run with the selected
    // genre ANDed onto the screen's base dimension (provider / network /
    // company, whichever the browse entry carries).
    private var currentGenreId: Int? = null
    private val _browseGenres = MutableStateFlow<List<TmdbGenre>>(emptyList())
    val browseGenres: StateFlow<List<TmdbGenre>> = _browseGenres.asStateFlow()

    private val _selectedGenreId = MutableStateFlow<Int?>(null)
    val selectedGenreId: StateFlow<Int?> = _selectedGenreId.asStateFlow()

    /** Genre chips act on the loaded entity's base dimension. */
    fun crossGenreBase(): CrossBase? {
        val id = currentId ?: return null
        // A network dimension is TV-only in TMDB's discover, so the genre
        // rails need the brand's company id to keep the MOVIES rails alive
        // once a genre chip is active.
        val networkCompanyId = if (currentNetworkIsCompany) null else currentOriginalsCompanyId
        val providerId = currentProviderId
        val networkOrCompanyId = currentNetworkOrCompanyId
        return when {
            // A watch-provider base needs the provider id; entries whose
            // header id is the company itself use the company kind.
            providerId != null -> CrossBase("provider", providerId)
            networkOrCompanyId != null -> CrossBase(
                if (currentNetworkIsCompany) "company" else "network",
                networkOrCompanyId,
                companyId = networkCompanyId
            )
            // Plain network/studio page: header id IS the dimension.
            else -> CrossBase(
                if (currentIsNetwork) "network" else "company",
                id,
                companyId = if (currentIsNetwork) currentOriginalsCompanyId else null
            )
        }
    }

    /** Select/clear the genre filter and reload the rails. */
    fun onGenreSelected(genreId: Int?) {
        val id = currentId ?: return
        val canonical = genreId?.let(::canonicalGenreId)
        if (canonical == currentGenreId) return
        load(
            id,
            currentIsNetwork,
            currentProviderId,
            currentNetworkOrCompanyId,
            currentNetworkIsCompany,
            currentOriginalsCompanyId,
            currentName,
            canonical
        )
    }

    /**
     * The key a tile is compared under. Delegates to [WatchedStatusKeys.key],
     * so the keys the screen tests and the keys the sets above are built from
     * cannot describe the same title differently.
     */
    fun watchedKey(id: String, type: String): String = WatchedStatusKeys.key(id, type)

    fun lookupKey(tmdbId: Int, mediaType: String): String =
        "${mediaType.lowercase()}::$tmdbId"

    fun load(
        id: Int,
        isNetwork: Boolean,
        providerId: Int? = null,
        networkOrCompanyId: Int? = null,
        networkIsCompany: Boolean = false,
        originalsCompanyId: Int? = null,
        // The route's label for the brand; see [currentName].
        name: String? = null,
        genreId: Int? = null,
        // The retry path: a manual retry means the page is wrong, so it ignores
        // this session's cached entry for the route and replaces it.
        refresh: Boolean = false
    ) {
        val canonicalGenre = genreId?.let(::canonicalGenreId)
        val scopeKey = BrowseRailCache.currentScopeKey()
        val routeKeyForCache =
            BrowseRailCache.keyOf(
                "studio",
                id,
                isNetwork,
                providerId,
                networkOrCompanyId,
                networkIsCompany,
                originalsCompanyId,
                name,
                canonicalGenre
            )
        val isSameRoute =
            currentId == id &&
            currentIsNetwork == isNetwork &&
            currentProviderId == providerId &&
            currentNetworkOrCompanyId == networkOrCompanyId &&
            currentOriginalsCompanyId == originalsCompanyId &&
            currentName == name &&
            currentGenreId == canonicalGenre &&
            currentScopeKey == scopeKey &&
            _sections.value.isNotEmpty() &&
            !_partialFailure.value &&
            !BrowseRailCache.isPartial(routeKeyForCache)

        if (isSameRoute && !refresh) return
        val samePage =
            currentId == id &&
                currentIsNetwork == isNetwork &&
                currentProviderId == providerId &&
                currentNetworkOrCompanyId == networkOrCompanyId &&
                currentOriginalsCompanyId == originalsCompanyId &&
                currentName == name &&
                currentGenreId == canonicalGenre &&
                currentScopeKey == scopeKey
        if (!samePage) appendedItemsByTitle.clear()

        // The header art belongs to the ROUTE: a genre chip or another brand
        // re-enters the same ViewModel, and the cache-hit path below does not
        // clear state (that is the point of it), so the previous route's logo
        // and blurb are dropped here, before anything can draw them.

        if (currentRouteKey != null && currentRouteKey != routeKeyForCache) {
            _logoUrls.value = emptyList()
            _companyInfo.value = null
        }
        currentRouteKey = routeKeyForCache

        currentScopeKey = scopeKey
        currentId = id
        currentIsNetwork = isNetwork
        currentProviderId = providerId
        currentNetworkOrCompanyId = networkOrCompanyId
        currentName = name
        currentGenreId = canonicalGenre
        _selectedGenreId.value = canonicalGenre
        currentNetworkIsCompany = networkIsCompany
        currentOriginalsCompanyId = originalsCompanyId

        // The chip row was rendering "All" only: the flow existed but nothing
        // ever populated it. Load the TMDB genre list like DecadeViewModel
        // does so services/networks/studios actually get genre chips.
        viewModelScope.launch {
            runCatchingCancellable {
                val language = AppLanguage.uiLanguageTag(getApplication<Application>())
                val genres = tmdbRepository.getLocalizedBrowseGenres(language)
                    ?: tmdbRepository.getBrowseGenres()
                _browseGenres.value = if (tmdbRepository.kidsMaxAge() != null) {
                    val allowed = KIDS_GENRES.mapTo(HashSet()) { it.id }
                    genres.filter { it.id in allowed }
                } else {
                    genres
                }
            }.onFailure { Log.w("STUDIO_VM", "browse genres failed: ${it.message}") }
        }

        // Anything with a watch provider, or a company-identified brand
        // (niche streamers whose header id IS the company), runs the service
        // rails. A plain NETWORK entry keeps the network route even when it
        // carries a company id: the network page now renders its MOVIES
        // rails through that company (see TmdbRepository.getByNetwork), so
        // it no longer has to give up its series rails to see the movie
        // slate — which is what the old routing did.
        val serviceRoute = providerId != null ||
            (originalsCompanyId != null && !isNetwork)

        loadJob?.cancel()
        val generation = ++loadGeneration

        // Rails are published by their index in the screen's rail order (see
        // streamBrowseSections), so the growing page is held as slots rather
        // than appended to as it arrives.
        val slots = ConcurrentHashMap<Int, StudioSection>()

        // The page's identity for the session cache: every id the route is
        // keyed by, so a network and a company that share a number - and the
        // same brand with and without a genre chip - are different pages.
        val cacheKey = routeKeyForCache

        val onSection: suspend (Int, StudioSection) -> Unit = { index, section ->
            if (generation == loadGeneration) {
                val mergedSection = withAppendedItems(section)
                slots[index] = mergedSection
                _sections.value = sectionsInRailOrder(slots)
                publishPagingForPublishedSection(mergedSection)
                // The skeleton goes as soon as there is a rail to look at: the
                // rest of the page keeps filling in behind the viewer instead
                // of holding the whole screen back for its slowest rail.
                _isLoading.value = false
                viewModelScope.launch {
                    resolveAndPreloadWatched(listOf(mergedSection), railQueries = slots.size)
                }
            }
        }

        _isService.value = serviceRoute

        // A page this session already loaded is on screen before this call
        // returns (see [BrowseRailCache]): the cached rails go into the SAME
        // slots the refresh streams into, so each arriving rail replaces its
        // cached self in place and the page never reshuffles under the viewer.
        val cached = if (refresh) null else BrowseRailCache.rails(cacheKey)

        if (cached != null) {
            slots.putAll(cached)
            val cachedSections = sectionsInRailOrder(slots).map(::withAppendedItems)
            _error.value = null
            _isLoading.value = false
            _sections.value = cachedSections
            _pagingStates.value = pagingStatesFor(cachedSections)
            _partialFailure.value = BrowseRailCache.isPartial(cacheKey)
        }

        loadJob = viewModelScope.launch {
            if (cached == null) {
                if (samePage && _sections.value.isNotEmpty()) {
                    _error.value = null
                    _partialFailure.value = false
                    _isLoading.value = false
                    _sections.value.forEachIndexed { index, existing -> slots[index] = existing }
                } else {
                    _isLoading.value = true
                    _error.value = null
                    _partialFailure.value = false
                    _sections.value = emptyList()
                    _resolvedIds.value = emptyMap()
                    _pagingStates.value = emptyMap()
                    _logoUrls.value = emptyList()
                    _companyInfo.value = null
                }
            } else {
                // Rows come from the cache; badges never do (see [load]'s rule
                // in the tag page: the watched resolution runs on every hit).
                launch {
                    resolveAndPreloadWatched(_sections.value)
                }
            }

            // Clear logo + blurb for the header. Networks use their own TMDB
            // endpoints (a network id is not a company id), so route by type.
            //
            // Both are fetched CONCURRENTLY with the rails below. They used
            // to be awaited one after the other before the six-rail discover
            // fan-out even started, so a network page waited on the sum of
            // three independent sets of round-trips (logo + detail + rails)
            // instead of the slowest one.
            val logoDeferred = async {
                try {
                    tmdbRepository.getEntityLogoUrls(
                        entityId = id,
                        isNetwork = isNetwork,
                        providerId = providerId,
                        name = currentName,
                        originalsCompanyId = currentOriginalsCompanyId
                    )
                } catch (e: Exception) {
                    Log.w("STUDIO_VM", "Logo lookup failed for id=$id", e)
                    emptyList()
                }
            }
            val detailDeferred = async {
                try {
                    tmdbRepository.getEntityDetail(id, isNetwork)
                } catch (e: Exception) {
                    Log.w("STUDIO_VM", "Entity detail failed for id=$id", e)
                    null
                }
            }

            try {
                val genreId = currentGenreId
                val crossBase = crossGenreBase()
                var failedRails = 0
                val onFailedRails: (Int) -> Unit = { count -> failedRails = count }
                val result = when {
                    // Genre chip active: genre ANDed onto the base dimension
                    // (provider rails skip originals, which are not the chip's
                    // target and would just repeat it).
                    genreId != null && crossBase != null ->
                        tmdbRepository.getInitialCrossGenreSections(
                            base = crossBase,
                            genreId = genreId,
                            onSection = onSection,
                            onFailedRails = onFailedRails
                        )
                    // Service pages discover through watch-provider rails
                    // (movies + series) instead of network/company rails.
                    // The ORIGINALS rails (network/company discover) ride
                    // along when the browse entry carries those ids.
                    serviceRoute ->
                        tmdbRepository.getInitialServiceSections(
                            providerId = providerId,
                            networkOrCompanyId = networkOrCompanyId,
                            networkIsCompany = networkIsCompany,
                            originalsCompanyId = originalsCompanyId,
                            onSection = onSection,
                            onFailedRails = onFailedRails
                        )
                    isNetwork ->
                        tmdbRepository.getByNetwork(
                            id,
                            companyId = originalsCompanyId,
                            onSection = onSection,
                            onFailedRails = onFailedRails
                        )
                    else ->
                        tmdbRepository.getByCompany(
                            id,
                            onSection,
                            onFailedRails = onFailedRails
                        )
                }

                // A load that was replaced while it ran must not write over the
                // rails the newer one has already published.
                if (generation != loadGeneration) return@launch

                _sections.value = result.map(::withAppendedItems)
                _pagingStates.value = pagingStatesFor(result)
                BrowseRailCache.store(cacheKey, refreshedSlots(slots, result))
                if (failedRails > 0) {
                    BrowseRailCache.markPartial(cacheKey)
                    _partialFailure.value = true
                } else {
                    _partialFailure.value = false
                }
                if (result.isEmpty() && !tmdbRepository.isTmdbConfigured() && cached == null) {
                    _error.value = tmdbUnconfiguredMessage()
                }
            } catch (e: Exception) {
                if (generation == loadGeneration && cached == null) {
                    // A failed REFRESH leaves the cached page on screen - stale
                    // beats empty, the same rule the CW rail follows for a
                    // tracker that never answers.
                    _error.value = if (!tmdbRepository.isTmdbConfigured()) {
                        tmdbUnconfiguredMessage()
                    } else {
                        getApplication<Application>().getString(R.string.browse_load_failed)
                    }
                }
                if (generation == loadGeneration && cached != null) {
                    BrowseRailCache.markRetry(cacheKey)
                    BrowseRailCache.markPartial(cacheKey)
                    _partialFailure.value = true
                }
                Log.e("STUDIO_VM", "load failed for id=$id isNetwork=$isNetwork", e)
            }

            // Collected last: the rails are what the screen is for, so they
            // own the loading state, while the header art/blurb have been in
            // flight alongside them and land in the same frame.
            val logos = logoDeferred.await()
            val detail = detailDeferred.await()
            if (generation == loadGeneration) {
                _logoUrls.value = logos
                _companyInfo.value = detail
                _isLoading.value = false
            }

            val loadedSections = _sections.value
            if (loadedSections.isNotEmpty()) {
                launch {
                    delay(350)
                    resolveAndPreloadWatched(loadedSections)
                }
            }
        }
    }

    private fun withAppendedItems(section: StudioSection): StudioSection {
        val appended = appendedItemsByTitle[section.title].orEmpty()
        if (appended.isEmpty()) return section
        val merged = (section.items + appended).distinctBy { item ->
            "${item.mediaType.lowercase()}:${item.item.id}"
        }
        return if (merged.size == section.items.size) section else section.copy(items = merged)
    }

    private fun rememberAppendedItems(title: String, items: List<StudioItem>) {
        if (items.isEmpty()) return
        val list = appendedItemsByTitle.getOrPut(title) { mutableListOf() }
        synchronized(list) {
            list += items
        }
    }

    private fun publishPagingForPublishedSection(section: StudioSection) {
        val current = _pagingStates.value
        val existing = current[section.title]
        val updated = when {
            existing == null -> StudioRailPagingState(
                nextPage = section.nextPage,
                hasMore = section.hasMore
            )
            existing.nextPage > section.nextPage -> existing
            else -> existing.copy(
                nextPage = section.nextPage,
                hasMore = section.hasMore,
                loadFailed = existing.loadFailed && section.hasMore
            )
        }
        if (updated != existing) {
            _pagingStates.value = current + (section.title to updated)
        }
    }

    /** The page's paging state, preserving any appended pages already reached. */
    private fun pagingStatesFor(
        sections: List<StudioSection>
    ): Map<String, StudioRailPagingState> {
        val previous = _pagingStates.value
        return sections.associate { section ->
            val existing = previous[section.title]
            section.title to if (existing != null && existing.nextPage > section.nextPage) {
                existing
            } else {
                StudioRailPagingState(
                    nextPage = section.nextPage,
                    hasMore = section.hasMore,
                    isLoadingMore = false,
                    loadFailed = existing?.loadFailed == true && section.hasMore
                )
            }
        }
    }

    fun loadMoreSection(title: String) {
        val screenId = currentId ?: return
        // Captured at CALL time, and checked before any write below: every
        // studio/network/company page builds its rails from the same
        // STANDARD_BROWSE_TITLES, so a page that lands after the viewer opened
        // another page merges into an identically titled rail there and
        // overwrites its paging state (the same defect Tag's view model had).
        val generation = loadGeneration
        val existingSection = _sections.value.firstOrNull { it.title == title }
        val existingState = _pagingStates.value[title] ?: existingSection?.let {
            StudioRailPagingState(nextPage = it.nextPage, hasMore = it.hasMore)
        }
        if (existingState == null || existingState.isLoadingMore || !existingState.hasMore) return
        val pageNumber = existingState.nextPage
        _pagingStates.value = _pagingStates.value + (
            title to existingState.copy(isLoadingMore = true, loadFailed = false)
        )

        viewModelScope.launch {
            try {
                val genreId = currentGenreId
                val crossBase = crossGenreBase()
                val page: TagRailPage = when {
                    genreId != null && crossBase != null ->
                        tmdbRepository.getCrossGenreRailPage(
                            base = crossBase,
                            genreId = genreId,
                            title = title,
                            page = pageNumber
                        )
                    // Provider rails and company-identified brands first:
                    // service entries are `isNetwork` too, so the network
                    // branch below must not swallow them.
                    currentProviderId != null ||
                        (currentOriginalsCompanyId != null && !currentIsNetwork) ->
                        tmdbRepository.getServiceRailPage(
                            providerId = currentProviderId,
                            title = title,
                            page = pageNumber,
                            networkOrCompanyId = currentNetworkOrCompanyId,
                            networkIsCompany = currentNetworkIsCompany,
                            originalsCompanyId = currentOriginalsCompanyId
                        )
                    currentIsNetwork ->
                        tmdbRepository.getNetworkRailPage(
                            screenId,
                            title,
                            pageNumber,
                            companyId = currentOriginalsCompanyId
                        )
                    else ->
                        tmdbRepository.getCompanyRailPage(screenId, title, pageNumber)
                }

                if (generation != loadGeneration) return@launch
                // A failed page is NOT the end of the rail: throw so the catch
                // keeps hasMore/nextPage and paints the retry tail (F2).
                if (page.failed) throw IllegalStateException("rail page failed")
                val existingSectionNow = _sections.value.firstOrNull { it.title == title }
                if (existingSectionNow != null && page.items.isNotEmpty()) {
                    rememberAppendedItems(title, page.items)
                    val mergedItems = (existingSectionNow.items + page.items)
                        .distinctBy { item ->
                            "${item.mediaType.lowercase()}:${item.item.id}"
                        }

                    val updatedSections = _sections.value.map { section ->
                        if (section.title == title) {
                            section.copy(items = mergedItems)
                        } else {
                            section
                        }
                    }

                    _sections.value = updatedSections
                    // Only the page that just arrived needs resolving; every
                    // earlier page was resolved when it landed.
                    resolveAndPreloadWatched(updatedSections, onlyItems = page.items)
                }

                _pagingStates.value = _pagingStates.value.toMutableMap().apply {
                    val current = this[title]
                    if (current != null && current.nextPage > pageNumber) {
                        this[title] = current.copy(isLoadingMore = false, loadFailed = false)
                    } else {
                        this[title] = StudioRailPagingState(
                            // Resumes after whatever page deepening already merged
                            // for this rail (see TagRailPage.nextPage).
                            nextPage = page.nextPage,
                            hasMore = page.hasMore,
                            isLoadingMore = false,
                            loadFailed = false
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("STUDIO_VM", "loadMoreSection failed for $title", e)
                if (generation != loadGeneration) return@launch
                _pagingStates.value = _pagingStates.value.toMutableMap().apply {
                    val current = this[title] ?: return@apply
                    this[title] = if (current.nextPage > pageNumber) {
                        current.copy(isLoadingMore = false, loadFailed = false)
                    } else {
                        current.copy(isLoadingMore = false, loadFailed = true)
                    }
                }
            }
        }
    }

    private suspend fun resolveAndPreloadWatched(
        sections: List<StudioSection>,
        /** The rows a page just added. Null means the initial whole-list pass. */
        onlyItems: List<StudioItem>? = null,
        railQueries: Int = sections.size
    ) {
        try {
            if (sections.isEmpty()) {
                _resolvedIds.value = emptyMap()
                return
            }

            val candidateItems = onlyItems ?: sections.flatMap { it.items }

            // The badge preload, UNCAPPED and ahead of the resolution below:
            // this is the raw `tmdb:<n>` flavor the watched pipeline already
            // answers under, and it costs local DB plus the already-cached Simkl
            // snapshot - no network. It has to run even when every resolution
            // comes back null, which is exactly the case the `resolved.isEmpty()`
            // return below used to leave bare. HomeViewModel's watched refresh
            // preloads its whole rail list the same way, and for the same
            // reason: the old tt-only view of the pipeline silently dropped
            // every tmdb-keyed item.
            val tmdbPairs = candidateItems
                .mapNotNull { studioItem ->
                    val tmdbId = studioItem.item.id
                    val mediaType = normalizeMediaType(studioItem.mediaType) ?: return@mapNotNull null
                    if (tmdbId <= 0) null else "tmdb:$tmdbId" to mediaType
                }
                .distinct()
            watchedStatusRepository.preload(tmdbPairs)

            val resolvedNow = _resolvedIds.value
            val uniqueItems = candidateItems
                .mapNotNull { studioItem ->
                    val tmdbId = studioItem.item.id
                    val mediaType = normalizeMediaType(studioItem.mediaType) ?: return@mapNotNull null
                    if (tmdbId <= 0) null else tmdbId to mediaType
                }
                .distinct()
                .filter { (tmdbId, mediaType) -> resolvedNow[lookupKey(tmdbId, mediaType)] == null }
                // Studio's 12 rail queries stay bounded to 300 resolutions per
                // pass; the badge preload above still covers every row locally.
                .take(studioResolutionLimit)
            com.kennyb1201.kbstream.data.reporting.DrilldownsTrace.recordStudio(
                railQueries = railQueries,
                resolutions = uniqueItems.size
            )

            if (uniqueItems.isEmpty()) {
                // A page of already-resolved rows, or a cached page whose
                // resolutions are still in hand, must not wipe the map.
                if (onlyItems == null && resolvedNow.isEmpty()) {
                    _resolvedIds.value = emptyMap()
                }
                return
            }

            val resolvedTriples = supervisorScope {
                uniqueItems.map { (tmdbId, mediaType) ->
                    async {
                        val imdbId = runCatchingCancellable {
                            imdbResolveSemaphore.withPermit {
                                tmdbRepository.resolveImdbId(tmdbId, mediaType)
                            }
                        }.getOrNull()
                        Triple(tmdbId, mediaType, imdbId)
                    }
                }.map { it.await() }
            }

            val resolved = resolvedTriples.filter { (_, _, imdbId) ->
                !imdbId.isNullOrBlank()
            }

            if (resolved.isEmpty()) {
                if (onlyItems == null && resolvedNow.isEmpty()) {
                    _resolvedIds.value = emptyMap()
                }
                return
            }

            val newResolvedIds = resolved.mapNotNull { (tmdbId, mediaType, imdbId) ->
                imdbId?.let { lookupKey(tmdbId, mediaType) to it }
            }.toMap()
            // Accumulate across pages: an earlier page's IMDb keys must stay
            // resolvable when a later page lands (Drilldowns F1).
            _resolvedIds.value = _resolvedIds.value + newResolvedIds

            val preloadItems = resolved
                .mapNotNull { (_, mediaType, imdbId) -> imdbId?.let { it to mediaType } }
                .distinct()

            watchedStatusRepository.preload(preloadItems)

            Log.d(
                "STUDIO_WATCHED",
                "resolveAndPreloadWatched done, items=${uniqueItems.size}, resolved=${resolved.size}"
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Cancellation is not a failure: rethrow so the scope that was
            // canceled stops here instead of logging it and clearing state as
            // if the work had simply failed.
            throw e
        } catch (e: Exception) {
            Log.e("STUDIO_WATCHED", "resolveAndPreloadWatched failed: ${e.message}", e)
            // Keep whatever resolutions are already in hand; a failed page
            // must not strip badges from rows that loaded fine.
        }
    }

    fun resolveAndNavigate(
        tmdbId: Int,
        mediaType: String,
        onNavigateDetail: (String, String) -> Unit
    ) {
        viewModelScope.launch {
            val normalizedType = normalizeMediaType(mediaType) ?: return@launch
            val imdbId = _resolvedIds.value[lookupKey(tmdbId, normalizedType)]
                ?: runCatchingCancellable {
                    tmdbRepository.resolveImdbId(tmdbId, normalizedType)
                }.getOrNull()

            // The Detail route resolves a TMDB id itself, so a title TMDB has
            // no IMDb id for - or one whose resolution failed offline - still
            // opens its page instead of dying silently on the press. The
            // actor page's cards have done this all along; the browse cards
            // used to navigate only on a non-blank IMDb id and swallow the
            // press otherwise.
            val routeId = imdbId?.takeIf { it.isNotBlank() }
                ?: WatchedStatusKeys.tmdbKeyId(tmdbId)
            onNavigateDetail(normalizedType, routeId)
        }
    }

    private fun normalizeMediaType(mediaType: String?): String? =
        when (mediaType?.lowercase()) {
            "movie" -> "movie"
            "tv", "series" -> "series"
            else -> null
        }

    /**
     * Long-press "Mark as Watched" on a rail poster: resolves the TMDB id
     * to an IMDB id, records the persistent local watched override
     * (mirrored to SIMKL when connected) and caches the resolution so the
     * rail badge updates reactively.
     */
    fun markAsWatched(
        tmdbId: Int,
        mediaType: String
    ) {
        viewModelScope.launch {
            val normalizedType = normalizeMediaType(mediaType) ?: return@launch
            val lookup = lookupKey(tmdbId, normalizedType)
            val imdbId = _resolvedIds.value[lookup]
                ?: runCatchingCancellable {
                    tmdbRepository.resolveImdbId(tmdbId, normalizedType)
                }.getOrNull()

            if (imdbId.isNullOrBlank()) {
                // No IMDb id to key the mark under: write it under this title's
                // own `tmdb:<n>` flavor, which the rail badge already consults
                // (see [WatchedStatusKeys]). Returning here instead was a silent
                // no-op on the menu row the viewer had just pressed - the actor
                // page's marks fall back the same way.
                runCatchingCancellable {
                    watchedStatusRepository.markWatchedLocal(
                        WatchedStatusKeys.tmdbKeyId(tmdbId),
                        normalizedType
                    )
                }.onFailure { e ->
                    Log.e("STUDIO_WATCHED", "markAsWatched failed tmdb=$tmdbId", e)
                }
                return@launch
            }

            if (_resolvedIds.value[lookup] == null) {
                _resolvedIds.value = _resolvedIds.value + (lookup to imdbId)
            }

            runCatchingCancellable {
                watchedStatusRepository.markWatchedLocal(imdbId, normalizedType)
            }.onFailure { e ->
                Log.e("STUDIO_WATCHED", "markAsWatched failed tmdb=$tmdbId", e)
            }
        }
    }

    /**
     * Long-press "Mark as Unwatched" on a rail poster: resolves the TMDB id
     * to an IMDB id, removes the persistent local watched override
     * (mirrored as a Simkl history delete when connected) and caches the
     * resolution so the rail badge updates reactively.
     */
    fun markUnwatched(
        tmdbId: Int,
        mediaType: String
    ) {
        viewModelScope.launch {
            val normalizedType = normalizeMediaType(mediaType) ?: return@launch
            val lookup = lookupKey(tmdbId, normalizedType)
            val imdbId = _resolvedIds.value[lookup]
                ?: runCatchingCancellable {
                    tmdbRepository.resolveImdbId(tmdbId, normalizedType)
                }.getOrNull()

            if (imdbId.isNullOrBlank()) {
                // Same fallback as markAsWatched: clear under this title's own
                // `tmdb:<n>` flavor rather than leaving the press a no-op.
                runCatchingCancellable {
                    watchedStatusRepository.markUnwatchedLocal(
                        WatchedStatusKeys.tmdbKeyId(tmdbId),
                        normalizedType
                    )
                }.onFailure { e ->
                    Log.e("STUDIO_WATCHED", "markUnwatched failed tmdb=$tmdbId", e)
                }
                return@launch
            }

            if (_resolvedIds.value[lookup] == null) {
                _resolvedIds.value = _resolvedIds.value + (lookup to imdbId)
            }

            runCatchingCancellable {
                watchedStatusRepository.markUnwatchedLocal(imdbId, normalizedType)
            }.onFailure { e ->
                Log.e("STUDIO_WATCHED", "markUnwatched failed tmdb=$tmdbId", e)
            }
        }
    }

    suspend fun resolveImdbId(tmdbId: Int, type: String): String? =
        tmdbRepository.resolveImdbId(tmdbId, normalizeMediaType(type) ?: type)
}
