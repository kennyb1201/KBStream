package com.kennyb1201.kbstream.ui.mobile

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.ui.components.rememberLogoRequest
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.LibraryIds
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchCollectionResult
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchKeywordResult
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchPersonResult
import com.kennyb1201.kbstream.ui.components.InfiniteScrollEffect
import com.kennyb1201.kbstream.ui.components.KBSkeletonRail
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.KBChoiceChip
import com.kennyb1201.kbstream.ui.components.kbCustomActions
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.VoiceSearchChip
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyListState
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.landscapeTileHeight
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.ui.components.touch.rememberTouchLandscape
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscape
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.trailerMenuAction
import com.kennyb1201.kbstream.ui.components.voiceSearchAvailable
import com.kennyb1201.kbstream.ui.detail.TvdbAttributionLine
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.components.touch.PhonePullRefresh
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.MobileStatus
import com.kennyb1201.kbstream.ui.components.touch.TouchGlobalPosterCard
import com.kennyb1201.kbstream.ui.components.touch.TouchPosterCaptions
import com.kennyb1201.kbstream.ui.components.touch.rememberTouchPosterSize
import com.kennyb1201.kbstream.ui.components.touch.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions
import com.kennyb1201.kbstream.ui.components.heroSourceOnPress
import com.kennyb1201.kbstream.ui.components.touch.TouchChoiceChip
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.search.BROWSE_FILTER_MIN_ENTRIES
import com.kennyb1201.kbstream.ui.search.BrowseCategory
import com.kennyb1201.kbstream.ui.search.BrowseChipVisibility
import com.kennyb1201.kbstream.ui.search.BrowseEntry
import com.kennyb1201.kbstream.ui.search.PickerScreen
import com.kennyb1201.kbstream.ui.search.SearchSeed
import com.kennyb1201.kbstream.ui.search.SearchTitleResult
import com.kennyb1201.kbstream.ui.search.SearchViewModel
import com.kennyb1201.kbstream.ui.search.StudioSearchHit
import com.kennyb1201.kbstream.ui.search.TitleSort
import com.kennyb1201.kbstream.ui.search.TitleTypeFilter
import com.kennyb1201.kbstream.ui.search.addonRailIdentity
import com.kennyb1201.kbstream.ui.search.browseCategoryBlurb
import com.kennyb1201.kbstream.ui.search.browseCategoryNounPlural
import com.kennyb1201.kbstream.ui.search.browseCountLabel
import com.kennyb1201.kbstream.ui.search.filterBrowseEntries
import com.kennyb1201.kbstream.ui.search.partialWatchedTile
import com.kennyb1201.kbstream.ui.search.SearchAddonNotice
import com.kennyb1201.kbstream.ui.search.searchRailTitle
import com.kennyb1201.kbstream.ui.search.watchedTile
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme

/**
 * Search, for a finger.
 *
 * The TV screen is a D-pad page: a hero field that holds focus, rails the
 * remote walks one card at a time, and a browse browser whose grid is one more
 * focus surface. The phone keeps all of its DATA - the same activity-scoped
 * [SearchViewModel], the same hidden-title filter, the same watched badges, the
 * same add-on rails and the same browse categories - and rebuilds the
 * presentation as a vertical scroll: a real keyboard field at the top, chips
 * for suggestions and recents, a touch browse browser (category tabs, a filter
 * field, a tappable chip grid), then the result rails.
 *
 * What is ported, not just listed:
 *
 *  - **the query path** is the field's own (`onQueryChanged` per keystroke,
 *    `commitSearch` on Done), plus the one-shot [SearchSeed] a voice search or
 *    deep link leaves behind;
 *  - **browse** is the full browser: six categories, the active category's
 *    blurb and count, the filter field where a category is big enough
 *    ([BROWSE_FILTER_MIN_ENTRIES]), "Surprise me", and a chip grid. A chip tap
 *    opens its discover screen; a long press offers Add to / Remove from Home
 *    and Hide; a category tab's long press brings back the chips hidden under
 *    it;
 *  - **the results** are the TV's rails - Titles, one per add-on source
 *    (honouring the two synced rail-label toggles), Collections, Keywords,
 *    People, Studios - drawn as touch cards with the same
 *    watched/partial badges, except keywords, which are tag chips;
 *  - **the title long press** is the TV menu: Go to Details, watched toggle,
 *    Add to Library and Hide - with the same id pair the tile's badge uses.
 *
 * The TV's focus plumbing (requester registries, `successorIndexAfter`, the
 * return-focus loops) has no phone twin: a tap is a tap, and hiding a tile just
 * removes it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreenMobile(
    onItemClick: (MetaPreview) -> Unit,
    onPersonClick: ((TmdbSearchPersonResult) -> Unit)? = null,
    onStudioClick: ((StudioSearchHit) -> Unit)? = null,
    onCollectionClick: ((TmdbSearchCollectionResult) -> Unit)? = null,
    // (id, name, isKeyword): the tag page runs both media types (B4).
    onOpenTagScreen: ((Int, String, Boolean) -> Unit)? = null,
    onOpenStudioScreen: ((Int, String, Boolean, Int?, Int?, Boolean, Int?) -> Unit)? = null,
    onOpenCollectionScreen: ((Int, String) -> Unit)? = null,
    onOpenDecadeScreen: ((Int, String) -> Unit)? = null,
    // Hoisted by MainActivity so Back from a result returns to the same place.
    // The same LazyListState the TV column uses - the two are never on screen
    // together, so one scroll record is enough.
    listState: LazyListState = rememberIdleLazyListState(),
    viewModel: SearchViewModel = hiltViewModel()
) {
    MobileTheme {
        val context = LocalContext.current
        val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
        val fieldFocus = remember { FocusRequester() }
        // The phone's own voice chip (S3). The shared chip already knows where a
        // recognizer exists, so a device whose IME mic is all it has (or a bare
        // AOSP build) draws no dead button - the same rule the TV hero uses.
        val focusManager = LocalFocusManager.current
        val voiceSearchHere = remember(context) { voiceSearchAvailable(context) }

        // Search's "Pick something" (spec 2026-12-08): the same overlay the
        // television page opens, over the same query and chips. Back closes it
        // onto Search exactly as it was left.
        var pickerOpen by rememberSaveable { mutableStateOf(false) }
        var initialFocusDone by rememberSaveable { mutableStateOf(false) }
        if (pickerOpen) {
            PickerScreen(
                onClose = { pickerOpen = false },
                onOpenTitle = { candidate ->
                    pickerOpen = false
                    onItemClick(
                        MetaPreview(
                            id = candidate.id,
                            type = candidate.type,
                            name = candidate.name
                        )
                    )
                }
            )
            return@MobileTheme
        }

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
        // Add-ons that never answered (spec audit 2026-11-18, Browse L1).
        val addonNotice by viewModel.addonNotice.collectAsStateWithLifecycle()
        val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()
        val partialWatchedKeys by viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        val addonsLoading by viewModel.addonsLoading.collectAsStateWithLifecycle()
        val searching = isLoading || addonsLoading
        val searchError by viewModel.searchError.collectAsStateWithLifecycle()
        // Titles paging: the rail's real total, whether another page exists,
        // that page's in-flight state, and its failure. Only the Titles rail
        // pages - the add-on, actor, studio and collection rails keep their
        // own caps for now.
        val titlesTotal by viewModel.titlesTotal.collectAsStateWithLifecycle()
        val titlesHaveMore by viewModel.titlesHaveMore.collectAsStateWithLifecycle()
        val titlesLoadingMore by viewModel.titlesLoadingMore.collectAsStateWithLifecycle()
        val titlesPageError by viewModel.titlesPageError.collectAsStateWithLifecycle()
        // The rail's view controls: type filter and order. Views of the results
        // already loaded, so a tap never re-queries.
        val titlesAvailable by viewModel.titlesAvailable.collectAsStateWithLifecycle()
        val titleTypeFilter by viewModel.titleTypeFilter.collectAsStateWithLifecycle()
        val titleSort by viewModel.titleSort.collectAsStateWithLifecycle()
        val hideWatched by viewModel.hideWatched.collectAsStateWithLifecycle()
        val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
        val resolvedIds by viewModel.resolvedIds.collectAsStateWithLifecycle()
        val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
        val browseCategories by viewModel.browseCategories.collectAsStateWithLifecycle()
        val browseSubmenuLoading by
            viewModel.browseSubmenuLoading.collectAsStateWithLifecycle()
        val hiddenBrowseChips by viewModel.hiddenBrowseChips.collectAsStateWithLifecycle()
        val recentBrowseChips by viewModel.recentBrowseChips.collectAsStateWithLifecycle()
        val browseHomeShortcuts by
            viewModel.browseHomeShortcuts.collectAsStateWithLifecycle()
        val selectedCategoryKey by
            viewModel.selectedBrowseCategoryKey.collectAsStateWithLifecycle()

        // Both rail-label toggles are SYNCED prefs, re-read on the sync revision
        // exactly as on TV: a rename made on another device relabels the rails
        // already on screen.
        val syncRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
        val showRailType = remember(syncRevision) {
            AppPreferences.getSearchRailShowCatalogType(context)
        }
        val showRailAddon = remember(syncRevision) {
            AppPreferences.getSearchRailShowAddonName(context)
        }

        // Hidden titles drop out as Search reads its own results - the TV's
        // rule, and the reason a Hide from this screen's menu takes a result
        // off both the TMDB and the add-on rails without a second query.
        val hiddenTitleKeys = rememberHiddenTitleKeys()
        fun resultIsHidden(result: SearchTitleResult): Boolean {
            val tmdbId = result.id.removePrefix("tmdb:").toIntOrNull()
            val imdb = tmdbId?.let { resolvedIds[viewModel.lookupKey(it, result.type)] }
            return HiddenTitles.hides(
                hiddenTitleKeys,
                result.type,
                result.name,
                result.year,
                result.id,
                imdb
            )
        }
        val results = remember(resultsRaw, resolvedIds, hiddenTitleKeys) {
            resultsRaw.filterNot(::resultIsHidden)
        }
        val addonResultGroups = remember(
            addonResultGroupsRaw,
            resolvedIds,
            hiddenTitleKeys
        ) {
            addonResultGroupsRaw.mapNotNull { group ->
                val visible = group.results.filterNot(::resultIsHidden)
                group.takeIf { visible.isNotEmpty() }?.copy(results = visible)
            }
        }

        // Counted from the RAW lists, before the hidden filter: a viewer who hid
        // every hit still MATCHED something, so the empty state must not stand
        // in for results they chose to hide.
        // From the RAW title count ([titlesAvailable], before the type filter):
        // filtering to a type that came up empty is not the same as finding
        // nothing, so the generic empty state must not stand in for it.
        // This count's only job is that decision: what the screen QUOTES is
        // [shownCount] below.
        val totalCount = titlesAvailable + actorResults.size + studioResults.size +
            collectionResults.size + keywordResults.size +
            addonResultGroupsRaw.sumOf { it.results.size }

        // ...but the hero's OWN count line quotes what is on the screen (spec
        // audit 2026-11-18, Browse L5; TV SearchScreen.kt). The add-on term
        // above is raw while the rails draw the hidden-filtered groups, and the
        // title term is `titlesAvailable` (before the type filter) while the
        // rail draws `results` - so "213 matches" could sit above 180 cards.
        // The raw total keeps its one job, deciding whether anything MATCHED
        // (the empty card); the quoted count is the filtered one on every term,
        // term for term the same sum the TV quotes.
        val shownCount = results.size + actorResults.size + studioResults.size +
            collectionResults.size + keywordResults.size +
            addonResultGroups.sumOf { it.results.size }
        val hiddenMatchCount = if (hiddenTitleKeys.isEmpty()) 0 else {
            resultsRaw.count(::resultIsHidden) +
                addonResultGroupsRaw.sumOf { group -> group.results.count(::resultIsHidden) }
        }
        LaunchedEffect(results.size, titlesHaveMore, titlesLoadingMore, titlesPageError, isLoading, addonsLoading, query) {
            if (query.isNotBlank() && !searching && results.isEmpty() && titlesHaveMore &&
                !titlesLoadingMore && titlesPageError == null
            ) {
                viewModel.loadMoreTitles()
            }
        }

        var menuResult by remember { mutableStateOf<SearchTitleResult?>(null) }
        var chipMenu by remember { mutableStateOf<Pair<String, BrowseEntry>?>(null) }
        var categoryMenu by remember { mutableStateOf<BrowseCategory?>(null) }
        // The recent-search chip whose long-press sheet is open.
        var recentMenu by remember { mutableStateOf<String?>(null) }

        fun removeRecentSearch(recent: String) {
            viewModel.removeRecentSearch(recent)
            recentMenu = null
        }

        fun toggleBrowseChipHome(categoryKey: String, entry: BrowseEntry) {
            val onHome = com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.contains(
                browseHomeShortcuts,
                categoryKey,
                entry.id,
                entry.name
            )
            if (onHome) {
                viewModel.removeBrowseChipFromHome(categoryKey, entry)
            } else {
                viewModel.addBrowseChipToHome(categoryKey, entry)
            }
            chipMenu = null
        }

        fun hideBrowseChip(categoryKey: String, entry: BrowseEntry) {
            viewModel.hideBrowseChip(categoryKey, entry)
            chipMenu = null
        }

        fun unhideCategory(categoryKey: String) {
            viewModel.unhideAllBrowseChips(categoryKey)
            categoryMenu = null
        }

        LaunchedEffect(Unit) {
            // Which chips are mirrored to Home can have changed while this
            // screen was away; the chip menu reads it to choose Add vs Remove.
            viewModel.refreshBrowseHomeShortcuts()
            viewModel.onOpenTagScreen = onOpenTagScreen
            viewModel.onOpenStudioScreen = onOpenStudioScreen
            viewModel.onOpenCollectionScreen = onOpenCollectionScreen
            viewModel.onOpenDecadeScreen = onOpenDecadeScreen

            // A query handed over by a voice search or a deep link: submitted
            // as if typed, so the results are loading when the screen appears.
            SearchSeed.consume()?.let { spoken ->
                if (spoken.isNotBlank()) viewModel.onQueryChanged(spoken)
            }

            // A fresh visit opens the keyboard once; closing the picker or
            // coming back from a result does not reopen it uninvited.
            if (!initialFocusDone) {
                initialFocusDone = true
                if (viewModel.searchQuery.value.isBlank()) fieldFocus.requestFocus()
            }
        }

        // ---- browse browser state ----
        val activeCategory = browseCategories.firstOrNull { it.key == selectedCategoryKey }
        var browseFilter by remember(activeCategory?.key) { mutableStateOf("") }
        val visibleEntries = remember(activeCategory?.entries, browseFilter) {
            filterBrowseEntries(activeCategory?.entries.orEmpty(), browseFilter)
        }
        // Browse is a grid of chips, not a row: three across a portrait phone,
        // more once the phone is turned and the width is there for them. The
        // number follows the window (see [mobileGridColumns]' reasoning), and
        // the chips keep their own size rather than stretching.
        // Compact 3 / Medium 5 / Expanded 7 (spec 2026-11-22, adaptive
        // layouts, F5). The 600dp step that used to live here is now the Medium
        // boundary itself, so the phone and tablet-portrait numbers are the same
        // as before and only a new class gained a step.
        val widthClass = rememberMobileWindowWidthClass()
        val browseChipColumns = MobileAdaptiveRules.searchChipColumns(widthClass)
        val chipRows = remember(visibleEntries, browseChipColumns) {
            visibleEntries.chunked(browseChipColumns)
        }
        // F9 of the same spec: Search's wide-window caps. Above Expanded the
        // content column is the same 1200dp shelf Home uses - a chip grid and a
        // result list running the full 1280dp of a landscape tablet is a wall -
        // and the query field stops stretching with it at 640dp, so the field
        // does not become a line of text a foot long. Both are the rule's own
        // numbers and both are 0 below Expanded, so a phone's Search is
        // untouched.
        val contentMaxWidthDp = MobileAdaptiveRules.searchContentMaxWidthDp(widthClass)
        val fieldMaxWidthDp = MobileAdaptiveRules.searchFieldMaxWidthDp(widthClass)
        // A failed search keeps the browser out of the way: the browser's
        // chips are the "nothing matched, try browsing" answer, and they are
        // the wrong answer when the query never reached the service.
        val showBrowser = query.isBlank()

        // Phone filter/sort changes scroll the Titles rail back to its start.
        val titlesRailState = rememberIdleLazyListState()
        LaunchedEffect(titleTypeFilter, titleSort, hideWatched) {
            titlesRailState.scrollToItem(0)
        }

        var pullRefreshing by remember { mutableStateOf(false) }
        LaunchedEffect(isLoading) {
            if (!isLoading) pullRefreshing = false
        }
        PhonePullRefresh(
            isRefreshing = pullRefreshing,
            onRefresh = {
                if (!pullRefreshing && !isLoading && query.isNotBlank()) {
                    pullRefreshing = true
                    viewModel.search(query, forceRefresh = true)
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    // Top-centre rather than the default, the same arrangement
                    // as Home: on an expanded window the capped column is
                    // centred, and below Expanded the cap is 0 and this is the
                    // window either way.
                    .align(Alignment.TopCenter)
                    .fillMaxHeight()
                    .then(
                        if (contentMaxWidthDp > 0) {
                            Modifier.widthIn(max = contentMaxWidthDp.dp)
                        } else {
                            Modifier
                        }
                    )
                    .fillMaxWidth()
                    .mobileScrollbar(listState),
                contentPadding = PaddingValues(bottom = MobileNavClearanceDp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "searchbar") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp, end = 12.dp, top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MobileBackButton(onBack = { backDispatcher?.onBackPressed() })
                            KBTextField(
                                value = query,
                                onValueChange = viewModel::onQueryChanged,
                                placeholder = stringResource(R.string.search_hint),
                                semanticsLabel = stringResource(R.string.search_field_label),
                                focusRequester = fieldFocus,
                                modifier = Modifier
                                    .weight(1f)
                                    // Wide windows only: the field stops at the
                                    // rule's cap instead of growing with the
                                    // column. Below Expanded the cap is 0 and it
                                    // is as wide as the row gives it.
                                    .then(
                                        if (fieldMaxWidthDp > 0) {
                                            Modifier.widthIn(max = fieldMaxWidthDp.dp)
                                        } else {
                                            Modifier
                                        }
                                    ),
                                onDone = { viewModel.commitSearch() },
                                onClear = {
                                    viewModel.onQueryChanged("")
                                    fieldFocus.requestFocus()
                                },
                                leading = {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = null,
                                        tint = KBTextLo,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            )
                        }

                        // Voice search, the same chip the TV hero draws: a
                        // transcript is submitted exactly as if it had been
                        // typed, so the results are already loading when the
                        // keyboard goes away.
                        if (voiceSearchHere) {
                            VoiceSearchChip(
                                onTranscript = { spoken ->
                                    viewModel.onQueryChanged(spoken)
                                    viewModel.commitSearch()
                                    // Named landing: keep focus on the field.
                                    runCatching { fieldFocus.requestFocus() }
                                },
                                onUnavailable = { focusManager.clearFocus() },
                                modifier = Modifier.padding(start = 16.dp, top = 8.dp)
                            )
                        }
                    }
                }

                if (isLoading || shownCount > 0) {
                    item(key = "status") {
                        val statusText = when {
                            isLoading -> stringResource(R.string.search_searching)
                            query.isBlank() -> ""
                            shownCount == 1 -> stringResource(R.string.search_one_match)
                            shownCount > 1 -> stringResource(R.string.search_matches, shownCount)
                            else -> ""
                        }
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = statusText,
                                color = KBAccentText,
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (!isLoading && shownCount > 0) {
                                Text(
                                    text = buildString {
                                        val chips = buildList {
                                            if (results.isNotEmpty()) {
                                                add(
                                                    when (titleTypeFilter) {
                                                        TitleTypeFilter.MOVIES -> pluralStringResource(
                                                            R.plurals.search_movie_count,
                                                            results.size,
                                                            results.size
                                                        )
                                                        TitleTypeFilter.SERIES -> pluralStringResource(
                                                            R.plurals.search_series_count,
                                                            results.size,
                                                            results.size
                                                        )
                                                        TitleTypeFilter.ALL -> if (titlesTotal > results.size) {
                                                            stringResource(
                                                                R.string.search_showing_title_count,
                                                                results.size,
                                                                titlesTotal
                                                            )
                                                        } else {
                                                            pluralStringResource(
                                                                R.plurals.search_title_count,
                                                                results.size,
                                                                results.size
                                                            )
                                                        }
                                                    }
                                                )
                                            }
                                            val addonCount = addonResultGroups
                                                .sumOf { it.results.size }
                                            if (addonCount > 0) {
                                                add(
                                                    pluralStringResource(
                                                        R.plurals.search_addon_count,
                                                        addonCount,
                                                        addonCount
                                                    )
                                                )
                                            }
                                            if (actorResults.isNotEmpty()) {
                                                add(
                                                    pluralStringResource(
                                                        R.plurals.search_actor_count,
                                                        actorResults.size,
                                                        actorResults.size
                                                    )
                                                )
                                            }
                                            if (collectionResults.isNotEmpty()) {
                                                add(
                                                    pluralStringResource(
                                                        R.plurals.search_collection_count,
                                                        collectionResults.size,
                                                        collectionResults.size
                                                    )
                                                )
                                            }
                                            if (studioResults.isNotEmpty()) {
                                                add(
                                                    pluralStringResource(
                                                        R.plurals.search_studio_count,
                                                        studioResults.size,
                                                        studioResults.size
                                                    )
                                                )
                                            }
                                            if (keywordResults.isNotEmpty()) {
                                                add(
                                                    pluralStringResource(
                                                        R.plurals.search_keyword_count,
                                                        keywordResults.size,
                                                        keywordResults.size
                                                    )
                                                )
                                            }
                                        }
                                        append(chips.joinToString(" · "))
                                    },
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }

                if (suggestions.isNotEmpty()) {
                    item(key = "suggestions") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MobileSectionHeading(stringResource(R.string.search_suggestions))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(
                                    suggestions,
                                    key = { "suggestion:$it" },
                                    contentType = { "suggestion" }
                                ) { suggestion ->
                                    TouchChoiceChip(
                                        label = suggestion,
                                        selected = false,
                                        onClick = {
                                            viewModel.onSuggestionClicked(suggestion)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (query.isBlank() && recentSearches.isNotEmpty()) {
                    item(key = "recent_section") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MobileSectionHeading(stringResource(R.string.search_recent_searches))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(
                                    recentSearches,
                                    key = { "recent:$it" },
                                    contentType = { "recent" }
                                ) { recent ->
                                    TouchChoiceChip(
                                        label = recent,
                                        selected = false,
                                        onClick = {
                                            viewModel.onRecentSearchClicked(recent)
                                        },
                                        // Hold a chip to forget just that one.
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
                                    TouchChoiceChip(
                                        label = stringResource(R.string.search_clear_recent),
                                        selected = false,
                                        onClick = viewModel::clearRecentSearches
                                    )
                                }
                            }
                        }
                    }
                }

                if (showBrowser) {
                    item(key = "browse_header") {
                        MobileSectionHeading(
                            stringResource(R.string.search_browse_title),
                            trailing = stringResource(
                                R.string.search_browse_categories_count,
                                browseCategories.size
                            )
                        )
                    }

                    // Pick something, under the Browse header and above the
                    // category chips, in the chip those chips are drawn from
                    // (spec 2026-12-08). One entry: the row that used to sit
                    // under the search field is gone.
                    item(key = "pick_something") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) {
                            TouchChoiceChip(
                                label = stringResource(R.string.picker_title),
                                selected = false,
                                onClick = { pickerOpen = true }
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.search_runtime_mood_and_source_let_the_app),
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    item(key = "browse_tabs") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(
                                browseCategories,
                                key = { it.key },
                                contentType = { "category" }
                            ) { category ->
                                TouchChoiceChip(
                                    label = category.label,
                                    selected = category.key == activeCategory?.key,
                                    onClick = { viewModel.selectBrowseCategory(category.key) },
                                    onLongClick = {
                                        // Nothing to offer unless this category
                                        // actually has hidden chips to bring
                                        // back.
                                        val hiddenCount = BrowseChipVisibility.countHidden(
                                            category.key,
                                            hiddenBrowseChips
                                        )
                                        if (hiddenCount > 0) categoryMenu = category
                                    },
                                    semanticsActions = if (
                                        BrowseChipVisibility.countHidden(
                                            category.key,
                                            hiddenBrowseChips
                                        ) > 0
                                    ) {
                                        listOf(
                                            KBCustomAction(
                                                label = stringResource(
                                                    R.string.search_unhide_all_count,
                                                    BrowseChipVisibility.countHidden(
                                                        category.key,
                                                        hiddenBrowseChips
                                                    )
                                                )
                                            ) { unhideCategory(category.key) }
                                        )
                                    } else {
                                        emptyList()
                                    }
                                )
                            }
                        }
                    }

                    if (recentBrowseChips.isNotEmpty()) {
                        item(key = "browse_recent") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = stringResource(R.string.browse_recently_opened),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = KBTextLo,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(
                                        recentBrowseChips,
                                        key = { "${it.categoryKey}:${it.id}" }
                                    ) { recent ->
                                        TouchChoiceChip(
                                            label = recent.name,
                                            selected = false,
                                            onClick = {
                                                viewModel.onRecentBrowseChipClicked(recent)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val category = activeCategory
                    if (category != null) {
                        item(key = "browse_active") {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = category.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = KBTextHi
                                        )
                                        Text(
                                            text = browseCategoryBlurb(category.key),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = KBTextLo,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = browseCountLabel(
                                            shown = visibleEntries.size,
                                            total = category.entries.size,
                                            key = category.key
                                        ),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = KBAccentText,
                                        modifier = Modifier.padding(start = 12.dp)
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (
                                        category.entries.size >= BROWSE_FILTER_MIN_ENTRIES
                                    ) {
                                        KBTextField(
                                            value = browseFilter,
                                            onValueChange = { browseFilter = it },
                                            placeholder = stringResource(
                                                R.string.search_filter_placeholder,
                                                browseCategoryNounPlural(category.key)
                                            ),
                                            semanticsLabel = stringResource(R.string.filter_titles_label),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    TouchChoiceChip(
                                        label = if (browseFilter.isBlank()) {
                                            stringResource(R.string.search_surprise_me)
                                        } else {
                                            stringResource(R.string.addons_clear)
                                        },
                                        selected = false,
                                        onClick = {
                                            if (browseFilter.isBlank()) {
                                                category.entries.randomOrNull()?.let { entry ->
                                                    viewModel.onBrowseEntryClicked(
                                                        category.key,
                                                        entry
                                                    )
                                                }
                                            } else {
                                                browseFilter = ""
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        when {
                            browseSubmenuLoading && category.entries.isEmpty() -> {
                                item(key = "browse_loading") {
                                    Text(
                                        text = stringResource(
                                            R.string.search_resolving_category,
                                            category.label.lowercase()
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = KBTextLo,
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                }
                            }

                            category.entries.isEmpty() -> {
                                item(key = "browse_empty") {
                                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                        Text(
                                            text = stringResource(R.string.search_nothing_to_browse_here_yet),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = KBTextLo
                                        )
                                        val hiddenCount = BrowseChipVisibility.countHidden(
                                            category.key,
                                            hiddenBrowseChips
                                        )
                                        if (hiddenCount > 0) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            KBChoiceChip(
                                                label = stringResource(
                                                    R.string.search_unhide_all_count,
                                                    hiddenCount
                                                ),
                                                selected = false,
                                                onClick = {
                                                    viewModel.unhideAllBrowseChips(category.key)
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            visibleEntries.isEmpty() -> {
                                item(key = "browse_no_match") {
                                    Text(
                                        text = stringResource(
                                            R.string.search_no_match_filter,
                                            browseCategoryNounPlural(category.key),
                                            browseFilter.trim()
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = KBTextLo,
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                }
                            }

                            else -> {
                                // Audit B5: keyed by the row's POSITION, not by
                                // its first chip's display name. Two browse
                                // entries can share a name (duplicate studio or
                                // network labels are ordinary), and a duplicate
                                // key crashes Compose's lazy list. A chunk's
                                // index is unique by construction and stable
                                // for the same entry list.
                                itemsIndexed(
                                    chipRows,
                                    key = { index, _ -> "chiprow:$index" },
                                    contentType = { _, _ -> "chiprow" }
                                ) { _, row ->
                                    Row(
                                        modifier = Modifier
                                            // Filtering as you type removes
                                            // rows; the survivors step up
                                            // instead of jumping.
                                            .then(kbAnimateItem())
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        row.forEach { entry ->
                                            BrowseChip(
                                                entry = entry,
                                                onClick = {
                                                    viewModel.onBrowseEntryClicked(
                                                        category.key,
                                                        entry
                                                    )
                                                },
                                                onLongClick = {
                                                    chipMenu = category.key to entry
                                                },
                                                semanticsActions = listOf(
                                                    KBCustomAction(
                                                        label = if (
                                                            com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.contains(
                                                                browseHomeShortcuts,
                                                                category.key,
                                                                entry.id,
                                                                entry.name
                                                            )
                                                        ) {
                                                            stringResource(R.string.library_remove_from_home)
                                                        } else {
                                                            stringResource(R.string.search_add_to_home)
                                                        }
                                                    ) { toggleBrowseChipHome(category.key, entry) },
                                                    KBCustomAction(
                                                        label = stringResource(R.string.search_hide),
                                                        destructive = true
                                                    ) { hideBrowseChip(category.key, entry) }
                                                ),
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        // Keep the last row's cells the same
                                        // width as a full row's.
                                        repeat((browseChipColumns - row.size).coerceAtLeast(0)) {
                                            Box(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (searching && totalCount == 0) {
                    // A shaped skeleton, not a spinner (improvement F1): results
                    // arrive as poster rails, so the waiting state is a rail of
                    // poster placeholders at the viewer's Poster Size - the space
                    // the results will occupy, drawn before they land.
                    item(key = "loading") {
                        val loadingSize = rememberTouchPosterSize()
                        val loadingLandscape = rememberTouchLandscape()
                        KBSkeletonRail(
                            posterWidth = if (loadingLandscape) {
                                landscapeTileWidth(loadingSize.width)
                            } else {
                                loadingSize.width
                            },
                            posterHeight = if (loadingLandscape) {
                                landscapeTileHeight(loadingSize.width)
                            } else {
                                loadingSize.height
                            },
                            shape = posterEdgeShape(),
                            itemCount = 4,
                            // The states are separate items with their own
                            // keys, so animating the items is what makes
                            // loading -> results a crossfade rather than two
                            // structural changes in consecutive frames (the TV
                            // screen's rule; typing is live here too).
                            modifier = Modifier.then(kbAnimateItem())
                        )
                    }
                }

                val error = searchError
                if (!searching && error != null) {
                    item(key = "search_error") {
                        MobileStatus(
                            message = error,
                            actionLabel = stringResource(R.string.action_try_again),
                            onAction = { viewModel.search(query) },
                            modifier = Modifier.then(kbAnimateItem())
                        )
                    }
                }

                if (!searching && searchError == null && query.isNotBlank() && totalCount == 0) {
                    item(key = "no_results") {
                        MobileStatus(
                            message = if (hiddenMatchCount > 0) {
                                stringResource(R.string.search_all_results_hidden, hiddenMatchCount)
                            } else {
                                stringResource(R.string.search_no_matches_found)
                            },
                            modifier = Modifier.then(kbAnimateItem())
                        )
                    }
                } else if (!searching && searchError == null && query.isNotBlank() &&
                    totalCount > 0 && shownCount == 0 && hiddenMatchCount > 0
                ) {
                    item(key = "all_results_hidden") {
                        MobileStatus(
                            message = stringResource(R.string.search_all_results_hidden, hiddenMatchCount),
                            modifier = Modifier.then(kbAnimateItem())
                        )
                    }
                }

                // The section is drawn whenever titles were LOADED, not
                // whenever the current view of them is non-empty: a filter that
                // excludes everything must leave its chips on screen, or the
                // viewer is stuck in an empty filter with no way back to All.
                // `results` is in the gate because it is what the previous
                // query left on screen through the next search's debounce.
                if (results.isNotEmpty() || titlesAvailable > 0) {
                    item(key = "titles_section") {
                        // The rail's own controls, directly above it: which
                        // type it shows and how it is ordered. Both are views
                        // of the results already loaded, so a tap never
                        // re-queries. Same labels and order as the TV row.
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item(key = "titles_filter_all") {
                                TouchChoiceChip(
                                    label = stringResource(R.string.search_all),
                                    selected = titleTypeFilter == TitleTypeFilter.ALL,
                                    onClick = {
                                        viewModel.setTitleTypeFilter(TitleTypeFilter.ALL)
                                    }
                                )
                            }
                            item(key = "titles_filter_movies") {
                                TouchChoiceChip(
                                    label = stringResource(R.string.actor_movies),
                                    selected = titleTypeFilter == TitleTypeFilter.MOVIES,
                                    onClick = {
                                        viewModel.setTitleTypeFilter(TitleTypeFilter.MOVIES)
                                    }
                                )
                            }
                            item(key = "titles_filter_series") {
                                TouchChoiceChip(
                                    label = stringResource(R.string.public_lists_series),
                                    selected = titleTypeFilter == TitleTypeFilter.SERIES,
                                    onClick = {
                                        viewModel.setTitleTypeFilter(TitleTypeFilter.SERIES)
                                    }
                                )
                            }
                            item(key = "titles_sort_best") {
                                TouchChoiceChip(
                                    label = stringResource(R.string.search_best_match),
                                    selected = titleSort == TitleSort.BEST_MATCH,
                                    onClick = {
                                        viewModel.setTitleSort(TitleSort.BEST_MATCH)
                                    }
                                )
                            }
                            item(key = "titles_sort_newest") {
                                TouchChoiceChip(
                                    label = stringResource(R.string.search_newest),
                                    selected = titleSort == TitleSort.NEWEST,
                                    onClick = {
                                        viewModel.setTitleSort(TitleSort.NEWEST)
                                    }
                                )
                            }
                            item(key = "titles_sort_oldest") {
                                TouchChoiceChip(
                                    label = stringResource(R.string.search_sort_oldest),
                                    selected = titleSort == TitleSort.OLDEST,
                                    onClick = {
                                        viewModel.setTitleSort(TitleSort.OLDEST)
                                    }
                                )
                            }
                            item(key = "titles_sort_rating") {
                                TouchChoiceChip(
                                    label = stringResource(R.string.search_sort_rating),
                                    selected = titleSort == TitleSort.RATING,
                                    onClick = {
                                        viewModel.setTitleSort(TitleSort.RATING)
                                    }
                                )
                            }
                            item(key = "titles_sort_az") {
                                TouchChoiceChip(
                                    label = stringResource(R.string.search_a_z),
                                    selected = titleSort == TitleSort.AZ,
                                    onClick = {
                                        viewModel.setTitleSort(TitleSort.AZ)
                                    }
                                )
                            }
                            item(key = "titles_hide_watched") {
                                TouchChoiceChip(
                                    label = stringResource(R.string.search_hide_watched),
                                    selected = hideWatched,
                                    onClick = { viewModel.setHideWatched(!hideWatched) }
                                )
                            }
                        }
                        // The rail's state is hoisted out of MobileSearchRail
                        // so its end can be watched: reaching it asks for the
                        // next page. The same sentinel the TV rail uses, so a
                        // swipe prefetches the page as far from the end as
                        // every other paged surface.
                        //
                        // A page that failed is not retried by the sentinel -
                        // the tail's TRY AGAIN is the retry - so hasMore is
                        // false to it while the error stands.
                        InfiniteScrollEffect(
                            listState = titlesRailState,
                            itemCount = results.size,
                            hasMore = titlesHaveMore && titlesPageError == null,
                            isLoadingMore = titlesLoadingMore,
                            onLoadMore = viewModel::loadMoreTitles
                        )
                        MobileSearchRail(
                            title = stringResource(R.string.public_lists_titles),
                            state = titlesRailState,
                            warm = com.kennyb1201.kbstream.ui.search.RailWarm(results.size) { index ->
                                results.getOrNull(index)?.poster
                            }
                        ) {
                            items(
                                results,
                                key = { result: SearchTitleResult ->
                                    "title:${result.type}:${result.id}"
                                },
                                contentType = { "title" }
                            ) { result ->
                                // Stable per-tile handlers and chain (perf spec
                                // 2026-11-22, item 4 remainder): the tile used
                                // to be handed a fresh click and a rebuilt
                                // modifier on every pass. The handler is read
                                // through rememberUpdatedState, and the hero
                                // source is a remembered element now.
                                val currentOnItemClick =
                                    rememberUpdatedState(onItemClick)
                                val tileClick = remember(result) {
                                    {
                                        viewModel.onResultOpened(result)
                                        currentOnItemClick.value(result.meta)
                                    }
                                }
                                val tileLongClick = remember(result) {
                                    { menuResult = result }
                                }
                                val heroModifier =
                                    Modifier.heroSourceOnPress(result.type, result.id)
                                val tileEntryMotion = kbAnimateItem()
                                val tileModifier = remember(heroModifier, tileEntryMotion) {
                                    Modifier
                                        // Results land one rail at a time; a
                                        // tile that arrives or leaves fades
                                        // where it was and the rail closes the
                                        // gap.
                                        .then(tileEntryMotion)
                                        // The phone's poster -> Detail flight:
                                        // a press IS the source signal here (a
                                        // touch has no D-pad focus), the same
                                        // hand-off Home's cards already make.
                                        .then(heroModifier)
                                }
                                SearchTile(
                                    modifier = tileModifier,
                                    result = result,
                                    watched = watchedTile(
                                        result = result,
                                        resolvedIds = resolvedIds,
                                        watchedKeys = watchedKeys,
                                        viewModel = viewModel
                                    ),
                                    partiallyWatched = partialWatchedTile(
                                        result = result,
                                        resolvedIds = resolvedIds,
                                        partialWatchedKeys = partialWatchedKeys,
                                        viewModel = viewModel
                                    ),
                                    onClick = tileClick,
                                    onLongClick = tileLongClick
                                )
                            }

                            if (results.isEmpty()) {
                                // A type filter that excludes every hit is an
                                // answer, not an empty result set - and the
                                // chips above stay mounted so the viewer can
                                // switch back to All.
                                item(key = "titles_type_empty") {
                                    MobileStatus(
                                        message = stringResource(
                                            when (titleTypeFilter) {
                                                TitleTypeFilter.MOVIES -> R.string.search_titles_empty_movies
                                                TitleTypeFilter.SERIES -> R.string.search_titles_empty_series
                                                TitleTypeFilter.ALL -> R.string.search_titles_empty_all
                                            }
                                        ),
                                        // A row item: give it the row's viewport
                                        // width so it sits where the rail would.
                                        modifier = Modifier.fillParentMaxWidth()
                                    )
                                }
                            }

                            if (titlesLoadingMore || titlesPageError != null) {
                                item(key = "titles_tail") {
                                    MobileSearchRailTail(
                                        loading = titlesLoadingMore,
                                        error = titlesPageError,
                                        onRetry = viewModel::loadMoreTitles
                                    )
                                }
                            }
                        }
                        if (results.any { it.fromTvdb }) {
                            TvdbAttributionLine(Modifier.padding(top = 2.dp))
                        }
                    }
                }

                // Speaks precisely when there are no rails beside it (Browse L1).
                if (query.isNotBlank() && addonNotice != null) {
                    item(key = "addons_notice") {
                        SearchAddonNotice(text = addonNotice.orEmpty(), phone = true)
                    }
                }

                if (query.isNotBlank() && addonResultGroups.isNotEmpty()) {
                    addonResultGroups.forEach { group ->
                        item(
                            key = "addons_rail:" + addonRailIdentity(
                                addonName = group.addonName,
                                railLabel = group.railLabel,
                                catalogType = group.catalogType
                            )
                        ) {
                            MobileSearchRail(
                                title = searchRailTitle(
                                    addonName = group.addonName,
                                    railLabel = group.railLabel,
                                    type = group.catalogType,
                                    showType = showRailType,
                                    showAddon = showRailAddon,
                                    hiddenByCap = group.hiddenByCap
                                ),
                                warm = com.kennyb1201.kbstream.ui.search.RailWarm(
                                    group.results.size
                                ) { index -> group.results.getOrNull(index)?.poster }
                            ) {
                                items(
                                    group.results,
                                    key = { result: SearchTitleResult ->
                                        "addon:${result.type}:${result.id}"
                                    },
                                    contentType = { "addon-title" }
                                ) { result ->
                                    SearchTile(
                                        modifier = Modifier.then(kbAnimateItem()),
                                        result = result,
                                        watched = watchedTile(
                                            result = result,
                                            resolvedIds = resolvedIds,
                                            watchedKeys = watchedKeys,
                                            viewModel = viewModel
                                        ),
                                        partiallyWatched = partialWatchedTile(
                                            result = result,
                                            resolvedIds = resolvedIds,
                                            partialWatchedKeys = partialWatchedKeys,
                                            viewModel = viewModel
                                        ),
                                        onClick = {
                                            viewModel.onResultOpened(result)
                                            onItemClick(result.meta)
                                        },
                                        onLongClick = { menuResult = result }
                                    )
                                }
                            }
                        }
                    }
                }

                // The taxonomy rails follow the add-on rails, in ascending
                // breadth: collections and keywords describe the query, people
                // and studios name who made the results. A person rail titled
                // "People" because the search has no department filter - its
                // cards carry directors and writers as well as actors.
                if (collectionResults.isNotEmpty()) {
                    item(key = "collections_rail") {
                        val collectionsRailState = rememberIdleLazyListState()
                        MobileSearchRail(
                            title = stringResource(R.string.search_collections_2),
                            state = collectionsRailState,
                            warm = com.kennyb1201.kbstream.ui.search.RailWarm(
                                collectionResults.size
                            ) { index ->
                                collectionResults.getOrNull(index)?.posterPath
                                    ?.let { "https://image.tmdb.org/t/p/w500$it" }
                            }
                        ) {
                            items(
                                collectionResults,
                                key = { collection: TmdbSearchCollectionResult ->
                                    "collection:${collection.id}"
                                },
                                contentType = { "collection" }
                            ) { collection ->
                                CollectionTile(
                                    modifier = Modifier.then(kbAnimateItem()),
                                    collection = collection,
                                    onClick = {
                                        viewModel.onCollectionOpened(collection)
                                        onCollectionClick?.invoke(collection)
                                    }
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
                        TouchChoiceChip(
                            label = stringResource(R.string.action_retry),
                            selected = false,
                            onClick = viewModel::loadMoreCollections
                        )
                    }
                }

                if (keywordResults.isNotEmpty()) {
                    item(key = "keywords_rail") {
                        val keywordsRailState = rememberIdleLazyListState()
                        MobileSearchRail(
                            title = stringResource(R.string.addons_keywords),
                            state = keywordsRailState
                        ) {
                            items(
                                keywordResults,
                                key = { keyword: TmdbSearchKeywordResult ->
                                    "keyword:${keyword.id}"
                                },
                                contentType = { "keyword" }
                            ) { keyword ->
                                KeywordTile(
                                    modifier = Modifier.then(kbAnimateItem()),
                                    keyword = keyword,
                                    onClick = { viewModel.onKeywordOpened(keyword) }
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
                        TouchChoiceChip(
                            label = stringResource(R.string.action_retry),
                            selected = false,
                            onClick = viewModel::loadMoreKeywords
                        )
                    }
                }

                if (actorResults.isNotEmpty()) {
                    item(key = "actors_rail") {
                        val actorsRailState = rememberIdleLazyListState()
                        MobileSearchRail(
                            title = stringResource(R.string.search_people),
                            state = actorsRailState
                        ) {
                            items(
                                actorResults,
                                key = { person: TmdbSearchPersonResult -> "actor:${person.id}" },
                                contentType = { "actor" }
                            ) { person ->
                                // Stable per-tile handler and modifier (perf
                                // spec 2026-11-22, item 4 remainder), the same
                                // shape as the titles rail above.
                                val currentOnPersonClick =
                                    rememberUpdatedState(onPersonClick)
                                // Typed as the click it is: the last statement is
                                // a safe call (`Unit?`), which would otherwise make
                                // the whole lambda return `Unit?`.
                                val tileClick: () -> Unit = remember(person) {
                                    {
                                        viewModel.onActorOpened(person)
                                        currentOnPersonClick.value?.invoke(person)
                                    }
                                }
                                val tileModifier = kbAnimateItem()
                                PersonTile(
                                    modifier = tileModifier,
                                    person = person,
                                    onClick = tileClick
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
                        TouchChoiceChip(
                            label = stringResource(R.string.action_retry),
                            selected = false,
                            onClick = viewModel::loadMoreActors
                        )
                    }
                }

                if (studioResults.isNotEmpty()) {
                    item(key = "studios_rail") {
                        val studiosRailState = rememberIdleLazyListState()
                        MobileSearchRail(
                            title = stringResource(R.string.addons_studios),
                            state = studiosRailState
                        ) {
                            items(
                                studioResults,
                                // Kind + id: company and network ids are
                                // different id spaces and collide (see
                                // [StudioSearchHit.key]).
                                key = { studio: StudioSearchHit -> studio.key },
                                contentType = { "studio" }
                            ) { studio ->
                                val currentOnStudioClick =
                                    rememberUpdatedState(onStudioClick)
                                val tileClick: () -> Unit = remember(studio) {
                                    {
                                        viewModel.onStudioOpened(studio)
                                        currentOnStudioClick.value?.invoke(studio)
                                    }
                                }
                                val tileModifier = kbAnimateItem()
                                StudioTile(
                                    modifier = tileModifier,
                                    studio = studio,
                                    onClick = tileClick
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
                        TouchChoiceChip(
                            label = stringResource(R.string.action_retry),
                            selected = false,
                            onClick = viewModel::loadMoreStudios
                        )
                    }
                }
            }

            // ---- long-press menus ----

            // A result tile: the TV menu, with the same id pair the tile's badge
            // uses, so an add reaches My List and the trackers with both ids.
            menuResult?.let { result ->
                val isWatched = watchedTile(
                    result = result,
                    resolvedIds = resolvedIds,
                    watchedKeys = watchedKeys,
                    viewModel = viewModel
                )
                val resultIds = LibraryIds.split(result.id)

                PosterContextMenu(
                    title = result.name,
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
                        // The TV menu's trailer row, unchanged: the ids are
                        // already split above, and the shared action owns the
                        // show-always / one-toast contract.
                        trailerMenuAction(
                            context = context,
                            tmdbId = resultIds.tmdbId,
                            type = result.type,
                            imdbId = resultIds.imdbId,
                            titleName = result.meta.name,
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
                        }
                    ),
                    onDismiss = { menuResult = null }
                )
            }

            // A recent-search chip: a tap re-runs the query, so the long press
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
                        ) {
                            removeRecentSearch(recent)
                        }
                    ),
                    onDismiss = { recentMenu = null }
                )
            }

            // A browse chip: a tap already opens its discover screen, so the
            // long press holds the two things a tap cannot say.
            chipMenu?.let { (categoryKey, entry) ->
                val onHome = com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.contains(
                    browseHomeShortcuts,
                    categoryKey,
                    entry.id,
                    entry.name
                )
                val railTitle =
                    com.kennyb1201.kbstream.data.kb.browseShortcutRail(categoryKey)
                        ?.title
                        ?: stringResource(R.string.search_browse_title)
                PosterContextMenu(
                    title = entry.name,
                    subtitle = stringResource(R.string.library_browse_chip),
                    actions = listOf(
                        PosterContextAction(
                            label = if (onHome) stringResource(R.string.library_remove_from_home) else stringResource(R.string.search_add_to_home),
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
                            hideBrowseChip(categoryKey, entry)
                        }
                    ),
                    onDismiss = { chipMenu = null }
                )
            }

            // A category tab: the way back from Hide, per category.
            categoryMenu?.let { category ->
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
                            label = stringResource(R.string.search_unhide_all_count, hiddenCount),
                            description = stringResource(R.string.search_bring_every_hidden_chip_in_this_category)
                        ) {
                            unhideCategory(category.key)
                        }
                    ),
                    onDismiss = { categoryMenu = null }
                )
            }
        }
    }
}

/** A heading above one block of the phone's search page. */
@Composable
private fun MobileSectionHeading(text: String, trailing: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = KBTextHi,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        trailing?.let { label ->
            Text(
                text = label,
                color = KBTextLo,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

/**
 * One titled result rail. The TV twin carries a focus inset so a focused
 * poster's ring is not clipped; on a phone the row is simply inset by the
 * screen edge.
 */
@Composable
private fun MobileSearchRail(
    title: String,
    // Hoisted only where the row's end has to be watched (the Titles rail, for
    // its next page); every other rail lets the row make its own.
    state: LazyListState = rememberIdleLazyListState(),
    /**
     * The next cards' posters, decoded before the fling reaches them (spec
     * 2026-11-18, Warm-ahead F3). No rail on this screen warmed at all, so every
     * fling met blank tiles that filled in a frame later. Null keeps a rail cold
     * (actors, studios and keywords draw no poster art).
     */
    warm: com.kennyb1201.kbstream.ui.search.RailWarm? = null,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    if (warm != null && warm.count > 0) {
        // Portrait only, matching the TV Titles rail: a landscape tile draws
        // resolved TMDB art, which a poster decode cannot stand in for.
        val railLandscape = rememberGlobalLandscape()
        if (!railLandscape) {
            val railPoster = rememberTouchPosterSize()
            val railDensity = LocalDensity.current
            com.kennyb1201.kbstream.ui.components.WarmRowAhead(
                state = state,
                count = warm.count,
                sizePx = with(railDensity) {
                    IntSize(railPoster.width.roundToPx(), railPoster.height.roundToPx())
                }
            ) { index -> warm.urlAt(index) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MobileSectionHeading(title)
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            content()
        }
    }
}

/**
 * The end of the phone's Titles rail: a loading line while a further page is in
 * flight, or the message plus a tap to retry after one failed.
 *
 * Same job as the TV's SearchRailTail, laid out for touch.
 */
@Composable
private fun MobileSearchRailTail(
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit
) {
    when {
        error != null -> Column(
            modifier = Modifier
                .widthIn(max = 220.dp)
                .padding(vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = error,
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = stringResource(R.string.action_try_again),
                color = KBAccentText,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .clip(KBShapePill)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }

        loading -> Text(
            text = stringResource(R.string.search_loading_more),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 24.dp)
        )
    }
}

/** One title result: poster, watched badge, and its name/year/rating below. */
@Composable
private fun SearchTile(
    result: SearchTitleResult,
    watched: Boolean,
    partiallyWatched: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // The column tracks the card's own width: a landscape tile is wider than
    // the poster it replaces, and a column pinned to the poster width would clip
    // it and its caption. Both come from the viewer's Poster Size - this tile
    // used to pin 112dp, which is why the size switch did nothing here.
    val landscape = rememberGlobalLandscape()
    val posterSize = rememberTouchPosterSize()
    val resultIds = LibraryIds.split(result.id)
    val menuActions = rememberPosterCardMenuActions(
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
            listOfNotNull(result.id, resultIds.imdbId, resultIds.tmdbId?.toString()),
            year = result.year
        ),
        watched = watched,
        partiallyWatched = partiallyWatched,
        hasReminder = result.type == "series",
        onClick = onClick
    )
    Column(
        modifier = modifier.width(
            if (landscape) landscapeTileWidth(posterSize.width) else posterSize.width
        ),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Shape follows Settings' global landscape switch, like every other
        // catalog surface.
        TouchGlobalPosterCard(
            posterUrl = result.poster,
            contentDescription = result.name,
            isWatched = watched,
            isPartiallyWatched = partiallyWatched,
            onClick = onClick,
            onLongClick = onLongClick,
            semanticsActions = menuActions,
            artId = result.id,
            artType = result.type,
            posterWidth = posterSize.width,
            posterHeight = posterSize.height
        )
        // Shared caption block: the Settings toggles for title / year / rating
        // apply here exactly as they do on a rail.
        TouchPosterCaptions(
            title = result.name,
            year = result.year?.toString(),
            rating = result.rating
        )
    }
}

/** One actor result: round portrait, name and what they are known for. */
@Composable
private fun PersonTile(
    person: TmdbSearchPersonResult,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(112.dp)
            .clip(KBShapeCard)
            .clickable(onClick = onClick)
            .background(KBSurface)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        AsyncImage(
            model = person.profilePath?.let { TmdbRepository.PROFILE_BASE + it },
            contentDescription = person.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(KBSurfaceRaised)
        )
        Text(
            text = person.name,
            color = KBTextHi,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        buildList {
            person.knownForDepartment?.takeIf { it.isNotBlank() }?.let { add(it) }
            person.knownFor
                .mapNotNull { it.title ?: it.name }
                .take(2)
                .takeIf { it.isNotEmpty() }
                ?.let { add(it.joinToString(", ")) }
        }.joinToString(" · ").takeIf { it.isNotBlank() }?.let { subtitle ->
            Text(
                text = subtitle,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * One studio result: its logo on the white plate where TMDB has one.
 *
 * A catalog network hit carries no logo path (fetching one would be a
 * `/network/{id}` read per row), so it renders name-only - the same shape a
 * company result with no logo already takes. The opened page resolves the
 * network's logo at open time, which is where it is actually needed.
 */
@Composable
private fun StudioTile(
    studio: StudioSearchHit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(160.dp)
            .clip(KBShapeCard)
            .clickable(onClick = onClick)
            .background(KBSurface)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val logoPath = studio.logoPath
        if (logoPath != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(KBShapeCard)
                    .background(Color.White)
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = rememberLogoRequest(
                        LocalContext.current,
                        TmdbRepository.LOGO_BASE + logoPath,
                        120f,
                        36f
                    ),
                    contentDescription = studio.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                )
            }
        }
        Text(
            text = studio.displayName,
            color = KBTextHi,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        studio.originCountry?.takeIf { it.isNotBlank() }?.let { country ->
            Text(
                text = country,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

/** One collection result: the poster art carries the name, as on TV. */
@Composable
private fun CollectionTile(
    collection: TmdbSearchCollectionResult,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val posterSize = rememberTouchPosterSize()
    Box(modifier = modifier) {
        TouchGlobalPosterCard(
            posterUrl = collection.posterPath
                ?.let { TmdbRepository.POSTER_BASE + it },
            contentDescription = collection.name,
            isWatched = false,
            onClick = onClick,
            artId = collection.id.toString(),
            // A collection is its own id space: the card must not read a
            // title's overrides for it, and resolves the collection's own art.
            artType = "collection",
            posterWidth = posterSize.width,
            posterHeight = posterSize.height
        )
    }
}

/**
 * One keyword result: a tag, so it draws as a chip rather than as a card with
 * art it does not have. A tap opens the keyword's Tag page - the same screen
 * the Keywords browse chip opens.
 */
@Composable
private fun KeywordTile(
    keyword: TmdbSearchKeywordResult,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(KBShapeCard)
            .background(KBSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = stringResource(R.string.detail_hash_name, keyword.name),
            color = KBTextHi,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * One browse chip. A tap opens the chip's discover screen; a long press raises
 * the chip menu (see the screen's `chipMenu`), which is the touch equivalent of
 * holding Select on the TV grid.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrowseChip(
    entry: BrowseEntry,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    semanticsActions: List<KBCustomAction> = emptyList()
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(KBShapeCard)
            .background(KBSurface)
            .kbCustomActions(semanticsActions)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = entry.name,
            color = KBTextHi,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
