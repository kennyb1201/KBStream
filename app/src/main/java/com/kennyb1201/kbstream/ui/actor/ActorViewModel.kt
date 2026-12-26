package com.kennyb1201.kbstream.ui.actor

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.data.crew.ACTOR_CREW_JOB_ORDER
import com.kennyb1201.kbstream.data.crew.canonicalFilmographyCrewJob
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.tmdb.TmdbHeroArtworkRepository
import com.kennyb1201.kbstream.data.tmdb.TmdbLanguage
import com.kennyb1201.kbstream.data.tmdb.browseLanguageAllowsOriginal
import com.kennyb1201.kbstream.data.tmdb.canonicalPersonCreditMediaType
import com.kennyb1201.kbstream.data.tmdb.isTalkOrSelfCredit
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonCredit
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Actor Batch G: the longest a credit tap waits on the IMDb-id resolution
 * leg before navigating by the TMDB id Detail can resolve itself. Pending
 * state paints while this runs, and the cap keeps a dead network from leaving
 * a tapped card looking inert.
 */
internal const val ACTOR_NAVIGATE_RESOLVE_CAP_MS = 4_000L

/** Actor Batch G4: how many credits one badge-resolution pass may resolve. */
internal const val ACTOR_RESOLVE_BATCH_CAP = 60

/**
 * What a retained ActorViewModel load belongs to: the person, the active
 * profile, its metadata language, and its kids ceiling. A screen compares this
 * with the live identity and reloads on any mismatch, so profile/language
 * switches never repaint the outgoing identity's bio, credits or badges.
 */
internal data class ActorLoadIdentity(
    val actorId: Int,
    val profileId: String,
    val languageTag: String?,
    val kidsCeiling: Int?
)

@HiltViewModel
class ActorViewModel @Inject constructor(
    application: Application,
    // The graph hands out the instance the legacy accessor owns (see
    // LegacySingletonsModule), so this class and every screen that has not moved
    // yet still share one repository and one cache.
    private val tmdbRepository: TmdbRepository,
    // Actor Batch H3: the corrected, language-ranked hero backdrop resolver.
    private val heroArtworkRepository: TmdbHeroArtworkRepository
) : AndroidViewModel(application) {
    private val watchedStatusRepository = WatchedStatusRepository(application)

    // Caps parallel TMDB imdb-id lookups so a prolific actor's credit list
    // can't flood the shared OkHttp pool and starve whichever screen the
    // user navigated to mid-load (same rationale as Tag/Studio/Collection).
    private val imdbResolveSemaphore = Semaphore(permits = 8)

    private val _person = MutableStateFlow<TmdbPersonDetail?>(null)
    val person: StateFlow<TmdbPersonDetail?> = _person.asStateFlow()

    private val _resolvedCreditIds = MutableStateFlow<Map<String, String>>(emptyMap())
    val resolvedCreditIds: StateFlow<Map<String, String>> = _resolvedCreditIds.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _loadIdentity = MutableStateFlow<ActorLoadIdentity?>(null)
    val loadIdentity: StateFlow<ActorLoadIdentity?> = _loadIdentity.asStateFlow()

    private var loadJob: Job? = null
    private var resolveJob: Job? = null
    private var loadInFlight = false
    private var loadGenerationIdentity: ActorLoadIdentity? = null
    private var castSortedSource: TmdbPersonDetail? = null
    private var castSortedCache: List<TmdbPersonCredit> = emptyList()
    private var crewSortedSource: TmdbPersonDetail? = null
    private var crewSortedCache: List<TmdbPersonCredit> = emptyList()

    private val _topWorkBackdropUrl = MutableStateFlow<String?>(null)
    val topWorkBackdropUrl: StateFlow<String?> = _topWorkBackdropUrl.asStateFlow()

    private val _topWorkCredit = MutableStateFlow<TmdbPersonCredit?>(null)
    val topWorkCredit: StateFlow<TmdbPersonCredit?> = _topWorkCredit.asStateFlow()

    /** True when a kids certification timed out and excluding credits may retry. */
    private val _certificationTimedOut = MutableStateFlow(false)
    val certificationTimedOut: StateFlow<Boolean> = _certificationTimedOut.asStateFlow()

    /** Backdrop for the header's currently visible (filtered) top work. */
    private val _headerBackdropUrl = MutableStateFlow<String?>(null)
    val headerBackdropUrl: StateFlow<String?> = _headerBackdropUrl.asStateFlow()
    private val _headerBackdropCreditKey = MutableStateFlow<String?>(null)
    val headerBackdropCreditKey: StateFlow<String?> = _headerBackdropCreditKey.asStateFlow()
    private var headerBackdropKey: String? = null

    val watchedKeys: StateFlow<Set<String>> = combine(
        _person,
        _resolvedCreditIds,
        watchedStatusRepository.observeWatchUpdates()
    ) { personDetail: TmdbPersonDetail?, resolvedMap: Map<String, String>, _ ->
        // The `resolvedMap.isEmpty()` guard is GONE on purpose: a credit whose
        // TMDB->IMDB resolution never ran (the batch is capped at 60), answered
        // nothing, or failed still badges off its own raw `tmdb:<n>` id, which
        // needs no network. An empty map used to mean a credit list with no
        // badges at all, which is the field report this rule exists for - the
        // actor screen's "some shows badged, some bare, while the episodes are
        // correctly marked watched".
        if (personDetail == null) {
            emptySet()
        } else {
            // No ownership filter (spec 2026-12-01). The watched cache is
            // profile-scoped and every tracker leg behind it resolves per
            // ACTIVE profile, so a credit here can only carry the account
            // signed in on this profile; withholding a sibling-owned credit's
            // badge withheld this profile's OWN state (the Detail episode-card
            // bug, one screen over).
            drawnCredits(personDetail)
                .flatMap { credit ->
                    val mediaType = normalizeMediaType(credit.mediaType) ?: return@flatMap emptyList()
                    // The IMDB flavor first, this credit's own `tmdb:<n>` second,
                    // both when both match - the rule lives in [WatchedStatusKeys].
                    WatchedStatusKeys.watchedKeysOf(
                        tmdbId = credit.id,
                        mediaType = mediaType,
                        resolvedImdbId = resolvedMap[creditLookupKey(credit.id, mediaType)],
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
        _person,
        _resolvedCreditIds,
        watchedStatusRepository.observeWatchUpdates()
    ) { personDetail: TmdbPersonDetail?, resolvedMap: Map<String, String>, _ ->
        // Same two candidates and the same dropped `resolvedMap.isEmpty()` guard
        // as watchedKeys above, against the partially-watched state.
        if (personDetail == null) {
            emptySet()
        } else {
            // Same rule as the checkmark set above: no ownership filter, and
            // the subtraction stays a SET on both sides.
            drawnCredits(personDetail)
                .flatMap { credit ->
                    val mediaType = normalizeMediaType(credit.mediaType) ?: return@flatMap emptyList()
                    WatchedStatusKeys.watchedKeysOf(
                        tmdbId = credit.id,
                        mediaType = mediaType,
                        resolvedImdbId = resolvedMap[creditLookupKey(credit.id, mediaType)],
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

    /**
     * The key a credit tile is compared under. Delegates to
     * [WatchedStatusKeys.key], so the keys the screen tests and the keys the
     * sets above are built from cannot describe the same title differently.
     */
    fun watchedKey(id: String, type: String): String = WatchedStatusKeys.key(id, type)

    fun creditLookupKey(tmdbId: Int, mediaType: String): String =
        "${mediaType.lowercase()}::$tmdbId"

    /**
     * Which load owns the state, and the person it is for.
     *
     * This ViewModel is activity-scoped, so opening actor A, backing out and
     * opening actor B genuinely runs two loads through ONE instance. Without a
     * guard the slower one won: A's late answer put A's credits, backdrop and
     * watched badges under B's page until the viewer left and re-entered.
     */
        private var loadGeneration = 0

    /** The live profile/language/kids identity for [personId]. */
    fun currentLoadIdentity(personId: Int): ActorLoadIdentity = ActorLoadIdentity(
        actorId = personId,
        profileId = ProfileStorage.activeProfileId(getApplication<Application>()).orEmpty(),
        languageTag = TmdbLanguage.metadataLanguage(),
        kidsCeiling = tmdbRepository.kidsMaxAge()
    )

    fun load(personId: Int) {
        val identity = currentLoadIdentity(personId)
        // Two rapid opens (or a recomposition-triggered load) coalesce onto the
        // one in-flight fetch for the same person + profile + language + kids.
        // The flag clears when the fetch finishes, not when its badge/backdrop
        // follow-ups do, so an error or timeout Retry is never swallowed.
        if (loadJob?.isActive == true && loadInFlight && _error.value == null &&
            loadGenerationIdentity == identity
        ) return
        val generation = ++loadGeneration
        loadGenerationIdentity = identity
        loadInFlight = true
        _loadIdentity.value = identity
        loadJob?.cancel()
        resolveJob?.cancel()
        resolveJob = null
        headerBackdropKey = null
        _headerBackdropCreditKey.value = null
        _headerBackdropUrl.value = null
        loadJob = viewModelScope.launch {
            _isLoading.value = true
            _topWorkBackdropUrl.value = null
            _topWorkCredit.value = null
            _certificationTimedOut.value = false
            _error.value = null
            _person.value = null
            _resolvedCreditIds.value = emptyMap()

            try {
                var sawProgress = false
                val onProgress: suspend (TmdbPersonDetail) -> Unit = { partial ->
                    if (ownsPage(generation) && identity == currentLoadIdentity(personId)) {
                        sawProgress = true
                        _person.value = partial
                        _topWorkCredit.value = topWorkCreditFor(partial)
                    }
                }
                val progressive = tmdbRepository.getPersonForActor(personId, onProgress)
                // A newer load or a different live profile/language/kids
                // identity owns the page now: publish nothing. Everything below
                // - the error line, the spinner and the two follow-up launches
                // - is that page's to set, not this answer's; the follow-ups
                // are handed this generation because nothing cancels them once
                // this coroutine has returned (see [loadTopWorkBackdrop]).
                if (!ownsPage(generation) || identity != currentLoadIdentity(personId)) {
                    return@launch
                }
                val result = progressive.person
                if (!sawProgress || _person.value !== result) {
                    _person.value = result
                    _topWorkCredit.value = result?.let { topWorkCreditFor(it) }
                }
                _certificationTimedOut.value = progressive.certificationTimedOut
                // Filtered-empty is the empty state, not a load error (Batch C4).
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!ownsPage(generation) || identity != currentLoadIdentity(personId)) {
                    return@launch
                }
                _error.value = ActorText.loadFailed()
                Log.e("ACTOR_LOAD", "load failed for personId=$personId", e)
            } finally {
                if (ownsPage(generation) && identity == currentLoadIdentity(personId)) {
                    loadInFlight = false
                    _isLoading.value = false
                }
            }

            if (ownsPage(generation) && identity == currentLoadIdentity(personId)) {
                _person.value?.let { loadedPerson ->
                    resolveJob = launch {
                        resolveAndPreloadWatched(loadedPerson, generation)
                    }
                    launch {
                        loadTopWorkBackdrop(loadedPerson, generation)
                    }
                }
            }
        }
    }

    /**
     * Loads the backdrop for the header's visible top work after hidden/kids/
     * only-show filtering. A null credit clears the header art immediately.
     */
    fun requestHeaderBackdrop(credit: TmdbPersonCredit?) {
        val key = credit?.let {
            actorTitleEntryKey(it.mediaType.orEmpty(), it.id)
        }.orEmpty()
        if (key == headerBackdropKey) return
        headerBackdropKey = key
        _headerBackdropUrl.value = null
        if (credit == null || key.isBlank()) {
            _headerBackdropCreditKey.value = null
            return
        }
        _headerBackdropCreditKey.value = key
        if (normalizeMediaType(credit.mediaType) == null) return
        // Actor Batch H3: ranked textless/language hero art through the same
        // resolver Detail/Home use; the payload path is only a fallback when
        // no ranked artwork can be resolved.
        val actorId = loadGenerationIdentity?.actorId ?: return
        val generation = loadGeneration
        viewModelScope.launch {
            val url = rankedBackdropUrl(credit)
            if (headerBackdropKey == key && ownsIdentity(generation, actorId)) {
                _headerBackdropUrl.value = url
            }
        }
    }

    /** Actor Batch H3: ranked hero backdrop, never a foreign burned-text pick. */
    private suspend fun rankedBackdropUrl(credit: TmdbPersonCredit): String? {
        val normalizedType = normalizeMediaType(credit.mediaType) ?: return null
        val ranked = runCatchingCancellable {
            heroArtworkRepository.resolve(
                id = "tmdb:${credit.id}",
                type = normalizedType,
                tmdbId = credit.id
            )
        }.getOrNull()
            ?.backdropUrl
            ?.takeIf { it.isNotBlank() }
        if (ranked != null) return ranked
        return credit.backdropPath
            ?.takeIf { it.isNotBlank() }
            ?.let { TmdbRepository.BACKDROP_BASE + it }
    }

    /**
     * Actor Batch G4: a page exit or profile switch cancels the stale badge
     * resolution batch so its remaining requests stop instead of running on
     * under the next page.
     */
    fun cancelResolutionBatch(actorId: Int) {
        if (loadGenerationIdentity?.actorId != actorId) return
        val job = resolveJob ?: return
        if (job.isActive) {
            Log.d("ACTOR_WATCHED", "cancelling resolve batch for personId=$actorId")
            job.cancel()
        }
        resolveJob = null
    }

    /** Whether [generation] still owns the page - see [loadGeneration]. */
    private fun ownsPage(generation: Int): Boolean = generation == loadGeneration

    /** Whether a retained load still matches the active profile/language/kids. */
    private fun ownsIdentity(generation: Int, personId: Int): Boolean =
        ownsPage(generation) &&
            loadGenerationIdentity == currentLoadIdentity(personId)

    /**
     * The page hero's backdrop for [person]'s top credit.
     *
     * [generation] is checked before every publish, because this runs as a CHILD
     * of the load coroutine: a newer load does not cancel it (nothing cancels a
     * finished coroutine's children once it has returned), so actor A's backdrop
     * could land - or be cleared to null - under actor B's header after B had
     * already set its own (sweep 7 M6). The stale PERSON was already guarded; the
     * stale backdrop was not.
     */
    private suspend fun loadTopWorkBackdrop(person: TmdbPersonDetail, generation: Int) {
        val personId = loadGenerationIdentity?.actorId ?: -1
        val topCredit = topWorkCreditFor(person)
        if (!ownsIdentity(generation, personId)) return
        _topWorkCredit.value = topCredit

        if (topCredit == null) {
            if (ownsIdentity(generation, personId)) _topWorkBackdropUrl.value = null
            return
        }

        if (normalizeMediaType(topCredit.mediaType) == null) {
            if (ownsIdentity(generation, personId)) _topWorkBackdropUrl.value = null
            return
        }

        // Actor Batch H3: same ranked textless/language selection as Detail,
        // from the filtered top-work input; the payload path is a last resort.
        val rankedUrl = rankedBackdropUrl(topCredit)
        if (!ownsIdentity(generation, personId)) return
        _topWorkBackdropUrl.value = rankedUrl
    }

    @Synchronized
    fun sortedCredits(person: TmdbPersonDetail?): List<TmdbPersonCredit> {
        if (person == null) return emptyList()
        if (person === castSortedSource) return castSortedCache
        return sortedCastFilmography(person.combinedCredits?.cast.orEmpty()).also { credits ->
            castSortedSource = person
            castSortedCache = credits
        }
    }

    /**
     * The person's DIRECTING and WRITING credits, sorted by the same rule as
     * the cast filmography and wearing the same badges.
     *
     * Detail's people rail leads with the writer and the director, and it
     * routes both to this same page. Before this section existed that tap
     * landed on a CAST-ONLY page - a cameo, a bit part, or nothing at all for a
     * director with no acting credits - so the page hid the very work the
     * viewer tapped to see.
     */
    @Synchronized
    fun sortedCrewCredits(person: TmdbPersonDetail?): List<TmdbPersonCredit> {
        if (person == null) return emptyList()
        if (person === crewSortedSource) return crewSortedCache
        return sortedCrewFilmography(person.combinedCredits?.crew.orEmpty()).also { credits ->
            crewSortedSource = person
            crewSortedCache = credits
        }
    }

    /**
     * Every credit this page draws, cast and crew, in one list: the badge sets
     * and the watched preload iterate this, so the crew rail badges exactly like
     * the cast rails do.
     */
    /**
     * The cast+crew rail order, sorted once per person payload.
     *
     * Both watched-key combines ask for this list - two full sorts of a
     * prolific actor's filmography per emission before this memo. The payload
     * is immutable and replaced whole when it changes, so identity is the
     * right key.
     */
    @Synchronized
    private fun drawnCredits(person: TmdbPersonDetail?): List<TmdbPersonCredit> {
        if (person == null) return emptyList()
        if (person === drawnCreditsSource) return drawnCreditsCache
        return (sortedCredits(person) + sortedCrewCredits(person)).also { credits ->
            drawnCreditsSource = person
            drawnCreditsCache = credits
        }
    }

    private var drawnCreditsSource: TmdbPersonDetail? = null
    private var drawnCreditsCache: List<TmdbPersonCredit> = emptyList()

    /**
     * The item id a card records in a return target, and the id its rail keys
     * it with: the title id alone for a cast card (one per title now), the
     * title id plus the JOB for a crew card (one per job). Backing out of
     * Detail lands on the card that was pressed rather than always the first
     * (see [BrowseReturnFocus]).
     */
    fun creditItemId(credit: TmdbPersonCredit): String = actorCreditItemId(credit)

    /**
     * Resolves the IMDb ids behind this page's credit badges and preloads them.
     *
     * [generation] guards every publish for the same reason as
     * [loadTopWorkBackdrop]: this is a child of the load coroutine, so a stale
     * page's map could otherwise replace - or, in the catch below, WIPE - the
     * newer page's badges (sweep 7 M6).
     */
    private suspend fun resolveAndPreloadWatched(person: TmdbPersonDetail, generation: Int) {
        val personId = loadGenerationIdentity?.actorId ?: -1
        var batchSize = 0
        try {
            // The badge preload first, and UNCAPPED: every credit's own
            // `tmdb:<n>` flavor, over the whole list rather than the bounded
            // resolution batch below. It costs local DB plus the already-cached
            // Simkl snapshot - no network - and it is what lets a credit past
            // the cap, or one whose resolution comes back null, badge at all.
            // (Same rule, and same order, as Tag/Studio/Decade/Collection.)
            val tmdbPairs = drawnCredits(person)
                .mapNotNull { credit ->
                    val mediaType = normalizeMediaType(credit.mediaType) ?: return@mapNotNull null
                    if (credit.id <= 0) null else WatchedStatusKeys.tmdbKeyId(credit.id) to mediaType
                }
                .distinct()
            watchedStatusRepository.preload(tmdbPairs)

            val hiddenKeys = HiddenTitles.keys(getApplication<Application>())
            val batchResult = buildActorResolveBatch(
                cast = sortedCredits(person),
                crew = sortedCrewCredits(person),
                hiddenTitleKeys = hiddenKeys
            )
            val batch = batchResult.credits
            batchSize = batch.size
            Log.d(
                "ACTOR_WATCHED",
                "resolve batch start personId=$personId credits=$batchSize " +
                    "hiddenSkipped=${batchResult.skippedHidden} " +
                    "duplicateSkipped=${batchResult.skippedDuplicate}"
            )

            if (batch.isEmpty()) {
                if (ownsIdentity(generation, personId)) _resolvedCreditIds.value = emptyMap()
                Log.d("ACTOR_WATCHED", "no actor credits eligible for watched preload")
                return
            }

            val resolvedPairs = supervisorScope {
                batch.map { item ->
                    async {
                        val imdbId = runCatchingCancellable {
                            imdbResolveSemaphore.withPermit {
                                tmdbRepository.resolveImdbId(item.credit.id, item.mediaType)
                            }
                        }.getOrNull()
                        Triple(item.credit, item.mediaType, imdbId)
                    }
                }.map { it.await() }
            }

            val resolvedMap = linkedMapOf<String, String>()
            val preloadItems = linkedSetOf<Pair<String, String>>()

            resolvedPairs.forEach { (credit, mediaType, imdbId) ->
                if (!imdbId.isNullOrBlank()) {
                    resolvedMap[creditLookupKey(credit.id, mediaType)] = imdbId
                    preloadItems += imdbId to mediaType
                }
            }

            if (!ownsIdentity(generation, personId)) return
            _resolvedCreditIds.value = resolvedMap

            if (preloadItems.isEmpty()) {
                Log.d("ACTOR_WATCHED", "no resolvable imdb ids for actor credits")
                return
            }

            watchedStatusRepository.preload(preloadItems.toList())

            Log.d(
                "ACTOR_WATCHED",
                "resolveAndPreloadWatched done, credits=${batch.size}, resolved=${preloadItems.size}"
            )
        } catch (e: CancellationException) {
            // Cancellation is not a failure: rethrow so the scope that was
            // canceled stops here; the count is the exit diagnostics evidence.
            Log.d(
                "ACTOR_WATCHED",
                "resolve batch cancelled personId=$personId credits=$batchSize"
            )
            throw e
        } catch (e: Exception) {
            // Cleared only for the page that owns the state: a stale failure must
            // not wipe the newer page's badges.
            if (ownsPage(generation)) _resolvedCreditIds.value = emptyMap()
            Log.e("ACTOR_WATCHED", "resolveAndPreloadWatched failed", e)
        }
    }

    fun resolveAndNavigate(
        tmdbId: Int,
        mediaType: String,
        onNavigateDetail: (String, String) -> Unit,
        resolveCapMs: Long = ACTOR_NAVIGATE_RESOLVE_CAP_MS,
        onFailure: (() -> Unit)? = null
    ) {
        viewModelScope.launch {
            try {
                val normalizedType = normalizeMediaType(mediaType)
                if (normalizedType == null) {
                    onFailure?.invoke()
                    return@launch
                }
                val imdbId = _resolvedCreditIds.value[creditLookupKey(tmdbId, normalizedType)]
                    ?: withTimeoutOrNull(resolveCapMs) {
                        runCatchingCancellable {
                            tmdbRepository.resolveImdbId(tmdbId, normalizedType)
                        }.getOrNull()
                    }

                // The Detail route resolves a TMDB id itself (see
                // TmdbRepository.fetchEnrichedMeta), so a credit TMDB has no IMDb id
                // for - or one whose resolution failed offline - still opens its
                // page instead of dying silently on the press.
                val routeId = imdbId?.takeIf { it.isNotBlank() }
                    ?: WatchedStatusKeys.tmdbKeyId(tmdbId)
                onNavigateDetail(normalizedType, routeId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ACTOR_NAVIGATE", "resolveAndNavigate failed tmdb=$tmdbId", e)
                onFailure?.invoke()
            }
        }
    }

    private fun normalizeMediaType(mediaType: String?): String? =
        when (mediaType?.lowercase()) {
            "movie" -> "movie"
            "tv", "series" -> "series"
            else -> null
        }

    /**
     * Long-press "Mark as Watched" on an actor credit poster: resolves the
     * TMDB id to an IMDB id, records the persistent local watched override
     * (mirrored to SIMKL when connected) and caches the resolution so the
     * rail badge updates reactively.
     */
    fun markAsWatched(
        tmdbId: Int,
        mediaType: String
    ) {
        viewModelScope.launch {
            val normalizedType = normalizeMediaType(mediaType) ?: return@launch
            val lookup = creditLookupKey(tmdbId, normalizedType)
            val imdbId = _resolvedCreditIds.value[lookup]
                ?: runCatchingCancellable {
                    tmdbRepository.resolveImdbId(tmdbId, normalizedType)
                }.getOrNull()

            if (imdbId.isNullOrBlank()) {
                // No IMDb id to key the mark under: write it under this credit's
                // own `tmdb:<n>` flavor, which the rail badge already consults
                // (see [WatchedStatusKeys]). Returning here instead was a silent
                // no-op on the menu row the viewer had just pressed.
                runCatchingCancellable {
                    watchedStatusRepository.markWatchedLocal(
                        WatchedStatusKeys.tmdbKeyId(tmdbId),
                        normalizedType
                    )
                }.onFailure { e ->
                    Log.e("ACTOR_WATCHED", "markAsWatched failed tmdb=$tmdbId", e)
                }
                return@launch
            }

            if (_resolvedCreditIds.value[lookup] == null) {
                _resolvedCreditIds.value = _resolvedCreditIds.value + (lookup to imdbId)
            }

            runCatchingCancellable {
                watchedStatusRepository.markWatchedLocal(imdbId, normalizedType)
            }.onFailure { e ->
                Log.e("ACTOR_WATCHED", "markAsWatched failed tmdb=$tmdbId", e)
            }
        }
    }

    /**
     * Long-press "Mark as Unwatched" on an actor credit poster: resolves the
     * TMDB id to an IMDB id, removes the persistent local watched override
     * (mirrored as a Simkl history delete when connected) and caches the
     * resolution so the rail badge updates reactively.
     */
    fun markUnwatched(
        tmdbId: Int,
        mediaType: String
    ) {
        viewModelScope.launch {
            val normalizedType = normalizeMediaType(mediaType) ?: return@launch
            val lookup = creditLookupKey(tmdbId, normalizedType)
            val imdbId = _resolvedCreditIds.value[lookup]
                ?: runCatchingCancellable {
                    tmdbRepository.resolveImdbId(tmdbId, normalizedType)
                }.getOrNull()

            if (imdbId.isNullOrBlank()) {
                // Same fallback as markAsWatched: clear under the credit's own
                // `tmdb:<n>` flavor rather than leaving the press a no-op.
                runCatchingCancellable {
                    watchedStatusRepository.markUnwatchedLocal(
                        WatchedStatusKeys.tmdbKeyId(tmdbId),
                        normalizedType
                    )
                }.onFailure { e ->
                    Log.e("ACTOR_WATCHED", "markUnwatched failed tmdb=$tmdbId", e)
                }
                return@launch
            }

            if (_resolvedCreditIds.value[lookup] == null) {
                _resolvedCreditIds.value = _resolvedCreditIds.value + (lookup to imdbId)
            }

            runCatchingCancellable {
                watchedStatusRepository.markUnwatchedLocal(imdbId, normalizedType)
            }.onFailure { e ->
                Log.e("ACTOR_WATCHED", "markUnwatched failed tmdb=$tmdbId", e)
            }
        }
    }

    suspend fun resolveImdbId(tmdbId: Int, type: String): String? =
        tmdbRepository.resolveImdbId(tmdbId, type)
}

/*
 * The filmography RULES, pure and top-level so they are unit-tested directly
 * ([ActorFilmographyRulesTest]) rather than through a ViewModel that wants an
 * Application: the cast sort and its one-card-per-title collapse, the crew
 * selection, the item id (title for cast, title + job for crew), and the
 * talk/variety demotion the sort applies.
 */

/** The title a credit is drawn and sorted under, cast or crew. */
internal fun TmdbPersonCredit.filmographyTitle(): String =
    title?.ifBlank { null } ?: name?.ifBlank { null } ?: ""

/** The credit's release / first-air date, by media type. */
internal fun TmdbPersonCredit.filmographyDate(): String =
    when (mediaType?.lowercase()) {
        "movie" -> releaseDate ?: ""
        "tv" -> firstAirDate ?: ""
        else -> ""
    }

/**
 * Whether a credit is a demoted talk/news/self appearance (Actor Batch H1 /
 * Decision 4). The rule is the one shared BYW definition
 * ([isTalkOrSelfCredit]): the unscripted TV genre gate plus the Self /
 * Himself / Herself character check - never a second keyword list here.
 */
internal fun TmdbPersonCredit.isTalkOrVarietyCredit(): Boolean =
    isTalkOrSelfCredit(genreIds, character)

/** The credit's popularity rank within a filmography; talk/variety demoted. */
internal fun TmdbPersonCredit.filmographyRankScore(): Int {
    var score = 0

    if (mediaType.equals("movie", true)) score += 500
    if (mediaType.equals("tv", true)) score += 250
    if (isTalkOrVarietyCredit()) score -= 500 else score += 220
    if (!posterPath.isNullOrBlank()) score += 100

    val votes = voteCount ?: 0
    if (votes >= 25) score += 40
    if (votes >= 100) score += 80
    if (votes >= 500) score += 120

    score += ((popularity ?: 0.0) * 8).toInt().coerceAtMost(320)
    score += ((voteAverage ?: 0.0) * 18).toInt().coerceAtMost(180)

    val year = filmographyDate().take(4).toIntOrNull() ?: 0
    if (year >= 1900) score += (year - 1900).coerceAtMost(140)

    return score
}

/** Credits this page can draw: a real TMDB id and a movie/series type. */
internal fun List<TmdbPersonCredit>.eligibleCredits(): List<TmdbPersonCredit> =
    mapNotNull { credit ->
        if (credit.id <= 0) return@mapNotNull null
        val canonical = canonicalPersonCreditMediaType(credit.mediaType) ?: return@mapNotNull null
        if (credit.mediaType == canonical) credit else credit.copy(mediaType = canonical)
    }

/** Canonical Actor crew jobs this credit carries (payload raw job or merged copy). */
internal fun TmdbPersonCredit.canonicalActorCrewJobs(): List<String> {
    val carried = crewJobs.filter { it in ACTOR_CREW_JOB_ORDER }.distinct()
    if (carried.isNotEmpty()) {
        return ACTOR_CREW_JOB_ORDER.filter { it in carried }
    }
    return listOfNotNull(canonicalFilmographyCrewJob(job))
}

/** Directing/writing crew only, by the one shared canonical job table. */
internal fun TmdbPersonCredit.isDirectingOrWritingCrew(): Boolean =
    canonicalActorCrewJobs().isNotEmpty()

/**
 * The in-page filmography sort (Actor Batch F5). DEFAULT is the existing
 * popularity order, byte-identical to the page before sort existed. YEAR and
 * TITLE are applied AFTER the existing collapse/merge, so the chosen card per
 * title and its caption, markers and filters do not change under a sort.
 */
internal enum class ActorFilmographySort {
    DEFAULT,
    YEAR,
    TITLE
}

/**
 * Actor Batch G1: one sort per (payload, sort). The phone derives its whole
 * grid off the main thread through this memo, so recomposition and filter
 * changes reuse the sorted list instead of walking the filmography again.
 */
internal class ActorFilmographySortMemo {
    private var source: List<TmdbPersonCredit>? = null
    private var sort: ActorFilmographySort? = null
    private var cached: List<TmdbPersonCredit>? = null

    /** Sort passes actually run - the count a test pins against recomposition. */
    var sortPasses: Int = 0
        private set

    @Synchronized
    fun sorted(
        credits: List<TmdbPersonCredit>,
        sort: ActorFilmographySort
    ): List<TmdbPersonCredit> {
        val previous = cached
        if (previous != null && source === credits && this.sort == sort) return previous
        sortPasses += 1
        return actorSortedFilmography(credits, sort).also { result ->
            source = credits
            this.sort = sort
            cached = result
        }
    }
}

/** Actor Batch G1: the phone grid's one off-main snapshot. */
internal data class ActorPhoneFilmography(
    val movies: List<TmdbPersonCredit>,
    val tvShows: List<TmdbPersonCredit>,
    val crew: List<TmdbPersonCredit>,
    val visibleTopWork: TmdbPersonCredit?
) {
    val isEmpty: Boolean get() = movies.isEmpty() && tvShows.isEmpty() && crew.isEmpty()
}

/** Actor Batch G4: one credit queued for the bounded IMDb resolution pass. */
internal data class ActorResolveCredit(
    val credit: TmdbPersonCredit,
    val mediaType: String
)

/** Actor Batch G4: the fair batch plus the slot-waste counts for diagnostics. */
internal data class ActorResolveBatchResult(
    val credits: List<ActorResolveCredit>,
    val skippedHidden: Int,
    val skippedDuplicate: Int
)

/**
 * Actor Batch G4: interleave cast and crew under one resolution budget so a
 * crew-heavy or prolific-cast page no longer starves one rail; hidden and
 * duplicate titles never consume a slot.
 */
internal fun buildActorResolveBatch(
    cast: List<TmdbPersonCredit>,
    crew: List<TmdbPersonCredit>,
    hiddenTitleKeys: Set<String> = emptySet(),
    cap: Int = ACTOR_RESOLVE_BATCH_CAP
): ActorResolveBatchResult {
    if (cap <= 0) return ActorResolveBatchResult(emptyList(), 0, 0)
    val out = ArrayList<ActorResolveCredit>(cap)
    val seen = HashSet<String>()
    var skippedHidden = 0
    var skippedDuplicate = 0

    fun accept(credit: TmdbPersonCredit): ActorResolveCredit? {
        val mediaType = when (credit.mediaType?.trim()?.lowercase()) {
            "movie" -> "movie"
            "tv", "series", "show" -> "series"
            else -> return null
        }
        if (credit.id <= 0) return null
        val year = (credit.releaseDate ?: credit.firstAirDate)
            ?.trim()
            ?.take(4)
            ?.toIntOrNull()
        if (HiddenTitles.hides(
                hiddenTitleKeys,
                mediaType,
                credit.title ?: credit.name,
                year,
                credit.id.toString()
            )
        ) {
            skippedHidden += 1
            return null
        }
        val key = "$mediaType:${credit.id}"
        if (!seen.add(key)) {
            skippedDuplicate += 1
            return null
        }
        return ActorResolveCredit(credit, mediaType)
    }

    var castIndex = 0
    var crewIndex = 0
    while (out.size < cap && (castIndex < cast.size || crewIndex < crew.size)) {
        if (castIndex < cast.size) {
            accept(cast[castIndex++])?.let(out::add)
        }
        if (out.size >= cap) break
        if (crewIndex < crew.size) {
            accept(crew[crewIndex++])?.let(out::add)
        }
    }
    return ActorResolveBatchResult(out, skippedHidden, skippedDuplicate)
}

/**
 * Actor Batch G5: one in-flight credit tap. A second tap is ignored until the
 * first resolves into navigation or fails, then the gate re-enables.
 */
internal class ActorCreditTapGate {
    private var pendingKey: String? = null

    @Synchronized
    fun begin(key: String): Boolean {
        if (pendingKey != null) return false
        pendingKey = key
        return true
    }

    @Synchronized
    fun finish() {
        pendingKey = null
    }

    @Synchronized
    fun pendingKey(): String? = pendingKey
}

/**
 * Session-scoped per profile: an in-memory choice for this process only, keyed
 * by the active profile so one profile's sort never flips another's page. It
 * is deliberately not persisted (a new session starts at DEFAULT).
 */
internal object ActorFilmographySortSession {
    private val byProfile = mutableMapOf<String, ActorFilmographySort>()

    @Synchronized
    fun sortFor(profileId: String?): ActorFilmographySort =
        byProfile[profileId ?: "guest"] ?: ActorFilmographySort.DEFAULT

    @Synchronized
    fun remember(profileId: String?, sort: ActorFilmographySort) {
        byProfile[profileId ?: "guest"] = sort
    }
}

/** Year first (newest first), then title; a missing year sorts last. */
internal fun actorFilmographyYearComparator(): Comparator<TmdbPersonCredit> =
    compareByDescending<TmdbPersonCredit> {
        it.filmographyDate().trim().take(4).toIntOrNull() ?: Int.MIN_VALUE
    }
        .thenBy { it.filmographyTitle().lowercase() }
        .thenByDescending { it.filmographyDate() }
        .thenBy { it.id }
        .thenBy { actorCreditItemId(it) }

/** Title first (case-insensitive), then newest year. */
internal fun actorFilmographyTitleComparator(): Comparator<TmdbPersonCredit> =
    compareBy<TmdbPersonCredit> { it.filmographyTitle().lowercase() }
        .thenByDescending {
            it.filmographyDate().trim().take(4).toIntOrNull() ?: Int.MIN_VALUE
        }
        .thenBy { it.filmographyDate() }
        .thenBy { it.id }
        .thenBy { actorCreditItemId(it) }

/**
 * Applies the session sort to an already-collapsed/merged filmography. DEFAULT
 * returns the same list untouched (Auto/English byte-identical to today).
 */
internal fun actorSortedFilmography(
    credits: List<TmdbPersonCredit>,
    sort: ActorFilmographySort
): List<TmdbPersonCredit> = when (sort) {
    ActorFilmographySort.DEFAULT -> credits
    ActorFilmographySort.YEAR -> credits.sortedWith(actorFilmographyYearComparator())
    ActorFilmographySort.TITLE -> credits.sortedWith(actorFilmographyTitleComparator())
}

/** The shared filmography sort: popularity order, talk/variety demoted. */
internal fun filmographyRanking(): Comparator<TmdbPersonCredit> =
    compareByDescending<TmdbPersonCredit> { it.filmographyRankScore() }
        .thenByDescending { it.voteCount ?: 0 }
        .thenByDescending { it.popularity ?: 0.0 }
        .thenByDescending { it.voteAverage ?: 0.0 }
        .thenByDescending { it.filmographyDate() }
        .thenBy { it.filmographyTitle() }
        // Actor Batch H2: the same title's several roles tie on every field
        // above; the main role (most episodes) wins before alphabetical order
        // is used as the deterministic final tiebreak.
        .thenByDescending { it.episodeCount ?: 0 }
        .thenBy { it.character.orEmpty() }

private data class ActorRankKey(
    val credit: TmdbPersonCredit,
    val score: Int,
    val votes: Int,
    val popularity: Double,
    val average: Double,
    val date: String,
    val title: String,
    val episodeCount: Int,
    val character: String
)

private val ACTOR_RANK_KEY_COMPARATOR: Comparator<ActorRankKey> =
    compareByDescending<ActorRankKey> { it.score }
        .thenByDescending { it.votes }
        .thenByDescending { it.popularity }
        .thenByDescending { it.average }
        .thenByDescending { it.date }
        .thenBy { it.title }
        .thenByDescending { it.episodeCount }
        .thenBy { it.character }

/** Computes the expensive rank score/title once per credit, not per comparison. */
private fun List<TmdbPersonCredit>.rankKeys(): List<ActorRankKey> =
    map { credit ->
        ActorRankKey(
            credit = credit,
            score = credit.filmographyRankScore(),
            votes = credit.voteCount ?: 0,
            popularity = credit.popularity ?: 0.0,
            average = credit.voteAverage ?: 0.0,
            date = credit.filmographyDate(),
            title = credit.filmographyTitle(),
            episodeCount = credit.episodeCount ?: 0,
            character = credit.character.orEmpty()
        )
    }

private fun List<TmdbPersonCredit>.rankedForFilmography(): List<TmdbPersonCredit> =
    rankKeys().sortedWith(ACTOR_RANK_KEY_COMPARATOR).map { it.credit }

private fun List<TmdbPersonCredit>.rankedFirstForTopWork(): TmdbPersonCredit? =
    if (isEmpty()) null else rankKeys().minWithOrNull(ACTOR_RANK_KEY_COMPARATOR)?.credit

/**
 * A cast filmography, ready to draw: eligible credits, ONE CARD PER TITLE,
 * ranked.
 *
 * TMDB's `combined_credits` carries one cast entry per (title, character), so a
 * performer who played four characters in one series arrived four times and
 * the page drew four identical cards. The dedupe key is the title
 * (`mediaType:id` - a film and a series sharing a number stay apart), and it
 * runs AFTER the sort so the card that survives is the best-ranked entry and
 * its character is the role the card shows.
 */
internal fun sortedCastFilmography(cast: List<TmdbPersonCredit>): List<TmdbPersonCredit> =
    cast.eligibleCredits()
        .rankedForFilmography()
        .distinctBy { "${it.mediaType}:${it.id}" }

/**
 * A crew filmography: eligible DIRECTING/WRITING credits, ONE CARD PER
 * (mediaType, id), ranked by the same rule as the cast list.
 *
 * Multiple jobs on one title merge into one card: the canonical jobs dedupe
 * (Screenplay + Writer is one Writer), the caption names the merged jobs in
 * Director-before-Writer order, and the raw job survives only for a single-job
 * card. Department-only strays are dropped by the canonical table before any
 * card can draw unlabelled.
 */
internal fun sortedCrewFilmography(crew: List<TmdbPersonCredit>): List<TmdbPersonCredit> {
    val ranked = crew.eligibleCredits()
        .filter { it.isDirectingOrWritingCrew() }
        .rankedForFilmography()
    val groups = LinkedHashMap<String, MutableList<TmdbPersonCredit>>()
    ranked.forEach { credit ->
        val type = when (credit.mediaType?.trim()?.lowercase()) {
            "movie" -> "movie"
            "tv", "series" -> "series"
            else -> credit.mediaType?.trim()?.lowercase().orEmpty()
        }
        groups.getOrPut("$type:${credit.id}") { mutableListOf() }.add(credit)
    }
    return groups.values.map { group ->
        val representative = group.first()
        val canonicalJobs = group.flatMap { it.canonicalActorCrewJobs() }
            .distinct()
            .let { jobs -> ACTOR_CREW_JOB_ORDER.filter { it in jobs } + jobs.filter { it !in ACTOR_CREW_JOB_ORDER } }
        val rawJobs = group.mapNotNull { it.job?.trim()?.takeIf(String::isNotBlank) }.distinct()
        val displayJob = when {
            canonicalJobs.size > 1 -> canonicalJobs.joinToString(" \u00b7 ")
            rawJobs.size == 1 -> rawJobs.first()
            else -> canonicalJobs.firstOrNull() ?: rawJobs.firstOrNull()
        }
        representative.copy(job = displayJob, crewJobs = canonicalJobs)
    }
}

/**
 * The header's top work: the best CAST credit, else the best CREW credit.
 *
 * ONE selection for the page's two consumers - the "Known for" line and the
 * header backdrop - because the bug was those two disagreeing by construction:
 * `load()` computed the slot from the cast list and `loadTopWorkBackdrop()`
 * computed it again, so fixing one was overwritten by the other. They now call
 * this, so they cannot drift again.
 *
 * Cast first, deliberately: a director with one cameo keeps the cameo, exactly
 * as before. Crew fills the slot where cast is EMPTY, or where the best cast
 * credit is only a demoted talk/self appearance and real directing work exists
 * (Actor Batch H1 / Decision 4). Both lists are ranked by the same rule, so
 * "best" means the same thing on either side.
 */
internal fun topWorkCreditFor(person: TmdbPersonDetail?): TmdbPersonCredit? =
    actorTopWorkWinner(
        sortedCastFilmography(person?.combinedCredits?.cast.orEmpty()).firstOrNull(),
        sortedCrewFilmography(person?.combinedCredits?.crew.orEmpty()).firstOrNull()
    )

/** Actor Batch H1: a talk/self cast appearance never beats real crew work. */
internal fun actorTopWorkWinner(
    castTop: TmdbPersonCredit?,
    crewTop: TmdbPersonCredit?
): TmdbPersonCredit? {
    if (castTop == null) return crewTop
    if (crewTop == null) return castTop
    if (castTop.isTalkOrVarietyCredit() && !crewTop.isTalkOrVarietyCredit()) return crewTop
    return castTop
}

/**
 * Known-for/backdrop selection from the SAME filtered rails Actor paints
 * (Actor Batch C2). Cast wins while any survives; crew fills an empty slot.
 */
internal fun actorVisibleTopWorkCredit(
    visibleCast: List<TmdbPersonCredit>,
    visibleCrew: List<TmdbPersonCredit>
): TmdbPersonCredit? =
    actorTopWorkWinner(
        visibleCast.rankedFirstForTopWork(),
        visibleCrew.rankedFirstForTopWork()
    )

/**
 * Only-show-language gate for Actor credits (Actor Batch C3). Delegate to the
 * shared browse rule: off (null) passes everything; an unknown/null original
 * language stays fail-open as today; a known foreign original is dropped.
 */
internal fun actorCreditAllowedByOnlyShowLanguage(
    credit: TmdbPersonCredit,
    onlyShowLanguage: String?
): Boolean = browseLanguageAllowsOriginal(
    credit.originalLanguage,
    onlyShowLanguage?.takeIf { it.isNotBlank() }
)

/**
 * The title a header's "Known for" line names, in both surfaces' words.
 *
 * A CREW credit also names its job - "Dune \u2014 Director" - because a director's
 * page must not claim they are known for a film in a way the viewer cannot tell
 * apart from acting in it (decision D-2, spec 2026-11-30). A cast credit carries
 * no job, so its line is byte-identical to before. Shared by the TV line and the
 * phone header so the two surfaces cannot word it differently.
 */
internal fun actorKnownForTitle(credit: TmdbPersonCredit): String {
    val title = credit.title ?: credit.name ?: ActorText.topWork()
    val job = credit.job?.takeIf { it.isNotBlank() } ?: return title
    return "$title \u2014 $job"
}

/** The TV header's whole line ([ActorHeader] on the phone adds the prefix itself). */
internal fun actorKnownForLine(credit: TmdbPersonCredit): String =
    ActorText.knownFor(actorKnownForTitle(credit))

/** The job label a crew card paints where a cast card paints its character. */
internal fun actorCreditCaption(credit: TmdbPersonCredit): String? =
    if (credit.crewJobs.isNotEmpty() ||
        (credit.character.isNullOrBlank() && canonicalFilmographyCrewJob(credit.job) != null)
    ) {
        credit.job?.trim()?.takeIf { it.isNotBlank() }
    } else {
        credit.character
    }

/**
 * The card's one TalkBack stop (Actor Batch D3): title, year and the character
 * or crew job together. A crew card also names the person, as it did before.
 */
internal fun actorCreditContentDescription(personName: String, credit: TmdbPersonCredit): String {
    val title = credit.title ?: credit.name ?: ""
    val year = (credit.releaseDate ?: credit.firstAirDate)
        ?.trim()
        ?.take(4)
        ?.takeIf { it.length == 4 }
    val role = actorCreditCaption(credit)?.trim()?.takeIf { it.isNotBlank() }
    val titleParts = listOfNotNull(
        title.takeIf { it.isNotBlank() },
        year,
        role
    ).joinToString(" \u00b7 ")
    val isCrew = credit.crewJobs.isNotEmpty() || canonicalFilmographyCrewJob(credit.job) != null
    val person = personName.trim()
    return if (!isCrew) {
        titleParts
    } else if (person.isBlank()) {
        titleParts.ifBlank { actorKnownForTitle(credit) }
    } else {
        if (titleParts.isBlank()) person else "$person \u2014 $titleParts"
    }
}

/** Canonical card/menu type for an Actor credit: "movie" or "series". */
internal fun actorCreditMediaType(credit: TmdbPersonCredit, fallback: String = "movie"): String =
    when (credit.mediaType?.trim()?.lowercase()) {
        "movie" -> "movie"
        "tv", "series", "show" -> "series"
        else -> when (fallback.trim().lowercase()) {
            "movie" -> "movie"
            "tv", "series", "show" -> "series"
            else -> "movie"
        }
    }

/** Header title for the crew long-press menu; names the job with the title. */
internal fun actorCreditMenuTitle(credit: TmdbPersonCredit): String =
    if (credit.crewJobs.isNotEmpty() || canonicalFilmographyCrewJob(credit.job) != null) {
        actorKnownForTitle(credit)
    } else {
        credit.title ?: credit.name ?: ""
    }

/**
 * The item id a card records in a return target: mediaType + id for a cast
 * card, plus the canonical job(s) for a crew card. One crew card per title
 * still keeps its job so a legacy record cannot collide, and movie 550 and
 * series 550 stay apart (Batch A4/B2).
 */
internal fun actorCreditItemId(credit: TmdbPersonCredit): String {
    val normalizedType = when (credit.mediaType?.trim()?.lowercase()) {
        "movie" -> "movie"
        "tv", "series" -> "series"
        else -> credit.mediaType?.trim()?.lowercase().orEmpty()
    }
    val crewJobs = credit.canonicalActorCrewJobs()
    if (crewJobs.isNotEmpty()) {
        val ordered = ACTOR_CREW_JOB_ORDER.filter { it in crewJobs } +
            crewJobs.filter { it !in ACTOR_CREW_JOB_ORDER }
        return "$normalizedType:${credit.id}:${ordered.distinct().joinToString("+")}"
    }
    val job = credit.job?.trim()?.takeIf { it.isNotBlank() }
    return if (job == null) {
        "$normalizedType:${credit.id}"
    } else {
        "$normalizedType:${credit.id}:$job"
    }
}

/**
 * The title identity a Detail crew tile or player panel carries as the
 * pressed-title hint for Actor B4; null when the title's TMDB id is unknown.
 */
internal fun actorTitleEntryKey(mediaType: String?, tmdbId: Int?): String? {
    if (tmdbId == null || tmdbId <= 0 || mediaType.isNullOrBlank()) return null
    val type = when (mediaType.trim().lowercase()) {
        "movie" -> "movie"
        "tv", "series" -> "series"
        else -> return null
    }
    return "$type:$tmdbId"
}

/** True when [entryKey] names this card's title (with or without its job suffix). */
internal fun actorCreditEntryKeyMatches(credit: TmdbPersonCredit, entryKey: String?): Boolean {
    val key = entryKey?.trim()?.takeIf { it.isNotBlank() } ?: return false
    val itemId = actorCreditItemId(credit)
    return itemId == key || itemId.startsWith("$key:")
}
