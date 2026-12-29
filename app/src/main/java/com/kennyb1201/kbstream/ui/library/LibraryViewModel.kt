package com.kennyb1201.kbstream.ui.library

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.data.anime.AnimeLists
import com.kennyb1201.kbstream.data.library.LibraryHomeRailLiveList
import com.kennyb1201.kbstream.data.library.LibraryHomeRails
import com.kennyb1201.kbstream.data.library.LibraryHomeRailPin
import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.LibraryList
import com.kennyb1201.kbstream.data.library.LibraryListRename
import com.kennyb1201.kbstream.data.library.LibraryMirror
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.history.WatchHistoryRepository
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.library.LibraryTombstones
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import com.kennyb1201.kbstream.data.tvdb.TvdbExtrasRepository
import com.kennyb1201.kbstream.data.library.bingeCatAiredRunCoverage
import com.kennyb1201.kbstream.data.library.TastePlacement
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.library.WATCHLIST_REMOTE_ID
import com.kennyb1201.kbstream.data.library.animeListShelfId
import com.kennyb1201.kbstream.data.library.libraryHomeRailId
import com.kennyb1201.kbstream.data.library.libraryHomeRailLiveList
import com.kennyb1201.kbstream.data.library.libraryHomeRailPinFor
import com.kennyb1201.kbstream.data.library.likedListRow
import com.kennyb1201.kbstream.data.library.placementOf
import com.kennyb1201.kbstream.data.library.sameListAs
import com.kennyb1201.kbstream.data.library.traktListShelfId
import com.kennyb1201.kbstream.data.library.traktShelfLibraryList
import com.kennyb1201.kbstream.data.library.simklShelfLibraryList
import com.kennyb1201.kbstream.data.library.libraryListsWithSimklShelves
import com.kennyb1201.kbstream.data.library.simklListShelfId
import com.kennyb1201.kbstream.data.simkl.SimklShelfReadRules
import com.kennyb1201.kbstream.data.simkl.SimklStatusRules
import com.kennyb1201.kbstream.data.simkl.SimklStatusSuppression
import com.kennyb1201.kbstream.data.simkl.SimklListsDiagnostics
import com.kennyb1201.kbstream.data.simkl.customListsUserId
import com.kennyb1201.kbstream.data.simkl.getSimklCustomListItems
import com.kennyb1201.kbstream.data.simkl.getSimklCustomLists
import com.kennyb1201.kbstream.data.simkl.getSimklStatusShelf
import com.kennyb1201.kbstream.data.simkl.mutateCustomList
import com.kennyb1201.kbstream.data.simkl.setSimklStatus
import com.kennyb1201.kbstream.data.simkl.clearCustomListCaches
import com.kennyb1201.kbstream.data.simkl.clearStatusShelfCaches
import com.kennyb1201.kbstream.data.library.watchlistShelfId
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.publiclists.PublicListCard
import com.kennyb1201.kbstream.data.publiclists.PublicListVendor
import com.kennyb1201.kbstream.data.publiclists.PublicListsAnswer
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.bingecat.BingeCatRow
import com.kennyb1201.kbstream.data.bingecat.BingeCatWatchedSnapshot
import com.kennyb1201.kbstream.data.bingecat.bingecatShelfId
import com.kennyb1201.kbstream.data.trakt.TraktListEntry
import com.kennyb1201.kbstream.data.trakt.posterUrl
import com.kennyb1201.kbstream.data.trakt.TraktListRef
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import com.kennyb1201.kbstream.data.trakt.TraktShelfDiagnostics
import com.kennyb1201.kbstream.data.trakt.TraktShelfReadStatus
import com.kennyb1201.kbstream.data.tmdb.releaseYear
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import com.kennyb1201.kbstream.ui.search.TitleTypeFilter
import com.kennyb1201.kbstream.ui.search.titleMatchesFilter
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * Which flat view of the Library tab is showing.
 */
enum class LibraryFilter(val label: String) {
    // ALL merges My List + watchlists + local personal lists into one
    // de-duplicated grid. Listed first so it is the default focus target.
    ALL("ALL"),
    MY_LIST("MY LIST"),
    WATCHLIST("WATCHLIST"),
    LISTS("PERSONAL LISTS"),

    /**
     * The year's episodes of every tracked show (see [LibraryCalendarPane]).
     *
     * Last, so it sits after PERSONAL LISTS in the strip the way the other
     * panes sit in it, and it is a PANE like LISTS rather than a grid: the
     * screen swaps to it, it owns its own ViewModel, and nothing in this one's
     * saved-title state changes when it is shown.
     */
    CALENDAR("CALENDAR")
}

/**
 * The account-level feeds a WATCHLIST read can fail on.
 *
 * Named apart from [LibrarySource] on purpose: those tag the ROWS a source
 * contributed, while this names a source whose read did not answer at all. The
 * empty state needs the second fact and cannot derive it from the first - a
 * tracker that failed contributes no rows, which is indistinguishable from a
 * watchlist that is genuinely empty (see [libraryWatchlistEmptyText]).
 */
enum class LibraryRemote(val label: String) {
    SIMKL("Simkl"),
    MDBLIST("MDBList"),
    TRAKT("Trakt"),
    BINGECAT("BingeCat")
}

/**
 * Which field the Library's sort chips order by. "Added" is the store's own
 * order (newest first); the others sort by the field each row carries.
 *
 * The enum says WHICH key only - the direction is a separate piece of state
 * ([LibraryUiState.sortAscending]), because the same chip sorts either way and
 * which way is the viewer's, not the field's (see [LibraryViewModel.setSort]).
 */
enum class LibrarySort(val label: String) {
    ADDED("ADDED"),
    TITLE("TITLE"),
    RELEASE_DATE("DATE"),
    RATING("RATING"),

    /**
     * Liked first, everything un-signalled in the middle, disliked last - the
     * viewer's own signals as a group sort.
     *
     * THE DIRECTION FLAG IS IGNORED FOR THIS CHIP, deliberately. Inverting the
     * groups would put the titles the viewer disliked FIRST, which is a footgun
     * with no reader who wants it (DATE and RATING are the chips whose two
     * directions both mean something). The chip still draws the shared
     * direction arrow, but tapping it twice yields the identical list - see
     * [sortLibraryItems]. It is listed LAST so the existing chip order (ADDED /
     * TITLE / DATE / RATING) is undisturbed and the new chip appears at the end
     * of the strip on both screens, which draw one chip per enum entry.
     */
    LIKED("LIKED")
}

/**
 * Everything the Library tab renders, grouped by source so the screen can
 * show origin tags while keeping the merged list ordering stable.
 */
data class LibraryUiState(
    val filter: LibraryFilter = LibraryFilter.ALL,
    val sort: LibrarySort = LibrarySort.ADDED,
    /**
     * Which way [sort] runs. FALSE (descending) is the resting state every
     * Library view opened in and still does: "Added" reads newest-first, DATE
     * newest-year-first, RATING highest-first. The FIRST tap on any sort chip
     * turns it ascending and the next tap on that same chip flips it back (see
     * [LibraryViewModel.setSort]), so the direction is always the viewer's last
     * choice rather than something the chip's label decides for them.
     */
    val sortAscending: Boolean = false,
    val loading: Boolean = true,

    /**
     * True while [LibraryViewModel.refresh]'s REMOTE phase has not published.
     *
     * [loading] describes the local phase alone - it is cleared as soon as My
     * List is on screen, because that half is what the viewer is waiting for -
     * so the WATCHLIST view used to treat a still-in-flight Simkl/MDBList/Trakt
     * fetch as "nothing here" and flash "Watchlist is empty." before the rows
     * landed. The empty copy reads THIS flag (see [libraryWatchlistEmptyText]),
     * which is only cleared once the remote half has an answer.
     */
    val remoteLoading: Boolean = false,

    /**
     * True while the OPEN list's rows are being fetched - i.e. from the moment
     * [LibraryViewModel.selectList] swaps the selection until that list's own
     * read answers.
     *
     * Switching lists used to leave the previous list's posters on screen for
     * the whole round trip: the rail highlighted the new row while the pane
     * still drew [selectedListItems], and nothing said the truth was in flight.
     * [selectedListItems] is cleared on a switch, so this flag is what the pane
     * draws while it is empty because it is WAITING rather than because the
     * list is empty.
     *
     * Cleared only by a publish that owns the selection: the version-guarded
     * [LibraryViewModel.loadListItems] answer, or a refresh that re-derives the
     * open list itself. A superseded fetch never clears it (spec F2).
     */
    val listLoading: Boolean = false,

    /**
     * True when the OPEN list's last read did not answer (spec audit
     * 2026-11-18, Library L1).
     *
     * `BingeCatRepository.listRows()` answers null for a list too large to walk
     * and for any failed page, and Trakt/MDBList/anime reads collapse their
     * exceptions the same way, so every one of those drew the finished-looking
     * "This list is empty" - a 1,200-item BingeCat list looked like a list with
     * nothing in it, and a pinned Home rail vanished without a word. Cleared by
     * the next read that starts.
     */
    val listReadFailed: Boolean = false,

    /**
     * The trackers whose last read FAILED, so the empty state can tell a
     * failure from an empty watchlist instead of saying "empty" about a fetch
     * that never answered.
     */
    val failedRemotes: Set<LibraryRemote> = emptySet(),

    // MY LIST: local, profile-scoped, works with no account connected.
    val localItems: List<LibraryItem> = emptyList(),

    // ALL: My List + watchlists + local personal lists merged and
    // de-duplicated (local rows win over remote duplicates).
    val allItems: List<LibraryItem> = emptyList(),

    // When true, rows whose watchedKey is in watchedKeys are hidden.
    val hideWatched: Boolean = false,

    /**
     * Which half of every grid is showing: films, series, or both (spec
     * 2026-11-29).
     *
     * The SAME enum Search's Titles rail uses ([TitleTypeFilter]), not a second
     * copy of it: one rule for "is this a movie" across the app. A VIEW of the
     * rows already in memory - switching it re-runs [LibraryViewModel.pushDisplay]
     * and never re-fetches. Screen state like [hideWatched] and [sort], not a
     * pref: it survives filter switches, refreshes and re-entry within the
     * session.
     */
    val typeFilter: TitleTypeFilter = TitleTypeFilter.ALL,

    /**
     * The views that HAVE rows but whose rows are all hidden by [typeFilter].
     *
     * One fact the filtered lists cannot carry: the empty sentence has to tell
     * "this view has no movies" (type sentence) from "this view is empty" (the
     * usual sentence), and the grids only ever see the FILTERED list. Keyed by
     * [LibraryFilter] rather than a single boolean so a publish that rebuilds one
     * section cannot answer for another; the open list is [LibraryFilter.LISTS].
     */
    val typeFilterEmptied: Set<LibraryFilter> = emptySet(),

    // WATCHLIST: Simkl plan-to-watch + MDBList watchlist merged.
    val watchlistItems: List<LibraryItem> = emptyList(),

    /** Batch H4: the Watched/History shelf (completed + in-progress rows). */
    val historyShelfItems: List<LibraryItem> = emptyList(),

    // PERSONAL LISTS: local + MDBList lists (list picker) and their items.
    val lists: List<LibraryList> = emptyList(),
    val selectedList: LibraryList? = null,
    val selectedListItems: List<LibraryItem> = emptyList(),

    /**
     * The last list create/rename/delete that FAILED, worded for the viewer
     * ("Couldn't delete \"Road trip\" from Trakt.").
     *
     * A list action is a remote write as well as a screen event, so its
     * outcome cannot be assumed from the press: the dialog closes, the sheet
     * goes, and a refusal would otherwise look exactly like a success whose
     * row simply stayed put. Drawn once and cleared (see
     * [LibraryViewModel.clearListActionMessage]).
     */
    val listActionMessage: String? = null,

    // TMDB rating per (type::imdb-or-tmdb key) for the sort + captions.
    val ratings: Map<String, Double> = emptyMap(),

    // Resolved poster URL per dedupe key, filled in during enrichment for
    // rows whose tracker payload carried no artwork (MDBList watchlists and
    // personal lists often omit it). Applied by [LibraryViewModel.pushDisplay]
    // so those grids show real posters instead of title-only placeholders.
    val posters: Map<String, String> = emptyMap(),

    // Release year per dedupe key, filled in during enrichment for rows whose
    // source carried none. The pinned "Top Today" catalogs are the case that
    // matters: their previews hold an IMDB id, a name and artwork and nothing
    // else - no `releaseInfo` - so anything saved from those rails used to be
    // the one row in the grid with no year under its poster. Applied by
    // [LibraryViewModel.pushDisplay] before sorting, so the DATE chip orders by
    // the real year too.
    val years: Map<String, Int> = emptyMap(),

    // Batch G1: localized title per dedupe key for non-English profiles.
    val titles: Map<String, String> = emptyMap(),

    // Watched badges: set of "type::imdbId" keys, same convention the
    // genre/actor screens use.
    val watchedKeys: Set<String> = emptyList<String>().toSet(),

    // Started-but-unfinished badges (the eye), the same "type::imdbId" keys.
    // The checkmark always wins the corner, so a key in both is drawn as
    // watched (see GlobalPosterCard.isPartiallyWatched).
    val partiallyWatchedKeys: Set<String> = emptyList<String>().toSet(),

    val simklConnected: Boolean = false,
    val mdbListConfigured: Boolean = false,
    val traktConnected: Boolean = false,

    /** True when this profile is connected AND mapped to a BingeCat profile. */
    val bingecatConnected: Boolean = false,

    /**
     * A mapped BingeCat profile with no usable session (spec F2).
     *
     * The lists are NOT "empty" in this state - they cannot be read - so the
     * surface says so and points at the connect page instead of drawing a
     * Library that looks like the viewer never had any.
     */
    val bingecatNeedsReconnect: Boolean = false
)

/**
 * Library tab: personal lists and watchlists from local storage, Simkl and
 * MDBList in one screen. Every remote fetch fails soft — an unreachable
 * tracker keeps its section empty instead of breaking the whole tab.
 * Remote rows pass through the Kids Mode ceiling filter; ratings, posters and
 * missing release years resolve through the TMDB detail cache so the sort +
 * captions match other screens.
 */
@HiltViewModel
class LibraryViewModel @Inject constructor(
    application: Application,
    private val simklRepository: SimklRepository,
    private val tmdbRepository: TmdbRepository,
    private val traktRepository: TraktRepository,
    private val bingecatRepository: BingeCatRepository
) : AndroidViewModel(application) {

    private val watchedRepository =
        WatchedStatusRepository(application)

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    // Canonical (unfiltered) rows backing each view. The UI state carries
    // the *display* versions — sorted + UNWATCHED-filtered by [pushDisplay]
    // — so toggling filters never loses rows.
    private var canonicalAll: List<LibraryItem> = emptyList()
    private var canonicalLocal: List<LibraryItem> = emptyList()
    private var canonicalWatchlist: List<LibraryItem> = emptyList()
    private var canonicalListItems: List<LibraryItem> = emptyList()

    // Flattened items from every local personal list; feeds the ALL merge
    // without needing a list to be selected.
    private var localListFlatCache: List<LibraryItem> = emptyList()

    /** Bump to force a remote re-fetch (filter changes, pull-to-refresh). */
    private var requestVersion = 0

    /** Batch D2: coalesce entry refreshes and cancel superseded work. */
    private var refreshJob: Job? = null
    private var lastRefreshStartedAt = 0L

    /** Batch D3: opened-list rows paint immediately while the read refreshes. */
    private val listItemsCache =
        java.util.concurrent.ConcurrentHashMap<String, List<LibraryItem>>()

    /** Batch G4: rebuild locale-derived enrichment when the language changes. */
    private var lastEnrichmentLanguageTag: String? = null

    /**
     * BingeCat's WALKED timeline, folded per show (spec 2026-11-29, audit G9
     * F2/F3).
     *
     * The title-level set the snapshot carries is one page of history - a badge
     * hint that only ever marks rows within ~100 plays of now. This is the
     * evidence the badges need instead: per-EPISODE pairs, all pages, kept so a
     * later badge pass costs no read. It is what lets a half-watched series take
     * the eye rather than the checkmark, and what makes a title whose last play
     * is months old badge at all when its own list is opened.
     *
     * Null until a walk has landed, and a failed or truncated walk leaves it as
     * it was: a badge that cannot be proved keeps the answer it already had.
     */
    private var bingeCatEpisodes: BingeCatWatchedSnapshot? = null

    /** The one walk in flight; batches that arrive meanwhile queue behind it. */
    private var bingeCatEpisodesJob: Job? = null

    /**
     * The last title-level hint a read ANSWERED with (spec 2026-11-29, G9).
     *
     * A failed snapshot read must not wipe the remote badges the previous pass
     * filed: the badge publish replaces each row's keys, so "no hint" and "the
     * read failed" have to be told apart at the door. A read that answers with an
     * empty set is a real answer and does wipe - that is an un-watch.
     */
    private var bingeCatWatchedHint: Set<String> = emptySet()

    /** Batches waiting for that walk: (rows, version), newest last. */
    private val pendingBingeCatBadgeBatches =
        mutableListOf<Pair<List<LibraryItem>, Int>>()

    /** Last answered Trakt shelf counts for this profile, this process only. */
    private var traktCollectionLastCount: Int? = null
    private var traktFavoritesLastCount: Int? = null
    private var simklHoldLastCount: Int? = null
    private var simklDroppedLastCount: Int? = null

    init {
        // No refresh here: the screen calls [refresh] every time it is
        // opened, which is the behavior that matters — this ViewModel is
        // activity-scoped, so an init-only snapshot went stale the moment
        // the user added a title from another screen and came back.
        observeProfileSwitches()
        observeSyncedLists()
    }

    /**
     * A personal list that arrived from the account repaints the rail.
     *
     * The lists travel on their own row and are merged per list (see
     * [com.kennyb1201.kbstream.data.sync.LocalListSyncRules]), so a list made,
     * renamed or deleted on the other device lands in this profile's store
     * while the Library may already be open. Only the LOCAL rows are re-read
     * here - the account lists are fetched from their services by the full
     * refresh, and reading them on every synced pref would be a network call
     * per unrelated pull. A disk read of one small blob is the whole cost.
     */
    private fun observeSyncedLists() {
        viewModelScope.launch {
            com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier.revision.collect {
                val localLists = LocalLibraryStore.userLists(getApplication())
                val state = _uiState.value
                val merged = localLists + state.lists.filterNot { it.source.isLocalList }
                if (merged != state.lists) {
                    _uiState.value = state.copy(lists = merged)
                }
            }
        }
    }

    /**
     * Profile-switch reset: this ViewModel is activity-scoped and its
     * init-only refresh captured the previous profile's My List / Simkl /
     * MDBList snapshot. Reopening Library after a switch showed the other
     * profile's saved items. Re-read everything from the incoming
     * profile's scoped stores (refresh() is fully per-call scoped).
     */
    private fun observeProfileSwitches() {
        viewModelScope.launch {
            var first = true
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
                .collect {
                    if (first) {
                        first = false
                        return@collect
                    }
                    // Batch A2: drop every profile-scoped row/map/job before
                    // the incoming profile's refresh can publish.
                    requestVersion++
                    bingeCatEpisodesJob?.cancel()
                    bingeCatEpisodesJob = null
                    pendingBingeCatBadgeBatches.clear()
                    bingeCatEpisodes = null
                    bingeCatWatchedHint = emptySet()
                    listItemsCache.clear()
                    canonicalAll = emptyList()
                    canonicalLocal = emptyList()
                    canonicalWatchlist = emptyList()
                    canonicalListItems = emptyList()
                    localListFlatCache = emptyList()
                    traktCollectionLastCount = null
                    traktFavoritesLastCount = null
                    simklHoldLastCount = null
                    simklDroppedLastCount = null
                    simklRepository.clearStatusShelfCaches()
                    simklRepository.clearCustomListCaches()
                    SimklListsDiagnostics.clear()
                    TraktShelfDiagnostics.clear()
                    val state = _uiState.value
                    _uiState.value = LibraryUiState(
                        filter = state.filter,
                        sort = state.sort,
                        sortAscending = state.sortAscending,
                        hideWatched = state.hideWatched,
                        typeFilter = state.typeFilter,
                        loading = true,
                        remoteLoading = true
                    )
                    if (state.lists.any { it.source.isTraktShelf } ||
                        state.selectedList?.source?.isTraktShelf == true
                    ) {
                        if (state.selectedList?.source?.isTraktShelf == true) {
                            canonicalListItems = emptyList()
                        }
                        _uiState.value = state.copy(
                            lists = state.lists.filterNot { it.source.isTraktShelf },
                            selectedList = state.selectedList
                                ?.takeIf { !it.source.isTraktShelf }
                        )
                    }
                    // Simkl shelves and custom lists belong to the outgoing
                    // profile's Simkl account; clear them before the refresh.
                    val afterTrakt = _uiState.value
                    if (
                        afterTrakt.lists.any {
                            it.source.isSimklShelf || it.source == LibrarySource.SIMKL_LIST
                        } ||
                        afterTrakt.selectedList?.source?.let {
                            it.isSimklShelf || it == LibrarySource.SIMKL_LIST
                        } == true
                    ) {
                        val closing = afterTrakt.selectedList?.source?.let {
                            it.isSimklShelf || it == LibrarySource.SIMKL_LIST
                        } == true
                        if (closing) canonicalListItems = emptyList()
                        _uiState.value = afterTrakt.copy(
                            lists = afterTrakt.lists.filterNot {
                                it.source.isSimklShelf || it.source == LibrarySource.SIMKL_LIST
                            },
                            selectedList = afterTrakt.selectedList?.takeIf {
                                !(it.source.isSimklShelf || it.source == LibrarySource.SIMKL_LIST)
                            }
                        )
                    }
                    refresh()
                }
        }
    }

    /**
     * Batch H4: Library poster menu mark/unmark. Writes through the shared
     * watched pipeline (which now also writes/clears the completed history
     * marker row, H5), then refreshes the grid badges and shelf.
     */
    fun setWatched(item: LibraryItem, watched: Boolean) {
        val id = item.imdbId?.takeIf { it.isNotBlank() }
            ?: item.tmdbId?.takeIf { it > 0 }?.let { "tmdb:$it" }
            ?: return
        val type = when (item.mediaType.lowercase()) {
            "tv", "series", "show" -> "series"
            else -> "movie"
        }
        val keys = item.watchedKeyCandidates().toSet()
        // Optimistic badge flip so the poster and shelf move on the press
        // instead of waiting for the enrichment pass; refresh(force) then
        // re-derives the truth from history + trackers and rebuilds the shelf.
        _uiState.value = _uiState.value.let { current ->
            if (watched) {
                current.copy(
                    watchedKeys = current.watchedKeys + keys,
                    partiallyWatchedKeys = current.partiallyWatchedKeys - keys
                )
            } else {
                current.copy(
                    watchedKeys = current.watchedKeys - keys,
                    partiallyWatchedKeys = current.partiallyWatchedKeys - keys
                )
            }
        }
        viewModelScope.launch {
            if (watched) {
                watchedRepository.markWatchedLocal(id, type, item.title, item.posterUrl)
            } else {
                watchedRepository.markUnwatchedLocal(id, type)
            }
            refresh(force = true)
        }
    }

    fun setFilter(filter: LibraryFilter) {
        val current = _uiState.value
        if (current.filter == filter) return
        // The type-empty answer is per VIEW, so it is dropped on a switch: the
        // pushes below (or the refresh's own publish) answer it for the view
        // that is now on screen.
        _uiState.value = current.copy(filter = filter, typeFilterEmptied = emptySet())
        when (filter) {
            LibraryFilter.ALL -> {
                // Rebuild from cached rows; remote refresh only if empty.
                if (canonicalAll.isEmpty()) refresh() else pushDisplay()
            }

            LibraryFilter.MY_LIST -> {
                // Re-read the store off main and pass the same kids + digital
                // gate as remote rows (Batch A1).
                viewModelScope.launch {
                    val raw = withContext(Dispatchers.IO) {
                        LocalLibraryStore.myList(getApplication())
                    }
                    canonicalLocal = kidsFiltered(mergeById(raw))
                    pushDisplay()
                }
            }

            LibraryFilter.WATCHLIST -> refresh()

            LibraryFilter.LISTS -> {
                // Keep cached lists/items; refresh lists in background.
                refresh()
            }

            // The calendar pane reads its own sources (see
            // LibraryCalendarViewModel) and is composed only while it is on
            // screen, so there is nothing here to kick off: a refresh() against
            // the saved-title stores would be work the pane never reads.
            LibraryFilter.CALENDAR -> Unit
        }
    }

    /**
     * A sort chip was tapped: select it, or flip its direction if it already is
     * the selected one.
     *
     * The first tap on a chip sorts ASCENDING and the second DESCENDING - the
     * chip is a two-state control rather than a one-shot selector, which is why
     * tapping the already-selected chip must not be a no-op the way it used to
     * be. Switching to a DIFFERENT chip also starts ascending, so the first tap
     * on any of DATE / TITLE / RATING / ADDED is predictable (A→Z, oldest/newest
     * year, lowest/highest rating, oldest/newest added) and the second reverses
     * it. The screen draws the direction on the selected chip (see the sort
     * strip in LibraryScreen), so the state is never invisible.
     */
    fun setSort(sort: LibrarySort) {
        val state = _uiState.value
        _uiState.value = if (state.sort == sort) {
            state.copy(sortAscending = !state.sortAscending)
        } else {
            // First press lands the direction the chip advertises: rating,
            // date and added are descending-first; title starts A-Z.
            state.copy(
                sort = sort,
                sortAscending = sort == LibrarySort.TITLE
            )
        }
        pushDisplay()
    }

    /** Toggles the UNWATCHED chip: hides rows already marked watched. */
    fun toggleHideWatched() {
        val state = _uiState.value
        _uiState.value = state.copy(hideWatched = !state.hideWatched)
        pushDisplay()
    }

    /**
     * A type chip was tapped: films, series, or both (spec 2026-11-29).
     *
     * Search's shape, including the no-op on the value already selected
     * (`SearchViewModel.setTitleTypeFilter`): a press there republishes nothing.
     * Nothing else is touched - [sort], [sortAscending] and [hideWatched] are
     * separate inputs to the same [pushDisplay], and the three filters compose.
     */
    fun setTypeFilter(filter: TitleTypeFilter) {
        val state = _uiState.value
        if (state.typeFilter == filter) return
        _uiState.value = state.copy(typeFilter = filter)
        pushDisplay()
    }

    /**
     * Opens [list]'s pane, and clears the rows it is replacing FIRST.
     *
     * The selection is swapped immediately while the rows arrive on a fetch, so
     * leaving them in place showed the previous list's posters under the new
     * list's highlighted row for the whole round trip (spec F2). Clearing them
     * and raising [LibraryUiState.listLoading] before the read starts makes the
     * pane a loading state instead, and the version guard in [loadListItems]
     * already keeps an older read from landing on a newer selection.
     *
     * [null] is unchanged: with no list open the pane's own "Select a list" is
     * the right answer, so nothing is cleared and no flag is raised.
     */
    fun selectList(list: LibraryList?) {
        if (list == null) {
            // Batch C2: closing while an open-list read is in flight must
            // supersede that read so its rows cannot land in the closed pane.
            requestVersion++
            canonicalListItems = emptyList()
            _uiState.value = _uiState.value.copy(
                selectedList = null,
                listLoading = false,
                listReadFailed = false
            )
            pushDisplay()
            return
        }
        val cached = listItemsCache[listItemsCacheKey(list)]
        canonicalListItems = cached.orEmpty()
        _uiState.value = _uiState.value.copy(
            selectedList = list,
            listLoading = cached == null,
            listReadFailed = false
        )
        pushDisplay(if (cached != null) sectionsTouching(cached) else null)
        loadListItems(list)
    }

    /** Creates a local personal list and selects it. */
    fun createLocalList(name: String) {
        createList(LibrarySource.LOCAL_LIST, name)
    }

    /**
     * F18: imports one curated TVDB list as a local snapshot list. The rows
     * resolve through the existing TVDB-id bridge; unresolvable rows are
     * dropped, and the imported list is pinnable like any local list.
     */
    fun importTvdbList(listId: Int) {
        if (listId <= 0) {
            noteListAction(
                localizedMessage(com.kennyb1201.kbstream.R.string.library_tvdb_enter_id)
            )
            return
        }
        viewModelScope.launch {
            val appContext = getApplication<Application>()
            val list = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    TvdbExtrasRepository.tvdbList(appContext, listId)
                }.getOrNull()
            }
            if (list == null) {
                noteListAction(
                    localizedMessage(
                        com.kennyb1201.kbstream.R.string.library_tvdb_read_failed
                    )
                )
                return@launch
            }
            val rows = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    TvdbExtrasRepository.listRows(appContext, listId)
                }.getOrDefault(emptyList())
            }
            if (rows.isEmpty()) {
                noteListAction(
                    localizedMessage(
                        com.kennyb1201.kbstream.R.string.library_tvdb_no_titles
                    )
                )
                return@launch
            }
            val items = rows.map { row ->
                LibraryItem(
                    source = LibrarySource.LOCAL_LIST,
                    mediaType = row.mediaType,
                    title = row.name?.takeIf { it.isNotBlank() }
                        ?: "TVDB #${row.tvdbId}",
                    tmdbId = row.tmdbId
                )
            }
            val imported = withContext(Dispatchers.IO) {
                LocalLibraryStore.importList(
                    appContext,
                    "TVDB · ${list.name}",
                    items
                )
            }
            if (imported == null) {
                noteListAction(
                    localizedMessage(
                        com.kennyb1201.kbstream.R.string.library_tvdb_save_failed
                    )
                )
                return@launch
            }
            val current = _uiState.value.lists
            _uiState.value = _uiState.value.copy(
                lists = current.filterNot { it.id == imported.id } + imported
            )
            selectList(imported)
            noteListAction(
                localizedMessage(
                    com.kennyb1201.kbstream.R.string.library_tvdb_imported,
                    imported.itemCount
                )
            )
        }
    }

    /**
     * Creates a personal list on [source] - the local store, or one of the
     * accounts that accept a create - and refreshes the rail from the source's
     * own answer.
     *
     * The create is async everywhere: the rail's field closes on the press, so
     * the new row cannot be painted from the field's own text. A local list is
     * appended straight away (it is a synchronous disk write and the rail is
     * keyed by its id), while a remote list is only painted once the source's
     * lists read returns it - a row that exists on the TV but not on Trakt
     * would be a claim the account never made.
     *
     * Simkl is absent by nature: its API has no custom-list endpoints at all,
     * so there is no create to offer and no failed write to report.
     */
    fun createList(source: LibrarySource, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val appContext = getApplication<Application>()
            val created = when (source) {
                LibrarySource.LOCAL_LIST -> {
                    val local = LocalLibraryStore.createList(appContext, trimmed)
                    if (local != null) {
                        val alreadyListed = _uiState.value.lists.any {
                            it.id == local.id && it.source == local.source
                        }
                        if (!alreadyListed) {
                            _uiState.value = _uiState.value.copy(
                                lists = _uiState.value.lists + local
                            )
                        }
                        selectList(local)
                    }
                    local != null
                }

                LibrarySource.TRAKT_LIST -> withContext(Dispatchers.IO) {
                    runCatchingCancellable { traktRepository.createList(trimmed) }
                        .getOrDefault(false)
                }

                LibrarySource.MDBLIST_LIST -> withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        MdbListClient.createList(appContext, trimmed) != null
                    }.getOrDefault(false)
                }

                LibrarySource.BINGECAT_LIST -> withContext(Dispatchers.IO) {
                    runCatchingCancellable { bingecatRepository.createList(trimmed) }
                        .getOrDefault(false)
                }

                else -> false
            }
            // A local create that WORKED needs no confirmation refresh: its row
            // is already appended and selected above (the store's write is
            // synchronous). A local create that FAILED falls through to the
            // shared complaint below, exactly as a remote create does - the
            // early return used to fire for both outcomes, so a personal-lists
            // blob the store refused to replace closed the field with no list
            // AND no message (spec 2026-11-30, audit L6).
            if (created && source == LibrarySource.LOCAL_LIST) return@launch
            if (created) {
                // F4: the create's confirmation is the list being open - the
                // refresh publishes the new row and selects it.
                refreshListsOnly(selectCreated = source to trimmed)
            } else {
                noteListAction(
                    localizedMessage(
                        com.kennyb1201.kbstream.R.string.library_create_list_failed,
                        trimmed,
                        listSourceName(source)
                    )
                )
            }
        }
    }

    /**
     * Renames one list where the source allows it: the local store for a list
     * this device owns, or the source's own rename for Trakt's, MDBList's and
     * BingeCat's manageable lists.
     *
     * The row is repainted ONLY after a success, and the rail is re-read after
     * that: a rename the account refused (a list that is not the viewer's) must
     * not leave a name on the TV that the service does not have.
     *
     * AND the pin follows in the same breath (spec F1): a pinned list renamed
     * here used to keep the pin it was given, name and id both, which draws the
     * renamed rail and, underneath it, the old pin's rail with nothing in it.
     */
    fun renameList(list: LibraryList, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == list.name) return
        // A saved community list is still the owner's list, with the owner's
        // name on it: the row is a like, and a like cannot rename it. Saying so
        // is kinder than a rename that silently comes back with the old name
        // (spec F4 - the copy is renameable, the like is not).
        if (list.liked) {
            noteListAction(
                localizedMessage(
                    com.kennyb1201.kbstream.R.string.library_rename_liked_refused,
                    list.name,
                    listSourceName(list.source)
                )
            )
            return
        }
        viewModelScope.launch {
            val appContext = getApplication<Application>()
            // The source's own rename, and the identity it landed on: null is a
            // rename that did not happen, and then nothing - the pin included -
            // may change (spec F1 step 3).
            val renamed = when (list.source) {
                LibrarySource.LOCAL_LIST -> LocalLibraryStore.renameList(
                    appContext,
                    list.id,
                    trimmed
                ).let { if (it) LibraryListRename() else null }

                LibrarySource.TRAKT_LIST -> list.remoteId?.let { id ->
                    withContext(Dispatchers.IO) {
                        runCatchingCancellable {
                            traktRepository.renameList(id, trimmed)
                        }.getOrNull()
                    }
                }

                LibrarySource.MDBLIST_LIST -> withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        MdbListClient.renameList(appContext, list.id, trimmed)
                    }.getOrDefault(false)
                }.let { if (it) LibraryListRename() else null }

                LibrarySource.BINGECAT_LIST -> list.remoteId?.let { ref ->
                    withContext(Dispatchers.IO) {
                        runCatchingCancellable {
                            bingecatRepository.renameList(ref, trimmed)
                        }.getOrNull()
                    }
                }

                else -> null
            }
            if (renamed == null) {
                noteListAction(
                    localizedMessage(
                        com.kennyb1201.kbstream.R.string.library_rename_list_failed,
                        list.name,
                        localizedLocation(list)
                    )
                )
                return@launch
            }
            // F1: the rail names the list it is a rail FOR, in the same breath
            // as the rename - the way the delete path unpins in the same breath
            // as the delete. One write, on the pre-rename identity, and nothing
            // at all when the list was never pinned.
            val renamedPin = repinRenamedList(appContext, list, trimmed, renamed.remoteId)
            val state = _uiState.value
            val sameList = { candidate: LibraryList ->
                candidate.id == list.id && candidate.source == list.source
            }
            val openList = state.selectedList
            _uiState.value = state.copy(
                lists = state.lists.map { if (sameList(it)) it.copy(name = trimmed) else it },
                selectedList = openList?.let { if (sameList(it)) it.copy(name = trimmed) else it }
            )
            if (openList != null && sameList(openList)) {
                canonicalListItems = canonicalListItems.map { it.copy(listName = trimmed) }
                pushDisplay()
            }
            if (list.source == LibrarySource.LOCAL_LIST) return@launch
            refreshListsOnly(keepPin = renamedPin)
        }
    }

    /**
     * Points [list]'s Home rail at the identity it has now that it was renamed.
     *
     * [newRemoteId] is what the rename itself answered (see [LibraryListRename]);
     * null means the id did not change, so the pin keeps the one it has and only
     * its title is rewritten - the same call either way (spec F1 step 2).
     *
     * The ids to match on are the ones the list could be pinned under BEFORE the
     * rename: the service id the rename addressed it by, and the rail's numeric
     * fallback. A list that was never pinned changes nothing, and a failed store
     * write costs the rail, not the Library row.
     */
    private fun repinRenamedList(
        context: Context,
        list: LibraryList,
        newName: String,
        newRemoteId: String?
    ): LibraryHomeRailPin {
        val previousIds = buildSet {
            list.remoteId?.takeIf { it.isNotBlank() }?.let { add(it) }
            add("id:" + list.id)
        }
        val renamedPin = LibraryHomeRailPin(
            source = list.source.name,
            id = newRemoteId?.takeIf { it.isNotBlank() } ?: libraryHomeRailId(list),
            name = newName
        )
        runCatching {
            LibraryHomeRails.repinAfterRename(context, renamedPin, previousIds)
        }.onFailure {
            Log.w(TAG, "Home rail re-pin after rename failed: ${it.message}")
        }
        return renamedPin
    }

    /**
     * Deletes one list FROM ITS SOURCE - Trakt's hard delete, MDBList's static
     * list delete, BingeCat's soft delete.
     *
     * Deliberately separate from [deleteLocalList]: the device-local removal of
     * a local list and the removal of a list from a service are different
     * promises, and the confirm dialog names which one is being made. A source
     * that refused keeps its row on the rail (and says so), because a remote
     * list still exists whether or not this screen drew it.
     */
    fun deleteRemoteList(list: LibraryList) {
        if (list.source.isLocalList) return
        viewModelScope.launch {
            val appContext = getApplication<Application>()
            // A saved community list is not the account's to delete: the row was
            // put there by a LIKE, and the honest removal is the unlike - which
            // takes the row off this rail and off the provider's liked set while
            // leaving the owner's list exactly as it was (spec F4). Running the
            // hard list delete here would delete a stranger's list, or fail.
            if (list.liked) {
                val unliked = withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        val card = PublicListCard(
                            vendor = if (list.source == LibrarySource.MDBLIST_LIST) {
                                PublicListVendor.MDBLIST
                            } else {
                                PublicListVendor.TRAKT
                            },
                            ref = if (list.source == LibrarySource.TRAKT_LIST) {
                                list.remoteId.orEmpty()
                            } else {
                                list.id.toString()
                            },
                            name = list.name,
                            owner = null,
                            description = null,
                            itemCount = list.itemCount,
                            likes = null
                        )
                        if (card.vendor == PublicListVendor.TRAKT) {
                            traktRepository.unlikePublicList(card)
                        } else {
                            MdbListClient.unlikePublicList(appContext, card)
                        }
                    }.getOrDefault(false)
                }
                if (!unliked) {
                    noteListAction(
                        localizedMessage(
                            com.kennyb1201.kbstream.R.string.library_unlink_list_failed,
                            list.name,
                            listSourceName(list.source)
                        )
                    )
                    return@launch
                }
                libraryHomeRailPinFor(list)?.let { pin ->
                    LibraryHomeRails.setPinned(appContext, pin, false)
                }
                val state = _uiState.value
                val sameList = { candidate: LibraryList ->
                    candidate.id == list.id && candidate.source == list.source
                }
                val openList = state.selectedList
                _uiState.value = state.copy(
                    lists = state.lists.filterNot { sameList(it) },
                    selectedList = openList?.takeIf { !sameList(it) }
                )
                if (openList != null && sameList(openList)) {
                    canonicalListItems = emptyList()
                }
                recomputeAll()
                refreshListsOnly()
                return@launch
            }
            val deleted = when (list.source) {
                LibrarySource.TRAKT_LIST -> list.remoteId?.let { id ->
                    withContext(Dispatchers.IO) {
                        runCatchingCancellable { traktRepository.deleteList(id) }
                            .getOrDefault(false)
                    }
                } ?: false

                LibrarySource.MDBLIST_LIST -> withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        MdbListClient.deleteList(appContext, list.id)
                    }.getOrDefault(false)
                }

                LibrarySource.BINGECAT_LIST -> list.remoteId?.let { ref ->
                    withContext(Dispatchers.IO) {
                        runCatchingCancellable { bingecatRepository.deleteList(ref) }
                            .getOrDefault(false)
                    }
                } ?: false

                else -> false
            }
            if (!deleted) {
                noteListAction(
                    localizedMessage(
                        com.kennyb1201.kbstream.R.string.library_delete_list_failed,
                        list.name,
                        localizedLocation(list)
                    )
                )
                return@launch
            }
            // The pin goes with the list it named. A remote list has no
            // tombstone to carry this - the service is the source of truth -
            // so the drop is published as a pin edit, which is how the sibling
            // that never deleted anything loses the rail too.
            libraryHomeRailPinFor(list)?.let { pin ->
                LibraryHomeRails.setPinned(appContext, pin, false)
            }
            val state = _uiState.value
            val sameList = { candidate: LibraryList ->
                candidate.id == list.id && candidate.source == list.source
            }
            val openList = state.selectedList
            _uiState.value = state.copy(
                lists = state.lists.filterNot { sameList(it) },
                selectedList = openList?.takeIf { !sameList(it) }
            )
            if (openList != null && sameList(openList)) {
                canonicalListItems = emptyList()
            }
            recomputeAll()
            refreshListsOnly()
        }
    }

    /** Dismisses the list-action message after the screen has shown it. */
    fun clearListActionMessage() {
        _uiState.value = _uiState.value.copy(listActionMessage = null)
    }

    private fun localizedLocation(list: LibraryList): String =
        if (list.source == LibrarySource.LOCAL_LIST) {
            localizedMessage(com.kennyb1201.kbstream.R.string.library_this_device)
        } else {
            list.locationLabel
        }

    private fun localizedMessage(id: Int, vararg args: Any): String =
        com.kennyb1201.kbstream.data.settings.AppLanguage
            .localizedContext(getApplication())
            .getString(id, *args)

    private fun noteListAction(message: String) {
        _uiState.value = _uiState.value.copy(listActionMessage = message)
    }

    /**
     * Runs one remote removal and answers whether the SERVICE accepted it (spec
     * 2026-11-30, audit L2).
     *
     * The bug this closes: every remote branch logged a refusal and then filtered
     * the row out of the canonical anyway, so a failed removal looked successful -
     * the title silently came back on the next refresh with nothing said. The log
     * line stays (it is the diagnostic), but a refusal is now reported through the
     * same channel create/rename/delete use, and the caller leaves the row where
     * it is: the row leaves the screen only when the service said it left.
     *
     * Cancellation is not failure: [runCatchingCancellable] rethrows it, so a
     * cancelled removal neither filters the row nor toasts.
     */
    private suspend fun remoteRemove(item: LibraryItem, remove: suspend () -> Unit): Boolean {
        val result = runCatchingCancellable { remove() }
        result.onFailure {
            Log.w(TAG, "${item.source.label} removal failed: ${it.message}")
        }
        if (result.isFailure) reportRemoveRefused(item)
        return result.isSuccess
    }

    /** One message for every refused remote removal - the copy pattern of the sibling writes. */
    private fun reportRemoveRefused(item: LibraryItem) {
        val app = getApplication<Application>()
        val localized = com.kennyb1201.kbstream.data.settings.AppLanguage
            .localizedContext(app)
        val from = item.listName?.takeIf { it.isNotBlank() }
            ?: listSourceName(item.source)
        noteListAction(
            localized.getString(
                com.kennyb1201.kbstream.R.string.library_remove_refused,
                item.title,
                from
            )
        )
    }

    /** The rail's name for a list source, for a failure the viewer has to read. */
    private fun listSourceName(source: LibrarySource): String = when (source) {
        LibrarySource.LOCAL_LIST ->
            localizedMessage(com.kennyb1201.kbstream.R.string.library_this_device)
        LibrarySource.TRAKT_LIST -> "Trakt"
        LibrarySource.MDBLIST_LIST -> "MDBList"
        LibrarySource.BINGECAT_LIST -> "BingeCat"
        else -> source.label
    }

    /** Deletes a local personal list (MDBList lists are remote-managed). */
    fun deleteLocalList(listId: Int) {
        viewModelScope.launch {
            LocalLibraryStore.deleteList(getApplication(), listId)
            val state = _uiState.value
            // id AND source, the same identity [renameList] and
            // [deleteRemoteList] use (spec 2026-11-30, audit L7). `state.lists`
            // holds every source's rows, and their id bands overlap: a local id
            // is any negative int (see `localListId`), while BingeCat shelves,
            // Trakt shelves and liked lists have their own negative bands - so a
            // bare match could take a REMOTE row out of the rail and close it.
            // The store keeps its bare-id match on purpose: it holds only local
            // lists, where the id is the whole identity.
            val sameList = { candidate: LibraryList ->
                candidate.id == listId && candidate.source == LibrarySource.LOCAL_LIST
            }
            _uiState.value = state.copy(
                lists = state.lists.filterNot(sameList),
                selectedList = state.selectedList?.takeIf { !sameList(it) }
            )
            if (state.selectedList?.let(sameList) == true) {
                canonicalListItems = emptyList()
            }
            recomputeAll()
        }
    }

    /**
     * Long-press remove on any Library row: local rows drop locally, and every
     * tracker's watchlist copy is asked to drop too so the merged rail does not
     * bring the title back on the next refresh. Simkl's copy goes through its
     * list-only un-save; nothing here ever touches watched history or a rating.
     *
     * Every REMOTE removal follows one rule (spec 2026-11-30, audit L2): the row
     * leaves the screen only when the service said it left. A refused removal is
     * reported ([reportRemoveRefused]) and the row stays, exactly as it is still
     * on the service - the old shape logged the failure and dropped the row
     * anyway, so a refused removal looked successful and silently resurrected.
     * The MDBList branch is the one exception in shape, not in honesty: the
     * mirror's remove is fire-and-forget, so its row is dropped optimistically and
     * a late refusal is reported when it lands (see that branch).
     */
    fun removeItem(item: LibraryItem) {
        viewModelScope.launch {
            val appContext = getApplication<Application>()
            when (item.source) {
                LibrarySource.LOCAL -> {
                    LibraryMirror.removeFromLibrary(
                        context = appContext,
                        mediaType = item.mediaType,
                        imdbId = item.imdbId,
                        tmdbId = item.tmdbId
                    )
                    canonicalLocal = kidsFiltered(
                        mergeById(LocalLibraryStore.myList(appContext))
                    )
                    // The mirror drops the same title from the remote watchlist,
                    // so that canonical must lose it too: recomputeAll rebuilds
                    // from BOTH, and a stale one keeps the removed row on screen
                    // (LS-P2-12).
                    val removedKey = LocalLibraryStore.dedupeKey(item)
                    canonicalWatchlist = canonicalWatchlist.filter {
                        LocalLibraryStore.dedupeKey(it) != removedKey
                    }
                    recomputeAll()
                }

                LibrarySource.LOCAL_LIST -> {
                    val listId = item.listId ?: return@launch
                    LibraryMirror.removeFromLocalList(
                        context = appContext,
                        listId = listId,
                        mediaType = item.mediaType,
                        imdbId = item.imdbId,
                        tmdbId = item.tmdbId
                    )
                    canonicalListItems = kidsFiltered(
                        mergeById(LocalLibraryStore.listItems(appContext, listId))
                    )
                    recomputeAll()
                    refreshListsOnly()
                }

                LibrarySource.MDBLIST_WATCHLIST -> {
                    LibraryMirror.removeFromLibrary(
                        context = appContext,
                        mediaType = item.mediaType,
                        imdbId = item.imdbId,
                        tmdbId = item.tmdbId
                    )
                    val key = LocalLibraryStore.dedupeKey(item)
                    canonicalWatchlist = canonicalWatchlist.filter {
                        LocalLibraryStore.dedupeKey(it) != key
                    }
                    // removeFromLibrary also clears the LOCAL twin, so refresh
                    // that canonical too - otherwise the stale copy keeps the
                    // removed row visible (LS-P2-12).
                    canonicalLocal = kidsFiltered(
                        mergeById(LocalLibraryStore.myList(appContext))
                    )
                    recomputeAll()
                }

                LibrarySource.MDBLIST_LIST -> {
                    val listId = item.listId ?: return@launch
                    // The mirror's remove runs on its own scope and returns
                    // before the network does, so this row can only be dropped
                    // optimistically - but a refusal is REPORTED when it lands
                    // instead of dying in a log line (spec 2026-11-30, audit L2).
                    // The next refresh re-adding the row is then expected, not
                    // silent.
                    LibraryMirror.removeFromMdbList(
                        context = appContext,
                        listId = listId,
                        mediaType = item.mediaType,
                        imdbId = item.imdbId,
                        tmdbId = item.tmdbId,
                        onFailure = { viewModelScope.launch { reportRemoveRefused(item) } }
                    )
                    val key = LocalLibraryStore.dedupeKey(item)
                    canonicalListItems = canonicalListItems.filter {
                        LocalLibraryStore.dedupeKey(it) != key
                    }
                    pushDisplay()
                }

                LibrarySource.TRAKT_WATCHLIST -> {
                    val removed =
                        remoteRemove(item) {
                            traktRepository.removeFromWatchlist(
                                isMovie =
                                    LocalLibraryStore.normalizedType(item.mediaType) == "movie",
                                imdbId = item.imdbId,
                                tmdbId = item.tmdbId
                            )
                        }
                    if (!removed) return@launch
                    val key = LocalLibraryStore.dedupeKey(item)
                    canonicalWatchlist = canonicalWatchlist.filter {
                        LocalLibraryStore.dedupeKey(it) != key
                    }
                    recomputeAll()
                }

                LibrarySource.TRAKT_LIST -> {
                    val listKey = item.listRemoteId ?: return@launch
                    val removed =
                        remoteRemove(item) {
                            traktRepository.removeFromList(
                                listId = listKey,
                                isMovie =
                                    LocalLibraryStore.normalizedType(item.mediaType) == "movie",
                                imdbId = item.imdbId,
                                tmdbId = item.tmdbId
                            )
                        }
                    if (!removed) return@launch
                    val key = LocalLibraryStore.dedupeKey(item)
                    canonicalListItems = canonicalListItems.filter {
                        LocalLibraryStore.dedupeKey(it) != key
                    }
                    pushDisplay()
                }

                LibrarySource.TRAKT_COLLECTION -> {
                    val removed =
                        remoteRemove(item) {
                            traktRepository.removeFromCollection(
                                isMovie =
                                    LocalLibraryStore.normalizedType(item.mediaType) == "movie",
                                imdbId = item.imdbId,
                                tmdbId = item.tmdbId
                            )
                        }
                    if (!removed) return@launch
                    val key = LocalLibraryStore.dedupeKey(item)
                    canonicalListItems = canonicalListItems.filter {
                        LocalLibraryStore.dedupeKey(it) != key
                    }
                    traktCollectionLastCount = traktCollectionLastCount
                        ?.let { (it - 1).coerceAtLeast(0) }
                    pushDisplay()
                }

                LibrarySource.TRAKT_FAVORITES -> {
                    val removed =
                        remoteRemove(item) {
                            traktRepository.removeFromFavorites(
                                isMovie =
                                    LocalLibraryStore.normalizedType(item.mediaType) == "movie",
                                imdbId = item.imdbId,
                                tmdbId = item.tmdbId
                            )
                        }
                    if (!removed) return@launch
                    val key = LocalLibraryStore.dedupeKey(item)
                    canonicalListItems = canonicalListItems.filter {
                        LocalLibraryStore.dedupeKey(it) != key
                    }
                    traktFavoritesLastCount = traktFavoritesLastCount
                        ?.let { (it - 1).coerceAtLeast(0) }
                    pushDisplay()
                }

                LibrarySource.SIMKL_WATCHLIST -> {
                    // Simkl's watchlist is writable in both directions now: the
                    // removal is the list-only inverse of the add (never the
                    // history delete, which would take watched history and the
                    // rating with it - see SimklRepository).
                    val removed =
                        remoteRemove(item) {
                            simklRepository.removeFromWatchlist(
                                mediaType = item.mediaType,
                                imdbId = item.imdbId,
                                tmdbId = item.tmdbId,
                                simklId = item.simklId
                            )
                        }
                    if (!removed) return@launch
                    val key = LocalLibraryStore.dedupeKey(item)
                    canonicalWatchlist = canonicalWatchlist.filter {
                        LocalLibraryStore.dedupeKey(it) != key
                    }
                    recomputeAll()
                }

                LibrarySource.SIMKL_LIST -> {
                    val listKey = item.listRemoteId
                        ?.takeIf { it.isNotBlank() && it != SimklShelfReadRules.PREMIUM_REMOTE_ID }
                        ?: return@launch
                    val removed = remoteRemove(item) {
                        val ok = simklRepository.mutateCustomList(
                            listId = listKey,
                            add = false,
                            mediaType = item.mediaType,
                            imdbId = item.imdbId,
                            tmdbId = item.tmdbId,
                            simklId = item.simklId,
                            title = item.title,
                            year = item.year
                        )
                        check(ok) { "Simkl refused the list removal" }
                    }
                    if (!removed) return@launch
                    val key = LocalLibraryStore.dedupeKey(item)
                    canonicalListItems = canonicalListItems.filter {
                        LocalLibraryStore.dedupeKey(it) != key
                    }
                    pushDisplay()
                }

                LibrarySource.SIMKL_ON_HOLD,
                LibrarySource.SIMKL_DROPPED -> {
                    // The shelf grid's reviving row returns the title to
                    // Watching and clears this profile's suppression.
                    SimklStatusSuppression.clear(
                        appContext,
                        SimklStatusRules.suppressionKeys(
                            mediaType = item.mediaType,
                            imdbId = item.imdbId,
                            tmdbId = item.tmdbId,
                            simklId = item.simklId,
                            title = item.title
                        )
                    )
                    // A movie has no Simkl watching status; revive it to Plan
                    // to Watch (the honest movie destination).
                    val reviveTo = if (SimklStatusRules.isMovie(item.mediaType)) {
                        SimklStatusRules.PLANT_TO_WATCH
                    } else {
                        SimklStatusRules.WATCHING
                    }
                    val removed = remoteRemove(item) {
                        val ok = simklRepository.setSimklStatus(
                            mediaType = item.mediaType,
                            imdbId = item.imdbId,
                            tmdbId = item.tmdbId,
                            simklId = item.simklId,
                            title = item.title,
                            year = item.year,
                            to = reviveTo
                        )
                        check(ok) { "Simkl refused the status change" }
                    }
                    if (!removed) return@launch
                    val key = LocalLibraryStore.dedupeKey(item)
                    canonicalListItems = canonicalListItems.filter {
                        LocalLibraryStore.dedupeKey(it) != key
                    }
                    pushDisplay()
                }

                LibrarySource.BINGECAT_WATCHLIST -> {
                    // Step 3 gives BingeCat a watchlist remove, so the Library's
                    // own remove drops the BingeCat copy like every other
                    // tracker's. A local-only delete would be re-merged from
                    // BingeCat's rows on the next refresh.
                    val removed =
                        remoteRemove(item) {
                            bingecatRepository.removeFromWatchlist(
                                isMovie =
                                    LocalLibraryStore.normalizedType(item.mediaType) == "movie",
                                imdbId = item.imdbId,
                                tmdbId = item.tmdbId
                            )
                        }
                    if (!removed) return@launch
                    val key = LocalLibraryStore.dedupeKey(item)
                    canonicalWatchlist = canonicalWatchlist.filter {
                        LocalLibraryStore.dedupeKey(it) != key
                    }
                    recomputeAll()
                }

                LibrarySource.BINGECAT_LIST -> {
                    // Addressed by the list's typed ref, which the item carries
                    // from the read that produced it (`BingecatShelfId` only
                    // names the shelf).
                    val listRef = item.listRemoteId ?: return@launch
                    val removed =
                        remoteRemove(item) {
                            bingecatRepository.removeFromList(
                                ref = listRef,
                                isMovie =
                                    LocalLibraryStore.normalizedType(item.mediaType) == "movie",
                                imdbId = item.imdbId,
                                tmdbId = item.tmdbId
                            )
                        }
                    if (!removed) return@launch
                    val key = LocalLibraryStore.dedupeKey(item)
                    canonicalListItems = canonicalListItems.filter {
                        LocalLibraryStore.dedupeKey(it) != key
                    }
                    pushDisplay()
                }

                // BingeCat's saved list (favorites) stays read-only: step 3
                // adds the watchlist and the user lists, not BingeCat's own
                // favorites, so there is no remove to offer there.
                LibrarySource.BINGECAT_SAVED -> Unit

                // An anime list belongs to its service: the app has no
                // "remove from AniList/Kitsu/MAL list" write, and the row menu
                // offers no remove for these sources (see LibraryScreen).
                LibrarySource.ANILIST_LIST,
                LibrarySource.KITSU_LIST,
                LibrarySource.MAL_LIST -> Unit
            }
        }
    }

    fun refresh(force: Boolean = false) {
        val languageChanged = rebindLanguageIfChanged()
        val effectiveForce = force || languageChanged
        val now = System.currentTimeMillis()
        if (!effectiveForce && refreshJob?.isActive == true) return
        if (!effectiveForce && now - lastRefreshStartedAt < REFRESH_COALESCE_TTL_MS) return
        refreshJob?.cancel()
        lastRefreshStartedAt = now
        val version = ++requestVersion
        refreshJob = viewModelScope.launch {
            // The two badge sets are REBUILT by the enrichment pass at the end
            // of this function, one row at a time - each row's own keys are
            // dropped from the sets before this pass's answer is filed, so a
            // key that no longer holds (a title un-watched, or a title the
            // PREVIOUS profile watched) cannot survive. See the publish block
            // in enrich().
            //
            // They used to be additive in both directions and nothing anywhere
            // removed one, so a profile switch (which lands here through
            // observeProfileSwitches) carried profile A's checkmarks and eyes
            // onto profile B's Library, and the UNWATCHED toggle then hid B's
            // rows under A's keys.
            _uiState.value = _uiState.value.copy(
                loading = true,
                remoteLoading = true,
                failedRemotes = emptySet()
            )

            val appContext = getApplication<Application>()

            // Local first: instant, always present. These rows are published
            // before the tracker fetches below, so a slow (or unreachable)
            // Simkl/MDBList can never leave this profile's own My List behind
            // a "Loading…" placeholder — which is also what made an
            // "Add to Library" look like it had done nothing when this tab
            // was opened right after adding.
            // OFF THE MAIN THREAD (spec 2026-11-18, Library F1). This is the
            // local half: every stored list is read and JSON-parsed here, and
            // the phone calls refresh() on EVERY visit - so on the main thread
            // the entry stuttered in proportion to the library's size. The
            // store's own parse cache means a re-entry with nothing written
            // since does not parse at all (S3).
            val shelfRows = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val repo = WatchHistoryRepository(appContext)
                    val rows = ArrayList<WatchHistoryEntity>()
                    var offset = 0
                    while (rows.size < SHELF_MAX_ROWS) {
                        val page = repo.getHistoryPage(SHELF_PAGE_SIZE, offset)
                        rows += page
                        if (page.size < SHELF_PAGE_SIZE) break
                        offset += page.size
                    }
                    rows.toList()
                }.getOrDefault(emptyList())
            }
            val (localItems, localLists, localListItems) = withContext(Dispatchers.IO) {
                val lists = LocalLibraryStore.userLists(appContext)
                Triple(
                    LocalLibraryStore.myList(appContext),
                    lists,
                    // One parse of the personal-lists blob for every local list's
                    // items, instead of one parse per list.
                    LocalLibraryStore.allListItems(appContext)
                )
            }
            localListFlatCache = localListItems
            val gatedLocal = kidsFiltered(mergeById(localItems))
            canonicalLocal = gatedLocal
            canonicalAll = kidsFiltered(
                mergeAllSources(listOf(gatedLocal, canonicalWatchlist, localListItems))
            )
            val shelfItems = historyShelfFiltered(shelfRows)
            _uiState.value = _uiState.value.copy(
                loading = false,
                lists = localLists + _uiState.value.lists.filter { !it.source.isLocalList },
                historyShelfItems = shelfItems
            )
            // The local half changed, and ALL is merged from it - the other two
            // are exactly as they were (spec 2026-11-18, Library F2).
            pushDisplay(setOf(DisplaySection.ALL, DisplaySection.LOCAL))

            val simklConnected =
                simklRepository.isConfigured() && simklRepository.hasToken()
            val mdbListConfigured = MdbListClient.isConfigured(appContext)
            val traktConnected =
                traktRepository.isConfigured() && traktRepository.hasToken()

            // Which trackers failed to answer at all. A failed fetch is filed
            // as an empty list below (the tab must not break over one dead
            // tracker), and this set is what keeps that from being reported to
            // the viewer as "your watchlist is empty" (see
            // [libraryWatchlistEmptyText]).
            val failedRemotes = mutableSetOf<LibraryRemote>()

            // WATCHLIST merge: Simkl plan-to-watch + MDBList watchlist + Trakt
            // watchlist.
            val simklItems = if (simklConnected) {
                val read = runCatchingCancellable { simklRepository.getWatchlistRead() }
                    .onFailure {
                        Log.w(
                            TAG,
                            "Simkl watchlist fetch failed: ${it.message}"
                        )
                        failedRemotes += LibraryRemote.SIMKL
                    }
                    .getOrNull()
                if (read?.animePartial == true) {
                    Log.w(TAG, "Simkl anime plan-to-watch leg failed")
                    failedRemotes += LibraryRemote.SIMKL
                }
                read?.items.orEmpty()
            } else {
                emptyList()
            }

            val mdbListWatchlist = if (mdbListConfigured) {
                // A null is an INCOMPLETE walk (see
                // MdbListClient.getWatchlist), which this row treats like a
                // failed fetch rather than rendering a truncated list as the
                // whole watchlist - including in the empty state, so the two
                // ways of not getting an answer report the same way.
                val entries = runCatchingCancellable {
                    MdbListClient.getWatchlist(appContext)
                }.onFailure {
                    Log.w(TAG, "MDBList watchlist fetch failed: ${it.message}")
                }.getOrNull()
                if (entries == null) failedRemotes += LibraryRemote.MDBLIST
                entries.orEmpty().map { entry ->
                    LibraryItem(
                        source = LibrarySource.MDBLIST_WATCHLIST,
                        mediaType = entry.mediaType,
                        title = entry.title ?: "Untitled",
                        year = entry.year,
                        posterUrl = entry.poster,
                        imdbId = entry.imdbId,
                        tmdbId = entry.tmdbId
                    )
                }
            } else {
                emptyList()
            }

            val traktWatchlist = if (traktConnected) {
                runCatchingCancellable { traktRepository.watchlist() }
                    .onFailure {
                        Log.w(TAG, "Trakt watchlist fetch failed: ${it.message}")
                        failedRemotes += LibraryRemote.TRAKT
                    }
                    .getOrDefault(emptyList())
                    .mapNotNull { entry ->
                        traktLibraryItem(entry, LibrarySource.TRAKT_WATCHLIST)
                    }
            } else {
                emptyList()
            }

            // Whether the read ANSWERED, as opposed to answered with no lists.
            // A failed or unconfigured source knows nothing about which lists
            // still exist, so it is not allowed to prune a Home rail or close
            // the open list (see liveListIds below).
            var mdbListsAnswered = false
            val mdbLists = if (mdbListConfigured) {
                // OrNull, not the flattening read: an unreachable MDBList must
                // not look like "this account has no lists", or the reconcile
                // below would drop every MDBList pin on an offline start.
                runCatchingCancellable {
                    MdbListClient.getUserListsOrNull(appContext)
                }.onFailure {
                    Log.w(TAG, "MDBList lists fetch failed: ${it.message}")
                }.getOrNull()?.also {
                    mdbListsAnswered = true
                }?.map { list ->
                    LibraryList(
                        id = list.id,
                        name = list.name,
                        itemCount = list.itemCount,
                        source = LibrarySource.MDBLIST_LIST
                    )
                }.orEmpty()
            } else {
                emptyList()
            }

            // The MDBList half of the same rule: a liked list is a row, and its
            // removal is the unlike. MDBList sends the account's own lists and
            // the liked ones as separate reads, and a list can be both - the id
            // dedupe below keeps one row for it, the own-list one.
            var mdbLikedAnswered = false
            val mdbLiked = if (mdbListConfigured) {
                runCatchingCancellable { MdbListClient.likedPublicLists(appContext) }
                    .onFailure {
                        Log.w(TAG, "MDBList liked lists fetch failed: ${it.message}")
                    }
                    .getOrNull()
                    ?.let { answer ->
                        // Batch B1: only a Loaded answer is "answered". A
                        // Failed/Blocked answer must not prune a pin.
                        val loaded = answer as? PublicListsAnswer.Loaded
                        mdbLikedAnswered = loaded != null
                        loaded?.value
                    }
                    .orEmpty()
                    .filterNot { card ->
                        val id = card.ref.toIntOrNull() ?: return@filterNot false
                        mdbLists.any { it.id == id }
                    }
                    // The great builder the launch reconcile reads too: the
                    // row's shelf id is half of every pin spelling the prune
                    // has to recognise (see likedListRow).
                    .map { card -> likedListRow(LibrarySource.MDBLIST_LIST, card) }
            } else {
                emptyList()
            }

            var traktListsAnswered = false
            // The refs a liked card is matched against below. An own list is
            // addressed by its slug here, while a liked card carries the numeric
            // id (the only form `lists/{id}` accepts), so both forms of every
            // owned list are kept - or a list that is both owned and liked would
            // draw two rows with two different promises behind their delete.
            val traktOwnedRefs = HashSet<String>()
            val traktLists = if (traktConnected) {
                runCatchingCancellable {
                    traktRepository.userLists().mapNotNull { list ->
                        val traktId = list.ids?.trakt ?: 0
                        val remoteId = list.ids?.slug ?: traktId.takeIf { it > 0 }?.toString()
                        val name = list.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        if (remoteId.isNullOrBlank()) return@mapNotNull null
                        traktOwnedRefs += remoteId
                        traktId.takeIf { it > 0 }?.let { traktOwnedRefs += it.toString() }
                        LibraryList(
                            id = traktListShelfId(traktId),
                            name = name,
                            itemCount = list.itemCount ?: 0,
                            source = LibrarySource.TRAKT_LIST,
                            remoteId = remoteId
                        )
                    }
                }.onSuccess {
                    traktListsAnswered = true
                }.onFailure {
                    Log.w(TAG, "Trakt lists fetch failed: ${it.message}")
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }

            // Public lists SAVED by liking them (Settings → Trakt → Trakt public
            // lists) are rows on the same rail as the account's own: saving is
            // what puts one in Library, and this read is how it stays live - the
            // provider keeps serving it, so edits the owner makes show up on the
            // next refresh (spec F4).
            var traktLikedAnswered = false
            val traktLiked = if (traktConnected) {
                runCatchingCancellable { traktRepository.likedPublicLists() }
                    .onFailure {
                        Log.w(TAG, "Trakt liked lists fetch failed: ${it.message}")
                    }
                    .getOrNull()
                    ?.let { answer ->
                        // Batch B1: only a Loaded answer is "answered".
                        val loaded = answer as? PublicListsAnswer.Loaded
                        traktLikedAnswered = loaded != null
                        loaded?.value
                    }
                    .orEmpty()
                    // A list the account also OWNS has already been drawn from
                    // the read above, with its hard-delete meaning; drawing it
                    // again would offer two rows for one list with two different
                    // promises behind their delete.
                    .filterNot { card -> card.ref in traktOwnedRefs }
                    .map { card -> likedListRow(LibrarySource.TRAKT_LIST, card) }
            } else {
                emptyList()
            }

            // Trakt's two pinned system shelves: read live on each Library
            // refresh, never merged into ALL/MY LIST/WATCHLIST. A failed read
            // keeps the last known count for this profile/process, or omits
            // the row when there is none; a genuine empty answer shows 0.
            val traktCollectionResult = if (traktConnected) {
                runCatchingCancellable { traktRepository.collection() }
                    .onFailure {
                        Log.w(TAG, "Trakt collection fetch failed: ${it.message}")
                    }
                    .getOrNull()
            } else {
                null
            }
            val traktFavoritesResult = if (traktConnected) {
                runCatchingCancellable { traktRepository.favorites() }
                    .onFailure {
                        Log.w(TAG, "Trakt favorites fetch failed: ${it.message}")
                    }
                    .getOrNull()
            } else {
                null
            }
            val traktCollectionAnswered = traktCollectionResult?.answered == true
            val traktFavoritesAnswered = traktFavoritesResult?.answered == true
            val traktCollectionCount = if (traktCollectionAnswered) {
                traktCollectionResult!!.entries.count { entry ->
                    traktLibraryItem(entry, LibrarySource.TRAKT_COLLECTION) != null
                }.also { count -> traktCollectionLastCount = count }
            } else {
                traktCollectionLastCount
            }
            val traktFavoritesCount = if (traktFavoritesAnswered) {
                traktFavoritesResult!!.entries.count { entry ->
                    traktLibraryItem(entry, LibrarySource.TRAKT_FAVORITES) != null
                }.also { count -> traktFavoritesLastCount = count }
            } else {
                traktFavoritesLastCount
            }
            val traktCollectionRow = if (traktConnected && traktCollectionCount != null) {
                traktShelfLibraryList(LibrarySource.TRAKT_COLLECTION, traktCollectionCount)
            } else {
                null
            }
            val traktFavoritesRow = if (traktConnected && traktFavoritesCount != null) {
                traktShelfLibraryList(LibrarySource.TRAKT_FAVORITES, traktFavoritesCount)
            } else {
                null
            }
            if (traktConnected) {
                val status = when {
                    traktCollectionResult == null || traktFavoritesResult == null -> "failed"
                    traktCollectionResult.status == TraktShelfReadStatus.FAILED ||
                        traktFavoritesResult.status == TraktShelfReadStatus.FAILED -> "failed"
                    traktCollectionResult.status == TraktShelfReadStatus.PARKED ||
                        traktFavoritesResult.status == TraktShelfReadStatus.PARKED -> "parked"
                    else -> "ok"
                }
                TraktShelfDiagnostics.record(
                    collection = traktCollectionRow?.itemCount ?: 0,
                    favorites = traktFavoritesRow?.itemCount ?: 0,
                    status = status
                )
            } else {
                TraktShelfDiagnostics.clear()
            }

            // Simkl's pinned On Hold / Dropped shelves (spec 2026-12-16, F2).
            // Read live, never merged into ALL, and fail-soft: a failed read
            // keeps the last known count for this profile/process, or omits the
            // row when there is none.
            val simklHoldResult = if (simklConnected) {
                runCatchingCancellable {
                    simklRepository.getSimklStatusShelf(SimklStatusRules.HOLD)
                }.onFailure { Log.w(TAG, "Simkl hold shelf failed: ${it.message}") }.getOrNull()
            } else {
                null
            }
            val simklDroppedResult = if (simklConnected) {
                runCatchingCancellable {
                    simklRepository.getSimklStatusShelf(SimklStatusRules.DROPPED)
                }.onFailure { Log.w(TAG, "Simkl dropped shelf failed: ${it.message}") }.getOrNull()
            } else {
                null
            }
            val simklHoldAnswered = simklHoldResult?.answered == true
            val simklDroppedAnswered = simklDroppedResult?.answered == true
            val simklHoldCount = if (simklHoldAnswered) {
                simklHoldResult!!.items.size.also { simklHoldLastCount = it }
            } else {
                simklHoldLastCount
            }
            val simklDroppedCount = if (simklDroppedAnswered) {
                simklDroppedResult!!.items.size.also { simklDroppedLastCount = it }
            } else {
                simklDroppedLastCount
            }
            val simklHoldRow = if (simklConnected && simklHoldCount != null) {
                simklShelfLibraryList(LibrarySource.SIMKL_ON_HOLD, simklHoldCount)
            } else {
                null
            }
            val simklDroppedRow = if (simklConnected && simklDroppedCount != null) {
                simklShelfLibraryList(LibrarySource.SIMKL_DROPPED, simklDroppedCount)
            } else {
                null
            }

            // Simkl custom lists (beta, PRO/VIP gate, F3): rows only while
            // Simkl is connected. The premium verdict is cached with a TTL so
            // free accounts never get repeat probing or an upsell dialog.
            var simklListsAnswered = false
            var simklCustomRows = emptyList<LibraryList>()
            var simklPremiumRow: LibraryList? = null
            if (simklConnected) {
                val userId = runCatchingCancellable { simklRepository.customListsUserId() }
                    .getOrNull()
                if (!userId.isNullOrBlank()) {
                    val customResult = runCatchingCancellable {
                        simklRepository.getSimklCustomLists(userId)
                    }.onFailure { Log.w(TAG, "Simkl custom lists failed: ${it.message}") }.getOrNull()
                    if (customResult?.answered == true) {
                        simklListsAnswered = true
                        if (customResult.premiumOnly) {
                            simklPremiumRow = LibraryList(
                                id = simklListShelfId(SimklShelfReadRules.PREMIUM_REMOTE_ID),
                                name = SimklShelfReadRules.PREMIUM_ROW_TITLE,
                                itemCount = 0,
                                source = LibrarySource.SIMKL_LIST,
                                remoteId = SimklShelfReadRules.PREMIUM_REMOTE_ID
                            )
                        } else {
                            simklCustomRows = customResult.lists.map { list ->
                                LibraryList(
                                    id = simklListShelfId(list.id),
                                    name = list.name,
                                    itemCount = list.itemCount,
                                    source = LibrarySource.SIMKL_LIST,
                                    remoteId = list.id
                                )
                            }
                        }
                    }
                }
            }
            if (!simklConnected) {
                SimklListsDiagnostics.clear()
            }

            // BingeCat, read-only: its rows join the same watchlist merge the
            // trackers feed, and its lists become shelves beside theirs. The
            // repository answers null rather than an empty list when nothing
            // could be read (and keeps its own stale snapshot), so a 429 leaves
            // the section exactly as it was instead of blanking it.
            //
            // Every read behind this is profile-scoped by construction: no
            // mapping means no request at all (see BingeCatRepository.isReady),
            // which is what keeps a kids profile from inheriting another
            // profile's BingeCat rows.
            val bingecatReady = bingecatRepository.isReady()
            // Before the call, so the answer's stamp can say whether this read
            // actually reached BingeCat (see liveListIds).
            val bingecatReadAt = System.currentTimeMillis()
            val bingecatSnapshot = if (bingecatReady) {
                runCatchingCancellable { bingecatRepository.snapshot() }
                    .onFailure {
                        Log.w(TAG, "BingeCat snapshot failed: ${it.message}")
                        failedRemotes += LibraryRemote.BINGECAT
                    }
                    .getOrNull()
            } else {
                null
            }
            if (bingecatReady && bingecatSnapshot == null) {
                failedRemotes += LibraryRemote.BINGECAT
            }
            val bingecatWatchlist = bingecatSnapshot?.watchlist.orEmpty().mapNotNull { row ->
                bingecatLibraryItem(row, LibrarySource.BINGECAT_WATCHLIST)
            }
            val bingecatSaved = bingecatSnapshot?.saved.orEmpty().mapNotNull { row ->
                bingecatLibraryItem(row, LibrarySource.BINGECAT_SAVED)
            }
            val bingecatLists = bingecatSnapshot?.lists.orEmpty()
                .mapIndexedNotNull { index, list ->
                    list.name.takeIf { it.isNotBlank() }?.let { name ->
                        LibraryList(
                            id = bingecatShelfId(index),
                            name = name,
                            itemCount = list.itemCount,
                            source = LibrarySource.BINGECAT_LIST,
                            remoteId = list.ref
                        )
                    }
                }

            // The anime trackers' own lists (spec 2026-11-13 F1). One read per
            // configured service - AniList and Kitsu by their saved username,
            // MAL by this profile's connection - and the same rail row every
            // other list gets, so the pin action and the Home rail are the ones
            // that already exist. A service without a username/connection is
            // simply absent: no row, no placeholder, nothing that opens to
            // nothing.
            val animeRead = runCatchingCancellable { AnimeLists.own(appContext) }
                .onFailure { Log.w(TAG, "Anime lists fetch failed: ${it.message}") }
                .getOrNull()
            val animeLists = animeRead?.lists.orEmpty().map { row ->
                LibraryList(
                    id = animeListShelfId(row.source, row.ref),
                    name = row.name,
                    itemCount = row.itemCount,
                    source = row.source,
                    remoteId = row.ref
                )
            }

            // The connected accounts' WATCHLISTS, as rows beside their lists.
            // A watchlist is the one list every account has, and until now it
            // had no row in this rail - only the merged WATCHLIST filter - so
            // it had nothing to pin to Home either (see LibraryHomeRails). The
            // count is the rows just read, so a row never claims more than the
            // filter it opens holds.
            val watchlistLists = buildList {
                if (simklConnected) {
                    add(watchlistLibraryList(LibrarySource.SIMKL_WATCHLIST, simklItems.size))
                }
                if (mdbListConfigured) {
                    add(
                        watchlistLibraryList(
                            LibrarySource.MDBLIST_WATCHLIST,
                            mdbListWatchlist.size
                        )
                    )
                }
                if (traktConnected) {
                    add(watchlistLibraryList(LibrarySource.TRAKT_WATCHLIST, traktWatchlist.size))
                }
                if (bingecatReady) {
                    add(
                        watchlistLibraryList(
                            LibrarySource.BINGECAT_WATCHLIST,
                            bingecatWatchlist.size + bingecatSaved.size
                        )
                    )
                }
            }

            // Watchlists last, so the lists the viewer made stay at the top of
            // the rail in the order they always had.
            // One row per list identity, first answer wins. The rail's lazy
            // column is keyed on that identity (see libraryListRowKey), and a
            // key used twice is a fatal crash (ANDROID-T). The sources already
            // try not to draw one list twice - an owned list that is also liked
            // is filtered out of the liked read - but the same saved list can
            // still arrive twice (an overlapping page), so the rail's own data
            // is what guarantees each identity appears once.
            // Collection and Favorites are pinned above every other list;
            // watchlists stay last. Distinct by row identity keeps a user
            // list literally named "Collection" as a separate row.
            val systemLists = listOfNotNull(
                traktCollectionRow,
                traktFavoritesRow,
                simklHoldRow,
                simklDroppedRow
            )
            val simklPersonalRows = simklCustomRows + listOfNotNull(simklPremiumRow)
            val lists = libraryListsWithSimklShelves(
                shelves = systemLists,
                lists = simklPersonalRows + localLists + mdbLists + mdbLiked + traktLists +
                    traktLiked + bingecatLists + animeLists + watchlistLists
            )

            // The list sources that ANSWERED this refresh, and the ids each of
            // them still has. A source that failed, is not configured or is not
            // connected is simply absent - see withoutVanishedPins: an
            // unanswered read must never read as "the list is gone".
            val liveListIds = buildMap {
                // Both reads behind a source must have answered before its id
                // set is published: the liked set is part of the same row list
                // now, so an own-lists answer with the liked read failed would
                // otherwise read every saved community list as gone and prune
                // its rail.
                // Each row contributes its CURRENT id beside every spelling a
                // pin for it may carry (see libraryHomeRailLiveList): a pin
                // written under an older spelling is re-pointed by the
                // reconcile instead of being read as a deleted list.
                // Trakt's system shelves: only an answered read may prune a
                // pin, so an outage leaves any existing Home pin alone.
                if (traktCollectionAnswered && traktCollectionRow != null) {
                    put(
                        LibrarySource.TRAKT_COLLECTION.name,
                        listOf(libraryHomeRailLiveList(traktCollectionRow))
                    )
                }
                if (traktFavoritesAnswered && traktFavoritesRow != null) {
                    put(
                        LibrarySource.TRAKT_FAVORITES.name,
                        listOf(libraryHomeRailLiveList(traktFavoritesRow))
                    )
                }
                if (simklHoldAnswered && simklHoldRow != null) {
                    put(
                        LibrarySource.SIMKL_ON_HOLD.name,
                        listOf(libraryHomeRailLiveList(simklHoldRow))
                    )
                }
                if (simklDroppedAnswered && simklDroppedRow != null) {
                    put(
                        LibrarySource.SIMKL_DROPPED.name,
                        listOf(libraryHomeRailLiveList(simklDroppedRow))
                    )
                }
                if (simklListsAnswered) {
                    put(
                        LibrarySource.SIMKL_LIST.name,
                        simklPersonalRows.map { libraryHomeRailLiveList(it) }
                    )
                }
                if (mdbListsAnswered && mdbLikedAnswered) {
                    put(
                        LibrarySource.MDBLIST_LIST.name,
                        (mdbLists + mdbLiked).map { libraryHomeRailLiveList(it) }
                    )
                }
                if (traktListsAnswered && traktLikedAnswered) {
                    put(
                        LibrarySource.TRAKT_LIST.name,
                        (traktLists + traktLiked).map { libraryHomeRailLiveList(it) }
                    )
                }
                // BingeCat is stale-while-revalidate: snapshot() answers with
                // cached rows - and keeps them after a FAILED revalidation - so
                // "non-null" does not mean "the site was asked". Only a
                // snapshot this refresh actually fetched may prune a pin, or a
                // 30-minute-old cache missing a list created elsewhere would
                // delete a live rail. And `listsComplete`, because a refresh
                // stamps a snapshot whose lists leg failed too: a partial
                // answer is not the account's whole list set.
                if (bingecatReady && bingecatSnapshot != null &&
                    bingecatSnapshot.listsComplete &&
                    bingecatSnapshot.refreshedAtMs >= bingecatReadAt
                ) {
                    // BingeCat pins are addressed by the list REF (spec
                    // 2026-12-10, F2), so a row the service answered without
                    // one names no healthy pin. And a read whose every list was
                    // filtered out is UNANSWERED, not an empty account (F1):
                    // contributing an empty set here would let one bad read
                    // prune every BingeCat rail.
                    val liveRows = bingecatLists
                        .map { libraryHomeRailLiveList(it) }
                        .filter { row -> row.spellings.isNotEmpty() }
                    if (liveRows.isNotEmpty() || bingecatSnapshot.lists.isEmpty()) {
                        put(LibrarySource.BINGECAT_LIST.name, liveRows)
                    }
                }
                // The anime sources join on the same rule: only a service that
                // ANSWERED contributes its id set. A missing username, a private
                // profile or a failed read stays out, so an unanswered read
                // cannot prune a pin (withoutVanishedPins).
                animeRead?.answered?.forEach { source ->
                    put(
                        source.name,
                        animeLists.filter { it.source == source }
                            .map { libraryHomeRailLiveList(it) }
                    )
                }
            }

            if (version != requestVersion) return@launch

            // A list deleted on a website takes its Home rail with it: the
            // absence from this read is the only signal the app gets, and the
            // pinned row would otherwise be a promise about a list that no
            // longer exists anywhere. Best-effort - a prefs failure must not
            // cost the Library its rows.
            runCatching { LibraryHomeRails.reconcilePins(appContext, liveListIds) }
                .onFailure { Log.w(TAG, "Home rail reconcile failed: ${it.message}") }

            // And it must not stay OPEN: its pane would keep a title naming a
            // list that is gone, and every read of it would answer with
            // nothing. Closed back to the merged view - where pressing back
            // after deleting a list here leaves the viewer. Only a source that
            // answered can close it, so a dead Trakt cannot throw the viewer
            // out of the list they were reading.
            val openList = _uiState.value.selectedList
            if (openList != null &&
                liveListIds[openList.source.name]
                    ?.any { live -> libraryHomeRailId(openList) in live.spellings } == false
            ) {
                _uiState.value = _uiState.value.copy(selectedList = null)
            }

            // BingeCat's rows are folded into the same merge, around the
            // tracker expression this branch has always had (see the comment
            // below): nested mergeById is idempotent, so they dedupe exactly as
            // they would in one pass, and the tombstone filter still covers
            // them.
            val watchlistMerged = kidsFiltered(
                // What My List was told to forget stays forgotten HERE too.
                //
                // The merge used to take every tracker row at face value, so a
                // title removed on purpose - by the stamped cleanup, by a
                // review confirmation, by the untick screen - came straight back
                // into the Library wearing its Simkl/MDBList/Trakt tag: the
                // local row was gone, the tracker copy was not, and nothing
                // compared the two. The tombstone record is that comparison,
                // and this is the one screen that makes it: the removal is the
                // viewer's decision, and it outranks a remote watchlist entry.
                //
                // Filtered AFTER mergeById so one pass covers all three
                // tracker sources, and scoped to this screen: personal lists,
                // Continue Watching / Up Next / Upcoming cards, Detail's
                // local-list state and every other profile's view are
                // untouched (their own records govern them).
                LibraryTombstones.removedFrom(
                    mergeById(
                        mergeById(simklItems + mdbListWatchlist + traktWatchlist) +
                            bingecatWatchlist + bingecatSaved
                    ),
                    LocalLibraryStore.tombstones(appContext)
                )
            )

            // Canonical rows: ALL merges My List + watchlists + every local
            // personal list, local rows winning over remote duplicates. The
            // local rows (and localListFlatCache) were already published
            // above; only the remote halves are new here.
            canonicalWatchlist = watchlistMerged
            // Keep the OPEN personal list's rows: refresh used to blank them
            // here and never reload, so the items pane went empty until the
            // list was reselected (see LS-P2-17). Re-derived on THIS refresh's
            // request version, so it cannot race the list loader.
            canonicalListItems = _uiState.value.selectedList
                ?.let { fetchListItems(it) }
                ?: emptyList()
                                canonicalAll = kidsFiltered(
                        mergeAllSources(
                            listOf(
                                kidsFiltered(mergeById(localItems)),
                                watchlistMerged,
                                localListItems
                            )
                        )
                    )

            _uiState.value = _uiState.value.copy(
                loading = false,
                // The remote half has answered (successfully or not), so the
                // empty state may now speak for it. The open list's rows were
                // re-derived on this refresh's own version just above, so a
                // switch this refresh superseded is answered rather than left
                // loading (spec F2).
                remoteLoading = false,
                listLoading = false,
                failedRemotes = failedRemotes,
                lists = lists,
                simklConnected = simklConnected,
                mdbListConfigured = mdbListConfigured,
                traktConnected = traktConnected,
                bingecatConnected = bingecatReady,
                bingecatNeedsReconnect = bingecatRepository.needsReconnect()
            )
            // The remote watchlist arrived, so ALL and WATCHLIST changed, and
            // this refresh re-derived the OPEN list's rows too (LS-P2-17, just
            // above) - the local one did not (spec 2026-11-18, Library F2).
            pushDisplay(
                setOf(DisplaySection.ALL, DisplaySection.WATCHLIST, DisplaySection.SELECTED)
            )

            // Enrichment pass: kids filter + ratings + watched badges.
            // canonicalAll is the superset (local + watchlist + local lists).
            //
            // The BingeCat watched set comes from the snapshot this refresh has
            // ALREADY read (spec 2026-11-28, F2): no new call, no new cache. It
            // is empty when BingeCat is not ready or the read failed, which
            // leaves every badge exactly as it was.
            enrich(
                canonicalAll,
                version,
                bingeCatWatched = heldBingeCatHint(bingecatSnapshot?.watched),
                bingeCatEpisodes = bingeCatEpisodes
            )

            // F2/F3 (spec 2026-11-29, audit G9): the set handed over above is
            // ONE page of history, so it can only mark recent titles and it
            // carries no episodes to count. The badges want the walked
            // timeline, so it is read behind the painted rows and re-enriches
            // this batch when it lands.
            loadBingeCatBadges(canonicalAll, version)
        }
    }

    /**
     * Reads BingeCat's walked timeline in the background and re-runs the badge
     * pass for the batches waiting on it (spec 2026-11-29, audit G9 F2/F3).
     *
     * Two gaps close here, and they are the same gap seen twice:
     *
     *  - the title-level set the snapshot carries is ONE page, so a series with
     *    a backlog and a finished one wear the same checkmark - the eye needs
     *    per-episode pairs to count the aired run; and
     *  - a title whose last play is months of history old is not in that page at
     *    all, which is why opening its own BingeCat list could show no badge
     *    while ALL showed one.
     *
     * Behind the paint, never in front of it: `cachedSnapshot()` stays the
     * first-paint hint (2026-11-28, F2) and a paged walk must not hold a pane.
     * One walk at a time - a pane opened while the ALL batch is walking queues
     * behind it rather than paying for a second history read - and a failed or
     * truncated walk changes nothing, so no badge is ever taken away by a read
     * that did not answer.
     */
    private fun loadBingeCatBadges(items: List<LibraryItem>, version: Int) {
        if (items.isEmpty() || !bingecatRepository.isReady()) return

        if (bingeCatEpisodesJob?.isActive == true) {
            pendingBingeCatBadgeBatches += items to version
            return
        }

        bingeCatEpisodesJob =
            viewModelScope.launch {
                val snapshot =
                    runCatchingCancellable { bingecatRepository.watchedHistorySnapshot() }
                        .getOrNull()
                if (snapshot == null) return@launch

                bingeCatEpisodes = snapshot
                val hint = heldBingeCatHint(bingecatRepository.cachedSnapshot()?.watched)
                (listOf(items to version) + pendingBingeCatBadgeBatches).forEach { (rows, v) ->
                    enrich(rows, v, bingeCatWatched = hint, bingeCatEpisodes = snapshot)
                }
                pendingBingeCatBadgeBatches.clear()
            }
    }

    /**
     * Re-fetches just the lists rail (after local-list mutations).
     *
     * Version-guarded like every other read in this file: a mutation landing
     * while a full [refresh] is in flight used to publish this path's (older)
     * lists snapshot wholesale - resurrecting a just-deleted list or dropping a
     * just-created one until the next refresh - and its read-modify-write on the
     * watchlist rows was equally unguarded. Taking a version SUPERSEDES the
     * in-flight refresh, which is what the sibling list loader does too: the
     * mutation's answer is the newer truth, and the refresh's publish is skipped
     * rather than allowed to overwrite it.
     */
    private fun refreshListsOnly(
        keepPin: LibraryHomeRailPin? = null,
        /**
         * A list just CREATED on this source, by name: once the refreshed rail
         * publishes, the first row matching it is selected (spec F4). The
         * selection filling the pane is the create's confirmation - the local
         * branch has always selected the list it made, and a remote create's
         * row only exists in this read's answer, so it cannot be selected
         * before it.
         */
        selectCreated: Pair<LibrarySource, String>? = null
    ) {
        val version = ++requestVersion
        viewModelScope.launch {
            val appContext = getApplication<Application>()
            // Each leg below is also the answer to "which lists still exist",
            // so it says whether it ANSWERED: the pin prune at the end of this
            // path (spec F2) may only drop a rail for a source that answered
            // (see withoutVanishedPins), and a failed or unconfigured read must
            // never read as "the list is gone".
            val localLists = LocalLibraryStore.userLists(appContext)
            val mdbListConfigured = MdbListClient.isConfigured(appContext)
            val mdbLists = if (mdbListConfigured) {
                runCatchingCancellable {
                    MdbListClient.getUserLists(appContext).map { list ->
                        LibraryList(
                            id = list.id,
                            name = list.name,
                            itemCount = list.itemCount,
                            source = LibrarySource.MDBLIST_LIST
                        )
                    }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val traktLists = if (
                traktRepository.isConfigured() && traktRepository.hasToken()
            ) {
                runCatchingCancellable {
                    traktRepository.userLists().mapNotNull { list ->
                        val traktId = list.ids?.trakt ?: 0
                        val remoteId = list.ids?.slug ?: traktId.takeIf { it > 0 }?.toString()
                        val name = list.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        if (remoteId.isNullOrBlank()) return@mapNotNull null
                        LibraryList(
                            id = traktListShelfId(traktId),
                            name = name,
                            itemCount = list.itemCount ?: 0,
                            source = LibrarySource.TRAKT_LIST,
                            remoteId = remoteId
                        )
                    }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            // BingeCat shelves survive a local-list mutation too: this path
            // replaces the rail wholesale, so leaving them out would make every
            // rename/delete on this device drop the BingeCat lists until the
            // next full refresh. `snapshot()` is TTL-cached, so an ordinary
            // local-list mutation costs no request - and a BingeCat create or
            // delete (which drops that cache) re-reads here, which is the only
            // way the new/removed list reaches the rail in the same breath.
            val bingecatReadAt = System.currentTimeMillis()
            val bingecatSnapshot = runCatchingCancellable {
                bingecatRepository.snapshot()
            }.getOrNull()
            val bingecatLists = bingecatSnapshot?.lists.orEmpty()
                .mapIndexedNotNull { index, list ->
                    list.name.takeIf { it.isNotBlank() }?.let { name ->
                        LibraryList(
                            id = bingecatShelfId(index),
                            name = name,
                            itemCount = list.itemCount,
                            source = LibrarySource.BINGECAT_LIST,
                            remoteId = list.ref
                        )
                    }
                }
            // The anime shelves survive a local-list mutation the way the
            // watchlists do: carried over from the last full refresh rather
            // than re-read. This path is a local write, which cannot change what
            // an account's anime lists hold - and a re-read here would put three
            // services' reads (Kitsu's deliberately paced ones included) on the
            // back of a rename.
            val animeLists = _uiState.value.lists.filter { it.source.isAnimeList }
            if (version != requestVersion) {
                // A newer request owns the screen now, and the refresh this path
                // superseded will never publish - so ITS "remotes are still
                // loading" flag has to be cleared here, or it stays up with
                // nothing behind it.
                if (_uiState.value.remoteLoading) {
                    _uiState.value = _uiState.value.copy(remoteLoading = false)
                }
                return@launch
            }

            // The ids each source still has, for the pin prune below - and the
            // same rule the full refresh's map follows: only a source that
            // ANSWERED is in here, and only when this path read its WHOLE set.
            //
            // BingeCat qualifies when the snapshot was FETCHED during this pass:
            // a rename drops its cache, so the read right after one is the
            // site's answer, while a cached snapshot from before the rename
            // still names the old ref and would prune the pin the rename just
            // wrote.
            //
            // MDBList and Trakt are ABSENT, exactly as they are in the full
            // refresh's map: the reads here are the account's own lists, and the
            // liked/saved community lists are not part of this path. Counting
            // them as "live" would prune every pinned saved list - and their
            // renames do not need the prune at all, because F1 takes the new id
            // from the rename's own answer. Local lists are absent for the same
            // reason the full refresh leaves them out: their pins follow the
            // deletion tombstones (dropLocalPins), not a lists read.
            val liveListIds = buildMap {
                if (bingecatSnapshot != null && bingecatSnapshot.listsComplete &&
                    bingecatSnapshot.refreshedAtMs >= bingecatReadAt
                ) {
                    put(
                        LibrarySource.BINGECAT_LIST.name,
                        bingecatLists.map { libraryHomeRailLiveList(it) }
                    )
                }
                // Anime sources are ABSENT here, exactly as MDBList and Trakt
                // are: this path carries their rows over rather than reading
                // them, so it knows nothing about which of their lists still
                // exist. The full refresh's map and the launch reconcile own
                // that answer; counting a carry-over as live would be a prune
                // against a snapshot.
            }
            // The pin the rename in this breath just wrote is kept even if this
            // read has not caught up with it yet: the pin is the newer answer,
            // and dropping the rail because a list read lagged the write would
            // be the fix un-doing itself.
            val liveForPrune = keepPin?.let { pin ->
                liveListIds[pin.source]?.let { live ->
                    liveListIds + (pin.source to (live + LibraryHomeRailLiveList(pin.id, setOf(pin.id))))
                } ?: liveListIds
            } ?: liveListIds

            // F2: this refresh is a rename's own read, so it prunes in the same
            // breath - not at the next launch, where the launch reconcile's
            // fresh-snapshot guard may decline to prune and the ghost rail
            // survives. Best-effort, like the full refresh's.
            runCatching { LibraryHomeRails.reconcilePins(appContext, liveForPrune) }
                .onFailure { Log.w(TAG, "Home rail reconcile failed: ${it.message}") }

            // The watchlist rows keep the counts the full refresh gave them:
            // this path is a local-list mutation, which cannot change what an
            // account's watchlist holds (and must not drop the rows, or every
            // rename here would take the pinnable watchlists away until the
            // next full refresh).
            // F3a: the rail is rebuilt from the source's answer, so the ids in
            // it are NEW - a BingeCat row's id is its index in the snapshot
            // (see bingecatShelfId), and deleting one list renumbers every
            // later one. The held selection is therefore re-resolved by the
            // identity that survives a refresh (sameListAs: source + remoteId,
            // else id), so the rail's highlight stays on the list the viewer is
            // reading. No match (the list vanished - a website deleted it) keeps
            // the selection as it was: a refresh must never kick the viewer out.
            val refreshed =
                _uiState.value.lists.filter {
                    it.source.isSystemShelf || it.source == LibrarySource.SIMKL_LIST
                } +
                    localLists + mdbLists + traktLists + bingecatLists + animeLists +
                    _uiState.value.lists.filter { it.source.isWatchlistSource }
            val openList = _uiState.value.selectedList
            val resolvedOpen = openList?.let { held ->
                refreshed.firstOrNull { it.sameListAs(held) } ?: held
            }
            // F2: this read superseded whatever was in flight, and it does not
            // fetch list items itself - so a list switch whose load it replaced
            // is re-issued here, on this refresh's own fresh selection, rather
            // than leaving the pane cleared with no loading state behind it.
            val wasSwitching = _uiState.value.listLoading

            _uiState.value = _uiState.value.copy(
                lists = refreshed,
                selectedList = resolvedOpen,
                listLoading = false
            )

            // F4: the create's own row, by source and name - the first match,
            // because a duplicate name selects the first list too. No match (the
            // service normalized the name, or the read raced the write) leaves
            // the selection alone; a wrong list is never opened.
            val created = selectCreated?.let { (source, name) ->
                refreshed.firstOrNull {
                    it.source == source && it.name.equals(name, ignoreCase = true)
                }
            }
            when {
                created != null -> selectList(created)
                wasSwitching && resolvedOpen != null -> loadListItems(resolvedOpen)
            }
        }
    }

    /** One account's watchlist as a row of the personal-lists rail. */
    private fun watchlistLibraryList(source: LibrarySource, itemCount: Int) = LibraryList(
        id = watchlistShelfId(source),
        name = source.watchlistTitle,
        itemCount = itemCount,
        source = source,
        remoteId = WATCHLIST_REMOTE_ID
    )

    private fun rebindLanguageIfChanged(): Boolean {
        val tag = com.kennyb1201.kbstream.data.tmdb.TmdbLanguage.cacheTag()
        val previous = lastEnrichmentLanguageTag
        lastEnrichmentLanguageTag = tag
        if (previous == null || previous == tag) return false
        listItemsCache.clear()
        val state = _uiState.value
        _uiState.value = state.copy(
            titles = emptyMap(),
            posters = emptyMap()
        )
        return true
    }

    private fun listItemsCacheKey(list: LibraryList): String =
        "${com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id.orEmpty()}|" +
            "${list.source.name}|${list.id}|${list.remoteId.orEmpty()}"

    private fun loadListItems(list: LibraryList) {
        // Increment, do not just read: switching lists A -> B quickly left both
        // loads on ONE version, so if A's slower fetch landed last it overwrote
        // B's pane (see LS-P2-1). refresh() bumps the version the same way.
        val version = ++requestVersion
        viewModelScope.launch {
            val items = fetchListItems(list)
            // A superseded fetch returns here WITHOUT clearing the loading flag:
            // the request that superseded it owns the pane and will clear it.
            if (version != requestVersion) return@launch
            listItemsCache[listItemsCacheKey(list)] = items
            while (listItemsCache.size > MAX_LIST_ITEMS_CACHE) {
                listItemsCache.keys.firstOrNull()?.let(listItemsCache::remove)
            }
            canonicalListItems = items
            _uiState.value = _uiState.value.copy(listLoading = false)
            // Only the pane that just loaded - and only ALL as well when the
            // list opened is a LOCAL one, whose rows it also carries
            // (spec 2026-11-18, Library F2).
            pushDisplay(sectionsTouching(items))
            // A BingeCat list opened on its own badges the same way the ALL and
            // WATCHLIST batches do, from the snapshot already on disk or in
            // memory - `cachedSnapshot()` never reaches the network (spec
            // 2026-11-28, F2).
            enrich(
                items,
                version,
                // The cached set is the FIRST-PAINT hint it always was: one page,
                // no network. The eye and the aged-out titles arrive with the
                // walked timeline below, once it lands.
                bingeCatWatched = heldBingeCatHint(bingecatRepository.cachedSnapshot()?.watched),
                bingeCatEpisodes = bingeCatEpisodes
            )

            // F3 (spec 2026-11-29, audit G9): the same full walk in the
            // background, so a title whose last play is more than a page of
            // history old badges here as well.
            loadBingeCatBadges(items, version)
        }
    }

    /**
     * The rows of [list] as the active profile may see them (spec audit
     * 2026-11-18, Library H1).
     *
     * This pane used to publish [fetchListItemsRaw] verbatim, so the kids ceiling
     * held on ALL / WATCHLIST and on Home's pinned rails but not here: the same
     * over-ceiling title was hidden in ALL and shown the moment its list was
     * opened - on every source, local included. The filter sits at the one door
     * both the refresh and the list-open path go through, so a future caller
     * cannot reopen the hole.
     */
    private suspend fun fetchListItems(list: LibraryList): List<LibraryItem> {
        // A read is starting, so the previous read's failure is not this read's
        // answer: the flag is cleared here, at the one door both the list-open
        // path and refresh go through (spec audit 2026-11-18, Library L1).
        if (_uiState.value.listReadFailed) {
            _uiState.value = _uiState.value.copy(listReadFailed = false)
        }
        return kidsFiltered(fetchListItemsRaw(list))
    }

    /**
     * Record that the open list could not be read (Library L1).
     *
     * `BingeCatRepository.listRows()` returns null for a list too large to walk
     * (the first 1,000 entries) and for any failed page, and both used to
     * collapse into an empty list: a 1,200-item list and a temporarily
     * unreachable service both drew exactly what a genuinely empty list draws,
     * with nothing to tap. The pane now says which one it is.
     */
    private fun noteListReadFailed() {
        if (!_uiState.value.listReadFailed) {
            _uiState.value = _uiState.value.copy(listReadFailed = true)
        }
    }

    /**
     * [fetchListItems] before the ceiling: local lists from disk, a personal
     * MDBList list from the tracker. Shared so a refresh can re-derive the open
     * list on its own request version instead of blanking it.
     */
    private suspend fun fetchListItemsRaw(list: LibraryList): List<LibraryItem> {
        val appContext = getApplication<Application>()
        if (list.source.isLocalList) return LocalLibraryStore.listItems(appContext, list.id)

        if (list.source == LibrarySource.BINGECAT_LIST) {
            val remoteId = list.remoteId ?: return emptyList()
            // null from listRows() is "could not read", never "no rows" (m24:
            // a walk past MAX_PAGES or a failed page both answer null).
            val rows = runCatchingCancellable {
                bingecatRepository.listRows(remoteId)
            }.onFailure {
                Log.w(TAG, "BingeCat list items fetch failed: ${it.message}")
            }.getOrNull()
            if (rows == null) {
                noteListReadFailed()
                return emptyList()
            }
            return rows.mapNotNull { row ->
                bingecatLibraryItem(
                    row = row,
                    source = LibrarySource.BINGECAT_LIST,
                    listId = list.id,
                    listName = list.name,
                    listRemoteId = remoteId
                )
            }
        }

        if (list.source == LibrarySource.TRAKT_LIST) {
            val remoteId = list.remoteId ?: return emptyList()
            // A SAVED community list is not this account's, so `me` does not
            // resolve it: Trakt's route is `/users/{user}/lists/{listId}/items`
            // and the {user} that owns a liked list is its author. The owner is
            // read from the liked-lists row (spec F5 names it anyway), and falls
            // back to `me` so an own list behaves exactly as before.
            val owner = list.owner?.takeIf { it.isNotBlank() } ?: "me"
            val entries = runCatchingCancellable {
                traktRepository.listItems(TraktListRef(user = owner, listId = remoteId))
            }.onFailure {
                Log.w(TAG, "Trakt list items fetch failed: ${it.message}")
                // Same rule as BingeCat's null: a failed read is not an empty
                // list (Library L1).
                noteListReadFailed()
            }.getOrDefault(emptyList())
            return entries.mapNotNull { entry ->
                traktLibraryItem(
                    entry = entry,
                    source = LibrarySource.TRAKT_LIST,
                    listId = list.id,
                    listName = list.name,
                    listRemoteId = remoteId
                )
            }
        }

        if (list.source.isTraktShelf) {
            val read = runCatchingCancellable {
                if (list.source == LibrarySource.TRAKT_COLLECTION) {
                    traktRepository.collection()
                } else {
                    traktRepository.favorites()
                }
            }.onFailure {
                Log.w(TAG, "Trakt shelf items fetch failed: ${it.message}")
            }.getOrNull()
            if (read == null || !read.answered) {
                noteListReadFailed()
                return emptyList()
            }
            return read.entries.mapNotNull { entry ->
                traktLibraryItem(
                    entry = entry,
                    source = list.source,
                    listId = list.id,
                    listName = list.name,
                    listRemoteId = list.remoteId
                )
            }
        }

        if (list.source.isSimklShelf) {
            val status = if (list.source == LibrarySource.SIMKL_ON_HOLD) {
                SimklStatusRules.HOLD
            } else {
                SimklStatusRules.DROPPED
            }
            val read = runCatchingCancellable {
                simklRepository.getSimklStatusShelf(status)
            }.onFailure {
                Log.w(TAG, "Simkl shelf items fetch failed: ${it.message}")
            }.getOrNull()
            if (read == null || !read.answered) {
                noteListReadFailed()
                return emptyList()
            }
            return read.items.map { item ->
                item.copy(listId = list.id, listName = list.name)
            }
        }

        if (list.source == LibrarySource.SIMKL_LIST) {
            val remoteId = list.remoteId ?: return emptyList()
            if (remoteId == SimklShelfReadRules.PREMIUM_REMOTE_ID) return emptyList()
            val items = runCatchingCancellable {
                simklRepository.getSimklCustomListItems(remoteId, list.name)
            }.onFailure {
                Log.w(TAG, "Simkl custom list items fetch failed: ${it.message}")
            }.getOrNull()
            if (items == null) {
                noteListReadFailed()
                return emptyList()
            }
            return items.map { item ->
                item.copy(listId = list.id, listName = list.name, listRemoteId = remoteId)
            }
        }

        if (list.source.isAnimeList) {
            // Read live from the service on every open (the standing Library
            // list rule): nothing here is a cached snapshot, so a list edited on
            // AniList/Kitsu/MAL is what the pane shows. Rows with no TMDB match
            // were already dropped by the read.
            val ref = list.remoteId?.takeIf { it.isNotBlank() } ?: return emptyList()
            return runCatchingCancellable {
                AnimeLists.items(appContext, list.source, ref)
            }.onFailure {
                Log.w(TAG, "Anime list items fetch failed: ${it.message}")
                noteListReadFailed()
            }.getOrDefault(emptyList())
        }

        if (list.source.isWatchlistSource) {
            // The rows the WATCHLIST filter already merged for this account:
            // same objects, so a watchlist opened as a list cannot show a title
            // the watchlist does not (tombstones and the kids ceiling are
            // applied where that merge is built). BingeCat saved/favorites
            // belong in its watchlist row (Kenny decision 3).
            return if (list.source == LibrarySource.BINGECAT_WATCHLIST) {
                canonicalWatchlist.filter {
                    it.source == LibrarySource.BINGECAT_WATCHLIST ||
                        it.source == LibrarySource.BINGECAT_SAVED
                }
            } else {
                canonicalWatchlist.filter { it.source == list.source }
            }
        }

        val entries = runCatchingCancellable {
            MdbListClient.getListItems(appContext, list.id)
        }.onFailure {
            Log.w(TAG, "MDBList list items fetch failed: ${it.message}")
        }.getOrNull()
        if (entries == null) {
            noteListReadFailed()
            return emptyList()
        }
        return entries.map { entry ->
            LibraryItem(
                source = LibrarySource.MDBLIST_LIST,
                mediaType = entry.mediaType,
                title = entry.title ?: "Untitled",
                year = entry.year,
                posterUrl = entry.poster,
                imdbId = entry.imdbId,
                tmdbId = entry.tmdbId,
                listId = list.id,
                listName = list.name
            )
        }
    }

    /**
     * One Trakt read row as a Library row.
     *
     * Both Trakt sources come through here so the watchlist and a personal
     * list cannot drift: same title fallback, same artwork pick (`images` is
     * only present because the read asks for `extended=full,images`), and the
     * list context is stamped on when the row came from a list.
     *
     * A row with no title or no id Trakt can address is dropped: it could not
     * be opened, badged, or removed, so drawing it would only look broken.
     */
    /**
     * One BingeCat row as a Library row.
     *
     * BingeCat delivers `title`/`year` and the ids inline (the contract's
     * `PublicMedia`), but no artwork: the poster is resolved by the Library's
     * ordinary enrichment pass from the TMDB id, exactly as an artwork-less
     * MDBList row is. A row with no id was already dropped by
     * `bingecatRow`, so there is nothing to guard here.
     */
    private fun bingecatLibraryItem(
        row: BingeCatRow,
        source: LibrarySource,
        listId: Int? = null,
        listName: String? = null,
        listRemoteId: String? = null
    ): LibraryItem = LibraryItem(
        source = source,
        mediaType = row.mediaType,
        title = row.title,
        year = row.year,
        imdbId = row.imdbId,
        tmdbId = row.tmdbId,
        listId = listId,
        listName = listName,
        listRemoteId = listRemoteId
    )

    private fun traktLibraryItem(
        entry: TraktListEntry,
        source: LibrarySource,
        listId: Int? = null,
        listName: String? = null,
        listRemoteId: String? = null
    ): LibraryItem? {
        val media = entry.media
        val title = media.title?.takeIf { it.isNotBlank() } ?: return null
        val ids = media.ids
        val imdbId = ids?.imdb?.takeIf { it.isNotBlank() }
        val tmdbId = ids?.tmdb?.takeIf { it > 0 }
        if (imdbId == null && tmdbId == null) return null
        return LibraryItem(
            source = source,
            mediaType = if (entry.isMovie) "movie" else "series",
            title = title,
            year = media.year?.takeIf { it > 0 },
            posterUrl = media.images.posterUrl(),
            imdbId = imdbId,
            tmdbId = tmdbId,
            listId = listId,
            listName = listName,
            listRemoteId = listRemoteId
        )
    }

    /**
     * Background enrichment for a batch of rows: resolves ratings through
     * the TMDB detail cache, backfills a missing poster and release year
     * from the same cached record, applies the Kids Mode ceiling to remote
     * rows, and collects watched badges.
     *
     * @param bingeCatWatched the titles BingeCat's own remote history says have
     *   been watched, in the `"series::tt…"` / `"movie::tmdb:<n>"` spellings
     *   its rows carry. One page of history, so it is a presence hint: a title
     *   missing here is not unwatched, only not recently watched.
     * @param bingeCatEpisodes the WALKED timeline, per show and per episode
     *   (spec 2026-11-29, audit G9 F2). It is what tells a half-watched series
     *   (the eye) from a finished one (the checkmark), and what proves a title
     *   the one-page hint has aged out of. Null - not ready, a failed or
     *   truncated walk, no walk yet - leaves every BingeCat badge exactly as the
     *   hint says, which is the pre-G9 answer.
     */
    /**
     * The row's id forms BingeCat's show index answers to: the bare IMDb id and
     * `tmdb:<n>`, the two [BingeCatWatchedSnapshot.watchedEpisodesFor]
     * canonicalises. The badge spellings (`series::…`) are a different
     * vocabulary, stripped here rather than taught to the snapshot.
     */
    /**
     * The title-level hint for this badge pass: the answered set when the read
     * answered, the last answered one otherwise. See [bingeCatWatchedHint].
     */
    private fun heldBingeCatHint(read: Set<String>?): Set<String> {
        if (read != null) bingeCatWatchedHint = read
        // F4 (spec 2026-12-16): seed from the disk snapshot when this pass
        // did not read a live one, so cold badges paint before the walk.
        else runCatching { bingecatRepository.cachedSnapshot()?.watched }
            .getOrNull()
            ?.let { bingeCatWatchedHint = it }
        return bingeCatWatchedHint
    }

    private fun bingeCatShowKeys(item: LibraryItem): List<String> =
        listOfNotNull(
            item.imdbId?.takeIf { it.isNotBlank() },
            item.tmdbId?.takeIf { it > 0 }?.let { "tmdb:$it" }
        )

    /**
     * [bingeCatAiredRunCoverage] for one row's own TMDB record.
     *
     * Specials are excluded by the rule's count-from-season-1 walk, and the
     * aired frontier is the record's `last episode to air`. An episode dated in
     * the FUTURE is not an aired run - an announced premiere would make every
     * show look finished - so that case answers "cannot tell" and the row keeps
     * the checkmark it had.
     */
    private fun bingeCatAiredRunCoverageFor(
        detail: TmdbDetail?,
        watchedPairs: Set<Pair<Int, Int>>
    ): Boolean? {
        val record = detail ?: return null
        val lastAired = record.lastEpisodeToAir ?: return null
        val aired =
            lastAired.airDate
                ?.takeIf { it.isNotBlank() }
                ?.let { date ->
                    runCatching { LocalDate.parse(date) }.getOrNull()
                        ?.let { !it.isAfter(LocalDate.now()) }
                }
                ?: true
        val counts = record.seasons
            .filter { season -> season.seasonNumber > 0 }
            .mapNotNull { season -> season.episodeCount?.let { season.seasonNumber to it } }
            .toMap()

        return bingeCatAiredRunCoverage(
            watchedEpisodes = watchedPairs,
            seasonEpisodeCounts = counts,
            lastAiredSeason = lastAired.seasonNumber,
            lastAiredEpisode = lastAired.episodeNumber,
            lastAiredIsAired = aired
        )
    }

    private fun enrich(
        items: List<LibraryItem>,
        version: Int,
        bingeCatWatched: Set<String> = emptySet(),
        bingeCatEpisodes: BingeCatWatchedSnapshot? = null
    ) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            // Warm the watched cache for THIS batch before the per-row lookup:
            // isWatchedCached reads memory only, so a first Library open - before
            // Home or a detail screen had warmed it - reported every row as
            // unwatched and drew no badges (LS-P2-18).
            val watchedPreload = items
                .mapNotNull { item ->
                    val type = when (item.mediaType.lowercase()) {
                        "tv", "series" -> "series"
                        else -> "movie"
                    }
                    val id = item.imdbId ?: item.tmdbId?.let { "tmdb:$it" }
                    id?.let { it to type }
                }
                .distinct()
            if (watchedPreload.isNotEmpty()) {
                // F2 (spec 2026-12-01): one preload for both halves instead of two.
                runCatchingCancellable {
                    watchedRepository.preloadAndGetWatchedAndPartialKeys(watchedPreload)
                }
            }

            data class Resolved(
                val key: String,
                val rating: Double?,
                val watched: String?,
                val partiallyWatched: String?,
                val poster: String?,
                val title: String?,
                val year: Int?,
                /**
                 * Every badge key this row could carry, so publishing can drop
                 * the ones this pass did not confirm before it files the ones
                 * it did (see the badge publish below).
                 */
                val badgeKeys: List<String>
            )

            suspend fun resolve(item: LibraryItem): Resolved {
                val normalizedType = when (item.mediaType.lowercase()) {
                    "tv", "series" -> "series"
                    else -> "movie"
                }
                var imdbId = item.imdbId
                if (imdbId == null && item.tmdbId != null) {
                    imdbId = runCatchingCancellable {
                        tmdbRepository.resolveImdbId(item.tmdbId, normalizedType)
                    }.getOrNull()
                }

                var watched: String? = null

                if (imdbId != null) {
                    if (watchedRepository.isWatchedCached(imdbId, normalizedType)) {
                        watched = "$normalizedType::$imdbId"
                    }
                }

                // The second flavor this row can be watched under: its own
                // raw `tmdb:<n>` id, which is what the batch preload above
                // already warmed and what a row with no IMDB id (or one whose
                // resolution came back null) is keyed under. Strictly
                // additive - a row the IMDB check already matched keeps that
                // key (see [WatchedStatusKeys]).
                val tmdbWatchedId = item.tmdbId
                    ?.takeIf { it > 0 }
                    ?.let { WatchedStatusKeys.tmdbKeyId(it) }

                if (watched == null && tmdbWatchedId != null &&
                    watchedRepository.isWatchedCached(tmdbWatchedId, normalizedType)
                ) {
                    watched = "$normalizedType::$tmdbWatchedId"
                }

                // The TMDB record this row is enriched from (rating, poster,
                // year). Read HERE, before the badge cascade, because the
                // BingeCat eye needs its season list: the pass has already
                // fetched this same cached record for every row, so moving it
                // costs nothing - the call below just reads the value.
                val detail = runCatchingCancellable {
                    tmdbRepository.fetchEnrichedMetaCached(
                        imdbId = imdbId ?: "tmdb:${item.tmdbId}",
                        type = normalizedType
                    )
                }.getOrNull()

                // Remote history (spec 2026-11-28, F1): a title BingeCat says
                // has been watched - on any device - badges here too. The row's
                // OWN candidate spellings are tested in the same order the
                // local checks use, and the matching key is filed as `watched`
                // rather than into a second variable, so the existing publish
                // loop files it into `watchedKeys` and the existing per-row
                // replace drops it again when BingeCat stops carrying the
                // title. Filing it here, BEFORE the ownership gate, is what
                // makes a remote key take the same rule as a local one.
                //
                // Checkmark or eye (spec 2026-11-29, audit G9 F2): the walked
                // timeline carries EPISODES, so a series with a backlog can say
                // so instead of claiming the whole run. Three answers, from
                // [bingeCatAiredRunCoverage]: covered -> the checkmark as
                // before; watched but incomplete -> the eye; cannot tell (no
                // walk, no TMDB record, no pairs under either of the row's id
                // forms, no counts) -> the checkmark, exactly as this block
                // behaved before it could see episodes. The presence HINT is
                // still consulted first, since it is what names the key on a
                // title watched under another id; the pairs can also name it on
                // their own, which is how a title whose last play is months old
                // (outside the one-page hint) badges at all.
                var remotePartial: String? = null

                if (watched == null) {
                    val candidates = item.watchedKeyCandidates()
                    val watchedPairs = bingeCatEpisodes
                        ?.watchedEpisodesFor(bingeCatShowKeys(item))
                        .orEmpty()
                    val remoteKey = candidates.firstOrNull { key -> key in bingeCatWatched }
                        ?: candidates.firstOrNull().takeIf { watchedPairs.isNotEmpty() }

                    val coverage =
                        if (remoteKey != null && normalizedType == "series") {
                            bingeCatAiredRunCoverageFor(detail, watchedPairs)
                        } else {
                            null
                        }

                    if (coverage == false) {
                        remotePartial = remoteKey
                    } else {
                        remoteKey?.let { key -> watched = key }
                    }
                }

                // The eye: started but not finished. Skipped when the title is
                // already fully watched, because the checkmark owns the
                // corner and a row must never draw both.
                var partiallyWatched: String? = null

                if (imdbId != null && watched == null &&
                    watchedRepository.isPartiallyWatchedCached(imdbId, normalizedType)
                ) {
                    partiallyWatched = "$normalizedType::$imdbId"
                }

                if (partiallyWatched == null && watched == null &&
                    tmdbWatchedId != null &&
                    watchedRepository.isPartiallyWatchedCached(tmdbWatchedId, normalizedType)
                ) {
                    partiallyWatched = "$normalizedType::$tmdbWatchedId"
                }

                // This profile's own evidence first, then BingeCat's: same
                // claim, and the row's own key already wins when both exist.
                if (partiallyWatched == null && watched == null) {
                    partiallyWatched = remotePartial
                }

                // No ownership filter (spec 2026-12-01): both badges are
                // claims about THIS profile's own state - the watched cache is
                // profile-scoped and every tracker leg behind it resolves per
                // ACTIVE profile - so a row can only carry the account signed
                // in here. Nulling a sibling-owned row's badge withheld this
                // profile's own state (the Detail episode-card bug, one screen
                // over), and it also hid the row from the UNWATCHED toggle.

                // Ratings come from the shared TMDB detail cache
                // (disk + memory), so a title already enriched on
                // any screen costs nothing here - and the record is the one
                // the BingeCat verdict above already read.
                val rating = detail?.voteAverage?.takeIf { it > 0.0 }

                // Poster backfill: only needed when the tracker
                // payload did not carry artwork. Reuses the same
                // cached TMDB detail this block already fetched
                // for the rating, so it costs no extra request.
                val localizedArt = runCatching {
                    com.kennyb1201.kbstream.data.tmdb.TmdbLanguage.metadataLanguage() != null
                }.getOrDefault(false)
                val poster = if (localizedArt || item.posterUrl.isNullOrBlank()) {
                    detail?.posterPath?.takeIf { it.isNotBlank() }
                        ?.let { TmdbRepository.POSTER_BASE + it }
                } else {
                    null
                }
                val localizedTitle = if (localizedArt) {
                    detail?.let { d ->
                        (if (normalizedType == "series") d.name else d.title)
                            ?.takeIf { it.isNotBlank() && it != item.title }
                    }
                } else {
                    null
                }

                // Release-year backfill, off the same record: an
                // add-on catalog is not obliged to send one, and
                // the pinned "Top Today" rails send none at all, so
                // a title saved from them had no year under its
                // poster while every other row had one. A year the
                // row already carries always wins.
                val year = if (item.year == null) {
                    detail?.releaseYear()?.toIntOrNull()
                } else {
                    null
                }

                return Resolved(
                    key = LocalLibraryStore.dedupeKey(item),
                    rating = rating,
                    watched = watched,
                    partiallyWatched = partiallyWatched,
                    poster = poster,
                    title = localizedTitle,
                    year = year,
                    // The row's own candidate spellings, PLUS the IMDb id this
                    // pass resolved from its TMDB one: a badge can be filed
                    // under a key the row did not carry into the pass, and a
                    // key that is never named here is a key that can never be
                    // taken back off.
                    badgeKeys = item.watchedKeyCandidates() +
                        listOfNotNull(
                            imdbId?.takeIf { it.isNotBlank() }?.let { "$normalizedType::$it" }
                        )
                )
            }

            // Every row is enriched, in bounded-concurrency windows (Batch D1):
            // up to 8 resolves in flight, and each completed window publishes
            // progressively so the first rows do not wait for the last.
            fun publishResolved(resolved: List<Resolved>) {
                val ratings = _uiState.value.ratings.toMutableMap()
                val posters = _uiState.value.posters.toMutableMap()
                val years = _uiState.value.years.toMutableMap()
                val titles = _uiState.value.titles.toMutableMap()
                resolved.forEach { r ->
                    r.rating?.let { ratings[r.key] = it }
                    r.poster?.let { posters[r.key] = it }
                    r.year?.let { years[r.key] = it }
                    r.title?.let { titles[r.key] = it }
                }

                val watchedKeys = _uiState.value.watchedKeys.toMutableSet()
                val partiallyWatchedKeys = _uiState.value.partiallyWatchedKeys.toMutableSet()
                resolved.forEach { row ->
                    watchedKeys -= row.badgeKeys
                    partiallyWatchedKeys -= row.badgeKeys
                    row.watched?.let { watchedKeys += it }
                    row.partiallyWatched?.let { partiallyWatchedKeys += it }
                }

                val current = _uiState.value
                _uiState.value = current.copy(
                    ratings = if (ratings == current.ratings) current.ratings else ratings,
                    posters = if (posters == current.posters) current.posters else posters,
                    years = if (years == current.years) current.years else years,
                    titles = if (titles == current.titles) current.titles else titles,
                    watchedKeys =
                        if (watchedKeys == current.watchedKeys) current.watchedKeys else watchedKeys,
                    partiallyWatchedKeys =
                        if (partiallyWatchedKeys == current.partiallyWatchedKeys) {
                            current.partiallyWatchedKeys
                        } else {
                            partiallyWatchedKeys
                        }
                )
                pushDisplay(sectionsTouching(items))
            }

            val chunks = items.distinctBy { LocalLibraryStore.dedupeKey(it) }
                .chunked(ENRICH_CONCURRENCY)
            for (chunk in chunks) {
                val chunkResolved = coroutineScope {
                    chunk.map { item -> async { resolve(item) } }.awaitAll()
                }
                if (version != requestVersion) return@launch
                publishResolved(chunkResolved)
            }
        }
    }

    /**
     * Drops rows above the active kids profile's ceiling.
     *
     * EVERY source, local included (audit M8). Local rows used to be exempt on
     * the argument that the user (or parent) had saved them deliberately - but
     * a title saved while the ceiling was off, or before the profile became
     * kids-restricted, then rendered on the kids profile with its poster, title
     * and year. That is the one thing the ceiling exists to stop. It was also
     * internally inconsistent: personal LOCAL_LIST rows were filtered while
     * plain LOCAL rows were not. A local row whose TMDB id never resolved is
     * treated like any other unrated title, by [KidsMode]'s known-unknown rule
     * (kept on PG-13, dropped on the strict ceilings).
     *
     * The digital-release switch rides here too (2026-11-20), because this is
     * the ONE entry every row set goes through - the watchlist, the canonical
     * rows, a list's own items and the merged set all call it. Kenny, on the
     * pinned-rail report: "if that filter's in it should apply everywhere". A
     * theatrical-only movie used to draw in a Library list with the filter on
     * while the same title was hidden on every Home rail.
     *
     * Both passes are view-only, in the same way the WATCHED HIDDEN filter is:
     * membership is untouched, nothing leaves a list, sync is unaffected, and
     * switching the toggle off reveals every row again. The order between the
     * two does not matter - the ceiling drops titles by certification, the
     * release pass drops titles by availability (a movie by home release, a
     * series that has not started airing since 2026-12-07), and neither can
     * rescue a row the other removed.
     */
    /**
     * Batch H4: maps history rows (completed + in-progress) to shelf items,
     * newest first, and applies the kids ceiling only - the hide-watched
     * toggle is a grid filter and never empties this shelf.
     */
    private suspend fun historyShelfFiltered(rows: List<WatchHistoryEntity>): List<LibraryItem> {
        if (rows.isEmpty()) return emptyList()
        val seen = HashSet<String>()
        val items = rows.asSequence().mapNotNull { row ->
            val type = when (row.type.lowercase()) {
                "tv", "series", "show" -> "series"
                "movie" -> "movie"
                else -> row.type
            }
            val parent = row.parentId.trim()
            if (parent.isEmpty()) return@mapNotNull null
            if (!seen.add("$type::$parent")) return@mapNotNull null
            val imdb = parent.takeIf { it.startsWith("tt") }
            val tmdb = parent.removePrefix("tmdb:").toIntOrNull()
                ?.takeIf { parent.startsWith("tmdb:") }
            LibraryItem(
                source = LibrarySource.LOCAL,
                mediaType = type,
                title = row.name,
                posterUrl = row.poster,
                imdbId = imdb,
                tmdbId = tmdb,
                addedAt = row.completedAt ?: row.updatedAt
            )
        }.toList()
        return if (tmdbRepository.kidsMaxAge() == null) {
            items
        } else {
            tmdbRepository.kidsFilterByIdentity(
                items = items,
                tmdbId = { row -> row.tmdbId },
                imdbId = { row -> row.imdbId },
                mediaType = { row -> row.libraryMediaType() }
            )
        }
    }

    private suspend fun kidsFiltered(items: List<LibraryItem>): List<LibraryItem> {
        if (items.isEmpty()) return items
        val ceilinged = if (tmdbRepository.kidsMaxAge() == null) {
            items
        } else {
            tmdbRepository.kidsFilterByIdentity(
                items = items,
                tmdbId = { row -> row.tmdbId },
                imdbId = { row -> row.imdbId },
                mediaType = { row -> row.libraryMediaType() }
            )
        }
        return releaseFiltered(ceilinged)
    }

    /**
     * Drops rows the digital-release switch says are not out yet: a movie that
     * is not at home yet, a series whose first episode has not aired.
     *
     * The shared raw-id entry point, the same one the KB folder, add-on search
     * and now the pinned Home rails use - there is no second verdict path here.
     * It is gated on the Settings switch itself, so filter-off costs nothing,
     * and verdicts are process-cached, so the same title in two lists (or two
     * rebuilds) is asked once.
     */
    private suspend fun releaseFiltered(items: List<LibraryItem>): List<LibraryItem> {
        if (items.isEmpty()) return items
        // Only rows that can be asked about take the pass. A row with no id at
        // all has no verdict to reach, and it stays visible - which is exactly
        // what the filter's own unknown-verdict rule would give it anyway.
        val identified = items.filter { row -> row.navigationId != null }
        if (identified.isEmpty()) return items
        val kept = tmdbRepository.filterByHomeAvailabilityById(
            items = identified,
            id = { row -> row.navigationId.orEmpty() },
            type = { row -> row.libraryMediaType() },
            releasedYear = { row -> row.year }
        )
        if (kept.size == identified.size) return items
        // Rebuilt in the caller's order: these rows feed display lists whose
        // order the viewer set with the sort chips, and this is a membership
        // question, not a re-sort.
        val keptSet = kept.toHashSet()
        return items.filter { row -> row.navigationId == null || row in keptSet }
    }

    /** The type string the kids and release passes both key on. */
    private fun LibraryItem.libraryMediaType(): String =
        when (mediaType.lowercase()) {
            "tv", "series" -> "series"
            else -> "movie"
        }

    /**
     * The display lists [pushDisplay] can rebuild, one per canonical source.
     *
     * Spec 2026-11-18, Library F2. A publish used to rebuild all four on every
     * call, so an enrichment that touched only the open personal list re-sorted
     * and re-applied the maps to three lists whose rows had not changed - new
     * list identity for the grid, which is a recomposition (and a placement
     * animation pass) over rows nobody had touched.
     */
    internal enum class DisplaySection { ALL, LOCAL, WATCHLIST, SELECTED }

    /**
     * Rebuilds the requested display lists from the canonical rows: sort + kids
     * filter + UNWATCHED toggle in one place, so toggling filters never
     * loses rows and enrichment updates stay consistent everywhere.
     *
     * [sections] defaults to all four, which is the answer everywhere a write can
     * have changed any row (filters, toggles, local mutations). The publish paths
     * that KNOW only one list's rows moved pass the narrow set - see the
     * enrichment publish and [com.kennyb1201.kbstream.data.library.LibraryModels].
     */
    private fun pushDisplay(touched: Set<DisplaySection>? = ALL_SECTIONS) {
        val sections = touched ?: ALL_SECTIONS
        val state = _uiState.value
        val sort = state.sort
        val ascending = state.sortAscending
        val ratings = state.ratings
        val watched = state.watchedKeys
        val hide = state.hideWatched
        val posters = state.posters
        val years = state.years
        val titles = state.titles
        // The viewer's own signals, read once per rebuild and in memory from
        // there on: the LIKED chip's three groups, the same snapshot for all
        // four views, and an empty one leaves every sort exactly as it was.
        val taste = TasteSignals.snapshot(getApplication())
        // Years are applied BEFORE the sort: the DATE chip orders on the row's
        // own year, so a backfilled one has to be on the row the sort reads.
        // The TYPE filter is the last pass (spec 2026-11-29): it narrows, it
        // never reorders, so it can sit outside the sort without changing the
        // order the viewer chose. All the filters are conjunctive, so this
        // position is free - and the library text search, when it lands, wraps
        // this whole expression as the outermost pass.
        fun rebuild(rows: List<LibraryItem>): List<LibraryItem> = applyTypeFilter(
            applyUnwatched(
                applyPosters(
                    sortItems(
                        applyYears(applyTitles(mergeById(rows), titles), years),
                        sort,
                        ratings,
                        ascending,
                        taste
                    ),
                    posters
                ),
                watched,
                hide,
                state.partiallyWatchedKeys
            ),
            state.typeFilter
        )
        // The untouched lists keep the value they already had, so they keep
        // their IDENTITY too - that is what lets the grid skip the rows whose
        // data did not move (F2, and the maps above are passed through as-is).
        val displayed = state.copy(
            allItems = if (DisplaySection.ALL in sections) rebuild(canonicalAll) else state.allItems,
            localItems =
                if (DisplaySection.LOCAL in sections) rebuild(canonicalLocal) else state.localItems,
            watchlistItems =
                if (DisplaySection.WATCHLIST in sections) {
                    rebuild(canonicalWatchlist)
                } else {
                    state.watchlistItems
                },
            selectedListItems =
                if (DisplaySection.SELECTED in sections) {
                    rebuild(canonicalListItems)
                } else {
                    state.selectedListItems
                }
        ).withDisplayCounts()
        // ...and the one fact the filtered lists cannot carry (see
        // [LibraryUiState.typeFilterEmptied]), answered against the canonical
        // rows so a view that never had any keeps its usual empty sentence.
        _uiState.value = displayed.copy(typeFilterEmptied = typeEmptiedViews(displayed))
    }

    /**
     * Batch B3: rail counts come from the same displayed rows that paint, so a
     * count and the list it opens agree under the active filters.
     */
    private fun LibraryUiState.withDisplayCounts(): LibraryUiState {
        val updated = libraryListsWithCounts(
            lists = lists,
            selectedList = selectedList,
            selectedListItems = selectedListItems,
            watchlistItems = watchlistItems,
            allItems = allItems
        )
        return if (updated == lists) this else copy(lists = updated)
    }

    /**
     * The views that have rows but whose rows are all hidden by the type filter.
     *
     * Reads the CANONICAL rows beside the displayed ones, which is the whole
     * point: the grid only ever sees the filtered list, so "No movies here" (a
     * narrowed view) and "This list is empty" (an empty one) are the same list to
     * it otherwise.
     */
    private fun typeEmptiedViews(state: LibraryUiState): Set<LibraryFilter> {
        if (state.typeFilter == TitleTypeFilter.ALL) return emptySet()
        return buildSet {
            if (canonicalAll.isNotEmpty() && state.allItems.isEmpty()) add(LibraryFilter.ALL)
            if (canonicalLocal.isNotEmpty() && state.localItems.isEmpty()) {
                add(LibraryFilter.MY_LIST)
            }
            if (canonicalWatchlist.isNotEmpty() && state.watchlistItems.isEmpty()) {
                add(LibraryFilter.WATCHLIST)
            }
            if (canonicalListItems.isNotEmpty() && state.selectedListItems.isEmpty()) {
                add(LibraryFilter.LISTS)
            }
        }
    }

    /**
     * The sections whose rows intersect [enriched], by the store's own dedupe key.
     *
     * Spec 2026-11-18, Library F2: an enrichment is a batch of ROWS, so the lists
     * that need rebuilding are exactly the ones that hold at least one of them.
     * Enriching the open personal list therefore leaves ALL alone unless one of
     * those rows is also in it, and enriching `canonicalAll` (which every list
     * contributes to) rebuilds all four - the two cases the spec names.
     *
     * Set lookups only: no sort, no map rebuild, so deciding this costs one pass
     * over the canonical rows rather than a rebuild of each list.
     */
    private fun sectionsTouching(enriched: Collection<LibraryItem>): Set<DisplaySection> {
        if (enriched.isEmpty()) return emptySet()
        val keys = enriched.mapTo(HashSet()) { LocalLibraryStore.dedupeKey(it) }
        fun touched(rows: List<LibraryItem>) = rows.any { LocalLibraryStore.dedupeKey(it) in keys }
        return buildSet {
            if (touched(canonicalAll)) add(DisplaySection.ALL)
            if (touched(canonicalLocal)) add(DisplaySection.LOCAL)
            if (touched(canonicalWatchlist)) add(DisplaySection.WATCHLIST)
            if (touched(canonicalListItems)) add(DisplaySection.SELECTED)
        }
    }

    /**
     * Fills in missing poster URLs from the resolved-poster map (keyed by
     * dedupe key). Rows that already carry a poster are left untouched, so a
     * tracker-provided URL always wins over the TMDB fallback.
     */
    private fun applyPosters(
        items: List<LibraryItem>,
        posters: Map<String, String>
    ): List<LibraryItem> {
        if (posters.isEmpty()) return items
        // Batch G1: in a non-English profile the localized TMDB artwork wins
        // over tracker artwork; English keeps the tracker-first rule.
        val localizedArt = runCatching {
            com.kennyb1201.kbstream.data.tmdb.TmdbLanguage.metadataLanguage() != null
        }.getOrDefault(false)
        return items.map { item ->
            val resolved = posters[LocalLibraryStore.dedupeKey(item)]
            if (resolved != null && (localizedArt || item.posterUrl.isNullOrBlank())) {
                item.copy(posterUrl = resolved)
            } else {
                item
            }
        }
    }


    /**
     * Rebuilds just the ALL view (after local-list mutations) without a
     * full remote refresh.
     */
    private fun recomputeAll() {
        val appContext = getApplication<Application>()
        val local = canonicalLocal
        val watchlist = canonicalWatchlist
        // THE CEILING HOLDS HERE TOO (spec audit 2026-11-18, Library H1): this
        // rebuild runs after every local add/remove and used to write the merged
        // rows straight into ALL, so one removal was enough to re-expose
        // over-ceiling titles until the next full refresh. Off the main thread
        // because the filter reads certifications; the publish follows it.
        //
        // The blob PARSE moved into that same hop (spec 2026-11-18, Library
        // F1): it ran on main before the launch, so every add/remove re-read
        // every local list in front of the press that made it. One read now
        // serves every list, not one read per list.
        viewModelScope.launch {
            val flat = withContext(Dispatchers.IO) {
                LocalLibraryStore.allListItems(appContext)
            }
            localListFlatCache = flat
            canonicalAll = kidsFiltered(mergeAllSources(listOf(local, watchlist, flat)))
            // EVERY section, not just ALL: the callers of this are mutations, and
            // a mutation can move more than one canonical - a removal clears the
            // local twin AND the watchlist copy (LS-P2-12), and a list edit
            // rewrites the open pane. Narrowing a publish belongs to the paths
            // that KNOW exactly which rows moved (F2); this one does not.
            pushDisplay()
        }
    }

    /** ALL-view merge: de-duped across every source, input order kept. */
    private fun mergeAllSources(sources: List<List<LibraryItem>>): List<LibraryItem> =
        mergeById(sources.flatten())

    /**
     * Drops duplicate titles across trackers, Simkl winning over MDBList.
     *
     * Delegates to [mergeLibraryItemsById], which matches on title IDENTITY
     * rather than the exact id triple: two trackers can name the same title
     * with different id flavors (an IMDB id from Simkl, a TMDB id from
     * MDBList), which the exact triple would draw as two rows.
     */
    private fun mergeById(items: List<LibraryItem>): List<LibraryItem> =
        mergeLibraryItemsById(items)

    private fun sortItems(
        items: List<LibraryItem>,
        sort: LibrarySort,
        ratings: Map<String, Double>,
        ascending: Boolean,
        taste: TasteSignals.Snapshot
    ): List<LibraryItem> = sortLibraryItems(
        items,
        sort,
        ratings,
        ascending,
        taste,
        com.kennyb1201.kbstream.data.settings.AppLanguage.currentDisplayLocale()
    )

    companion object {
        /** Every section: the default, and what a mutation of all rows asks for. */
        private val ALL_SECTIONS: Set<DisplaySection> = DisplaySection.values().toSet()

        private const val TAG = "LIBRARY"

        /**
         * How many rows the enrichment resolves at once. Bounded so opening a
         * large library does not fire one TMDB request per title at the same
         * moment; the rest are processed in the next window.
         */
        private const val ENRICH_CONCURRENCY = 8
        private const val SHELF_PAGE_SIZE = 100
        private const val SHELF_MAX_ROWS = 2000

        /** Entry refreshes inside this window reuse the in-flight/last pass. */
        private const val REFRESH_COALESCE_TTL_MS = 2_000L
        private const val MAX_LIST_ITEMS_CACHE = 8
    }
}

/**
 * Pure ordering for the Library tab's sort chips — extracted from the
 * ViewModel so the JVM test suite can pin the contracts (stable ADDED
 * order, case-insensitive titles, missing years/ratings sinking to the
 * bottom) without an Android dependency.
 *
 * [ascending] is the chip's current direction. It DEFAULTS TO DESCENDING,
 * which is the resting order every Library view opened in and every caller
 * before the direction existed used verbatim - so a caller that does not care
 * about direction keeps the old reading (added newest-first, title Z-first,
 * year newest-first, rating highest-first), and the first tap on a chip is
 * what turns it round (see [LibraryViewModel.setSort]).
 *
 * A row whose sort key is UNKNOWN (no year, no resolved rating) sinks to the
 * bottom EITHER WAY. Unknown is not a small number: flipping a chip must
 * reorder the titles that have the field, not float the blanks to the top, and
 * that is what a plain `year ?: 0` did in ascending order.
 */
internal fun sortLibraryItems(
    items: List<LibraryItem>,
    sort: LibrarySort,
    ratings: Map<String, Double>,
    ascending: Boolean = false,
    taste: TasteSignals.Snapshot = TasteSignals.Snapshot(),
    locale: java.util.Locale = java.util.Locale.US
): List<LibraryItem> = when (sort) {
    // The store's own order is newest-first (inserts go to index 0), so
    // ascending is the reverse of it.
    LibrarySort.ADDED -> {
        // Batch A8: use the stored add time when rows carry one; older rows
        // fall back to their store order (newest-first) behind stamped rows.
        if (items.any { it.addedAt > 0L }) {
            val ordered = items.sortedByDescending { it.addedAt }
            if (ascending) ordered.reversed() else ordered
        } else {
            if (ascending) items.reversed() else items
        }
    }
    LibrarySort.TITLE -> {
        // Batch G3: locale collator with diacritic folding so accented titles
        // sort with their base letters in es/de instead of sinking past Z.
        val collator = java.text.Collator.getInstance(locale).apply {
            strength = java.text.Collator.PRIMARY
        }
        val ordered = items.sortedWith(
            Comparator { a, b -> collator.compare(a.title.trim(), b.title.trim()) }
        )
        if (ascending) ordered else ordered.reversed()
    }
    LibrarySort.RELEASE_DATE -> {
        val (dated, undated) = items.partition { it.year != null }
        val ordered = if (ascending) {
            dated.sortedBy { it.year }
        } else {
            dated.sortedByDescending { it.year }
        }
        ordered + undated
    }
    LibrarySort.RATING -> {
        val keyOf = { item: LibraryItem -> ratings[LocalLibraryStore.dedupeKey(item)] }
        val (rated, unrated) = items.partition { keyOf(it) != null }
        val ordered = if (ascending) {
            rated.sortedBy { keyOf(it) }
        } else {
            rated.sortedByDescending { keyOf(it) }
        }
        ordered + unrated
    }
    // A GROUP sort, not a score: liked rows first, everything un-signalled in
    // the middle, disliked rows last. Each group keeps its input order - a
    // partition is stable - so the caller's own ordering (the store's
    // newest-first, or the source priority the merge set) survives inside a
    // group and there is no second key to argue about. `ascending` is
    // deliberately unread here; see [LibrarySort.LIKED].
    LibrarySort.LIKED -> {
        val (liked, others) = items.partition {
            libraryTastePlacement(it, taste) == TastePlacement.LIKED
        }
        val (disliked, unSignalled) = others.partition {
            libraryTastePlacement(it, taste) == TastePlacement.DISLIKED
        }
        val grouped = liked + unSignalled + disliked
        if (ascending) grouped.reversed() else grouped
    }
}

/**
 * Where the viewer's taste puts one library row: liked first, un-signalled in
 * the middle, disliked last (the LIKED sort's three groups).
 *
 * The row's own id flavors are handed over, so a title signalled from a TMDB
 * rail and the same title signalled from an add-on rail answer the same way
 * wherever the row came from. A row with NEITHER id reads as un-signalled and
 * sinks into the middle group - it is never dropped and never floated, which is
 * the unknown-key rule the DATE and RATING chips already follow.
 */
internal fun libraryTastePlacement(
    item: LibraryItem,
    taste: TasteSignals.Snapshot
): TastePlacement = taste.placementOf(
    mediaType = item.mediaType,
    ids = listOf(item.imdbId, item.tmdbId?.let { WatchedStatusKeys.tmdbKeyId(it) })
)

/**
 * Cross-source merge for the ALL view: the first occurrence of a title wins
 * (input order is the source priority — local rows before remote ones, Simkl
 * before MDBList), de-duped by title IDENTITY rather than by the exact id
 * triple [LocalLibraryStore.dedupeKey] builds.
 *
 * The exact triple was the bug: two trackers can hold the SAME title with
 * different id flavors — Simkl resolves an IMDB id, MDBList a TMDB one — so
 * their keys differ and the title drew twice. Matching on EITHER shared id is
 * the rule the long-press menu already uses (see [LocalLibraryStore.matches]).
 * A twin's extra id is folded onto the kept row, so a third flavor still
 * resolves to it. Extracted alongside [sortLibraryItems] for testability.
 */
internal fun libraryListsWithCounts(
    lists: List<LibraryList>,
    selectedList: LibraryList?,
    selectedListItems: List<LibraryItem>,
    watchlistItems: List<LibraryItem>,
    allItems: List<LibraryItem>
): List<LibraryList> {
    if (lists.isEmpty()) return lists
    return lists.map { list ->
        val count = when {
            selectedList != null && list.sameListAs(selectedList) -> selectedListItems.size
            list.source == LibrarySource.BINGECAT_WATCHLIST ->
                watchlistItems.count {
                    it.source == LibrarySource.BINGECAT_WATCHLIST ||
                        it.source == LibrarySource.BINGECAT_SAVED
                }
            list.source.isWatchlistSource ->
                watchlistItems.count { it.source == list.source }
            list.source == LibrarySource.LOCAL_LIST ->
                allItems.count {
                    it.source == LibrarySource.LOCAL_LIST && it.listId == list.id
                }
            else -> list.itemCount
        }
        if (list.itemCount == count) list else list.copy(itemCount = count)
    }
}

internal fun mergeLibraryItemsById(items: List<LibraryItem>): List<LibraryItem> {
    // The kept row by its own dedupe key, plus the two id indexes that point
    // back at it ("type:imdb" / "type:tmdb").
    val kept = LinkedHashMap<String, LibraryItem>()
    val byImdb = HashMap<String, String>()
    val byTmdb = HashMap<String, String>()
    items.forEach { item ->
        val type = LocalLibraryStore.normalizedType(item.mediaType)
        val imdb = item.imdbId
            ?.trim()
            ?.removePrefix("tmdb:")
            ?.takeIf { it.isNotBlank() }
        val tmdb = item.tmdbId?.takeIf { it > 0 }
        val imdbKey = imdb?.let { "$type:${it.lowercase()}" }
        val tmdbKey = tmdb?.let { "$type:$it" }
        val existingKey = imdbKey?.let { byImdb[it] } ?: tmdbKey?.let { byTmdb[it] }
        if (existingKey != null) {
            // Fold the ids this twin adds onto the kept row's indexes, so a
            // later single-flavor copy still resolves to it.
            imdbKey?.let { byImdb[it] = existingKey }
            tmdbKey?.let { byTmdb[it] = existingKey }
            return@forEach
        }
        val key = LocalLibraryStore.dedupeKey(item)
        if (kept.containsKey(key)) return@forEach
        kept[key] = item
        imdbKey?.let { byImdb[it] = key }
        tmdbKey?.let { byTmdb[it] = key }
    }
    return kept.values.toList()
}

/**
 * Fills in a missing release year from the resolved-year map (keyed by the
 * same dedupe rule the merge pipeline uses), leaving a row that already
 * carries one untouched — a tracker that sent a year knows better than a
 * backfill. Extracted alongside [sortLibraryItems] for the same testability
 * reasons, and applied before the sort so the DATE chip sees the real year.
 */
internal fun applyTitles(
    items: List<LibraryItem>,
    titles: Map<String, String>
): List<LibraryItem> {
    if (titles.isEmpty()) return items
    return items.map { item ->
        titles[LocalLibraryStore.dedupeKey(item)]
            ?.let { title -> item.copy(title = title) }
            ?: item
    }
}

internal fun applyYears(
    items: List<LibraryItem>,
    years: Map<String, Int>
): List<LibraryItem> {
    if (years.isEmpty()) return items
    return items.map { item ->
        if (item.year != null) {
            item
        } else {
            years[LocalLibraryStore.dedupeKey(item)]
                ?.let { item.copy(year = it) }
                ?: item
        }
    }
}

/**
 * Pure UNWATCHED filter: when [hide] is set, rows whose watchedKey is
 * present in [watchedKeys] are dropped (rows without a key — no IMDB id
 * resolved yet — always stay). Extracted alongside [sortLibraryItems]
 * for the same testability reasons.
 */
internal fun applyUnwatched(
    items: List<LibraryItem>,
    watchedKeys: Set<String>,
    hide: Boolean,
    partiallyWatchedKeys: Set<String> = emptySet()
): List<LibraryItem> {
    if (!hide || watchedKeys.isEmpty()) return items
    return items.filter { item ->
        val candidates = item.watchedKeyCandidates()
        // Partially watched shows wear the eye, not the checkmark, and stay
        // visible under UNWATCHED (Kenny decision 2).
        val partial = candidates.any { it in partiallyWatchedKeys }
        val watched = candidates.any { it in watchedKeys }
        partial || !watched
    }
}

/**
 * Pure TYPE filter: [filter] is the Movies / Series chip (spec 2026-11-29).
 *
 * Search's rule ([titleMatchesFilter]), fed the row's NORMALIZED type rather
 * than the raw string. The two disagree on one row: `normalizedType` files a
 * blank or unknown `mediaType` as "movie" (a missing value parses as a film),
 * while the raw predicate reads `""` as "not a movie" and would put such a row
 * under SERIES. Normalizing first means the chip and the rest of the app's
 * comparisons can never disagree about the same row.
 *
 * ALL returns [items] ITSELF, the same identity rule as [applyUnwatched] and
 * `filterTitlesByType`: an unrebuilt section keeps its value and its identity,
 * and switching back to ALL restores the full list without a copy.
 */
internal fun applyTypeFilter(
    items: List<LibraryItem>,
    filter: TitleTypeFilter
): List<LibraryItem> {
    if (filter == TitleTypeFilter.ALL) return items
    return items.filter {
        titleMatchesFilter(LocalLibraryStore.normalizedType(it.mediaType), filter)
    }
}

/**
 * A type chip's label, shared by the TV strip and the phone's filter row.
 *
 * `MOVIES` / `SERIES` are Search's words exactly. The reset chip is `ALL TYPES`,
 * not `ALL`: the strip already carries a `LibraryFilter.ALL` chip, and a second
 * bare `ALL` beside it would read as the same control.
 */
internal fun libraryTypeFilterLabel(filter: TitleTypeFilter): String = when (filter) {
    TitleTypeFilter.ALL -> "ALL TYPES"
    TitleTypeFilter.MOVIES -> "MOVIES"
    TitleTypeFilter.SERIES -> "SERIES"
}

/**
 * The empty sentence a type chip earns, or null when it cannot be the reason
 * (the chips are all off).
 *
 * "Here", not Search's "match": nothing was searched - the viewer is looking at
 * a narrowed view of a list they own.
 */
internal fun libraryTypeEmptyText(filter: TitleTypeFilter): String? = when (filter) {
    TitleTypeFilter.ALL -> null
    TitleTypeFilter.MOVIES -> "No movies here."
    TitleTypeFilter.SERIES -> "No series here."
}

/**
 * The WATCHLIST view's empty line, for both screens.
 *
 * Three things used to be reported as one. A still-arriving remote fetch drew
 * "Watchlist is empty." (the local half clears `loading` first, so the sentence
 * spoke for a half that had not answered); a tracker that FAILED drew the same
 * sentence as a tracker that was never connected, and - when all three were
 * connected and all three failed - as a watchlist that genuinely holds nothing.
 * Neither is what happened, and neither offers the viewer a reason to try
 * again.
 *
 * So: the waiting state names the wait ([remoteLoading]), a failure says the
 * read failed and which service could not be reached, and "empty" is reserved
 * for the case where every configured source answered. A service that was
 * never connected is still listed, because "empty — Trakt not connected" is
 * useful information about a watchlist the viewer may have expected to be
 * longer.
 *
 * One function rather than two strings: this copy lives on the TV pane and the
 * phone pane, and the two drifting apart is how the phone ended up without the
 * em-dash sentence the TV had.
 */
internal fun libraryWatchlistEmptyText(
    loading: Boolean,
    remoteLoading: Boolean,
    simklConnected: Boolean,
    mdbListConfigured: Boolean,
    traktConnected: Boolean,
    failed: Set<LibraryRemote>,
    /**
     * The type-empty sentence (see [libraryTypeEmptyText]), or null when the type
     * chips are not the reason the grid is empty. Used only for the finished,
     * unfailed answer: a list still arriving and a read that failed both outrank
     * it, and neither is what a narrowed view means.
     */
    typeEmptyText: String? = null
): String {
    if (loading || remoteLoading) return "Loading watchlists…"

    // The viewer narrowed a watchlist that HAS rows, and every source answered:
    // the type chip is the narrower reason, so it names it.
    if (failed.isEmpty() && typeEmptyText != null) return typeEmptyText

    val reasons = buildList {
        // Unreachable first: it is the one reason the viewer can act on by
        // retrying, and the one that used to be reported as "empty".
        LibraryRemote.entries.filter { it in failed }.forEach {
            add("${it.label} unreachable")
        }
        if (!simklConnected) add("Simkl not connected")
        if (!mdbListConfigured) add("MDBList key not set")
        if (!traktConnected) add("Trakt not connected")
    }

    val headline = if (failed.isEmpty()) {
        "Watchlist is empty"
    } else {
        "Watchlist couldn't be loaded"
    }
    return if (reasons.isEmpty()) {
        "$headline."
    } else {
        // An em dash, not the full stop this once used: the reasons belong to
        // the sentence rather than being stranded after it.
        "$headline — ${reasons.joinToString(" · ")}."
    }
}
