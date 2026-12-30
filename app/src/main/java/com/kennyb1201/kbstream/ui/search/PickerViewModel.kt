package com.kennyb1201.kbstream.ui.search

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.history.WatchHistoryRepository
import com.kennyb1201.kbstream.data.kb.KBFilters
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.PickerNotTonight
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbDiscoverItem
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import com.kennyb1201.kbstream.ui.home.watchedMarkerPreload
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The state behind Search's "Pick something" screen (spec 2026-12-08, picker).
 *
 * What this owns is the WIRING, not the rules: which reads feed the candidate
 * list, how a title is decomposed into the facts the rules filter on, and what a
 * tap does. Every decision (what a mood means, what a runtime cap excludes, what
 * the empty state says, which index a Respin lands on) lives in [PickerRules]
 * and is pinned by a plain-JVM test.
 *
 * Sources, and why each is cheap:
 *
 *  - LIBRARY and WATCHLIST are the rows the Library tab has already read. The
 *    screen hands them in ([setLibraryRows]) rather than this class making a
 *    second set of tracker calls, so a picker open costs exactly what opening
 *    the Library costs - nothing new.
 *  - CONTINUE is the watch-history database, already local.
 *  - EVERYWHERE is a /discover read through [TmdbRepository.discoverKB], the
 *    same catalog path Search and Home use: it carries the active profile's kids
 *    ceiling and the digital-release filter itself, is cached for ten minutes,
 *    and is skipped entirely unless the viewer turns the chip on.
 *
 * Metadata (runtime, genres, keywords) is only asked for when a chip that needs
 * it is on: with "Any / Any" the grid is the rows themselves. A request per
 * title is bounded ([DECORATE_LIMIT]) and goes through the repository's cached
 * enriched read, which is the same 12 h memory / 30 d disk detail cache the
 * Detail screen fills - so a library the viewer browses is usually already
 * answered.
 */
@HiltViewModel
class PickerViewModel @Inject constructor(
    application: Application,
    private val tmdb: TmdbRepository
) : AndroidViewModel(application) {

    private val context = application.applicationContext

    /**
     * The app's marker source, not a picker copy of it (spec 2026-12-09).
     * Constructed per ViewModel the way Home's is; the repository resolves the
     * ACTIVE profile's trackers and history itself, which is what keeps a kids
     * profile ticking from its own trackers.
     */
    private val watchedStatus = WatchedStatusRepository(application)

    private val _filters = MutableStateFlow(loadFilters())

    // Internal, with the rules' own types: the picker's vocabulary is not part
    // of the app's public surface, and the screen that uses it lives beside it.
    internal val filters: StateFlow<PickerFilters> = _filters.asStateFlow()

    /** Library + watchlist rows, handed in by the screen (see [setLibraryRows]). */
    private val _local = MutableStateFlow<List<PickerCandidate>>(emptyList())
    private val _localRaw = MutableStateFlow<List<PickerCandidate>>(emptyList())

    /** Continue Watching parents, watched by definition. */
    private val _continue = MutableStateFlow<List<PickerCandidate>>(emptyList())
    private val _continueRaw = MutableStateFlow<List<PickerCandidate>>(emptyList())

    /** The Everywhere batch, valid only for the filters its query carried. */
    private val _catalog = MutableStateFlow<List<PickerCandidate>>(emptyList())

    private val _hidden = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val _globalHidden = MutableStateFlow<Set<String>>(emptySet())
    private val _shuffleEmpty = MutableStateFlow(false)
    internal val shuffleEmpty: StateFlow<Boolean> = _shuffleEmpty.asStateFlow()

    private val _catalogLoading = MutableStateFlow(false)
    internal val catalogLoading: StateFlow<Boolean> = _catalogLoading.asStateFlow()

    private val _catalogFailed = MutableStateFlow(false)
    internal val catalogFailed: StateFlow<Boolean> = _catalogFailed.asStateFlow()

    /** How many catalog rows the current Everywhere read has published. */
    private val _catalogCount = MutableStateFlow(0)
    internal val catalogCount: StateFlow<Int> = _catalogCount.asStateFlow()

    /** The last shuffle press's pool counts, for the empty-pool diagnostics line. */
    private val _shuffleDiagnostics = MutableStateFlow<PickerPoolDiagnostics?>(null)
    internal val shuffleDiagnostics: StateFlow<PickerPoolDiagnostics?> =
        _shuffleDiagnostics.asStateFlow()

    /** Re-reads the pool on picker entry without dropping the saved choices. */
    internal fun refreshOnOpen() {
        _hidden.value = PickerNotTonight.live(context)
        HiddenTitles.ensureLoaded(context)
        _globalHidden.value = HiddenTitles.keys(context)
        _catalogFailed.value = false
        if (PickerSource.EVERYWHERE in _filters.value.sources) loadCatalog()
        decorateIfNeeded()
        markWatched()
    }

    internal fun retryCatalog() {
        _catalogFailed.value = false
        loadCatalog()
    }

    /** The running Everywhere read, so a chip change replaces it rather than races it. */
    private var catalogJob: kotlinx.coroutines.Job? = null

    /**
     * True while the loaded catalog is the one the English filter had to be
     * relaxed for (spec 2026-12-09: widen first, relax last).
     *
     * The grid never holds a foreign row unless this is true - and when it is
     * true those rows are all there IS, so the shuffle pool must accept them or
     * the shuffle would answer nothing on a catalog that is entirely foreign.
     */
    @Volatile
    private var languageRelaxed = false

    /** Bumped by every read, so a cancelled one can never publish or clear the flag. */
    private var catalogGeneration = 0

    /** The shuffle's current title, or null when it is not up. */
    private val _picked = MutableStateFlow<PickerCandidate?>(null)
    internal val picked: StateFlow<PickerCandidate?> = _picked.asStateFlow()

    /** The offer: matches, minus tonight's dismissals, in taste/rating order. */
    internal val offer: StateFlow<List<PickerCandidate>> = combine(
        _local,
        _continue,
        _catalog,
        combine(_filters, _hidden, _globalHidden) { filters, hidden, globallyHidden ->
            Triple(filters, hidden, globallyHidden)
        }
    ) { local, cont, catalog, (filters, hidden, globallyHidden) ->
        pickerOffer(
            candidates = local + cont + catalog,
            filters = filters,
            hiddenUntil = hidden,
            nowMs = System.currentTimeMillis(),
            globallyHidden = globallyHidden
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        _hidden.value = PickerNotTonight.live(context)
        HiddenTitles.ensureLoaded(context)
        _globalHidden.value = HiddenTitles.keys(context)
        viewModelScope.launch {
            HiddenTitles.version.collect {
                _globalHidden.value = HiddenTitles.keys(context)
            }
        }
        watchContinueWatching()
        // The default source is Everywhere (spec 2026-12-08), so the first open
        // reads the catalog without a chip being pressed. A profile that saved a
        // different choice lands on it here, where the load is a no-op.
        loadCatalog()
    }

    // ── rows handed in by the screen ───────────────────────────────────────

    /**
     * Feeds the Library tab's rows in.
     *
     * The rows arrive as [LibraryItem]s because that is what the Library screen
     * read; the keys are the same identity the dismissals use ([pickerKey]), so
     * a title that is both in the library and in the watchlist is one card, not
     * two.
     */
    internal fun setLibraryRows(
        library: List<LibraryItem>,
        watchlist: List<LibraryItem>,
        ratings: Map<String, Double> = emptyMap()
    ) {
        val byName = LinkedHashMap<String, PickerCandidate>()
        fun add(item: LibraryItem, inLibrary: Boolean, inWatchlist: Boolean) {
            val type = item.mediaType.ifBlank { "movie" }
            val key = pickerKey(type, item.imdbId, item.tmdbId, item.title)
            val rating = ratings[com.kennyb1201.kbstream.data.library.LocalLibraryStore.dedupeKey(item)]
            val existing = byName[key]
            val merged = if (existing == null) {
                PickerCandidate(
                    key = key,
                    id = item.navigationId ?: item.imdbId ?: key,
                    name = item.title,
                    type = type,
                    year = item.year,
                    posterUrl = item.posterUrl,
                    rating = rating,
                    inLibrary = inLibrary,
                    inWatchlist = inWatchlist
                )
            } else {
                existing.copy(
                    inLibrary = existing.inLibrary || inLibrary,
                    inWatchlist = existing.inWatchlist || inWatchlist,
                    posterUrl = existing.posterUrl ?: item.posterUrl,
                    year = existing.year ?: item.year,
                    rating = existing.rating ?: rating
                )
            }
            byName[key] = merged
        }
        library.forEach { add(it, inLibrary = true, inWatchlist = false) }
        watchlist.forEach { add(it, inLibrary = false, inWatchlist = true) }
        _localRaw.value = byName.values.toList()
        // Publish nothing until the profile's gates have answered. The old
        // publish-first path let above-ceiling titles paint for a frame and
        // made a thrown gate leave them in place forever.
        _local.value = emptyList()
        gateSources()
    }

    /** Bumped by every row change, so a pass that started on old rows runs again. */
    private var gateGeneration = 0

    /** One gate pass at a time: a second would ask the same cache twice. */
    private var gating = false

    /**
     * The app's two profile-wide gates, applied to every title the picker
     * offers from the device (spec 2026-12-09, picker filter gaps).
     *
     * Kenny asked whether Pick something goes through the kids ceiling and the
     * digital-release filter. It only half did: Library and Watchlist rows were
     * vetted for kids, Continue Watching rows were not, and no device row was
     * asked the release question at all - so a kids profile could be offered a
     * title from its own history, and a filter-on profile could be offered an
     * unreleased watchlist title. Everywhere was already correct, because
     * [TmdbRepository.discoverKB] carries both gates inside the query.
     *
     * Both rules are the app's own, not copies: [TmdbRepository.kidsFilterMetas]
     * owns the known-unknown rule and fails closed on a strict ceiling, and
     * [TmdbRepository.filterByHomeAvailabilityById] is the id-keyed face of the
     * filter the Library, Home rails and KB folders already use - it is gated on
     * the Settings switch itself, keeps a title whose dates it cannot read, and
     * answers from the same 12 h memory / 30 d disk caches. So a picker open
     * spends what the other surfaces already spend, and nothing per page.
     *
     * The filtered rows are written back into the SOURCES rather than filtered
     * on the way out: [offer] is built from them, so the grid, the shuffle pool
     * and the "N to pick from" count cannot disagree with the gate, and the
     * popup can only show a title the offer still holds.
     *
     * A pass runs again when the rows change under it (a second library push, a
     * history update), because the answers are cached and the re-run is a
     * no-op's worth of reads.
     */
    private fun gateSources() {
        val kids = tmdb.kidsMaxAge() != null
        val digital = tmdb.isDigitalFilterEnabled()
        gateGeneration += 1
        if (!kids && !digital) {
            _local.value = _localRaw.value
            _continue.value = _continueRaw.value
            decorateIfNeeded()
            markWatched()
            return
        }
        if (gating) return
        gating = true
        viewModelScope.launch {
            try {
                while (true) {
                    val mark = gateGeneration
                    val local = _localRaw.value
                    val cont = _continueRaw.value
                    val gated = gateRows(local, cont, kids, digital)
                    if (mark != gateGeneration) continue
                    if (gated == null) {
                        // Fail closed: an unanswered gate withholds every row.
                        _local.value = emptyList()
                        _continue.value = emptyList()
                    } else {
                        _local.value = gated.first
                        _continue.value = gated.second
                        decorateIfNeeded()
                        markWatched()
                    }
                    return@launch
                }
            } finally {
                gating = false
            }
        }
    }

    /** Keyed by media type AND id: movie 100 is not series 100. */
    private fun gateKey(id: String, type: String): String =
        "${HiddenTitles.normalizedType(type)}::${HiddenTitles.normalizeId(id) ?: id.trim()}"

    /** Both profile gates, applied before publish. Null = gate failed (closed). */
    private suspend fun gateRows(
        local: List<PickerCandidate>,
        cont: List<PickerCandidate>,
        kids: Boolean,
        digital: Boolean
    ): Pair<List<PickerCandidate>, List<PickerCandidate>>? {
        var localOut = local
        var contOut = cont
        if (kids) {
            val allowed = runCatching {
                tmdb.kidsFilterMetas(
                    (localOut + contOut).map { MetaPreview(id = it.id, type = it.type, name = it.name) }
                )
            }.getOrNull() ?: return null
            val keep = allowed.mapTo(HashSet()) { gateKey(it.id, it.type) }
            localOut = localOut.filter { gateKey(it.id, it.type) in keep }
            contOut = contOut.filter { gateKey(it.id, it.type) in keep }
        }
        if (digital) {
            val keptLocal = runCatching {
                tmdb.filterByHomeAvailabilityById(
                    items = localOut,
                    id = { it.id },
                    type = { it.type },
                    releasedYear = { it.year }
                )
            }.getOrNull() ?: return null
            val keptCont = runCatching {
                tmdb.filterByHomeAvailabilityById(
                    items = contOut,
                    id = { it.id },
                    type = { it.type },
                    releasedYear = { it.year }
                )
            }.getOrNull() ?: return null
            val localKeep = keptLocal.mapTo(HashSet()) { it.key }
            val contKeep = keptCont.mapTo(HashSet()) { it.key }
            localOut = localOut.filter { it.key in localKeep }
            contOut = contOut.filter { it.key in contKeep }
        }
        return localOut to contOut
    }

    private fun watchContinueWatching() {
        viewModelScope.launch {
            runCatching {
                WatchHistoryRepository(context).continueWatchingParentsFlow().collect { rows ->
                    _continueRaw.value = rows.map(::continueCandidate)
                    _continue.value = emptyList()
                    // A history row is a title the picker offers, so it takes
                    // both gates like any other (spec 2026-12-09).
                    gateSources()
                }
            }
        }
    }

    // ── the watched markers (spec 2026-12-09) ──────────────────────────────

    /** Badge keys already asked about, so a page or a chip never re-asks. */
    private val marked = HashSet<String>()

    /** One badge pass at a time; a second would spend the same preload twice. */
    private var marking = false

    /**
     * Resolves the eye/checkmark for every candidate, through the app's own
     * badge repository.
     *
     * Kenny asked whether the picker had the watch markers; it drew the eye only
     * for the Continue Watching rows, because those were the only candidates
     * that carried a verdict at all - a Library or Everywhere title was always
     * "unwatched", so it showed no marker AND could not be excluded.
     *
     * This is the same read Home's marker pass makes:
     * [watchedMarkerPreload] builds the `(id, type)` pairs through the one id
     * rule every badge surface uses (IMDb and `tmdb:<n>` forms both), and
     * [WatchedStatusRepository.preloadAndGetWatchedAndPartialKeys] answers both
     * halves from ONE preload against the profile-scoped cache. So a picker open
     * costs what the cache already holds - no per-card network fan-out, and
     * nothing a tracker quota pays for again per open. Ids already asked about
     * are skipped, so a catalog paging in behind the viewer does not repeat the
     * pass for rows it has already marked.
     *
     * Markers may land a moment after the first paint, which is the spec's
     * allowed order; they always land, because the pass runs on every change to
     * the candidate rows.
     */
    /** A pass that arrived while busy runs again instead of dropping pages. */
    private var markDirty = false

    private fun markWatched() {
        markDirty = true
        if (marking) return
        marking = true
        viewModelScope.launch {
            try {
                while (markDirty) {
                    markDirty = false
                    val rows = _local.value + _continue.value + _catalog.value
                    if (rows.isEmpty()) continue
                    val asked = rows
                        .mapNotNull { candidate ->
                            watchedMarkerPreload(
                                listOf(MetaPreview(id = candidate.id, type = candidate.type, name = candidate.name))
                            ).firstOrNull()
                        }
                        .distinct()
                        .filter { (id, type) -> "$type::$id" !in marked }
                    if (asked.isEmpty()) continue
                    val (complete, partial) = runCatching {
                        watchedStatus.preloadAndGetWatchedAndPartialKeys(asked)
                    }.getOrNull() ?: continue
                    // Recorded only once the answer landed: a failed pass must be
                    // retried on the next change, not remembered as "asked".
                    asked.forEach { (id, type) -> marked += "$type::$id" }
                    applyWatch(complete, partial)
                }
            } finally {
                marking = false
                if (markDirty) markWatched()
            }
        }
    }

    /** Repaints every candidate from one badge answer. */
    private fun applyWatch(complete: Set<String>, partial: Set<String>) {
        fun mark(candidate: PickerCandidate): PickerCandidate = candidate.copy(
            watch = resolveWatch(
                current = candidate.watch,
                complete = complete,
                partial = partial,
                key = watchedMarkerKey(candidate.id, candidate.type)
            )
        )

        _local.update { rows -> rows.map(::mark) }
        _continue.update { rows -> rows.map(::mark) }
        _catalog.update { rows -> rows.map(::mark) }
        _picked.update { picked -> picked?.let(::mark) }
    }

    private fun continueCandidate(row: WatchHistoryEntity): PickerCandidate {
        val type = row.type.ifBlank { "series" }
        val tmdbId = row.parentId.removePrefix("tmdb:").toIntOrNull()
        val imdb = row.parentId.takeIf { it.startsWith("tt") }
        val key = pickerKey(type, imdb, tmdbId, row.name)
        return PickerCandidate(
            key = key,
            id = row.parentId,
            name = row.name,
            type = type,
            posterUrl = row.poster ?: row.backdropUrl,
            // A Continue Watching row is what "started" means; the picker may
            // only offer it when the Continue Watching source is on (see
            // sourcesAllow), which is exactly the spec's rule. The mark starts
            // as the eye - the history says started - and the badge pass may
            // upgrade it to the checkmark (spec 2026-12-09).
            watch = PickerWatch.PARTIAL,
            inContinue = true
        )
    }

    // ── chips ──────────────────────────────────────────────────────────────

    internal fun setRuntime(runtime: PickerRuntime) {
        if (_filters.value.runtime == runtime) return
        updateFilters(_filters.value.copy(runtime = runtime))
    }

    internal fun setMood(mood: PickerMood) {
        if (_filters.value.mood == mood) return
        updateFilters(_filters.value.copy(mood = mood))
    }

    /** A source chip toggles; the last one cannot be switched off. */
    internal fun toggleSource(source: PickerSource) {
        val current = _filters.value.sources
        val next = if (source in current) {
            if (current.size <= 1) return else current - source
        } else {
            current + source
        }
        updateFilters(_filters.value.copy(sources = next))
    }

    private fun updateFilters(filters: PickerFilters) {
        // A catalog batch is only valid for the query that asked for it, so any
        // change drops it instead of re-verifying rows against new chips.
        _catalog.value = emptyList()
        _catalogCount.value = 0
        _shuffleEmpty.value = false
        _shuffleDiagnostics.value = null
        _filters.value = filters
        saveFilters(filters)
        decorateIfNeeded()
        if (PickerSource.EVERYWHERE in filters.sources) loadCatalog()
    }

    // ── shuffle ────────────────────────────────────────────────────────────

    /**
     * Lands on a match.
     *
     * [respin] excludes the title already on screen, which is the difference
     * between the two buttons: Play starts it, Respin asks for another.
     */
    internal fun shuffle(respin: Boolean = false) {
        // The pool is EVERY source, not the chips' own (spec 2026-12-09). A
        // shuffle that drew from the filtered offer could only ever answer with
        // what the lit chips already showed, so a viewer with "My Library" on
        // was handed their own saved titles and a Respin walked the same few.
        // Language, "not tonight" and the profile gates still decide what is in
        // it - see [pickerShufflePool].
        val matches = pickerShufflePool(
            candidates = _local.value + _continue.value + _catalog.value,
            hiddenUntil = _hidden.value,
            nowMs = System.currentTimeMillis(),
            // The one case the read had to loosen the language filter to answer
            // at all; without this the pool such a read produced would be empty.
            allowForeign = languageRelaxed,
            language = tmdb.browseLanguage(),
            filters = _filters.value,
            globallyHidden = _globalHidden.value
        )
        _shuffleDiagnostics.value = pickerPoolDiagnostics(
            local = _local.value,
            continueWatching = _continue.value,
            catalog = _catalog.value,
            pool = matches,
            filters = _filters.value
        )
        if (matches.isEmpty()) {
            _picked.value = null
            _shuffleEmpty.value = true
            return
        }
        _shuffleEmpty.value = false
        val onScreen = _picked.value
        val exclude = if (respin && onScreen != null) matches.indexOfFirst { it.key == onScreen.key } else -1
        val index = shuffleIndex(matches.size, exclude) { kotlin.random.Random.nextInt(it) }
        // -1 is \"no alternative\" (one match, already on screen): the dialogue
        // keeps the title it is showing rather than closing on a respin.
        if (index >= 0) _picked.value = matches[index]
    }

    /**
     * The menu's watched answer for one tile (spec 2026-12-09).
     *
     * The same repository the markers are read from, so the write and the
     * verdict cannot disagree: [markWatchedLocal] is the app-wide mark Home,
     * Search and the rails use, which also clears the title's resume row and
     * mirrors its other id flavor. The badge pass then runs again - with its
     * "already asked" set dropped - because the checkmark is what the viewer
     * pressed for, and the cached answer is the verdict this mark replaced.
     */
    internal fun setWatched(candidate: PickerCandidate, watched: Boolean) {
        viewModelScope.launch {
            runCatching {
                if (watched) {
                    watchedStatus.markWatchedLocal(candidate.id, candidate.type)
                } else {
                    watchedStatus.markUnwatchedLocal(candidate.id, candidate.type)
                }
            }.onFailure { e ->
                Log.e(TAG, "picker watched mark failed for ${candidate.id}", e)
            }
            marked.clear()
            markWatched()
        }
    }

    /**
     * "Not tonight" for one tile (the grid's and the popup's long press): the
     * same seven days [notTonight] writes for the shuffle, so the two answers
     * are one rule with one store. The offer recomputes from `_hidden`, so the
     * tile leaves the grid immediately.
     */
    internal fun hideForTonight(candidate: PickerCandidate) {
        PickerNotTonight.hide(context, candidate.key)
        _hidden.value = PickerNotTonight.live(context)
        _picked.update { picked -> if (picked?.key == candidate.key) null else picked }
    }

    /** "Not tonight": seven days out of the picker, and nothing else. */
    internal fun notTonight() {
        val current = _picked.value ?: return
        PickerNotTonight.hide(context, current.key)
        _hidden.value = PickerNotTonight.live(context)
        _picked.value = null
    }

    internal fun dismissShuffle() {
        _picked.value = null
    }

    // ── catalog (Everywhere) ───────────────────────────────────────────────

    /**
     * Loads the Everywhere batch for the CURRENT chips (spec 2026-12-08: more
     * pages).
     *
     * Both namespaces are asked for, because a picker that answered with films
     * only would quietly drop every show, and each namespace is read page by
     * page ([PickerCatalogRules]) until it runs out or the target is reached. The
     * first page is published before the second is asked for, so the grid paints
     * at the speed of one request and grows behind the viewer.
     *
     * The kids ceiling and the digital-release filter ride inside
     * [TmdbRepository.discoverKB] on EVERY page; nothing here re-implements
     * either, and no page is read by any other path. A failed page is an empty
     * page, never an error state: what has landed stays, and the local sources
     * still answer.
     *
     * A chip change cancels the read instead of racing it: the ids are only
     * valid for the query that produced them, and the old code skipped the new
     * load while the old one was still running, which could leave the grid empty
     * until the next chip press.
     */
    internal fun loadCatalog() {
        val filters = _filters.value
        catalogJob?.cancel()
        if (PickerSource.EVERYWHERE !in filters.sources) {
            catalogGeneration++
            _catalogLoading.value = false
            _catalog.value = emptyList()
            _catalogCount.value = 0
            return
        }
        val generation = ++catalogGeneration
        _catalogLoading.value = true
        _catalogFailed.value = false
        catalogPageFailed = false
        val cap = filters.runtime.capMinutes
        val loaded = mutableListOf<PickerCandidate>()
        // The English-only filter the browse rails already honour (Settings'
        // switch, on by default), on the picker's own catalog read. The report
        // was a Pick something grid full of foreign broadcasters' slates: the
        // rails had been filtered since 0.9.4xx, the picker's /discover read
        // never was. Asked for at the wire (catalogPage) AND checked again on
        // every row that comes back (foreignOnly), because the query is the
        // filter and the row is the proof.
        val language = tmdb.browseLanguage()
        languageRelaxed = false
        catalogJob = viewModelScope.launch {
            var fullPageSize = 0
            var pagesRead = 0
            var lastPageSize = 0
            var anySuccess = false

            /** One page per namespace, published as it lands. False = stop. */
            suspend fun read(page: Int, withLanguage: String?): Boolean {
                pagesRead = page
                lastPageSize = 0
                for (isTv in listOf(false, true)) {
                    catalogPageFailed = false
                    val result = catalogPage(filters, isTv, cap, page, withLanguage)
                    if (!catalogPageFailed) anySuccess = true
                    lastPageSize = maxOf(lastPageSize, result.raw)
                    // Judged on the RAW page size, not on what survived the
                    // language drop: a page that was full and whose rows were
                    // all foreign is a page that exists, and reading on from it
                    // is how the pool is widened (spec 2026-12-09).
                    fullPageSize = maxOf(fullPageSize, result.raw)
                    PickerCatalogRules.append(
                        loaded,
                        result.kept.map { it.toCandidate(isTv, filters) }
                    )
                }
                // The chips moved on: this batch is not theirs any more.
                if (generation != catalogGeneration) return false
                _catalog.value = loaded.toList()
                _catalogCount.value = loaded.size
                markWatched()
                return true
            }

            try {
                for (page in 1..PickerCatalogRules.MAX_PAGES) {
                    if (!read(page, language)) return@launch
                    if (!PickerCatalogRules.more(fullPageSize, loaded.size, page)) break
                }
                // WIDER BEFORE LOOSER (spec 2026-12-09): an English-only read
                // that kept nothing keeps asking instead of answering with the
                // worldwide catalog. Five more pages of the English catalog are
                // a better answer than the foreign grid that started this.
                while (
                    language != null &&
                    loaded.isEmpty() &&
                    // A short page is the catalog saying there is nothing after
                    // it; widening into that would only spend requests.
                    lastPageSize >= PickerCatalogRules.PAGE_SIZE &&
                    PickerCatalogRules.widenAllowed(pagesRead)
                ) {
                    if (!read(pagesRead + 1, language)) return@launch
                }
                // Only now, with the pages widened and still nothing: relax the
                // language rather than draw an empty grid. Said out loud so the
                // shuffle pool can hold what this read found.
                if (language != null && loaded.isEmpty()) {
                    languageRelaxed = true
                    read(1, null)
                }
                if (generation == catalogGeneration) {
                    _catalogFailed.value = !anySuccess
                }
            } finally {
                if (generation == catalogGeneration) _catalogLoading.value = false
            }
        }
    }

    private var catalogPageFailed = false

    /** One /discover page, through the read that owns the gates. Never throws. */
    private suspend fun catalogPage(
        filters: PickerFilters,
        isTv: Boolean,
        cap: Int?,
        page: Int,
        /** `with_original_language` for this read, or null when it is relaxed. */
        language: String?
    ): CatalogPage = try {
        val rows = tmdb.discoverKB(
            mediaType = if (isTv) "tv" else "movie",
            page = page,
            // Popularity-weighted ranking with a quality floor, so an obscure
            // back-catalog title with a high average cannot lead the grid.
            sortBy = "popularity.desc",
            filters = KBFilters(
                withGenres = moodGenreIds(filters.mood, isTv),
                withRuntimeLte = cap,
                // Keeps a one-vote outlier from leading the grid.
                voteCountGte = VOTE_FLOOR,
                // Quality floor: popularity decides order, rating qualifies.
                // TMDB's vote_average is a 0..10 average, so this is 5.0/10
                // (the same whole-point scale the Catalog Builder uses).
                voteAverageGte = VOTE_AVERAGE_FLOOR,
                // The English-only browse filter, at the wire. Null when the
                // setting is off or this read is the relaxed one, and TMDB then
                // answers with the worldwide catalog exactly as before.
                withOriginalLanguage = language
            )
        ).orEmpty()
        CatalogPage(
            raw = rows.size,
            kept = rows.filter { row ->
                (language == null ||
                    row.originalLanguage == null ||
                    row.originalLanguage.equals(language, ignoreCase = true)) &&
                    PickerCatalogRules.ratingFloorAllows(row.voteAverage)
            }
        )
    } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
    } catch (t: Throwable) {
        catalogPageFailed = true
        CatalogPage(raw = 0, kept = emptyList())
    }

    /**
     * One read page, before and after the language drop.
     *
     * [raw] is what TMDB sent and decides whether another page exists; [kept] is
     * what survived the language filter and feeds the grid. Folding them into one
     * number is what would make a full-but-foreign page look like the end of the
     * feed.
     */
    private data class CatalogPage(val raw: Int, val kept: List<TmdbDiscoverItem>)

    private fun TmdbDiscoverItem.toCandidate(
        isTv: Boolean,
        filters: PickerFilters
    ): PickerCandidate {
        val type = if (isTv) "series" else "movie"
        return PickerCandidate(
            key = pickerKey(type, tmdbId = id),
            id = "tmdb:$id",
            name = (if (isTv) name else title).orEmpty(),
            type = type,
            year = (if (isTv) firstAirDate else releaseDate)
                ?.take(4)?.toIntOrNull(),
            posterUrl = posterPath,
            rating = voteAverage,
            popular = voteCount?.toDouble(),
            inCatalog = true,
            // The language TMDB reported for this row - what the shuffle pool
            // re-checks and what a paste can be read against (spec 2026-12-09).
            originalLanguage = originalLanguage,
            // The catalog query only carries genre ids for a mood. A keyword-
            // led mood (Mind-bending) is not verified by the catalog read; mark
            // the genre leg it did query so those rows can still match honestly.
            genres = if (filters.mood.keywords.isNotEmpty()) filters.mood.genres else emptySet(),
            // The query carried them, and these rows carry no field to re-check.
            runtimeVerified = filters.runtime.capMinutes != null,
            moodVerified = filters.mood != PickerMood.ANY && filters.mood.keywords.isEmpty()
        )
    }

    // ── metadata for the local rows ────────────────────────────────────────

    /** Keys already asked about, so a chip change never re-asks. */
    private val decorated = HashSet<String>()
    private var decorating = false
    private var decorateDirty = false

    /**
     * Fills in runtime/genres/keywords for the local rows, when a chip needs them.
     *
     * Bounded by [DECORATE_LIMIT] and by the repository's own cache: the first
     * open of a fresh profile may ask about a handful of titles, and every open
     * after that is served from the detail cache. A failed or unknown title is
     * simply left unknown - which is what [runtimeAllows] and [moodMatches] are
     * written to cope with.
     */
    private fun decorateIfNeeded() {
        val filters = _filters.value
        if (filters.runtime == PickerRuntime.ANY && filters.mood == PickerMood.ANY) return
        decorateDirty = true
        if (decorating) return
        decorating = true
        viewModelScope.launch {
            try {
                while (decorateDirty) {
                    decorateDirty = false
                    val current = _filters.value
                    if (current.runtime == PickerRuntime.ANY && current.mood == PickerMood.ANY) break
                    val pending = (_local.value + _continue.value)
                        .filter { it.key !in decorated && it.runtimeMinutes == null }
                        .take(DECORATE_LIMIT)
                    if (pending.isEmpty()) break
                    pending.forEach { candidate ->
                        decorated += candidate.key
                        val detail = runCatching {
                            tmdb.fetchEnrichedMetaCached(
                                imdbId = candidate.id,
                                type = candidate.type
                            )
                        }.getOrNull() ?: return@forEach
                        applyMetadata(candidate.key, detail)
                    }
                }
            } finally {
                decorating = false
                if (decorateDirty) decorateIfNeeded()
            }
        }
    }

    private fun applyMetadata(key: String, detail: TmdbDetail) {
        val isTv = detail.episodeRunTime.isNotEmpty() || detail.firstAirDate != null
        val runtime = (if (isTv) detail.episodeRunTime.firstOrNull() else detail.runtime)
        val genres = detail.genres.mapTo(HashSet()) { it.name }
        val keywords = detail.keywords?.keywords?.mapTo(HashSet()) { it.name }.orEmpty()
        fun enrich(candidate: PickerCandidate) = candidate.copy(
            runtimeMinutes = candidate.runtimeMinutes ?: runtime,
            genres = candidate.genres + genres,
            keywords = candidate.keywords + keywords,
            rating = candidate.rating ?: detail.voteAverage
        )
        _local.update { rows -> rows.map { if (it.key == key) enrich(it) else it } }
        _continue.update { rows -> rows.map { if (it.key == key) enrich(it) else it } }
    }

    // ── remembered chips ───────────────────────────────────────────────────

    private fun loadFilters(): PickerFilters {
        val runtime = runCatching { AppPreferences.getPickerRuntime(context) }.getOrNull()
            ?.let { name -> PickerRuntime.entries.firstOrNull { it.name == name } }
            ?: PickerRuntime.ANY
        val mood = runCatching { AppPreferences.getPickerMood(context) }.getOrNull()
            ?.let { name -> PickerMood.entries.firstOrNull { it.name == name } }
            ?: PickerMood.ANY
        val sources = runCatching { AppPreferences.getPickerSources(context) }.getOrNull()
            ?.split(',')
            ?.mapNotNull { name -> PickerSource.entries.firstOrNull { it.name == name } }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: PickerSource.defaults
        return PickerFilters(runtime = runtime, mood = mood, sources = sources)
    }

    private fun saveFilters(filters: PickerFilters) {
        runCatching {
            AppPreferences.setPickerRuntime(context, filters.runtime.name)
            AppPreferences.setPickerMood(context, filters.mood.name)
            AppPreferences.setPickerSources(
                context,
                filters.sources.joinToString(",") { it.name }
            )
        }
    }

    private companion object {
        /**
         * The tag a failed mark is logged under (spec 2026-12-09). A write the
         * viewer pressed and cannot see the result of has to leave a line
         * somewhere, or the next "marking watched does nothing" report has no
         * evidence to read.
         */
        const val TAG = "PICKER"

        const val PREFS_BASE = "kbstream_picker"
        const val KEY_RUNTIME = "runtime"
        const val KEY_MOOD = "mood"
        const val KEY_SOURCES = "sources"

        /** How many local rows the first mood/runtime open may ask TMDB about. */
        const val DECORATE_LIMIT = 40

        /** The catalog's vote floor, so a one-vote title cannot lead. */
        val VOTE_FLOOR = PickerCatalogRules.VOTE_COUNT_FLOOR

        /** Rating floor for the popularity-weighted catalog ranking (TMDB 0..10 scale). */
        val VOTE_AVERAGE_FLOOR = PickerCatalogRules.VOTE_AVERAGE_FLOOR
    }
}
