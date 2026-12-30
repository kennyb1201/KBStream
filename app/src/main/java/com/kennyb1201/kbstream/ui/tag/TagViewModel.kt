package com.kennyb1201.kbstream.ui.tag

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.tmdb.BrowseRailCache
import com.kennyb1201.kbstream.data.tmdb.StudioItem
import com.kennyb1201.kbstream.data.tmdb.canonicalGenreId
import com.kennyb1201.kbstream.data.tmdb.StudioSection
import com.kennyb1201.kbstream.data.tmdb.TagRailPage
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.refreshedSlots
import com.kennyb1201.kbstream.data.tmdb.sectionsInRailOrder
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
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
import com.kennyb1201.kbstream.data.settings.AppPreferences
import java.util.concurrent.ConcurrentHashMap
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

data class RailPagingState(
    val nextPage: Int = 2,
    val hasMore: Boolean = true,
    val isLoadingMore: Boolean = false,
    /** A load-more attempt failed; the tail offers an explicit retry (F2). */
    val loadFailed: Boolean = false
)

@HiltViewModel
class TagViewModel @Inject constructor(
    application: Application,
    private val tmdbRepository: TmdbRepository
) : AndroidViewModel(application) {
    private val watchedStatusRepository = WatchedStatusRepository(application)

    private val _scopeEpoch = MutableStateFlow(0)
    val scopeEpoch: StateFlow<Int> = _scopeEpoch.asStateFlow()

    private val _sections = MutableStateFlow<List<StudioSection>>(emptyList())
    val sections: StateFlow<List<StudioSection>> = _sections.asStateFlow()

    // The UNWATCHED chip (Browse batch I): persisted per profile in the same
    // synced pref Home's rails use, so every Browse surface agrees and the
    // choice travels between devices.
    private val _hideWatched =
        MutableStateFlow(AppPreferences.getHomeRailHideWatched(getApplication()))
    val hideWatched: StateFlow<Boolean> = _hideWatched.asStateFlow()

    /** Toggles the UNWATCHED chip: hides tiles already marked watched. */
    fun toggleHideWatched() {
        val next = !_hideWatched.value
        _hideWatched.value = next
        AppPreferences.setHomeRailHideWatched(getApplication(), next)
    }

    // Browse batch H: media, rating and decade cross-filters on tag pages.
    private val _mediaFilter = MutableStateFlow(TagMediaFilter.ALL)
    val mediaFilter: StateFlow<TagMediaFilter> = _mediaFilter.asStateFlow()
    fun setMediaFilter(filter: TagMediaFilter) { _mediaFilter.value = filter }

    private val _minRating = MutableStateFlow<Int?>(null)
    val minRating: StateFlow<Int?> = _minRating.asStateFlow()
    fun setMinRating(value: Int?) { _minRating.value = value }

    private val _yearFilter = MutableStateFlow(TagYearFilter.ALL)
    val yearFilter: StateFlow<TagYearFilter> = _yearFilter.asStateFlow()
    fun setYearFilter(filter: TagYearFilter) { _yearFilter.value = filter }

    private val _resolvedIds = MutableStateFlow<Map<String, String>>(emptyMap())
    val resolvedIds: StateFlow<Map<String, String>> = _resolvedIds.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    // True when this page painted only SOME rails because the others failed
    // (F3): the page flags itself as partial instead of looking complete.
    private val _partialFailure = MutableStateFlow(false)
    val partialFailure: StateFlow<Boolean> = _partialFailure.asStateFlow()

    private val _pagingStates = MutableStateFlow<Map<String, RailPagingState>>(emptyMap())
    val pagingStates: StateFlow<Map<String, RailPagingState>> = _pagingStates.asStateFlow()

    // Fully reactive hot StateFlow pipeline for watched keys combining sections, resolved IDs, and repository updates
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

    // Caps parallel TMDB imdb-id lookups so a full tag screen's watched
    // preload can't flood the shared OkHttp connection pool and starve
    // whichever screen the user navigated to mid-load.
    private val imdbResolveSemaphore = Semaphore(permits = 8)

    private var currentId: Int? = null
    private var currentIsKeyword: Boolean = false
    private var currentScopeKey: String? = null
    // Pages appended by scroll after the screen's first page/deepening. Every
    // later publish of the same route merges them back in, so a refresh or a
    // late deepening reply never drops rows the viewer already reached.
    private val appendedItemsByTitle = ConcurrentHashMap<String, MutableList<StudioItem>>()

    init {
        BrowseRailCache.observeScopeChanges(viewModelScope) { _ -> resetForScopeChange() }
    }

    private fun resetForScopeChange() {
        loadJob?.cancel()
        loadGeneration += 1
        currentId = null
        currentIsKeyword = false
        currentScopeKey = null
        _hideWatched.value = AppPreferences.getHomeRailHideWatched(getApplication())
        _mediaFilter.value = TagMediaFilter.ALL
        _minRating.value = null
        _yearFilter.value = TagYearFilter.ALL
        _sections.value = emptyList()
        _resolvedIds.value = emptyMap()
        _pagingStates.value = emptyMap()
        appendedItemsByTitle.clear()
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

    /**
     * The rail load in flight, if any. A genre or keyword screen's rails
     * stream in (see `streamBrowseSections`), so a load outlives the call that
     * started it - opening a second genre while the first still fills in runs
     * both, and the older one is stopped here.
     */
    private var loadJob: Job? = null

    /**
     * Which load owns the state. Bumped by every [load], so rails and paging
     * state arriving from a replaced load are dropped instead of being written
     * over the newer load's.
     */
    private var loadGeneration = 0

    /**
     * The key a tile is compared under. Delegates to [WatchedStatusKeys.key],
     * so the keys the screen tests and the keys the sets above are built from
     * cannot describe the same title differently.
     */
    fun watchedKey(id: String, type: String): String = WatchedStatusKeys.key(id, type)

    fun lookupKey(tmdbId: Int, mediaType: String): String =
        "${mediaType.lowercase()}::$tmdbId"

    /**
     * Loads this page's rails: from the session cache first, from the network
     * behind them.
     *
     * A browse page is screen-scoped, so without a cache to reach for, every
     * return to a genre or keyword paid for all six discover rails again behind
     * a fresh skeleton (see [BrowseRailCache], which is where that memo lives
     * for exactly this reason). A re-entry of a page this session already
     * loaded publishes its rails before this call returns - no skeleton, no
     * clear - and refreshes behind them.
     *
     * [refresh] is the retry path: a manual retry means the page is wrong, so it
     * ignores the cached entry and replaces it on arrival.
     */
    fun load(
        id: Int,
        isKeyword: Boolean,
        refresh: Boolean = false
    ) {
        // Canonical genre identity (Drilldowns B3): a genre opened from a
        // movie Detail (movie id) and from a series Detail (paired TV id) is
        // the same page, cache entry and session state.
        val canonicalId = if (isKeyword) id else canonicalGenreId(id)
        val scopeKey = BrowseRailCache.currentScopeKey()
        val cacheKey =
            BrowseRailCache.keyOf(
                if (isKeyword) "keyword" else "genre",
                canonicalId
            )
        // Back from Detail is the same route and must keep the paginated tail
        // and scroll position (Drilldowns A5). A partial page is NOT complete:
        // re-entry retries its failed legs (Drilldowns F6).
        if (currentId == canonicalId &&
            currentIsKeyword == isKeyword &&
            currentScopeKey == scopeKey &&
            _sections.value.isNotEmpty() &&
            !_partialFailure.value &&
            !BrowseRailCache.isPartial(cacheKey) &&
            !refresh
        ) return
        val samePage =
            currentId == canonicalId &&
                currentIsKeyword == isKeyword &&
                currentScopeKey == scopeKey
        if (!samePage) appendedItemsByTitle.clear()
        currentScopeKey = scopeKey
        currentId = canonicalId
        currentIsKeyword = isKeyword

        loadJob?.cancel()
        val generation = ++loadGeneration

        // Rails are published by their index in the screen's rail order (see
        // streamBrowseSections), so the growing page is held as slots rather
        // than appended to as it arrives.
        val slots = ConcurrentHashMap<Int, StudioSection>()

        val onSection: suspend (Int, StudioSection) -> Unit = { index, section ->
            if (generation == loadGeneration) {
                val mergedSection = withAppendedItems(section)
                slots[index] = mergedSection
                _sections.value = sectionsInRailOrder(slots)
                // Paging state belongs to the rail from its first publish,
                // not only after the whole page finishes: the sentinel can
                // ask for page 2 while the other rails are still streaming.
                publishPagingForPublishedSection(mergedSection)
                // The skeleton goes as soon as there is a rail to look at: the
                // rest of the page keeps filling in behind the viewer.
                _isLoading.value = false
                // Badges resolve as rails stream in, not only after the last.
                viewModelScope.launch { resolveAndPreloadWatched(listOf(mergedSection)) }
            }
        }

        // The cached rails go into the SAME slots the refresh streams into, so
        // each rail that arrives replaces its cached self in place - the page
        // never reshuffles, and a rail that is still loading keeps its rows.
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
                    // A refresh of the page already on screen keeps its rows
                    // and appended pages; arriving rails replace slots in place.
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
                }
            } else {
                // Rows come from the cache; badges never do. The screen's
                // watched resolution runs here exactly as it does on a first
                // visit, so a title marked watched elsewhere is badged right on
                // the re-entry (see the spec's F2 rule).
                launch {
                    resolveAndPreloadWatched(_sections.value)
                }
            }

            try {
                var failedRails = 0
                val onFailedRails: (Int) -> Unit = { count -> failedRails = count }
                val result = if (isKeyword) {
                    tmdbRepository.getByKeyword(id, onSection, onFailedRails)
                } else {
                    tmdbRepository.getByGenre(canonicalId, onSection, onFailedRails)
                }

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
                    // A failed REFRESH leaves the page the viewer is looking at
                    // exactly as it is - stale beats empty, the same rule the CW
                    // rail follows for a tracker that never answers. Only a
                    // failed first visit has no page to keep.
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
                Log.e("TAG_VM", "load failed", e)
            } finally {
                if (generation == loadGeneration) _isLoading.value = false
            }

            val loadedSections = _sections.value
            if (loadedSections.isNotEmpty()) {
                launch {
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
            existing == null -> RailPagingState(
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
    ): Map<String, RailPagingState> {
        val previous = _pagingStates.value
        return sections.associate { section ->
            val existing = previous[section.title]
            section.title to if (existing != null && existing.nextPage > section.nextPage) {
                existing
            } else {
                RailPagingState(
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
        // Captured at CALL time, like the paging state below: the coroutine
        // otherwise reads whichever screen is current when it runs.
        val isKeyword = currentIsKeyword
        // ...and the generation, because a page in flight when the viewer opens
        // another genre/keyword must not merge into it. Every one of these
        // screens builds its rails from the same STANDARD_BROWSE_TITLES, so
        // merging "by title" cannot tell the two screens' "Trending" rails
        // apart: the old page landed in the new screen's rail and overwrote its
        // nextPage/hasMore.
        val generation = loadGeneration
        val existingSection = _sections.value.firstOrNull { it.title == title }
        val existingState = _pagingStates.value[title] ?: existingSection?.let {
            RailPagingState(nextPage = it.nextPage, hasMore = it.hasMore)
        }
        if (existingState == null || existingState.isLoadingMore || !existingState.hasMore) return
        val pageNumber = existingState.nextPage

        _pagingStates.value = _pagingStates.value + (
            title to existingState.copy(isLoadingMore = true, loadFailed = false)
        )

        viewModelScope.launch {
            try {
                val page: TagRailPage =
                    if (isKeyword) {
                        tmdbRepository.getKeywordRailPage(screenId, title, pageNumber)
                    } else {
                        tmdbRepository.getGenreRailPage(screenId, title, pageNumber)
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
                        // Deepening already merged this page while the request
                        // was in flight; keep the further cursor, clear flight.
                        this[title] = current.copy(isLoadingMore = false, loadFailed = false)
                    } else {
                        this[title] = RailPagingState(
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
                Log.e("TAG_VM", "loadMoreSection failed for $title", e)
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
        onlyItems: List<StudioItem>? = null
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
            // return below used to leave bare. (HomeViewModel's
            // refreshWatchedStatus preloads its whole rail list the same way.)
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
            _resolvedIds.value = _resolvedIds.value + newResolvedIds

            val preloadItems = resolved
                .mapNotNull { (_, mediaType, imdbId) -> imdbId?.let { it to mediaType } }
                .distinct()

            watchedStatusRepository.preload(preloadItems)

            Log.d(
                "TAG_WATCHED",
                "resolveAndPreloadWatched done, items=${uniqueItems.size}, resolved=${resolved.size}"
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Cancellation is not a failure: rethrow so the scope that was
            // canceled stops here instead of logging it and clearing state as
            // if the work had simply failed.
            throw e
        } catch (e: Exception) {
            Log.e("TAG_WATCHED", "resolveAndPreloadWatched failed", e)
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
                    Log.e("TAG_WATCHED", "markAsWatched failed tmdb=$tmdbId", e)
                }
                return@launch
            }

            if (_resolvedIds.value[lookup] == null) {
                _resolvedIds.value = _resolvedIds.value + (lookup to imdbId)
            }

            runCatchingCancellable {
                watchedStatusRepository.markWatchedLocal(imdbId, normalizedType)
            }.onFailure { e ->
                Log.e("TAG_WATCHED", "markAsWatched failed tmdb=$tmdbId", e)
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
                    Log.e("TAG_WATCHED", "markUnwatched failed tmdb=$tmdbId", e)
                }
                return@launch
            }

            if (_resolvedIds.value[lookup] == null) {
                _resolvedIds.value = _resolvedIds.value + (lookup to imdbId)
            }

            runCatchingCancellable {
                watchedStatusRepository.markUnwatchedLocal(imdbId, normalizedType)
            }.onFailure { e ->
                Log.e("TAG_WATCHED", "markUnwatched failed tmdb=$tmdbId", e)
            }
        }
    }

    suspend fun resolveImdbId(tmdbId: Int, type: String): String? =
        tmdbRepository.resolveImdbId(tmdbId, normalizeMediaType(type) ?: type)
}

enum class TagMediaFilter { ALL, MOVIES, SERIES }

enum class TagYearFilter { ALL, Y2020S, Y2010S, BEFORE_2010 }

internal fun applyTagCrossFilters(
    sections: List<StudioSection>,
    media: TagMediaFilter,
    minRating: Int?,
    year: TagYearFilter
): List<StudioSection> {
    if (media == TagMediaFilter.ALL && minRating == null && year == TagYearFilter.ALL) return sections
    return sections.mapNotNull { section ->
        val kept = section.items.filter { item ->
            val isSeries = item.mediaType.trim().lowercase() in setOf("tv", "series")
            val mediaOk = when (media) {
                TagMediaFilter.ALL -> true
                TagMediaFilter.MOVIES -> !isSeries
                TagMediaFilter.SERIES -> isSeries
            }
            if (!mediaOk) return@filter false
            if (minRating != null && (item.item.voteAverage ?: 0.0) < minRating) return@filter false
            if (year != TagYearFilter.ALL) {
                val yearValue = (item.item.releaseDate ?: item.item.firstAirDate)
                    ?.take(4)?.toIntOrNull() ?: return@filter false
                val yearOk = when (year) {
                    TagYearFilter.ALL -> true
                    TagYearFilter.Y2020S -> yearValue >= 2020
                    TagYearFilter.Y2010S -> yearValue in 2010..2019
                    TagYearFilter.BEFORE_2010 -> yearValue < 2010
                }
                if (!yearOk) return@filter false
            }
            true
        }
        section.takeIf { kept.isNotEmpty() }?.copy(items = kept)
    }
}
