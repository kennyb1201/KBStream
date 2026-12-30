package com.kennyb1201.kbstream.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.logoRequest
import com.kennyb1201.kbstream.data.kb.KBContentItem
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.ui.browse.BrowseReturnFocus
import com.kennyb1201.kbstream.ui.browse.BrowseReturnTarget
import com.kennyb1201.kbstream.ui.browse.kbFolderBrowseScreenKey
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.localizedRailTitle
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.InfiniteScrollGridEffect
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscape
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.KBBadgePill
import com.kennyb1201.kbstream.ui.components.touch.MobileFilterChip
import com.kennyb1201.kbstream.ui.components.touch.MobileLoading
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.MobileSpacing
import com.kennyb1201.kbstream.ui.components.touch.MobileStatus
import com.kennyb1201.kbstream.ui.components.touch.TouchGlobalPosterTile
import com.kennyb1201.kbstream.ui.components.touch.TouchPosterCaptions
import com.kennyb1201.kbstream.ui.components.touch.rememberTouchPosterSize
import com.kennyb1201.kbstream.ui.components.ManualSourceSelection
import com.kennyb1201.kbstream.ui.components.PlayFromBeginningSelection
import com.kennyb1201.kbstream.ui.components.posterCardLabel
import com.kennyb1201.kbstream.ui.components.touch.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.kb.KBFolderViewModel
import com.kennyb1201.kbstream.ui.kb.folderAllHidden
import com.kennyb1201.kbstream.ui.kb.kbFolderCardKey
import com.kennyb1201.kbstream.ui.kb.kbFolderLibraryIdentity
import com.kennyb1201.kbstream.ui.kb.kbFolderNormalizedType
import com.kennyb1201.kbstream.ui.kb.kbFolderWatchedKeys
import com.kennyb1201.kbstream.ui.kb.visibleFolderRails
import com.kennyb1201.kbstream.ui.kb.kbFolderDistinctItemCount
import com.kennyb1201.kbstream.ui.kb.kbRailsNeedingProbe
import com.kennyb1201.kbstream.ui.components.DrilldownToolsBar
import com.kennyb1201.kbstream.ui.components.applyDrilldownToolsToKbRails
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme

/**
 * One imported KB collection, for a finger.
 *
 * The TV page has three layouts (follow the collection's own hero+rails, plain
 * rows, or a grid) because a 10-foot screen can afford a hero and wants the D-pad
 * to walk rails. A phone gets the one layout that fits it: the collection's
 * merged titles as a poster grid, with the collection's source tabs above it.
 * The data is the same [KBFolderViewModel] and the same rules:
 *
 *  - the folder is loaded by id (`loadById(folderId)`), with its own RETRY on a
 *    failed load (`retry(folderId)`), so a transient failure does not lose the
 *    way back into the collection;
 *  - source tabs appear under the TV page's gate (`showAllTab` with at least two
 *    rails) and select through `selectSource`, All meaning every rail;
 *  - hidden titles are dropped by the TV page's own `visibleFolderRails`, with
 *    the same resolved-IMDB bridge, so a title hidden on Home or in the Library
 *    leaves this grid too;
 *  - cards are keyed the TV page keys them (`kbFolderCardKey`), which is also the
 *    identity a return out of Detail records, so backing out reopens the grid
 *    scrolled to the poster that was pressed;
 *  - a long press raises the touch poster menu with the TV rows that mean
 *    something here: Go to Details, the watched toggle, add to library and Hide.
 *    "Open in Grid" is deliberately absent - the phone page is already the grid.
 *
 * `resolveAndNavigate` is the TV call: it resolves the card's IMDb id (resolving
 * a TMDB id when the card carries one) before the detail page is opened, exactly
 * as the D-pad page does.
 */

/**
 * The watched keys a KB card can carry, in the TV page's candidate order:
 * an add-on item's own `tt` id, or for a TMDB item the resolved IMDb flavour
 * first and the raw `tmdb:<n>` one second.
 *
 * A separate copy would be a second reading of the watched-key rule, so this
 * mirrors the rail's inline check (see `KBFolderScreen`'s menu arithmetic) and
 * is pinned by a test.
 */
internal fun mobileKbWatchedKeys(
    item: KBContentItem,
    resolvedIds: Map<String, String>,
    resolvedTmdbIds: Map<String, Int> = emptyMap()
): List<String> = kbFolderWatchedKeys(item, resolvedIds, resolvedTmdbIds)

@Composable
fun KBFolderScreenMobile(
    folderId: String,
    onBack: () -> Unit,
    onItemClick: (
        type: String,
        imdbId: String,
        poster: String?,
        backdrop: String?,
        title: String?
    ) -> Unit,
    viewModel: KBFolderViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val resolvedIds by viewModel.resolvedIds.collectAsStateWithLifecycle()
    val resolvedTmdbIds by viewModel.resolvedTmdbIds.collectAsStateWithLifecycle()
    val selectedSourceId by viewModel.selectedSourceId.collectAsStateWithLifecycle()
    val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()
    val partialWatchedKeys by viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
    val tools by viewModel.tools.collectAsStateWithLifecycle()

    var menuTarget by remember { mutableStateOf<KBContentItem?>(null) }
    var titleLogoFailed by remember { mutableStateOf(false) }
    // The unhide action of the all-hidden state below writes the profile's
    // hidden-title blob, which is context-side.
    val context = LocalContext.current
    val resources = LocalResources.current
    val feedback = rememberKBFeedback()
    val untitledLabel = stringResource(R.string.media_untitled)

    // `key` scopes the saveable scroll record to this folder: a rotation keeps
    // the viewer's place, a different folder opens at the top.
    val gridState = key(folderId) { rememberLazyGridState() }
    val returnKey = remember(folderId) { kbFolderBrowseScreenKey(folderId) }
    var returnTarget by remember(folderId) {
        mutableStateOf<BrowseReturnTarget?>(null)
    }

    val profileEpoch by viewModel.profileEpoch.collectAsStateWithLifecycle()

    // Same two keys as the TV page: a profile switch that lands while this page
    // is open drops the folder in the ViewModel (see [KBFolderViewModel]), and
    // this is what loads it again under the incoming profile - where the
    // route-change key alone would sit on the emptied state.
    LaunchedEffect(folderId, profileEpoch) {
        viewModel.loadById(folderId)
    }

    val hiddenTitleKeys = rememberHiddenTitleKeys()
    // The rails this grid is drawing: the selected source's (or every rail for
    // "All"), minus whatever the hidden-title rule leaves empty. Kept as the
    // RAILS, not just their flattened items, because the grid's scroll is the
    // paging trigger for each of them (see below).
    val hiddenVisibleRails = remember(state.rails, selectedSourceId, hiddenTitleKeys, resolvedIds) {
        val rails = if (selectedSourceId != null) {
            state.rails.filter { it.sourceId == selectedSourceId }
        } else {
            state.rails
        }
        visibleFolderRails(rails, hiddenTitleKeys, resolvedIds)
    }
    val visibleRails = remember(
        hiddenVisibleRails,
        tools,
        watchedKeys,
        resolvedIds,
        resolvedTmdbIds
    ) {
        applyDrilldownToolsToKbRails(hiddenVisibleRails, tools) { item ->
            mobileKbWatchedKeys(item, resolvedIds, resolvedTmdbIds).any { it in watchedKeys }
        }
    }
    val items = remember(visibleRails) {
        val seen = mutableSetOf<String>()
        visibleRails
            .flatMap { rail -> rail.items }
            .filter { item -> seen.add(kbFolderCardKey(item)) }
    }
    val toolsVisibleCount = remember(visibleRails) { kbFolderDistinctItemCount(visibleRails) }
    val toolsEmptyProbeRails = remember(
        tools.active,
        visibleRails.isEmpty(),
        hiddenVisibleRails,
        state.pagingStates
    ) {
        if (tools.active && visibleRails.isEmpty() && hiddenVisibleRails.isNotEmpty()) {
            kbRailsNeedingProbe(hiddenVisibleRails, state.pagingStates)
        } else {
            emptyList()
        }
    }
    LaunchedEffect(toolsEmptyProbeRails) {
        toolsEmptyProbeRails.forEach(viewModel::loadMoreRail)
    }
    // Count denominator for the header: the WHOLE loaded folder (not the
    // visible subset), and labelled loaded-so-far while rails still stream or
    // a paged rail has more (Drilldowns F4).
    val folderCount = remember(state.rails) {
        state.rails
            .flatMap { rail -> rail.items }
            .distinctBy { kbFolderCardKey(it) }
            .size
    }
    val folderCountLoadedOnly = state.isLoading ||
        !state.railsComplete ||
        state.pagingStates.values.any { it.hasMore || it.isLoadingMore || it.loadFailed }

    // Which of those rails have another TMDB page. A folder's manifest rails
    // hold a fixed list, but a TMDB-backed one (a discover or list source)
    // loads twenty titles at a time - the TV page pages it rail by rail (see
    // FolderRailPageHandler), while this grid pages every drawn rail at once
    // when the viewer reaches the bottom, because a flattened grid has one
    // scrollbar and no per-rail row to hang a sentinel on.
    val moreRailIds = remember(visibleRails, state.pagingStates) {
        visibleRails.mapNotNull { rail ->
            state.pagingStates[rail.sourceId]
                ?.takeIf { it.hasMore && !it.isLoadingMore && !it.loadFailed }
                ?.let { rail.sourceId }
        }
    }
    val moreLoading = remember(visibleRails, state.pagingStates) {
        visibleRails.any { rail -> state.pagingStates[rail.sourceId]?.isLoadingMore == true }
    }
    val failedRailIds = remember(visibleRails, state.pagingStates) {
        visibleRails.mapNotNull { rail ->
            state.pagingStates[rail.sourceId]
                ?.takeIf { it.loadFailed }
                ?.let { rail.sourceId }
        }
    }
    val moreEnd = remember(visibleRails, state.pagingStates, moreRailIds, moreLoading, failedRailIds) {
        moreRailIds.isEmpty() && !moreLoading && failedRailIds.isEmpty() &&
            visibleRails.any { rail -> state.pagingStates[rail.sourceId]?.isPaged == true }
    }

    // The page a Detail visit came back for: read once the folder's load has
    // settled, so it is not consumed against an empty list and then lost.
    LaunchedEffect(state.isLoading, folderId) {
        if (state.isLoading || returnTarget != null) return@LaunchedEffect
        returnTarget = BrowseReturnFocus.consume(returnKey)
    }
    LaunchedEffect(returnTarget, items) {
        val target = returnTarget ?: return@LaunchedEffect
        val index = items.indexOfFirst { kbFolderCardKey(it) == target.itemId }
            .takeIf { it >= 0 }
            ?: target.position.takeIf { it in items.indices }
            ?: if (items.isEmpty()) {
                return@LaunchedEffect
            } else {
                target.position.coerceIn(0, items.lastIndex)
            }
        runCatching { gridState.scrollToItem(index) }
        returnTarget = null
    }

    MobileTheme {
        // Landscape cards are wider than posters, so the columns widen with
        // them - the same 168dp the catalog grid uses.
        val landscape = rememberGlobalLandscape()
        val posterSize = rememberTouchPosterSize()
        val tileWidth =
            if (landscape) landscapeTileWidth(posterSize.width) else posterSize.width
        // Three poster columns in portrait, more when the phone is turned.
        val columns = rememberMobileGridColumns(
            preferredTileWidth = tileWidth,
            landscape = landscape
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                FolderHeaderMobile(
                    onBack = onBack,
                    title = state.folder?.title?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.kb_folder_title_fallback),
                    logoUrl = state.folder?.titleLogoUrl?.takeIf { it.isNotBlank() },
                    logoFailed = titleLogoFailed,
                    onLogoError = { titleLogoFailed = true },
                    count = folderCount,
                    loadedSoFar = folderCountLoadedOnly
                )

                if (state.showAllTab && state.rails.size >= 2) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item(key = "all") {
                            FolderSourceChip(
                                label = stringResource(R.string.app_all),
                                selected = selectedSourceId == null,
                                onClick = { viewModel.selectSource(null) }
                            )
                        }
                        items(items = state.rails, key = { it.sourceId }) { rail ->
                            FolderSourceChip(
                                label = localizedRailTitle(rail.title),
                                selected = selectedSourceId == rail.sourceId,
                                onClick = { viewModel.selectSource(rail.sourceId) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                state.failedSources.forEach { label ->
                    Text(
                        text = stringResource(R.string.menu_action_unavailable, label),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                    )
                }

                DrilldownToolsBar(
                    tools = tools,
                    loadedCount = folderCount,
                    visibleCount = toolsVisibleCount,
                    onUpdate = viewModel::setTools,
                    touch = true,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )

                when {
                    state.isLoading -> MobileLoading(
                        modifier = Modifier.weight(1f)
                    )

                    state.error != null -> MobileStatus(
                        message = state.error.orEmpty(),
                        actionLabel = stringResource(R.string.action_retry),
                        onAction = { viewModel.retry(folderId) },
                        modifier = Modifier.weight(1f),
                        centeredVertically = true
                    )

                    // Every title this collection served is hidden, so there is
                    // nothing to draw - but the branch below would say the
                    // collection HAS nothing, which is a different fact, and it
                    // leaves the viewer with no way back from here (the same gap
                    // the TV layouts' own all-hidden branch closes).
                    folderAllHidden(state.rails, selectedSourceId, hiddenVisibleRails) ->
                        MobileStatus(
                            message = stringResource(R.string.app_every_title_here_is_hidden),
                            actionLabel = stringResource(R.string.guide_unhide_all),
                            onAction = { HiddenTitles.unhideAll(context) },
                            modifier = Modifier.weight(1f),
                            centeredVertically = true
                        )

                    items.isEmpty() && hiddenVisibleRails.isNotEmpty() -> MobileStatus(
                        message = stringResource(R.string.search_no_matches_found),
                        modifier = Modifier.weight(1f),
                        centeredVertically = true
                    )

                    items.isEmpty() -> MobileStatus(
                        message = stringResource(R.string.kb_folder_nothing_here_yet),
                        modifier = Modifier.weight(1f),
                        centeredVertically = true
                    )

                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 16.dp,
                            bottom = 28.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .mobileScrollbar(gridState)
                    ) {
                        itemsIndexed(
                            items = items,
                            key = { _, item -> kbFolderCardKey(item) }
                        ) { index, item ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                // The card shape follows Settings' global
                                // landscape switch, as it does for every other
                                // KB surface.
                                // Stable per-cell handlers and modifier (perf
                                // spec 2026-11-22, item 4 remainder): a paging
                                // grid used to hand every cell fresh closures.
                                val currentOnItemClick =
                                    rememberUpdatedState(onItemClick)
                                val tileClick = remember(item, index) {
                                    {
                                        viewModel.resolveAndNavigate(
                                            item,
                                            onUnresolvable = {
                                                feedback.show(
                                                    text = resources.getString(
                                                        R.string.library_no_details_page,
                                                        item.title ?: untitledLabel
                                                    )
                                                )
                                            }
                                        ) { type, imdbId ->
                                            // Remember this card only once it has
                                            // a detail route, so an unresolvable
                                            // press stays put with no stale record.
                                            BrowseReturnFocus.record(
                                                BrowseReturnTarget(
                                                    screenKey = returnKey,
                                                    itemId = kbFolderCardKey(item),
                                                    position = index
                                                )
                                            )
                                            currentOnItemClick.value(
                                                type,
                                                imdbId,
                                                item.posterUrl,
                                                item.backdropUrl,
                                                item.title
                                            )
                                        }
                                    }
                                }
                                val tileLongClick = remember(item) {
                                    { menuTarget = item }
                                }
                                val tileModifier = remember { Modifier.fillMaxWidth() }
                                val itemType = kbFolderNormalizedType(item.type)
                                val itemIdentity = kbFolderLibraryIdentity(
                                    item,
                                    itemType,
                                    resolvedIds,
                                    resolvedTmdbIds
                                )
                                val itemWatchKeys = mobileKbWatchedKeys(
                                    item,
                                    resolvedIds,
                                    resolvedTmdbIds
                                )
                                val tileWatched = itemWatchKeys.any { it in watchedKeys }
                                val tilePartiallyWatched = !tileWatched &&
                                    itemWatchKeys.any { it in partialWatchedKeys }
                                val menuActions = com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions(
                                    title = item.title ?: untitledLabel,
                                    imdbId = itemIdentity.first,
                                    tmdbId = itemIdentity.second,
                                    mediaType = item.type,
                                    year = item.year?.take(4)?.toIntOrNull(),
                                    posterUrl = item.posterUrl,
                                    watched = tileWatched,
                                    partiallyWatched = tilePartiallyWatched,
                                    onClick = tileClick,
                                    onPlayManually = {
                                        ManualSourceSelection.request()
                                        tileClick()
                                    },
                                    onPlayFromBeginning = {
                                        PlayFromBeginningSelection.request(
                                            item.type,
                                            listOfNotNull(item.id, item.tmdbId?.toString())
                                        )
                                        tileClick()
                                    },
                                    onWatched = {
                                        if (tileWatched) {
                                            viewModel.markUnwatched(item)
                                        } else {
                                            viewModel.markAsWatched(item)
                                        }
                                    },
                                    onMarkWatched = { viewModel.markAsWatched(item) },
                                    onMarkUnwatched = { viewModel.markUnwatched(item) }
                                )
                                TouchGlobalPosterTile(
                                    posterUrl = item.posterUrl,
                                    backdropUrl = item.backdropUrl,
                                    artId = item.tmdbId?.toString() ?: item.id,
                                    artType = item.type,
                                    contentDescription = posterCardLabel(
                                        title = item.title,
                                        year = item.year?.take(4),
                                        watched = tileWatched,
                                        partiallyWatched = tilePartiallyWatched
                                    ),
                                    isWatched = tileWatched,
                                    isPartiallyWatched = tilePartiallyWatched,
                                    onClick = tileClick,
                                    onLongClick = tileLongClick,
                                    semanticsActions = menuActions,
                                    modifier = tileModifier
                                )
                                // The grid's captions honour the same three
                                // Settings switches the TV grid's do - this
                                // folder used to draw no caption at all, so
                                // "Poster titles" had nothing to show here.
                                TouchPosterCaptions(
                                    title = item.title,
                                    year = item.year,
                                    rating = item.rating,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }

                        // A page in flight draws at the grid's end, so the
                        // folder does not read as finished while it is still
                        // fetching the rest of the rail.
                        if (moreLoading) {
                            item(key = "more-loading", span = { GridItemSpan(maxLineSpan) }) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    com.kennyb1201.kbstream.ui.components.KBSpinner(
                                        modifier = Modifier,
                                        size = 22.dp
                                    )
                                }
                            }
                        } else if (failedRailIds.isNotEmpty()) {
                            item(key = "more-failed", span = { GridItemSpan(maxLineSpan) }) {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    com.kennyb1201.kbstream.ui.home.RailTailIndicator(
                                        tail = com.kennyb1201.kbstream.ui.home.RailPageTail.FAILED,
                                        onRetry = {
                                            failedRailIds.forEach(viewModel::loadMoreRail)
                                        },
                                        cardWidth = 180.dp,
                                        cardHeight = 120.dp
                                    )
                                }
                            }
                        } else if (moreEnd) {
                            item(key = "more-end", span = { GridItemSpan(maxLineSpan) }) {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    com.kennyb1201.kbstream.ui.home.RailTailIndicator(
                                        tail = com.kennyb1201.kbstream.ui.home.RailPageTail.END,
                                        onRetry = {},
                                        cardWidth = 180.dp,
                                        cardHeight = 120.dp
                                    )
                                }
                            }
                        }
                    }
                }

                // The folder's next page: the grid's own scroll is the
                // sentinel (the grid twin of Home's rail trigger), so a
                // thousand-title rail is reachable on a phone instead of
                // ending at its first twenty. `loadMoreRail` self-guards on
                // hasMore/isLoadingMore and keeps a failed page open, so a
                // re-ask on the next scroll delta is a no-op, not a storm.
                InfiniteScrollGridEffect(
                    gridState = gridState,
                    itemCount = items.size,
                    hasMore = moreRailIds.isNotEmpty(),
                    isLoadingMore = moreLoading,
                    onLoadMore = { moreRailIds.forEach(viewModel::loadMoreRail) }
                )
            }
        }

        menuTarget?.let { item ->
            val normalizedType = kbFolderNormalizedType(item.type)
            val identity = kbFolderLibraryIdentity(
                item,
                normalizedType,
                resolvedIds,
                resolvedTmdbIds
            )
            val menuWatchKeys = mobileKbWatchedKeys(item, resolvedIds, resolvedTmdbIds)
            val menuWatched = menuWatchKeys.any { it in watchedKeys }
            val menuPartiallyWatched = !menuWatched &&
                menuWatchKeys.any { it in partialWatchedKeys }
            val watchedActions = if (menuPartiallyWatched) {
                listOf(
                    PosterContextAction(
                        label = watchedMenuLabel(
                            isWatched = false,
                            mediaType = item.type
                        ),
                        description = watchedMenuDescription(
                            isWatched = false,
                            mediaType = item.type
                        )
                    ) {
                        viewModel.markAsWatched(item)
                        menuTarget = null
                    },
                    PosterContextAction(
                        label = watchedMenuLabel(
                            isWatched = true,
                            mediaType = item.type
                        ),
                        description = watchedMenuDescription(
                            isWatched = true,
                            mediaType = item.type
                        )
                    ) {
                        viewModel.markUnwatched(item)
                        menuTarget = null
                    }
                )
            } else {
                listOf(
                    PosterContextAction(
                        label = watchedMenuLabel(
                            isWatched = menuWatched,
                            mediaType = item.type
                        ),
                        description = watchedMenuDescription(
                            isWatched = menuWatched,
                            mediaType = item.type
                        )
                    ) {
                        if (menuWatched) {
                            viewModel.markUnwatched(item)
                        } else {
                            viewModel.markAsWatched(item)
                        }
                        menuTarget = null
                    }
                )
            }
            PosterContextMenu(
                title = item.title ?: untitledLabel,
                libraryTarget = LibraryAddTarget(
                    mediaType = normalizedType,
                    imdbId = identity.first,
                    tmdbId = identity.second,
                    title = item.title ?: untitledLabel,
                    year = item.year?.take(4)?.toIntOrNull(),
                    posterUrl = item.posterUrl
                ),
                hideTarget = hideTarget(
                    item.title ?: untitledLabel,
                    item.type,
                    item.posterUrl,
                    listOf(
                        item.id,
                        item.tmdbId?.toString(),
                        identity.second?.toString(),
                        identity.first
                    ),
                    year = item.year?.take(4)?.toIntOrNull()
                ),
                actions = listOf(
                    PosterContextAction(
                        menuId = PosterMenuActionId.GO_TO_DETAILS,
                        label = stringResource(R.string.action_go_to_details),
                        description = stringResource(R.string.action_open_detail_page)
                    ) {
                        menuTarget = null
                        val position = items.indexOf(item)
                        viewModel.resolveAndNavigate(
                            item,
                            onUnresolvable = {
                                feedback.show(
                                    text = resources.getString(
                                        R.string.library_no_details_page,
                                        item.title ?: untitledLabel
                                    )
                                )
                            }
                        ) { type, imdbId ->
                            BrowseReturnFocus.record(
                                BrowseReturnTarget(
                                    screenKey = returnKey,
                                    itemId = kbFolderCardKey(item),
                                    position = position
                                )
                            )
                            onItemClick(
                                type,
                                imdbId,
                                item.posterUrl,
                                item.backdropUrl,
                                item.title
                            )
                        }
                    }
                ) + watchedActions,
                onDismiss = { menuTarget = null }
            )
        }
    }
}

@Composable
private fun FolderHeaderMobile(
    onBack: () -> Unit,
    title: String,
    logoUrl: String?,
    logoFailed: Boolean,
    onLogoError: () -> Unit,
    count: Int,
    loadedSoFar: Boolean = false
) {
    // The arrow sits on the screen's own edge, not inside the 16dp text
    // gutter: in the gutter it landed ~28dp in while every other portrait
    // screen draws it at 4dp, and the folder page's back control looked like a
    // different control.
    Column(modifier = Modifier.padding(vertical = 14.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(end = MobileSpacing.edge)
        ) {
            // The shared top-left arrow: the folder page's way back, the same
            // pop system back performs (see AppRoot's BackHandler).
            MobileBackButton(onBack = onBack)
            Column(modifier = Modifier.weight(1f)) {
                if (logoUrl != null && !logoFailed) {
                    AsyncImage(
                        model = logoRequest(LocalContext.current, logoUrl),
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        onError = { onLogoError() },
                        modifier = Modifier.height(32.dp)
                    )
                } else {
                    Text(
                        text = title,
                        color = KBTextHi,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                KBBadgePill(
                    text = when {
                        loadedSoFar -> stringResource(
                            R.string.player_sub_loaded,
                            pluralStringResource(
                                R.plurals.kb_folder_title_count,
                                count,
                                count
                            )
                        )
                        count == 0 -> stringResource(R.string.kb_folder_no_titles)
                        else -> pluralStringResource(
                            R.plurals.kb_folder_title_count,
                            count,
                            count
                        )
                    },
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun FolderSourceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    MobileFilterChip(label = label, selected = selected, onClick = onClick)
}
