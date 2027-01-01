package com.kennyb1201.kbstream.ui.search

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.BackHandler
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.reporting.UiFrameTrace
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.home.GlideAxis
import com.kennyb1201.kbstream.ui.home.glideLandingIndex
import com.kennyb1201.kbstream.ui.home.rememberHoldToGlide
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.home.HomeScreensaver
import com.kennyb1201.kbstream.ui.home.HomeViewModel
import com.kennyb1201.kbstream.ui.home.screensaverCleanSlides
import com.kennyb1201.kbstream.ui.screensaver.rememberScreensaver
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchCollectionResult
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchKeywordResult
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchPersonResult
import com.kennyb1201.kbstream.ui.detail.TvdbAttributionLine
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_DELAY_MS
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_STEPS
import com.kennyb1201.kbstream.ui.browse.rememberFocusHandBack
import com.kennyb1201.kbstream.ui.components.InfiniteScrollEffect
import com.kennyb1201.kbstream.ui.components.RailRow
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyListState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.KBSkeletonRailStack
import com.kennyb1201.kbstream.ui.components.landscapeTileHeight
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscape
import com.kennyb1201.kbstream.ui.components.rememberPosterSize
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_EMPTY
import com.kennyb1201.kbstream.ui.components.KBSectionHeader
import com.kennyb1201.kbstream.data.library.LibraryIds
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.trailerMenuAction
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.mobile.SearchScreenMobile
import com.kennyb1201.kbstream.ui.theme.KBFocusChipInset
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.components.WarmRowAhead
import com.kennyb1201.kbstream.ui.components.TrackFocusSteps
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize

@Composable
fun SearchScreen(
    onItemClick: (MetaPreview) -> Unit,
    onPersonClick: ((TmdbSearchPersonResult) -> Unit)? = null,
    onStudioClick: ((StudioSearchHit) -> Unit)? = null,
    onCollectionClick: ((TmdbSearchCollectionResult) -> Unit)? = null,
    // Browse-browser entries that drill into dedicated discover screens
    // (genres/keywords -> Tag, networks/services -> Studio, studios ->
    // Studio, collections -> Collection, decades -> Decade). Null =
    // entries navigate nowhere (standalone previews).
    // (id, name, isKeyword): the tag page runs both media types (B4).
    onOpenTagScreen: ((Int, String, Boolean) -> Unit)? = null,
    onOpenStudioScreen: ((Int, String, Boolean, Int?, Int?, Boolean, Int?) -> Unit)? = null,
    onOpenCollectionScreen: ((Int, String) -> Unit)? = null,
    onOpenDecadeScreen: ((Int, String) -> Unit)? = null,
    // Hoisted by MainActivity (survives Search -> Detail -> Back) so Back
    // lands on the same title. Defaults keep previews/standalone use working.
    listState: LazyListState = rememberIdleLazyListState(),
    viewModel: SearchViewModel = hiltViewModel()
) {
    // The phone entry: the same ViewModel, callbacks and hoisted list state,
    // laid out for touch. One branch; the TV page below is unchanged (see
    // SearchScreenMobile).
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        SearchScreenMobile(
            onItemClick = onItemClick,
            onPersonClick = onPersonClick,
            onStudioClick = onStudioClick,
            onCollectionClick = onCollectionClick,
            onOpenTagScreen = onOpenTagScreen,
            onOpenStudioScreen = onOpenStudioScreen,
            onOpenCollectionScreen = onOpenCollectionScreen,
            onOpenDecadeScreen = onOpenDecadeScreen,
            listState = listState,
            viewModel = viewModel
        )
        return
    }

    // Search's "Pick something" screen (spec 2026-12-08, picker). It is a
    // surface of THIS page rather than a navigation destination: Back closes it
    // onto the query, chips and scroll position exactly as they were left, and
    // nothing in the nav stack, no route and no Home surface is involved.
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val heroFieldFocus = remember { FocusRequester() }
    var pickerReturnFocus by remember { mutableStateOf<FocusRequester?>(null) }
    var pickerReturnPulse by remember { mutableStateOf(0) }
    if (pickerOpen) {
        PickerScreen(
            onClose = {
                pickerOpen = false
                pickerReturnPulse++
            },
            onOpenTitle = { candidate ->
                pickerOpen = false
                // The picker decides WHAT to watch; the normal path decides how
                // to play it, so this is an ordinary title open and never a
                // bypass of the streams picker.
                onItemClick(
                    MetaPreview(
                        id = candidate.id,
                        type = candidate.type,
                        name = candidate.name
                    )
                )
            }
        )
        return
    }

    // Round 2 C4: Search's D-pad walk arms the shared walk gate and meters its
    // own frames through the shared tracker.
    var searchWalkStep by remember { mutableStateOf(0) }
    TrackScrollFrames(label = "search", state = listState)
    TrackFocusSteps(label = "search", step = { searchWalkStep })
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val resultsRaw by viewModel.results.collectAsStateWithLifecycle()
    val actorResults by viewModel.actorResults.collectAsStateWithLifecycle()
    val studioResults by viewModel.studioResults.collectAsStateWithLifecycle()
    val collectionResults by viewModel.collectionResults.collectAsStateWithLifecycle()
    val keywordResults by viewModel.keywordResults.collectAsStateWithLifecycle()
    val actorHasMore by viewModel.actorHasMore.collectAsStateWithLifecycle()
    val studioHasMore by viewModel.studioHasMore.collectAsStateWithLifecycle()
    val collectionHasMore by viewModel.collectionHasMore.collectAsStateWithLifecycle()
    val keywordHasMore by viewModel.keywordHasMore.collectAsStateWithLifecycle()
    val actorLoadingMore by viewModel.actorLoadingMore.collectAsStateWithLifecycle()
    val actorLoadFailed by viewModel.actorLoadFailed.collectAsStateWithLifecycle()
    val studioLoadingMore by viewModel.studioLoadingMore.collectAsStateWithLifecycle()
    val studioLoadFailed by viewModel.studioLoadFailed.collectAsStateWithLifecycle()
    val collectionLoadingMore by viewModel.collectionLoadingMore.collectAsStateWithLifecycle()
    val collectionLoadFailed by viewModel.collectionLoadFailed.collectAsStateWithLifecycle()
    val keywordLoadingMore by viewModel.keywordLoadingMore.collectAsStateWithLifecycle()
    val keywordLoadFailed by viewModel.keywordLoadFailed.collectAsStateWithLifecycle()
    // Empty visible rail with source pages left: pull the next page so a
    // filtered-empty first page does not hide the page that has matches.
    LaunchedEffect(collectionResults.size, collectionHasMore, collectionLoadingMore, collectionLoadFailed) {
        if (collectionResults.isEmpty() && collectionHasMore && !collectionLoadingMore && !collectionLoadFailed) {
            viewModel.loadMoreCollections()
        }
    }
    LaunchedEffect(keywordResults.size, keywordHasMore, keywordLoadingMore, keywordLoadFailed) {
        if (keywordResults.isEmpty() && keywordHasMore && !keywordLoadingMore && !keywordLoadFailed) {
            viewModel.loadMoreKeywords()
        }
    }
    LaunchedEffect(actorResults.size, actorHasMore, actorLoadingMore, actorLoadFailed) {
        if (actorResults.isEmpty() && actorHasMore && !actorLoadingMore && !actorLoadFailed) {
            viewModel.loadMoreActors()
        }
    }
    LaunchedEffect(studioResults.size, studioHasMore, studioLoadingMore, studioLoadFailed) {
        if (studioResults.isEmpty() && studioHasMore && !studioLoadingMore && !studioLoadFailed) {
            viewModel.loadMoreStudios()
        }
    }
    val addonResultGroupsRaw by viewModel.addonResultGroups.collectAsStateWithLifecycle()
    // Add-ons that never answered (spec audit 2026-11-18, Browse L1): without
    // this, their rails were simply absent and read as "no matches".
    val addonNotice by viewModel.addonNotice.collectAsStateWithLifecycle()
    // Round 2 C3: root scope holds only the State objects; the reads happen
    // inside the tiles/menus that paint the badges, so a watched publish no
    // longer re-executes Search's root (43 flows used to).
    val watchedKeysState = viewModel.watchedKeys.collectAsStateWithLifecycle()
    val partialWatchedKeysState = viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val addonsLoading by viewModel.addonsLoading.collectAsStateWithLifecycle()
    val searching = isLoading || addonsLoading
    // A search that did not run is not an empty result set (see C4 in the
    // search deep dive): the phone has read this since the error state was
    // added; the TV page never did, so offline read as "No matches found."
    val searchError by viewModel.searchError.collectAsStateWithLifecycle()
    // Titles paging state: how many the query really has, whether the rail has
    // a next page, whether that page is in flight, and why it failed. The
    // Titles rail is the only one that pages.
    val titlesTotal by viewModel.titlesTotal.collectAsStateWithLifecycle()
    val titlesHaveMore by viewModel.titlesHaveMore.collectAsStateWithLifecycle()
    val titlesLoadingMore by viewModel.titlesLoadingMore.collectAsStateWithLifecycle()
    val titlesPageError by viewModel.titlesPageError.collectAsStateWithLifecycle()
    // The rail's own view controls: which type it shows and how it is ordered.
    // Both are views of the results already loaded, so they never re-query.
    val titlesAvailable by viewModel.titlesAvailable.collectAsStateWithLifecycle()
    val titleTypeFilter by viewModel.titleTypeFilter.collectAsStateWithLifecycle()
    val titleSort by viewModel.titleSort.collectAsStateWithLifecycle()
    val hideWatched by viewModel.hideWatched.collectAsStateWithLifecycle()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
    val resolvedIdsState = viewModel.resolvedIds.collectAsStateWithLifecycle()
    // Hidden titles are dropped as Search reads its own results, so a
    // result hidden from its long-press menu leaves both the TMDB rows
    // and the add-on rails without a re-query, and a rail the user
    // emptied out is dropped instead of rendering as a gap.
    val hiddenTitleKeys = rememberHiddenTitleKeys()
    val resultIsHidden: (SearchTitleResult) -> Boolean =
        remember(viewModel, hiddenTitleKeys, resolvedIdsState) {
            { result ->
                val tmdbId = result.id.removePrefix("tmdb:").toIntOrNull()
                val imdb = tmdbId?.let {
                    resolvedIdsState.value[viewModel.lookupKey(it, result.type)]
                }
                HiddenTitles.hides(
                    hiddenTitleKeys,
                    result.type,
                    result.name,
                    result.year,
                    result.id,
                    imdb
                )
            }
        }
    // With nothing hidden the answer is the input list itself. Resolution
    // batches land constantly while a search streams in, and each one re-runs
    // these remembers; returning the SAME list lets every rail below skip
    // instead of taking a fresh filtered copy on every batch. (filterNot always
    // allocates, even over an empty hidden set.)
    //
    // Round 2 C3: the filter is a derived state over the unread State object,
    // so a resolution batch only invalidates Search when the visible list
    // actually changes.
    val results by remember(resultsRaw, resolvedIdsState, hiddenTitleKeys) {
        derivedStateOf {
            if (hiddenTitleKeys.isEmpty()) {
                resultsRaw
            } else {
                resultsRaw.filterNot(resultIsHidden)
            }
        }
    }
    val addonResultGroups by remember(
        addonResultGroupsRaw,
        resolvedIdsState,
        hiddenTitleKeys
    ) {
        derivedStateOf {
            if (hiddenTitleKeys.isEmpty()) {
                addonResultGroupsRaw
            } else {
                addonResultGroupsRaw.mapNotNull { group ->
                    val visible = group.results.filterNot(resultIsHidden)
                    group.takeIf { visible.isNotEmpty() }?.copy(results = visible)
                }
            }
        }
    }
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val browseCategories by viewModel.browseCategories.collectAsStateWithLifecycle()
    val browseSubmenuLoading by viewModel.browseSubmenuLoading.collectAsStateWithLifecycle()
    val hiddenBrowseChips by viewModel.hiddenBrowseChips.collectAsStateWithLifecycle()
    val browseHomeShortcuts by viewModel.browseHomeShortcuts.collectAsStateWithLifecycle()

    // Add-on search rail title toggles (addon name / catalog type). These
    // apply ONLY to the addon search rails below — the built-in TMDB
    // "Titles" row has no addon or catalog type to show.
    //
    // Both toggles are SYNCED prefs, so the reads are keyed on the sync
    // revision: flipping one on the other TV has to relabel the add-on rails
    // already on screen rather than at the next visit here (see
    // [PrefsPayloadApplier.revision]).
    val context = LocalContext.current
    // Round 2 C3: the synced-pref revision used to be collected here, so any
    // prefs publish from the account re-executed the whole Search root. The
    // add-on rail title now owns that read (see AddonRailTitle below).

    // The recent-search chip whose long-press menu is open. A tap re-runs the
    // query, so the only thing the menu can offer is forgetting that one chip.
    var recentMenu by remember {
        mutableStateOf<String?>(null)
    }
    var focusedSuggestion by remember { mutableStateOf<String?>(null) }

    // Long-press context menu for title tiles (trending/search/add-on rails).
    var menuResult by remember {
        mutableStateOf<SearchTitleResult?>(
            null
        )
    }

    // Which rail's list the long-press menu was opened from, so its Hide can
    // resolve the successor WITHIN that rail. Add-on tiles are not part of the
    // TMDB `results` list, so before this the add-on rail's Hide searched that
    // list, found nothing, and let the framework drop the focus wherever it
    // liked (see the menu's onBeforeHide).
    var menuRailKey by remember {
        mutableStateOf(TITLES_RAIL_FOCUS_KEY)
    }
    var menuRailResults by remember {
        mutableStateOf<List<SearchTitleResult>>(emptyList())
    }

    // Long-press menus for the browse browser: a submenu chip offers "Hide",
    // the category strip offers "Unhide all" for the hidden chips under it.
    // One FocusRequester per browse chip, keyed by BrowseChipVisibility.key(),
    // owned HERE rather than inside the chip grid. The grid's own per-item
    // `remember(entry.name)` node is unreachable from the Hide action below,
    // which runs in this screen's scope - and Hide is the one action that has
    // to name a chip the viewer is not looking at (the one taking the hidden
    // chip's place) and hand it the focus. Same shape as the browser's own
    // tabFocusRequesters.
    val browseChipFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }

    var hiddenChipMenu by remember {
        mutableStateOf<Pair<String, BrowseEntry>?>(null)
    }

    // The browse chip a long-press menu should hand focus back to when it
    // closes, as (category key, chip name).
    //
    // The menu is drawn over this screen in its own focus group (see
    // PosterContextMenu), so once it goes nothing holds focus and the browser's
    // first focusable - the category strip - takes it. On a submenu of dozens
    // of entries that threw the viewer back to the top of the browser after a
    // menu that changed nothing about the list: "Add to Home" left the chip
    // exactly where it was and still moved focus off it. Naming the chip here
    // is what puts focus back on the one that was long-pressed.
    //
    // It lives in this composition rather than the ViewModel because closing
    // the menu never leaves this screen - and unlike the ViewModel's own
    // return-chip arm, it has to be observable state: adding a chip to Home
    // changes nothing else the browser is given, so nothing else would make it
    // recompose and notice the arm.
    var browseChipMenuReturn by remember {
        mutableStateOf<Pair<String, String>?>(null)
    }
    var categoryChipMenu by remember {
        mutableStateOf<BrowseCategory?>(null)
    }

    // The category TAB a just-closed tab menu wants focus back on, by key. The
    // tab menu is a focus group drawn over the strip (see PosterContextMenu),
    // so closing it used to leave focus nowhere and bounce the D-pad down into
    // the grid; this is the same hand-back the chip menus already do.
    var categoryTabMenuReturn by remember {
        mutableStateOf<String?>(null)
    }

    var lastPosterFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }

    // The two text fields' editing sessions, reported by `onEditingChanged`.
    // While the leanback IME is up the D-pad goes to the IME, not to this
    // screen's key handler, so typing produces no press the idle clock can see -
    // an editing field has to hold the screensaver's gate itself (spec
    // 2026-11-29, F2). Same rule SettingsModalGate enforces for Settings' text
    // fields, applied through the field's own callback because search has two
    // fields on two composables and no shared gate to announce through.
    var heroSearchEditing by remember { mutableStateOf(false) }
    var browseFilterEditing by remember { mutableStateOf(false) }

    // ── The screensaver on this page ──────────────────────────────
    //
    // The browser draws chips, never titles, so it has no pool of its own:
    // exactly as Settings does, the pool is Home's, borrowed from the
    // activity-scoped view model Home itself uses. A wall of category names
    // would be the alternative, and it is not a picture of anything.
    val screensaverHomeViewModel: HomeViewModel = hiltViewModel()
    var screensaverPool by remember { mutableStateOf(emptyList<MetaPreview>()) }
    // Round 2 C3: collect the two screensaver inputs inside the effect, not as
    // root state, so their publishes never re-execute Search's root.
    LaunchedEffect(screensaverHomeViewModel) {
        combine(
            screensaverHomeViewModel.rails,
            ProfileManager.activeProfile
        ) { _, _ -> Unit }.collect {
            screensaverPool = screensaverHomeViewModel.screensaverPoolForSettings()
        }
    }
    val screensaver = rememberScreensaver(
        pool = screensaverPool,
        surface = "search",
        // Every menu on the page, plus either field mid-edit. The return
        // records beside the menus (browseChipMenuReturn, categoryTabMenuReturn)
        // are not open menus - they are where a CLOSED menu wants focus back -
        // so they are deliberately absent.
        blocked = recentMenu != null ||
            menuResult != null ||
            hiddenChipMenu != null ||
            categoryChipMenu != null ||
            heroSearchEditing ||
            browseFilterEditing,
        // Search plays no on-screen trailer: a trailer opened from a result
        // leaves for the fullscreen player, which pauses the screen and the
        // host's resumed gate already answers.
        trailerPlaying = false,
        warmPool = { items -> screensaverHomeViewModel.warmScreensaverPool(items) },
        resolveSlides = { items ->
            screensaverCleanSlides(items) { meta ->
                screensaverHomeViewModel.screensaverCleanBackdrop(meta.id, meta.type)
            }
        },
        // The page's own rows stay composed under the overlay, so the restorer
        // on the root is what hands the D-pad back.
        captureFocus = { null },
        restoreFocus = {}
    )

    // The chip a long-press menu was opened on, as that chip's focus requester:
    // what lets the menu hand focus STRAIGHT back to the chip in the same
    // callback that closes it (see the chip menu's actions below). The browser's
    // own return arm cannot do this job on its own - it runs a frame later, and
    // by then the framework has already filled the gap with the page's first
    // focusable, the category strip at the very top of the browser, which is
    // what scrolled the screen up and then back down to the chip.
    var lastChipFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }

    // One requester per search-result tile, keyed by the identity its rail keys
    // it with ("type:id"). Owned here for the same reason the browse chips'
    // registry is: the menu's Hide runs in this screen's scope, and the tile
    // that takes a hidden one's place has to be named from outside the lazy
    // row. Without it the Hide handed focus to the tile that was leaving.
    val titleTileFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }

    // Closing a menu owes the D-pad a landing on the tile or chip that raised
    // it, and the landing is verified rather than assumed: the scrim and the
    // card are recomposed in the same frame, so a single request can miss
    // silently (see [rememberFocusHandBack]).
    val handFocusBack = rememberFocusHandBack()

    // A suggestion chip vanishing under focus (new results land) lands on the
    // field, a named target, instead of nowhere.
    LaunchedEffect(suggestions) {
        val focused = focusedSuggestion ?: return@LaunchedEffect
        if (focused !in suggestions) {
            focusedSuggestion = null
            handFocusBack(heroFieldFocus)
        }
    }

    // Picker close lands on the invoking control (or the field), verified.
    LaunchedEffect(pickerReturnPulse) {
        if (pickerReturnPulse == 0) return@LaunchedEffect
        handFocusBack(pickerReturnFocus ?: heroFieldFocus)
    }

    // ── Hold to glide the result rails (2026-12-05, the all-screens pass) ──
    //
    // The same Settings switch Home and the Library read, on this screen's
    // horizontal axis: a held Left/Right glides the rail under the focus instead
    // of walking it card by card, and a single press still steps exactly one
    // card (see rememberHoldToGlide). The switch is read once per entry, as Home
    // reads it, because only Settings changes it and a value that flipped under
    // a hold would change what the press means mid-hold.
    //
    // The frame line carries `search-glide`, not `home-glide`: the session's
    // frames are what this screen's paste is proved by, and a glide filed under
    // Home's label would be read as Home's (see UiFrameTrace.noteGlideActive).
    val glideContext = LocalContext.current
    val holdToGlide = remember { AppPreferences.getHoldToGlide(glideContext) }
    val glideActive = remember { mutableStateOf(false) }
    val railGlide = remember(holdToGlide) {
        RailGlide(
            enabled = holdToGlide,
            onActiveChange = { glideActive.value = it }
        )
    }
    LaunchedEffect(glideActive.value) {
        UiFrameTrace.noteGlideActive(glideActive.value, label = "search-glide")
    }
    DisposableEffect(Unit) {
        onDispose { UiFrameTrace.noteGlideActive(false, label = "search-glide") }
    }

    fun dismissTitleMenu() {
        menuResult = null
        handFocusBack(lastPosterFocusRequester)
    }

    fun removeRecentSearch(recent: String) {
        viewModel.removeRecentSearch(recent)
        recentMenu = null
        // The removed chip cannot keep focus; land on the named fallback.
        handFocusBack(heroFieldFocus)
    }

    fun toggleBrowseChipHome(categoryKey: String, entry: BrowseEntry) {
        val onHome = com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.contains(
            browseHomeShortcuts,
            categoryKey,
            entry.id,
            entry.name
        )
        handFocusBack(lastChipFocusRequester)
        if (onHome) {
            viewModel.removeBrowseChipFromHome(categoryKey, entry)
        } else {
            viewModel.addBrowseChipToHome(categoryKey, entry)
        }
        browseChipMenuReturn = categoryKey to entry.name
        hiddenChipMenu = null
    }

    fun hideBrowseChipFromRail(categoryKey: String, entry: BrowseEntry) {
        val successor = BrowseChipVisibility.successorKey(
            categoryKey = categoryKey,
            names = browseCategories
                .firstOrNull { it.key == categoryKey }
                ?.entries
                .orEmpty()
                .map { it.name },
            name = entry.name
        )
        successor?.let { key -> browseChipFocusRequesters[key]?.requestFocus() }
        viewModel.hideBrowseChip(categoryKey, entry)
        browseChipMenuReturn = null
        hiddenChipMenu = null
    }

    fun unhideCategoryChips(categoryKey: String) {
        viewModel.unhideAllBrowseChips(categoryKey)
        categoryTabMenuReturn = categoryKey
        categoryChipMenu = null
    }

    LaunchedEffect(Unit) {
        // Which chips are mirrored to Home can have changed while this screen
        // was away - the tile's own long-press removes one from Home - and the
        // browse chip menu decides between "Add to Home" and "Remove from
        // Home" from that list.
        viewModel.refreshBrowseHomeShortcuts()
        viewModel.refreshBrowseLanguage()
        viewModel.onOpenTagScreen = onOpenTagScreen
        viewModel.onOpenStudioScreen = onOpenStudioScreen
        viewModel.onOpenCollectionScreen = onOpenCollectionScreen
        viewModel.onOpenDecadeScreen = onOpenDecadeScreen

        // A query handed over by the system search surface (TV remote mic) or
        // a voice deep link: submit it as if it had been typed, so the results
        // are already loading when this screen appears. Consume-and-forget, so
        // returning to Search later does not re-run the old query.
        SearchSeed.consume()?.let { spoken ->
            if (spoken.isNotBlank()) viewModel.onQueryChanged(spoken)
        }
    }

    // NOTE: no onDispose reset here — SearchViewModel is activity-scoped, so
    // its state survives navigating into a collection/detail screen and back,
    // returning you to the same results instead of a fresh search. The VM
    // clears its own transient state when a new search starts.
    // Scroll position comes from the hoisted LazyListState (see signature):
    // Back from a drill-down restores the list at the same title. Exiting
    // Search itself resets it in MainActivity's BackHandler.
    //
    // FOCUS needs the process-scoped record: this screen's composition (and
    // with it every tile's requester) is disposed for the trip, so the scroll
    // came back on the right title with the D-pad still on the search field.
    // The record names the tile; the retry helper covers a rail that is still
    // putting that tile back (see SearchReturnFocus).
    // The record is SPENT ONLY ONCE THE LANDING IS VERIFIED, and the tile is
    // looked up again on every attempt. Resolving it once, before the retry
    // loop, was the gap: the map has no entry until the tile that names it has
    // been composed, so a first-composition miss was a null lookup, the record
    // was already consumed, and nothing ever asked again - Back from a title
    // left the D-pad on the search field with the viewer's place in the results
    // silently lost. (SearchScreenPart2's chip return already keeps its record
    // until the landing answers; GuideScreen's restore resolves inside its
    // loop.)
    LaunchedEffect(Unit) {
        val target = SearchReturnFocus.peek() ?: return@LaunchedEffect
        var landed = false
        var attempts = 0
        while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            attempts++
            val requester = titleTileFocusRequesters[target.tileKey] ?: continue
            landed = runCatching { requester.requestFocus() }.getOrDefault(false)
        }
        if (landed) SearchReturnFocus.consume()
    }

    // Counted from the RAW lists, before the hidden filter drops rows: a viewer
    // who has hidden every hit still MATCHED something, so the "No matches
    // found" card must not stand in for results they chose to hide (LS-P2-6).
    // Counted from the RAW lists, before the hidden filter AND before the type
    // filter ([titlesAvailable] is the unfiltered loaded count): a viewer who
    // filtered to Series did not search for something that does not exist, and
    // the generic no-results card must not say they did.
    val totalCount = titlesAvailable + actorResults.size + studioResults.size +
        collectionResults.size + keywordResults.size +
        addonResultGroupsRaw.sumOf { it.results.size }
    val hiddenMatchCount = if (hiddenTitleKeys.isEmpty()) 0 else {
        resultsRaw.count { resultIsHidden(it) } +
            addonResultGroupsRaw.sumOf { group -> group.results.count { resultIsHidden(it) } }
    }
    // A filter or hidden-title pass that empties the visible rail must keep
    // pulling pages until a card lands or the rail is truly exhausted.
    LaunchedEffect(results.size, titlesHaveMore, titlesLoadingMore, titlesPageError, isLoading, addonsLoading, query) {
        if (query.isNotBlank() && !searching && results.isEmpty() && titlesHaveMore &&
            !titlesLoadingMore && titlesPageError == null
        ) {
            viewModel.loadMoreTitles()
        }
    }

    // ...but the hero's OWN count line quotes what is on the screen (spec audit
    // 2026-11-18, Browse L5). The addon term above is raw while the addon rails
    // draw the hidden-filtered groups and `catalogCount` is the filtered list, so
    // "213 matches" could sit above 180 cards after hiding titles. The raw total
    // keeps its one job - deciding whether anything MATCHED (the empty card) -
    // and the quoted count is the filtered one on every term.
    val shownCount = results.size + actorResults.size + studioResults.size +
        collectionResults.size + keywordResults.size +
        addonResultGroups.sumOf { it.results.size }

    // Full-bleed screen: edge spacing lives in the LazyColumn's
    // contentPadding, not on the container, so the poster rails can draw
    // their focused borders + glow all the way to the screen edge without
    // being clipped by a fixed-inset parent. Rail-level contentPadding
    // (SEARCH_RAIL_EDGE_PADDING) keeps the same visual margin as before.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            // Any press keeps the screensaver's idle clock pushed out. Never
            // consumed: the press still has to reach the focus system.
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    screensaver.onActivity()
                    searchWalkStep++
                }
                false
            }
            // The page's rails never leave composition while the show is up, so
            // this is what restores focus to the control that held it.
            .focusRestorer()
    ) {
        LazyColumn(
            state = listState,
            // Dig four's global finding: no pre-composition outside Home. The
            // rail below the viewport (and the one above it) is composed while
            // the list is idle (the window rides `listState`).
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = SEARCH_RAIL_EDGE_PADDING,
                end = SEARCH_RAIL_EDGE_PADDING,
                top = 16.dp,
                bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "hero") {
                SearchHero(
                    query = query,
                    onQueryChanged = viewModel::onQueryChanged,
                    onSubmit = { viewModel.commitSearch() },
                    totalCount = shownCount,
                    catalogCount = results.size,
                    titlesTotal = titlesTotal,
                    titleTypeFilter = titleTypeFilter,
                    actorCount = actorResults.size,
                    studioCount = studioResults.size,
                    collectionCount = collectionResults.size,
                    keywordCount = keywordResults.size,
                    addonCount = addonResultGroups.sumOf { it.results.size },
                    isLoading = isLoading,
                    // The field reports when the leanback IME owns it, which
                    // holds the screensaver's gate: while the keyboard is up
                    // the D-pad never reaches this screen's key handler.
                    onEditingChanged = { heroSearchEditing = it },
                    fieldFocusRequester = heroFieldFocus
                )
            }

            if (suggestions.isNotEmpty()) {
                item(key = "suggestions") {
                    Column {
                        KBSectionHeader(title = stringResource(R.string.search_suggestions))
                        RailRow(
                            contentPadding = PaddingValues(
                                top = 2.dp,
                                bottom = 4.dp,
                                start = KBFocusChipInset,
                                end = KBFocusChipInset
                            ),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            // The column has already placed this item at the
                            // screen edge; the inset above is only the row's own
                            // clip room, cancelled here so the chips line up
                            // with the heading over them.
                            modifier = Modifier.offset(x = -KBFocusChipInset)
                        ) {
                            items(
                                items = suggestions,
                                key = { suggestion: String -> "suggestion:$suggestion" }
                            ) { suggestion: String ->
                                SearchChip(
                                    label = suggestion,
                                    onClick = { viewModel.onSuggestionClicked(suggestion) },
                                    modifier = Modifier.onFocusChanged {
                                        if (it.isFocused) focusedSuggestion = suggestion
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (query.isBlank() && recentSearches.isNotEmpty()) {
                item(key = "recent_section") {
                    Column {
                        KBSectionHeader(title = stringResource(R.string.search_recent_searches))
                        RailRow(
                            contentPadding = PaddingValues(
                                top = 2.dp,
                                bottom = 4.dp,
                                start = KBFocusChipInset,
                                end = KBFocusChipInset
                            ),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.offset(x = -KBFocusChipInset)
                        ) {
                            items(
                                items = recentSearches,
                                // Prefixed like the phone's keys (and like the
                                // fixed CLEAR RECENT item below): a search for
                                // the literal "clear_recent" used to mint a
                                // second item with that exact key, and LazyRow
                                // throws on duplicate keys.
                                key = { recent: String -> "recent:$recent" }
                            ) { recent: String ->
                                SearchChip(
                                    label = recent,
                                    onClick = { viewModel.onRecentSearchClicked(recent) },
                                    // Hold Select to forget just this one.
                                    onLongClick = { recentMenu = recent },
                                    semanticsActions = listOf(
                                        KBCustomAction(
                                            label = stringResource(R.string.search_remove_from_recents),
                                            destructive = true
                                        ) { removeRecentSearch(recent) }
                                    )
                                )
                            }

                            item(key = "clear_recent") {
                                SearchChip(
                                    // A chip label is a control label, so it
                                    // takes the app's ALL-CAPS casing - the
                                    // recent-searches strip was the last chip
                                    // still written in sentence case.
                                    label = stringResource(R.string.search_clear_recent),
                                    onClick = viewModel::clearRecentSearches,
                                    accent = false
                                )
                            }
                        }
                    }
                }
            }

            // Browse browser: fills the old trending spot on the blank
            // state, and the no-results whitespace on failed searches.
            // Every entry opens its dedicated discover screen (the genre,
            // service, and decade screens own rails/pagination now).
            // A FAILED query is not an invitation to browse: the browser is
            // gated on there being no error, exactly as the phone's condition
            // is (see SearchScreenMobile).
            if (query.isBlank()) {
                item(key = "browse_browser") {
                    val browseSemanticsContext = androidx.compose.ui.platform.LocalContext.current
                    val kbResources = androidx.compose.ui.platform.LocalResources.current
                    SearchBrowseBrowser(
                        viewModel = viewModel,
                        categories = browseCategories,
                        chipFocusRequesters = browseChipFocusRequesters,
                        submenuLoading = browseSubmenuLoading,
                        returnChipName = browseChipMenuReturn,
                        onReturnChipNameConsumed = { browseChipMenuReturn = null },
                        returnCategoryKey = categoryTabMenuReturn,
                        onReturnCategoryKeyConsumed = { categoryTabMenuReturn = null },
                        // The browser's own filter field reports its editing
                        // session for the same gate reason as the hero field.
                        onFilterEditingChanged = { browseFilterEditing = it },
                        // The entry moved into the browser itself (spec
                        // 2026-12-08): under the Browse header, above the
                        // category chips, drawn as one of them. One entry, not
                        // two - the row that used to sit under the field is
                        // gone.
                        onOpenPicker = {
                            pickerReturnFocus = lastChipFocusRequester
                            pickerOpen = true
                        },
                        onChipLongPress = { categoryKey, entry, chipRequester ->
                            // Kept, not just used to open the menu: it is what
                            // the menu hands focus back with.
                            lastChipFocusRequester = chipRequester
                            hiddenChipMenu = categoryKey to entry
                        },
                        onChipSemanticsActions = { categoryKey, entry ->
                            val onHome = com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.contains(
                                browseHomeShortcuts,
                                categoryKey,
                                entry.id,
                                entry.name
                            )
                            listOf(
                                KBCustomAction(
                                    label = kbResources.getString(
                                        if (onHome) {
                                            R.string.library_remove_from_home
                                        } else {
                                            R.string.search_add_to_home
                                        }
                                    ),
                                    destructive = onHome
                                ) { toggleBrowseChipHome(categoryKey, entry) },
                                KBCustomAction(
                                    label = kbResources.getString(R.string.search_hide),
                                    destructive = true
                                ) { hideBrowseChipFromRail(categoryKey, entry) }
                            )
                        },
                        onCategorySemanticsActions = { category ->
                            val hiddenCount = BrowseChipVisibility.countHidden(
                                category.key,
                                hiddenBrowseChips
                            )
                            if (hiddenCount > 0) {
                                listOf(
                                    KBCustomAction(
                                        label = kbResources.getString(
                                            R.string.search_unhide_all_count,
                                            hiddenCount
                                        )
                                    ) { unhideCategoryChips(category.key) }
                                )
                            } else {
                                emptyList()
                            }
                        },
                        onCategoryLongPress = { category ->
                            // Nothing to offer unless this category actually
                            // has hidden chips to bring back.
                            val hiddenCount = BrowseChipVisibility.countHidden(
                                category.key,
                                hiddenBrowseChips
                            )
                            if (hiddenCount > 0) categoryChipMenu = category
                        }
                    )
                }
            }

            if (searching && totalCount == 0) {
                item(key = "loading") {
                    // Poster-shaped placeholders rather than the status card:
                    // loading is the one state whose shape is known in advance
                    // (see KBSkeleton), and the results the viewer is waiting on
                    // are titled rails of poster tiles. The zero horizontal
                    // padding is deliberate - the LazyColumn has already placed
                    // this item at the screen edge, so a second inset would sit
                    // the placeholders 24dp inside the rails that replace them.
                    val skeletonSize = rememberPosterSize()
                    val skeletonLandscape = rememberGlobalLandscape()
                    KBSkeletonRailStack(
                        posterWidth = if (skeletonLandscape) {
                            landscapeTileWidth(skeletonSize.width)
                        } else {
                            skeletonSize.width
                        },
                        posterHeight = if (skeletonLandscape) {
                            landscapeTileHeight(skeletonSize.width)
                        } else {
                            skeletonSize.height
                        },
                        // The states are separate LazyColumn items with their own
                        // keys, so animating the items themselves is what makes
                        // loading -> results a crossfade rather than two
                        // structural changes in consecutive frames. Search is
                        // typed live: every keystroke restructured this screen.
                        modifier = Modifier
                            .then(kbAnimateItem())
                            .padding(vertical = 8.dp),
                        railCount = 2,
                        horizontalPadding = 0.dp,
                        shape = posterEdgeShape()
                    )
                }
            }

            val error = searchError
            if (!searching && error != null) {
                item(key = "search_error") {
                    KBStatusMessage(
                        message = error,
                        onRetry = { viewModel.search(query) },
                        actionLabel = stringResource(R.string.action_try_again),
                        modifier = Modifier
                            .then(kbAnimateItem())
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    )
                }
            }

            if (!searching && searchError == null && query.isNotBlank() && totalCount == 0) {
                item(key = "no_results") {
                    KBStatusMessage(
                        icon = KB_STATUS_ICON_EMPTY,
                        message = if (hiddenMatchCount > 0) {
                            stringResource(R.string.search_all_results_hidden, hiddenMatchCount)
                        } else {
                            stringResource(R.string.search_no_matches_found)
                        },
                        modifier = Modifier
                            .then(kbAnimateItem())
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    )
                }
            } else if (!searching && searchError == null && query.isNotBlank() &&
                totalCount > 0 && shownCount == 0 && hiddenMatchCount > 0
            ) {
                item(key = "all_results_hidden") {
                    KBStatusMessage(
                        icon = KB_STATUS_ICON_EMPTY,
                        message = stringResource(R.string.search_all_results_hidden, hiddenMatchCount),
                        modifier = Modifier
                            .then(kbAnimateItem())
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    )
                }
            }

            // The section exists whenever titles were LOADED, not whenever the
            // current view of them is non-empty: a type filter that excludes
            // everything still has to leave its chips on screen, or the viewer
            // would be stuck in an empty filter with no way back to All.
            //
            // `results` is in the gate too because it is what the PREVIOUS
            // query left on screen through the next search's debounce - the
            // loaded count has already been reset by then.
            if (results.isNotEmpty() || titlesAvailable > 0) {
                item(key = "titles_section") {
                    Column(modifier = Modifier.then(kbAnimateItem())) {
                        KBSectionHeader(title = stringResource(R.string.public_lists_titles))
                        // The rail's own controls, directly above it: type
                        // filter and order. Both are views of the results
                        // already loaded (see setTitleTypeFilter/TitleSort), so
                        // activating one never re-queries TMDB. Chip labels
                        // take the app's all-caps control casing.
                        //
                        // Selecting a chip keeps the D-pad on the chip just
                        // pressed (Batch E item 8); results update in place.
                        //
                        // Back from a Detail opened here puts this rail back on
                        // the tile that was pressed (see SearchReturnFocus).
                        // The state is created with that tile's index because
                        // the rail re-composes at offset 0 otherwise, and a
                        // tile past the first visible few has no focus node
                        // to hand focus to.
                        val railReturn = SearchReturnFocus.peek()
                        val titlesRailState = rememberIdleLazyListState(
                            initialFirstVisibleItemIndex =
                                if (railReturn?.railKey == TITLES_RAIL_FOCUS_KEY) {
                                    railReturn.position + TITLES_WARM_ROW_OFFSET
                                } else {
                                    0
                                }
                        )
                        RailRow(
                            contentPadding = PaddingValues(
                                top = 2.dp,
                                bottom = 2.dp,
                                start = KBFocusChipInset,
                                end = KBFocusChipInset
                            ),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.offset(x = -KBFocusChipInset)
                        ) {
                            item(key = "titles_filter_all") {
                                SearchChip(
                                    label = stringResource(R.string.search_all),
                                    accent = titleTypeFilter == TitleTypeFilter.ALL,
                                    onClick = {
                                        viewModel.setTitleTypeFilter(TitleTypeFilter.ALL)
                                    }
                                )
                            }
                            item(key = "titles_filter_movies") {
                                SearchChip(
                                    label = stringResource(R.string.actor_movies),
                                    accent = titleTypeFilter == TitleTypeFilter.MOVIES,
                                    onClick = {
                                        viewModel.setTitleTypeFilter(TitleTypeFilter.MOVIES)
                                    }
                                )
                            }
                            item(key = "titles_filter_series") {
                                SearchChip(
                                    label = stringResource(R.string.public_lists_series),
                                    accent = titleTypeFilter == TitleTypeFilter.SERIES,
                                    onClick = {
                                        viewModel.setTitleTypeFilter(TitleTypeFilter.SERIES)
                                    }
                                )
                            }
                            item(key = "titles_sort_best") {
                                SearchChip(
                                    label = stringResource(R.string.search_best_match),
                                    accent = titleSort == TitleSort.BEST_MATCH,
                                    onClick = {
                                        viewModel.setTitleSort(TitleSort.BEST_MATCH)
                                    }
                                )
                            }
                            item(key = "titles_sort_newest") {
                                SearchChip(
                                    label = stringResource(R.string.search_newest),
                                    accent = titleSort == TitleSort.NEWEST,
                                    onClick = {
                                        viewModel.setTitleSort(TitleSort.NEWEST)
                                    }
                                )
                            }
                            item(key = "titles_sort_oldest") {
                                SearchChip(
                                    label = stringResource(R.string.search_sort_oldest),
                                    accent = titleSort == TitleSort.OLDEST,
                                    onClick = {
                                        viewModel.setTitleSort(TitleSort.OLDEST)
                                    }
                                )
                            }
                            item(key = "titles_sort_rating") {
                                SearchChip(
                                    label = stringResource(R.string.search_sort_rating),
                                    accent = titleSort == TitleSort.RATING,
                                    onClick = {
                                        viewModel.setTitleSort(TitleSort.RATING)
                                    }
                                )
                            }
                            item(key = "titles_sort_az") {
                                SearchChip(
                                    label = stringResource(R.string.search_a_z),
                                    accent = titleSort == TitleSort.AZ,
                                    onClick = {
                                        viewModel.setTitleSort(TitleSort.AZ)
                                    }
                                )
                            }
                            item(key = "titles_hide_watched") {
                                SearchChip(
                                    label = stringResource(R.string.search_hide_watched),
                                    accent = hideWatched,
                                    onClick = { viewModel.setHideWatched(!hideWatched) }
                                )
                            }
                        }
                        // Ask for the next page as the rail nears its end.
                        // This is the app's shared sentinel (see
                        // InfiniteScrollEffect), so the Titles rail prefetches
                        // exactly as far from the end as every other paged
                        // surface does. The LazyRow's own layout is the signal
                        // because it is the one both ways of arriving produce:
                        // a D-pad focus on a late card scrolls it into view,
                        // and a swipe simply scrolls.
                        //
                        // A page that FAILED is not retried by the sentinel:
                        // hasMore is false to it while the error stands, and
                        // the tail item's TRY AGAIN is the retry.
                        InfiniteScrollEffect(
                            listState = titlesRailState,
                            itemCount = results.size + TITLES_WARM_ROW_OFFSET,
                            hasMore = titlesHaveMore && titlesPageError == null,
                            isLoadingMore = titlesLoadingMore,
                            onLoadMore = viewModel::loadMoreTitles
                        )
                        RailRow(
                            state = titlesRailState,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(
                                top = 2.dp,
                                // 4dp, matching the suggestion and recent rows
                                // above: the room a focused tile's ring needs
                                // below it inside the row's own clip. Two
                                // rails of the same posters sat 2dp and 4dp.
                                bottom = 4.dp,
                                start = KBFocusChipInset,
                                end = KBFocusChipInset
                            ),
                            modifier = Modifier
                                .offset(x = -KBFocusChipInset)
                                .then(
                                    // Hold Left / Right to glide the Titles rail
                                    // (see rememberHoldToGlide). The landing is
                                    // the tile the row stopped on, asked for by
                                    // the same key the tile registered with.
                                    rememberHoldToGlide(
                                        state = titlesRailState,
                                        axis = GlideAxis.Horizontal,
                                        enabled = holdToGlide,
                                        surface = "search",
                                        onGlideActiveChange = { glideActive.value = it },
                                        onLanded = { info ->
                                            val result = glideLandingIndex(info)
                                                ?.let { titlesResultIndex(it) }
                                                ?.let { results.getOrNull(it) }
                                            handFocusBack(
                                                result?.let {
                                                    titleTileFocusRequesters[
                                                        searchTileFocusKey(
                                                            TITLES_RAIL_FOCUS_KEY,
                                                            "${it.type}:${it.id}"
                                                        )
                                                    ]
                                                }
                                            )
                                        }
                                    )
                                )
                        ) {
                            if (results.isEmpty()) {
                                // Only a type filter can empty the rail here:
                                // with All, a non-zero loaded count means there
                                // are cards. The message says WHICH filter came
                                // up empty rather than claiming the search
                                // found nothing, and the chips above stay
                                // mounted so the viewer can go back to All.
                                item(key = "titles_type_empty") {
                                    KBStatusMessage(
                                        icon = KB_STATUS_ICON_EMPTY,
                                        message = stringResource(
                                            when (titleTypeFilter) {
                                                TitleTypeFilter.MOVIES -> R.string.search_titles_empty_movies
                                                TitleTypeFilter.SERIES -> R.string.search_titles_empty_series
                                                TitleTypeFilter.ALL -> R.string.search_titles_empty_all
                                            }
                                        ),
                                        // A row item, so it needs the row's own
                                        // viewport width to sit in the rail's
                                        // place rather than shrink to the text.
                                        modifier = Modifier
                                            .fillParentMaxWidth()
                                            .padding(vertical = 8.dp)
                                    )
                                }
                            }
                            // Round four F5: the titles rail's next posters,
                            // decoded before the D-pad walks to them. Poster Size
                            // dp, because that is the box GlobalPosterCard is
                            // handed; portrait only, because a landscape tile
                            // draws resolved TMDB art instead.
                            //
                            // Inside an ITEM, not in the rail's scope: this is
                            // composable work (a density read, a remembered size),
                            // and a LazyListScope builder cannot call any of it.
                            item(key = "titles_warm") {
                                val searchPosterSize = rememberPosterSize()
                                val searchLandscape = AppPreferences.landscapePostersActive(
                                    LocalContext.current
                                )
                                if (!searchLandscape) {
                                    val searchDensity = LocalDensity.current
                                    WarmRowAhead(
                                        state = titlesRailState,
                                        count = results.size,
                                        sizePx = with(searchDensity) {
                                            IntSize(
                                                searchPosterSize.width.roundToPx(),
                                                searchPosterSize.height.roundToPx()
                                            )
                                        }
                                    ) { index -> results.getOrNull(index)?.poster }
                                }
                            }
                            itemsIndexed(
                                items = results,
                                // Type-qualified: a movie and a series can share
                                // a TMDB id, and a bare id key then collides -
                                // LazyRow throws on duplicate keys and the two
                                // tiles fight over one slot.
                                key = { _, result: SearchTitleResult ->
                                    "${result.type}:${result.id}"
                                },
                                contentType = { _, _ -> "title" }
                            ) { index, result ->
                                // From the screen's registry rather than a
                                // local remember, so the menu's Hide can reach
                                // a tile it is not looking at (see
                                // titleTileFocusRequesters).
                                // Keyed by the rail AND the tile (see
                                // searchTileFocusKey), so the same title on two
                                // rails cannot share one node and an add-on
                                // rail's tile is reachable from the menu's Hide.
                                val tileKey = searchTileFocusKey(
                                    TITLES_RAIL_FOCUS_KEY,
                                    "${result.type}:${result.id}"
                                )
                                // Remembered, for the same reason the browse
                                // grid's registry lookup is: a FocusRequester
                                // built during composition outside a remember
                                // block is what lint's RememberInComposition
                                // rule rejects (see BrowseBrowser).
                                val requester = remember(tileKey) {
                                    titleTileFocusRequesters.getOrPut(tileKey) {
                                        FocusRequester()
                                    }
                                }

                                // Stable per-tile handlers and modifier (perf
                                // spec 2026-11-22, item 4 remainder): a rail
                                // pass used to hand every tile a fresh click, so
                                // no tile could skip. The handler, the rail's
                                // list and the menu state are read through
                                // rememberUpdatedState, so only the tile's own
                                // values are keys.
                                val currentOnItemClick = rememberUpdatedState(onItemClick)
                                val currentResults = rememberUpdatedState(results)
                                val tileClick = remember(result, tileKey, index) {
                                    {
                                        SearchReturnFocus.record(
                                            SearchReturnTarget(
                                                tileKey = tileKey,
                                                railKey = TITLES_RAIL_FOCUS_KEY,
                                                position = index
                                            )
                                        )
                                        viewModel.onResultOpened(result)
                                        currentOnItemClick.value(result.meta)
                                    }
                                }
                                val tileLongClick = remember(result, requester, tileKey) {
                                    {
                                        lastPosterFocusRequester = requester
                                        menuRailKey = TITLES_RAIL_FOCUS_KEY
                                        menuRailResults = currentResults.value
                                        menuResult = result
                                    }
                                }
                                val tileModifier = remember(requester) {
                                    Modifier.focusRequester(requester)
                                }

                                TitlePosterTile(
                                    result = result,
                                    watched = watchedTile(
                                        result = result,
                                        resolvedIds = resolvedIdsState.value,
                                        watchedKeys = watchedKeysState.value,
                                        viewModel = viewModel
                                    ),
                                    isPartiallyWatched = partialWatchedTile(
                                        result = result,
                                        resolvedIds = resolvedIdsState.value,
                                        partialWatchedKeys = partialWatchedKeysState.value,
                                        viewModel = viewModel
                                    ),
                                    onClick = tileClick,
                                    onLongClick = tileLongClick,
                                    modifier = tileModifier
                                )
                            }

                            if (titlesLoadingMore || titlesPageError != null) {
                                item(key = "titles_tail") {
                                    SearchRailTail(
                                        loading = titlesLoadingMore,
                                        error = titlesPageError,
                                        onRetry = viewModel::loadMoreTitles
                                    )
                                }
                            }
                        }
                        if (results.any { it.fromTvdb }) {
                            TvdbAttributionLine(
                                Modifier.padding(top = 2.dp),
                                clickable = false
                            )
                        }
                    }
                }
            }

            // Outside the rails' own `isNotEmpty` gate on purpose: the notice's
            // whole job is to speak when there is nothing beside it.
            if (query.isNotBlank() && addonNotice != null) {
                item(key = "addons_notice") {
                    SearchAddonNotice(text = addonNotice.orEmpty(), phone = false)
                }
            }

            if (query.isNotBlank() && addonResultGroups.isNotEmpty()) {
                addonResultGroups.forEach { group ->
                    // Identity key, never the position (LS-P2-3): the add-on
                    // rails publish as each add-on answers, so a slow one
                    // shifts every rail after it. A positional key would then
                    // read as a brand-new item and throw away the rail's
                    // remembered scroll and focus. The view model coalesces
                    // rails that share this identity, so it stays unique.
                    item(
                        // The view model's own identity, not a second spelling of
                        // it: the key has to be injective, and a separator the
                        // add-on name can contain (a colon) would let one rail
                        // forge another's key - the duplicate-key crash this is
                        // keyed by identity to avoid.
                        key = "addons_rail:" + addonRailIdentity(
                            addonName = group.addonName,
                            railLabel = group.railLabel,
                            catalogType = group.catalogType
                        )
                    ) {
                        val addonIdentity = addonRailIdentity(
                            addonName = group.addonName,
                            railLabel = group.railLabel,
                            catalogType = group.catalogType
                        )
                        // This rail's tile-focus key space (see
                        // searchTileFocusKey), named once for both the tiles
                        // and the return record.
                        val railKey = "addon\u0001$addonIdentity"
                        // Same hand-back as the Titles rail above: a rail that
                        // composes at offset 0 cannot focus a tile the viewer
                        // had scrolled to.
                        val railReturn = SearchReturnFocus.peek()
                        val addonRailState = rememberIdleLazyListState(
                            initialFirstVisibleItemIndex =
                                if (railReturn?.railKey == railKey) railReturn.position else 0
                        )
                        SearchRail(
                            title = AddonRailTitle(
                                addonName = group.addonName,
                                railLabel = group.railLabel,
                                type = group.catalogType,
                                hiddenByCap = group.hiddenByCap
                            ),
                            state = addonRailState,
                            glide = railGlide,
                            // The tile the row stopped on, by the key it registered
                            // with (see SearchRail.onGlideLanded).
                            onGlideLanded = { index ->
                                val landed = group.results.getOrNull(index)
                                handFocusBack(
                                    landed?.let { result ->
                                        titleTileFocusRequesters[
                                            searchTileFocusKey(
                                                railKey,
                                                "${result.type}:${result.id}"
                                            )
                                        ]
                                    }
                                )
                            },
                            // Warm-ahead F2: an add-on rail composes cold
                            // otherwise - up to 40 tiles, each decoding on first
                            // sight while the Titles rail above walked warm.
                            warm = RailWarm(group.results.size) { index ->
                                group.results.getOrNull(index)?.poster
                            }
                        ) {
                            itemsIndexed(
                                items = group.results,
                                // Type-qualified for the same reason the Titles
                                // rail above is (see the comment there): an
                                // add-on's /search can return the same id as
                                // both a movie and a series, and a bare-id key
                                // then collides - LazyRow throws on duplicate
                                // keys instead of drawing the second tile. The
                                // rail index is not enough to disambiguate
                                // them: they are two entries in THIS list.
                                // The positional index is also left out of the
                                // key (LS-P2-3): the type-qualified id is
                                // already unique within the rail, and a key
                                // that changes when the rail moves would reset
                                // this LazyRow's scroll.
                                key = { _, result: SearchTitleResult ->
                                    "addon:${result.type}:${result.id}"
                                },
                                contentType = { _, _ -> "addon-title" }
                            ) { index, result ->
                                // Rail identity + tile key, so the menu's Hide
                                // can name the tile that takes a hidden one's
                                // place (see searchTileFocusKey). The old local
                                // `remember(result.id)` was invisible outside
                                // this lazy row.
                                val tileKey = searchTileFocusKey(
                                    railKey,
                                    "${result.type}:${result.id}"
                                )
                                val requester = remember(tileKey) {
                                    titleTileFocusRequesters.getOrPut(tileKey) {
                                        FocusRequester()
                                    }
                                }

                                // Stable per-tile handlers and modifier (perf
                                // spec 2026-11-22, item 4 remainder), the same
                                // shape as the Titles rail above.
                                val currentOnItemClick = rememberUpdatedState(onItemClick)
                                val currentGroupResults = rememberUpdatedState(group.results)
                                val tileClick = remember(result, tileKey, railKey, index) {
                                    {
                                        SearchReturnFocus.record(
                                            SearchReturnTarget(
                                                tileKey = tileKey,
                                                railKey = railKey,
                                                position = index
                                            )
                                        )
                                        viewModel.onResultOpened(result)
                                        currentOnItemClick.value(result.meta)
                                    }
                                }
                                val tileLongClick = remember(result, requester, railKey) {
                                    {
                                        lastPosterFocusRequester = requester
                                        menuRailKey = railKey
                                        menuRailResults = currentGroupResults.value
                                        menuResult = result
                                    }
                                }
                                val tileModifier = remember(requester) {
                                    Modifier.focusRequester(requester)
                                }

                                TitlePosterTile(
                                    result = result,
                                    watched = watchedTile(
                                        result = result,
                                        resolvedIds = resolvedIdsState.value,
                                        watchedKeys = watchedKeysState.value,
                                        viewModel = viewModel
                                    ),
                                    isPartiallyWatched = partialWatchedTile(
                                        result = result,
                                        resolvedIds = resolvedIdsState.value,
                                        partialWatchedKeys = partialWatchedKeysState.value,
                                        viewModel = viewModel
                                    ),
                                    onClick = tileClick,
                                    onLongClick = tileLongClick,
                                    modifier = tileModifier
                                )
                            }
                        }
                    }
                }
            }

            // The taxonomy rails follow the add-on rails, in ascending
            // breadth: collections and keywords describe the query, people and
            // studios name who made the results. The person rail is titled
            // "People" because the search has no department filter - its cards
            // carry directors and writers as well as actors.
            if (collectionResults.isNotEmpty()) {
                item(key = "collections_rail") {
                    // And again for the collection page.
                    val railReturn = SearchReturnFocus.peek()
                    val collectionsRailState = rememberIdleLazyListState(
                        initialFirstVisibleItemIndex =
                            if (railReturn?.railKey == COLLECTIONS_RAIL_FOCUS_KEY) {
                                railReturn.position
                            } else {
                                0
                            }
                    )
                    SearchRail(
                        title = stringResource(R.string.search_collections_2),
                        state = collectionsRailState,
                        glide = railGlide,
                        onGlideLanded = { index ->
                            val landed = collectionResults.getOrNull(index)
                            handFocusBack(
                                landed?.let { collection ->
                                    titleTileFocusRequesters[
                                        searchTileFocusKey(
                                            COLLECTIONS_RAIL_FOCUS_KEY,
                                            "collection:${collection.id}"
                                        )
                                    ]
                                }
                            )
                        },
                        // Warm-ahead F2. The tile draws w500, so the warm asks for
                        // the same bucket - a different width would decode into a
                        // cache entry the card never reads.
                        warm = RailWarm(collectionResults.size) { index ->
                            collectionResults.getOrNull(index)?.posterPath
                                ?.let { "https://image.tmdb.org/t/p/w500$it" }
                        }
                    ) {
                        itemsIndexed(
                            items = collectionResults,
                            key = { _, collection: TmdbSearchCollectionResult ->
                                "collection:${collection.id}"
                            },
                            contentType = { _, _ -> "collection" }
                        ) { index, collection ->
                            val tileKey = searchTileFocusKey(
                                COLLECTIONS_RAIL_FOCUS_KEY,
                                "collection:${collection.id}"
                            )
                            val requester = remember(tileKey) {
                                titleTileFocusRequesters.getOrPut(tileKey) {
                                    FocusRequester()
                                }
                            }
                            // Stable per-tile handlers and modifier (perf spec
                            // 2026-11-22, item 4 remainder).
                            val currentOnCollectionClick = rememberUpdatedState(onCollectionClick)
                            val tileClick: () -> Unit = remember(collection, tileKey, index) {
                                {
                                    SearchReturnFocus.record(
                                        SearchReturnTarget(
                                            tileKey = tileKey,
                                            railKey = COLLECTIONS_RAIL_FOCUS_KEY,
                                            position = index
                                        )
                                    )
                                    viewModel.onCollectionOpened(collection)
                                    currentOnCollectionClick.value?.invoke(collection)
                                }
                            }
                            val tileModifier = remember(requester) {
                                Modifier.focusRequester(requester)
                            }
                            CollectionPosterTile(
                                collection = collection,
                                onClick = tileClick,
                                modifier = tileModifier
                            )
                        }
                    }
                    InfiniteScrollEffect(
                        listState = collectionsRailState,
                        itemCount = collectionResults.size,
                        hasMore = collectionHasMore,
                        isLoadingMore = collectionLoadingMore,
                        pagingKey = collectionResults.lastOrNull()?.id ?: 0,
                        onLoadMore = viewModel::loadMoreCollections
                    )
                }
            }
            if (collectionLoadFailed) {
                item(key = "collections_retry") {
                    SearchChip(
                        label = stringResource(R.string.action_retry),
                        onClick = viewModel::loadMoreCollections
                    )
                }
            }

            if (keywordResults.isNotEmpty()) {
                item(key = "keywords_rail") {
                    // And again for the Tag page a keyword opens.
                    val railReturn = SearchReturnFocus.peek()
                    val keywordsRailState = rememberIdleLazyListState(
                        initialFirstVisibleItemIndex =
                            if (railReturn?.railKey == KEYWORDS_RAIL_FOCUS_KEY) {
                                railReturn.position
                            } else {
                                0
                            }
                    )
                    SearchRail(
                        title = stringResource(R.string.addons_keywords),
                        state = keywordsRailState,
                        glide = railGlide,
                        onGlideLanded = { index ->
                            val landed = keywordResults.getOrNull(index)
                            handFocusBack(
                                landed?.let { keyword ->
                                    titleTileFocusRequesters[
                                        searchTileFocusKey(
                                            KEYWORDS_RAIL_FOCUS_KEY,
                                            "keyword:${keyword.id}"
                                        )
                                    ]
                                }
                            )
                        }
                    ) {
                        itemsIndexed(
                            items = keywordResults,
                            key = { _, keyword: TmdbSearchKeywordResult ->
                                "keyword:${keyword.id}"
                            },
                            contentType = { _, _ -> "keyword" }
                        ) { index, keyword ->
                            val tileKey = searchTileFocusKey(
                                KEYWORDS_RAIL_FOCUS_KEY,
                                "keyword:${keyword.id}"
                            )
                            val requester = remember(tileKey) {
                                titleTileFocusRequesters.getOrPut(tileKey) {
                                    FocusRequester()
                                }
                            }
                            // A keyword is a tag, so it draws as the app's chip -
                            // the same pill the Keywords browse row and the
                            // detail page's tag rails use - rather than as a card
                            // around art it does not have.
                            SearchChip(
                                label = stringResource(
                                    R.string.detail_hash_name,
                                    keyword.name
                                ),
                                onClick = {
                                    SearchReturnFocus.record(
                                        SearchReturnTarget(
                                            tileKey = tileKey,
                                            railKey = KEYWORDS_RAIL_FOCUS_KEY,
                                            position = index
                                        )
                                    )
                                    viewModel.onKeywordOpened(keyword)
                                },
                                chipFocusRequester = requester
                            )
                        }
                    }
                    InfiniteScrollEffect(
                        listState = keywordsRailState,
                        itemCount = keywordResults.size,
                        hasMore = keywordHasMore,
                        isLoadingMore = keywordLoadingMore,
                        pagingKey = keywordResults.lastOrNull()?.id ?: 0,
                        onLoadMore = viewModel::loadMoreKeywords
                    )
                }
            }
            if (keywordLoadFailed) {
                item(key = "keywords_retry") {
                    SearchChip(
                        label = stringResource(R.string.action_retry),
                        onClick = viewModel::loadMoreKeywords
                    )
                }
            }

            if (actorResults.isNotEmpty()) {
                item(key = "actors_rail") {
                    // Back from the person page puts this rail back on the
                    // card that was opened, exactly as the titles/add-on rails
                    // do (see SearchReturnFocus). This rail used to record
                    // nothing, so Back landed the D-pad on the search field.
                    val railReturn = SearchReturnFocus.peek()
                    val actorsRailState = rememberIdleLazyListState(
                        initialFirstVisibleItemIndex =
                            if (railReturn?.railKey == ACTORS_RAIL_FOCUS_KEY) {
                                railReturn.position
                            } else {
                                0
                            }
                    )
                    SearchRail(
                        title = stringResource(R.string.search_people),
                        state = actorsRailState,
                        glide = railGlide,
                        onGlideLanded = { index ->
                            val landed = actorResults.getOrNull(index)
                            handFocusBack(
                                landed?.let { person ->
                                    titleTileFocusRequesters[
                                        searchTileFocusKey(
                                            ACTORS_RAIL_FOCUS_KEY,
                                            "actor:${person.id}"
                                        )
                                    ]
                                }
                            )
                        }
                    ) {
                        itemsIndexed(
                            items = actorResults,
                            key = { _, person: TmdbSearchPersonResult -> "actor:${person.id}" },
                            contentType = { _, _ -> "actor" }
                        ) { index, person ->
                            val tileKey = searchTileFocusKey(
                                ACTORS_RAIL_FOCUS_KEY,
                                "actor:${person.id}"
                            )
                            val requester = remember(tileKey) {
                                titleTileFocusRequesters.getOrPut(tileKey) {
                                    FocusRequester()
                                }
                            }
                            // Stable per-card handlers and modifier (perf spec
                            // 2026-11-22, item 4 remainder), the same shape as
                            // the poster rails above.
                            val currentOnPersonClick = rememberUpdatedState(onPersonClick)
                            // Typed as the click it is: the last statement is a
                            // safe call (`Unit?`), which would otherwise make the
                            // whole lambda return `Unit?`.
                            val tileClick: () -> Unit = remember(person, tileKey, index) {
                                {
                                    SearchReturnFocus.record(
                                        SearchReturnTarget(
                                            tileKey = tileKey,
                                            railKey = ACTORS_RAIL_FOCUS_KEY,
                                            position = index
                                        )
                                    )
                                    viewModel.onActorOpened(person)
                                    currentOnPersonClick.value?.invoke(person)
                                }
                            }
                            val tileModifier = remember(requester) {
                                Modifier.focusRequester(requester)
                            }
                            PersonResultCard(
                                person = person,
                                onClick = tileClick,
                                modifier = tileModifier
                            )
                        }
                    }
                    InfiniteScrollEffect(
                        listState = actorsRailState,
                        itemCount = actorResults.size,
                        hasMore = actorHasMore,
                        isLoadingMore = actorLoadingMore,
                        pagingKey = actorResults.lastOrNull()?.id ?: 0,
                        onLoadMore = viewModel::loadMoreActors
                    )
                }
            }
            if (actorLoadFailed) {
                item(key = "actors_retry") {
                    SearchChip(
                        label = stringResource(R.string.action_retry),
                        onClick = viewModel::loadMoreActors
                    )
                }
            }

            if (studioResults.isNotEmpty()) {
                item(key = "studios_rail") {
                    // Same return target as the People rail above.
                    val railReturn = SearchReturnFocus.peek()
                    val studiosRailState = rememberIdleLazyListState(
                        initialFirstVisibleItemIndex =
                            if (railReturn?.railKey == STUDIOS_RAIL_FOCUS_KEY) {
                                railReturn.position
                            } else {
                                0
                            }
                    )
                    SearchRail(
                        title = stringResource(R.string.addons_studios),
                        state = studiosRailState,
                        glide = railGlide,
                        onGlideLanded = { index ->
                            val landed = studioResults.getOrNull(index)
                            handFocusBack(
                                landed?.let { studio ->
                                    titleTileFocusRequesters[
                                        searchTileFocusKey(
                                            STUDIOS_RAIL_FOCUS_KEY,
                                            studio.key
                                        )
                                    ]
                                }
                            )
                        }
                    ) {
                        itemsIndexed(
                            items = studioResults,
                            // The kind is part of the key: a company id and a
                            // network id are different id spaces and collide
                            // (see [StudioSearchHit.key]).
                            key = { _, studio: StudioSearchHit -> studio.key },
                            contentType = { _, _ -> "studio" }
                        ) { index, studio ->
                            val tileKey = searchTileFocusKey(
                                STUDIOS_RAIL_FOCUS_KEY,
                                studio.key
                            )
                            val requester = remember(tileKey) {
                                titleTileFocusRequesters.getOrPut(tileKey) {
                                    FocusRequester()
                                }
                            }
                            // Stable per-card handlers and modifier, as above.
                            val currentOnStudioClick = rememberUpdatedState(onStudioClick)
                            val tileClick: () -> Unit = remember(studio, tileKey, index) {
                                {
                                    SearchReturnFocus.record(
                                        SearchReturnTarget(
                                            tileKey = tileKey,
                                            railKey = STUDIOS_RAIL_FOCUS_KEY,
                                            position = index
                                        )
                                    )
                                    viewModel.onStudioOpened(studio)
                                    currentOnStudioClick.value?.invoke(studio)
                                }
                            }
                            val tileModifier = remember(requester) {
                                Modifier.focusRequester(requester)
                            }
                            StudioResultCard(
                                studio = studio,
                                onClick = tileClick,
                                modifier = tileModifier
                            )
                        }
                    }
                    InfiniteScrollEffect(
                        listState = studiosRailState,
                        itemCount = studioResults.size,
                        hasMore = studioHasMore,
                        isLoadingMore = studioLoadingMore,
                        pagingKey = studioResults.lastOrNull()?.key ?: "",
                        onLoadMore = viewModel::loadMoreStudios
                    )
                }
            }
            if (studioLoadFailed) {
                item(key = "studios_retry") {
                    SearchChip(
                        label = stringResource(R.string.action_retry),
                        onClick = viewModel::loadMoreStudios
                    )
                }
            }
        }

        // A recent-search chip: a tap runs the query again, so the long press
        // holds the one thing a tap cannot say - forget this one.
        recentMenu?.let { recent ->
            PosterContextMenu(
                title = recent,
                subtitle = stringResource(R.string.search_recent_search),
                actions = listOf(
                    PosterContextAction(
                        label = stringResource(R.string.search_remove_from_recents),
                        description = stringResource(R.string.search_forget_this_search_the_other_recents_stay),
                        isDestructive = true
                    ) { removeRecentSearch(recent) }
                ),
                onDismiss = { recentMenu = null }
            )
        }

        // Long-press context menu for title tiles.
        menuResult?.let { result ->
            // Same lookup the tile badge uses, so the toggle always matches
            // what the poster currently shows: "Mark as Unwatched" when the
            // badge is visible, "Mark as Watched" otherwise.
            val isWatched = watchedTile(
                result = result,
                resolvedIds = resolvedIdsState.value,
                watchedKeys = watchedKeysState.value,
                viewModel = viewModel
            )

            // Search mixes TMDB rows ("tmdb:123") with add-on rows
            // ("tt12345"). Split the id so an IMDB-keyed result still gets a
            // real library badge, and so the picker below can actually add it.
            val resultIds = LibraryIds.split(result.id)

            PosterContextMenu(
                title = result.name,
                // The same id pair the tile's badge uses, so a search result
                // adds to My List and to the trackers exactly like a rail card.
                libraryTarget = LibraryAddTarget(
                    mediaType = result.type,
                    imdbId = resultIds.imdbId,
                    tmdbId = resultIds.tmdbId,
                    title = result.name,
                    year = result.year,
                    posterUrl = result.poster
                ),
                hideTarget = hideTarget(
                    result.name,
                    result.type,
                    result.poster,
                    listOf(
                        result.id,
                        resultIds.imdbId,
                        resultIds.tmdbId?.toString()
                    ),
                    year = result.year
                ),
                // Hide takes this tile off the rail, and the entry it pointed
                // at has nowhere to hand focus. So the tile that takes its
                // place is named and focused FIRST, while this one is still
                // composed and the menu is still in the tree - the same
                // hand-off the browse chips' Hide does (see
                // successorIndexAfter). Left alone, the D-pad was handed a
                // dying node and the rail shrank out from under it.
                onBeforeHide = {
                    // Resolve the successor INSIDE THE RAIL THE MENU CAME FROM:
                    // an add-on tile is not in the TMDB `results` list, so
                    // searching that list found nothing for it and left the
                    // D-pad with no landing.
                    val railResults = menuRailResults
                    val railKey = menuRailKey
                    val index = railResults.indexOfFirst {
                        it.type == result.type && it.id == result.id
                    }
                    // No neighbour (the rail held only this title) names
                    // nothing: the rail goes with it and the framework moves
                    // focus to the nearest surface still on screen.
                    successorIndexAfter(railResults.size, index)?.let { successor ->
                        val next = railResults[successor]
                        titleTileFocusRequesters[
                            searchTileFocusKey(railKey, "${next.type}:${next.id}")
                        ]?.requestFocus()
                    }
                    // And the tile being hidden must not take the focus BACK:
                    // it is still attached for this frame, so the dismiss that
                    // follows would land its request on the dying node and
                    // lose the focus with it - the report this fixes. Clearing
                    // the target makes that dismiss a no-op.
                    lastPosterFocusRequester = null
                },
                actions = listOf(
                    PosterContextAction(
                        menuId = PosterMenuActionId.GO_TO_DETAILS,
                        label = stringResource(R.string.action_go_to_details),
                        description = stringResource(R.string.action_open_detail_page)
                    ) {
                        val selected = result
                        menuResult = null
                        viewModel.onResultOpened(selected)
                        onItemClick(selected.meta)
                    },
                    // The trailer row every other Browse/Search tile menu has.
                    // Search rails were scoped out of the long-press trailer
                    // spec, which left one inconsistency: the same title from
                    // a browse page could play its trailer and from a search
                    // result could not. The ids are already split above, and
                    // the shared action owns the rest of the contract (always
                    // shown; a null tmdbId or no videos takes the one toast).
                    trailerMenuAction(
                        context = context,
                        tmdbId = resultIds.tmdbId,
                        type = result.type,
                        imdbId = resultIds.imdbId,
                        titleName = result.meta.name,
                        // The menu's own state clear, like every other row here:
                        // this surface's dismiss is not a focus hand-off (see
                        // the menu's dismissTitleMenu), so nothing more is owed.
                        onDismissFirst = { menuResult = null }
                    ),
                    PosterContextAction(
                        label = watchedMenuLabel(
                            isWatched = isWatched,
                            mediaType = result.type
                        ),
                        description = watchedMenuDescription(
                            isWatched = isWatched,
                            mediaType = result.type
                        )
                    ) {
                        val selected = result
                        menuResult = null
                        if (isWatched) {
                            viewModel.markUnwatched(selected)
                        } else {
                            viewModel.markAsWatched(selected)
                        }
                        handFocusBack(lastPosterFocusRequester)
                    }
                ),
                onDismiss = {
                    dismissTitleMenu()
                }
            )
        }

        // Long-press on a browse chip. A normal press already opens the
        // chip's discover screen, so the menu holds the two things a press
        // cannot say: mirror the chip onto Home, or take it out of the
        // browse list.
        hiddenChipMenu?.let { (categoryKey, entry) ->
            val onHome = com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.contains(
                browseHomeShortcuts,
                categoryKey,
                entry.id,
                entry.canonicalName.ifBlank { entry.name }
            )
            // The rail the chip will land in, named in the menu so the
            // action says WHERE: chips are grouped by kind (genres and tags
            // together, services and networks together, ...).
            val railTitle =
                com.kennyb1201.kbstream.data.kb.browseShortcutRail(categoryKey)
                    ?.title
                    ?: stringResource(R.string.search_browse_title)
            PosterContextMenu(
                title = entry.name,
                subtitle = stringResource(R.string.library_browse_chip),
                actions = listOf(
                    PosterContextAction(
                        label = if (onHome) {
                            stringResource(R.string.library_remove_from_home)
                        } else {
                            stringResource(R.string.search_add_to_home)
                        },
                        description = if (onHome) {
                            stringResource(
                                R.string.search_take_chip_off_rail_home,
                                railTitle
                            )
                        } else {
                            stringResource(
                                R.string.search_keep_chip_on_home_rail,
                                railTitle
                            )
                        },
                        isDestructive = onHome
                    ) {
                        toggleBrowseChipHome(categoryKey, entry)
                    },
                    PosterContextAction(
                        label = stringResource(R.string.search_hide),
                        description = stringResource(R.string.search_remove_this_chip_from_the_browse_list),
                        isDestructive = true
                    ) {
                        hideBrowseChipFromRail(categoryKey, entry)
                    }
                ),
                onDismiss = {
                    // Back out of the menu: the chip is still where it was, so
                    // focus belongs on it exactly as after an action - handed
                    // over the same way, for the same reason.
                    handFocusBack(lastChipFocusRequester)
                    browseChipMenuReturn = categoryKey to entry.name
                    hiddenChipMenu = null
                }
            )
        }

        // Long-press on a category chip: the way back from Hide. Chips are
        // hidden per category, so this restores this strip's chips only.
        categoryChipMenu?.let { category ->
            val hiddenCount = BrowseChipVisibility.countHidden(
                category.key,
                hiddenBrowseChips
            )
            PosterContextMenu(
                title = category.label,
                subtitle = pluralStringResource(
                    R.plurals.search_hidden_chips_count,
                    hiddenCount,
                    hiddenCount
                ),
                actions = listOf(
                    PosterContextAction(
                        label = stringResource(
                            R.string.search_unhide_all_count,
                            hiddenCount
                        ),
                        description = stringResource(R.string.search_bring_every_hidden_chip_in_this_category)
                    ) {
                        unhideCategoryChips(category.key)
                    }
                ),
                onDismiss = {
                    categoryTabMenuReturn = category.key
                    categoryChipMenu = null
                }
            )
        }

        // The screensaver is drawn LAST, over the rails and every menu: it is
        // the whole screen for as long as it is up, and a composable of this
        // screen rather than a route, so the back stack and the list's scroll
        // are untouched by the show.
        BackHandler(enabled = screensaver.visible) {
            screensaver.dismiss()
        }
        if (screensaver.visible && screensaver.slides.isNotEmpty()) {
            HomeScreensaver(
                slides = screensaver.slides,
                // Home's own resolved genres: the pool is Home's, so its idle
                // wait is what filled them, and a slide it has not resolved asks
                // for its line as it is drawn.
                genreOf = { meta ->
                    screensaverHomeViewModel.resolvedHeroGenre(meta.id, meta.type)
                },
                onMissingGenre = { meta ->
                    screensaverHomeViewModel.requestScreensaverGenre(meta)
                },
                onExit = { screensaver.dismiss() }
            )
        }

    }
}

/** The TMDB "Titles" rail's key in the tile-focus registry (see searchTileFocusKey). */
private const val TITLES_RAIL_FOCUS_KEY = "tmdb\u0001titles"

// The Titles rail draws its warm-ahead helper as row item 0, so poster i sits
// at LazyRow index i + 1. Every reader of the row index (glide, return, the
// paging sentinel) goes through this one mapping.
internal const val TITLES_WARM_ROW_OFFSET = 1

/**
 * Round 2 C3: the add-on rail title's two synced labels read the preference
 * revision in their own composable scope, instead of at Search's root.
 */
@Composable
private fun AddonRailTitle(
    addonName: String,
    railLabel: String,
    type: String?,
    hiddenByCap: Int
): String {
    val context = LocalContext.current
    val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    val showRailType = remember(syncedRevision) {
        AppPreferences.getSearchRailShowCatalogType(context)
    }
    val showRailAddon = remember(syncedRevision) {
        AppPreferences.getSearchRailShowAddonName(context)
    }
    return searchRailTitle(
        addonName = addonName,
        railLabel = railLabel,
        type = type,
        showType = showRailType,
        showAddon = showRailAddon,
        hiddenByCap = hiddenByCap
    )
}

internal fun titlesResultIndex(rowIndex: Int): Int = rowIndex - TITLES_WARM_ROW_OFFSET

/** The non-title rails' keys in the same registry, so they can return focus too. */
private const val ACTORS_RAIL_FOCUS_KEY = "tmdb\u0001actors"
private const val STUDIOS_RAIL_FOCUS_KEY = "tmdb\u0001studios"
private const val COLLECTIONS_RAIL_FOCUS_KEY = "tmdb\u0001collections"
private const val KEYWORDS_RAIL_FOCUS_KEY = "tmdb\u0001keywords"

/**
 * One search card's key in [titleTileFocusRequesters].
 *
 * The RAIL is part of the key, not just the tile: search mixes the TMDB
 * "Titles" rail with one rail per installed add-on, and the same title can
 * legitimately appear in several of them. Keying by the tile alone let two
 * rails share one FocusRequester (so a Hidden one took the other's focus with
 * it), and made an add-on tile unreachable from the menu's Hide - which runs in
 * this screen's scope and has no local `remember` to name.
 *
 * [itemKey] is the card's identity WITHIN its rail: `type:id` for a title, and
 * a prefixed id (`actor:` / `studio:` / `collection:`) for the non-title rails,
 * which record return targets too now (see C1 in the search deep dive).
 */
private fun searchTileFocusKey(railKey: String, itemKey: String): String =
    "$railKey\u0001$itemKey"
