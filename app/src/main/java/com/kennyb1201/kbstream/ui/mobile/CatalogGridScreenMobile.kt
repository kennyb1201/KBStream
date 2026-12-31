package com.kennyb1201.kbstream.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.filter
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.LibraryIds
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyGridState
import com.kennyb1201.kbstream.ui.components.trailerMenuAction
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.rememberHomeLandscape
import com.kennyb1201.kbstream.ui.components.touch.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.touch.TouchGlobalPosterTile
import com.kennyb1201.kbstream.ui.components.ManualSourceSelection
import com.kennyb1201.kbstream.ui.components.PlayFromBeginningSelection
import com.kennyb1201.kbstream.ui.components.posterCardLabel
import com.kennyb1201.kbstream.ui.components.touch.TouchPosterCaptions
import com.kennyb1201.kbstream.ui.components.LandscapeArtRequest
import com.kennyb1201.kbstream.ui.components.PrefetchLandscapeAhead
import com.kennyb1201.kbstream.ui.components.WarmGridAhead
import com.kennyb1201.kbstream.ui.components.DrilldownToolsBar
import com.kennyb1201.kbstream.ui.components.applyDrilldownToolsToMetas
import com.kennyb1201.kbstream.ui.components.InfiniteScrollGridEffect
import com.kennyb1201.kbstream.ui.components.touch.PhonePullRefresh
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.rememberTouchPosterSize
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import androidx.compose.animation.core.tween
import com.kennyb1201.kbstream.ui.components.KB_ART_FADE_MS
import com.kennyb1201.kbstream.ui.components.rememberMotionMs
import com.kennyb1201.kbstream.ui.home.HomeViewModel
import com.kennyb1201.kbstream.ui.search.successorIndexAfter
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map

/**
 * How long the open effect waits between attempts while the rail it needs is
 * still being built. The phone's page carries the TV grid's own rule (see
 * CatalogGridScreen): the wait is on the rails, not on a clock.
 */
private const val CATALOG_GRID_OPEN_POLL_MS = 100L

/** How long the open effect keeps trying after the rail list stops changing. */
private const val CATALOG_GRID_OPEN_SETTLE_MS = 2_000L

/** Hard ceiling on the open wait, so a build that never settles gives up. */
private const val CATALOG_GRID_OPEN_MAX_MS = 30_000L

/** Polls allowed while the restored tile is indexed by the re-collected pager. */
private const val CATALOG_GRID_RESTORE_STEPS = 20

/**
 * The catalog grid ("Open in Grid" on a Home rail's long-press menu), for a
 * finger.
 *
 * Same screen, same data path: the activity-scoped [HomeViewModel],
 * `openCatalogInGrid` to seed the pager from the rail's already-fetched batch,
 * `closeCatalogGrid` when the page leaves, the same hidden-title filter riding
 * the paging stream, the same watched/partial badges, the same append footer,
 * and the same row menu. What changes is the surface - a `LazyVerticalGrid` with
 * finger scrolling and the touch poster/landscape cards instead of a D-pad grid
 * of focusable ones - plus everything the D-pad needed and a thumb does not:
 * per-tile focus requesters, the successor-key hand-off after Hide, the
 * verified focus landing, and the caption marquee.
 *
 * Column width is the phone's own choice (the 104dp poster / 168dp landscape
 * step Library and the browse pages use) rather than the TV's Poster Size
 * setting, which is a 10-foot measurement. The *shape* switch still comes from
 * Home: a rail drawn landscape opens a landscape grid, exactly as on TV.
 */
@Composable
fun CatalogGridScreenMobile(
    title: String,
    addonName: String,
    // The rail's real identity, carried by the route so two rails sharing a
    // catalog name under one add-on cannot open each other's grid (grid S2).
    catalogId: String? = null,
    type: String? = null,
    pinSource: String? = null,
    pinId: String? = null,
    onItemClick: (MetaPreview) -> Unit,
    onBack: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    MobileTheme {
        val header by viewModel.catalogGridHeader.collectAsStateWithLifecycle()
        val paging by viewModel.catalogGridPaging.collectAsStateWithLifecycle()
        val catalogGridEpoch by viewModel.catalogGridEpoch.collectAsStateWithLifecycle()

        // The raw half of the hidden-everything guard below: whether the pager
        // holds any title at all, whatever the filter then does with them.
        val catalogGridServed by
            viewModel.catalogGridServedItems.collectAsStateWithLifecycle()

        // A tile press leaves for a title page - a DETOUR, not an exit (see the
        // dispose effect below). Recorded by both ways into Detail, so the grid
        // keeps its loaded pages and the viewer's place for the trip back.
        var leftForDetail by remember { mutableStateOf(false) }

        // Hidden titles leave the grid the same way they leave the rails. The
        // filter rides the paging stream, so hiding a title that is already on
        // screen removes it without reloading the catalog.
        val hiddenTitleKeys = rememberHiddenTitleKeys()
        val pagedFlow = paging
        val items = remember(pagedFlow, hiddenTitleKeys) {
            pagedFlow?.map { pagingData ->
                pagingData.filter { meta ->
                    !HiddenTitles.hides(
                        hiddenTitleKeys,
                        meta.type,
                        meta.name,
                        meta.yearOrNull,
                        meta.id
                    )
                }
            }
        }?.collectAsLazyPagingItems()
        val lazyItems = items

        val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()
        val partialWatchedKeys by viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
        val tools by viewModel.catalogGridTools.collectAsStateWithLifecycle()
        val loadedCount = lazyItems?.itemCount ?: 0
        val displayItems = remember(lazyItems, loadedCount, tools, watchedKeys) {
            applyDrilldownToolsToMetas(
                items = lazyItems?.itemSnapshotList?.items.orEmpty(),
                tools = tools,
                watchedKey = { meta -> viewModel.watchedKey(meta.id, meta.type) },
                watchedKeys = watchedKeys
            )
        }

        // The shape the rail itself was drawn in, so "Open in Grid" does not
        // hand a landscape viewer a wall of posters.
        val landscape = rememberHomeLandscape()
        // The viewer's Poster Size, in this grid's own cell: 104dp used to be
        // pinned here, so Settings' size switch never reached the grid.
        val posterSize = rememberTouchPosterSize()
        val tileWidth =
            if (landscape) landscapeTileWidth(posterSize.width) else posterSize.width
        // Three poster columns in portrait, and the width buys more columns when
        // the phone is turned - see [rememberMobileGridColumns]. The tile keeps
        // its shape; only the cell is narrower.
        val columns = rememberMobileGridColumns(
            preferredTileWidth = tileWidth,
            landscape = landscape
        )

        var menuTarget by remember { mutableStateOf<MetaPreview?>(null) }
        var menuSuccessorKey by remember { mutableStateOf<String?>(null) }

        // Same open/close lifecycle as the TV grid, including the reason the
        // pop-back lives in the open effect: a fresh open composes one frame
        // with an unseeded grid, and a Back launched from that frame still
        // fires after the seed has landed.
        //
        // The wait is on the RAILS, not on a clock (grid S1): a cold restore or
        // a profile switch can still be building rails longer than the fixed
        // five seconds this used to allow, and it backed out of a grid whose
        // catalog exists. The loop keeps trying while a build is running or
        // while the rail list is still landing, and gives up once the list has
        // been still for CATALOG_GRID_OPEN_SETTLE_MS without this catalog in it
        // - or at the CATALOG_GRID_OPEN_MAX_MS ceiling.
        LaunchedEffect(title, addonName, catalogId, type, pinSource, pinId, catalogGridEpoch) {
            if (pinSource != null && pinId != null) {
                viewModel.openPinnedListInGrid(title, pinSource, pinId)
                return@LaunchedEffect
            }
            var elapsedMs = 0L
            var settledMs = 0L
            var lastRailCount = -1
            while (
                elapsedMs < CATALOG_GRID_OPEN_MAX_MS &&
                settledMs < CATALOG_GRID_OPEN_SETTLE_MS
            ) {
                viewModel.openCatalogInGrid(title, addonName, catalogId, type)
                if (viewModel.catalogGridHeader.value != null) {
                    return@LaunchedEffect
                }
                delay(CATALOG_GRID_OPEN_POLL_MS)
                elapsedMs += CATALOG_GRID_OPEN_POLL_MS

                val railCount = viewModel.rails.value.size
                if (viewModel.isLoading.value || railCount != lastRailCount) {
                    settledMs = 0L
                } else {
                    settledMs += CATALOG_GRID_OPEN_POLL_MS
                }
                lastRailCount = railCount
            }
            onBack()
        }

        val openHeader = header

        // Hoisted above the loading branch so the scroll position belongs to the
        // screen rather than to the first frame that had content - and `key`
        // scopes that saveable record to THIS catalog, as the Actor/KBFolder
        // grids do: unkeyed, opening another catalog in the same slot restored
        // the previous one's offset instead of starting at the top.
        //
        // The name pair is not the identity on its own: two rails can share a
        // title and an add-on name, which is why the route carries catalogId.
        // Keying all three puts the scroll on the same identity as the content
        // (seeded by catalogId), so a same-name replacement starts at the top
        // while reopening a catalog still restores its own offset.
        val gridState = key(title, addonName, catalogId, pinSource, pinId) {
            rememberIdleLazyGridState()
        }
        TrackScrollFrames(label = "catalog", state = gridState)

        // Leaving the grid: a trip to a title page keeps its pager and its
        // place, any other way out drops them.
        //
        // Keyed on Unit on purpose (see the TV grid): what it answers is "is
        // this screen leaving", and a route-keyed effect would also run for the
        // grid being replaced in the same slot.
        DisposableEffect(Unit) {
            onDispose {
                if (leftForDetail) {
                    // Detail is a detour. The pager and its pages stay alive
                    // (the re-open above is a no-op for the same rail), so all
                    // this owes the return is the tile the viewer was on.
                    viewModel.rememberCatalogGridScroll(gridState.firstVisibleItemIndex)
                } else {
                    // Any other departure is final: the shared state goes with
                    // it, so a grid opened later starts fresh instead of
                    // resuming a catalog the viewer has left.
                    viewModel.closeCatalogGrid()
                }
            }
        }

        // Back from a title page: put the viewer back on the tile they pressed.
        // Only the index survives the trip (the composition that held the
        // scroll state was disposed), so it is applied once the pager has
        // indexed those pages again - which, with them cached, is the first
        // pass in practice.
        var returnRestored by remember { mutableStateOf(false) }
        LaunchedEffect(title, addonName, pinSource, pinId, lazyItems) {
            if (returnRestored) return@LaunchedEffect
            val restored = viewModel.catalogGridReturnIndex()
            val restoredTileKey = viewModel.catalogGridReturnTileKey()
            val restoredFallbackKey = viewModel.catalogGridReturnFallbackKey()
            if (restored <= 0 && restoredTileKey == null) {
                returnRestored = true
                return@LaunchedEffect
            }
            val restoredItems = lazyItems ?: return@LaunchedEffect
            returnRestored = true
            var resolved = -1
            var waits = 0
            while (resolved < 0 && waits < CATALOG_GRID_RESTORE_STEPS) {
                fun findKey(key: String?): Int {
                    if (key == null) return -1
                    for (i in 0 until restoredItems.itemCount) {
                        val item = restoredItems.peek(i)
                        if (item != null && "${item.type}:${item.id}" == key) return i
                    }
                    return -1
                }
                resolved = findKey(restoredTileKey)
                if (resolved < 0) resolved = findKey(restoredFallbackKey)
                if (resolved < 0 && restoredItems.itemCount > restored && restoredTileKey == null) {
                    resolved = restored
                }
                if (resolved < 0) {
                    delay(CATALOG_GRID_OPEN_POLL_MS)
                    waits++
                }
            }
            if (resolved < 0 && restoredItems.itemCount > 0) {
                resolved = restored.coerceIn(0, restoredItems.itemCount - 1)
            }
            if (resolved >= 0 && resolved < restoredItems.itemCount) {
                if (resolved == restored) {
                    gridState.scrollToItem(restored)
                } else {
                    gridState.scrollToItem(resolved)
                }
            }
        }

        if (openHeader == null || lazyItems == null) {
            // The one loading frame (plus a possible cold-restore wait). The
            // skeleton rows are the cards' own footprint, so the page does not
            // jump when the posters land.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(KBVoid)
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    userScrollEnabled = false,
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(columns * if (landscape) 3 else 2) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(if (landscape) 16f / 9f else 2f / 3f)
                                .background(KBSurface, KBShapeCard)
                        )
                    }
                }
                // The screen's way back is here from the first frame: the
                // catalog can take a moment to seed (the open effect waits on
                // the rails, and gives up once they settle without it), and a
                // skeleton with no visible exit is exactly the dead end this
                // pass removes.
                MobileBackButton(
                    onBack = onBack,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                )
            }
            return@MobileTheme
        }

        val refreshState = lazyItems.loadState.refresh
        val appendState = lazyItems.loadState.append

        PhonePullRefresh(
            isRefreshing = refreshState is LoadState.Loading && lazyItems.itemCount > 0,
            onRefresh = {
                if (refreshState !is LoadState.Loading) lazyItems.refresh()
            },
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            // Round four F5: the next cells, decoded ahead of the fling. Keyed the
            // way this grid keys its own cells (the paging index included, because
            // a page may legitimately repeat a title), so the header and the
            // status rows above it are simply not in the map. `peek` never loads a
            // page. Portrait only: a landscape cell draws resolved TMDB art, which
            // the poster url cannot stand in for.
            val posterWarmEntries = remember(displayItems, landscape) {
                if (!landscape) {
                    displayItems.mapIndexed { index, meta ->
                        "${meta.type}:${meta.id}#$index" to meta.poster
                    }
                } else {
                    emptyList<Pair<String, String?>>()
                }
            }
            val landscapeWarmEntries = remember(displayItems, landscape) {
                if (landscape) {
                    displayItems.mapIndexed { index, meta ->
                        "${meta.type}:${meta.id}#$index" to LandscapeArtRequest(
                            id = meta.id,
                            type = meta.type,
                            addonBackdrop = meta.background
                        )
                    }
                } else {
                    emptyList<Pair<String, LandscapeArtRequest?>>()
                }
            }
            if (!landscape) {
                WarmGridAhead(
                    state = gridState,
                    entries = posterWarmEntries,
                    sizeFor = { cellWidth -> IntSize(cellWidth, (cellWidth * 3) / 2) }
                )
            } else {
                // Landscape: the tile resolves its own backdrop + clearlogo, so
                // the upcoming cells' answers are filed ahead of them (F5's
                // enrichment half). Same request shape the tile builds.
                PrefetchLandscapeAhead(
                    state = gridState,
                    entries = landscapeWarmEntries
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 14.dp,
                    bottom = 28.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .mobileScrollbar(gridState)
            ) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.padding(bottom = 2.dp)
                    ) {
                        // The screen already had onBack + a BackHandler and
                        // drew nothing; this is the drawn control, on the same
                        // pop the handler performs.
                        MobileBackButton(onBack = onBack)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = openHeader.title,
                                color = KBTextHi,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = openHeader.addonName,
                                color = KBTextLo,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }

                item(key = "tools", span = { GridItemSpan(maxLineSpan) }) {
                    DrilldownToolsBar(
                        tools = tools,
                        loadedCount = loadedCount,
                        visibleCount = displayItems.size,
                        onUpdate = viewModel::setCatalogGridTools,
                        touch = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                when {
                    refreshState is LoadState.Loading && lazyItems.itemCount == 0 -> {
                        item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                            GridStatus(
                                message = stringResource(R.string.library_loading),
                                loading = true
                            )
                        }
                    }

                    // A failed first page retries in place, through the same
                    // source, instead of sending the viewer back to Home.
                    refreshState is LoadState.Error && lazyItems.itemCount == 0 -> {
                        item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                            GridStatus(
                                message = stringResource(
                                    R.string.error_with_detail,
                                    stringResource(R.string.catalog_load_failed)
                                ),
                                action = stringResource(R.string.action_try_again),
                                onAction = { lazyItems.retry() }
                            )
                        }
                    }

                    // Every title this catalog served is hidden, so there is
                    // nothing to draw - but the branch below would say the
                    // catalog HAS nothing, which is a different fact, and it
                    // leaves the viewer with no way back from here (the same
                    // gap Home's all-hidden card and the browse pages close).
                    // Both halves are required: the served half is true on every
                    // populated catalog, and the filtered half is true whenever
                    // the hidden filter removed what was there.
                    lazyItems.itemCount == 0 && catalogGridServed -> {
                        item(key = "all_hidden", span = { GridItemSpan(maxLineSpan) }) {
                            val context = LocalContext.current
                            GridStatus(
                                message = stringResource(R.string.app_every_title_here_is_hidden),
                                action = stringResource(R.string.guide_unhide_all),
                                onAction = { HiddenTitles.unhideAll(context) }
                            )
                        }
                    }

                    lazyItems.itemCount == 0 -> {
                        item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                            GridStatus(message = stringResource(R.string.home_nothing_to_show_here))
                        }
                    }

                    displayItems.isEmpty() -> {
                        item(key = "tools_empty", span = { GridItemSpan(maxLineSpan) }) {
                            GridStatus(message = stringResource(R.string.search_no_matches_found))
                        }
                    }

                    else -> items(
                        count = displayItems.size,
                        // PagingData may legitimately repeat a title (an
                        // add-on catalog whose pages overlap), and a duplicate
                        // key throws at composition. The index keeps the key
                        // unique while leaving every non-repeated item's
                        // identity stable.
                        key = { index ->
                            val meta = displayItems[index]
                            "${meta.type}:${meta.id}#$index"
                        },
                        // One cell shape per grid: the tile follows the
                        // grid's own landscape/poster decision, not the row's
                        // data, so every cell can share a pool.
                        contentType = { "catalog-tile" }
                    ) { index ->
                        // Null while a placeholder stands in for a not-yet-loaded
                        // item; placeholders are off, so this is only the
                        // differ's brief window.
                        val meta = displayItems[index]
                        val composedBefore = remember {
                            java.util.concurrent.atomic.AtomicBoolean(false)
                        }
                        androidx.compose.runtime.SideEffect {
                            com.kennyb1201.kbstream.data.reporting.RecompositionTrace.noteItem(
                                com.kennyb1201.kbstream.data.reporting
                                    .RecompositionTrace.SURFACE_CATALOG,
                                android.os.SystemClock.elapsedRealtime(),
                                firstComposition = !composedBefore.getAndSet(true)
                            )
                        }

                        val isWatched =
                            viewModel.watchedKey(meta.id, meta.type) in watchedKeys
                        val isPartiallyWatched =
                            viewModel.watchedKey(meta.id, meta.type) in partialWatchedKeys

                        // Stable per-cell handlers (perf spec 2026-11-22, item
                        // 4 remainder), read at press time.
                        val currentOnItemClick = rememberUpdatedState(onItemClick)
                        val currentItems = rememberUpdatedState(displayItems)
                        val tileClick = remember(meta, index) {
                            {
                                val fallbackKey = successorIndexAfter(
                                    currentItems.value.size,
                                    index
                                )?.let { at ->
                                    currentItems.value.getOrNull(at)?.let { "${it.type}:${it.id}" }
                                }
                                viewModel.rememberCatalogGridTile(
                                    "${meta.type}:${meta.id}",
                                    fallbackKey
                                )
                                // A title page is a DETOUR, not an exit: see
                                // the dispose effect, which keeps the pager
                                // and the viewer's place for the trip back.
                                leftForDetail = true
                                currentOnItemClick.value(meta)
                            }
                        }
                        val tileLongClick = remember(meta, index) {
                            {
                                menuSuccessorKey = successorIndexAfter(
                                    currentItems.value.size,
                                    index
                                )?.let { at ->
                                    currentItems.value.getOrNull(at)?.let { "${it.type}:${it.id}" }
                                }
                                menuTarget = meta
                            }
                        }
                        CatalogTile(
                            meta = meta,
                            // Paging grids only fade: the cells already re-flow
                            // as pages land, and a placement animation on top
                            // of that reads as the grid fighting itself.
                            modifier = Modifier.animateItem(
                                // A fade is a first-sight greeting, and the
                                // viewer is watching for the page that lands
                                // during a fling. Fading a screenful of tiles
                                // while the grid is moving puts a per-frame alpha
                                // animation on top of their first composition and
                                // their first decode - so the fade is kept for a
                                // grid at rest and skipped while it scrolls.
                                fadeInSpec = if (gridState.isScrollInProgress) {
                                    null
                                } else {
                                    tween(rememberMotionMs(KB_ART_FADE_MS))
                                }
                            ),
                            landscape = landscape,
                            isWatched = isWatched,
                            isPartiallyWatched = isPartiallyWatched,
                            onClick = tileClick,
                            onLongClick = tileLongClick,
                            onMarkWatched = { viewModel.markAsWatched(meta) },
                            onMarkUnwatched = { viewModel.markUnwatched(meta) }
                        )
                    }
                }

                if (appendState is LoadState.Loading) {
                    item(key = "footer", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            com.kennyb1201.kbstream.ui.components.KBSpinner(
                                modifier = Modifier,
                                size = 22.dp
                            )
                        }
                    }
                } else if (appendState is LoadState.Error) {
                    // A failed append leaves the loaded rows on screen, so the
                    // retry is a footer row rather than the full-page card.
                    item(key = "footer", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 14.dp)
                                .clickable { lazyItems.retry() },
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = stringResource(R.string.home_couldnt_load_more_tap_to_retry),
                                style = MaterialTheme.typography.labelMedium,
                                color = KBTextLo,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            val appendEnded = appendState.endOfPaginationReached
            InfiniteScrollGridEffect(
                gridState = gridState,
                itemCount = displayItems.size,
                hasMore = !appendEnded,
                isLoadingMore = appendState is LoadState.Loading,
                onLoadMore = {
                    if (lazyItems.itemCount > 0) {
                        lazyItems[lazyItems.itemCount - 1]
                    }
                }
            )
            LaunchedEffect(
                displayItems.isEmpty(),
                appendEnded,
                appendState is LoadState.Loading,
                lazyItems.itemCount
            ) {
                if (
                    displayItems.isEmpty() &&
                    !appendEnded &&
                    appendState !is LoadState.Loading &&
                    lazyItems.itemCount > 0
                ) {
                    lazyItems[lazyItems.itemCount - 1]
                }
            }

            // The same sheet every other poster surface raises, with the same
            // rows the TV grid's menu holds. Hiding a title removes its tile;
            // there is no focus to hand on afterwards.
            menuTarget?.let { target ->
                val isWatched =
                    viewModel.watchedKey(target.id, target.type) in watchedKeys
                val isPartiallyWatched = !isWatched &&
                    viewModel.watchedKey(target.id, target.type) in partialWatchedKeys
                val watchedActions = if (isPartiallyWatched) {
                    listOf(
                        PosterContextAction(
                            label = watchedMenuLabel(
                                isWatched = false,
                                mediaType = target.type
                            ),
                            description = watchedMenuDescription(
                                isWatched = false,
                                mediaType = target.type
                            )
                        ) {
                            viewModel.markAsWatched(target)
                            menuTarget = null
                        },
                        PosterContextAction(
                            label = watchedMenuLabel(
                                isWatched = true,
                                mediaType = target.type
                            ),
                            description = watchedMenuDescription(
                                isWatched = true,
                                mediaType = target.type
                            )
                        ) {
                            viewModel.markUnwatched(target)
                            menuTarget = null
                        }
                    )
                } else {
                    listOf(
                        PosterContextAction(
                            label = watchedMenuLabel(
                                isWatched = isWatched,
                                mediaType = target.type
                            ),
                            description = watchedMenuDescription(
                                isWatched = isWatched,
                                mediaType = target.type
                            )
                        ) {
                            if (isWatched) {
                                viewModel.markUnwatched(target)
                            } else {
                                viewModel.markAsWatched(target)
                            }
                            menuTarget = null
                        }
                    )
                }
                // A grid item's id is "tmdb:123" on a TMDB-sourced catalog and
                // "tt12345" on an add-on one.
                val gridIds = LibraryIds.split(target.id)
                // For the trailer row; the file's other LocalContext is inside
                // the empty-state branch, which is not this path.
                val context = LocalContext.current

                PosterContextMenu(
                    title = target.name,
                    subtitle = listOfNotNull(
                        target.yearOrNull?.toString(),
                        if (target.type.trim().lowercase() in setOf("tv", "series")) {
                            stringResource(R.string.media_type_series)
                        } else {
                            stringResource(R.string.media_type_movie)
                        }
                    ).joinToString(" · "),
                    libraryTarget = LibraryAddTarget(
                        mediaType = target.type,
                        imdbId = gridIds.imdbId,
                        tmdbId = gridIds.tmdbId,
                        title = target.name,
                        year = target.yearOrNull,
                        posterUrl = target.poster
                    ),
                    hideTarget = hideTarget(
                        target.name,
                        target.type,
                        target.poster,
                        listOf(target.id),
                        year = target.yearOrNull
                    ),
                    actions = listOf(
                        PosterContextAction(
                            menuId = PosterMenuActionId.GO_TO_DETAILS,
                            label = stringResource(R.string.action_go_to_details),
                            description = stringResource(R.string.action_open_detail_page)
                        ) {
                            viewModel.rememberCatalogGridTile(
                                "${target.type}:${target.id}",
                                menuSuccessorKey
                            )
                            menuTarget = null
                            // Same detour the tile press records (see the
                            // dispose effect): this is the other way into
                            // Detail.
                            leftForDetail = true
                            onItemClick(target)
                        },
                        trailerMenuAction(
                            context = context,
                            tmdbId = gridIds.tmdbId,
                            type = target.type,
                            imdbId = gridIds.imdbId,
                            titleName = target.name,
                            onDismissFirst = { menuTarget = null }
                        )
                    ) + watchedActions,
                    onDismiss = { menuTarget = null }
                )
            }
        }
    }
}

/**
 * One catalog poster: the touch card in the shape the rail was drawn in, with
 * the caption block's title, year and rating under it.
 */
@Composable
private fun CatalogTile(
    meta: MetaPreview,
    landscape: Boolean,
    isWatched: Boolean,
    isPartiallyWatched: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    onMarkWatched: (() -> Unit)? = null,
    onMarkUnwatched: (() -> Unit)? = null
) {
    val metaIds = LibraryIds.split(meta.id)
    val menuActions = com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions(
        title = meta.name,
        imdbId = metaIds.imdbId,
        tmdbId = metaIds.tmdbId,
        mediaType = meta.type,
        year = meta.releaseInfo?.take(4)?.toIntOrNull(),
        posterUrl = meta.poster,
        watched = isWatched,
        partiallyWatched = isPartiallyWatched,
        onClick = onClick,
        onPlayManually = {
            ManualSourceSelection.request()
            onClick()
        },
        onPlayFromBeginning = {
            PlayFromBeginningSelection.request(
                meta.type,
                listOfNotNull(meta.id, metaIds.imdbId, metaIds.tmdbId?.toString())
            )
            onClick()
        },
        onMarkWatched = onMarkWatched,
        onMarkUnwatched = onMarkUnwatched
    )
    Column(modifier = modifier.fillMaxWidth()) {
        // The shared touch tile: it takes the grid cell's width and sets the
        // height, so a landscape cell is a real 16:9 card rather than a poster
        // box with a backdrop cropped into it - and it resolves the same
        // backdrop + clearlogo the rails do, which is why the corner mark is
        // there at all. [landscape] comes from the shape the rail was drawn in,
        // so the grid cannot disagree with the row it was opened from.
        TouchGlobalPosterTile(
            posterUrl = meta.poster,
            contentDescription = posterCardLabel(
                title = meta.name,
                year = meta.releaseInfo?.take(4),
                watched = isWatched,
                partiallyWatched = isPartiallyWatched
            ),
            isWatched = isWatched,
            isPartiallyWatched = isPartiallyWatched,
            onClick = onClick,
            onLongClick = onLongClick,
            semanticsActions = menuActions,
            backdropUrl = meta.background,
            artId = meta.id,
            artType = meta.type,
            landscape = landscape,
            modifier = Modifier.fillMaxWidth()
        )

        // The shared caption block, so Settings' title/year/rating toggles
        // reach this grid like every other poster surface. The score is the
        // add-on's IMDb one where there is one, else the TMDB score the app's
        // own rails carry.
        TouchPosterCaptions(
            title = meta.name,
            year = meta.yearOrNull?.toString(),
            rating = meta.imdbRating?.toDoubleOrNull() ?: meta.tmdbRating,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

/** A full-span status line, with an optional action under it. */
@Composable
private fun GridStatus(
    message: String,
    loading: Boolean = false,
    action: String? = null,
    onAction: (() -> Unit)? = null
) {
    KBStatusMessage(
        message = message,
        loading = loading,
        icon = com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_EMPTY,
        onRetry = if (action != null && onAction != null) onAction else null,
        actionLabel = action ?: stringResource(R.string.action_retry),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp)
    )
}
