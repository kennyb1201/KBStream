package com.kennyb1201.kbstream.ui.search

import android.app.Application
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.AddonRepository
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.addon.InstalledAddon
import com.kennyb1201.kbstream.data.addon.ManifestCatalog
import com.kennyb1201.kbstream.data.kb.BrowseHomeShortcut
import com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.TastePlacement
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.library.placementOf
import com.kennyb1201.kbstream.data.reporting.SearchRunTrace
import com.kennyb1201.kbstream.data.reporting.TvdbSearchDiagnostics
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.TmdbTitlePage
import com.kennyb1201.kbstream.data.tmdb.canonicalGenreId
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchCollectionResult
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchKeywordResult
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchPersonResult
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchTitleResult
import com.kennyb1201.kbstream.data.tmdb.releaseYear
import com.kennyb1201.kbstream.data.tvdb.TvdbAliasHit
import com.kennyb1201.kbstream.data.tvdb.TvdbApiClient
import com.kennyb1201.kbstream.data.tvdb.TvdbConfig
import com.kennyb1201.kbstream.data.tvdb.TvdbExtrasRepository
import com.kennyb1201.kbstream.data.tvdb.TvdbSearchHit
import com.kennyb1201.kbstream.data.tvdb.TvdbSearchRead
import com.kennyb1201.kbstream.data.watched.applyWatchStateBatch
import com.kennyb1201.kbstream.data.watched.launchWatchStateUpdates
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import com.kennyb1201.kbstream.ui.home.watchedMarkerPreload
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReferenceArray
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Where one Titles card came from; source rank breaks same-band ties. */
enum class SearchTitleSource(val rank: Int) {
    TMDB(0),
    TVDB_ALIAS(1),
    TVDB_SEARCH(2)
}

/**
 * A searchable title result. `meta` is the navigation payload the detail
 * screen consumes; year/rating are display extras resolved from the TMDB
 * search data (add-on results simply have none).
 */
data class SearchTitleResult(
    val id: String,
    val type: String,
    val name: String,
    val poster: String?,
    val year: Int? = null,
    val rating: Double? = null,
    val meta: MetaPreview,
    val source: SearchTitleSource = SearchTitleSource.TMDB,
    /** Precomputed band for TVDB alias matches; null keeps name scoring. */
    val matchBand: Int? = null,
    /** TVDB response order within one band; 0 everywhere else. */
    val sourceOrder: Int = 0,
    /** TMDB popularity and vote count, used to order same-band hits. */
    val popularity: Double? = null,
    val voteCount: Int? = null,
    val originalTitle: String? = null
) {
    /** True for cards sourced from TVDB (local alias or merged search). */
    val fromTvdb: Boolean get() = source != SearchTitleSource.TMDB
}

/**
 * The identity of one add-on rail: its (add-on, rail label, catalog type) triple.
 *
 * Shared by the search screen's LazyColumn key and the view model's coalescing
 * map, and the sharing is the point. The key has to be INJECTIVE, so joining the
 * parts with a separator a manifest can contain is enough to collide two
 * different triples into one key - and a duplicate key is the crash this whole
 * area was fixed for. The old separator was a colon, which an add-on name or a
 * catalog label may hold; NUL cannot appear in either (see the coalescing
 * comment for why the parts are joined rather than hashed).
 */
internal fun addonRailIdentity(
    addonName: String,
    railLabel: String,
    catalogType: String?
): String = "${addonName}\u0000${railLabel}\u0000${catalogType.orEmpty()}"

/**
 * Search hits from one installed add-on (AIOMetadata, BingeCat, ...),
 * grouped so the search screen can show them as a labeled source rail.
 */
data class AddonResultGroup(
    // Display name of the add-on (e.g. "AIOMetadata"). Rendered as the
    // rail-title prefix only when "Show Addon Name on Search Rails" is on.
    val addonName: String,
    // Rail label for the catalog that produced these hits (e.g. "Movies",
    // "Series", "AI Search") — the search-catalog name, without any type.
    val railLabel: String,
    val results: List<SearchTitleResult>,
    // Catalog type ("movie" / "series" / "all" / ...) so the screen can
    // honor the "Show Catalog Type on Search Rails" toggle at render time.
    // Null for mixed rails that have no single type.
    val catalogType: String? = null,
    // True for a rail built from a search-style catalog (AI Search, People,
    // Collections). Those rails overlap the other rails by design, so they are
    // exempt from the TMDB de-dupe — and because that de-dupe now runs on the
    // consolidated publish rather than while collecting, the exemption has to
    // travel with the group instead of living next to the catalog.
    val searchStyle: Boolean = false,
    //
    // How many of this rail's hits the per-rail cap threw away before the rail
    // was published (spec audit 2026-11-18, Browse M5). Zero means the cap cost
    // nothing. The rail title says so, because a cap the viewer cannot see reads
    // as "that is everything this add-on has" — the same silent truncation the
    // Titles rail was fixed for. Counted at collect time, so a later de-dupe
    // shrinking [results] cannot make the number a lie.
    val hiddenByCap: Int = 0
)

/**
 * Keep the add-on results [allowedMetas] permitted, or null when that leaves the
 * rail empty — an empty "AIOMetadata" heading is worse than no rail at all.
 *
 * [allowedMetas] is [com.kennyb1201.kbstream.data.tmdb.TmdbRepository.kidsFilterMetas]'s
 * verdict on this group's results (see the caller), so this stays pure: the
 * ceiling policy lives there, the drop-the-empty-rail rule lives here.
 */
internal fun vetAddonGroup(
    group: AddonResultGroup,
    allowedMetas: Set<MetaPreview>
): AddonResultGroup? {
    val allowedResults = group.results.filter { it.meta in allowedMetas }
    return if (allowedResults.isEmpty()) null else group.copy(results = allowedResults)
}

/**
 * What one add-on row has to match to be a duplicate of a TMDB hit.
 *
 * The old cross-wave dedup compared NAMES only (`"type:name"`), so a remake
 * that shares a name with a TMDB hit - "Crash" (1996) against "Crash" (2004),
 * "Total Recall" (1990) against the 2012 one - was dropped from the add-on rail
 * even though it is a different title. The TMDB rail itself keeps both, so the
 * two halves of one search disagreed about what exists.
 *
 * Two pieces of positive evidence can make a row a duplicate:
 *  - the same identity (`type:id`, when the add-on carries a TMDB-flavoured id
 *    the TMDB wave also returned), or
 *  - the same name AND the same year.
 * A row whose year differs, or whose year the add-on omitted, is NOT dropped:
 * identity that cannot be proven is not identity. That is the conservative
 * direction the badge/ownership rules use too - drop only on positive evidence.
 */
internal data class TmdbDedupIndex(
    val ids: Set<String> = emptySet(),
    val nameYears: Set<String> = emptySet()
) {
    fun matches(
        type: String,
        id: String,
        name: String,
        year: Int?
    ): Boolean {
        val normalizedType = type.trim().lowercase()
        if ("$normalizedType:${id.trim()}" in ids) return true
        val knownYear = year ?: return false
        return "$normalizedType:${name.trim().lowercase()}:$knownYear" in nameYears
    }

    companion object {
        /** The key a TMDB hit contributes to [nameYears]; null when its year is unknown. */
        fun nameYearKey(
            type: String,
            name: String,
            year: Int?
        ): String? {
            val knownYear = year ?: return null
            return "${type.trim().lowercase()}:${name.trim().lowercase()}:$knownYear"
        }

        /** The key a TMDB hit contributes to [ids]. */
        fun idKey(
            type: String,
            id: String
        ): String = "${type.trim().lowercase()}:${id.trim()}"
    }
}

/**
 * How well [name] matches the already-lowercased search query: 100 for an exact
 * name, 80 for a prefix, 60 for a substring, 0 otherwise.
 *
 * Extracted from [SearchViewModel.mergeTitles] so the merged order can be
 * pinned without the ViewModel (see [searchTitleOrder]).
 */
/**
 * The line that names add-ons which never answered (Browse L1).
 *
 * Not an error dialog and not a retry button: the rest of the search is fine and
 * a new search is the retry. What it must not do is let a missing rail pass for
 * an empty catalog.
 */
internal fun addonSilenceNotice(silentAddons: Int, droppedCatalogs: Int = 0): String {
    val silence = if (silentAddons == 1) {
        "1 add-on did not answer in time, so its rails are missing from this search."
    } else if (silentAddons > 1) {
        "$silentAddons add-ons did not answer in time, so their rails are missing " +
            "from this search."
    } else {
        ""
    }
    // The probe cap is the other silence (spec audit 2026-11-18, Browse L3):
    // catalogs past [SearchViewModel.MAX_ADDON_CATALOG_PROBES] are never asked,
    // so their rails simply do not exist and nothing used to say so.
    val trimmed = if (droppedCatalogs == 1) {
        "1 more catalog was not searched."
    } else if (droppedCatalogs > 1) {
        "$droppedCatalogs more catalogs were not searched."
    } else {
        ""
    }
    return listOf(silence, trimmed).filter { it.isNotEmpty() }.joinToString(" ")
}

/**
 * F12: appends local TVDB alias hits not already in the TMDB results. The
 * result shows the canonical title and opens the TMDB id; existing results keep
 * their order. A no-op with an empty alias index.
 */
internal fun mergeTvdbAliasHits(
    items: List<SearchTitleResult>,
    hits: List<TvdbAliasHit>,
    query: String = "",
    localizedNames: Map<Int, String> = emptyMap()
): List<SearchTitleResult> {
    if (hits.isEmpty()) return items
    val seen = items.map { it.id }.toMutableSet()
    val lowerQuery = query.trim().lowercase()
    val added = ArrayList<SearchTitleResult>(hits.size)
    hits.forEach { hit ->
        val id = "tmdb:${hit.tmdbId}"
        if (!seen.add(id)) return@forEach
        val display = localizedNames[hit.tmdbId]?.takeIf { it.isNotBlank() }
            ?: hit.canonicalName
        added += SearchTitleResult(
            id = id,
            type = hit.mediaType,
            name = display,
            poster = hit.poster,
            year = hit.year,
            meta = MetaPreview(
                id = id,
                type = hit.mediaType,
                name = display,
                poster = hit.poster
            ),
            source = SearchTitleSource.TVDB_ALIAS
        )
    }
    if (added.isEmpty()) return items
    if (lowerQuery.isEmpty()) return items + added
    // Existing cards keep their relative order; alias cards score by the
    // alias that matched (not the canonical name), so a hit whose alias is an
    // exact query match does not sink to the bottom.
    val scored = items.map { it to searchMatchScore(lowerQuery, it.name) } +
        added.map { it to searchMatchScore(lowerQuery, hits.firstOrNull { h -> "tmdb:${h.tmdbId}" == it.id }?.matchedAlias ?: it.name) }
    return scored.sortedByDescending { it.second }.map { it.first }
}

internal fun searchMatchScore(lowerQuery: String, name: String?): Int {
    val n = name?.trim()?.lowercase().orEmpty()
    if (n.isEmpty()) return 0
    return when {
        n == lowerQuery -> 100
        n.startsWith(lowerQuery) -> 80
        n.contains(lowerQuery) -> 60
        else -> 0
    }
}

/**
 * Where the viewer's taste puts one search hit: liked first, disliked last,
 * everything else between.
 *
 * A search hit is named by its TMDB id ([SearchTitleResult.id] is always
 * `"tmdb:<n>"`, built in [SearchViewModel.mergeTitles]), so the lookup is
 * direct - no id resolution, no lookup, and nothing to fetch. An empty snapshot
 * places every hit at [TastePlacement.NONE], which is what makes the taste-free
 * order and the pre-taste order identical.
 */
internal fun searchTastePlacement(
    result: SearchTitleResult,
    taste: TasteSignals.Snapshot
): TastePlacement = taste.placementOf(result.type, listOf(result.id))

/**
 * The merged TMDB waves' order: match quality, then newest first, then the
 * viewer's own taste, then the name.
 *
 * Taste sits AFTER the year on purpose, and the position is the whole rule: a
 * liked hit never jumps a better-matching one (an exact-name match the viewer
 * disliked is still the first card in its band) and never jumps a newer one in
 * the same band (year outranks taste, exactly as it did before taste existed).
 * It breaks equal-band, equal-year ties only, so no cap is needed - the
 * comparator's position IS the bound. With an empty snapshot every hit is
 * [TastePlacement.NONE] and this is the pre-taste comparator verbatim.
 */
internal fun searchTitleOrder(
    lowerQuery: String,
    taste: TasteSignals.Snapshot = TasteSignals.Snapshot()
): Comparator<SearchTitleResult> {
    // A sort asks the comparator O(n log n) times, but every answer here is a
    // pure function of the item: the match score, the taste placement and the
    // lowercased name used to be rebuilt inside every comparison, allocating
    // strings for the same card dozens of times. Identity-keyed caches keep each
    // answer to one computation per sort call. Identity, not equals: a data
    // class hit would hash every field to look itself up.
    val scores = IdentityHashMap<SearchTitleResult, Int>()
    val placements = IdentityHashMap<SearchTitleResult, TastePlacement>()
    val lowerNames = IdentityHashMap<SearchTitleResult, String>()
    return compareByDescending<SearchTitleResult> {
        scores.getOrPut(it) { it.matchBand ?: searchMatchScore(lowerQuery, it.name) }
    }
        .thenBy { it.source.rank }
        .thenBy { it.sourceOrder }
        // Same-band hits follow TMDB relevance signals: popularity, then how
        // many votes backed the rating, before year. An obscure newest title
        // must not jump a famous older one just because its year is larger.
        .thenByDescending { (it.popularity ?: 0.0) + (it.voteCount ?: 0) * 0.001 }
        .thenByDescending { it.voteCount ?: 0 }
        .thenByDescending { it.year ?: 0 }
        .thenBy { placements.getOrPut(it) { searchTastePlacement(it, taste) } }
        .thenBy { lowerNames.getOrPut(it) { it.name.lowercase() } }
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val app: Application,
    private val repository: AddonRepository,
    private val addonManager: AddonManager,
    private val tmdbRepository: TmdbRepository
) : AndroidViewModel(app) {

    private val watchedStatusRepository =
        WatchedStatusRepository(app)

    // Recent searches are per-profile (search history is part of a
    // profile's viewing footprint - same isolation as watch history).
    private val prefs
        get() = Prefs.file(app, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(app, PREFS_NAME))

    private val _searchQuery =
        MutableStateFlow("")

    val searchQuery: StateFlow<String> =
        _searchQuery.asStateFlow()

    private val _results =
        MutableStateFlow<List<SearchTitleResult>>(
            emptyList()
        )

    val results: StateFlow<List<SearchTitleResult>> =
        _results.asStateFlow()

    /**
     * Paging state of the Titles rail, in one place so the four rules the fix
     * turns on are pure and testable (see [TitlesPagingState]).
     *
     * [_results] is published FROM it, never edited beside it: page 1 and
     * every later page take the same absorb path, so a page-2 title cannot
     * appear twice and a new query cannot inherit the old query's counters.
     */
    private var titlesPaging = TitlesPagingState()

    /**
     * The query [titlesPaging] belongs to, or null before the first page's
     * results are published. A load-more reads it rather than the live field,
     * which is already the NEXT query by the time the debounce is running.
     */
    private var titlesQuery: String? = null

    /** TVDB merged-search leg state, isolated from the six TMDB waves. */
    private var tvdbSearchJob: Job? = null
    private var tvdbLateJob: Job? = null
    private var tvdbAddedForWave = 0

    private data class TvdbLegOutcome(
        val read: TvdbSearchRead?,
        val timedOut: Boolean,
        val elapsedMs: Long
    )

    private data class TvdbMergeOutcome(
        val cards: List<SearchTitleResult>,
        val learned: TmdbDedupIndex,
        val dup: Int,
        val kids: Int,
        val digital: Int,
        val unresolved: Int
    )

    private fun cancelTvdbLeg() {
        tvdbSearchJob?.cancel()
        tvdbSearchJob = null
        tvdbLateJob?.cancel()
        tvdbLateJob = null
    }

    /**
     * How many titles TMDB says the current query has, 0 while unknown.
     *
     * The rail shows only what it has loaded, so this is what turns a capped
     * list into an honest one ("Showing 24 of 148"). It is the service's own
     * count: with the digital-release filter on, fewer may arrive than it
     * promises, so it is an upper bound.
     */
    private val _titlesTotal =
        MutableStateFlow(0)

    val titlesTotal: StateFlow<Int> =
        _titlesTotal.asStateFlow()

    /** Whether the Titles rail has another page to ask for. */
    private val _titlesHaveMore =
        MutableStateFlow(false)

    val titlesHaveMore: StateFlow<Boolean> =
        _titlesHaveMore.asStateFlow()

    /** True while a page past the first is in flight (the rail's own tail). */
    private val _titlesLoadingMore =
        MutableStateFlow(false)

    val titlesLoadingMore: StateFlow<Boolean> =
        _titlesLoadingMore.asStateFlow()

    /**
     * Set when a FOLLOW-ON page could not be fetched. Distinct from
     * [searchError]: the search itself answered, so the rail keeps every card
     * it has and offers this page again instead of showing the failure card.
     */
    private val _titlesPageError =
        MutableStateFlow<String?>(null)

    val titlesPageError: StateFlow<String?> =
        _titlesPageError.asStateFlow()

    /**
     * The Titles rail's type filter: All / Movies / Series.
     *
     * A VIEW of what is already loaded, never a second search: changing it
     * re-reads [titlesPaging] and re-publishes, so the rail keeps its pages,
     * its scroll and its focus. Reset to All by a new query (see [search]).
     */
    private val _titleTypeFilter =
        MutableStateFlow(TitleTypeFilter.ALL)

    val titleTypeFilter: StateFlow<TitleTypeFilter> =
        _titleTypeFilter.asStateFlow()

    /** The Titles rail's order. Reset to Best match by a new query. */
    private val _titleSort =
        MutableStateFlow(TitleSort.BEST_MATCH)

    val titleSort: StateFlow<TitleSort> =
        _titleSort.asStateFlow()

    /** Batch G: hide watched titles from the Titles rail. */
    private val _hideWatched =
        MutableStateFlow(false)

    val hideWatched: StateFlow<Boolean> =
        _hideWatched.asStateFlow()

    /**
     * How many titles the query loaded BEFORE the type filter, so a screen can
     * tell "nothing matched" from "nothing matched THIS type": the same count
     * also feeds the generic no-results card, which must not stand in for a
     * filter the viewer chose (see [titlesEmptyLabel]).
     */
    private val _titlesAvailable =
        MutableStateFlow(0)

    val titlesAvailable: StateFlow<Int> =
        _titlesAvailable.asStateFlow()

    private val _actorResults =
        MutableStateFlow<List<TmdbSearchPersonResult>>(
            emptyList()
        )

    val actorResults: StateFlow<List<TmdbSearchPersonResult>> =
        _actorResults.asStateFlow()

    // Studios is the one name rail with TWO sources: TMDB's company search and
    // the browse catalog's curated services/networks (TMDB has no
    // /search/network endpoint, so the catalog is the only place a network can
    // come from). Hence the hit type rather than the API model - see
    // [StudioSearchHit].
    private val _studioResults =
        MutableStateFlow<List<StudioSearchHit>>(
            emptyList()
        )

    val studioResults: StateFlow<List<StudioSearchHit>> =
        _studioResults.asStateFlow()

    private val _collectionResults =
        MutableStateFlow<List<TmdbSearchCollectionResult>>(
            emptyList()
        )

    val collectionResults: StateFlow<List<TmdbSearchCollectionResult>> =
        _collectionResults.asStateFlow()

    // Keywords ("cyberpunk", "heist", "time travel"): a mood or genre word
    // is a TAG, not a title, so it gets its own rail of tag chips rather than
    // being searched for as a name.
    private val _keywordResults =
        MutableStateFlow<List<TmdbSearchKeywordResult>>(
            emptyList()
        )

    val keywordResults: StateFlow<List<TmdbSearchKeywordResult>> =
        _keywordResults.asStateFlow()

    // Side rails page instead of silently stopping at 12/8 results.
    private val _actorHasMore = MutableStateFlow(false)
    val actorHasMore: StateFlow<Boolean> = _actorHasMore.asStateFlow()
    private val _studioHasMore = MutableStateFlow(false)
    val studioHasMore: StateFlow<Boolean> = _studioHasMore.asStateFlow()
    private val _collectionHasMore = MutableStateFlow(false)
    val collectionHasMore: StateFlow<Boolean> = _collectionHasMore.asStateFlow()
    private val _keywordHasMore = MutableStateFlow(false)
    val keywordHasMore: StateFlow<Boolean> = _keywordHasMore.asStateFlow()
    private val _actorLoadingMore = MutableStateFlow(false)
    val actorLoadingMore: StateFlow<Boolean> = _actorLoadingMore.asStateFlow()
    private val _actorLoadFailed = MutableStateFlow(false)
    val actorLoadFailed: StateFlow<Boolean> = _actorLoadFailed.asStateFlow()
    private val _studioLoadingMore = MutableStateFlow(false)
    val studioLoadingMore: StateFlow<Boolean> = _studioLoadingMore.asStateFlow()
    private val _studioLoadFailed = MutableStateFlow(false)
    val studioLoadFailed: StateFlow<Boolean> = _studioLoadFailed.asStateFlow()
    private val _collectionLoadingMore = MutableStateFlow(false)
    val collectionLoadingMore: StateFlow<Boolean> = _collectionLoadingMore.asStateFlow()
    private val _collectionLoadFailed = MutableStateFlow(false)
    val collectionLoadFailed: StateFlow<Boolean> = _collectionLoadFailed.asStateFlow()
    private val _keywordLoadingMore = MutableStateFlow(false)
    val keywordLoadingMore: StateFlow<Boolean> = _keywordLoadingMore.asStateFlow()
    private val _keywordLoadFailed = MutableStateFlow(false)
    val keywordLoadFailed: StateFlow<Boolean> = _keywordLoadFailed.asStateFlow()

    private var actorAll = emptyList<TmdbSearchPersonResult>()
    private var actorPage = 1
    private var actorTotalPages = 1
    private var actorLimit = MAX_PERSON_RESULTS

    private var studioCompanyAll = emptyList<com.kennyb1201.kbstream.data.tmdb.TmdbSearchStudioResult>()
    private var studioPage = 1
    private var studioTotalPages = 1
    private var studioLimit = MAX_STUDIO_RESULTS

    private var collectionAll = emptyList<TmdbSearchCollectionResult>()
    private var collectionPage = 1
    private var collectionTotalPages = 1
    private var collectionLimit = MAX_COLLECTION_RESULTS

    private var keywordAll = emptyList<TmdbSearchKeywordResult>()
    private var keywordPage = 1
    private var keywordTotalPages = 1
    private var keywordLimit = MAX_KEYWORD_RESULTS


    private val _recentSearches =
        MutableStateFlow<List<String>>(
            emptyList()
        )

    val recentSearches: StateFlow<List<String>> =
        _recentSearches.asStateFlow()

    private val _watchedKeys =
        MutableStateFlow<Set<String>>(
            emptySet()
        )

    val watchedKeys: StateFlow<Set<String>> =
        _watchedKeys.asStateFlow()

    /*
     * Keys of shows started-but-not-finished (the eye badge). Filled by the
     * same preloads that fill watchedKeys; the completed checkmark wins when
     * a key is in both sets.
     */
    private val _partialWatchedKeys =
        MutableStateFlow<Set<String>>(
            emptySet()
        )

    val partialWatchedKeys: StateFlow<Set<String>> =
        _partialWatchedKeys.asStateFlow()

    // TMDB id -> IMDB id resolutions for the visible title results, filled
    // asynchronously after each search/trending load so poster badges and the
    // long-press "Mark as Watched" action can key off the IMDB id.
    private val _resolvedIds =
        MutableStateFlow<Map<String, String>>(
            emptyMap()
        )

    val resolvedIds: StateFlow<Map<String, String>> =
        _resolvedIds.asStateFlow()


    private val _isLoading =
        MutableStateFlow(false)

    val isLoading: StateFlow<Boolean> =
        _isLoading.asStateFlow()

    /** True while the parallel add-on wave still has probes in flight. */
    private val _addonsLoading = MutableStateFlow(false)
    val addonsLoading: StateFlow<Boolean> =
        _addonsLoading.asStateFlow()

    /**
     * Set when the TMDB wave could not be reached at all.
     *
     * Every per-endpoint failure was previously swallowed into an empty list,
     * so a dead connection rendered the same "No matches found." as a query
     * with genuinely no hits - the viewer was told their show does not exist
     * instead of that the search did not run. The message is the screen's, not
     * the exception's: an HTTP status or a stack trace is not something to put
     * in front of a viewer.
     */
    private val _searchError =
        MutableStateFlow<String?>(null)

    val searchError: StateFlow<String?> =
        _searchError.asStateFlow()

    /**
     * The (trimmed, lowercased) query whose results are currently in
     * [_results], or null when there are none to attribute.
     *
     * [updateSuggestions] reads result names SYNCHRONOUSLY on every keystroke,
     * while [search] debounces 300ms and cancels the previous wave - so a new
     * prefix used to quote the PREVIOUS query's results until the new wave
     * landed, then swap them. A transient, but a visible flicker of wrong
     * suggestions on every query change. Names are only quoted for the query
     * that produced them.
     */
    private var resultsQuery: String? = null

    /**
     * Every de-dupe key the rail has learned so far this search (Browse M2).
     *
     * Grows with the paging, so an add-on row that repeats a title found on page
     * 2 goes too - it used to be de-duped against page 1 only, and the same film
     * showed once in the Titles rail and once in an add-on rail. Reset with the
     * paging state, and seeded from a cached snapshot's own index on restore.
     */
    private var addonDedupIndex = TmdbDedupIndex()

    private val _addonResultGroups =
        MutableStateFlow<List<AddonResultGroup>>(
            emptyList()
        )

    val addonResultGroups: StateFlow<List<AddonResultGroup>> =
        _addonResultGroups.asStateFlow()

    /**
     * What the add-on wave could not deliver, or null when it delivered
     * everything it was asked for (spec audit 2026-11-18, Browse L1).
     *
     * An add-on whose probes all timed out used to leave NOTHING on screen: no
     * rails, no line, nothing to distinguish "this catalog has no matches" from
     * "this catalog never answered". The screen now says so once, above the
     * rails. Kept as its own flow rather than part of the rail list, because the
     * notice has to show precisely when there are no rails to put it beside.
     */
    private val _addonNotice = MutableStateFlow<String?>(null)

    val addonNotice: StateFlow<String?> = _addonNotice.asStateFlow()

    private var searchJob: Job? = null

    /**
     * The in-flight "load more" request.
     *
     * Separate from [searchJob] so it does not extend the search's own loading
     * state, and cancelled by [search] so a new query never appends the old
     * query's next page.
     */
    private var titlesPageJob: Job? = null

    /**
     * Bumped by every [search]. A page load that outlives its query (it can be
     * inside a suspend call when the cancel lands) compares this before
     * publishing, so a stale page is dropped rather than appended to a rail it
     * does not belong to.
     */
    private var titlesGeneration = 0

    private var addonSearchJob: Job? = null

    // Monotonic token for the add-on wave (LS-P2-2). Every call that
    // supersedes the running search bumps it, so an in-flight publish can tell
    // it has been overtaken and drop itself instead of showing the previous
    // query's rails.
    private var addonSearchGeneration = 0

    // Set by MainActivity: every browse entry opens a dedicated discover
    // screen (Tag = genre/keyword, Studio = network/company/service —
    // services carry a non-null providerId for movies+series rails,
    // Collection = franchise page, Decade = per-decade page).
    // (id, name, isKeyword): the tag page lists both media types, so it takes no
    // media type of its own (audit 2026-11-30, B4).
    var onOpenTagScreen:
        ((id: Int, name: String, isKeyword: Boolean) -> Unit)? = null
    var onOpenStudioScreen:
        ((id: Int, name: String, isNetwork: Boolean, providerId: Int?, networkOrCompanyId: Int?, networkIsCompany: Boolean, originalsCompanyId: Int?) -> Unit)? = null
    var onOpenCollectionScreen:
        ((id: Int, name: String) -> Unit)? = null
    var onOpenDecadeScreen:
        ((decadeStart: Int, name: String) -> Unit)? = null

    /**
     * The tile key for one id, in the shape every other screen's watch
     * pipeline uses - `"series::tmdb:123"`. The type is LOWERCASED, which is
     * not cosmetic: the keys the repository hands back are built from a
     * normalized type, so a raw `"TV"` here produced `"TV::tt123"` and matched
     * nothing. Every other view model's `watchedKey` lowercases for exactly
     * this reason; this one did not.
     */
    fun watchedKey(
        id: String,
        type: String
    ): String = "${type.lowercase()}::$id"

    fun lookupKey(tmdbId: Int, mediaType: String): String =
        "${mediaType.lowercase()}::$tmdbId"

    /**
     * `movie` / `series`, or null for anything else. Shared with the tile
     * badge helpers (see SearchScreenPart2), which have to normalize a
     * result's type the same way this screen's own lookups do.
     */
    internal fun normalizedType(mediaType: String?): String? =
        when (mediaType?.lowercase()) {
            "movie" -> "movie"
            "tv", "series" -> "series"
            else -> null
        }

    /**
     * Resolves the TMDB ids of the visible title tiles to IMDB in the
     * background (cached by the repository), so watched badges and the
     * long-press "Mark as Watched" action can key off the IMDB id.
     */
    private fun resolveTmdbTitles(items: List<SearchTitleResult>) {
        resolveTmdbIds(
            items.mapNotNull { result ->
                val mediaType = normalizedType(result.type) ?: return@mapNotNull null
                val tmdbId = result.id.removePrefix("tmdb:").toIntOrNull()
                    ?: return@mapNotNull null
                if (tmdbId <= 0) null else tmdbId to mediaType
            }
        )
    }

    /** (tmdbId, mediaType) variant shared by search results and browse rails. */
    private fun resolveTmdbIds(items: List<Pair<Int, String>>) {
        if (items.isEmpty()) return

        // The RAW flavor first, UNCAPPED - every visible TMDB result's own
        // `tmdb:<n>` key, not just the ones the resolution batch below will
        // reach. It reads local DB plus the already-cached Simkl snapshot, so
        // it costs no network, and it is the only key a tile past the cap, or
        // one TMDB has no `imdb_id` for, will ever have (see
        // [WatchedStatusKeys]).
        preloadWatchedKeysFor(
            items
                .map { (tmdbId, mediaType) ->
                    WatchedStatusKeys.tmdbKeyId(tmdbId) to mediaType
                }
                .distinct()
        )

        val uniqueItems = items
            .filterNot { (tmdbId, mediaType) ->
                _resolvedIds.value.containsKey(lookupKey(tmdbId, mediaType))
            }
            .distinct()
            .take(MAX_RESOLUTION_BATCH)

        if (uniqueItems.isEmpty()) return

        viewModelScope.launch {
            val resolvedTriples = supervisorScope {
                uniqueItems.map { (tmdbId, mediaType) ->
                    async {
                        val imdbId = runCatchingCancellable {
                            titleResolveSemaphore.withPermit {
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

            if (resolved.isEmpty()) return@launch

            _resolvedIds.value = _resolvedIds.value + resolved.mapNotNull {
                (tmdbId, mediaType, imdbId) ->
                imdbId?.let { lookupKey(tmdbId, mediaType) to it }
            }.toMap()

            // Fill the IMDB flavor too, for the freshly resolved tiles, from
            // the same cached state every other screen preloads.
            preloadWatchedKeysFor(
                resolved
                    .mapNotNull { (_, mediaType, imdbId) ->
                        imdbId?.let { it to mediaType }
                    }
                    .distinct()
            )
        }
    }

    /**
     * Preload the watched + partial (eye) state for a batch of already-
     * keyed IMDB items and merge both key sets into the exposed state.
     * Reads the repository's shared memory/disk caches, so repeat calls
     * (every search wave) cost no extra network traffic.
     */
    /** Bumped whenever profile or settings change, so an older preload drops. */
    private var watchEpoch = 0

    private fun preloadWatchedKeysFor(items: List<Pair<String, String>>) {
        if (items.isEmpty()) return
        val epoch = watchEpoch
        val profileId = com.kennyb1201.kbstream.data.sync.ProfileManager
            .activeProfile.value?.id

        viewModelScope.launch {
            try {
                // F2 (spec 2026-12-01): one preload for both halves instead of two.
                val (watched, partialAll) =
                    watchedStatusRepository.preloadAndGetWatchedAndPartialKeys(items)

                // A switch or settings change mid-preload: never merge the
                // outgoing profile's badges into the incoming profile.
                val nowProfile = com.kennyb1201.kbstream.data.sync.ProfileManager
                    .activeProfile.value?.id
                if (epoch != watchEpoch || profileId != nowProfile) return@launch

                val partial = partialAll - watched
                _watchedKeys.value = (_watchedKeys.value + watched).toSet()
                _partialWatchedKeys.value =
                    ((_partialWatchedKeys.value + partial) - watched).toSet()
                if (_hideWatched.value) publishTitles()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("SEARCH_WATCHED", "watched preload failed: ${e.message}", e)
            }
        }
    }

    /**
     * Long-press "Mark as Watched" on a search/trending tile: records the
     * persistent local watched override (mirrored to SIMKL when connected).
     * TMDB-keyed results resolve to an IMDB id first; add-on results are
     * already keyed by their IMDB id and are marked directly.
     */
    fun markAsWatched(result: SearchTitleResult) {
        viewModelScope.launch {
            val normalizedType = normalizedType(result.type) ?: return@launch
            val tmdbId = result.id.removePrefix("tmdb:").toIntOrNull()

            val imdbId = if (tmdbId != null) {
                val lookup = lookupKey(tmdbId, normalizedType)
                val resolved = _resolvedIds.value[lookup]
                    ?: runCatchingCancellable {
                        tmdbRepository.resolveImdbId(tmdbId, normalizedType)
                    }.getOrNull()

                if (resolved != null && _resolvedIds.value[lookup] == null) {
                    _resolvedIds.value = _resolvedIds.value + (lookup to resolved)
                }
                // No IMDb id (TMDB has none for some titles, and resolution
                // fails offline): fall back to the result's own `tmdb:<n>`
                // flavor, the key the tile's badge already reads. Bailing here
                // was a dead menu action - the menu had already closed - on
                // exactly the titles whose badges work through that fallback.
                resolved ?: WatchedStatusKeys.tmdbKeyId(tmdbId)
            } else {
                result.id.trim().takeIf { it.isNotBlank() }
            } ?: return@launch

            runCatchingCancellable {
                watchedStatusRepository.markWatchedLocal(imdbId, normalizedType)
            }.onFailure { e ->
                Log.e("SEARCH_WATCHED", "markAsWatched failed id=${result.id}", e)
            }
        }
    }

    /**
     * Long-press "Mark as Unwatched" on a search/trending tile: removes the
     * persistent local watched override (mirrored as a Simkl history delete
     * when connected). TMDB-keyed results resolve to an IMDB id first;
     * add-on results are already keyed by their IMDB id and are unmarked
     * directly.
     */
    fun markUnwatched(result: SearchTitleResult) {
        viewModelScope.launch {
            val normalizedType = normalizedType(result.type) ?: return@launch
            val tmdbId = result.id.removePrefix("tmdb:").toIntOrNull()

            val imdbId = if (tmdbId != null) {
                val lookup = lookupKey(tmdbId, normalizedType)
                val resolved = _resolvedIds.value[lookup]
                    ?: runCatchingCancellable {
                        tmdbRepository.resolveImdbId(tmdbId, normalizedType)
                    }.getOrNull()

                if (resolved != null && _resolvedIds.value[lookup] == null) {
                    _resolvedIds.value = _resolvedIds.value + (lookup to resolved)
                }
                // No IMDb id (TMDB has none for some titles, and resolution
                // fails offline): fall back to the result's own `tmdb:<n>`
                // flavor, the key the tile's badge already reads. Bailing here
                // was a dead menu action - the menu had already closed - on
                // exactly the titles whose badges work through that fallback.
                resolved ?: WatchedStatusKeys.tmdbKeyId(tmdbId)
            } else {
                result.id.trim().takeIf { it.isNotBlank() }
            } ?: return@launch

            runCatchingCancellable {
                watchedStatusRepository.markUnwatchedLocal(imdbId, normalizedType)
            }.onFailure { e ->
                Log.e("SEARCH_WATCHED", "markUnwatched failed id=${result.id}", e)
            }
        }
    }

    fun onQueryChanged(query: String) {
        _searchQuery.value = query
        updateSuggestions(query)
        search(query)
    }

    fun commitSearch(
        query: String = _searchQuery.value
    ) {
        val normalized = query.trim()
        if (normalized.isBlank()) return

        val updated = listOf(normalized)
            .plus(
                _recentSearches.value.filterNot {
                    it.equals(
                        normalized,
                        ignoreCase = true
                    )
                }
            )
            .take(MAX_RECENT_SEARCHES)

        _recentSearches.value = updated
        persistRecentSearches()
    }

    // The last few finished searches, memory only and short-lived: retyping a
    // query inside the TTL is answered from here instead of re-firing every
    // wave (F4). Cleared by resetSearchState, so a profile switch never serves
    // one profile's answers to another.
    private val addonCache = SearchCache<List<AddonResultGroup>>(
        maxEntries = 8,
        ttlMillis = 5 * 60 * 1000L
    )

    private val searchCache = SearchCache<SearchSnapshot>(
        maxEntries = MAX_CACHED_SEARCHES,
        ttlMillis = SEARCH_CACHE_TTL_MS
    )

    /** Profile + ceiling + language + digital filter: the cache's scope. */
    private fun searchScopeKey(): String {
        val profileId = com.kennyb1201.kbstream.data.sync.ProfileManager
            .activeProfile.value?.id ?: "guest"
        val kids = tmdbRepository.kidsMaxAge()?.toString() ?: "adult"
        val language = AppLanguage.uiLanguageTag(app)
        return "$profileId|$kids|$language|${tmdbRepository.isDigitalFilterEnabled()}"
    }

    private fun searchCacheKey(query: String): String =
        "${searchScopeKey()}|${query.trim().lowercase()}"

    private var lastSearchScope: String = ""

    fun search(query: String, forceRefresh: Boolean = false) {
        val normalized = query.trim()
        SearchReturnFocus.clear()
        _searchQuery.value = query

        searchJob?.cancel()
        cancelTvdbLeg()
        tvdbAddedForWave = 0
        // Titles paging belongs to the query that asked for it. A new query
        // starts at page 1 with no total, no next page and no stale page
        // error, and any page still in flight is cancelled and invalidated so
        // the old query's page 2 cannot land on the new query's rail.
        titlesGeneration++
        titlesPageJob?.cancel()
        titlesPaging = TitlesPagingState()
        // A new query (or a dead one) carries no identities: the add-on index is
        // this search's own evidence and must start empty (Browse M2).
        addonDedupIndex = TmdbDedupIndex()
        titlesQuery = null
        _titlesLoadingMore.value = false
        // A new query starts on the whole rail, in the rail's own order: the
        // filter and sort describe ONE query's results, so carrying them into
        // the next one would silently hide half of it (F3).
        _titleTypeFilter.value = TitleTypeFilter.ALL
        _titleSort.value = TitleSort.BEST_MATCH
        _hideWatched.value = false
        publishTitlesSummary()
        invalidateAddonSearch()
        _addonNotice.value = null
        _searchError.value = null
        // Pending from the keystroke through the debounce: the empty card must
        // never flash before the 300ms wave has even started.
        _isLoading.value = true

        if (normalized.isBlank()) {
            queryYearFilter = null
            // An emptied field has no rails to wait for - clear them here, the
            // one place the debounced wave will never run.
            _addonResultGroups.value = emptyList()
            _results.value = emptyList()
            resetSideRailPaging()
            _actorResults.value = emptyList()
            _studioResults.value = emptyList()
            _collectionResults.value = emptyList()
            _keywordResults.value = emptyList()
            _suggestions.value = emptyList()
            _isLoading.value = false
            _addonsLoading.value = false
            resultsQuery = null
            return
        }

        // Year/type suffixes become filters, never words sent as title text.
        val parsedQuery = parseSearchQuery(normalized)
        val searchTerm = parsedQuery.text.ifBlank { normalized }
        queryYearFilter = parsedQuery.year
        if (parsedQuery.type != null) _titleTypeFilter.value = parsedQuery.type

        val cached = searchCache.get(searchCacheKey(normalized))
        // F1 (spec 2026-11-15, search speedup): the run starts here - the
        // keystroke that won the debounce (or the repeat this cache answers).
        SearchRunTrace.markSubmitted(
            cached = cached != null,
            debounce = SEARCH_DEBOUNCE_MS
        )
        if (cached != null) {
            // A repeat inside the TTL: no wave is re-fired, and the rails are
            // back before the next keystroke could land (F4/S5). The add-on
            // wave still runs - its rails come from a separate publish path
            // with its own generation guard - and it is handed the index the
            // cached titles were de-duped with.
            searchJob = viewModelScope.launch {
                restoreCachedSearch(searchTerm, cached)
                // The cached answer IS the titles leg this time, and it is
                // recorded as such: a repeat inside the TTL is the one case
                // where a fast search says nothing about the network.
                SearchRunTrace.onTitlesPublished(cached.titles.size)
                launchAddonSearch(
                    searchTerm,
                    CompletableDeferred(cached.tmdbDedup),
                    forceRefresh = forceRefresh
                )
            }
            return
        }

        searchJob = viewModelScope.launch {
            // Debounce keystrokes: only the latest query survives, and
            // TMDB/add-ons aren't hammered on every character.
            delay(SEARCH_DEBOUNCE_MS)

            // The add-on rails empty HERE, with the wave that replaces them -
            // not on the keystroke. Clearing them in front of the debounce
            // blanked the page for each character typed, while the titles rail
            // next to it kept the previous query's rows for the same 300 ms
            // (see the comment on the carried `_results`), so the two halves of
            // one screen disagreed about what a keystroke means.
            _addonResultGroups.value = emptyList()
            _results.value = emptyList()
            resetSideRailPaging()
            _actorResults.value = emptyList()
            _studioResults.value = emptyList()
            _collectionResults.value = emptyList()
            _keywordResults.value = emptyList()
            _isLoading.value = true
            val searchGeneration = titlesGeneration
            val tvdbStartedAt = SystemClock.elapsedRealtime()
            val tvdbDeadlineAt = tvdbStartedAt + TVDB_SEARCH_DEADLINE_MS
            val tvdbQlen = searchTerm.length
            val tvdbDeferred: Deferred<TvdbLegOutcome>? = when {
                tvdbQlen < TVDB_SEARCH_MIN_QUERY -> {
                    TvdbSearchDiagnostics.record(tvdbQlen, "skipped")
                    null
                }
                !TvdbConfig.isConfigured(app) -> {
                    TvdbSearchDiagnostics.record(tvdbQlen, "skipped")
                    null
                }
                TvdbApiClient.isParked() -> {
                    // 429 park is honored: skip the leg, never retry in-window.
                    TvdbSearchDiagnostics.record(tvdbQlen, "parked")
                    null
                }
                else -> {
                    val job = viewModelScope.async {
                        val legStarted = SystemClock.elapsedRealtime()
                        val timed = withTimeoutOrNull(TVDB_SEARCH_DEADLINE_MS) {
                            runCatchingCancellable {
                                TvdbApiClient.searchTitles(app, searchTerm)
                            }
                        }
                        val read: TvdbSearchRead? = timed?.getOrNull()
                            ?: if (timed != null) TvdbSearchRead.Failed else null
                        TvdbLegOutcome(
                            read = read,
                            timedOut = timed == null,
                            elapsedMs = SystemClock.elapsedRealtime() - legStarted
                        )
                    }
                    tvdbSearchJob = job
                    job
                }
            }
            try {
                // One endpoint failing is not a failed search - the other four
                // can still answer - but EVERY one failing is, and per-call
                // swallowing used to turn that into five empty lists: the
                // screen then said "No matches found." for a search that never
                // reached the service. The count is what tells the two apart
                // once the awaits return (see the check below).
                val failedTmdbWaves = AtomicInteger(0)

                /**
                 * One list wave. [call] answers null when the request could not
                 * be MADE at all - no TMDB key, an outage, an unparseable body
                 * - and that is a FAILED wave. An empty list is a real answer
                 * ("nothing matched") and must stay one: folding the two
                 * together is what let a keyless build show "No matches
                 * found." for a search that never ran (F1).
                 */
                suspend fun <T> tmdbWave(
                    what: String,
                    call: suspend () -> List<T>?
                ): List<T> {
                    // BOUNDED (spec audit 2026-11-18, Browse H1). The six waves
                    // are awaited together, so before this one stalled TMDB
                    // endpoint held the whole Titles rail for the HTTP client's
                    // 30 s read timeout - far longer than a viewer waits, while
                    // the other five had already answered. A timeout is a FAILED
                    // wave, exactly like a dead call.
                    val outcome = withTimeoutOrNull(TMDB_WAVE_TIMEOUT_MS) {
                        runCatchingCancellable { call() }
                    }
                    if (outcome == null) {
                        failedTmdbWaves.incrementAndGet()
                        Log.w("KBStream", "$what timed out after ${TMDB_WAVE_TIMEOUT_MS}ms")
                        return emptyList()
                    }
                    val results = outcome.getOrNull()
                    if (outcome.isFailure || results == null) {
                        failedTmdbWaves.incrementAndGet()
                        outcome.exceptionOrNull()?.let { e ->
                            Log.e("KBStream", "$what failed", e)
                        }
                    }
                    return results.orEmpty()
                }

                // The two title waves keep their NULL (the page could not be
                // fetched) instead of folding it into an empty list: the rail
                // has to tell "no more results" from "this page never
                // arrived", or a page-2 outage would end the list silently.
                suspend fun tmdbTitlePageOnce(
                    what: String,
                    call: suspend () -> TmdbTitlePage?
                ): TmdbTitlePage? {
                    // Same bound as [tmdbWave], and the same rule: a timeout is
                    // a page that did not arrive (null), never an empty page, so
                    // paging can ask for it again (Browse H1).
                    val outcome = withTimeoutOrNull(TMDB_WAVE_TIMEOUT_MS) {
                        runCatchingCancellable { call() }
                    }
                    if (outcome == null) {
                        Log.w("KBStream", "$what timed out after ${TMDB_WAVE_TIMEOUT_MS}ms")
                        return null
                    }
                    outcome.onFailure { e -> Log.e("KBStream", "$what failed", e) }
                    return outcome.getOrNull()
                }

                // One wave failing is retried once before it is called a
                // partial failure; only a still-missing half counts against
                // the all-failed verdict.
                suspend fun tmdbTitlePage(
                    what: String,
                    call: suspend () -> TmdbTitlePage?
                ): TmdbTitlePage? {
                    val first = tmdbTitlePageOnce(what, call)
                    val result = first ?: tmdbTitlePageOnce("$what retry", call)
                    if (result == null) failedTmdbWaves.incrementAndGet()
                    return result
                }

                // Each wave is timed on its own (spec 2026-11-15, search
                // speedup F1): the merge awaits ALL of these, so the slowest
                // one gates the titles rail - and which one that is cannot be
                // guessed from the total.
                val tmdbMoviesDeferred = async {
                    SearchRunTrace.timedLeg("movies") {
                        tmdbTitlePage("Movie search") {
                            tmdbRepository.searchMoviesPage(searchTerm, page = 1)
                        }
                    }
                }
                val tmdbTvDeferred = async {
                    SearchRunTrace.timedLeg("tv") {
                        tmdbTitlePage("TV search") {
                            tmdbRepository.searchTvPage(searchTerm, page = 1)
                        }
                    }
                }
                val personDeferred = async {
                    SearchRunTrace.timedLeg("person") {
                        tmdbWave("Person search") {
                            tmdbRepository.searchPersonPageOrNull(searchTerm)?.let { listOf(it) }
                        }
                    }
                }
                val studioDeferred = async {
                    SearchRunTrace.timedLeg("studio") {
                        tmdbWave("Studio search") {
                            tmdbRepository.searchCompanyPageOrNull(searchTerm)?.let { listOf(it) }
                        }
                    }
                }
                val collectionDeferred = async {
                    SearchRunTrace.timedLeg("collection") {
                        tmdbWave("Collection search") {
                            tmdbRepository.searchCollectionPageOrNull(searchTerm)?.let { listOf(it) }
                        }
                    }
                }
                // Keyword chips stay English (TMDB's keyword index is English-only);
                // only-show language filtering does not apply to free-text tags.
                // Sixth wave: the keyword lookup. A keyword word is not a
                // title, so no amount of movie/TV search will ever find
                // "cyberpunk" - the tag itself is what the query matched, and
                // one tap opens its Tag page (F1/F2). It is its own wave, so a
                // failure here leaves the other five untouched (F3).
                val keywordDeferred = async {
                    SearchRunTrace.timedLeg("keyword") {
                        tmdbWave("Keyword search") {
                            tmdbRepository.searchKeywordsPageOrNull(searchTerm)?.let { listOf(it) }
                        }
                    }
                }

                // The de-dupe index the add-on rails consult, built from page
                // 1's hits in the background and handed over as a deferred: it
                // is the one piece of the add-on wave that needs the TMDB
                // answers, and awaiting it is the consolidated publish's job -
                // never a snapshot's, or a stalled TMDB wave would hold rails
                // that were ready to show. It doubles as the cache's stored
                // index, so a cached repeat de-dupes against the same hits.
                val tmdbDedupDeferred = async {
                    tmdbDedupIndexFor(tmdbMoviesDeferred, tmdbTvDeferred)
                }

                // Add-on / AI search (AIOMetadata, BingeCat, ...) fires in
                // parallel with the TMDB wave: probes start immediately and
                // publish their own grouped section when done, so neither
                // wave delays the other.
                launchAddonSearch(
                    searchTerm,
                    tmdbDedupDeferred,
                    forceRefresh = forceRefresh
                )

                // Side rails publish the moment their own wave lands; they
                // never hold the Titles rail. Each job checks the same kids
                // rules as the old consolidated tail did.
                val personJob = async {
                    val response = personDeferred.await().firstOrNull()
                    actorAll = response?.results.orEmpty().distinctBy { it.id }
                    actorPage = 1
                    actorTotalPages = response?.totalPages ?: 1
                    actorLimit = MAX_PERSON_RESULTS
                    publishActors()
                }
                val studioJob = async {
                    val response = studioDeferred.await().firstOrNull()
                    studioCompanyAll = response?.results.orEmpty().distinctBy { it.id }
                    studioPage = 1
                    studioTotalPages = response?.totalPages ?: 1
                    studioLimit = MAX_STUDIO_RESULTS
                    publishStudios()
                }
                val collectionJob = async {
                    val response = collectionDeferred.await().firstOrNull()
                    collectionAll = response?.results.orEmpty().distinctBy { it.id }
                    collectionPage = 1
                    collectionTotalPages = response?.totalPages ?: 1
                    collectionLimit = MAX_COLLECTION_RESULTS
                    publishCollections()
                }
                val keywordJob = async {
                    val response = keywordDeferred.await().firstOrNull()
                    keywordAll = response?.results.orEmpty().distinctBy { it.id }
                    keywordPage = 1
                    keywordTotalPages = response?.totalPages ?: 1
                    keywordLimit = MAX_KEYWORD_RESULTS
                    publishKeywords()
                }
                val sideRails = listOf(personJob, studioJob, collectionJob, keywordJob)

                // Titles publish as each movie/TV page lands, then merge once
                // both are in. The two waves are selected in arrival order so
                // a slow TV page never holds the movie cards, and vice versa.
                val searchTaste = TasteSignals.snapshot(app)
                var moviePage: TmdbTitlePage? = null
                var tvPage: TmdbTitlePage? = null
                var moviesDone = false
                var tvDone = false
                while (!moviesDone || !tvDone) {
                    val which = select<Int> {
                        if (!moviesDone) {
                            tmdbMoviesDeferred.onAwait { page ->
                                moviePage = page
                                moviesDone = true
                                0
                            }
                        }
                        if (!tvDone) {
                            tmdbTvDeferred.onAwait { page ->
                                tvPage = page
                                tvDone = true
                                1
                            }
                        }
                    }
                    val landed = if (which == 0) moviePage else tvPage
                    if (landed != null) {
                        val partialMerged = mergeTitles(
                            query = searchTerm,
                            movies = moviePage?.items.orEmpty(),
                            tv = tvPage?.items.orEmpty(),
                            taste = searchTaste
                        )
                        val partialProfile = titlesForProfile(partialMerged)
                        val partialDedup = dedupIndexFor(
                            moviePage?.items.orEmpty(),
                            tvPage?.items.orEmpty()
                        )
                        titlesPaging = TitlesPagingState().absorb(
                            TitlesPage(
                                number = 1,
                                merged = partialProfile,
                                totalPages = maxOf(
                                    moviePage?.totalPages ?: 0,
                                    tvPage?.totalPages ?: 0
                                ),
                                total = (moviePage?.totalResults ?: 0) +
                                    (tvPage?.totalResults ?: 0),
                                profileDropped = partialMerged.size - partialProfile.size,
                                dedupIds = partialDedup.ids,
                                dedupNameYears = partialDedup.nameYears
                            )
                        )
                        learnDedupKeys(partialDedup)
                        titlesQuery = searchTerm
                        publishTitles()
                        SearchRunTrace.onTitlesPublished(partialMerged.size)
                    }
                }

                if (moviePage != null || tvPage != null) {
                // Kids Mode certification-checks every title before it
                // renders (search endpoints carry no rating), reusing the
                // shared detail cache so repeat searches are cheap. It runs
                // per page, exactly as the digital-release filter does, so a
                // strict profile sees the same titles it would have without
                // paging - just more of them as it scrolls.
                //
                // There is no cap any more: a broad query used to stop at 24
                // hits with nothing on screen saying so. The rail now pages,
                // and the hero line says how many of the total are showing.
                val mergedTitlesBase = mergeTitles(
                    query = searchTerm,
                    movies = moviePage?.items.orEmpty(),
                    tv = tvPage?.items.orEmpty(),
                    // The viewer's own signals, read once per search and in
                    // memory from there on (the store's snapshot is a prefs
                    // read, no network and no new call): the merged waves
                    // break equal-band, equal-year ties on it. An empty
                    // snapshot leaves this order byte-identical to the
                    // pre-taste one.
                    taste = searchTaste
                )
                // F12 (spec 2026-12-14): aliases/alternate titles already
                // indexed from shows the viewer opened locally find a renamed
                // or foreign title too, showing its canonical name. No crawl:
                // an empty index is a no-op.
                val aliasHitsRaw = runCatching {
                    TvdbExtrasRepository.aliasHits(app, searchTerm)
                }.getOrDefault(emptyList())
                // Local alias hits obey the same digital-release gate as every
                // other search leg.
                val aliasHits = if (aliasHitsRaw.isEmpty()) {
                    emptyList()
                } else {
                    runCatchingCancellable {
                        tmdbRepository.filterByHomeAvailabilityById(
                            items = aliasHitsRaw,
                            id = { "tmdb:${it.tmdbId}" },
                            type = { it.mediaType },
                            releasedYear = { it.year }
                        )
                    }.getOrDefault(aliasHitsRaw)
                }
                val mergedTitles = mergeTvdbAliasHits(
                    mergedTitlesBase,
                    aliasHits,
                    query = searchTerm
                )
                // TVDB leg (spec 2026-12-16, F2): if it answered before TMDB,
                // merge before the profile filter and first absorb. It never
                // gates the TMDB publish; when still running the rail publishes
                // now and the leg late-appends at the tail below.
                var tvdbEarlyCards: List<SearchTitleResult> = emptyList()
                if (tvdbDeferred != null && tvdbDeferred.isCompleted) {
                    val leg = runCatchingCancellable { tvdbDeferred.await() }.getOrNull()
                    val read = leg?.read
                    if (leg == null || leg.timedOut || read == null) {
                        recordTvdbLegNotOk(leg, tvdbQlen, late = false, startedAt = tvdbStartedAt)
                    } else if (SystemClock.elapsedRealtime() > tvdbDeadlineAt) {
                        // A slow TMDB publish can land after the leg's 4 s deadline
                        // even though the TVDB read finished in time; drop it.
                        recordTvdbNotOk("timeout", tvdbQlen, late = false, startedAt = tvdbStartedAt)
                    } else {
                        when (read) {
                            is TvdbSearchRead.Ok -> {
                                val remaining = (tvdbDeadlineAt - SystemClock.elapsedRealtime())
                                    .coerceAtLeast(1L)
                                val outcome = try {
                                    withTimeoutOrNull(remaining) {
                                        prepareTvdbMerge(
                                            read = read,
                                            query = searchTerm,
                                            existing = mergedTitles,
                                            remainingCap = TVDB_SEARCH_MAX_ADDED - tvdbAddedForWave,
                                            late = false
                                        )
                                    }
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    null
                                }
                                if (outcome == null) {
                                    recordTvdbNotOk(
                                        "timeout",
                                        tvdbQlen,
                                        late = false,
                                        startedAt = tvdbStartedAt
                                    )
                                } else {
                                    tvdbEarlyCards = outcome.cards
                                    tvdbAddedForWave += outcome.cards.size
                                    learnDedupKeys(
                                        TmdbDedupIndex(
                                            ids = outcome.learned.ids,
                                            nameYears = outcome.learned.nameYears
                                        )
                                    )
                                    recordTvdbOk(
                                        read,
                                        outcome,
                                        tvdbQlen,
                                        tvdbStartedAt,
                                        late = false
                                    )
                                }
                            }
                            TvdbSearchRead.Failed -> recordTvdbNotOk(
                                "failed",
                                tvdbQlen,
                                late = false,
                                startedAt = tvdbStartedAt
                            )
                            TvdbSearchRead.Parked -> recordTvdbNotOk(
                                "parked",
                                tvdbQlen,
                                late = false,
                                startedAt = tvdbStartedAt
                            )
                            TvdbSearchRead.NotConfigured -> recordTvdbNotOk(
                                "skipped",
                                tvdbQlen,
                                late = false,
                                startedAt = tvdbStartedAt
                            )
                        }
                    }
                }
                val mergedWithTvdb = if (tvdbEarlyCards.isEmpty()) {
                    mergedTitles
                } else {
                    mergeTvdbCardsRanked(mergedTitles, tvdbEarlyCards, searchTerm.lowercase())
                }
                // Page 1 is simply the first absorb: the publish path every
                // later page takes. Going through it here is what lets the
                // rail keep its cards, its counters and its error in one
                // object instead of page 1 and page N having separate rules.
                // The profile filter's verdict is counted here rather than
                // inside the pager: the pager cannot see the filter, and the
                // hero line must stop promising hits this profile will never be
                // shown (Browse M1).
                val pageOne = titlesForProfile(mergedWithTvdb)
                val dedupForPageOne = dedupIndexFor(
                    moviePage?.items.orEmpty(),
                    tvPage?.items.orEmpty()
                )
                titlesPaging = TitlesPagingState().absorb(
                    TitlesPage(
                        number = 1,
                        merged = pageOne,
                        totalPages = maxOf(moviePage?.totalPages ?: 0, tvPage?.totalPages ?: 0),
                        total = (moviePage?.totalResults ?: 0) + (tvPage?.totalResults ?: 0),
                        profileDropped = mergedWithTvdb.size - pageOne.size,
                        dedupIds = dedupForPageOne.ids,
                        dedupNameYears = dedupForPageOne.nameYears
                    )
                )
                learnDedupKeys(dedupForPageOne)
                // A digitally-filtered page can come back EMPTY while TMDB still
                // has pages behind it - page 1 of an upcoming film is all
                // unreleased titles, which the filter drops - and the rail then
                // showed "No matches found" with released hits one page away
                // and no sentinel to scroll to (spec audit 2026-11-18, Browse
                // H2). Ask the next few pages instead of dead-ending; the cap
                // keeps a query whose whole result set is filtered from walking
                // the service's 500-page ceiling.
                var emptyPageFill = 0
                while (titlesPaging.results.isEmpty() &&
                    titlesPaging.hasMore &&
                    emptyPageFill < EMPTY_PAGE_FILL_LIMIT
                ) {
                    emptyPageFill++
                    val filled = fetchTitlesPage(searchTerm, titlesPaging.nextPage) ?: break
                    titlesPaging = titlesPaging.absorb(filled)
                    learnDedupKeys(filled)
                }
                titlesQuery = searchTerm
                publishTitles()
                // The titles leg closes at the publish, not at the last await:
                // what the viewer waits for is the row, and the merge is part of
                // that wait.
                SearchRunTrace.onTitlesPublished(mergedWithTvdb.size)
                }

                // Let the side rails finish before the all-failed verdict and
                // the cache snapshot, but never before the titles are up.
                sideRails.joinAll()

                if (failedTmdbWaves.get() >= TMDB_WAVE_COUNT) {
                    // The search did not run: say so instead of rendering an
                    // empty result set. The add-on wave is independent and
                    // keeps whatever it found; a viewer with no connection
                    // gets the error card, not "No matches found."
                    _results.value = emptyList()
                    resetSideRailPaging()
                    _actorResults.value = emptyList()
                    _studioResults.value = emptyList()
                    _collectionResults.value = emptyList()
                    _keywordResults.value = emptyList()
                    _searchError.value = SEARCH_UNAVAILABLE
                    resultsQuery = null
                    cancelTvdbLeg()
                    TvdbSearchDiagnostics.record(tvdbQlen, "skipped")
                    return@launch
                }

                // Remember the answer now that every rail is published, so a
                // repeat restores exactly what this search put on screen.
                // Written before the badge resolution below: badges are keyed
                // off profile state and are rebuilt on the way back in.
                if (failedTmdbWaves.get() == 0) {
                    searchCache.put(
                        searchCacheKey(normalized),
                        SearchSnapshot(
                            titles = titlesPaging.results,
                            titlesTotal = titlesPaging.shownTotal,
                            titlesTotalPages = titlesPaging.totalPages,
                            titlesLoadedPage = titlesPaging.loadedPage,
                            actors = _actorResults.value,
                            studios = _studioResults.value,
                            collections = _collectionResults.value,
                            keywords = _keywordResults.value,
                            tmdbDedup = addonDedupIndex
                        )
                    )
                } else {
                    // Partial failure: keep what landed, name the failure, never
                    // cache the incomplete answer as if it were whole.
                    _addonNotice.value = app.getString(
                        com.kennyb1201.kbstream.R.string.search_partial_results
                    )
                }

                // The suggestions row may only quote THIS query's results
                // from here (see [updateSuggestions]).
                resultsQuery = _searchQuery.value.trim().lowercase()

                // Resolve the visible TMDB ids -> IMDB in the background so
                // badges/marks can key off the IMDB id.
                resolveTmdbTitles(_results.value)

                // A TVDB leg still running after the TMDB publish appends at
                // the tail only, inside the same 4 s deadline from wave start.
                if (tvdbDeferred != null && !tvdbDeferred.isCompleted) {
                    launchLateTvdbLeg(
                        deferred = tvdbDeferred,
                        deadlineAt = tvdbDeadlineAt,
                        startedAt = tvdbStartedAt,
                        query = searchTerm,
                        generation = searchGeneration,
                        queryLength = tvdbQlen
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // A superseded search is canceled, not failed: rethrow rather
                // than logging it and blanking the results the newer search is
                // about to fill.
                throw e
            } catch (e: Exception) {
                Log.e("KBStream", "Search failed", e)
                cancelTvdbLeg()
                titlesPaging = TitlesPagingState()
                // A new query (or a dead one) carries no identities: the add-on
                // index is this search's own evidence and must start empty
                // (Browse M2).
                addonDedupIndex = TmdbDedupIndex()
                publishTitlesSummary()
                _results.value = emptyList()
                resetSideRailPaging()
                _actorResults.value = emptyList()
                _studioResults.value = emptyList()
                _collectionResults.value = emptyList()
                _keywordResults.value = emptyList()
                _searchError.value = SEARCH_UNAVAILABLE
            } finally {
                _isLoading.value = false
            }
        }
    }

    /**
     * F2/F3: resolves and vets the TVDB-only additions for one arrival case.
     *
     * Existing TMDB/F12 cards always win. Hits are deduped on positive evidence
     * (remote TMDB id, known IMDb id, or name/alias + year); IMDb-only hits are
     * resolved through the cached TMDB resolver, bounded to the remaining cap;
     * unresolved hits drop. Kids and digital-release filters run before the
     * caller can publish anything, so no unvetted card is ever shown briefly.
     */
    private suspend fun prepareTvdbMerge(
        read: TvdbSearchRead.Ok,
        query: String,
        existing: List<SearchTitleResult>,
        remainingCap: Int,
        late: Boolean
    ): TvdbMergeOutcome {
        if (read.hits.isEmpty() || remainingCap <= 0) {
            return TvdbMergeOutcome(
                cards = emptyList(),
                learned = TmdbDedupIndex(),
                dup = 0,
                kids = 0,
                digital = 0,
                unresolved = 0
            )
        }
        val initialEvidence = buildTvdbDedupeEvidence(
            existing = existing,
            learned = addonDedupIndex,
            resolvedIds = _resolvedIds.value
        )
        // Loop evidence also learns candidate cards so duplicates inside one
        // TVDB response collapse; the outcome only teaches cards that survive
        // the filters (plus every duplicate lesson).
        var loopEvidence = initialEvidence
        var learnedEvidence = initialEvidence
        var dup = 0
        var unresolved = 0
        var resolveAttempts = 0
        val resolved = ArrayList<Pair<TvdbSearchHit, Int>>(remainingCap)
        val hitsByTarget = HashMap<String, TvdbSearchHit>(remainingCap)
        for (hit in read.hits) {
            if (resolved.size >= remainingCap) break
            if (tvdbHitIsDuplicate(hit, hit.tmdbId, loopEvidence)) {
                dup++
                loopEvidence = loopEvidence.learningDuplicate(hit, hit.tmdbId)
                learnedEvidence = learnedEvidence.learningDuplicate(hit, hit.tmdbId)
                continue
            }
            val existingTarget = hit.tmdbId?.takeIf { it > 0 }
            val imdb = hit.imdbId?.trim()?.takeIf { it.startsWith("tt") }
            val target: Int = if (existingTarget != null) {
                existingTarget
            } else {
                if (imdb == null) {
                    unresolved++
                    continue
                }
                if (resolveAttempts >= remainingCap) {
                    unresolved++
                    continue
                }
                resolveAttempts++
                val resolvedTarget = runCatchingCancellable {
                    tmdbRepository.resolveTmdbId(imdb, hit.type)
                }.getOrNull()?.takeIf { it > 0 }
                if (resolvedTarget == null) {
                    unresolved++
                    continue
                }
                resolvedTarget
            }
            if (imdb != null) {
                runCatchingCancellable {
                    tmdbRepository.recordResolution(imdb, target, hit.type)
                }
            }
            if (tvdbHitIsDuplicate(hit, target, loopEvidence)) {
                dup++
                loopEvidence = loopEvidence.learningDuplicate(hit, target)
                learnedEvidence = learnedEvidence.learningDuplicate(hit, target)
                continue
            }
            val preview = tvdbSearchCard(
                query = query,
                hit = hit,
                tmdbId = target,
                order = resolved.size,
                late = false
            )
            loopEvidence = loopEvidence.learningAddedCard(preview, hit)
            resolved += hit to target
            hitsByTarget["${hit.type}:$target"] = hit
        }
        val cards = resolved.mapIndexed { index, (hit, tmdbId) ->
            tvdbSearchCard(
                query = query,
                hit = hit,
                tmdbId = tmdbId,
                order = index,
                late = late
            )
        }
        val kidsAllowed = if (cards.isEmpty()) cards else titlesForProfile(cards)
        val kidsDropped = cards.size - kidsAllowed.size
        val digitalAllowed = if (kidsAllowed.isEmpty()) {
            kidsAllowed
        } else {
            tmdbRepository.filterByHomeAvailabilityById(
                items = kidsAllowed,
                id = { it.id },
                type = { it.type },
                releasedYear = { it.year }
            )
        }
        val digitalDropped = kidsAllowed.size - digitalAllowed.size
        val finalCards = digitalAllowed.take(remainingCap.coerceAtLeast(0))
        var learned = learnedEvidence
        finalCards.forEach { card ->
            val tmdbId = card.id.removePrefix("tmdb:").toIntOrNull()
            val hit = tmdbId?.let { hitsByTarget["${card.type}:$it"] }
            if (hit != null) learned = learned.learningAddedCard(card, hit)
        }
        return TvdbMergeOutcome(
            cards = finalCards,
            learned = TmdbDedupIndex(
                ids = learned.ids,
                nameYears = learned.nameYears
            ),
            dup = dup,
            kids = kidsDropped,
            digital = digitalDropped,
            unresolved = unresolved
        )
    }

    private fun ownsTvdbLeg(query: String, generation: Int): Boolean =
        generation == titlesGeneration && titlesQuery == query

    private fun recordTvdbNotOk(
        outcome: String,
        qlen: Int,
        late: Boolean,
        startedAt: Long?
    ) {
        TvdbSearchDiagnostics.record(
            qlen = qlen,
            outcome = outcome,
            late = late,
            ms = startedAt?.let { SystemClock.elapsedRealtime() - it } ?: 0L
        )
    }

    private fun recordTvdbLegNotOk(
        leg: TvdbLegOutcome?,
        qlen: Int,
        late: Boolean,
        startedAt: Long
    ) {
        val read = leg?.read
        val outcome = when {
            leg == null || leg.timedOut || read == null -> "timeout"
            read is TvdbSearchRead.Failed -> "failed"
            read is TvdbSearchRead.Parked -> "parked"
            else -> "skipped"
        }
        TvdbSearchDiagnostics.record(
            qlen = qlen,
            outcome = outcome,
            late = late,
            ms = leg?.elapsedMs ?: (SystemClock.elapsedRealtime() - startedAt)
        )
    }

    private fun recordTvdbOk(
        read: TvdbSearchRead.Ok,
        outcome: TvdbMergeOutcome,
        qlen: Int,
        startedAt: Long,
        late: Boolean
    ) {
        TvdbSearchDiagnostics.record(
            qlen = qlen,
            outcome = if (read.cached) "cache" else "ok",
            hits = read.hits.size,
            dup = outcome.dup,
            added = outcome.cards.size,
            kids = outcome.kids,
            digital = outcome.digital,
            unresolved = outcome.unresolved,
            late = late,
            ms = SystemClock.elapsedRealtime() - startedAt
        )
    }

    /**
     * Late arrival (after the TMDB publish, before the 4 s deadline): append
     * only at the tail, never reorder existing cards, and drop silently if the
     * query or profile moved on.
     */
    private fun launchLateTvdbLeg(
        deferred: Deferred<TvdbLegOutcome>,
        deadlineAt: Long,
        startedAt: Long,
        query: String,
        generation: Int,
        queryLength: Int
    ) {
        tvdbLateJob?.cancel()
        tvdbLateJob = viewModelScope.launch {
            val waitMs = deadlineAt - SystemClock.elapsedRealtime()
            val leg: TvdbLegOutcome? = if (waitMs <= 0L) {
                null
            } else {
                try {
                    withTimeoutOrNull(waitMs) { deferred.await() }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            if (!ownsTvdbLeg(query, generation)) return@launch
            val read = leg?.read
            if (leg == null || leg.timedOut || read == null) {
                recordTvdbLegNotOk(leg, queryLength, late = true, startedAt = startedAt)
                return@launch
            }
            if (read !is TvdbSearchRead.Ok) {
                recordTvdbLegNotOk(leg, queryLength, late = true, startedAt = startedAt)
                return@launch
            }
            val mergeMs = (deadlineAt - SystemClock.elapsedRealtime()).coerceAtLeast(1L)
            val outcome = try {
                withTimeoutOrNull(mergeMs) {
                    prepareTvdbMerge(
                        read = read,
                        query = query,
                        existing = titlesPaging.results,
                        remainingCap = TVDB_SEARCH_MAX_ADDED - tvdbAddedForWave,
                        late = true
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (!ownsTvdbLeg(query, generation)) return@launch
            if (outcome == null || SystemClock.elapsedRealtime() > deadlineAt) {
                recordTvdbNotOk("timeout", queryLength, late = true, startedAt = startedAt)
                return@launch
            }
            val seen = if (titlesPaging.seenKeys.isEmpty()) {
                titlesPaging.results.mapTo(HashSet(titlesPaging.results.size)) { titleTileKey(it) }
            } else {
                HashSet(titlesPaging.seenKeys)
            }
            val added = outcome.cards.filter { seen.add(titleTileKey(it)) }
            val learnedChanged = outcome.learned.ids.isNotEmpty() ||
                outcome.learned.nameYears.isNotEmpty()
            if (learnedChanged) {
                learnDedupKeys(
                    TmdbDedupIndex(
                        ids = outcome.learned.ids,
                        nameYears = outcome.learned.nameYears
                    )
                )
            }
            if (added.isNotEmpty()) {
                titlesPaging = titlesPaging.copy(
                    results = titlesPaging.results + added,
                    seenKeys = seen
                )
                tvdbAddedForWave += added.size
                publishTitles()
                resolveTmdbTitles(added)
            }
            if ((added.isNotEmpty() || learnedChanged) && ownsTvdbLeg(query, generation)) {
                searchCache.put(
                    searchCacheKey(query),
                    SearchSnapshot(
                        titles = titlesPaging.results,
                        titlesTotal = titlesPaging.shownTotal,
                        titlesTotalPages = titlesPaging.totalPages,
                        titlesLoadedPage = titlesPaging.loadedPage,
                        actors = _actorResults.value,
                        studios = _studioResults.value,
                        collections = _collectionResults.value,
                        keywords = _keywordResults.value,
                        tmdbDedup = addonDedupIndex
                    )
                )
            }
            recordTvdbOk(
                read = read,
                outcome = outcome.copy(cards = added),
                qlen = queryLength,
                startedAt = startedAt,
                late = true
            )
        }
    }

    /**
     * The titles a profile may see from [merged]: everything, unless the profile
     * has a kids ceiling, in which case each title is certification-checked the
     * way the un-paged search checked its (only) page.
     *
     * Applied per page so paging changes nothing about what a profile is
     * allowed to see - it only changes how many pages of it arrive.
     */
    private suspend fun titlesForProfile(
        mergedTitles: List<SearchTitleResult>
    ): List<SearchTitleResult> {
        if (tmdbRepository.kidsMaxAge() == null) return mergedTitles
        val allowed = tmdbRepository.kidsFilterMetas(mergedTitles.map { it.meta }).toSet()
        return mergedTitles.filter { it.meta in allowed }
    }

    /**
     * One page of the Titles rail: both media waves, in parallel, each bounded
     * (spec audit 2026-11-18, Browse H1 / M4).
     *
     * Null means NEITHER wave answered, which the caller reports as a failed
     * page (the cards already on the rail stay and the same page is asked for
     * again). A wave that timed out is null for this purpose, never an empty
     * page - the rail has to tell "nothing matched" from "that request never
     * came back".
     *
     * Parallel because load-more used to await the movie page and then the TV
     * page, so every scroll-to-end cost the SUM of two latencies rather than the
     * slower one - up to a minute of tail spinner on two stalled reads.
     */
    private suspend fun fetchTitlesPage(query: String, page: Int): TitlesPage? {
        suspend fun fetchOnce(tv: Boolean): TmdbTitlePage? =
            withTimeoutOrNull(TMDB_WAVE_TIMEOUT_MS) {
                runCatchingCancellable {
                    if (tv) tmdbRepository.searchTvPage(query, page)
                    else tmdbRepository.searchMoviesPage(query, page)
                }.getOrNull()
            }
        val (moviesPage, showsPage) = coroutineScope {
            val movies = async { fetchOnce(false) ?: fetchOnce(false) }
            val shows = async { fetchOnce(true) ?: fetchOnce(true) }
            movies.await() to shows.await()
        }
        // Both halves must answer before a page is absorbed: one missing half
        // must not advance paging past it or look like a complete page.
        if (moviesPage == null || showsPage == null) return null
        val merged = mergeTitles(
            query = query,
            movies = moviesPage?.items.orEmpty(),
            tv = showsPage?.items.orEmpty(),
            taste = TasteSignals.snapshot(app)
        )
        val forProfile = titlesForProfile(merged)
        val dedup = dedupIndexFor(moviesPage?.items.orEmpty(), showsPage?.items.orEmpty())
        return TitlesPage(
            number = page,
            merged = forProfile,
            totalPages = maxOf(moviesPage?.totalPages ?: 0, showsPage?.totalPages ?: 0),
            total = (moviesPage?.totalResults ?: 0) + (showsPage?.totalResults ?: 0),
            profileDropped = merged.size - forProfile.size,
            dedupIds = dedup.ids,
            dedupNameYears = dedup.nameYears
        )
    }

    /**
     * Publish the rail the paging state describes - cards AND their counters.
     *
     * The published list is the merged, paged list put through the viewer's
     * filter and sort ([visibleTitles]); [titlesPaging] keeps the unfiltered
     * master, which is what paging dedupes against. That split is what lets a
     * filter change re-read the same results instead of asking TMDB again.
     */
    private fun publishTitles() {
        _results.value = visibleTitles()
        publishTitlesSummary()
        // Suggestions refresh when results land, not only on the next
        // keystroke; only the query that produced these results is quoted.
        if (titlesQuery != null) resultsQuery = titlesQuery?.lowercase()
        updateSuggestions(_searchQuery.value)
    }

    /**
     * Rolls a landed page's TMDB keys into the add-on index, then re-checks the
     * add-on rails that are already on screen (spec audit 2026-11-18, Browse M2).
     *
     * The rails are de-duped again rather than rebuilt: gating and enrichment
     * stay as they were, and a rail whose every row turns out to be a duplicate
     * of a page-N hit simply goes, which is the same rule the first pass uses.
     */
    private fun learnDedupKeys(page: TitlesPage) =
        learnDedupKeys(TmdbDedupIndex(ids = page.dedupIds, nameYears = page.dedupNameYears))

    /** The same for an index built before the page object exists. */
    private fun learnDedupKeys(learned: TmdbDedupIndex) {
        if (learned.ids.isEmpty() && learned.nameYears.isEmpty()) return
        addonDedupIndex = TmdbDedupIndex(
            ids = addonDedupIndex.ids + learned.ids,
            nameYears = addonDedupIndex.nameYears + learned.nameYears
        )
        val groups = _addonResultGroups.value
        if (groups.isEmpty()) return
        val trimmed = dedupAddonGroups(groups, addonDedupIndex)
        if (trimmed != groups) _addonResultGroups.value = trimmed
    }

    /** [titlesPaging]'s results as the rail draws them: filtered, then sorted. */
    private fun visibleTitles(): List<SearchTitleResult> = sortTitles(
        filterTitlesByType(titlesPaging.results, _titleTypeFilter.value)
            .let { items ->
                val byYear = queryYearFilter?.let { year ->
                    items.filter { it.year == year }
                } ?: items
                if (_hideWatched.value) {
                    byYear.filterNot { titleIsWatched(it) }
                } else {
                    byYear
                }
            },
        _titleSort.value,
        titlesQuery.orEmpty().lowercase(),
        TasteSignals.snapshot(app)
    )

    private var queryYearFilter: Int? = null

    private fun titleIsWatched(result: SearchTitleResult): Boolean {
        val normalizedType = normalizedType(result.type) ?: return false
        val watchedKeys = _watchedKeys.value
        val tmdbId = result.id.removePrefix("tmdb:").toIntOrNull()
        if (tmdbId != null) {
            _resolvedIds.value[lookupKey(tmdbId, normalizedType)]?.let { imdbId ->
                if (watchedKey(imdbId, normalizedType) in watchedKeys) return true
            }
            return "$normalizedType::${WatchedStatusKeys.tmdbKeyId(tmdbId)}" in watchedKeys
        }
        return watchedKey(result.id, normalizedType) in watchedKeys
    }

    /** Hide/show already-watched titles without re-fetching. */
    fun setHideWatched(hide: Boolean) {
        if (_hideWatched.value == hide) return
        _hideWatched.value = hide
        publishTitles()
        if (visibleTitles().isEmpty() && titlesPaging.hasMore) loadMoreTitles()
    }

    /**
     * Show only movies / only series / everything, without re-fetching.
     *
     * The pages already loaded are unchanged; only the view of them is.
     */
    fun setTitleTypeFilter(filter: TitleTypeFilter) {
        if (_titleTypeFilter.value == filter) return
        _titleTypeFilter.value = filter
        publishTitles()
        // A filter can empty the loaded pages while more exist: pull the
        // next pages until the filter has a card or the rail is exhausted.
        if (visibleTitles().isEmpty() && titlesPaging.hasMore) loadMoreTitles()
    }

    private fun resetSideRailPaging() {
        actorAll = emptyList(); actorPage = 1; actorTotalPages = 1; actorLimit = MAX_PERSON_RESULTS
        studioCompanyAll = emptyList(); studioPage = 1; studioTotalPages = 1
        studioLimit = MAX_STUDIO_RESULTS
        collectionAll = emptyList(); collectionPage = 1; collectionTotalPages = 1
        collectionLimit = MAX_COLLECTION_RESULTS
        keywordAll = emptyList(); keywordPage = 1; keywordTotalPages = 1
        keywordLimit = MAX_KEYWORD_RESULTS
        _actorHasMore.value = false
        _studioHasMore.value = false
        _collectionHasMore.value = false
        _keywordHasMore.value = false
        _actorLoadingMore.value = false
        _studioLoadingMore.value = false
        _collectionLoadingMore.value = false
        _keywordLoadingMore.value = false
        _actorLoadFailed.value = false
        _studioLoadFailed.value = false
        _collectionLoadFailed.value = false
        _keywordLoadFailed.value = false
    }

    private fun publishActors() {
        val visible = actorAll.take(actorLimit)
        _actorResults.value = if (tmdbRepository.kidsMaxAge() == null) {
            visible
        } else {
            visible.map { it.copy(knownFor = emptyList()) }
        }
        _actorHasMore.value = actorAll.size > actorLimit || actorPage < actorTotalPages
    }

    private fun publishStudios() {
        _studioResults.value = mergeStudioHits(
            catalog = networkStudioHits(
                entries = studioCatalogEntries(),
                query = titlesQuery.orEmpty(),
                max = studioLimit
            ),
            companies = studioCompanyAll,
            max = studioLimit
        )
        _studioHasMore.value = studioCompanyAll.size > studioLimit || studioPage < studioTotalPages
    }

    private suspend fun publishCollections() {
        val filtered = if (tmdbRepository.kidsMaxAge() == null) {
            collectionAll
        } else {
            tmdbRepository.kidsFilterCollections(collectionAll)
        }
        _collectionResults.value = filtered.take(collectionLimit)
        _collectionHasMore.value =
            collectionAll.size > collectionLimit || collectionPage < collectionTotalPages
    }

    private suspend fun publishKeywords() {
        val filtered = if (tmdbRepository.kidsMaxAge() == null) {
            keywordAll
        } else {
            tmdbRepository.kidsFilterKeywords(keywordAll)
        }
        _keywordResults.value = filtered.take(keywordLimit)
        _keywordHasMore.value =
            keywordAll.size > keywordLimit || keywordPage < keywordTotalPages
    }

    fun loadMoreActors() {
        val query = titlesQuery ?: return
        if (!_actorHasMore.value || _actorLoadingMore.value) return
        _actorLoadingMore.value = true
        _actorLoadFailed.value = false
        val generation = titlesGeneration
        viewModelScope.launch {
            try {
                if (actorAll.size <= actorLimit && actorPage < actorTotalPages) {
                    val next = actorPage + 1
                    val response = withTimeoutOrNull(TMDB_WAVE_TIMEOUT_MS) {
                        tmdbRepository.searchPersonPageOrNull(query, next)
                    }
                    if (generation != titlesGeneration) return@launch
                    if (response == null) {
                        _actorLoadFailed.value = true
                        return@launch
                    }
                    actorAll = (actorAll + response.results).distinctBy { it.id }
                    actorPage = next
                    actorTotalPages = response.totalPages
                }
                actorLimit += MAX_PERSON_RESULTS
                if (generation == titlesGeneration) {
                    _actorLoadFailed.value = false
                    publishActors()
                }
            } finally {
                if (generation == titlesGeneration) _actorLoadingMore.value = false
            }
        }
    }

    fun loadMoreStudios() {
        val query = titlesQuery ?: return
        if (!_studioHasMore.value || _studioLoadingMore.value) return
        _studioLoadingMore.value = true
        _studioLoadFailed.value = false
        val generation = titlesGeneration
        viewModelScope.launch {
            try {
                if (studioCompanyAll.size <= studioLimit && studioPage < studioTotalPages) {
                    val next = studioPage + 1
                    val response = withTimeoutOrNull(TMDB_WAVE_TIMEOUT_MS) {
                        tmdbRepository.searchCompanyPageOrNull(query, next)
                    }
                    if (generation != titlesGeneration) return@launch
                    if (response == null) {
                        _studioLoadFailed.value = true
                        return@launch
                    }
                    studioCompanyAll = (studioCompanyAll + response.results).distinctBy { it.id }
                    studioPage = next
                    studioTotalPages = response.totalPages
                }
                studioLimit += MAX_STUDIO_RESULTS
                if (generation == titlesGeneration) {
                    _studioLoadFailed.value = false
                    publishStudios()
                }
            } finally {
                if (generation == titlesGeneration) _studioLoadingMore.value = false
            }
        }
    }

    fun loadMoreCollections() {
        val query = titlesQuery ?: return
        if (!_collectionHasMore.value || _collectionLoadingMore.value) return
        _collectionLoadingMore.value = true
        _collectionLoadFailed.value = false
        val generation = titlesGeneration
        viewModelScope.launch {
            try {
                if (collectionAll.size <= collectionLimit && collectionPage < collectionTotalPages) {
                    val next = collectionPage + 1
                    val response = withTimeoutOrNull(TMDB_WAVE_TIMEOUT_MS) {
                        tmdbRepository.searchCollectionPageOrNull(query, next)
                    }
                    if (generation != titlesGeneration) return@launch
                    if (response == null) {
                        _collectionLoadFailed.value = true
                        return@launch
                    }
                    collectionAll = (collectionAll + response.results).distinctBy { it.id }
                    collectionPage = next
                    collectionTotalPages = response.totalPages
                }
                collectionLimit += MAX_COLLECTION_RESULTS
                if (generation == titlesGeneration) {
                    _collectionLoadFailed.value = false
                    publishCollections()
                }
            } finally {
                if (generation == titlesGeneration) _collectionLoadingMore.value = false
            }
        }
    }

    fun loadMoreKeywords() {
        val query = titlesQuery ?: return
        if (!_keywordHasMore.value || _keywordLoadingMore.value) return
        _keywordLoadingMore.value = true
        _keywordLoadFailed.value = false
        val generation = titlesGeneration
        viewModelScope.launch {
            try {
                if (keywordAll.size <= keywordLimit && keywordPage < keywordTotalPages) {
                    val next = keywordPage + 1
                    val response = withTimeoutOrNull(TMDB_WAVE_TIMEOUT_MS) {
                        tmdbRepository.searchKeywordsPageOrNull(query, next)
                    }
                    if (generation != titlesGeneration) return@launch
                    if (response == null) {
                        _keywordLoadFailed.value = true
                        return@launch
                    }
                    keywordAll = (keywordAll + response.results).distinctBy { it.id }
                    keywordPage = next
                    keywordTotalPages = response.totalPages
                }
                keywordLimit += MAX_KEYWORD_RESULTS
                if (generation == titlesGeneration) {
                    _keywordLoadFailed.value = false
                    publishKeywords()
                }
            } finally {
                if (generation == titlesGeneration) _keywordLoadingMore.value = false
            }
        }
    }

    /** Reorder the Titles rail without re-fetching. */
    fun setTitleSort(sort: TitleSort) {
        if (_titleSort.value == sort) return
        _titleSort.value = sort
        publishTitles()
    }

    /**
     * The rail's counters without touching its cards, for the reset at the
     * start of a search: the previous query's titles stay on screen through the
     * debounce exactly as they always did, but they can no longer be quoted as
     * "of N" for the new one.
     */
    private fun publishTitlesSummary() {
        _titlesAvailable.value = titlesPaging.results.size
        // The honour-able total, not the raw TMDB sum (Browse M1).
        _titlesTotal.value = titlesPaging.shownTotal
        _titlesHaveMore.value = titlesPaging.hasMore
        _titlesPageError.value = titlesPaging.error
    }

    /**
     * Ask for the Titles rail's next page.
     *
     * Called when the rail reaches its end (see the two search screens). Idempotent
     * by construction: it answers immediately while a page is in flight, while
     * the first page is still loading, and once the pages are exhausted - so a
     * rail that reports its end on every scroll frame asks once per page.
     *
     * A page that cannot be fetched does NOT end the rail: the page-1 cards
     * stay, [titlesPageError] names what happened, and the next call asks for
     * the same page again (the pager does not advance its counter on failure).
     */
    fun loadMoreTitles() {
        val query = titlesQuery ?: return
        val generation = titlesGeneration
        if (!titlesPaging.hasMore) return
        if (_titlesLoadingMore.value) return
        // Page 1 is still coming: its own wave will fill the rail.
        if (searchJob?.isActive == true) return

        val page = titlesPaging.nextPage
        titlesPaging = titlesPaging.copy(error = null)
        publishTitlesSummary()
        _titlesLoadingMore.value = true

        titlesPageJob = viewModelScope.launch {
            val alreadyShown = titlesPaging.results.size
            try {
                var pulls = 0
                var nextPage = page
                while (true) {
                    // Both waves at once, each bounded (see [fetchTitlesPage]).
                    val pageResult = fetchTitlesPage(query, nextPage)

                    // A superseded query (or a new page already landed) owns the
                    // rail now: dropping this page is the whole point of the token.
                    if (generation != titlesGeneration) return@launch

                    if (pageResult == null) {
                        titlesPaging = titlesPaging.failed(TITLES_PAGE_UNAVAILABLE)
                        publishTitlesSummary()
                        return@launch
                    }

                    titlesPaging = titlesPaging.absorb(pageResult)
                    learnDedupKeys(pageResult)
                    publishTitles()
                    pulls++

                    // A type filter that emptied the loaded pages keeps
                    // pulling, bounded per settle, instead of stopping on a
                    // false "no matches" with more pages still available.
                    if (visibleTitles().isNotEmpty() || !titlesPaging.hasMore ||
                        pulls >= MAX_FILTER_FILL_PULLS
                    ) break
                    nextPage = titlesPaging.nextPage
                }

                // Only what these pages added needs badges/marks resolved; the
                // cards already on screen were resolved when they arrived.
                val added = titlesPaging.results.drop(alreadyShown)
                if (added.isNotEmpty()) {
                    resolveTmdbTitles(added)
                }
            } finally {
                if (generation == titlesGeneration) _titlesLoadingMore.value = false
            }
        }
    }

    /**
     * The Titles rail's own hits as a de-dup index: what an add-on row has to
     * match to be a duplicate of a title the viewer is already looking at.
     *
     * Page 1's hits first, because that is what the first add-on publish needs;
     * every later page extends it (spec audit 2026-11-18, Browse M2), so a title
     * found on page 2 stops being shown twice in an add-on rail as well. It is
     * computed in the background because it is the single piece of the add-on
     * wave that needs the TMDB answers; the add-on probes do not wait for it,
     * and neither does a snapshot's publish path.
     */
    private suspend fun tmdbDedupIndexFor(
        moviesDeferred: Deferred<TmdbTitlePage?>,
        tvDeferred: Deferred<TmdbTitlePage?>
    ): TmdbDedupIndex = dedupIndexFor(
        moviesDeferred.await()?.items.orEmpty(),
        tvDeferred.await()?.items.orEmpty()
    )

    /** The de-dupe keys a set of TMDB hits contributes, split by kind. */
    private fun dedupIndexFor(
        movies: List<TmdbSearchTitleResult>,
        tv: List<TmdbSearchTitleResult>
    ): TmdbDedupIndex {
        return TmdbDedupIndex(
            ids = buildSet {
                movies.forEach { result ->
                    add(TmdbDedupIndex.idKey("movie", "tmdb:${result.id}"))
                }
                tv.forEach { result ->
                    add(TmdbDedupIndex.idKey("series", "tmdb:${result.id}"))
                }
            },
            nameYears = buildSet {
                movies.forEach { result ->
                    TmdbDedupIndex.nameYearKey(
                        type = "movie",
                        name = tmdbResultName("movie", result),
                        year = tmdbResultYear(result)
                    )?.let { key -> add(key) }
                }
                tv.forEach { result ->
                    TmdbDedupIndex.nameYearKey(
                        type = "series",
                        name = tmdbResultName("series", result),
                        year = tmdbResultYear(result)
                    )?.let { key -> add(key) }
                }
            }
        )
    }

    /**
     * Put a cached answer back exactly as the fresh wave left it: the titles
     * through the paging state, so the rail still pages, filters and sorts the
     * same way, then the four name rails.
     *
     * Nothing is re-queried. The titles' master list (not the filtered view) is
     * what the snapshot carries, which is why [publishTitles] can rebuild the
     * rail from it after a filter or sort change exactly as it does live.
     */
    private suspend fun restoreCachedSearch(query: String, snapshot: SearchSnapshot) {
        titlesPaging = titlesPaging.absorb(
            TitlesPage(
                number = snapshot.titlesLoadedPage.coerceAtLeast(1),
                merged = snapshot.titles,
                totalPages = snapshot.titlesTotalPages,
                total = snapshot.titlesTotal
            )
        )
        // The snapshot carries the identities its rail learned, so a repeat
        // starts where the search left off instead of at page 1's set.
        addonDedupIndex = snapshot.tmdbDedup
        titlesQuery = query
        publishTitles()
        _actorResults.value = snapshot.actors
        _studioResults.value = snapshot.studios
        _collectionResults.value = snapshot.collections
        _keywordResults.value = snapshot.keywords
        actorAll = snapshot.actors; actorPage = 1; actorTotalPages = 1
        studioCompanyAll = emptyList(); studioPage = 1; studioTotalPages = 1
        collectionAll = snapshot.collections; collectionPage = 1; collectionTotalPages = 1
        keywordAll = snapshot.keywords; keywordPage = 1; keywordTotalPages = 1
        _actorHasMore.value = false
        _studioHasMore.value = false
        _collectionHasMore.value = false
        _keywordHasMore.value = false
        _actorLoadingMore.value = false
        _studioLoadingMore.value = false
        _collectionLoadingMore.value = false
        _keywordLoadingMore.value = false
        _actorLoadFailed.value = false
        _studioLoadFailed.value = false
        _collectionLoadFailed.value = false
        _keywordLoadFailed.value = false
        resultsQuery = query.lowercase()
        _isLoading.value = false
        // Badges and marks are profile state, not search results: resolve them
        // again from the ids the cached titles carry (disk+memory cached, so
        // this is not a fresh round of TMDB work).
        resolveTmdbTitles(_results.value)
    }

    /**
     * Second wave of a search: query every catalog add-on (AIOMetadata's AI /
     * meta catalogs, BingeCat lists, Cinemeta, ...) via the standard Stremio
     * search endpoint and publish the hits grouped by add-on so the search
     * screen can show them as their own labeled rails. Runs after — and
     * never delays — the TMDB wave.
     */
    private fun launchAddonSearch(
        query: String,
        tmdbDedupDeferred: Deferred<TmdbDedupIndex>,
        forceRefresh: Boolean = false
    ) {
        invalidateAddonSearch()
        // Two-character floor before any add-on probe; the TMDB leg stays
        // unchanged and still runs on one character.
        if (query.trim().length < 2) {
            _addonsLoading.value = false
            return
        }
        // Cached repeats stop re-firing the full add-on wave; manual refresh
        // bypasses the cache.
        if (!forceRefresh) {
            val cachedAddons = addonCache.get(searchCacheKey(query))
            if (cachedAddons != null) {
                _addonResultGroups.value = cachedAddons
                preloadWatchedKeysFor(
                    watchedMarkerPreload(cachedAddons.flatMap { it.results }.map { it.meta })
                )
                _addonsLoading.value = false
                return
            }
        }
        // A new wave has not failed at anything yet (Browse L1).
        _addonNotice.value = null
        val generation = addonSearchGeneration
        // Kids Mode no longer suppresses the add-on rails. They run on every
        // profile and are vetted per result against the ceiling before
        // publishing (see publishedGroups below) — the same treatment the TMDB
        // title wave gets. A third-party catalog's own metadata carries no
        // certification, so the check resolves each result's id through the
        // shared detail cache; the known-unknown rule is the one
        // kidsFilterMetas owns (fail closed under G/PG, open under PG-13).
        _addonsLoading.value = true
        addonSearchJob = viewModelScope.launch {
            // The add-on probes start immediately: they used to wait for BOTH
            // TMDB searches to finish before firing a single request, adding
            // ~0.5-1s to every add-on rail. Nothing on the publish path waits
            // for the de-dupe index either - it arrives as a deferred and is
            // awaited once, on the consolidated republish (see
            // [publishAddonSnapshot]).
            val groups =
                try {
                    searchAddonCatalogs(query, generation)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("KBStream", "Add-on search failed", e)
                    emptyList()
                }

            // Add-on catalogs often omit releaseInfo/imdbRating on their
            // preview metas (AIOStreams movies frequently ship neither), so
            // the year/rating captions never render even with the toggles
            // on. Publish the raw rails FIRST — enrichment used to gate the
            // whole section behind up to hundreds of TMDB lookups, which
            // made add-on rails feel slower than the TMDB ones — then fill
            // the gaps from TMDB (disk+memory cached, keyed by the IMDB id
            // these results already carry) and republish when done.
            // The app-wide digital-release filter hides add-on hits whose movie
            // has no home release yet, matching the TMDB search rails (which
            // filter in searchMovies) and Home, so the two halves of a search
            // agree. A group the filter empties is dropped rather than left as a
            // titleless rail.
            //
            // Each rail already went through it as it was published (F2); the
            // consolidated publish runs it again so the FINAL state is filtered
            // even for a rail whose lookups resolved to nothing after it landed
            // (the lookups are disk+memory cached, so the second pass is cheap).
            //
            // Before it: the one TMDB name+year de-dupe of the whole wave (F1).
            // The snapshots published without it, so the index is only awaited
            // here, once, on the copy that becomes the final state — a TMDB wave
            // that never answers leaves the snapshots standing rather than an
            // empty section.
            val visibleGroups = withHomeAvailability(
                dedupAddonGroups(groups, tmdbDedupDeferred.await())
            )

            // A newer search already owns the rails: drop this wave rather
            // than republish the superseded query's hits (LS-P2-2). Checked
            // before the ceiling lookups below so a superseded wave never
            // spends them.
            if (generation != addonSearchGeneration) return@launch

            // Kids Mode vets the rails instead of hiding them. Off a kids
            // profile this is the same list it always was.
            val publishedGroups = withKidsCeiling(visibleGroups)
            _addonResultGroups.value = publishedGroups
            addonCache.put(searchCacheKey(query), publishedGroups)
            // The add-on leg closes here (spec 2026-11-15, search speedup F1):
            // this is the publish the viewer sees, and the separate path is why
            // titles and add-ons have a leg each.
            SearchRunTrace.onAddonsPublished(
                publishedGroups.size
            )
            // Add-on results carry tmdb:/tvdb:/anime/IMDb ids: preload every
            // flavor so badges paint like every other screen.
            preloadWatchedKeysFor(
                watchedMarkerPreload(
                    publishedGroups.flatMap { it.results }.map { it.meta }
                )
            )

            try {
                // Bounded (Browse L2): a stalled enrichment leaves the published
                // rails exactly as they are rather than never resolving.
                val enriched = withTimeoutOrNull(ADDON_ENRICH_TIMEOUT_MS) {
                    enrichAddonGroups(publishedGroups)
                } ?: publishedGroups
                if (generation == addonSearchGeneration && enriched != publishedGroups) {
                    // DE-DUPE AGAIN, on the enriched rows (spec audit 2026-11-18,
                    // Browse M3). The first pass runs before enrichment because
                    // it is what the first paint needs, and an add-on row that
                    // shipped without a year cannot be proven a duplicate of a
                    // TMDB title at that point - the year IS the proof
                    // (AddonPublish's own note). So a search showed the same
                    // film twice, once in the Titles rail and once in an add-on
                    // rail, and the second publish then made it permanent. The
                    // index is already built and awaiting it again is free.
                    // Page 1's keys plus every page that has landed since (Browse
                    // M2): re-deduping against page 1 alone would put a row back
                    // that a later page had just proven a duplicate.
                    val pageOneKeys = tmdbDedupDeferred.await()
                    _addonResultGroups.value = dedupAddonGroups(
                        enriched,
                        TmdbDedupIndex(
                            ids = pageOneKeys.ids + addonDedupIndex.ids,
                            nameYears = pageOneKeys.nameYears + addonDedupIndex.nameYears
                        )
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("KBStream", "Add-on enrichment failed", e)
            }
        }.also { job ->
            job.invokeOnCompletion {
                if (generation == addonSearchGeneration) {
                    _addonsLoading.value = false
                    if (searchJob?.isActive != true) _isLoading.value = false
                }
            }
        }
    }

    /**
     * Apply the active profile's kids ceiling to add-on rails before they are
     * published: every result is checked against the ceiling and a rail left
     * with nothing is dropped rather than rendered as a titleless
     * "AIOMetadata" group. Off a kids profile [groups] is returned unchanged,
     * so the adult path is byte-for-byte what it always was.
     *
     * A third-party catalog's own metadata carries no certification, so the
     * check resolves each result's id through the shared detail cache
     * (`kidsFilterMetas`) — the same call the TMDB title wave makes, so a
     * repeat search is cheap. There are two publish paths (the per-rail
     * snapshot and the consolidated wave) and BOTH go through here: an
     * intermediate snapshot that skipped the ceiling would put unvetted rails
     * on a kids profile for as long as the slower catalogs take to answer.
     */
    private suspend fun withKidsCeiling(
        groups: List<AddonResultGroup>
    ): List<AddonResultGroup> {
        if (groups.isEmpty() || tmdbRepository.kidsMaxAge() == null) return groups
        return groups.mapNotNull { group ->
            val allowedMetas = tmdbRepository.kidsFilterMetas(
                group.results.map { it.meta }
            ).toSet()
            vetAddonGroup(group, allowedMetas)
        }
    }

    /**
     * Drop the results whose movie has no home release yet, and the rail itself
     * when that empties it — the same rule the consolidated path applies, so a
     * snapshot can never show an un-released movie even briefly (F2).
     *
     * [TmdbRepository.filterByHomeAvailabilityById] is disk+memory cached and
     * gates itself on the Digital Release setting, so this is the one call both
     * publish paths make per group; series pass through untouched.
     */
    private suspend fun withHomeAvailability(
        groups: List<AddonResultGroup>
    ): List<AddonResultGroup> = dropEmptyAddonGroups(
        groups.map { group ->
            group.copy(
                results = tmdbRepository.filterByHomeAvailabilityById(
                    items = group.results,
                    id = { result -> result.meta.id },
                    type = { result -> result.type },
                    // SearchTitleResult already carries the catalog's year, so
                    // most movies can be answered by the free "released before
                    // this year" gate instead of a verdict lookup per item.
                    releasedYear = { result -> result.year }
                )
            )
        }
    )

    /**
     * Fill missing year/rating display data on add-on search results from
     * the TMDB detail cache. Only metas with a blank releaseInfo or missing
     * rating trigger a lookup; hits come back as new group copies so the
     * rails recompose. Lookups are capped so a broad query never floods the
     * TMDB API, and failures leave the result untouched.
     */
    private suspend fun enrichAddonGroups(
        groups: List<AddonResultGroup>
    ): List<AddonResultGroup> = coroutineScope {
        val jobs = groups.mapIndexed { groupIndex, group ->
            async {
                val results = group.results
                // Collect which indices actually need enrichment.
                val needed = results.withIndex()
                    .filter { (_, r) ->
                        r.year == null || r.rating == null
                    }
                    .take(MAX_ENRICH_PER_GROUP)
                if (needed.isEmpty()) return@async groupIndex to group

                val enriched = results.toMutableList()
                needed.forEach { (index, result) ->
                    // ANY id flavour reaches TMDB here, not just "tt...":
                    // fetchEnrichedMetaCached resolves a raw Stremio id (imdb,
                    // tmdb:, tvdb:, bare numeric). The guard used to drop the
                    // others, so a catalog keyed by TMDB or TVDB ids never got
                    // its year/rating filled and its tiles stayed bare.
                    val rawId = result.meta.id.takeIf { it.isNotBlank() }
                        ?: return@forEach
                    val type = normalizedType(result.type) ?: return@forEach
                    val detail = runCatchingCancellable {
                        tmdbRepository.fetchEnrichedMetaCached(rawId, type)
                    }.getOrNull() ?: return@forEach
                    // releaseYear() rather than the raw release_date: it
                    // prefers the date the audience knows the title by (the US
                    // release_dates entry) and falls back through the plain
                    // release/first-air date, which is the same rule the year
                    // captions elsewhere read.
                    val year = result.year
                        ?: detail.releaseYear()?.toIntOrNull()
                    val rating = result.rating
                        ?: detail.voteAverage?.takeIf { it > 0.0 }
                    if (year != result.year || rating != result.rating) {
                        enriched[index] = result.copy(year = year, rating = rating)
                    }
                }
                groupIndex to group.copy(results = enriched)
            }
        }
        jobs.awaitAll().sortedBy { (index, _) -> index }
            .map { (_, group) -> group }
    }

    private suspend fun searchAddonCatalogs(
        query: String,
        generation: Int
    ): List<AddonResultGroup> = coroutineScope {
        val addons = addonManager.getEnabledAddons()

        // Every installed add-on is probed in parallel, and each RAIL is
        // published the moment its catalog answers (install order preserved
        // via indexed slots) instead of waiting for the slowest one — or even
        // for the slowest catalog of its own add-on. A slow AI add-on
        // therefore delays only its own rails, never the whole section.
        // MAX_ADDON_GROUPS still caps the total, and
        // MAX_ADDON_GROUPS_PER_ADDON stops a catalog-heavy add-on from
        // crowding the others out of the cap.
        //
        // Nothing here awaits the TMDB de-dupe index any more: that index
        // needs both TMDB search waves, and waiting on it was what held a fast
        // add-on's rails behind a stalled TMDB request (F1). The snapshot uses
        // only the `seen` set, which is local to the add-on and free; the
        // name+year de-dupe is applied once, on the consolidated republish.
        val slots = AtomicReferenceArray<List<AddonResultGroup>>(addons.size)
        // Add-ons that answered nothing because their requests were cut (Browse
        // L1). An add-on with no MATCHES is not one of these: only a probe that
        // timed out, with zero rails to show for it, is a silence worth naming.
        val silent = AtomicInteger(0)
        // Catalogs the probe cap never asked (Browse L3). Counted, not ignored:
        // a rail that was never probed is indistinguishable from one that found
        // nothing, and the cap is small enough (12) that a catalog-heavy
        // add-on's tail is dropped on every search.
        val dropped = AtomicInteger(0)

        addons.mapIndexed { index, addon ->
            launch {
                val startedAt = SystemClock.elapsedRealtime()
                val timedOut = AtomicInteger(0)
                var produced = 0
                try {
                    collectAddonSearchGroup(
                        addon,
                        query,
                        onTimeout = { timedOut.incrementAndGet() },
                        onDropped = { dropped.addAndGet(it) }
                    ) { group ->
                        produced++
                        publishAddonSnapshot(index, group, slots, generation)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // One bad add-on must not take the other rails down; the
                    // rails it already published stay published.
                } finally {
                    // F4: what this add-on cost, and how many of its requests
                    // the cap cut. Only the wave that still owns the rails
                    // reports - a superseded one is not the paste's search.
                    if (generation == addonSearchGeneration) {
                        SearchRunTrace.onAddonProbed(
                            name = addon.displayName,
                            ms = SystemClock.elapsedRealtime() - startedAt,
                            timedOut = timedOut.get()
                        )
                        if (produced == 0 && timedOut.get() > 0) silent.incrementAndGet()
                    }
                }
            }
        }.joinAll()

        val finished = dedupAcrossAddonGroups(
            coalesceAddonGroups(
                interleaveAddonGroups(
                    (0 until slots.length()).map { slots.get(it).orEmpty() }
                )
            )
        ).take(MAX_ADDON_GROUPS)
        if (generation == addonSearchGeneration && (silent.get() > 0 || dropped.get() > 0)) {
            _addonNotice.value = addonSilenceNotice(silent.get(), dropped.get())
        }
        return@coroutineScope finished
    }

    /** BingeCat generic search is declined; its rails and Library stay intact. */
    private fun isExcludedFromGenericSearch(addon: InstalledAddon): Boolean {
        val identity = listOf(addon.id, addon.manifestUrl, addon.name, addon.displayName)
        return identity.any { it.lowercase().contains("bingecat") }
    }

    /**
     * Add one finished rail to [index]'s slot and, while this wave still owns
     * the rails, republish the snapshot of everything that has answered so far.
     *
     * The rail arrives ALREADY through the digital-release filter (see
     * [collectAddonSearchGroup]), so the snapshot is the finished, visible set
     * and the filter's lookups are not repeated for rails that are already on
     * screen (F2). The snapshot is an earlier publish of the same groups the
     * consolidated wave finishes with, never a different list (F3).
     */
    private suspend fun publishAddonSnapshot(
        index: Int,
        group: AddonResultGroup,
        slots: AtomicReferenceArray<List<AddonResultGroup>>,
        generation: Int
    ) {
        val current = slots.get(index).orEmpty()
        // The per-add-on cap, applied as rails arrive rather than at the end:
        // once an add-on is full, its later catalogs are not published either.
        if (current.size >= MAX_ADDON_GROUPS_PER_ADDON) return
        slots.set(index, current + group)

        // A newer search already owns the rails: drop this snapshot rather than
        // republish the superseded query's hits (LS-P2-2).
        if (generation != addonSearchGeneration) return

        val snapshot = dedupAcrossAddonGroups(
            coalesceAddonGroups(
                interleaveAddonGroups(
                    (0 until slots.length()).map { slots.get(it).orEmpty() }
                )
            )
        ).take(MAX_ADDON_GROUPS)
        if (snapshot.isEmpty()) return

        // Vetted too: this is a real publish, and on a kids profile an
        // unvetted intermediate snapshot would show adult hits until the
        // consolidated wave replaced them. Recheck generation after the
        // suspend so an older wave can never overwrite a newer query.
        val vetted = withKidsCeiling(snapshot)
        if (generation == addonSearchGeneration) {
            _addonResultGroups.value = vetted
            // Snapshot rails paint badges on first paint, not only after the
            // consolidated publish finishes.
            preloadWatchedKeysFor(
                watchedMarkerPreload(vetted.flatMap { it.results }.map { it.meta })
            )
        }
    }

    /**
     * Retire the running add-on search (LS-P2-2). Cancelling the job is not
     * enough on its own: a child that has already been resumed runs its
     * remaining non-suspending statements before it observes the cancel, so an
     * eager per-add-on snapshot could still land after [search] cleared the
     * rails. Bumping the generation makes every pending publish stale, so those
     * writes are dropped instead of showing the previous query's results.
     */
    private fun invalidateAddonSearch() {
        addonSearchGeneration += 1
        addonSearchJob?.cancel()
    }

    /**
     * Merge rails that share one identity — the (add-on, rail label, catalog
     * type) triple the search screen keys each rail by. Two catalogs of the
     * same add-on can carry the same label and type, and an identity-keyed
     * LazyColumn throws on a duplicate key, so their hits are concatenated
     * into a single rail (first-seen order, de-duped by type:id) rather than
     * left as two items the screen cannot tell apart (LS-P2-3).
     */
    private fun coalesceAddonGroups(
        groups: List<AddonResultGroup>
    ): List<AddonResultGroup> {
        if (groups.size < 2) return groups
        val merged = LinkedHashMap<String, AddonResultGroup>()
        groups.forEach { group ->
            val id = addonRailIdentity(group.addonName, group.railLabel, group.catalogType)
            val existing = merged[id]
            merged[id] = if (existing == null) {
                group
            } else {
                existing.copy(
                    results = (existing.results + group.results)
                        .distinctBy { "${it.type}:${it.id}" }
                )
            }
        }
        return merged.values.toList()
    }

    /**
     * Query one add-on for [query] and build its result rail(s).
     * The /search endpoint is probed first for addons declaring the search
     * resource; when it comes back empty (AIOMetadata, addons that don't
     * serve type "*"), every searchable catalog is probed separately so
     * rails like "AI Search" always render. Returns an empty list when the
     * add-on yields no rails so it drops out just like the old loop's
     * `continue`.
     *
     * Every rail is handed to [onGroup] the moment it is finished, so the
     * caller can publish it before this add-on's slower catalogs answer. No
     * TMDB input is needed to finish a rail: the de-dupe that needs the index
     * (F1) is not applied here at all.
     */
    private suspend fun collectAddonSearchGroup(
        addon: InstalledAddon,
        query: String,
        onTimeout: () -> Unit,
        onDropped: (Int) -> Unit = {},
        onGroup: suspend (AddonResultGroup) -> Unit
    ): List<AddonResultGroup> = coroutineScope {
        // BingeCat search stays declined: never probe it generically, while
        // its rails, Library and calendar keep working unchanged.
        if (isExcludedFromGenericSearch(addon)) {
            return@coroutineScope emptyList<AddonResultGroup>()
        }
        val groups = mutableListOf<AddonResultGroup>()
        val baseUrl =
            addon.manifestUrl.removeSuffix("/manifest.json")

        // Finish one rail: through the digital-release filter first (F2), so no
        // publish — snapshot or consolidated — can show an un-released movie,
        // and dropped entirely when that filter empties it. The cap applies as
        // rails arrive, not at the end.
        suspend fun emit(group: AddonResultGroup) {
            if (groups.size >= MAX_ADDON_GROUPS_PER_ADDON) return
            val visible = withHomeAvailability(listOf(group)).firstOrNull() ?: return
            groups += visible
            onGroup(visible)
        }

        val collected = mutableListOf<MetaPreview>()

        // Standard search resource (Cinemeta, ...): probe /search for movie
        // and series separately. Some add-ons declare the resource without a
        // working type "*" endpoint; probing both types inside one shared cap
        // keeps the standard rail alive when /search works, and still falls
        // through to the catalog probe when neither answers.
        if (addon.resources.contains("search")) {
            try {
                collected += withTimeoutOrNull(SEARCH_ADDON_REQUEST_TIMEOUT_MS) {
                    coroutineScope {
                        val movie = async {
                            runCatchingCancellable {
                                repository.search(baseUrl, "movie", query)
                            }.getOrDefault(emptyList())
                        }
                        val series = async {
                            runCatchingCancellable {
                                repository.search(baseUrl, "series", query)
                            }.getOrDefault(emptyList())
                        }
                        movie.await() + series.await()
                    }
                } ?: run {
                    onTimeout()
                    emptyList()
                }
            } catch (_: Exception) {
            }
        }

        // The catalog probe runs when /search answered NOTHING - and always for
        // the add-on's search-STYLE catalogs (spec audit 2026-11-18, Browse L3).
        //
        // The old rule was all-or-nothing: a non-empty `/search` answer returned
        // early, so an add-on that serves both (AIOMetadata does) never rendered
        // its distinct per-catalog rails - "AI Search", People, Collections -
        // however well `/search` answered. Those catalogs are semantically
        // different questions about the same query, so they are asked either
        // way; the add-on's REGULAR catalogs are still only probed when
        // `/search` came back empty, because they would just repeat it.
        run {
            // Catalog-only addons (AIOMetadata, BingeCat, ...) implement
            // search through the catalog endpoint's `search=` extra — the
            // same endpoint the Discover rails use. AIOMetadata exposes
            // every enabled search as its own catalog (Movies, Series,
            // AI Search, People, Collections), so probe each catalog
            // separately and keep one rail per catalog instead of
            // merging everything into a single undifferentiated rail.
            // AI/search catalogs (AIOMetadata "AI Search", People/Collections
            // searches) are probed FIRST so they can never be pushed out of the probe cap by
            // the regular movie/series catalogs, and their results are
            // exempt from the cross-rail dedup below — overlapping
            // titles is expected there, and an emptied rail is exactly
            // the "my AI search rail disappeared" bug.
            // Batch C2: probe only catalogs whose manifest declares a search
            // extra. A catalog with no declaration receives zero search calls.
            val candidates = addon.catalogs
                .filter { it.hasSearchExtra }
                .partition { it.isSearchStyleCatalog() }
                .let { (searchStyle, regular) ->
                    // /search answered: only the search-style catalogs are
                    // still worth asking (see the note above). Empty: every
                    // catalog, search-style first.
                    if (collected.isEmpty()) searchStyle + regular else searchStyle
                }
            val searchableCatalogs = candidates.take(MAX_ADDON_CATALOG_PROBES)
            // Name the tail the cap just cut (Browse L3): a rail nobody asked
            // for is not "no matches".
            if (candidates.size > searchableCatalogs.size) {
                onDropped(candidates.size - searchableCatalogs.size)
            }

            if (searchableCatalogs.isNotEmpty()) {
                // Probed in parallel, consumed in catalog order: `seen` is a
                // cross-rail de-dupe, so a rail has to be built in the order it
                // will be shown — but each one is published as soon as it is
                // its turn AND has answered, so a slow catalog only holds back
                // the rails listed after it.
                val probes = searchableCatalogs.map { catalog ->
                    async {
                        // F1/F3: the catalog path gets the SAME per-request
                        // cap as the /search probe. A cut request answers
                        // empty (F2): its own rail is the only thing lost,
                        // the sibling catalogs and the other add-ons still
                        // probe, and the rails already published stay.
                        val answer = runCatchingCancellable {
                            withTimeoutOrNull(SEARCH_ADDON_REQUEST_TIMEOUT_MS) {
                                repository.searchCatalog(
                                    baseUrl,
                                    catalog.type,
                                    catalog.id,
                                    query
                                )
                            }
                        }
                        // Only a cut request is a timeout: a thrown request is
                        // already counted by its empty rails, not here.
                        if (answer.isSuccess && answer.getOrNull() == null) onTimeout()
                        catalog to answer.getOrNull().orEmpty()
                    }
                }

                // Regular catalogs: a title found by an earlier regular rail is
                // not repeated in the same addon's later ones. This is the ONLY
                // de-dupe a snapshot gets — it needs no TMDB, which is what
                // lets a rail publish while the TMDB wave is still stalled (F1).
                // The TMDB name+year de-dupe is applied to this same group on
                // the consolidated publish, once the index has landed (F3).
                val seen = mutableSetOf<String>()
                for (probe in probes) {
                    val (catalog, hits) = probe.await()
                    val searchStyle = catalog.isSearchStyleCatalog()
                    // A search that returns the SAME list as the catalog's
                    // unfiltered browse view means the catalog ignored the
                    // query — e.g. AIOStreams "Top 10" lists always echo
                    // their ranking regardless of the search term. Those
                    // hits are noise, not search matches, so the rail is
                    // dropped.
                    if (!searchStyle && catalogIgnoredQuery(baseUrl, catalog, hits)) continue
                    // Materialized BEFORE the cap so the rail can count what it
                    // left out (Browse M5). The cap is a display limit, not a
                    // search limit: the add-on offered these hits and the rail
                    // simply cannot draw them all.
                    val candidates = hits
                        .asSequence()
                        .distinctBy { "${it.type}:${it.id}" }
                        .filter { meta ->
                            // Search-style rails never enter or consult the
                            // dedup set: they must always render.
                            searchStyle || seen.add("${meta.type}:${meta.id}")
                        }
                        .map { meta ->
                            SearchTitleResult(
                                id = meta.id,
                                type = meta.type,
                                name = meta.name,
                                poster = meta.poster,
                                year = meta.yearOrNull,
                                rating = meta.imdbRating?.toDoubleOrNull()
                                    ?.takeIf { it > 0.0 },
                                meta = meta
                            )
                        }
                        .toList()
                    val items = candidates.take(MAX_ADDON_CATALOG_RESULTS)
                    if (items.isEmpty()) continue
                    emit(
                        AddonResultGroup(
                            addonName = addon.displayName,
                            railLabel = catalog.railLabel(addon.displayName),
                            results = items,
                            catalogType = catalog.type,
                            // Carries the exemption to the consolidated
                            // publish, which is where the TMDB de-dupe now runs.
                            searchStyle = searchStyle,
                            hiddenByCap = candidates.size - items.size
                        )
                    )
                }
            }

        }

        val candidates =
            collected
                .distinctBy { "${it.type}:${it.id}" }
                .map { meta ->
                    SearchTitleResult(
                        id = meta.id,
                        type = meta.type,
                        name = meta.name,
                        poster = meta.poster,
                        year = meta.yearOrNull,
                        rating = meta.imdbRating?.toDoubleOrNull()
                            ?.takeIf { it > 0.0 },
                        meta = meta
                    )
                }
        val addonItems = candidates.take(MAX_ADDON_RESULTS_PER_ADDON)

        if (addonItems.isEmpty()) return@coroutineScope emptyList<AddonResultGroup>()

        emit(
            AddonResultGroup(
                // Standard search mixes movies + series in one rail.
                addonName = addon.displayName,
                railLabel = "All",
                results = addonItems,
                // The cap is a display limit, and the title says so (Browse M5).
                hiddenByCap = candidates.size - addonItems.size,
                catalogType = null
            )
        )

        return@coroutineScope groups
    }

    /**
     * Verdicts for the ignored-query guard below, keyed per catalog, so the
     * probe runs at most once per session.
     *
     * The guard asks whether a catalog answers every request with its own
     * browse list (Top-10/ranking lists): if a catalog's "search" response is
     * just the head of its unfiltered response, the query was ignored and the
     * rail is noise (the comparison itself is [catalogEchoesItsBrowseList]).
     *
     * Two things keep a cached verdict honest. The unfiltered page is fetched
     * live, because the search page it is compared against is a live call and
     * a rank list that rotated since a snapshot was written would read as a
     * page that honoured the query. And only a real answer is cached: a
     * dropped request is not evidence that the query was honoured, and
     * caching that would show the rail for the rest of the session.
     */
    private val ignoredQueryCache =
        mutableMapOf<String, Boolean>()

    /** True when [catalog] answered the current query with its own browse list. */
    private suspend fun catalogIgnoredQuery(
        baseUrl: String,
        catalog: ManifestCatalog,
        hits: List<MetaPreview>
    ): Boolean {
        // Echo detection is widened past rank-style names: a non-rank catalog
        // that ignores the query and returns its browse head is still noise.
        // It only costs one capped probe, and only when hits are large enough
        // to be an echo at all.
        if (hits.size < CATALOG_ECHO_MIN_HITS) return false
        val key = "${baseUrl}|${catalog.type}:${catalog.id}"
        synchronized(ignoredQueryCache) {
            ignoredQueryCache[key]?.let { return it }
        }
        val unfiltered = runCatchingCancellable {
            // Capped like every other request in the add-on wave (F1): this
            // probe holds the add-on's rail loop until it answers, so an
            // uncapped browse fetch could still hold the wave past 8s even
            // with every search probe capped.
            withTimeoutOrNull(SEARCH_ADDON_REQUEST_TIMEOUT_MS) {
                repository.getCatalog(
                    baseUrl = baseUrl,
                    type = catalog.type,
                    catalogId = catalog.id,
                    // Live, like the search page above it. A stale snapshot of
                    // a ranking that has since rotated differs by an entry and
                    // looks like a page that honoured the query - which is how
                    // a Top Ten rail kept publishing under the generic label.
                    forceRefresh = true
                )
            }
        }.getOrNull()
        // No answer is no verdict: return unignored now and re-probe on the
        // next search rather than pinning the rail on for the session off one
        // dropped request.
        if (unfiltered == null) return false
        val ignored = catalogEchoesItsBrowseList(unfiltered, hits)
        synchronized(ignoredQueryCache) {
            ignoredQueryCache[key] = ignored
        }
        return ignored
    }

    /** The display name of a TMDB hit, in the same precedence mergeTitles uses. */
    private fun tmdbResultName(
        type: String,
        result: TmdbSearchTitleResult
    ): String =
        if (type == "movie") {
            result.title?.takeIf { it.isNotBlank() }
                ?: result.name?.takeIf { it.isNotBlank() }
                ?: "Untitled"
        } else {
            result.name?.takeIf { it.isNotBlank() }
                ?: result.title?.takeIf { it.isNotBlank() }
                ?: "Untitled"
        }

    /** The year a TMDB hit is displayed with, or null when TMDB has no date. */
    private fun tmdbResultYear(result: TmdbSearchTitleResult): Int? =
        (result.releaseDate ?: result.firstAirDate)
            ?.take(4)
            ?.toIntOrNull()

    /*
     * Merge TMDB movie + series results into one ranked title list, sorted
     * by match quality, then newest first, then the viewer's taste (see
     * [searchTitleOrder]). Add-on/AI results are published separately (see
     * launchAddonSearch) so they keep their source label - and their catalog
     * order, deliberately: reordering a catalog rail by taste would defeat the
     * echo guard's exact-list comparison, which is what keeps an echoing "Top
     * Ten" rail out of search.
     */
    private fun mergeTitles(
        query: String,
        movies: List<TmdbSearchTitleResult>,
        tv: List<TmdbSearchTitleResult>,
        taste: TasteSignals.Snapshot = TasteSignals.Snapshot()
    ): List<SearchTitleResult> {

        val lowerQuery = query.trim().lowercase()

        fun tmdbItem(
            result: TmdbSearchTitleResult,
            type: String,
            displayName: String
        ): SearchTitleResult {
            val id = "tmdb:${result.id}"
            val poster =
                result.posterPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { TmdbRepository.POSTER_BASE + it }
            return SearchTitleResult(
                id = id,
                type = type,
                name = displayName,
                poster = poster,
                year = (
                    result.releaseDate
                        ?: result.firstAirDate
                    )?.take(4)?.toIntOrNull(),
                rating = result.voteAverage?.takeIf { it > 0.0 },
                popularity = result.popularity,
                voteCount = result.voteCount,
                originalTitle = result.originalTitle ?: result.originalName,
                meta = MetaPreview(
                    id = id,
                    type = type,
                    name = displayName,
                    poster = poster
                )
            )
        }

        val tmdbItems = buildList {
            movies.forEach { result ->
                val name =
                    result.title?.takeIf { it.isNotBlank() }
                        ?: result.name?.takeIf { it.isNotBlank() }
                        ?: "Untitled"
                add(tmdbItem(result, "movie", name))
            }
            tv.forEach { result ->
                val name =
                    result.name?.takeIf { it.isNotBlank() }
                        ?: result.title?.takeIf { it.isNotBlank() }
                        ?: "Untitled"
                add(tmdbItem(result, "series", name))
            }
        }

        return tmdbItems.sortedWith(searchTitleOrder(lowerQuery, taste))
    }

    // ------------------------------------------------------------------
    // Keyboard suggestions
    // ------------------------------------------------------------------

    private val _suggestions =
        MutableStateFlow<List<String>>(emptyList())

    val suggestions: StateFlow<List<String>> =
        _suggestions.asStateFlow()

    /**
     * Suggestion chips under the query field, best-first: recent searches
     * completing the prefix, then live result names from the streaming
     * search, then the curated keyword names. Capped so the row stays one
     * scroll-free line on TV.
     */
    private fun updateSuggestions(query: String) {
        val q = query.trim()
        if (q.isEmpty()) {
            _suggestions.value = emptyList()
            return
        }
        val lower = q.lowercase()
        fun tokens(value: String): List<String> =
            value.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val queryTokens = tokens(q)
        fun tokenMatch(value: String): Boolean {
            val valueTokens = tokens(value)
            return valueTokens.any { vt ->
                vt.startsWith(lower) || vt.contains(lower) ||
                    queryTokens.any { qt -> vt.startsWith(qt) || vt.contains(qt) }
            }
        }

        val recents = _recentSearches.value.filter {
            tokenMatch(it) && !it.equals(q, ignoreCase = true)
        }
        // Only the query that produced the current results may quote them:
        // during the debounce, `_results` still holds the PREVIOUS query's
        // names, and suggesting them for the new prefix is the flicker this
        // guard removes. Recents and keywords are independent and stay instant.
        val hiddenKeys = HiddenTitles.keys(app)
        val titles = if (resultsQuery == lower) {
            _results.value
                .filterNot { result ->
                    HiddenTitles.hides(
                        hiddenKeys,
                        result.type,
                        result.name,
                        result.year,
                        result.id
                    )
                }
                .map { it.name }
                .filter {
                    it.isNotBlank() && tokenMatch(it) && !it.equals(q, ignoreCase = true)
                }
                .distinctBy { it.lowercase() }
        } else {
            emptyList()
        }
        val people = if (resultsQuery == lower) {
            _actorResults.value.map { it.name }
                .filter { it.isNotBlank() && tokenMatch(it) && !it.equals(q, ignoreCase = true) }
        } else {
            emptyList()
        }
        val studios = if (resultsQuery == lower) {
            _studioResults.value.map { it.displayName }
                .filter { it.isNotBlank() && tokenMatch(it) && !it.equals(q, ignoreCase = true) }
        } else {
            emptyList()
        }
        val keywords = activeKeywordNames()
            .filter { tokenMatch(it) && !it.equals(q, ignoreCase = true) }
            .map { it.replaceFirstChar { c -> c.uppercase() } }

        _suggestions.value = (recents + titles + people + studios + keywords)
            .distinctBy { it.lowercase() }
            .take(MAX_SUGGESTIONS)
    }

    /** A suggestion chip press runs the full search and records it as recent. */
    fun onSuggestionClicked(suggestion: String) {
        _searchQuery.value = suggestion
        _suggestions.value = emptyList()
        search(suggestion)
        commitSearch(suggestion)
    }

    // ------------------------------------------------------------------
    // Search browse browser (blank-query / no-results browsing). Every
    // entry opens a dedicated discover screen; the browser itself only
    // shows the category strip and submenu chips.
    // ------------------------------------------------------------------

    private val _browseCategories =
        MutableStateFlow(BROWSE_CATEGORIES)

    val browseCategories: StateFlow<List<BrowseCategory>> =
        _browseCategories.asStateFlow()

    /**
     * Browse chips this profile hid from the chip long-press menu, keyed by
     * [BrowseChipVisibility.key] ("category\u0001name").
     */
    private val _hiddenBrowseChips =
        MutableStateFlow<Set<String>>(emptySet())

    val hiddenBrowseChips: StateFlow<Set<String>> =
        _hiddenBrowseChips.asStateFlow()

    /** Browse chips this profile opened most recently, newest first. */
    private val _recentBrowseChips =
        MutableStateFlow<List<RecentBrowseChip>>(emptyList())

    val recentBrowseChips: StateFlow<List<RecentBrowseChip>> =
        _recentBrowseChips.asStateFlow()

    /**
     * Browse chips this profile mirrored to Home, in the order they were
     * added. Home groups them into one rail per kind (see BrowseShortcutRail).
     *
     * Held here as well as in prefs so the chip's own long-press menu can say
     * "Add to Home" or "Remove from Home" without a disk read per redraw.
     */
    private val _browseHomeShortcuts =
        MutableStateFlow<List<BrowseHomeShortcut>>(emptyList())

    val browseHomeShortcuts: StateFlow<List<BrowseHomeShortcut>> =
        _browseHomeShortcuts.asStateFlow()

    /**
     * The unfiltered sidebar as last built, so hiding or unhiding a chip
     * republishes instantly instead of re-resolving keywords and collections.
     */
    private var rawBrowseCategories: List<BrowseCategory> = BROWSE_CATEGORIES

    /** Localized TMDB genre names for the active explicit App language. */
    private var localizedGenreNames: Map<Int, String> = emptyMap()
    private var localizedGenresFor: String = "en"
    private var localizedGenresLoading: String? = null
    private var localizedGenresGeneration: Int = 0

    private fun loadHiddenBrowseChips() {
        val stored = BrowseChipVisibility.hiddenKeys(app)
        val categories = (rawBrowseCategories + _browseCategories.value).distinctBy { it.key }
        val migrated = BrowseChipVisibility.migrate(stored, categories)
        _hiddenBrowseChips.value = BrowseChipVisibility.replaceHiddenKeys(app, migrated)
    }

    private fun loadRecentBrowseChips() {
        _recentBrowseChips.value = BrowseRecentChips.get(app)
    }

    /**
     * Re-reads which chips are mirrored to Home.
     *
     * The chip menu's "Add to Home" / "Remove from Home" is decided from this
     * copy, and it is loaded once at construction because this ViewModel is
     * activity-scoped - so a chip taken off Home by the tile's OWN long-press
     * (see KBHomeViewModel.removeBrowseShortcut) would otherwise leave the chip
     * menu on this screen still offering to remove it. Search re-reads on
     * appearance for the same reason Home reloads on resume.
     */
    fun refreshBrowseHomeShortcuts() {
        _browseHomeShortcuts.value = BrowseHomeShortcuts.list(app)
    }

    /**
     * Long-press "Add to Home" on a browse chip.
     *
     * The chip's own fields are copied across verbatim: a Home tile is the
     * same door the chip is, so everything the chip's screen needs - the
     * service's provider / network / company ids included - travels with it.
     * Adding the same chip twice is a no-op (see [BrowseHomeShortcuts.add]),
     * so the action cannot reshuffle the row it is already in.
     */
    fun addBrowseChipToHome(categoryKey: String, entry: BrowseEntry) {
        if (entry.canonicalName.ifBlank { entry.name }.isBlank()) return
        val shortcutId = if (categoryKey == "genres") canonicalGenreId(entry.id) else entry.id
        _browseHomeShortcuts.value = BrowseHomeShortcuts.add(
            app,
            BrowseHomeShortcut(
                categoryKey = categoryKey,
                id = shortcutId,
                name = entry.canonicalName.ifBlank { entry.name },
                providerId = entry.providerId,
                networkOrCompanyId = entry.networkOrCompanyId,
                networkIsCompany = entry.networkIsCompany,
                originalsCompanyId = entry.originalsCompanyId
            )
        )
    }

    /** Long-press "Remove from Home" on a chip that is already mirrored. */
    fun removeBrowseChipFromHome(categoryKey: String, entry: BrowseEntry) {
        val shortcutId = if (categoryKey == "genres") canonicalGenreId(entry.id) else entry.id
        _browseHomeShortcuts.value = BrowseHomeShortcuts.remove(
            app,
            categoryKey,
            shortcutId,
            entry.canonicalName.ifBlank { entry.name }
        )
    }

    /**
     * The single publish point for the sidebar. Every path that builds
     * categories goes through here: the raw list is remembered first (so
     * [hideBrowseChip] / [unhideAllBrowseChips] can republish it) and the
     * chips this profile hid are then dropped. Filtering here rather than
     * inside [baseBrowseCategories] keeps the raw list intact, so unhiding a
     * chip needs no second TMDB resolve or disk-cache read.
     */
    private fun publishBrowseCategories(categories: List<BrowseCategory>) {
        rawBrowseCategories = categories
        val hidden = _hiddenBrowseChips.value
        _browseCategories.value =
            if (hidden.isEmpty()) {
                categories
            } else {
                categories.map { category ->
                    category.copy(
                        entries = category.entries.filterNot { entry ->
                            val canonical = entry.canonicalName.ifBlank { entry.name }
                            BrowseChipVisibility.key(category.key, canonical) in hidden ||
                                BrowseChipVisibility.key(category.key, entry.name) in hidden
                        }
                    )
                }
            }
    }

    /**
     * Long-press "Hide" on a browse chip.
     *
     * Focus is re-armed onto the chip that takes the hidden one's place. The
     * hidden chip's focus node leaves composition with it, and with nothing
     * named to replace it the strip put focus back on its FIRST chip: in a
     * submenu of dozens of entries (Services & Networks holds 91) that threw
     * the viewer to the top of the list, so they had to scroll back down to
     * where they were. The neighbor - the next chip, or the previous one when
     * the hidden chip was the last - is where they were already looking.
     */
    fun hideBrowseChip(categoryKey: String, entry: BrowseEntry) {
        val canonical = entry.canonicalName.ifBlank { entry.name }
        if (canonical.isBlank()) return

        // Index within the VISIBLE list, which is what the strip renders and
        // what the armed chip is looked up by. Captured before the entry goes.
        val hiddenIndex =
            _browseCategories.value
                .firstOrNull { it.key == categoryKey }
                ?.entries
                ?.indexOfFirst { candidate ->
                    // Same comparison the click path uses: ids can repeat
                    // across categories, the canonical name is the identity.
                    candidate.id == entry.id &&
                        candidate.canonicalName.ifBlank { candidate.name } == canonical
                }
                ?.takeIf { it >= 0 }

        _hiddenBrowseChips.value =
            BrowseChipVisibility.hide(app, categoryKey, canonical)
        publishBrowseCategories(rawBrowseCategories)

        // The chip that opened a discover screen may no longer exist, so an
        // armed return chip would focus nothing on the way back.
        browseReturnChip = null

        val remaining =
            _browseCategories.value
                .firstOrNull { it.key == categoryKey }
                ?.entries
                .orEmpty()

        if (hiddenIndex != null && remaining.isNotEmpty()) {
            // Clamped, never wrapped: hiding the last chip - or several in a
            // row - must land on the chip that is now last, not jump to the
            // first one, which is the very thing this fixes.
            browseReturnChip =
                categoryKey to hiddenIndex.coerceAtMost(remaining.lastIndex)
        }
    }

    /** Long-press on a category chip: bring back everything hidden in it. */
    fun unhideAllBrowseChips(categoryKey: String) {
        _hiddenBrowseChips.value =
            BrowseChipVisibility.unhideAll(app, categoryKey)
        publishBrowseCategories(rawBrowseCategories)
    }

    /**
     * True while the ACTIVE profile is a kids profile (kidsMaxAge set).
     * Drives the kid-focused browse chips, keyword suggestions, search
     * certification filtering, and add-on rail suppression.
     */
    @Volatile
    var isKidsMode: Boolean =
        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.kidsMaxAge != null
        private set

    /**
     * Chip name lists for the current mode (the resolver unions both). The
     * lists themselves live with the catalog, in [browseNamesFor], so that
     * the publish pass below filters by exactly the set these advertise.
     */
    private fun activeKeywordNames(): List<String> =
        browseNamesFor("keywords", isKidsMode).orEmpty()

    private fun activeCollectionNames(): List<String> =
        browseNamesFor("collections", isKidsMode).orEmpty()

    /**
     * The catalog entries the Studios rail may match: the "Services & Networks"
     * category as the sidebar currently shows it.
     *
     * Read from the PUBLISHED categories, not the raw lists, on purpose - one
     * read site, so the rail inherits the active mode (a kids profile matches
     * only kids-curated brands, extras included - see [kidsBrowseCategories])
     * and the hidden-chip filter: a chip the viewer hid is not offered back as a
     * search result either.
     */
    private fun studioCatalogEntries(): List<BrowseEntry> =
        _browseCategories.value
            .firstOrNull { it.key == "services" }
            ?.entries
            .orEmpty()

    private fun baseBrowseCategories(): List<BrowseCategory> =
        localizeGenres(
            localizeCategoryLabels(if (isKidsMode) kidsBrowseCategories() else BROWSE_CATEGORIES)
        )

    /** Localized sidebar category names; English resources under Auto/English. */
    private fun localizeCategoryLabels(categories: List<BrowseCategory>): List<BrowseCategory> =
        categories.map { category ->
            val labelRes = when (category.key) {
                "genres" -> com.kennyb1201.kbstream.R.string.browse_category_genres
                "keywords" -> com.kennyb1201.kbstream.R.string.browse_category_keywords
                "services" -> com.kennyb1201.kbstream.R.string.browse_category_services
                "studios" -> com.kennyb1201.kbstream.R.string.browse_category_studios
                "decades" -> com.kennyb1201.kbstream.R.string.browse_category_decades
                "collections" -> com.kennyb1201.kbstream.R.string.browse_category_collections
                else -> null
            }
            if (labelRes != null) category.copy(label = app.getString(labelRes)) else category
        }

    /**
     * Applies localized TMDB genre names by id. Ids stay pinned to the curated
     * BROWSE_GENRES / KIDS_GENRES entries (order and filter untouched); when
     * the genre-list fetch fails [localizedGenreNames] is empty and the
     * curated English literals render, so chips are never blank.
     */
    private fun localizeGenres(categories: List<BrowseCategory>): List<BrowseCategory> =
        categories.map { category ->
            if (category.key != "genres") category
            else category.copy(
                entries = category.entries.map { entry ->
                    entry.withLocalizedLabel(localizedGenreNames[entry.id] ?: entry.canonicalName)
                }
            )
        }

    /**
     * Loads localized genre chips for the profile's explicit App language.
     * Auto/English keep the curated English literals byte-identical. Called
     * when Search opens and when the active profile changes.
     */
    fun refreshBrowseLanguage() {
        val language = AppLanguage.uiLanguageTag(app)
        val changed = language != localizedGenresFor
        if (changed) {
            // A language change rebinds every Browse chip list: the old
            // language's cached keyword/collection names and genre metadata
            // must not survive into the new one. Publish the base strip
            // immediately (English genre fallback) so no old-language chip
            // stays painted while the new metadata resolves.
            catalogResolveStarted = false
            catalogResolveRearmed = false
            browseCacheFresh = false
            localizedGenreNames = emptyMap()
            localizedGenresFor = language
            publishBrowseCategories(localizeGenres(rawBrowseCategories))
        }
        if (language == "en") {
            localizedGenresGeneration++
            if (changed || localizedGenreNames.isNotEmpty()) {
                localizedGenresFor = "en"
                localizedGenreNames = emptyMap()
                publishBrowseCategories(localizeGenres(rawBrowseCategories))
            }
            if (changed) {
                loadBrowseCatalogCache()
                if (!browseCacheFresh && !catalogResolveStarted) {
                    viewModelScope.launch { resolveCatalogEntries() }
                }
            }
            return
        }
        if (language == localizedGenresFor && localizedGenreNames.isNotEmpty()) return
        if (language == localizedGenresLoading) return
        localizedGenresLoading = language
        val generation = ++localizedGenresGeneration
        viewModelScope.launch {
            try {
                val genres = tmdbRepository.getLocalizedBrowseGenres(language)
                val names = genres?.associate { it.id to it.name }.orEmpty()
                if (generation != localizedGenresGeneration) return@launch
                if (AppLanguage.uiLanguageTag(app) != language) return@launch
                localizedGenresFor = language
                // Empty map on failure: fall back to English categories.
                localizedGenreNames = names
                publishBrowseCategories(localizeGenres(rawBrowseCategories))
                if (changed) {
                    loadBrowseCatalogCache()
                    if (!browseCacheFresh && !catalogResolveStarted) {
                        viewModelScope.launch { resolveCatalogEntries() }
                    }
                }
            } finally {
                if (localizedGenresLoading == language) localizedGenresLoading = null
            }
        }
    }

    /**
     * Kids sidebar with the overflow additions merged in (see
     * [KIDS_SERVICES_EXTRA] / [KIDS_STUDIOS_EXTRA]). The main catalog file
     * has grown past the size the editor rewrites in one pass, so new kids
     * services/studios live in SearchBrowseCatalogExtras and are appended
     * here; appending keeps the popular-first ordering the main list already
     * applied.
     */
    private fun kidsBrowseCategories(): List<BrowseCategory> =
        KIDS_BROWSE_CATEGORIES.map { category ->
            when (category.key) {
                "services" -> category.copy(
                    entries = category.entries + KIDS_SERVICES_EXTRA_ENTRIES
                )
                "studios" -> category.copy(
                    entries = category.entries + KIDS_STUDIOS_EXTRA
                )
                else -> category
            }
        }

    /**
     * Re-evaluate kids mode after a profile (or its kids setting) changed:
     * swap the browse chip base and re-apply the profile-scoped disk cache
     * onto it. Cached keyword/collection ids are keyed by NAME and one
     * resolve pass covers the union of both modes' lists, so a mode flip
     * never needs a second resolve pass.
     */
    private fun refreshKidsMode() {
        val kids = com.kennyb1201.kbstream.data.sync.ProfileManager
            .activeProfile.value?.kidsMaxAge != null
        if (kids == isKidsMode) return
        isKidsMode = kids

        // m1: the query TEXT is part of the leak too. A recent chip is only a
        // string and re-running one is a filtered search, so nothing adult can
        // be played from it - but an adult query sitting on a kids profile's
        // search screen is exactly what turning the ceiling on was for. Cleared
        // on the way IN only: turning the ceiling back off leaves what the
        // viewer searched alone. The list is per-profile, so this cannot touch
        // another profile's history.
        if (kids) {
            _recentSearches.value = emptyList()
            persistRecentSearches()
        }

        // Drop any in-flight results first: adult content from the previous
        // profile must not survive into the kids view (or vice versa).
        watchEpoch += 1
        searchJob?.cancel()
        cancelTvdbLeg()
        tvdbAddedForWave = 0
        addonSearchJob?.cancel()
        // The rail's pages belong to the profile that searched for them.
        titlesGeneration++
        titlesPageJob?.cancel()
        titlesPaging = TitlesPagingState()
        // A new query (or a dead one) carries no identities: the add-on index is
        // this search's own evidence and must start empty (Browse M2).
        addonDedupIndex = TmdbDedupIndex()
        titlesQuery = null
        _titlesLoadingMore.value = false
        _titleTypeFilter.value = TitleTypeFilter.ALL
        _titleSort.value = TitleSort.BEST_MATCH
        _hideWatched.value = false
        queryYearFilter = null
        publishTitlesSummary()
        _searchQuery.value = ""
        _results.value = emptyList()
        resetSideRailPaging()
        _actorResults.value = emptyList()
        _studioResults.value = emptyList()
        _collectionResults.value = emptyList()
        _keywordResults.value = emptyList()
        _suggestions.value = emptyList()
        _addonResultGroups.value = emptyList()
        _isLoading.value = false
        _addonsLoading.value = false
        browseReturnChip = null
        browseCacheFresh = false
        publishBrowseCategories(baseBrowseCategories())
        _selectedBrowseCategoryKey.value = baseBrowseCategories().firstOrNull()?.key
        loadBrowseCatalogCache()

        // No in-flight term here, deliberately (audit 2026-11-30, B2): this
        // refresh DROPS the open category above, so there is no Keywords or
        // Collections submenu on screen for an empty/resolving label to be
        // wrong on. Opening one again runs [selectBrowseCategory], which is
        // where a still-running resolve is now read.
        val needsResolve = !catalogResolveStarted && !browseCacheFresh
        _browseSubmenuLoading.value = needsResolve
        if (needsResolve) {
            viewModelScope.launch { resolveCatalogEntries() }
        }
    }

    private val _browseSubmenuLoading =
        MutableStateFlow(false)

    val browseSubmenuLoading: StateFlow<Boolean> =
        _browseSubmenuLoading.asStateFlow()

    /**
     * Which Browse category is open in the browser strip. Lives in the
     * activity-scoped ViewModel (not the composable's remember{}) so
     * backing out of a discover screen restores the same open category
     * instead of collapsing the browser back to nothing.
     */
    private val _selectedBrowseCategoryKey =
        MutableStateFlow<String?>(BROWSE_CATEGORIES.firstOrNull()?.key)

    val selectedBrowseCategoryKey: StateFlow<String?> =
        _selectedBrowseCategoryKey.asStateFlow()

    /**
     * The exact chip (category + index within its submenu) the browse strip
     * should put focus on: the one that launched the current discover screen,
     * so Back re-focuses it — the TV convention of focus returning to the
     * thing that opened the screen — or, after a Hide, the chip that took the
     * hidden one's place (see [hideBrowseChip]).
     */
    var browseReturnChip: Pair<String, Int>? = null

    private var catalogResolveStarted = false

    /**
     * True only while a catalog resolve is actually running (audit 2026-11-30,
     * B2).
     *
     * Kept apart from [catalogResolveStarted] because that latch stays true
     * after the pass finishes - it is the once-per-ViewModel guard - so it
     * cannot tell "still resolving" from "done". Reading it as "a resolve is
     * running" is what put "Nothing to browse here yet." on a submenu whose
     * entries were merely still on their way.
     */
    private var catalogResolveInFlight = false

    /**
     * Whether an incomplete resolve has already spent its one re-arm (Browse
     * L6). Kept apart from [catalogResolveStarted] so a broken network can only
     * cost one extra pass per session.
     */
    private var catalogResolveRearmed = false

    // Caps parallel TMDB name->id lookups in resolveCatalogEntries: the
    // keyword list (236 names when this was written, ~390 after the
    // 2026-09 seventh wave) fanned out unbounded and TMDB throttled the
    // burst, silently dropping chips (failed lookups are filtered out).
    private val catalogResolveSemaphore = Semaphore(permits = 8)

    /**
     * Result-title IMDb resolution, capped like the catalog path and the
     * grid screens. [MAX_RESOLUTION_BATCH] allows 300 ids, and without a cap
     * the first search of a session launched all of them at once - a 300-wide
     * burst of DAO reads and possible `/find` calls while the search waves were
     * still arriving.
     */
    private val titleResolveSemaphore = Semaphore(permits = 8)

    /** True when the disk cache was applied AND is younger than the TTL. */
    private var browseCacheFresh = false

    /**
     * The profile whose per-profile state (recent searches) is currently
     * loaded. Held so the active-profile collector reacts to a SWITCH rather
     * than to every re-emission, and seeded from the profile already active at
     * construction: the init block loads the recents for it, so the collector's
     * first emission must not reload or reset anything (and, because of that,
     * it cannot call [resetSearchState] before the properties it touches are
     * initialized).
     */
    private var appliedProfileId: String? =
        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id

    // NOTE: this init block MUST sit below every property declaration in
    // this class. Kotlin initializes properties top-down, and a
    // Main.immediate-dispatched collector launched from init can execute
    // during the constructor itself — with init above late-declared
    // properties (e.g. _suggestions), refreshKidsMode() dereferenced an
    // uninitialized StateFlow and crashed at startup (Sentry ANDROID-9).
    init {
        lastSearchScope = searchScopeKey()
        loadRecentSearches()
        // Hidden chips load first: the sidebar publish below and the cache
        // merge that follows both filter against the hidden set.
        loadHiddenBrowseChips()
        loadRecentBrowseChips()
        // Which chips are on Home, so the chip menu offers the right action.
        refreshBrowseHomeShortcuts()
        publishBrowseCategories(baseBrowseCategories())
        // Restore the last-resolved keyword/collection ids from disk so the
        // browse submenu renders instantly; a background refresh then only
        // repairs gaps after the TTL.
        loadBrowseCatalogCache()
        refreshBrowseLanguage()

        // Kids Mode follows the ACTIVE profile: on every switch the browse
        // browser swaps to (or from) the kid-focused chip set and any adult
        // content still on screen is dropped, so a profile change can never
        // leave a child staring at the previous profile's results.
        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
            .onEach { profile ->
                // Rebind the PROFILE-SCOPED state on an actual switch. This is
                // the half refreshKidsMode() cannot cover: it returns early
                // when the kids flag does not change, so moving between two
                // adult profiles left the outgoing profile's recent searches
                // in memory - and the next commitSearch() would then persist
                // them, joined with the new query, into THIS profile's history.
                // That is the cross-profile search-history leak: the scoped
                // prefs name was always right, but the in-memory list that gets
                // written to it was not. Reload synchronously (a plain prefs
                // read), so there is no window in which a commit can still see
                // the previous profile's list. Results and the query go too,
                // for the same reason the kids path drops them: one profile's
                // results must not stay on screen for another.
                val id = profile?.id
                if (id != appliedProfileId) {
                    appliedProfileId = id
                    loadRecentSearches()
                    resetSearchState()
                    lastSearchScope = searchScopeKey()
                    // Browse chip states are profile-scoped too.
                    loadHiddenBrowseChips()
                    loadRecentBrowseChips()
                    refreshBrowseHomeShortcuts()
                    browseReturnChip = null
                    publishBrowseCategories(baseBrowseCategories())
                    _selectedBrowseCategoryKey.value = baseBrowseCategories().firstOrNull()?.key
                }
                refreshKidsMode()
                refreshBrowseLanguage()
            }
            .launchIn(viewModelScope)

        // Settings changes (ceiling, language, digital filter) invalidate the
        // query cache and any in-flight answer immediately.
        viewModelScope.launch {
            com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier.revision.collect {
                val scope = searchScopeKey()
                if (scope != lastSearchScope) {
                    lastSearchScope = scope
                    resetSearchState()
                    refreshBrowseLanguage()
                    loadHiddenBrowseChips()
                    loadRecentBrowseChips()
                    refreshBrowseHomeShortcuts()
                    publishBrowseCategories(baseBrowseCategories())
                    _selectedBrowseCategoryKey.value = baseBrowseCategories().firstOrNull()?.key
                }
            }
        }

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
                    // No ownership filter (spec 2026-12-01): the write and the
                    // badge both belong to the ACTIVE profile's own state.
                    val current = applied.first
                    val partial = applied.second
                    _watchedKeys.value = current

                    // The badge state as the write resolved it: a whole-title
                    // mark resolves to the checkmark (no eye), while unmarking
                    // part of a series resolves to the eye.
                    _partialWatchedKeys.value = partial
                    if (_hideWatched.value) publishTitles()
                }
            )
        }
    }

    /**
     * Sidebar selection: swap the submenu. Keyword/collection entries are
     * runtime-resolved ids, so picking those categories kicks the (cached,
     * once-per-session) resolution off.
     */
    fun selectBrowseCategory(key: String) {
        // Manually switching categories invalidates any armed return chip
        // from another category — it could otherwise re-grab focus the
        // next time that submenu opens.
        if (browseReturnChip?.first != key) browseReturnChip = null
        _selectedBrowseCategoryKey.value = key
        if (key == "keywords" || key == "collections") {
            // Only show the resolving state when there is nothing to render:
            // with a disk-cache hit the chips are already in place, and a
            // background refresh (stale TTL) must not blank them out with a
            // spinner.
            val hasEntries = _browseCategories.value
                .firstOrNull { it.key == key }?.entries?.isNotEmpty() == true
            // Only show the resolving state when there is nothing to render:
            // with a disk-cache hit the chips are already in place, and a
            // background refresh (stale TTL) must not blank them out with a
            // spinner. A resolve already in flight counts as resolving too -
            // the old `!catalogResolveStarted` term forced the flag false in
            // exactly that window, so re-selecting the tab mid-resolve said
            // "Nothing to browse here yet." (audit 2026-11-30, B2).
            //
            // `willLaunch` is the launch condition below, evaluated BEFORE the
            // launch: on a cold select the flag has to be true in this same
            // call, because the launched coroutine has not set the in-flight
            // latch yet.
            val willLaunch = !catalogResolveStarted && !browseCacheFresh
            _browseSubmenuLoading.value = !hasEntries &&
                (catalogResolveInFlight || willLaunch)
            // A FRESH disk cache is already correct (TMDB ids are stable),
            // so skip the ~300 lookups entirely; a stale or missing cache
            // kicks the rate-limited background resolve off once.
            if (willLaunch) {
                viewModelScope.launch { resolveCatalogEntries() }
            }
        } else {
            _browseSubmenuLoading.value = false
        }
    }

    /** A submenu entry press: open its dedicated discover screen. */
    fun onBrowseEntryClicked(categoryKey: String, entry: BrowseEntry) {
        // Remember where we came from so Back re-focuses this chip.
        _selectedBrowseCategoryKey.value = categoryKey
        _recentBrowseChips.value = BrowseRecentChips.record(app, categoryKey, entry)
        _browseCategories.value.firstOrNull { it.key == categoryKey }
            ?.entries?.indexOfFirst { it.id == entry.id && it.name == entry.name }
            ?.takeIf { it >= 0 }
            ?.let { browseReturnChip = categoryKey to it }
        when (categoryKey) {
            "genres" -> onOpenTagScreen?.invoke(
                canonicalGenreId(entry.id),
                entry.name,
                false
            )
            "keywords" -> onOpenTagScreen?.invoke(entry.id, entry.name, true)
            // Services carry their watch-provider id so their screen runs
            // movies + series rails; a plain network entry has none, so it
            // runs the network page — series rails, plus MOVIES rails when
            // the entry also carries the brand's company id. isNetwork
            // follows the id space (network unless the entry ids a company)
            // so the header's logo/detail lookups hit the right endpoint.
            "services" -> onOpenStudioScreen?.invoke(
                entry.id,
                entry.name,
                !entry.networkIsCompany,
                entry.providerId,
                entry.networkOrCompanyId,
                entry.networkIsCompany,
                entry.originalsCompanyId
            )
            "studios" -> onOpenStudioScreen?.invoke(entry.id, entry.name, false, null, null, false, null)
            "collections" -> onOpenCollectionScreen?.invoke(entry.id, entry.name)
            "decades" -> onOpenDecadeScreen?.invoke(entry.id, entry.name)
        }
    }

    /** Opens a chip from the Recently opened strip. */
    fun onRecentBrowseChipClicked(recent: RecentBrowseChip) {
        val entry = _browseCategories.value
            .firstOrNull { it.key == recent.categoryKey }
            ?.entries
            ?.firstOrNull { it.id == recent.id || it.name == recent.name }
            ?: BrowseEntry(
                id = recent.id,
                name = recent.name,
                canonicalName = recent.canonicalName
            )
        onBrowseEntryClicked(recent.categoryKey, entry)
    }

    /**
     * Resolves the runtime-id submenus: keyword names via /search/keyword,
     * collection names via /search/collection. Hand-picked ids would rot; a
     * name lookup always returns TMDB's canonical id.
     *
     * Results are persisted to disk (see [loadBrowseCatalogCache]) so the
     * FIRST app run pays the lookup cost and every later run renders the
     * chips instantly. Lookups are capped by [catalogResolveSemaphore] —
     * the unbounded keyword fan-out tripped TMDB throttling and silently
     * dropped chips — and each name gets one retry after a short backoff.
     */
    private suspend fun resolveCatalogEntries() {
        if (catalogResolveStarted) return
        catalogResolveStarted = true
        catalogResolveInFlight = true
        try {
            resolveCatalogEntryPass()
        } finally {
            // EVERY way out clears the in-flight latch: the publish at the end
            // of the pass, the incomplete-pass re-arm, and an exception
            // escaping it. A stranded true would leave the submenu on
            // "Resolving ..." for the rest of the session, which is worse than
            // the label bug this fixes (audit 2026-11-30, B2).
            catalogResolveInFlight = false
        }
    }

    /**
     * One resolve pass - the work [resolveCatalogEntries] guards and bounds.
     *
     * Split out so the in-flight latch can be cleared in a `finally` around
     * EVERY exit without touching the pass itself.
     */
    private suspend fun resolveCatalogEntryPass() {
        // Resolve the UNION of the standard and kids name lists, in the order
        // [browseUnionOrderFor] defines - the disk cache is written in that
        // same order, so the targeted resolve can slot a newly added name into
        // it instead of tacking it on the end. The kids lists stopped being
        // strict subsets when the second wave of kids-only franchises/keywords
        // landed (SpongeBob, PAW Patrol, treehouse, spelling bee, ...), so a
        // standard-only resolve would leave those chips id-less and dead.
        // Union resolve serves both modes from one pass; the extra lookups are
        // semaphore-capped.
        // The names are held so the pass can tell "resolved" from "was never
        // asked successfully" at the end (Browse L6).
        val languageAtStart = AppLanguage.uiLanguageTag(app)
        val keywordNames = browseUnionOrderFor("keywords")
        val collectionNames = browseUnionOrderFor("collections")
        val keywordEntries = coroutineScope {
            keywordNames.map { name ->
                async {
                    catalogResolveSemaphore.withPermit {
                        resolveWithRetry(name) { resolveKeywordName(name) }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        // Publish the keyword namespace as soon as it lands so a slow or
        // partially failed collection pass cannot hold the chips back.
        if (AppLanguage.uiLanguageTag(app) != languageAtStart) {
            _browseSubmenuLoading.value = false
            catalogResolveStarted = false
            browseCacheFresh = false
            viewModelScope.launch { resolveCatalogEntries() }
            return
        }
        val (keywordsForModeEarly, _) =
            ResolvedBrowseCatalog(keywordEntries, emptyList()).forMode(isKidsMode)
        publishBrowseCategories(
            baseBrowseCategories().map { category ->
                when (category.key) {
                    "keywords" -> category.copy(entries = keywordsForModeEarly)
                    else -> category
                }
            }
        )
        val collectionEntries = coroutineScope {
            collectionNames.map { name ->
                async {
                    catalogResolveSemaphore.withPermit {
                        resolveWithRetry(name) { resolveCollectionName(name) }
                    }
                }
            }.awaitAll().filterNotNull()
        }

        // A language switch while these lookups ran makes this pass stale:
        // drop it instead of publishing the old language's names over the
        // new-language strip.
        if (AppLanguage.uiLanguageTag(app) != languageAtStart) {
            _browseSubmenuLoading.value = false
            catalogResolveStarted = false
            browseCacheFresh = false
            viewModelScope.launch { resolveCatalogEntries() }
            return
        }

        // The union is wrapped the moment it exists: from here the only way
        // out of it is [ResolvedBrowseCatalog.forMode]. Handing the two raw
        // lists to publishBrowseCategories is what put the adult half of both
        // menus into a kids profile's Browse strip.
        val catalog = ResolvedBrowseCatalog(keywordEntries, collectionEntries)
        val (keywordsForMode, collectionsForMode) = catalog.forMode(isKidsMode)

        publishBrowseCategories(
            baseBrowseCategories().map { category ->
                when (category.key) {
                    "keywords" -> category.copy(entries = keywordsForMode)
                    "collections" -> category.copy(entries = collectionsForMode)
                    else -> category
                }
            }
        )
        _browseSubmenuLoading.value = false
        val (allKeywords, allCollections) = catalog.pairsForCache()
        saveBrowseCatalogCache(allKeywords, allCollections)

        // A pass that dropped a name is NOT a finished pass (spec audit
        // 2026-11-18, Browse L6). `catalogResolveStarted` is what makes this
        // once-per-ViewModel, and a failed lookup is filtered out silently - so
        // an offline or throttled first resolve left those chips missing for the
        // rest of the session, with no retry and nothing on screen to tap. One
        // re-arm is allowed (a second failure leaves it closed, so a dead TMDB
        // cannot turn every Browse open into ~400 lookups), and the stale cache
        // keeps the gaps on the targeted-repair path that already exists -
        // [resolveMissingCatalogEntries] resolves exactly the names that are
        // missing, and this is what lets it run in THIS session rather than the
        // next launch.
        val complete = keywordEntries.size == keywordNames.size &&
            collectionEntries.size == collectionNames.size
        if (!complete && !catalogResolveRearmed) {
            catalogResolveRearmed = true
            catalogResolveStarted = false
            browseCacheFresh = false
            Log.w(
                TAG,
                "browse catalog resolve incomplete " +
                    "(${keywordEntries.size}/${keywordNames.size} keywords, " +
                    "${collectionEntries.size}/${collectionNames.size} collections) " +
                    "- retrying the gaps on the next Browse open"
            )
        }
    }

    /**
     * One name lookup with a single throttled-retry: TMDB's search endpoint
     * occasionally 429s under bursts even below the rate cap, and a dropped
     * chip is invisible (the entry just never renders).
     */
    private suspend fun resolveWithRetry(
        name: String,
        lookup: suspend () -> BrowseEntry?
    ): BrowseEntry? {
        val first = runCatching { lookup() }.getOrNull()
        if (first != null) return first
        delay(BROWSE_RESOLVE_RETRY_DELAY_MS)
        return runCatching { lookup() }.getOrNull()
    }

    /**
     * One keyword name -> its TMDB id, exact-name hit only.
     *
     * Shared with the targeted pass ([resolveMissingCatalogEntries]) so the two
     * paths cannot disagree about what a name resolves to: a chip added there
     * has to be the chip a full resolve would have added.
     */
    private suspend fun resolveKeywordName(name: String): BrowseEntry? {
        pinnedKeywordId(name)?.let { id ->
            // English/Auto already has the canonical display name: no request.
            if (AppLanguage.uiLanguageTag(app) == "en") {
                return BrowseEntry(id = id, name = name, canonicalName = name)
            }
            val hit = tmdbRepository.getKeywordById(id)
            return BrowseEntry(
                id = id,
                name = hit?.name?.takeIf { it.isNotBlank() } ?: name,
                canonicalName = name
            )
        }
        val results = tmdbRepository.searchKeywords(name)
        return (results.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: results.firstOrNull())
            ?.let { hit ->
                BrowseEntry(
                    id = hit.id,
                    name = hit.name.takeIf { it.isNotBlank() } ?: name,
                    canonicalName = name
                )
            }
    }

    /**
     * One collection name -> its TMDB id.
     *
     * Prefer the exact-name hit: TMDB's search ranking drifts over time and
     * first-hit can resolve to an unrelated collection ("The Lord of the Rings
     * Collection" once resolved to a making-of doc). Shared with
     * [resolveMissingCatalogEntries].
     */
    private suspend fun resolveCollectionName(name: String): BrowseEntry? {
        pinnedCollectionId(name)?.let { id ->
            // English/Auto already has the canonical display name: no request.
            if (AppLanguage.uiLanguageTag(app) == "en") {
                return BrowseEntry(id = id, name = name, canonicalName = name)
            }
            val detail = tmdbRepository.getCollectionById(
                id,
                AppLanguage.uiLanguageTag(app)
            )
            return BrowseEntry(
                id = id,
                name = detail?.name?.takeIf { it.isNotBlank() } ?: name,
                canonicalName = name
            )
        }
        val results = tmdbRepository.searchCollection(name)
        return (results.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: results.firstOrNull())
            ?.let { hit ->
                BrowseEntry(
                    id = hit.id,
                    name = hit.name.takeIf { it.isNotBlank() } ?: name,
                    canonicalName = name
                )
            }
    }

    /**
     * Resolves ONLY the names the active lists ask for that the cache has no
     * entry for, then merges them into the published strip and appends them to
     * the disk cache.
     *
     * This is the additive half of the freshness rule. The >= 90% threshold in
     * [loadBrowseCatalogCache] still decides whether a cache is trusted for a
     * full TTL - that is there for a resolve interrupted by TMDB throttling -
     * but a small catalog edit reads as complete (eight new names on a hundred
     * is 92.6%), so its chips used to stay invisible for the whole seven days.
     * Nothing here invalidates the cache: the names that already resolved keep
     * their ids and their order, and the full [resolveCatalogEntries] pass is
     * untouched for the cold-start / cache-miss case.
     *
     * The lookups go through the same [catalogResolveSemaphore],
     * [resolveWithRetry] and name->id rules as the full pass, and the merge
     * republishes through [ResolvedBrowseCatalog.forMode] like every other
     * publish path, so a targeted resolve is a smaller full one rather than a
     * second behaviour.
     */
    private suspend fun resolveMissingCatalogEntries(
        keywordNames: List<String>,
        collectionNames: List<String>
    ) {
        val languageAtStart = AppLanguage.uiLanguageTag(app)
        val keywords = resolveMissingNames(keywordNames) { resolveKeywordName(it) }
        val collections = resolveMissingNames(collectionNames) { resolveCollectionName(it) }
        if (keywords.isEmpty() && collections.isEmpty()) return
        if (AppLanguage.uiLanguageTag(app) != languageAtStart) return

        // Read the published strip AFTER resolving: a full resolve may have
        // published its own, fuller lists while these lookups were in flight,
        // and merging into whatever is current never loses them.
        val published = rawBrowseCategories
        val existingKeywords =
            published.firstOrNull { it.key == "keywords" }?.entries.orEmpty()
        val existingCollections =
            published.firstOrNull { it.key == "collections" }?.entries.orEmpty()
        val merged = ResolvedBrowseCatalog(
            mergeBrowseEntries(existingKeywords, keywords, activeKeywordNames()),
            mergeBrowseEntries(existingCollections, collections, activeCollectionNames())
        )
        val (keywordsForMode, collectionsForMode) = merged.forMode(isKidsMode)

        publishBrowseCategories(
            baseBrowseCategories().map { category ->
                when (category.key) {
                    "keywords" -> category.copy(entries = keywordsForMode)
                    "collections" -> category.copy(entries = collectionsForMode)
                    else -> category
                }
            }
        )

        appendBrowseCatalogCache(keywords, collections)
    }

    /**
     * [names] resolved concurrently under [catalogResolveSemaphore], in list
     * order, dropping whatever TMDB does not know (the full pass does the same:
     * a chip with no id opens nothing).
     */
    private suspend fun resolveMissingNames(
        names: List<String>,
        lookup: suspend (String) -> BrowseEntry?
    ): List<BrowseEntry> = coroutineScope {
        names.distinct().map { name ->
            async {
                catalogResolveSemaphore.withPermit {
                    resolveWithRetry(name) { lookup(name) }
                }
            }
        }.awaitAll().filterNotNull()
    }

    // ------------------------------------------------------------------
    // Browse-catalog disk cache: resolved keyword/collection ids in
    // search_prefs as JSON. Makes the submenu open instantly on every run
    // after the first (the ~300 name lookups otherwise re-run each
    // session). Format per list: [["name", id], ...] plus a saved-at
    // timestamp; expired after [BROWSE_CACHE_TTL_MS] and refreshed in the
    // background on next open.
    // ------------------------------------------------------------------

    private fun loadBrowseCatalogCache() {
        runCatchingCancellable {
            val prefs = Prefs.file(app, PREFS_NAME)
            val savedAt = prefs.getLong(KEY_BROWSE_CATALOG_SAVED_AT, 0L)
            val currentLanguage = AppLanguage.uiLanguageTag(app)
            val cachedLanguage = prefs.getString(KEY_BROWSE_CATALOG_LANGUAGE, null)
            // A cache written for another UI language carries that language's
            // collection names. Treat it as a miss so the localized pass runs
            // instead of showing the wrong language's chips.
            if (cachedLanguage != null && cachedLanguage != currentLanguage) return
            if (cachedLanguage == null && currentLanguage != "en") return
            val cached = readBrowseCatalogCache(prefs) ?: return

            // The cache is keyed by name and holds the union of both modes'
            // lists, so a mode flip just re-slices it onto the active chips,
            // through the same accessor the resolver publishes with.
            //
            // Re-ordered into the catalog's CURRENT order first. The cache
            // stores whatever order the name lists had when it was written
            // (see browseUnionOrderFor) and the strips read the cached order
            // as-is, so a catalog RE-ORDER - the seasonal keyword chips moving
            // from the tail to the front - stayed invisible for the whole
            // 7-day TTL on an install whose cache was still fresh. Sorting on
            // the way out makes the lists the single source of the strip
            // order, for every profile, without a resolve pass.
            val (keywords, collections) = cached
            val (keywordsForMode, collectionsForMode) = ResolvedBrowseCatalog(
                browseEntriesInCatalogOrder("keywords", keywords),
                browseEntriesInCatalogOrder("collections", collections)
            ).forMode(isKidsMode)

            // "Fresh" means recent AND substantially complete (>= 90% of the
            // name lists resolved): a cache written while TMDB was
            // throttling could be missing a chunk of chips, and trusting it
            // for a full TTL would pin that gap. A partial cache still
            // renders instantly below — it just doesn't skip the background
            // refresh that repairs it.
            //
            // Completeness is measured on the slice actually rendered. The
            // raw cache also holds the other mode's names and any name a
            // catalog edit dropped, so counting it whole called a cache
            // "complete" that was missing chips the active list asks for, and
            // a newly added collection stayed invisible for the whole TTL.
            val ageOk =
                savedAt > 0 && System.currentTimeMillis() - savedAt < BROWSE_CACHE_TTL_MS
            val keywordsComplete =
                keywordsForMode.size * 10 >= activeKeywordNames().size * 9
            val collectionsComplete =
                collectionsForMode.size * 10 >= activeCollectionNames().size * 9
            browseCacheFresh = ageOk && keywordsComplete && collectionsComplete

            publishBrowseCategories(
                baseBrowseCategories().map { category ->
                    when (category.key) {
                        "keywords" ->
                            category.copy(entries = keywordsForMode.ifEmpty { category.entries })
                        "collections" ->
                            category.copy(entries = collectionsForMode.ifEmpty { category.entries })
                        else -> category
                    }
                }
            )
            // The threshold above cannot see a SMALL catalog edit - eight new
            // names on a hundred is 92.6%, "complete" - so those chips would
            // stay invisible for the whole TTL. Resolve exactly the names this
            // cache has no entry for, in the background, and merge the results
            // into the strip that is already on screen. A full resolve is
            // skipped in that case only because the cache is fresh, which is
            // precisely the situation this covers; when the cache is stale or
            // absent, resolveCatalogEntries covers the same names anyway.
            if (!catalogResolveStarted) {
                val missingKeywords =
                    missingBrowseNames(activeKeywordNames(), keywordsForMode)
                val missingCollections =
                    missingBrowseNames(activeCollectionNames(), collectionsForMode)
                if (missingKeywords.isNotEmpty() || missingCollections.isNotEmpty()) {
                    viewModelScope.launch {
                        resolveMissingCatalogEntries(missingKeywords, missingCollections)
                    }
                }
            }
        }.onFailure { Log.w(TAG, "browse catalog cache read failed", it) }
    }

    /**
     * The cached union of both modes' entries as (keywords, collections), or
     * null when nothing usable is stored. Rows that no longer parse, or whose
     * id came back <= 0, are dropped rather than cached forever.
     */
    private fun readBrowseCatalogCache(
        prefs: SharedPreferences
    ): Pair<List<BrowseEntry>, List<BrowseEntry>>? {
        val keywordsJson = prefs.getString(KEY_BROWSE_KEYWORD_IDS, null)
        val collectionsJson = prefs.getString(KEY_BROWSE_COLLECTION_IDS, null)
        if (keywordsJson.isNullOrEmpty() && collectionsJson.isNullOrEmpty()) return null

        fun parse(json: String): List<BrowseEntry> {
            val arr = JSONArray(json)
            return (0 until arr.length()).mapNotNull { i ->
                val pair = arr.optJSONArray(i) ?: return@mapNotNull null
                val id = pair.optInt(0, -1)
                val canonical = pair.optString(1)
                val display = if (pair.length() > 2) pair.optString(2) else canonical
                if (id > 0 && canonical.isNotBlank()) {
                    BrowseEntry(
                        id = id,
                        name = display.ifBlank { canonical },
                        canonicalName = canonical
                    )
                } else {
                    null
                }
            }
        }

        val keywords = keywordsJson?.let(::parse).orEmpty()
        val collections = collectionsJson?.let(::parse).orEmpty()
        if (keywords.isEmpty() && collections.isEmpty()) return null
        return keywords to collections
    }

    /**
     * Adds [keywords] / [collections] to the disk cache without touching what is
     * already in it.
     *
     * Deliberately not [saveBrowseCatalogCache], which writes the whole union: a
     * targeted resolve only knows the names it just looked up, so writing its
     * result as the cache would drop the other mode's entries - and everything a
     * full resolve had already stored - for the next session. The merged list is
     * put back in [browseUnionOrderFor] order, so a chip added this way lands in
     * the same place in the strip as one a full resolve added.
     */
    private fun appendBrowseCatalogCache(
        keywords: List<BrowseEntry>,
        collections: List<BrowseEntry>
    ) {
        runCatching {
            val prefs = Prefs.file(app, PREFS_NAME)
            val (existingKeywords, existingCollections) =
                readBrowseCatalogCache(prefs) ?: (emptyList<BrowseEntry>() to emptyList())
            saveBrowseCatalogCache(
                keywords = mergeBrowseEntries(
                    existingKeywords, keywords, browseUnionOrderFor("keywords")
                ),
                collections = mergeBrowseEntries(
                    existingCollections, collections, browseUnionOrderFor("collections")
                )
            )
        }.onFailure { Log.w(TAG, "browse catalog cache append failed", it) }
    }

    private fun saveBrowseCatalogCache(
        keywords: List<BrowseEntry>,
        collections: List<BrowseEntry>
    ) {
        runCatching {
            fun toJson(entries: List<BrowseEntry>): String {
                val arr = JSONArray()
                entries.forEach { entry ->
                    arr.put(
                        JSONArray()
                            .put(entry.id)
                            .put(entry.canonicalName)
                            .put(entry.name)
                    )
                }
                return arr.toString()
            }
            Prefs.file(app, PREFS_NAME)
                .edit()
                .putLong(KEY_BROWSE_CATALOG_SAVED_AT, System.currentTimeMillis())
                .putString(KEY_BROWSE_CATALOG_LANGUAGE, AppLanguage.uiLanguageTag(app))
                .putString(KEY_BROWSE_KEYWORD_IDS, toJson(keywords))
                .putString(KEY_BROWSE_COLLECTION_IDS, toJson(collections))
                .apply()
        }.onFailure { Log.w(TAG, "browse catalog cache write failed", it) }
    }

    fun onResultOpened(result: SearchTitleResult) {
        commitSearch()
    }

    fun onActorOpened(person: TmdbSearchPersonResult) {
        commitSearch()
    }

    fun onStudioOpened(studio: StudioSearchHit) {
        commitSearch()
    }

    fun onCollectionOpened(collection: TmdbSearchCollectionResult) {
        commitSearch()
    }

    /**
     * A keyword hit opens the SAME Tag page the Keywords browse chip opens -
     * `isKeyword = true` is what makes it discover by keyword id instead of by
     * genre id - so there is one keyword world and not two screens for it
     * (F2). No media type is carried: the page runs both (audit 2026-11-30, B4).
     */
    fun onKeywordOpened(keyword: TmdbSearchKeywordResult) {
        commitSearch()
        onOpenTagScreen?.invoke(keyword.id, keyword.name, true)
    }

    fun onRecentSearchClicked(query: String) {
        _searchQuery.value = query
        search(query)
        commitSearch(query)
    }


    /**
     * Forget ONE committed query.
     *
     * Clear-all was the only way to take a single search off the list, so
     * removing a mistyped or private one cost the other nine (F4a). The match
     * is case-insensitive because [commitSearch] de-dupes that way - the same
     * query typed in two casings is one chip.
     */
    fun removeRecentSearch(query: String) {
        val updated = withoutRecentSearch(_recentSearches.value, query)
        // Nothing matched (a stale chip, or an already-forgotten query): do not
        // rewrite the stored list for a no-op.
        if (updated.size == _recentSearches.value.size) return
        _recentSearches.value = updated
        persistRecentSearches()
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
        persistRecentSearches()
    }

    fun resetSearchState() {
        SearchReturnFocus.clear()
        watchEpoch += 1
        searchJob?.cancel()
        searchJob = null
        cancelTvdbLeg()
        tvdbAddedForWave = 0
        addonSearchJob?.cancel()
        addonSearchJob = null
        titlesGeneration++
        titlesPageJob?.cancel()
        titlesPageJob = null
        titlesPaging = TitlesPagingState()
        // A new query (or a dead one) carries no identities: the add-on index is
        // this search's own evidence and must start empty (Browse M2).
        addonDedupIndex = TmdbDedupIndex()
        titlesQuery = null
        _titlesLoadingMore.value = false
        _titleTypeFilter.value = TitleTypeFilter.ALL
        _titleSort.value = TitleSort.BEST_MATCH
        _hideWatched.value = false
        queryYearFilter = null
        publishTitlesSummary()
        _searchQuery.value = ""
        _results.value = emptyList()
        _addonResultGroups.value = emptyList()
        resetSideRailPaging()
        _actorResults.value = emptyList()
        _studioResults.value = emptyList()
        _collectionResults.value = emptyList()
        _keywordResults.value = emptyList()
        _suggestions.value = emptyList()
        _isLoading.value = false
        _addonsLoading.value = false
        _addonNotice.value = null
        _searchError.value = null
        resultsQuery = null
        // The badge sets are keyed by title id, not by profile, and this
        // ViewModel deliberately survives a profile switch. Left in place,
        // the outgoing profile's badges lingered over the incoming one's
        // searches until an unrelated watch update happened to remove them -
        // and nothing on a switch triggers one. Cleared here, so every
        // switch starts badge-clean and the next preload rebuilds from the
        // new profile's own data.
        _watchedKeys.value = emptySet()
        _partialWatchedKeys.value = emptySet()
        _resolvedIds.value = emptyMap()
        // The cached answers were shaped by the outgoing profile's ceiling and
        // badges, so another profile must not be served them.
        searchCache.clear()
    }

    /**
     * Called when the user leaves the Search screen (Back from Search).
     * Commits the current query to recent-search history (so it comes back
     * as a one-tap chip) and clears the session state, so re-entering
     * Search starts fresh instead of restoring stale results.
     */
    fun exitSearch() {
        commitSearch()
        resetSearchState()
        // A return chip armed by a browse click that never got its Back
        // restore (user top-nav'd away from the discover screen) must not
        // steal focus the next time Search is entered.
        browseReturnChip = null
    }

    private fun loadRecentSearches() {
        val saved =
            prefs.getString(
                KEY_RECENT_SEARCHES,
                null
            )

        _recentSearches.value =
            saved
                ?.split(RECENT_SEARCHES_SEPARATOR)
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.take(MAX_RECENT_SEARCHES)
                .orEmpty()
    }

    private fun persistRecentSearches() {
        prefs
            .edit()
            .putString(
                KEY_RECENT_SEARCHES,
                _recentSearches.value.joinToString(
                    RECENT_SEARCHES_SEPARATOR
                )
            )
            .apply()
    }

    private companion object {
        const val TAG = "SearchViewModel"

        /** What a failed search says on screen. */
        const val SEARCH_UNAVAILABLE =
            "We couldn't reach search just now. Check the connection and try again."
        const val PREFS_NAME = "search_prefs"
        const val KEY_RECENT_SEARCHES = "recent_searches"
        const val KEY_BROWSE_KEYWORD_IDS = "browse_keyword_ids"
        const val KEY_BROWSE_COLLECTION_IDS = "browse_collection_ids"
        const val KEY_BROWSE_CATALOG_SAVED_AT = "browse_catalog_saved_at"
        const val KEY_BROWSE_CATALOG_LANGUAGE = "browse_catalog_language"

        /**
         * How long the disk-cached keyword/collection ids are trusted. TMDB
         * ids are stable, so the TTL mostly guards against a cached resolve
         * that was itself incomplete (e.g. resolved while offline); a stale
         * cache renders instantly while a background refresh repairs it.
         */
        const val BROWSE_CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L

        /** Backoff before the single retry of a throttled name lookup. */
        const val BROWSE_RESOLVE_RETRY_DELAY_MS = 750L
        const val RECENT_SEARCHES_SEPARATOR = "\u0001"
        const val MAX_RESOLUTION_BATCH = 300
        const val MAX_RECENT_SEARCHES = 10

        /** How many finished searches the in-memory cache keeps (F4). */
        const val MAX_CACHED_SEARCHES = 5

        /** How long a cached search stays answerable: five minutes. */
        const val SEARCH_CACHE_TTL_MS = 5 * 60 * 1000L
        const val MAX_PERSON_RESULTS = 12
        const val MAX_STUDIO_RESULTS = 8
        const val MAX_COLLECTION_RESULTS = 8

        // Eight, the same rail length as Studios and Collections: a keyword
        // rail is a row of tags to browse, not a list to page through.
        const val MAX_KEYWORD_RESULTS = 8

        const val MAX_ADDON_RESULTS_PER_ADDON = 40
        // Rails per add-on. Must exceed AIOMetadata's maximum search-catalog
        // set (Movies / Series / Anime x2 / Collections / People x2 / AI = 8):
        // search-style rails are ordered first per addon, and a tighter cap
        // silently dropped the tail of the user's search order — usually the
        // AI Search rail.
        const val MAX_ADDON_GROUPS_PER_ADDON = 8
        const val MAX_ADDON_GROUPS = 14

        /**
         * True for AIOMetadata "AI Search" / "People Search" /
         * "Collections Search"-style catalogs. Delegates to the shared
         * [ManifestCatalog.isSearchPlaceholder] so the search screen, the
         * catalog manager and Home agree on exactly which catalogs are search
         * placeholders — the manifest's `isSearch` flag, or an id/name that
         * says so. (Previously this looked only at the id/name, so a manifest
         * that flagged a search catalog with `isSearch` was still treated as a
         * regular rail everywhere except the manager.)
         */
        fun ManifestCatalog.isSearchStyleCatalog(): Boolean = isSearchPlaceholder

        /**
         * True for rank/browse-style catalogs ("Top 10", "Trending",
         * "Popular", ...) whose content does not depend on a search query.
         * Used to skip the ignored-query probe's extra HTTP call on normal
         * catalogs, and as a fast pre-filter for dropping rank-list rails
         * that echo the same list for every query.
         */
        fun ManifestCatalog.isRankStyleCatalog(): Boolean {
            val hay = "$id $name"
            // "top" as a substring also covers "top10" / "top-10" variants.
            return listOf("top", "trending", "popular").any {
                hay.contains(it, ignoreCase = true)
            }
        }

        /**
         * Rail label for a catalog: search-style catalogs keep their own
         * (addon-prefix-stripped) name, e.g. "AI Search"; regular catalogs
         * get a plural type label ("Movies" / "Series" / "All" / ...).
         */
        fun ManifestCatalog.railLabel(addonName: String): String {
            val raw = customName?.trim()?.takeIf { it.isNotEmpty() } ?: name
            if (isSearchStyleCatalog()) {
                // Manifests often name search catalogs "Addon - AI Search"
                // (or "Addon · AI Search"); stripping just the addon name
                // used to leave a dangling "- AI Search" rail label.
                return raw.removePrefix(addonName).trim()
                    .removePrefix("-").trim()
                    .removePrefix("\u00B7").trim()
                    .ifEmpty { raw }
            }
            return when (type.lowercase()) {
                "movie" -> "Movies"
                "series" -> "Series"
                "all" -> "All"
                else -> when {
                    type.contains("person", true) || type.contains("people", true) -> "People"
                    type.contains("collection", true) -> "Collections"
                    else -> raw
                }
            }
        }

        /** Catalog probes per catalog-only addon when it has no search resource. */
        const val MAX_ADDON_CATALOG_PROBES = 12

        /**
         * Per-request cap for one add-on search call (spec 2026-11-17, F1).
         *
         * The wave is parallel at both levels, so its total is the slowest
         * SINGLE request in it - and there was no cap at all, which is how one
         * hung add-on request held a whole search at 31s. 8s is well clear of
         * a slow-but-answering add-on (the measured 3s wave was ten add-ons
         * wide) and short enough that a hang cannot be felt as a freeze. The
         * cap is per request, not per wave: an add-on's other catalogs still
         * probe (F2).
         */
        const val SEARCH_ADDON_REQUEST_TIMEOUT_MS = 8_000L

        /**
         * How long any single TMDB wave may take before it counts as failed
         * (spec audit 2026-11-18, Browse H1).
         *
         * Shorter than the HTTP client's 30 s read timeout on purpose: the six
         * waves are awaited together, so this is the longest a stalled endpoint
         * can hold the Titles rail, not the longest one request may live.
         */
        const val TMDB_WAVE_TIMEOUT_MS = 12_000L

        /**
         * How many pages a filtered-to-empty page 1 may pull forward before the
         * rail accepts "nothing matched" (spec audit 2026-11-18, Browse H2).
         */
        const val EMPTY_PAGE_FILL_LIMIT = 3

        /** Per-rail cap on TMDB enrichments for missing year/rating. */
        const val MAX_ENRICH_PER_GROUP = 20

        /**
         * How long the add-on enrichment pass may run before the raw rails stand
         * (spec audit 2026-11-18, Browse L2).
         *
         * The pass is up to [MAX_ENRICH_PER_GROUP] sequential lookups per rail -
         * and this many rails - with no timeout of its own, so a cold cache plus
         * throttled TMDB could hold the second publish indefinitely. Nothing is
         * lost when it expires: the raw rails were already published, and the
         * only thing the pass adds is a year and a rating on a caption (plus
         * the de-dupe it enables). 6s is well clear of a warm-cache pass, which
         * is the common one.
         */
        const val ADDON_ENRICH_TIMEOUT_MS = 6_000L

        /** Per-rail cap for a catalog-only addon's per-catalog search rail. */
        const val MAX_ADDON_CATALOG_RESULTS = 20
        const val MAX_SUGGESTIONS = 6
        const val SEARCH_DEBOUNCE_MS = 300L
        const val MAX_FILTER_FILL_PULLS = 5

        /** TVDB merged search: hard leg deadline from wave start (F2). */
        const val TVDB_SEARCH_DEADLINE_MS = 4_000L

        /** TVDB search skips typos shorter than this (F1). */
        const val TVDB_SEARCH_MIN_QUERY = 3

        /** At most this many TVDB-only cards are added per search (F2). */
        const val TVDB_SEARCH_MAX_ADDED = 10

        /** The TMDB endpoints one search probes (movies, TV, people, studios, collections). */
        const val TMDB_WAVE_COUNT = 6

        /**
         * What the Titles rail says when a FOLLOW-ON page could not be fetched.
         * The rail's cards stay; the tail offers the page again.
         */
        const val TITLES_PAGE_UNAVAILABLE =
            "Couldn't load more titles. Check the connection and try again."
    }
}
