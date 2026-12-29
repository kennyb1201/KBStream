package com.kennyb1201.kbstream.ui.library

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import com.kennyb1201.kbstream.ui.components.rememberSettledGlow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.LibraryHomeRailPin
import com.kennyb1201.kbstream.data.library.LibraryHomeRails
import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.LibraryList
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.library.ListControlWording
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import com.kennyb1201.kbstream.data.library.controlAttribution
import com.kennyb1201.kbstream.data.library.controlSummary
import com.kennyb1201.kbstream.data.library.libraryHomeRailIdSpellings
import com.kennyb1201.kbstream.data.library.libraryHomeRailPinFor
import com.kennyb1201.kbstream.data.library.libraryListRowKey
import com.kennyb1201.kbstream.data.library.pinsNamingList
import com.kennyb1201.kbstream.data.library.sameListAs
import androidx.activity.compose.BackHandler
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.reporting.UiFrameTrace
import com.kennyb1201.kbstream.ui.home.GlideAxis
import com.kennyb1201.kbstream.ui.home.HomeScreensaver
import com.kennyb1201.kbstream.ui.home.rememberHoldToGlide
import com.kennyb1201.kbstream.ui.screensaver.browseScreensaverPool
import com.kennyb1201.kbstream.ui.screensaver.rememberScreensaver
import com.kennyb1201.kbstream.ui.screensaver.screensaverBrowseSlides
import com.kennyb1201.kbstream.ui.screensaver.screensaverTitleType
import com.kennyb1201.kbstream.ui.screensaver.screensaverWarmBrowseTitles
import com.kennyb1201.kbstream.ui.search.TitleTypeFilter
import com.kennyb1201.kbstream.data.simkl.simklItemUrl
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.RailRow
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBPageTitle
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_EMPTY
import com.kennyb1201.kbstream.ui.components.PosterCaptions
import com.kennyb1201.kbstream.ui.components.TrackFocusSteps
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import com.kennyb1201.kbstream.ui.components.LandscapeArtRequest
import com.kennyb1201.kbstream.ui.components.PrefetchLandscapeAhead
import com.kennyb1201.kbstream.ui.components.WarmGridAhead
import com.kennyb1201.kbstream.ui.components.heroSourceElement
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_DELAY_MS
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_FOCUS_STEPS
import com.kennyb1201.kbstream.ui.browse.FocusLandingOutcome
import com.kennyb1201.kbstream.ui.browse.BrowseReturnFocus
import com.kennyb1201.kbstream.ui.browse.BrowseReturnTarget
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.browse.landFocusOnDetailed
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyGridState
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.history.HistoryNavigation
import com.kennyb1201.kbstream.ui.components.rememberLongPressModifier
import com.kennyb1201.kbstream.ui.components.GlobalPosterCard
import com.kennyb1201.kbstream.ui.components.isSeriesType
import com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions
import com.kennyb1201.kbstream.ui.components.rememberPosterSize
import com.kennyb1201.kbstream.ui.search.successorIndexAfter
import com.kennyb1201.kbstream.ui.components.rememberPosterTileWidth
import com.kennyb1201.kbstream.ui.mobile.LibraryScreenMobile
import com.kennyb1201.kbstream.ui.sports.SportsCardBringIntoViewSpec
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBFocusBorder
import com.kennyb1201.kbstream.ui.theme.KBFocusChip
import com.kennyb1201.kbstream.ui.theme.KBFocusGlowSmall
import com.kennyb1201.kbstream.ui.theme.KBFocusPressed
import com.kennyb1201.kbstream.ui.theme.KBFocusRow
import com.kennyb1201.kbstream.ui.theme.KBFocusRowInset
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSelectedFill
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBPlateSurface
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBSelectedBorder
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The Library's own page key, the only place it is spelled out (see
 * [BrowseReturnFocus]). One Library screen whatever filter it shows: the filter
 * is ViewModel state, so backing out of Detail comes back to the filter the
 * viewer left, and the recorded position is a position in that filter's grid.
 */
internal const val LIBRARY_BROWSE_SCREEN_KEY = "library"

/**
 * The TV Library strip's chip-level addressing, held apart from the screen so
 * the D-pad walk test can drive the same landing helpers the screen uses.
 *
 * Each row's landing chip is its selected chip (or the first chip when the
 * selection is not in the row); the row itself is only a focusGroup +
 * focusRestorer. Scrolling the LazyRow before the retried request makes a chip
 * outside the composed window real without ever falling back to a row group.
 */
internal class LibraryStripFocus(
    val stripState: LazyListState,
    val typeState: LazyListState,
    val sortState: LazyListState,
    val filterRequester: FocusRequester,
    val typeRequester: FocusRequester,
    val sortRequester: FocusRequester
) {
    private suspend fun landOnChip(
        rowState: LazyListState,
        index: Int,
        requester: FocusRequester
    ): FocusLandingOutcome {
        if (index >= 0) {
            val visible = rowState.layoutInfo.visibleItemsInfo.any { it.index == index }
            if (!visible) runCatching { rowState.scrollToItem(index) }
        }
        return landFocusOnDetailed(requester)
    }

    suspend fun landOnFilterChip(filter: LibraryFilter): FocusLandingOutcome {
        val index = LibraryFilter.entries.indexOf(filter)
        return landOnChip(stripState, index, filterRequester)
    }

    suspend fun landOnTypeChip(typeFilter: TitleTypeFilter): FocusLandingOutcome {
        val index = TitleTypeFilter.entries.indexOf(typeFilter).takeIf { it >= 0 } ?: 0
        return landOnChip(typeState, index, typeRequester)
    }

    suspend fun landOnSortChip(sort: LibrarySort): FocusLandingOutcome {
        val index = LibrarySort.entries.indexOf(sort).takeIf { it >= 0 } ?: 0
        return landOnChip(sortState, index, sortRequester)
    }
}

/**
 * The painted TV Library strip: filter row, optional type row, sort row.
 *
 * Painted order is the chain order: Down on filter enters type (or the pane
 * on CALENDAR, which paints no sort row), Down on type enters sort, Up
 * reverses it, and Down from sort is handed to the host (which addresses the
 * grid first visible card or the Calendar/Lists pane landing node). Every
 * vertical press is consumed here so
 * a retrying landing never falls through to geometric search or the root
 * restorer. Chip visuals are [LibraryFilterChip]'s, unchanged; each chip also
 * carries a stable test tag for the D-pad walk test.
 */
@Composable
internal fun LibraryFocusStrip(
    state: LibraryUiState,
    focus: LibraryStripFocus,
    onSetFilter: (LibraryFilter) -> Unit,
    onToggleHideWatched: () -> Unit,
    onSetTypeFilter: (TitleTypeFilter) -> Unit,
    onSetSort: (LibrarySort) -> Unit,
    onSortDown: () -> Unit,
    focusObservation: LibraryFocusObservation? = null,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val stripState = focus.stripState
    val typeState = focus.typeState
    val sortState = focus.sortState
    val typeLandingIndex = TitleTypeFilter.entries.indexOf(state.typeFilter)
        .takeIf { it >= 0 } ?: 0
    val sortLandingIndex = LibrarySort.entries.indexOf(state.sort)
        .takeIf { it >= 0 } ?: 0

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
    ) {
        // Filter segment: its own floating pill container. stripState keeps
        // the same index math as before, so entry/return landing on the
        // selected filter still scrolls the right chip into view.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(KBShapePill)
                .background(KBPillSurface)
                .border(1.dp, KBHairline, KBShapePill)
        ) {
            RailRow(
                state = stripState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusGroup()
                    .focusRestorer()
                    // Painted chain filter -> type (CALENDAR: -> day). The
                    // press is consumed whether the landing chip is attached
                    // now or still being retried.
                    .onPreviewKeyEvent { event ->
                        if (
                            event.type == KeyEventType.KeyDown &&
                            event.key == Key.DirectionDown
                        ) {
                            if (state.filter == LibraryFilter.CALENDAR) {
                                onSortDown()
                            } else {
                                scope.launch { focus.landOnTypeChip(state.typeFilter) }
                            }
                            true
                        } else {
                            false
                        }
                    }
            ) {
                items(LibraryFilter.entries, key = { "filter_${it.name}" }) { filter ->
                    LibraryFilterChip(
                        label = filter.label,
                        selected = state.filter == filter,
                        onClick = { onSetFilter(filter) },
                        modifier = Modifier
                            .then(
                                if (filter == state.filter) {
                                    Modifier.focusRequester(focus.filterRequester)
                                } else {
                                    Modifier
                                }
                            )
                            .testTag("library-filter-${filter.name}")
                    )
                }

                // UNWATCHED toggle applies to grids, not CALENDAR. Never a
                // landing chip.
                if (state.filter != LibraryFilter.CALENDAR) {
                    item(key = "unwatched") {
                        LibraryFilterChip(
                            label = if (state.hideWatched) {
                                stringResource(R.string.library_watched_hidden)
                            } else {
                                stringResource(R.string.library_unwatched)
                            },
                            selected = state.hideWatched,
                            onClick = onToggleHideWatched,
                            modifier = Modifier.testTag("library-filter-UNWATCHED")
                        )
                    }
                }
            }
        }

        // Type segment: hidden on CALENDAR, which has no title grid to narrow.
        if (state.filter != LibraryFilter.CALENDAR) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(KBShapePill)
                    .background(KBPillSurface)
                    .border(1.dp, KBHairline, KBShapePill)
            ) {
                RailRow(
                    state = typeState,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusGroup()
                        .focusRestorer()
                        // Up -> filter, Down -> sort. Both consume the press
                        // even while their landing chip retries.
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) {
                                false
                            } else {
                                when (event.key) {
                                    Key.DirectionUp -> {
                                        scope.launch { focus.landOnFilterChip(state.filter) }
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        scope.launch { focus.landOnSortChip(state.sort) }
                                        true
                                    }
                                    else -> false
                                }
                            }
                        }
                ) {
                    itemsIndexed(
                        TitleTypeFilter.entries,
                        key = { _, type -> "type_${type.name.lowercase()}" }
                    ) { index, type ->
                        LibraryFilterChip(
                            label = libraryTypeFilterLabelLocalized(type),
                            selected = state.typeFilter == type,
                            onClick = { onSetTypeFilter(type) },
                            modifier = Modifier
                                .then(
                                    if (index == typeLandingIndex) {
                                        Modifier.focusRequester(focus.typeRequester)
                                    } else {
                                        Modifier
                                    }
                                )
                                .testTag("library-type-${type.name}")
                        )
                    }
                }
            }
        }

        // Sort segment: each sort chip is a TWO-state control whose selected
        // chip carries the direction glyph. CALENDAR has its own order and
        // paints no sort control (Batch A5).
        if (state.filter != LibraryFilter.CALENDAR) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(KBShapePill)
                .background(KBPillSurface)
                .border(1.dp, KBHairline, KBShapePill)
        ) {
            RailRow(
                state = sortState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusGroup()
                    .focusRestorer()
                    // Up -> type (CALENDAR: -> filter); Down -> the host's
                    // explicit grid/pane landing. Every press is consumed,
                    // including an empty grid's Down, which therefore stays on
                    // this chip rather than falling through to search.
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) {
                            false
                        } else {
                            when (event.key) {
                                Key.DirectionUp -> {
                                    if (state.filter == LibraryFilter.CALENDAR) {
                                        scope.launch { focus.landOnFilterChip(state.filter) }
                                    } else {
                                        scope.launch { focus.landOnTypeChip(state.typeFilter) }
                                    }
                                    true
                                }
                                Key.DirectionDown -> {
                                    onSortDown()
                                    true
                                }
                                else -> false
                            }
                        }
                    }
            ) {
                itemsIndexed(
                    LibrarySort.entries,
                    key = { _, sort -> "sort_${sort.name}" }
                ) { index, sort ->
                    val selected = state.sort == sort
                    LibraryFilterChip(
                        label = if (selected) {
                            stringResource(
                                R.string.settings_status_with_result,
                                sort.label,
                                if (state.sortAscending) "▲" else "▼"
                            )
                        } else {
                            sort.label
                        },
                        selected = selected,
                        onClick = { onSetSort(sort) },
                        modifier = Modifier
                            .then(
                                if (index == sortLandingIndex) {
                                    Modifier.focusRequester(focus.sortRequester)
                                } else {
                                    Modifier
                                }
                            )
                            .testTag("library-sort-${sort.name}")
                            .onFocusChanged {
                                focusObservation?.onSortFocus(sort, it.isFocused)
                            }
                    )
                }
            }
        }
        }
    }
}

/**
 * Library tab: the user's personal lists and watchlists in one screen —
 * the local profile "My List", the Simkl Plan-to-Watch list, the MDBList
 * watchlist, and MDBList personal lists. Rows carry a source tag so it's
 * always clear which tracker an entry lives on.
 */
@Composable
fun LibraryScreen(
    onItemClick: (mediaType: String, id: String) -> Unit,
    onOpenHistory: (() -> Unit)? = null,
    viewModel: LibraryViewModel =
        hiltViewModel()
) {
    // The phone entry: the same ViewModel, callbacks and filter/sort state,
    // laid out for touch. One branch; the TV page below is unchanged (see
    // LibraryScreenMobile).
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        LibraryScreenMobile(
            onItemClick = onItemClick,
            onOpenHistory = onOpenHistory,
            viewModel = viewModel
        )
        return
    }

    val stateRaw by viewModel.uiState.collectAsStateWithLifecycle()
    val hiddenTitleKeys = rememberHiddenTitleKeys()
    val actions = remember(viewModel, onItemClick) {
        object : LibraryHostActions {
            override fun onItemClick(mediaType: String, id: String) {
                onItemClick(mediaType, id)
            }

            override fun setFilter(filter: LibraryFilter) = viewModel.setFilter(filter)
            override fun toggleHideWatched() = viewModel.toggleHideWatched()
            override fun setTypeFilter(filter: TitleTypeFilter) = viewModel.setTypeFilter(filter)
            override fun setSort(sort: LibrarySort) = viewModel.setSort(sort)
            override fun selectList(list: LibraryList?) = viewModel.selectList(list)
            override fun createList(source: LibrarySource, name: String) =
                viewModel.createList(source, name)
            override fun importTvdbList(listId: Int) = viewModel.importTvdbList(listId)
            override fun removeItem(item: LibraryItem) = viewModel.removeItem(item)
            override fun setWatched(item: LibraryItem, watched: Boolean) =
                viewModel.setWatched(item, watched)
            override fun clearListActionMessage() = viewModel.clearListActionMessage()
            override fun renameList(list: LibraryList, name: String) =
                viewModel.renameList(list, name)
            override fun deleteLocalList(listId: Int) = viewModel.deleteLocalList(listId)
            override fun deleteRemoteList(list: LibraryList) = viewModel.deleteRemoteList(list)
            override fun refresh() = viewModel.refresh()
            override fun openHistory() {
                onOpenHistory?.invoke()
            }
        }
    }
    LibraryScreenContent(
        stateRaw = stateRaw,
        hiddenTitleKeys = hiddenTitleKeys,
        actions = actions
    )
}

/**
 * Batch H4: the Watched/History shelf. Lists completed + in-progress history
 * titles in one horizontal rail, with a History door that restores D-pad focus
 * when the History screen returns.
 */
@Composable
private fun LibraryHistoryShelf(
    items: List<LibraryItem>,
    watchedKeys: Set<String>,
    partiallyWatchedKeys: Set<String>,
    openHistory: () -> Unit,
    onItemClick: (String, String) -> Unit
) {
    val historyDoorFocus = remember { FocusRequester() }
    LaunchedEffect(HistoryNavigation.pendingReturnFocus) {
        if (HistoryNavigation.pendingReturnFocus == "library") {
            runCatching { historyDoorFocus.requestFocus() }
            HistoryNavigation.pendingReturnFocus = null
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.history_shelf_title),
                style = MaterialTheme.typography.titleSmall,
                color = KBTextHi,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.history_open),
                style = MaterialTheme.typography.labelMedium,
                color = KBAccentText,
                modifier = Modifier
                    .focusRequester(historyDoorFocus)
                    .clickable(onClick = openHistory)
                    .padding(vertical = 4.dp, horizontal = 6.dp)
            )
        }
        if (items.isEmpty()) {
            Text(
                text = stringResource(R.string.history_shelf_empty),
                style = MaterialTheme.typography.labelSmall,
                color = KBTextLo,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items.forEach { item ->
                    val id = item.navigationId ?: return@forEach
                    val isWatched = item.watchedKeyCandidates().any { it in watchedKeys }
                    val isPartial = item.watchedKeyCandidates().any { it in partiallyWatchedKeys }
                    Column(
                        modifier = Modifier
                            .width(104.dp)
                            .clickable { onItemClick(item.mediaType, id) }
                            .padding(2.dp)
                    ) {
                        Text(
                            text = item.title,
                            color = KBTextHi,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                isWatched -> "✓"
                                isPartial -> "▶"
                                else -> ""
                            },
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

/**
 * The TV Library host's actions. Production binds them to [LibraryViewModel];
 * the production-host walk binds them to test state.
 */
internal interface LibraryHostActions {
    fun onItemClick(mediaType: String, id: String) {}
    fun setFilter(filter: LibraryFilter) {}
    fun toggleHideWatched() {}
    fun setTypeFilter(filter: TitleTypeFilter) {}
    fun setSort(sort: LibrarySort) {}
    fun selectList(list: LibraryList?) {}
    fun createList(source: LibrarySource, name: String) {}
    fun importTvdbList(listId: Int) {}
    fun removeItem(item: LibraryItem) {}
    fun setWatched(item: LibraryItem, watched: Boolean) {}
    fun clearListActionMessage() {}
    fun renameList(list: LibraryList, name: String) {}
    fun deleteLocalList(listId: Int) {}
    fun deleteRemoteList(list: LibraryList) {}
    fun refresh() {}
    fun openHistory() {}
}

/**
 * The calendar pane slot in the production host. Production renders
 * [LibraryCalendarPane]; the production-host walk injects the same pane body
 * with seeded state instead of its Hilt ViewModel.
 */
internal data class LibraryCalendarHostSlot(
    val modifier: Modifier,
    val takeInitialFocus: Boolean,
    val focusRequestSignal: Int,
    val sort: LibrarySort,
    val focusObservation: LibraryFocusObservation,
    val sortRequester: FocusRequester,
    val landingGeneration: () -> Int,
    val onUpToSort: () -> Unit,
    val returnTarget: BrowseReturnTarget? = null,
    val onReturnHandled: ((Boolean) -> Unit)? = null
)

/**
 * The production TV Library host: root restorer + screensaver preview handler,
 * header, strip, weighted pane, entry landing and overlays.
 */
@Composable
internal fun LibraryScreenContent(
    stateRaw: LibraryUiState,
    hiddenTitleKeys: Set<String>,
    actions: LibraryHostActions,
    calendarPane: (@Composable (LibraryCalendarHostSlot) -> Unit)? = null
) {
    val context = LocalContext.current
    val onItemClick: (String, String) -> Unit = { mediaType, id ->
        actions.onItemClick(mediaType, id)
    }
    // A hidden title leaves My List, the merged All list and every
    // personal list at once. Filtered here rather than in the store so
    // the rows the user is looking at update on the spot.
    fun hiddenItem(item: LibraryItem): Boolean =
        HiddenTitles.hides(
            hiddenTitleKeys,
            item.mediaType,
            item.title,
            item.year,
            item.imdbId,
            item.tmdbId?.toString()
        )
    // Set only by the Home Upcoming header's shortcut (see
    // [LibraryCalendarEntry]): the Calendar pane then takes the D-pad instead of
    // the chip. Any chip press clears it, so an ordinary visit never does.
    var calendarTakeFocus by remember { mutableStateOf(false) }
    // Explicit hand-offs from the sort row into the panes that are not a
    // title grid: the Calendar pane lands on its selected day, the Lists pane
    // on its selected/first rail row. Signals advance only on a sort Down.
    var calendarFocusSignal by remember { mutableIntStateOf(0) }
    var listsFocusSignal by remember { mutableIntStateOf(0) }
    // C4: set on the first directional press while the entry landing is still
    // retrying, so entry assistance can never steal focus back from a viewer
    // who is already navigating.
    var viewerNavigatedDuringEntry by remember { mutableStateOf(false) }

    val state = remember(stateRaw, hiddenTitleKeys) {
        // Nothing hidden is the common case. Four filterNot passes still copy
        // every list and produce a new UI state, which invalidated the grid on
        // every enrichment/poster publish even though nothing was removed.
        if (hiddenTitleKeys.isEmpty()) {
            stateRaw
        } else {
            val filtered = stateRaw.copy(
                localItems = stateRaw.localItems.filterNot(::hiddenItem),
                allItems = stateRaw.allItems.filterNot(::hiddenItem),
                watchlistItems =
                    stateRaw.watchlistItems.filterNot(::hiddenItem),
                selectedListItems =
                    stateRaw.selectedListItems.filterNot(::hiddenItem),
                historyShelfItems =
                    stateRaw.historyShelfItems.filterNot(::hiddenItem)
            )
            filtered.copy(
                lists = libraryListsWithCounts(
                    lists = filtered.lists,
                    selectedList = filtered.selectedList,
                    selectedListItems = filtered.selectedListItems,
                    watchlistItems = filtered.watchlistItems,
                    allItems = filtered.allItems
                )
            )
        }
    }

    val topFocusRequester = remember { FocusRequester() }
    // C1: all three segment row states hoisted beside each other, same
    // lifetime, so a CALENDAR toggle cannot shift slot/state identity under
    // the sort row (it used to be an inline rememberLazyListState after the
    // conditional type segment).
    val stripState = rememberLazyListState()
    val typeState = rememberLazyListState()
    val sortState = rememberLazyListState()
    // C2: each segmented row is a focus-group boundary of its own, and the
    // addressable node is a CHIP, not the row group. The filter row's landing
    // chip is its selected chip (topFocusRequester below); the type and sort
    // rows carry one landing requester each on their selected (or first) chip.
    // A group is not an address - the row modifiers keep focusGroup +
    // focusRestorer for restore semantics, with no row-level requester.
    val typeLandingRequester = remember { FocusRequester() }
    val sortLandingRequester = remember { FocusRequester() }
    val focusObservation = remember { LibraryFocusObservation() }
    val focusManager = LocalFocusManager.current
    var focusLandingGeneration by remember { mutableIntStateOf(0) }
    val latestState = rememberUpdatedState(state)
    LaunchedEffect(state.filter, state.typeFilter, state.sort) {
        focusLandingGeneration++
    }
    val scope = rememberCoroutineScope()
    val stripFocus = remember(
        stripState,
        typeState,
        sortState,
        topFocusRequester,
        typeLandingRequester,
        sortLandingRequester
    ) {
        LibraryStripFocus(
            stripState = stripState,
            typeState = typeState,
            sortState = sortState,
            filterRequester = topFocusRequester,
            typeRequester = typeLandingRequester,
            sortRequester = sortLandingRequester
        )
    }

    // The grid state and the return record, both owned here rather than inside
    // the grid: a Back out of Detail disposes THIS composable and everything in
    // it, so the state a return has to land in cannot live below this point.
    // (See [BrowseReturnFocus].)
    // Keyed on the filter AND the open personal list: switching filters is a
    // new list, and a scroll offset from the one before it means nothing in
    // this one. The selected list is the second half of that identity - the
    // LISTS filter shows ONE list's rows, so opening list B kept list A's
    // offset and B opened scrolled mid-list (or clamped to its end, when B was
    // shorter). Mobile never had this: its lists view is a different layout,
    // keyed on the filter alone. A return reads the same filter (and list) it
    // recorded under, so its own state is the one it scrolls (see
    // [BrowseReturnFocus]).
    val gridState = key(state.filter, state.selectedList?.id) { rememberIdleLazyGridState() }
    var returnTarget by remember {
        mutableStateOf<BrowseReturnTarget?>(null)
    }
    val returnFocusRequester = remember { FocusRequester() }

    /**
     * The Library's entry landing: put the D-pad on the SELECTED filter chip,
     * and keep asking until it is actually there.
     *
     * This was the app's last bare one-shot entry ask, and its target makes the
     * miss likely rather than rare: the chip strip is a `LazyRow`, the selected
     * filter lives in the activity-scoped ViewModel, so re-entering Library on
     * WATCHLIST or LISTS could ask a chip that was outside the row's composed
     * window. An unattached requester answers false, once, with no retry and the
     * answer discarded, and nothing else on this screen re-asked - so the page
     * opened with nothing focused. Scrolling the strip to that chip first makes
     * the node real, and [landFocusOn] covers the frames between the scroll and
     * the attach. The same rule is used by the return's last resort above.
     */
    suspend fun landOnSelectedChip() {
        viewerNavigatedDuringEntry = false
        val index = LibraryFilter.entries.indexOf(state.filter)
        if (index >= 0) {
            runCatching { stripState.scrollToItem(index) }
        }
        // C4: cancel the retry loop the moment any direction is pressed.
        landFocusOn(topFocusRequester) { viewerNavigatedDuringEntry }
    }

    fun moveToSortChip() {
        val filter = state.filter
        val sort = state.sort
        val items = libraryGridRows(state).size
        val token = ++focusLandingGeneration
        val context = LibraryFocusPressContext(
            event = "up-to-sort",
            filter = filter,
            sort = sort,
            items = items,
            cancelled = { focusLandingGeneration != token }
        )
        val observedLabel = {
            if (focusObservation.focusedSort == sort) "sort" else "none"
        }
        scope.launch {
            landLibraryObserved(
                context = context,
                observedLabel = observedLabel,
                detachedReason = "target-detached",
                resolve = {
                    val index = LibrarySort.entries.indexOf(sort)
                    LibraryLandingTarget(
                        traceTarget = "sort:${sort.name}",
                        index = index,
                        request = {
                            runCatching { sortLandingRequester.requestFocus() }
                                .getOrDefault(false)
                        },
                        isObserved = {
                            focusObservation.focusedSort == sort &&
                                focusObservation.focusedSort != null
                        }
                    )
                }
            )
        }
    }
    // What the grid reports when it has finished with the record: the place is
    // spent either way, and a return this page could not put back (the poster
    // was removed while Detail was open) still owes the viewer a focus target,
    // which is the strip's first chip the ordinary open uses.
    val onReturnHandled: (Boolean) -> Unit = { landed ->
        returnTarget = null
        if (!landed) {
            // The same landing the ordinary open uses, not a bare ask: this is
            // the last-resort hand-back, and the chip it aims at can be outside
            // the strip's composed window exactly as it can on entry (see the
            // landing below).
            scope.launch {
                landOnSelectedChip()
            }
        }
    }

    // The row whose long-press menu is open (null = no menu). A long press
    // opens this menu instead of removing straight away, so removal is an
    // explicit choice rather than an accidental one.
    var menuItem by remember { mutableStateOf<LibraryItem?>(null) }

    // Where the open menu's card is, so closing it puts the D-pad back where
    // the viewer was. Every other screen stashes the pressed card's requester
    // and restores it; the Library closed onto whatever the framework picked
    // next, which is the sort/filter strip. One requester per title, keyed the
    // way the grid keys its cells, because the row being REMOVED is the one
    // requester that must not be used: its successor is named by key before
    // the removal happens (see [successorIndexAfter]).
    val cardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var menuFocusKey by remember { mutableStateOf<String?>(null) }
    var menuSuccessorKey by remember { mutableStateOf<String?>(null) }
    var restoreFocusSignal by remember { mutableStateOf(0) }

    // Closing the menu owes the D-pad a landing: on the card that was pressed
    // for a plain dismiss, on the card that takes its place after a removal.
    fun closeMenu(restoreKey: String?) {
        menuItem = null
        menuFocusKey = restoreKey
        restoreFocusSignal++
    }

    LaunchedEffect(restoreFocusSignal) {
        if (restoreFocusSignal == 0) return@LaunchedEffect
        val key = menuFocusKey
        menuFocusKey = null
        landFocusOn(key?.let { cardFocusRequesters[it] })
    }

    // The list whose long-press menu is open (null = no menu). The rail's long
    // press used to open straight onto a delete for a local list and do nothing
    // at all for the others; both are wrong now that a list can be renamed here
    // and deleted from the service that holds it, so the press opens a choice.
    var listMenu by remember { mutableStateOf<LibraryList?>(null) }
    // Bumped whenever a list is put on Home or taken off it, so the rail's own
    // "ON HOME" marker and the dialog's label re-read the pinned set without
    // waiting for a refresh of the lists themselves (which does not change).
    var homeRailRevision by remember { mutableIntStateOf(0) }
    // The pins as they stand. Both readers - the row's "· On Home" and the
    // menu's one toggle - look up EVERY spelling a list can be pinned under
    // (see pinsNamingList): a pin written as `id:<n>` before the row carried a
    // service id names the same list, and reading only today's spelling made
    // the row say it was not on Home while its rail sat on Home.
    val homeRailPins = remember(homeRailRevision, state.lists) {
        LibraryHomeRails.pins(context)
    }

    // A list waiting for its new name, and one waiting to be deleted from its
    // own source (or from this device, for a local list).
    var listPendingRename by remember { mutableStateOf<LibraryList?>(null) }
    var listPendingDelete by remember { mutableStateOf<LibraryList?>(null) }
    // The LISTS rail's create field. Hoisted out of [ListsPane] because the
    // screensaver's gate has to see it (spec 2026-11-29, F1): a viewer typing a
    // list name is mid-task exactly as one with a dialog open is.
    var showCreateField by remember { mutableStateOf(false) }
    // F18: the TVDB list import field, beside the create field.
    var showTvdbField by remember { mutableStateOf(false) }

    // A list write that failed, said out loud. A rename/delete is a remote
    // request behind a dialog that has already closed, so without this the
    // refusal is indistinguishable from success.
    val listFeedback = rememberKBFeedback()
    LaunchedEffect(state.listActionMessage) {
        val message = state.listActionMessage ?: return@LaunchedEffect
        listFeedback.show(message)
        actions.clearListActionMessage()
    }

    LaunchedEffect(Unit) {
        // The Home Upcoming header's shortcut: arrive on the Calendar pane with
        // focus in its grid, not on the chip. Consumed once, so a later visit
        // through the Library tab is the ordinary chip landing.
        if (LibraryCalendarEntry.consume()) {
            calendarTakeFocus = true
            actions.setFilter(LibraryFilter.CALENDAR)
            return@LaunchedEffect
        }

        // Re-read the list every time this tab is opened. The ViewModel is
        // activity-scoped, so without this the tab kept showing whatever
        // snapshot it took the first time it was visited — a title added from
        // a detail page (or removed here) never appeared, which made
        // "Add to Library" look like it had silently failed.
        actions.refresh()
        // Then read back where this page's Detail page was opened from, if it
        // was opened from here: the poster the viewer pressed is where the
        // grid comes back to, instead of the top with the first filter chip
        // focused losing their place.
        val recorded = BrowseReturnFocus.consume(LIBRARY_BROWSE_SCREEN_KEY)
        if (recorded != null) {
            returnTarget = recorded
        } else {
            landOnSelectedChip()
        }
    }

    // ── The screensaver on this page ─────────────────────────────────────
    //
    // The same overlay, host, toggle and wait as Home, Detail and Settings
    // (spec 2026-11-29, F1): a Library left open is as static a picture as a
    // Home page. The pool is the rows the GRID is showing, in grid order -
    // already the profile's own, hidden titles included in the screen's own
    // filter and nothing added here. A row with neither a TMDB nor an IMDb id
    // cannot be resolved, so it is not a candidate (the same rule its poster's
    // art follows), and CALENDAR has no rows to be a pool from by construction
    // (see libraryGridRows), which is how the host is told not to arm there.
    val screensaverPool = remember(state) {
        browseScreensaverPool(
            libraryGridRows(state).mapNotNull { item ->
                val tmdbId = item.tmdbId
                val imdbId = item.imdbId
                if (tmdbId == null && imdbId.isNullOrBlank()) return@mapNotNull null
                MetaPreview(
                    id = if (tmdbId != null) "tmdb:$tmdbId" else imdbId.orEmpty(),
                    type = screensaverTitleType(item.mediaType),
                    name = item.title
                )
            }
        )
    }
    val screensaverGenres = remember(screensaverPool, context) {
        AppPreferences.getScreensaverGenres(context)
    }
    val screensaver = rememberScreensaver(
        pool = screensaverPool,
        // Every overlay on the page holds the gate: the card long-press menu,
        // the list menu, the rename and delete dialogs, and both list-import
        // fields. The fields matter as much as the dialogs - the leanback IME
        // takes the D-pad while it is up, so a search produces no key press
        // this page can see. TVDB gets the same gate as the create field.
        blocked = menuItem != null ||
            listMenu != null ||
            listPendingRename != null ||
            listPendingDelete != null ||
            showCreateField ||
            showTvdbField,
        // Library plays no trailers; opening one elsewhere pauses the screen,
        // which the host's resumed gate already answers.
        trailerPlaying = false,
        warmPool = { items -> screensaverWarmBrowseTitles(context, items) },
        resolveSlides = { items -> screensaverBrowseSlides(items) },
        // Nothing is captured: the grid stays composed under the overlay, so
        // the restorer on the page's root is what lands the dismissing press
        // back on the card that held focus.
        captureFocus = { null },
        restoreFocus = {}
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            // Any press keeps the screensaver's idle clock pushed out. Never
            // consumed: the press still has to reach the focus system.
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    screensaver.onActivity()
                    if (
                        event.key == Key.DirectionUp ||
                        event.key == Key.DirectionDown ||
                        event.key == Key.DirectionLeft ||
                        event.key == Key.DirectionRight
                    ) {
                        viewerNavigatedDuringEntry = true
                        focusLandingGeneration++
                    }
                }
                false
            }
            // The grid's rows never leave composition while the show is up, so
            // this is what restores focus to the card that held it.
            .focusRestorer()
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            // The app background, not pure black: Home is the only screen that
            // paints black on its own, and leaving this one black made Library
            // the exception the AMOLED toggle could not reach (nothing to
            // change when the toggle swaps black for black).
            .background(KBVoid)
            .padding(horizontal = 24.dp, vertical = 18.dp)
    ) {
        // Header. Title on the left, connection health on the right — each on
        // ONE line. This used to be a single Row holding the title, nine chips,
        // a weight spacer AND the status text, so with nine chips the status
        // text was measured into whatever pixels were left over and wrapped one
        // letter per line ("S I M K L +"), while the leading chips were pushed
        // off the left edge.
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.fillMaxWidth()
        ) {
            KBPageTitle(text = stringResource(R.string.addons_library), color = KBAccentText
)
            Spacer(modifier = Modifier.weight(1f))

            Text(
                // Reading order: what the shelf always holds first, then the
                // trackers, then the read-only feeds. This names the sources;
                // it does not order them - which one wins a duplicate is the
                // ViewModel's merge, and it is untouched by this line.
                text = buildList {
                    add("LOCAL")
                    if (state.traktConnected) add(stringResource(R.string.library_trakt))
                    if (state.simklConnected) add(stringResource(R.string.library_simkl))
                    if (state.mdbListConfigured) add(stringResource(R.string.library_mdblist))
                    // Connected AND mapped: BingeCat is read-only, and an
                    // unmapped profile contributes no rows by design, so
                    // naming it here would advertise a source with nothing
                    // behind it.
                    if (state.bingecatConnected) add("BINGECAT")
                }.joinToString(" + "),
                style = MaterialTheme.typography.labelMedium,
                color = KBTextLo,
                maxLines = 1,
                softWrap = false
            )
        }

        // Spec F2: a mapped profile whose session is gone is not "connected with
        // nothing in it". The header names the sources that answer; this line
        // names the one that needs the viewer, because the lists are not coming
        // back until they reconnect - and the pinned rails are waiting for them.
        if (state.bingecatNeedsReconnect) {
            Text(
                text = stringResource(R.string.library_bingecat_needs_reconnecting_settings_bingecat_your_profi),
                style = MaterialTheme.typography.labelMedium,
                color = KBAccentText,
                maxLines = 2
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        LibraryHistoryShelf(
            items = state.historyShelfItems,
            watchedKeys = state.watchedKeys,
            partiallyWatchedKeys = state.partiallyWatchedKeys,
            openHistory = actions::openHistory,
            onItemClick = onItemClick
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Every control lives in ONE horizontally scrollable strip: focus walks
        // it left to right and the strip scrolls to follow, so no chip is ever
        // clipped at an edge and none has to wrap its label ("RATING" was
        // breaking into "RATI/NG" when the old fixed Row ran out of room). The
        // sort group is separated by a rule rather than pushed to its own line.
        LibraryFocusStrip(
            state = state,
            focus = stripFocus,
            onSetFilter = { filter ->
                calendarTakeFocus = false
                actions.setFilter(filter)
            },
            onToggleHideWatched = { actions.toggleHideWatched() },
            onSetTypeFilter = { actions.setTypeFilter(it) },
            onSetSort = { actions.setSort(it) },
            onSortDown = {
                val filter = state.filter
                val sort = state.sort
                val gridItems = when (filter) {
                    LibraryFilter.ALL -> state.allItems
                    LibraryFilter.MY_LIST -> state.localItems
                    LibraryFilter.WATCHLIST -> state.watchlistItems
                    LibraryFilter.LISTS -> state.selectedListItems
                    LibraryFilter.CALENDAR -> emptyList()
                }
                when (filter) {
                    LibraryFilter.ALL,
                    LibraryFilter.MY_LIST,
                    LibraryFilter.WATCHLIST -> {
                        if (gridItems.isEmpty()) {
                            val reason = when {
                                filter in state.typeFilterEmptied -> "type-emptied"
                                state.loading || state.remoteLoading -> "loading"
                                else -> "empty"
                            }
                            traceLibraryFocus(
                                event = "sort-down",
                                filter = filter,
                                sort = sort,
                                items = 0,
                                target = "none",
                                index = null,
                                attempts = 0,
                                via = "stay",
                                observed = "sort",
                                result = "stay",
                                reason = reason
                            )
                        } else {
                            val token = ++focusLandingGeneration
                            val context = LibraryFocusPressContext(
                                event = "sort-down",
                                filter = filter,
                                sort = sort,
                                items = gridItems.size,
                                cancelled = { focusLandingGeneration != token }
                            )
                            scope.launch {
                                landLibraryGrid(
                                    context = context,
                                    currentItems = {
                                        val latest = latestState.value
                                        when (filter) {
                                            LibraryFilter.ALL -> latest.allItems
                                            LibraryFilter.MY_LIST -> latest.localItems
                                            LibraryFilter.WATCHLIST -> latest.watchlistItems
                                            LibraryFilter.LISTS -> latest.selectedListItems
                                            LibraryFilter.CALENDAR -> emptyList()
                                        }
                                    },
                                    gridState = gridState,
                                    cardFocusRequesters = cardFocusRequesters,
                                    observation = focusObservation,
                                    sortRequester = sortLandingRequester,
                                    focusManager = focusManager,
                                    policy = LibraryGridPolicy.FirstVisible
                                )
                            }
                        }
                    }
                    LibraryFilter.CALENDAR -> calendarFocusSignal++
                    LibraryFilter.LISTS -> listsFocusSignal++
                }
            },
            focusObservation = focusObservation
        )

        Spacer(modifier = Modifier.height(14.dp))

        // The type-empty sentence (spec 2026-11-29, F4): only when the type
        // chips are what emptied the view - a view that HAS rows, all hidden.
        // An empty view keeps its usual sentence, and loading / a failed list
        // read outrank both below.
        val typeEmptyText =
            if (state.filter in state.typeFilterEmptied) {
                libraryTypeEmptyTextLocalized(state.typeFilter)
            } else {
                null
            }

        when (state.filter) {
            LibraryFilter.ALL -> {
                ItemGrid(
                    items = state.allItems,
                    emptyText = if (state.loading) {
                        stringResource(R.string.library_loading)
                    } else if (typeEmptyText != null) {
                        typeEmptyText
                    } else {
                        stringResource(R.string.library_nothing_here_yet_long_press_any_poster)
                    },
                    loading = state.loading,
                    sourceLabel = { it.source.label },
                    onItemClick = onItemClick,
                    onItemLongClick = { item, successorKey ->
                        menuItem = item
                        // Whose D-pad the removal hands on to, if the menu's
                        // Remove row is the one pressed (see closeMenu).
                        menuSuccessorKey = successorKey
                    },
                    onSetWatched = actions::setWatched,
                    cardFocusRequesters = cardFocusRequesters,
                    ratings = state.ratings,
                    watchedKeys = state.watchedKeys,
                    partiallyWatchedKeys = state.partiallyWatchedKeys,
                    gridState = gridState,
                    sortField = state.sort,
                    returnTarget = returnTarget,
                    returnFocusRequester = returnFocusRequester,
                    onReturnHandled = onReturnHandled,
                    focusObservation = focusObservation,
                    sortRequester = sortLandingRequester,
                    landingGeneration = { focusLandingGeneration },
                    traceFilter = state.filter,
                    traceSort = state.sort,
                    onUpFromTopRow = { moveToSortChip() },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }

            LibraryFilter.MY_LIST -> {
                ItemGrid(
                    items = state.localItems,
                    emptyText = if (state.loading) {
                        stringResource(R.string.library_loading)
                    } else if (typeEmptyText != null) {
                        typeEmptyText
                    } else {
                        stringResource(R.string.library_your_list_is_empty_long_press_any)
                    },
                    loading = state.loading,
                    sourceLabel = { it.source.label },
                    onItemClick = onItemClick,
                    onItemLongClick = { item, successorKey ->
                        menuItem = item
                        // Whose D-pad the removal hands on to, if the menu's
                        // Remove row is the one pressed (see closeMenu).
                        menuSuccessorKey = successorKey
                    },
                    onSetWatched = actions::setWatched,
                    cardFocusRequesters = cardFocusRequesters,
                    ratings = state.ratings,
                    watchedKeys = state.watchedKeys,
                    partiallyWatchedKeys = state.partiallyWatchedKeys,
                    gridState = gridState,
                    sortField = state.sort,
                    returnTarget = returnTarget,
                    returnFocusRequester = returnFocusRequester,
                    onReturnHandled = onReturnHandled,
                    focusObservation = focusObservation,
                    sortRequester = sortLandingRequester,
                    landingGeneration = { focusLandingGeneration },
                    traceFilter = state.filter,
                    traceSort = state.sort,
                    onUpFromTopRow = { moveToSortChip() },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }

            LibraryFilter.WATCHLIST -> {
                ItemGrid(
                    items = state.watchlistItems,
                    // Four states, not two (see [libraryWatchlistEmptyText]):
                    // waiting on the remote half, a source that could not be
                    // reached, a source that was never connected, and a
                    // watchlist that really is empty. The old two collapsed
                    // all four into one finished-looking empty answer, so a
                    // failed fetch read as though the list were empty.
                    emptyText = libraryWatchlistEmptyTextLocalized(
                        loading = state.loading,
                        remoteLoading = state.remoteLoading,
                        simklConnected = state.simklConnected,
                        mdbListConfigured = state.mdbListConfigured,
                        traktConnected = state.traktConnected,
                        failed = state.failedRemotes,
                        // Replaces only the finished, unfailed "empty" answer:
                        // a list still arriving and a read that failed both
                        // outrank it (spec 2026-11-29, F4).
                        typeEmptyText = typeEmptyText
                    ),
                    // The card draws its spinner while either half is still
                    // coming in: the local phase clears `loading` first, and
                    // the wait the copy names is the remote one.
                    loading = state.loading || state.remoteLoading,
                    sourceLabel = { it.source.label },
                    onItemClick = onItemClick,
                    onItemLongClick = { item, successorKey ->
                        menuItem = item
                        // Whose D-pad the removal hands on to, if the menu's
                        // Remove row is the one pressed (see closeMenu).
                        menuSuccessorKey = successorKey
                    },
                    onSetWatched = actions::setWatched,
                    cardFocusRequesters = cardFocusRequesters,
                    ratings = state.ratings,
                    watchedKeys = state.watchedKeys,
                    partiallyWatchedKeys = state.partiallyWatchedKeys,
                    gridState = gridState,
                    sortField = state.sort,
                    returnTarget = returnTarget,
                    returnFocusRequester = returnFocusRequester,
                    onReturnHandled = onReturnHandled,
                    focusObservation = focusObservation,
                    sortRequester = sortLandingRequester,
                    landingGeneration = { focusLandingGeneration },
                    traceFilter = state.filter,
                    traceSort = state.sort,
                    onUpFromTopRow = { moveToSortChip() },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }

            LibraryFilter.CALENDAR -> {
                val slot = LibraryCalendarHostSlot(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    takeInitialFocus = calendarTakeFocus,
                    focusRequestSignal = calendarFocusSignal,
                    sort = state.sort,
                    focusObservation = focusObservation,
                    // CALENDAR paints no sort row (Batch A5), so the pane falls
                    // back to the filter chip when its day cannot land.
                    sortRequester = topFocusRequester,
                    landingGeneration = { focusLandingGeneration },
                    onUpToSort = {
                        scope.launch { stripFocus.landOnFilterChip(state.filter) }
                    },
                    returnTarget = returnTarget,
                    onReturnHandled = onReturnHandled
                )
                if (calendarPane != null) {
                    calendarPane(slot)
                } else {
                    LibraryCalendarPane(
                        onOpenDetails = { navigationId ->
                            // Batch H: movie digital-release rows carry the movie
                            // namespace prefix; episode rows stay series.
                            if (navigationId.startsWith("movie:")) {
                                onItemClick("movie", navigationId.removePrefix("movie:"))
                            } else {
                                onItemClick("series", navigationId)
                            }
                        },
                        takeInitialFocus = slot.takeInitialFocus,
                        focusRequestSignal = slot.focusRequestSignal,
                        onUpToSort = slot.onUpToSort,
                        sort = slot.sort,
                        focusObservation = slot.focusObservation,
                        sortRequester = slot.sortRequester,
                        landingGeneration = slot.landingGeneration,
                        returnTarget = slot.returnTarget,
                        onReturnHandled = slot.onReturnHandled,
                        modifier = slot.modifier
                    )
                }
            }

            LibraryFilter.LISTS -> {
                ListsPane(
                    lists = state.lists,
                    selectedList = state.selectedList,
                    listItems = state.selectedListItems,
                    loading = state.loading,
                    listLoading = state.listLoading,
                    listReadFailed = state.listReadFailed,
                    typeEmptyText = typeEmptyText,
                    onListSelect = { actions.selectList(it) },
                    onListLongPress = { list ->
                        // EVERY list row gets the menu now, not only the ones
                        // this app can rename: "Show on Home" is an answer
                        // about this viewer's Home and needs no write to the
                        // service, so a MDBList/Trakt/BingeCat list that cannot
                        // be renamed here can still become a Home rail. Rename
                        // and delete stay gated on canManageList (they are
                        // answered inside the dialog).
                        listMenu = list
                    },
                    homeRailPins = homeRailPins,
                    showCreateField = showCreateField,
                    onShowCreateFieldChange = { showCreateField = it },
                    onCreateList = { source, name -> actions.createList(source, name) },
                    showTvdbField = showTvdbField,
                    onShowTvdbFieldChange = { showTvdbField = it },
                    onImportTvdbList = { id -> actions.importTvdbList(id) },
                    createSources = listOfNotNull(
                        LibrarySource.LOCAL_LIST,
                        LibrarySource.TRAKT_LIST.takeIf { state.traktConnected },
                        LibrarySource.MDBLIST_LIST.takeIf { state.mdbListConfigured },
                        LibrarySource.BINGECAT_LIST.takeIf { state.bingecatConnected }
                    ),
                    onItemClick = onItemClick,
                    onItemLongClick = { item, successorKey ->
                        menuItem = item
                        // Whose D-pad the removal hands on to, if the menu's
                        // Remove row is the one pressed (see closeMenu).
                        menuSuccessorKey = successorKey
                    },
                    onSetWatched = { item, watched -> actions.setWatched(item, watched) },
                    cardFocusRequesters = cardFocusRequesters,
                    ratings = state.ratings,
                    watchedKeys = state.watchedKeys,
                    partiallyWatchedKeys = state.partiallyWatchedKeys,
                    gridState = gridState,
                    // No sortField here: this is the personal-lists pane, whose
                    // grid owns its rail's focus and takes no sort landing (see
                    // ItemGrid's own parameter).
                    returnTarget = returnTarget,
                    returnFocusRequester = returnFocusRequester,
                    onReturnHandled = onReturnHandled,
                    sort = state.sort,
                    focusObservation = focusObservation,
                    sortRequester = sortLandingRequester,
                    landingGeneration = { focusLandingGeneration },
                    focusRequestSignal = listsFocusSignal,
                    onUpToSort = { moveToSortChip() },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
        }
    }

    // Long-press menu overlay. Rendered as a sibling of the content Column so
    // it dims and traps focus above the grid, exactly like the shared poster
    // menu on every other screen.
    menuItem?.let { item ->
        LibraryItemMenu(
            item = item,
            isWatched = item.watchedKeyCandidates().any { it in state.watchedKeys },
            isPartiallyWatched = item.watchedKeyCandidates().any { it in state.partiallyWatchedKeys },
            onToggleWatched = { watched ->
                val selected = item
                menuItem = null
                actions.setWatched(selected, watched)
            },
            onDismiss = { closeMenu(LocalLibraryStore.dedupeKey(item)) },
            onOpenDetails = { id ->
                // Navigating away: the screen behind this one is about to be
                // disposed, so there is nothing to hand the focus back to -
                // but the page still has to be told WHERE it is going, or the
                // way back lands on the filter chip.
                //
                // Only the grid's own press recorded a return target, and the
                // long-press menu is the other way into a Detail page from
                // here: Back out of one opened that way fell through to the
                // no-record fallback (the selected chip) while the poster
                // path came back to the card. Mobile's menu has recorded this
                // all along (see LibraryScreenMobile); this is the same
                // record, raised from the same row, with the position the row
                // holds in the grid the viewer is looking at.
                val itemKey = LocalLibraryStore.dedupeKey(item)
                val position = libraryGridRows(state).indexOfFirst {
                    LocalLibraryStore.dedupeKey(it) == itemKey
                }
                menuItem = null
                if (position >= 0) {
                    BrowseReturnFocus.record(
                        BrowseReturnTarget(
                            screenKey = LIBRARY_BROWSE_SCREEN_KEY,
                            itemId = itemKey,
                            position = position
                        )
                    )
                }
                onItemClick(item.mediaType, id)
            },
            onRemove = {
                // The card leaves the grid, so the D-pad lands on the one that
                // takes its place (or the one before it when the last row is
                // the one going) - named from the grid's own list BEFORE the
                // removal, the same successor the browse rails' Hide uses.
                val successor = menuSuccessorKey
                menuItem = null
                actions.removeItem(item)
                closeMenu(successor)
            }
        )
    }

    listMenu?.let { list ->
        // One pin object for the row, so the label, the write and the rail's
        // marker all name the same list identity (see libraryHomeRailId).
        val pin: LibraryHomeRailPin? = libraryHomeRailPinFor(list)
        // Every pin that names this row, not just the spelling this build would
        // write today: a list pinned as `id:<n>` (before the row carried a
        // service id) or left behind under an older id reads as ON Home here, so
        // the toggle offers Remove instead of a second Add - the tap that drew
        // the second rail (spec F3).
        val pinsForRow = remember(homeRailRevision, list.id, list.source, list.remoteId, list.name) {
            pinsNamingList(
                LibraryHomeRails.pins(context),
                list.source.name,
                libraryHomeRailIdSpellings(list),
                list.name
            )
        }
        LibraryListActionsDialog(
            list = list,
            onHome = pinsForRow.isNotEmpty(),
            onDismiss = {
                listMenu = null
                scope.launch { landFocusOn(topFocusRequester) }
            },
            onToggleHome = {
                if (pin != null) {
                    if (pinsForRow.isEmpty()) {
                        LibraryHomeRails.setPinned(context, pin, true)
                    } else {
                        // Remove drops EVERY spelling, or the ghost stays.
                        LibraryHomeRails.removePins(context, pinsForRow + pin)
                    }
                    homeRailRevision++
                }
                listMenu = null
                scope.launch { landFocusOn(topFocusRequester) }
            },
            onRename = if (list.source.canManageList && !list.liked) {
                {
                    listMenu = null
                    listPendingRename = list
                }
            } else {
                null
            },
            onDelete = if (list.source.canManageList) {
                {
                    listMenu = null
                    listPendingDelete = list
                }
            } else {
                null
            }
        )
    }

    listPendingRename?.let { list ->
        LibraryRenameListDialog(
            list = list,
            onDismiss = {
                listPendingRename = null
                scope.launch { landFocusOn(topFocusRequester) }
            },
            onConfirm = { name ->
                listPendingRename = null
                actions.renameList(list, name)
                scope.launch { landFocusOn(topFocusRequester) }
            }
        )
    }

    listPendingDelete?.let { list ->
        LibraryDeleteListDialog(
            list = list,
            onDismiss = {
                listPendingDelete = null
                scope.launch { landFocusOn(topFocusRequester) }
            },
            onConfirm = {
                listPendingDelete = null
                if (list.source.isLocalList) {
                    actions.deleteLocalList(list.id)
                } else {
                    actions.deleteRemoteList(list)
                }
                // Batch H1: the deleted row may be gone by the time focus lands,
                // so return the D-pad to the selected filter chip.
                scope.launch { landFocusOn(topFocusRequester) }
            }
        )
    }

        // The screensaver is drawn LAST, over the grid and every menu on the
        // page: it is the whole screen for as long as it is up, and a
        // composable of this screen rather than a route, so the back stack and
        // the grid's scroll are untouched by the show.
        BackHandler(enabled = screensaver.visible) {
            screensaver.dismiss()
        }
        if (screensaver.visible && screensaver.slides.isNotEmpty()) {
            HomeScreensaver(
                slides = screensaver.slides,
                // The corner label is the persisted map the idle waits write
                // through - the same map Home and Detail read. Library titles
                // have no genre of their own here, and a slide nothing has
                // resolved yet shows its wordmark alone rather than waiting
                // for a label.
                genreOf = { meta -> screensaverGenres["${meta.id}:${meta.type}"] },
                onExit = { screensaver.dismiss() }
            )
        }
    }
}

/**
 * The rows the poster grid is showing for [state]'s filter, in the grid's own
 * order.
 *
 * The screen composes one [ItemGrid] per filter, so "which list is this row
 * in" is a function of the filter and the open personal list. The long-press
 * menu needs it to record a return position that means something in the grid
 * the viewer comes back to.
 */
private fun libraryGridRows(state: LibraryUiState): List<LibraryItem> =
    when (state.filter) {
        LibraryFilter.ALL -> state.allItems
        LibraryFilter.MY_LIST -> state.localItems
        LibraryFilter.WATCHLIST -> state.watchlistItems
        LibraryFilter.LISTS -> state.selectedListItems
        // The calendar is a pane, not a grid of library rows.
        LibraryFilter.CALENDAR -> emptyList()
    }

/** Batch E: localized note explaining why a saved community list cannot be renamed. */
@Composable
fun libraryRenameUnavailableNoteLocalized(list: LibraryList): String? {
    if (!list.liked) return null
    val source = list.source.deleteDestinationLabel
    val owner = list.owner?.trim()?.takeIf { it.isNotBlank() }
    return if (owner == null) {
        stringResource(R.string.library_rename_unavailable_note, source)
    } else {
        stringResource(R.string.library_rename_unavailable_note_owner, source, owner)
    }
}

/** Batch E: localized remove menu action label. */
@Composable
fun libraryRemoveActionLabelLocalized(list: LibraryList): String = when {
    list.source.isLocalList -> stringResource(R.string.library_remove_action_local)
    list.liked -> stringResource(
        R.string.library_remove_action_liked,
        list.source.deleteDestinationLabel.uppercase()
    )
    else -> stringResource(
        R.string.library_remove_action_remote,
        list.source.deleteDestinationLabel.uppercase()
    )
}

/** Batch E: localized delete/remove list confirmation copy, shared with phone. */
@Composable
fun libraryRemoveConfirmTitleLocalized(list: LibraryList): String = when {
    list.source.isLocalList -> stringResource(R.string.library_delete_list_title_local)
    list.liked -> stringResource(
        R.string.library_delete_list_title_liked,
        list.source.deleteDestinationLabel
    )
    else -> stringResource(
        R.string.library_delete_list_title_remote,
        list.source.deleteDestinationLabel
    )
}

@Composable
fun libraryRemoveConfirmBodyLocalized(list: LibraryList): String = when {
    list.source.isLocalList -> stringResource(
        R.string.library_delete_list_body_local,
        list.itemCount
    )
    list.liked -> stringResource(
        R.string.library_delete_list_body_liked,
        list.source.deleteDestinationLabel
    )
    else -> stringResource(
        R.string.library_delete_list_body_remote,
        list.source.deleteDestinationLabel,
        list.itemCount
    )
}

@Composable
fun libraryRemoveConfirmActionLocalized(list: LibraryList): String =
    stringResource(if (list.liked) R.string.action_remove else R.string.action_delete)

/** Batch E: localized create-list destination label, shared with phone. */
@Composable
fun libraryCreateSourceLabelLocalized(source: LibrarySource): String =
    if (source == LibrarySource.LOCAL_LIST) {
        stringResource(R.string.library_this_device_upper)
    } else {
        ListControlWording.createSourceLabel(source)
    }

/** Batch E: localized place name for a list, shared with phone. */
@Composable
fun libraryListLocationLocalized(list: LibraryList): String =
    if (list.source == LibrarySource.LOCAL_LIST) {
        stringResource(R.string.library_this_device)
    } else {
        list.locationLabel
    }

/** Batch E: localized type filter labels and empty copy, shared with phone. */
@Composable
fun libraryTypeFilterLabelLocalized(filter: TitleTypeFilter): String = when (filter) {
    TitleTypeFilter.ALL -> stringResource(R.string.library_type_all)
    TitleTypeFilter.MOVIES -> stringResource(R.string.library_type_movies)
    TitleTypeFilter.SERIES -> stringResource(R.string.library_type_series)
}

@Composable
fun libraryTypeEmptyTextLocalized(filter: TitleTypeFilter): String? = when (filter) {
    TitleTypeFilter.ALL -> null
    TitleTypeFilter.MOVIES -> stringResource(R.string.library_type_empty_movies)
    TitleTypeFilter.SERIES -> stringResource(R.string.library_type_empty_series)
}

/** Batch E: localized watchlist empty/failure copy, shared with phone. */
@Composable
fun libraryWatchlistEmptyTextLocalized(
    loading: Boolean,
    remoteLoading: Boolean,
    simklConnected: Boolean,
    mdbListConfigured: Boolean,
    traktConnected: Boolean,
    failed: Set<LibraryRemote>,
    typeEmptyText: String? = null
): String {
    if (loading || remoteLoading) {
        return stringResource(R.string.library_watchlist_loading)
    }
    if (failed.isEmpty() && typeEmptyText != null) return typeEmptyText
    val reasons = buildList {
        LibraryRemote.entries.filter { it in failed }.forEach {
            add(
                androidx.compose.ui.res.stringResource(
                    R.string.library_watchlist_unreachable,
                    it.label
                )
            )
        }
        if (!simklConnected) add(stringResource(R.string.library_watchlist_simkl_not_connected))
        if (!mdbListConfigured) add(stringResource(R.string.library_watchlist_mdblist_not_set))
        if (!traktConnected) add(stringResource(R.string.library_watchlist_trakt_not_connected))
    }
    val headline = if (failed.isEmpty()) {
        stringResource(R.string.library_watchlist_empty)
    } else {
        stringResource(R.string.library_watchlist_failed)
    }
    return if (reasons.isEmpty()) headline else "$headline — ${reasons.joinToString(", ")}."
}

/** Batch E: localized empty copy for an opened list, shared with phone. */
@Composable
fun libraryListEmptyTextLocalized(list: LibraryList?): String = when {
    list?.source == LibrarySource.TRAKT_COLLECTION ->
        stringResource(R.string.library_empty_trakt_collection)
    list?.source == LibrarySource.TRAKT_FAVORITES ->
        stringResource(R.string.library_empty_trakt_favorites)
    list?.source == LibrarySource.SIMKL_ON_HOLD ->
        stringResource(R.string.library_empty_simkl_on_hold)
    list?.source == LibrarySource.SIMKL_DROPPED ->
        stringResource(R.string.library_empty_simkl_dropped)
    list?.source == LibrarySource.SIMKL_LIST &&
        list.remoteId == com.kennyb1201.kbstream.data.simkl.SimklShelfReadRules.PREMIUM_REMOTE_ID ->
        stringResource(R.string.library_empty_simkl_premium)
    else -> stringResource(R.string.library_empty_generic)
}

/**
 * Lands the Library's explicit sort->grid leg on the first card of the grid's
 * CURRENT top visible row, never on index 0: a scrolled grid must not teleport
 * back to the top when the viewer presses Down from the sort strip.
 *
 * The cell is resolved through the grid's own dedupe keys and requested with
 * the same bounded-retry shape as the return landing; an empty list answers
 * nothing and leaves the D-pad where it is (the sort handler already consumed
 * the press, so there is no geometric fallback to bounce to the filter row).
 */
internal data class LibraryGridLandingResult(
    val key: String?,
    val index: Int,
    val attempts: Int,
    val landed: Boolean
)

internal suspend fun landOnFirstVisibleGridCard(
    items: List<LibraryItem>,
    gridState: LazyGridState,
    cardFocusRequesters: Map<String, FocusRequester>
): LibraryGridLandingResult {
    if (items.isEmpty()) {
        return LibraryGridLandingResult(key = null, index = 0, attempts = 0, landed = false)
    }
    if (gridState.layoutInfo.visibleItemsInfo.isEmpty()) {
        delay(BROWSE_RETURN_FOCUS_DELAY_MS)
    }
    val visible = gridState.layoutInfo.visibleItemsInfo.map {
        VisibleGridCell(it.index, it.offset.x, it.offset.y)
    }
    val index = libraryFirstVisibleGridIndex(
        visible = visible,
        itemCount = items.size,
        firstVisibleItemIndex = gridState.firstVisibleItemIndex
    ) ?: return LibraryGridLandingResult(null, 0, 0, false)
    val key = libraryGridTargetKey(items, index)
        ?: return LibraryGridLandingResult(null, index, 0, false)
    val outcome = landFocusOnDetailed(cardFocusRequesters[key])
    return LibraryGridLandingResult(key, index, outcome.attempts, outcome.landed)
}

/**
 * Long-press menu for one Library row, built on the app-wide
 * [PosterContextMenu] so a long press looks and behaves the same here as on
 * Home, Search and the detail rails. Every source's watchlist copy can be
 * dropped now: Simkl's un-save is its list-only inverse, not a history delete
 * (see SimklRepository.removeFromWatchlist), so a Simkl row offers the same
 * removal as the rest.
 */
@Composable
private fun LibraryItemMenu(
    item: LibraryItem,
    isWatched: Boolean,
    isPartiallyWatched: Boolean = false,
    onToggleWatched: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOpenDetails: (String) -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val subtitle = listOfNotNull(
        item.year?.toString(),
        item.source.label
    ).joinToString(" · ")

    PosterContextMenu(
        title = item.title,
        subtitle = subtitle,
        // A row here is already in the library, so the add row reads
        // "In Library ✓" — but it still carries "Add to list…", which is how a
        // title saved from a tracker gets into a personal list without going
        // back to the poster it came from.
        libraryTarget = LibraryAddTarget(
            mediaType = item.mediaType,
            imdbId = item.imdbId,
            tmdbId = item.tmdbId,
            title = item.title,
            year = item.year,
            posterUrl = item.posterUrl
        ),
        hideTarget = hideTarget(
            item.title,
            item.mediaType,
            item.posterUrl,
            listOf(item.imdbId, item.tmdbId?.toString()),
            year = item.year
        ),
        actions = buildList {
            // Batch H5: a partly watched title offers both Mark Entire (watched)
            // and Mark Unwatched, named with the same localized vocabulary the
            // TalkBack action list uses (series reads Mark Entire Series).
            if (!isWatched || isPartiallyWatched) {
                add(
                    PosterContextAction(
                        menuId = PosterMenuActionId.MARK_WATCHED,
                        label = com.kennyb1201.kbstream.ui.components.watchedMenuLabel(false, item.mediaType),
                        description = com.kennyb1201.kbstream.ui.components.watchedMenuDescription(false, item.mediaType)
                    ) {
                        onToggleWatched(true)
                    }
                )
            }
            if (isWatched || isPartiallyWatched) {
                add(
                    PosterContextAction(
                        menuId = PosterMenuActionId.MARK_UNWATCHED,
                        label = com.kennyb1201.kbstream.ui.components.watchedMenuLabel(true, item.mediaType),
                        description = com.kennyb1201.kbstream.ui.components.watchedMenuDescription(true, item.mediaType)
                    ) {
                        onToggleWatched(false)
                    }
                )
            }
            item.navigationId?.let { id ->
                add(
                    PosterContextAction(
                        menuId = PosterMenuActionId.GO_TO_DETAILS,
                        label = stringResource(R.string.action_go_to_details),
                        description = stringResource(R.string.action_open_detail_page)
                    ) {
                        onOpenDetails(id)
                    }
                )
            }

            when (item.source) {
                LibrarySource.LOCAL,
                LibrarySource.MDBLIST_WATCHLIST -> add(
                    PosterContextAction(
                        menuId = PosterMenuActionId.LIBRARY_REMOVE,
                        label = stringResource(R.string.library_remove_from_library),
                        description = stringResource(R.string.library_remove_it_here_and_on_every_connected),
                        isDestructive = true
                    ) {
                        onRemove()
                    }
                )

                // Batch C3: a tracker removal only drops that tracker's copy;
                // name the scope so a local twin that stays is not a surprise.
                LibrarySource.TRAKT_WATCHLIST -> add(
                    PosterContextAction(
                        menuId = PosterMenuActionId.LIBRARY_REMOVE,
                        label = stringResource(R.string.library_remove_from_trakt_watchlist),
                        description = stringResource(R.string.library_take_it_off_your_trakt_watchlist),
                        isDestructive = true
                    ) {
                        onRemove()
                    }
                )

                LibrarySource.BINGECAT_WATCHLIST -> add(
                    PosterContextAction(
                        menuId = PosterMenuActionId.LIBRARY_REMOVE,
                        label = stringResource(R.string.library_remove_from_bingecat_watchlist),
                        description = stringResource(R.string.library_take_it_off_your_bingecat_watchlist),
                        isDestructive = true
                    ) {
                        onRemove()
                    }
                )

                LibrarySource.LOCAL_LIST,
                LibrarySource.MDBLIST_LIST,
                LibrarySource.TRAKT_LIST,
                LibrarySource.TRAKT_COLLECTION,
                LibrarySource.TRAKT_FAVORITES,
                // A Simkl custom list row leaves that list via the list API.
                LibrarySource.SIMKL_LIST,
                // And a BingeCat user-list row leaves that list by its own ref.
                LibrarySource.BINGECAT_LIST -> add(
                    PosterContextAction(
                        menuId = PosterMenuActionId.LIBRARY_REMOVE,
                        label = stringResource(R.string.library_remove_from_this_list),
                        description = item.listName?.let {
                            stringResource(R.string.library_take_it_out_of, it)
                        },
                        isDestructive = true
                    ) {
                        onRemove()
                    }
                )

                // BingeCat's saved list (favorites) stays read-only, and no
                // BingeCat row has a web-link action: the long press offers
                // only the actions every row has (details, and the picker's).
                LibrarySource.BINGECAT_SAVED -> Unit

                // Simkl's watchlist is writable now (as `plantowatch`, and its
                // list-only inverse on a removal), so it is a normal removal row
                // rather than the old "Managed on Simkl" dead end. The Simkl
                // list bucket itself has no API to write to, so a SIMKL_LIST row
                // keeps the explanatory copy.
                LibrarySource.SIMKL_WATCHLIST -> add(
                    PosterContextAction(
                        menuId = PosterMenuActionId.LIBRARY_REMOVE,
                        label = stringResource(R.string.library_remove_from_simkl),
                        description = stringResource(R.string.library_take_it_off_your_simkl_watchlist),
                        isDestructive = true
                    ) {
                        onRemove()
                    }
                )

                // Simkl's hold/dropped shelves revive through Watching; the
                // suppression for this profile clears with the status write.
                LibrarySource.SIMKL_ON_HOLD,
                LibrarySource.SIMKL_DROPPED -> add(
                    PosterContextAction(
                        menuId = PosterMenuActionId.LIBRARY_REMOVE,
                        label = if (com.kennyb1201.kbstream.data.library.HiddenTitles.normalizedType(item.mediaType) == "movie") {
                            stringResource(R.string.library_move_to_watchlist)
                        } else {
                            stringResource(R.string.library_resume_watching)
                        },
                        description = if (com.kennyb1201.kbstream.data.library.HiddenTitles.normalizedType(item.mediaType) == "movie") {
                            stringResource(R.string.library_return_to_your_simkl_watchlist)
                        } else {
                            stringResource(R.string.library_return_to_continue_watching_on_simkl)
                        }
                    ) {
                        onRemove()
                    }
                )

                // An anime list's rows are the service's: there is no
                // remove-from-list write for AniList, Kitsu or MAL, so the menu
                // offers the actions every row has (details, the picker) and no
                // removal that could not keep its promise.
                LibrarySource.ANILIST_LIST,
                LibrarySource.KITSU_LIST,
                LibrarySource.MAL_LIST -> Unit
            }

            // Simkl's API rules: wherever Simkl data appears, name Simkl and
            // link back to the page for THAT item - a bare link to simkl.com is
            // explicitly not attribution. The id came in with the read itself,
            // so this costs no request.
            if (
                item.source == LibrarySource.SIMKL_WATCHLIST ||
                item.source == LibrarySource.SIMKL_LIST ||
                item.source.isSimklShelf
            ) {
                simklItemUrl(item.mediaType, item.simklId, item.simklSlug)?.let { url ->
                    add(
                        PosterContextAction(
                            menuId = PosterMenuActionId.OPEN_ON_SIMKL,
                            label = stringResource(R.string.detail_view_on_simkl),
                            description = stringResource(R.string.detail_open_this_titles_page_on_simkl_com)
                        ) {
                            try {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                )
                            } catch (_: ActivityNotFoundException) {
                                // No browser on this box: the row is a link out,
                                // so there is nothing else to do.
                            }
                            onDismiss()
                        }
                    )
                }
            }
        },
        onDismiss = onDismiss
    )
}

/**
 * What can be done to one list, asked before anything happens.
 *
 * Every row names its own effect: SHOW ON HOME / HIDE FROM HOME (a Home row
 * this device draws, which needs no write to the service at all - the one
 * action available on every list), RENAME (the list keeps its titles), and the
 * delete, whose wording names WHERE it happens - "REMOVE FROM THIS DEVICE"
 * for a local list, "DELETE FROM TRAKT" and friends for a remote one. The
 * second is the distinction this dialog exists for: the same press used to mean
 * "hide it here" while a service copy survived, and a whole-list delete on a
 * service has no undo.
 *
 * CANCEL is drawn first and takes the focus, the same rule the delete confirm
 * follows, so the safe choice is the default stop.
 */
@Composable
private fun LibraryListActionsDialog(
    list: LibraryList,
    /** Whether this list is already a row on Home (the label answers the press). */
    onHome: Boolean,
    onDismiss: () -> Unit,
    onToggleHome: () -> Unit,
    /** Null for a source whose lists this app cannot rename (renames are the service's). */
    onRename: (() -> Unit)?,
    /** Null for the same reason as [onRename] - or when deleting is not offered at all. */
    onDelete: (() -> Unit)?
) {
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        var landed = false
        var attempts = 0
        while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            landed = runCatching { cancelFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        // The subtitle names the owner for a saved community list: the dialog's
        // actions are about SOMEONE ELSE'S list, and the row it was opened from
        // is a like (see ListControlWording).
        KBDialogPanel(title = list.name, subtitle = list.controlAttribution) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KBCard(
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(cancelFocusRequester)
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                // The one action every list has, whatever service holds it:
                // the rail is Home's arrangement, not the service's, so
                // nothing has to be writable anywhere for a list to become a
                // row on Home - which is what makes a read-only watchlist list
                // and an account's own list behave the same here.
                KBCard(onClick = onToggleHome) {
                    Text(
                        text = if (onHome) stringResource(R.string.addons_hide_from_home) else stringResource(R.string.addons_show_on_home),
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                onRename?.let { rename ->
                    KBCard(onClick = rename) {
                        Text(
                            text = stringResource(R.string.addons_rename),
                            color = KBTextHi,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
                // A saved community list has no rename row, and the dialog says
                // why instead of leaving a gap the viewer has to guess at.
                libraryRenameUnavailableNoteLocalized(list)?.let { note ->
                    Text(
                        text = note,
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
                onDelete?.let { delete ->
                    KBCard(onClick = delete) {
                        Text(
                            // REMOVE for a saved community list: the press drops
                            // the like, not the list (spec F4).
                            text = libraryRemoveActionLabelLocalized(list),
                            color = KBAccentText,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * The name-entry step of a rename, seeded with the list's current name.
 *
 * The field is not auto-focused: on a TV, focusing a text field pops the
 * keyboard over the dialog before the viewer has said they want to type. DONE
 * on the keyboard and SAVE both commit; a blank name (or the unchanged one) is
 * refused here rather than sent to the source as a no-op write.
 */
@Composable
private fun LibraryRenameListDialog(
    list: LibraryList,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(list.id) { mutableStateOf(list.name) }
    // Batch H2: start on CANCEL, the safe action, the same rule as delete.
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        var landed = false
        var attempts = 0
        while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            landed = runCatching { cancelFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = stringResource(R.string.library_rename_list),
            subtitle = libraryListLocationLocalized(list)
        ) {
            KBTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = stringResource(R.string.library_list_name),
                modifier = Modifier.fillMaxWidth(),
                onDone = {
                    if (name.isNotBlank() && name.trim() != list.name) {
                        onConfirm(name)
                    }
                }
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 8.dp)
            ) {
                KBCard(
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(cancelFocusRequester)
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                KBCard(
                    onClick = {
                        if (name.isNotBlank() && name.trim() != list.name) {
                            onConfirm(name)
                        }
                    }
                ) {
                    Text(
                        text = stringResource(R.string.action_save),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

/**
 * Confirms deleting one local list.
 *
 * The list rail's long press opens this (through
 * [LibraryListActionsDialog]) instead of deleting on the spot, and this dialog
 * names where the delete happens: a local list leaves THIS DEVICE, while a
 * Trakt/MDBList/BingeCat list leaves that account, where there is no undo. The
 * wording is the whole point of the second sentence - "Delete list?" was true
 * of both and described neither.
 *
 * CANCEL is drawn FIRST and takes the focus, so the safe action is the default
 * stop: this is the rule the Settings clear-history dialog needed, where
 * Compose's first-focusable default put the destructive row under the OK of a
 * double-tapped confirm. The request is retried across frames because the
 * dialog's buttons attach a frame or more after it opens, and an unattached
 * requester answers false rather than throwing.
 */
@Composable
private fun LibraryDeleteListDialog(
    list: LibraryList,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        var landed = false
        var attempts = 0
        while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
            delay(BROWSE_RETURN_FOCUS_DELAY_MS)
            landed = runCatching { cancelFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(
            title = libraryRemoveConfirmTitleLocalized(list),
            // The question names the action; the line under it still names the
            // list, which is what the viewer is confirming about.
            subtitle = list.name
        ) {
            Text(
                text = libraryRemoveConfirmBodyLocalized(list),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 8.dp)
            ) {
                KBCard(
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(cancelFocusRequester)
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                KBCard(onClick = onConfirm) {
                    Text(
                        text = libraryRemoveConfirmActionLocalized(list),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

/** Thin rule between the filter group and the sort group in the chip strip. */
@Composable
private fun ChipDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .width(1.dp)
            .height(24.dp)
            .background(KBTextLo.copy(alpha = 0.35f))
    )
}

/**
 * One pill in the Library's control strips, and the Rated Titles pane's filter
 * row (hence `internal`: the settings surface draws the same chip rather than a
 * second, drifting copy of it).
 *
 * Built on the TV clickable Surface, NOT a hand-rolled
 * `.focusable().clickable()` box. Two stacked focus/click modifiers make two
 * targets: the D-pad press landed focus on the outer one and only the second
 * press reached the inner clickable — the "you have to double click chips"
 * behavior. A Surface carries focus, activation and the focused colors as a
 * single target, so one press selects, like every other control in the app.
 */
@Composable
internal fun LibraryFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val shape = KBShapePill

    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when {
                selected -> KBSelectedFill
                focused -> KBSurfaceRaised
                else -> KBSurface
            },
            contentColor = when {
                selected -> KBAccent
                focused -> KBTextHi
                else -> KBTextLo
            },
            // The FOCUSED colors have to be stated too, not inferred from the
            // `containerColor` above: tv-material3 defaults a focused surface
            // to the theme's `primary`, and KBStream's primary is the accent -
            // so focusing a chip painted it solid lime under a near-white label
            // and the label vanished into it (the "hard to read on hover"
            // report). Focus is carried by the accent border and the glow on
            // every other row in the app; the fill stays a raised surface.
            //
            // A SELECTED chip deepens its wash a step instead of flattening
            // into one accent, because the wash is what says "this is the
            // filter that is on" while the D-pad sits on it.
            focusedContainerColor = if (selected) {
                KBSelectedFill
            } else {
                KBSurfaceRaised
            },
            // The LABEL never takes the accent on focus, selected or not: it
            // is accent text on an accent wash the moment a selected chip is
            // focused, and the pill reads as one solid bright block with the
            // word gone (the focused WATCHLIST chip, 2026-11-05). Selection is
            // carried by the fill tint, the accent border and the bold label -
            // never by the label's color - so the focused label is the same
            // light tone every other focused surface uses. The unfocused
            // selected label stays accent: that is what the strip reads as
            // "selected" when focus is elsewhere (see GenreChipRow, which
            // learned this exact lesson).
            focusedContentColor = KBTextHi
        ),
        scale = ClickableSurfaceDefaults.scale(
            focusedScale = KBFocusChip,
            pressedScale = KBFocusPressed
        ),
        // Surface-owned border, not a `.clip(shape).border()` on the modifier:
        // the caller-side clip wraps the whole Surface, so it pins the animated
        // growth to the chip's layout bounds and swallows the focus scale.
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(
                    1.dp,
                    if (selected) KBAccent.copy(alpha = 0.35f) else KBTextLo.copy(alpha = 0.35f)
                ),
                shape = shape
            ),
            focusedBorder = Border(
                border = KBFocusBorder,
                shape = shape
            )
        ),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = rememberSettledGlow(
                focused = focused,
                elevation = KBFocusGlowSmall
            )
        ),
        modifier = modifier
            .semantics { this.selected = selected }
            .onFocusChanged { focused = it.isFocused }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                // A pill is one line by definition.
                maxLines = 1,
                softWrap = false
            )
            if (selected) {
                Spacer(modifier = Modifier.width(5.dp))
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .background(KBAccent, CircleShape)
                )
            }
        }
    }
}

/**
 * Poster grid shared by MY LIST and WATCHLIST. Long-press removes a local
 * row when [onItemLongClick] is provided (the KBCard long-press fires on
 * the same menu-button/D-pad-hold gesture the rest of the app uses).
 */
@Composable
internal fun ItemGrid(
    items: List<LibraryItem>,
    emptyText: String,
    // Whether the empty grid is "still loading" - the card draws the shared
    // spinner for it instead of the empty-state icon, exactly as the browse
    // screens do. The empty COPY stays with the caller: "Loading watchlists…"
    // and "Nothing here yet" are different sentences, not differently-drawn
    // states.
    loading: Boolean = false,
    sourceLabel: (LibraryItem) -> String,
    onItemClick: (String, String) -> Unit,
    // (the pressed item, the key of the card that takes its place if that item
    // is removed - null when it is the only card). The successor is worked out
    // HERE because this composable is the one holding the list, and it has to
    // be known before the removal: by the time the menu closes, the pressed
    // card's own node is gone.
    onItemLongClick: ((LibraryItem, String?) -> Unit)?,
    // One requester per cell, keyed the way this grid keys its cells: what the
    // screen's long-press menu hands the D-pad back to (see its closeMenu).
    cardFocusRequesters: MutableMap<String, FocusRequester>,
    ratings: Map<String, Double> = emptyMap(),
    watchedKeys: Set<String> = emptySet(),
    // Started-but-unfinished rows: the eye badge. Drawn only for keys the
    // ViewModel did NOT also mark watched, so the checkmark keeps the corner
    // on a title that was finished after being started.
    partiallyWatchedKeys: Set<String> = emptySet(),
    modifier: Modifier = Modifier.fillMaxSize(),
    // The screen's grid state and its record of the poster a Detail page was
    // opened from (see [BrowseReturnFocus]).
    gridState: LazyGridState,
    // The sort FIELD the grid is showing, or null for a grid that is not the
    // screen's sorted title grid (the personal-lists pane has its own rail).
    // A change of field - not of direction - lands the D-pad on the first
    // poster (2026-12-06, see the effect below).
    sortField: LibrarySort? = null,
    returnTarget: BrowseReturnTarget?,
    returnFocusRequester: FocusRequester,
    onReturnHandled: (Boolean) -> Unit,
    // Observed focus target for landing verdicts and the library-focus trace.
    focusObservation: LibraryFocusObservation? = null,
    sortRequester: FocusRequester? = null,
    landingGeneration: () -> Int = { 0 },
    traceFilter: LibraryFilter? = null,
    traceSort: LibrarySort? = null,
    // Explicit return legs from the grid: Up on the grid's top row returns to
    // the sort landing chip; Left on the first column returns to the Lists rail
    // when this grid sits beside one. Deeper rows/columns stay untouched.
    onUpFromTopRow: (() -> Unit)? = null,
    onLeftFromStart: (() -> Unit)? = null,
    onSetWatched: (LibraryItem, Boolean) -> Unit = { _, _ -> }
) {
    // The app-wide transient-message channel (see KBFeedback): a card with no
    // detail page says why instead of swallowing the press.
    val feedback = rememberKBFeedback()
    val focusManager = LocalFocusManager.current
    val observation = focusObservation ?: remember { LibraryFocusObservation() }
    val latestItems = rememberUpdatedState(items)

    // The TV Library's frame line (spec 2026-11-18, F2). The phone's Library has
    // written one since scrolling dig five; the TV's never did, so the Library
    // H1/H2 proofs had nothing to be confirmed against. The grid's own state for
    // the fling, and the card step for a walk - a D-pad step inside a grid brings
    // the next row into view through the same path the phone's drag does, but on
    // a grid already showing the target that is no scroll at all, so the walk
    // needs its own trigger (see [TrackFocusSteps]).
    TrackScrollFrames(label = "library", state = gridState)
    var walkStep by remember { mutableStateOf<String?>(null) }
    TrackFocusSteps(label = "library", step = { walkStep })

    // Hold Down/Up to glide the grid (2026-12-05, the all-screens pass): the same
    // Settings switch Home reads, on this screen's vertical axis. Read once per
    // entry like Home's, because only Settings changes it and a value that flipped
    // under a scroll would change what a held press means mid-hold.
    val glideContext = LocalContext.current
    val holdToGlide = remember { AppPreferences.getHoldToGlide(glideContext) }
    val glideActive = remember { mutableStateOf(false) }
    val glideScope = rememberCoroutineScope()
    // The frame line's glide session, with the Library's own label: a glide filed
    // under `home-glide` would read as Home in the paste this screen's work is
    // proved by (see UiFrameTrace.noteGlideActive).
    LaunchedEffect(glideActive.value) {
        UiFrameTrace.noteGlideActive(glideActive.value, label = "library-glide")
    }
    DisposableEffect(Unit) {
        onDispose { UiFrameTrace.noteGlideActive(false, label = "library-glide") }
    }

    if (items.isEmpty()) {
        // The app's ONE status card, not a bare centered line: every browse
        // screen says "nothing here" with this plate, and the Library's empty
        // states were the last ones drawn as loose text dropped into a pane.
        //
        // Deliberately no retry action here. On Home and Detail the retry card
        // has to take focus itself, because the state it appears in has
        // nothing else focusable; this screen always has its sort/filter strip
        // and its list rail, so a focus-grabbing card would take the D-pad
        // away from a screen that does not need it handed anywhere.
        KBStatusMessage(
            message = emptyText,
            icon = KB_STATUS_ICON_EMPTY,
            loading = loading,
            modifier = modifier
        )
        return
    }

    val posterSize = rememberPosterSize()
    // Landscape tiles are wider than the poster they replace, so the grid cell
    // has to follow the shape GlobalPosterCard actually draws. Sized from
    // posterSize.width alone, a landscape card was clamped to the ~124dp poster
    // cell while its height stayed the landscape height, so it read as square.
    val tileWidth = rememberPosterTileWidth(posterSize.width)

    // A real grid whose cells are sized from the Poster Size setting, instead
    // of hand-chunked rows of six: with six hard-coded tiles the row could be
    // wider than the pane (clipping the last poster) and the tile count never
    // adapted to the screen or the setting. Adaptive cells always fill the
    // pane, so every poster is fully visible and nothing is left half cut.
    // Puts the grid back where the viewer left it: the poster they pressed,
    // its place, and the focus on it. The rows can land after this grid
    // composes (the screen's refresh is in flight), so the record is held until
    // they do; and a card that is not composed yet has no focus node, so a
    // request against it fails silently and is retried (see [BrowseReturnFocus]).
    LaunchedEffect(returnTarget, items, loading) {
        val target = returnTarget ?: return@LaunchedEffect
        // A return target is recorded against the previous list. While the
        // refresh is still in flight the rows may not have arrived yet, so
        // wait instead of spending the record on an empty or partial grid.
        val targetStillPresent = items.any {
            LocalLibraryStore.dedupeKey(it) == target.itemId
        }
        if (loading && (!targetStillPresent || items.isEmpty())) {
            return@LaunchedEffect
        }
        val token = landingGeneration()
        val context = LibraryFocusPressContext(
            event = "return-detail",
            filter = traceFilter ?: LibraryFilter.ALL,
            sort = traceSort ?: sortField ?: LibrarySort.ADDED,
            items = items.size,
            cancelled = { landingGeneration() != token }
        )
        val outcome = landLibraryGrid(
            context = context,
            currentItems = { latestItems.value },
            gridState = gridState,
            cardFocusRequesters = cardFocusRequesters,
            observation = observation,
            sortRequester = sortRequester,
            focusManager = focusManager,
            policy = LibraryGridPolicy.Recorded(
                itemKey = target.itemId,
                fallbackPosition = target.position
            )
        )
        onReturnHandled(outcome.result == "landed")
    }

    // The posters of the row past the one on screen, decoded before the viewer
    // reaches them (round four F5). The size is not guessed: a poster is drawn
    // at the Poster Size setting's own dp, and that is exactly the size the
    // coming card will ask Coil for - a warm at any other size is a cache entry
    // beside the one the card reads. Portrait only: in landscape the card draws
    // resolved TMDB art, which the poster url cannot stand in for.
    val densityNow = LocalDensity.current
    val landscapeNow = AppPreferences.landscapePostersActive(LocalContext.current)
    if (!landscapeNow) {
        WarmGridAhead(
            state = gridState,
            count = items.size,
            sizePx = with(densityNow) {
                IntSize(posterSize.width.roundToPx(), posterSize.height.roundToPx())
            }
        ) { index -> items.getOrNull(index)?.posterUrl }
    } else {
        // Landscape draws RESOLVED TMDB art, so the poster url cannot stand in
        // for it (F5's enrichment half): file the upcoming titles' answers
        // instead, in the shape the card asks for (see GlobalPosterCard's
        // artId/artType). Keyed by the grid's own cell keys, because this grid's
        // keys are the dedupe keys, not its indices.
        PrefetchLandscapeAhead(
            state = gridState,
            entries = items.map { item ->
                LocalLibraryStore.dedupeKey(item) to
                    item.navigationId?.let { artId ->
                        LandscapeArtRequest(id = artId, type = item.mediaType)
                    }
            }
        )
    }

    // The grid's dedupe keys, built once per published list instead of once
    // per key lambda, once per cell, and once more for each successor lookup.
    // A visible grid was paying three string builds per card per recomposition
    // (see [LocalLibraryStore.dedupeKey]) on the screen's busiest scroll path.
    val itemKeys = remember(items) {
        items.map { item -> LocalLibraryStore.dedupeKey(item) }
    }

    // A NEW sort field lands on the first poster (2026-12-06; NuvioTVSmart
    // 1.5.4 ships the same rule as "choosing a sort order focuses the first
    // poster like Android TV"). Picking a field is a choice about the CONTENT,
    // and the top of the new order is the thing that choice was made to see;
    // leaving focus on the chip made the viewer press Down to find out what
    // they had just asked for.
    //
    // A direction flip is deliberately not a landing: the chip is a two-state
    // control (first press sorts, the next flips), and moving focus off it after
    // every press would make the flip something the viewer has to walk back to.
    // The effect is keyed on the FIELD only, so a flip never restarts it.
    //
    // Code, not a comment: the same verified request the grid's glide landing
    // uses - an unattached requester answers false rather than throwing, so the
    // ask is retried across frames instead of being read as a landing.
    var lastSortField by remember { mutableStateOf(sortField) }
    LaunchedEffect(sortField) {
        val field = sortField ?: return@LaunchedEffect
        if (field == lastSortField) return@LaunchedEffect
        lastSortField = field
        if (items.isEmpty()) return@LaunchedEffect
        // The reordered cells have to exist before their keys can be asked for.
        withFrameNanos { }
        gridState.scrollToItem(0)
        val token = landingGeneration()
        val context = LibraryFocusPressContext(
            event = "sort-field",
            filter = traceFilter ?: LibraryFilter.ALL,
            sort = field,
            items = latestItems.value.size,
            cancelled = { landingGeneration() != token }
        )
        landLibraryGrid(
            context = context,
            currentItems = { latestItems.value },
            gridState = gridState,
            cardFocusRequesters = cardFocusRequesters,
            observation = observation,
            sortRequester = sortRequester,
            focusManager = focusManager,
            policy = LibraryGridPolicy.FixedIndex(0)
        )
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = tileWidth),
        // The screen's own state, not one re-created here: a Back out of Detail
        // disposes this grid, so a return has a state to scroll (see
        // [BrowseReturnFocus]).
        state = gridState,
        // The top gap is not decoration: a focused KBCard scales to 1.015 and
        // throws a 12.dp glow, and a lazy grid clips its viewport — with
        // bottom-only padding the FIRST row was sliced flat along its top edge
        // the moment it took focus (poster, focus border and glow all cut).
        // Every other poster grid in the app leaves this room; this one was
        // added last and did not, which is why only the Library clipped.
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier.then(
            // GLIDE, not walk: a held direction scrolls the grid at a constant
            // velocity and focus stops moving, so a skim pays no per-row focus
            // scale, glow or bring-into-view. The FIRST press is left alone, so a
            // single tap is exactly the one-cell step it always was.
            //
            // The landing is this screen's own: the grid is keyed by dedupe key,
            // so the index the glide came to rest on is resolved through
            // [itemKeys] and asked for by key. A failed request is retried rather
            // than left to the framework's next focus pass, which would put the
            // D-pad on the sort/filter strip instead (the guide's lesson).
            rememberHoldToGlide(
                gridState = gridState,
                axis = GlideAxis.Vertical,
                enabled = holdToGlide,
                surface = "library",
                onGlideActiveChange = { glideActive.value = it },
                onLandedIndex = { index ->
                    val token = landingGeneration()
                    val context = LibraryFocusPressContext(
                        event = "glide",
                        filter = traceFilter ?: LibraryFilter.ALL,
                        sort = traceSort ?: sortField ?: LibrarySort.ADDED,
                        items = latestItems.value.size,
                        cancelled = { landingGeneration() != token }
                    )
                    glideScope.launch {
                        landLibraryGrid(
                            context = context,
                            currentItems = { latestItems.value },
                            gridState = gridState,
                            cardFocusRequesters = cardFocusRequesters,
                            observation = observation,
                            sortRequester = sortRequester,
                            focusManager = focusManager,
                            policy = LibraryGridPolicy.FixedIndex(index)
                        )
                    }
                }
            )
        )
    ) {
        itemsIndexed(
            items = items,
            // The same key [BrowseReturnFocus] records a card under, so a grid
            // that has re-ordered under the viewer comes back on the poster
            // that is still there rather than on whatever took its place.
            key = { index, _ -> itemKeys[index] },
            contentType = { _, _ -> "library" }
        ) { index, item ->
            val cardKey = itemKeys[index]
            // This cell's own node, published so the screen's menu can ask for
            // it by key - including AFTER this card is the one that left the
            // grid, which is when the neighbour's entry is the one that is
            // read (the map is not pruned for the same reason: the entry is
            // what a removal lands on).
            val cardRequester = remember(cardKey) { FocusRequester() }
            cardFocusRequesters[cardKey] = cardRequester
            // Both watched badges ask the same candidate keys; the list is a
            // pure function of the item, so build it once per item rather than
            // once per badge on every recomposition.
            val itemWatchedCandidates = remember(item) { item.watchedKeyCandidates() }
            // The card that replaces this one when it is removed: the next one,
            // or the one before it when this is the last - the same successor
            // rule the browse chips' and the search rail's Hide use.
            val successorKey = successorIndexAfter(items.size, index)
                ?.let { itemKeys[it] }
            val isReturnItem =
                returnTarget != null &&
                    index == returnTarget.position &&
                    cardKey == returnTarget.itemId
            // Stable per-card handlers (perf spec 2026-11-22, item 4
            // remainder): a cell handed a fresh click, long press or modifier
            // on every pass could never skip, and a D-pad step inside the grid
            // is a recomposition pass. The handlers are read through
            // rememberUpdatedState because the screen passes fresh closures.
            val currentOnItemClick = rememberUpdatedState(onItemClick)
            val currentOnItemLongClick = rememberUpdatedState(onItemLongClick)
            val noDetailsText = stringResource(
                R.string.library_no_details_page,
                item.title
            )
            val cardClick = remember(item, cardKey, index, noDetailsText) {
                {
                    val navigationId = item.navigationId
                    if (navigationId != null) {
                        // Remember this poster, so backing out of its Detail
                        // page reopens the grid ON it (see [BrowseReturnFocus]).
                        BrowseReturnFocus.record(
                            BrowseReturnTarget(
                                screenKey = LIBRARY_BROWSE_SCREEN_KEY,
                                itemId = cardKey,
                                position = index
                            )
                        )
                        currentOnItemClick.value(item.mediaType, navigationId)
                    } else {
                        // A tracker row can carry only a title and a poster -
                        // no IMDB or TMDB id - so there is no detail page to
                        // open. The press used to do nothing at all, which
                        // reads as a frozen grid; say so instead of dropping
                        // it. The row is kept (rather than filtered) so its
                        // long-press menu can still remove it.
                        feedback.show(noDetailsText)
                    }
                }
            }
            val cardLongClick: (() -> Unit)? =
                if (onItemLongClick == null) {
                    null
                } else {
                    remember(item, successorKey) {
                        { currentOnItemLongClick.value?.invoke(item, successorKey) }
                    }
                }
            // The cell's own modifier is remembered for the same reason: the
            // card is the same cell for as long as the item, its requester and
            // whether it is the return target are, and a chain rebuilt per pass
            // is a changed parameter even with the lambdas above stable.
            val cardEntryMotion = kbAnimateItem()
            // The callbacks and the cell's current index/grid state are read
            // through remembered states, so the card's modifier chain keeps its
            // original remember keys (the stability contract pins them) while
            // the key handler always sees today's values.
            val currentIndex = rememberUpdatedState(index)
            val currentGridState = rememberUpdatedState(gridState)
            val currentOnUpFromTopRow = rememberUpdatedState(onUpFromTopRow)
            val currentOnLeftFromStart = rememberUpdatedState(onLeftFromStart)
            val cardModifier = remember(
                cardKey,
                cardRequester,
                isReturnItem,
                returnFocusRequester,
                cardEntryMotion
            ) {
                Modifier
                    // A removal or a sort no longer teleports the grid: the
                    // cell fades out where it was and its neighbours close the
                    // gap by placement. The focus requester stays OUTSIDE this
                    // - the hand-back asks a node by key, and an item that is
                    // mid-placement is still the same node.
                    .then(cardEntryMotion)
                    // The walk's trigger: the key of the poster the D-pad just
                    // landed on (see [TrackFocusSteps]). Read inside a
                    // snapshotFlow, so this write composes nothing.
                    .onFocusChanged { if (it.isFocused) walkStep = cardKey }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) {
                            false
                        } else {
                            val cardIndex = currentIndex.value
                            val state = currentGridState.value
                            val info = state.layoutInfo.visibleItemsInfo
                                .firstOrNull { it.index == cardIndex }
                            when (event.key) {
                                Key.DirectionUp -> {
                                    val onUp = currentOnUpFromTopRow.value
                                    if (onUp == null || info == null) {
                                        false
                                    } else {
                                        val atTopRow =
                                            state.layoutInfo.visibleItemsInfo.none { other ->
                                                other.index != cardIndex &&
                                                    other.offset.y < info.offset.y
                                            }
                                        if (atTopRow) {
                                            onUp()
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                }
                                Key.DirectionLeft -> {
                                    val onLeft = currentOnLeftFromStart.value
                                    if (onLeft == null || info == null) {
                                        false
                                    } else {
                                        val firstColumn =
                                            state.layoutInfo.visibleItemsInfo.none { other ->
                                                other.index != cardIndex &&
                                                    other.offset.y == info.offset.y &&
                                                    other.offset.x < info.offset.x
                                            }
                                        if (firstColumn) {
                                            onLeft()
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                }
                                else -> false
                            }
                        }
                    }
            }
            val posterFocusModifier = remember(
                cardRequester,
                isReturnItem,
                returnFocusRequester
            ) {
                Modifier
                    .focusRequester(cardRequester)
                    .then(
                        if (isReturnItem) {
                            Modifier.focusRequester(returnFocusRequester)
                        } else {
                            Modifier
                        }
                    )
            }
            LibraryPosterCard(
                item = item,
                sourceLabel = sourceLabel(item),
                rating = ratings[cardKey],
                // Both id flavors the enrichment can file a row under: the
                // IMDB one, then the raw `tmdb:<n>` one a row with no IMDB id
                // (or no resolution) is watched under (see
                // [LibraryItem.watchedKeyCandidates]).
                isWatched = itemWatchedCandidates.any { it in watchedKeys },
                isPartiallyWatched = itemWatchedCandidates.any { it in partiallyWatchedKeys },
                onClick = cardClick,
                onLongClick = cardLongClick,
                onSetWatched = onSetWatched,
                testTag = "library-card-$cardKey",
                focusModifier = posterFocusModifier,
                focusObservation = observation,
                focusKey = cardKey,
                modifier = cardModifier
            )
        }
    }
}

/**
 * PERSONAL LISTS: left rail of local + MDBList lists (plus a create-list
 * row), right pane of the selected list's items.
 */
@Composable
internal fun ListsPane(
    lists: List<LibraryList>,
    selectedList: LibraryList?,
    listItems: List<LibraryItem>,
    loading: Boolean,
    /**
     * True while the OPEN list's rows are in flight (spec F2). The pane's rows
     * are cleared on a switch, so without this it fell through to "This list is
     * empty" for the whole fetch - a sentence about the wrong thing.
     */
    listLoading: Boolean,
    /**
     * True when the OPEN list's read did not answer (Library L1) - not the same
     * thing as an empty list, and the only way this pane can say so: the read
     * failure lives on the ViewModel's state, which this pane does not hold.
     */
    listReadFailed: Boolean,
    /**
     * The type-empty sentence when the type chips emptied the OPEN list (spec
     * 2026-11-29, F4), else null. Ranks BELOW the loading and failed-read
     * sentences above: a load still arriving, or a read that never answered, is
     * not "no movies here".
     */
    typeEmptyText: String?,
    onListSelect: (LibraryList) -> Unit,
    onListLongPress: (LibraryList) -> Unit,
    /**
     * The pins as they stand, for the row's "· On Home" marker - read through
     * `pinsNamingList` so every spelling of a list's pin counts.
     */
    homeRailPins: List<LibraryHomeRailPin>,
    /**
     * Whether the create-list field is open. Owned by the SCREEN rather than by
     * this pane so the screensaver's gate can see it (spec 2026-11-29, F1): a
     * viewer typing a list name is mid-task like one with a dialog open.
     */
    showCreateField: Boolean,
    onShowCreateFieldChange: (Boolean) -> Unit,
    onCreateList: (LibrarySource, String) -> Unit,
    showTvdbField: Boolean,
    onShowTvdbFieldChange: (Boolean) -> Unit,
    onImportTvdbList: (Int) -> Unit,
    /**
     * The sources a list can be created on, in the order the chips show them.
     * Local always; Trakt/MDBList/BingeCat only while connected, because a
     * chip that would create nothing is a promise the screen cannot keep.
     * Simkl is never here - its API has no custom lists.
     */
    createSources: List<LibrarySource>,
    onItemClick: (String, String) -> Unit,
    onItemLongClick: (LibraryItem, String?) -> Unit,
    // The screen's per-card requesters, registered by the grids below and read
    // by its long-press menu's hand-back (see the screen's closeMenu).
    cardFocusRequesters: MutableMap<String, FocusRequester>,
    ratings: Map<String, Double>,
    watchedKeys: Set<String>,
    partiallyWatchedKeys: Set<String>,
    gridState: LazyGridState,
    returnTarget: BrowseReturnTarget?,
    returnFocusRequester: FocusRequester,
    onReturnHandled: (Boolean) -> Unit,
    sort: LibrarySort = LibrarySort.ADDED,
    focusObservation: LibraryFocusObservation? = null,
    sortRequester: FocusRequester? = null,
    landingGeneration: () -> Int = { 0 },
    // Explicit hand-off from the sort row (selected/first rail row) and the
    // return leg back to the sort landing chip.
    focusRequestSignal: Int = 0,
    onUpToSort: () -> Unit = {},
    modifier: Modifier = Modifier,
    onSetWatched: (LibraryItem, Boolean) -> Unit = { _, _ -> }
) {
    var newListName by remember { mutableStateOf("") }
    var tvdbListId by remember { mutableStateOf("") }
    // Where the field's CREATE goes. Local is the default because it is the one
    // source that always exists, so a viewer with no account connected sees
    // exactly the field they always had.
    var createSource by remember { mutableStateOf(LibrarySource.LOCAL_LIST) }

    // The LISTS view's frame line (spec 2026-11-18, F2 follow-up). The pane's
    // item grid writes one through [ItemGrid]; the lists rail beside it is a
    // LazyColumn of its own and wrote none, so a fling down the rail - the first
    // thing a LISTS view does - was invisible to the meter while every other
    // Library scroll was measured. The rail's state is hoisted for exactly this
    // reason: `TrackScrollFrames` needs the state the list already owns, never a
    // second one.
    //
    // The SAME "library" label, because it is the same screen and the paste
    // reads one line per surface. Two meters under one label are what
    // [com.kennyb1201.kbstream.data.reporting.UiFrameTrace.begin] is written for:
    // the newest gesture wins the session, and the one it displaces is finished
    // and kept rather than dropped.
    val listsRailState = rememberLazyListState()
    TrackScrollFrames(label = "library", state = listsRailState)
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val observation = focusObservation ?: remember { LibraryFocusObservation() }
    val railRowRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val latestLists = rememberUpdatedState(lists)
    val latestSelectedList = rememberUpdatedState(selectedList)
    val latestListItems = rememberUpdatedState(listItems)
    val latestSort = rememberUpdatedState(sort)

    var handledFocusSignal by remember { mutableStateOf(focusRequestSignal) }
    LaunchedEffect(focusRequestSignal) {
        // Re-entering the Library on LISTS must not replay an old sort Down
        // over the entry landing on the filter chip.
        if (focusRequestSignal == handledFocusSignal) return@LaunchedEffect
        handledFocusSignal = focusRequestSignal
        val currentLists = latestLists.value
        if (currentLists.isEmpty()) {
            traceLibraryFocus(
                event = "sort-down",
                filter = LibraryFilter.LISTS,
                sort = latestSort.value,
                items = 0,
                target = "none",
                index = null,
                attempts = 0,
                via = "stay",
                observed = if (observation.focusedSort == latestSort.value) "sort" else "none",
                result = "stay",
                reason = if (loading || listLoading) "loading" else "empty"
            )
            return@LaunchedEffect
        }
        val token = landingGeneration()
        val context = LibraryFocusPressContext(
            event = "sort-down",
            filter = LibraryFilter.LISTS,
            sort = latestSort.value,
            items = currentLists.size,
            cancelled = { landingGeneration() != token }
        )
        landLibraryRail(
            context = context,
            currentLists = { latestLists.value },
            selectedList = { latestSelectedList.value },
            railState = listsRailState,
            rowRequesters = railRowRequesters,
            observation = observation,
            sortRequester = sortRequester,
            focusManager = focusManager,
            recordTrace = true
        )
    }

    Row(modifier = modifier.fillMaxWidth()) {
        RailListColumn(
            state = listsRailState,
            // Room at both ends, INSIDE the clip, for a focused row's grown
            // edge and glow: at scroll 0 the first row's drawn top is
            // `padding - overhang`, and no landing can give it that room - the
            // list is already at its start. The bottom is the landing margin
            // plus one row gap, because the landing can only bring the LAST row
            // (the create affordance, taller still with its field open) to that
            // margin if the list can scroll that far past it.
            //
            // KBFocusRowInset (16dp) is the theme's computed row room: the
            // 12dp glow the shared row cue draws plus the ~1% of its own height
            // KBFocusRow grows a row by per side. These rows are shorter than
            // that bound - a 60dp list row overhangs by ~9dp at this rail's 8dp
            // glow, and the 130dp create field by ~10dp - so 16dp clears both
            // with room to spare, and 12dp (the floor) would not.
            contentPadding = PaddingValues(
                top = KBFocusRowInset,
                bottom = KBFocusRowInset + 8.dp
            ),
            // The rail is a fixed 280dp column, so it must NOT chain a
            // `fillMaxSize()` after `width(280.dp)`. Modifiers are wrapper
            // nodes and the FIRST size modifier sets the exact width it wraps,
            // so the chain happened to resolve to 280dp here; `fillMaxHeight()`
            // states the intent (fixed width, fill the row's height) and cannot
            // drift into filling the row's width if the order is ever touched.
            modifier = Modifier
                .width(280.dp)
                .fillMaxHeight()
        ) {
            // Keyed on the list's own identity, not on its LibraryList.id: two
            // shelves can share that one number, and a key used twice is a
            // fatal crash in a lazy list (ANDROID-T). See libraryListRowKey.
            itemsIndexed(
                lists,
                key = { _, list -> libraryListRowKey(list) }
            ) { index, list ->
                var focused by remember { mutableStateOf(false) }
                // F3b: by the list's IDENTITY, not its id - a BingeCat row's id
                // is its slot in the snapshot, so a stale selection after a
                // delete used to highlight the row that shifted into that slot.
                val selected = list.sameListAs(selectedList)
                val rowKey = libraryListRowKey(list)
                val rowRequester = remember(rowKey) { FocusRequester() }
                railRowRequesters[rowKey] = rowRequester
                if (focused) {
                    observation.onRailFocus(rowKey, index, true)
                }
                DisposableEffect(rowKey) {
                    onDispose { observation.onRailFocus(rowKey, index, false) }
                }
                // The manage gesture: rename and delete for a list this app
                // can actually change - a local list, or one of the accounts'
                // own managed lists. A source with neither (Simkl) gets no
                // press rather than a menu of refusals.
                // Always present: the dialog holds "Show on Home" for every
                // source, and gates rename/delete itself on canManageList.
                val onRowLongPress: (() -> Unit) = { onListLongPress(list) }
                Surface(
                    onClick = { onListSelect(list) },
                    shape = ClickableSurfaceDefaults.shape(
                        shape = KBShapeRow
                    ),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = when {
                            selected -> KBSelectedFill
                            focused -> KBSurfaceRaised
                            else -> KBPlateSurface
                        },
                        contentColor = KBTextHi,
                        // Stated, not inherited: the tv-material3 default for a
                        // focused surface is the theme's `primary`, which here
                        // is the accent - so a focused list row filled lime and
                        // its title (near-white) disappeared, leaving only the
                        // grey count line readable on top of it. This rail was
                        // the one surface in the app that left that default in
                        // place; every other row carries focus with the accent
                        // border and glow over a raised fill.
                        focusedContainerColor = if (selected) {
                            KBSelectedFill
                        } else {
                            KBSurfaceRaised
                        },
                        focusedContentColor = KBTextHi
                    ),
                    // A rail row, so it takes the row step of the shared focus
                    // scale -- and the press-in every other row in the app
                    // has. It previously changed container color only, which
                    // left the list rail the one place a Select press did
                    // nothing at all.
                    scale = ClickableSurfaceDefaults.scale(
                        focusedScale = KBFocusRow,
                        pressedScale = KBFocusPressed
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(
                            border = BorderStroke(
                                1.dp,
                                if (selected) KBSelectedBorder else KBHairline
                            ),
                            shape = KBShapeRow
                        ),
                        focusedBorder = Border(
                            border = KBFocusBorder,
                            shape = KBShapeRow
                        )
                    ),
                    glow = ClickableSurfaceDefaults.glow(
                        focusedGlow = rememberSettledGlow(
                            focused = focused,
                            elevation = KBFocusGlowSmall
                        )
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(rowRequester)
                        .testTag("library-list-row-$index")
                        // A select-held gesture, so the row keeps its press and
                        // its focus: the modifier swallows only the long KeyUp
                        // (see KBCard), which is what leaves the short press
                        // opening the list as it always did.
                        .then(rememberLongPressModifier(onRowLongPress))
                        .onFocusChanged {
                            focused = it.isFocused
                            observation.onRailFocus(rowKey, index, it.isFocused)
                        }
                        // Explicit rail legs: the top row's Up returns to the
                        // sort landing chip; Right enters the item grid's first
                        // visible card (or stays on the rail when it has none).
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) {
                                false
                            } else {
                                when (event.key) {
                                    Key.DirectionUp -> if (index == 0) {
                                        onUpToSort()
                                        true
                                    } else {
                                        false
                                    }
                                    Key.DirectionRight -> {
                                        if (latestListItems.value.isNotEmpty()) {
                                            val itemsAtPress = latestListItems.value
                                            val token = landingGeneration()
                                            val context = LibraryFocusPressContext(
                                                event = "rail-right",
                                                filter = LibraryFilter.LISTS,
                                                sort = latestSort.value,
                                                items = itemsAtPress.size,
                                                cancelled = { landingGeneration() != token }
                                            )
                                            scope.launch {
                                                landLibraryGrid(
                                                    context = context,
                                                    currentItems = { latestListItems.value },
                                                    gridState = gridState,
                                                    cardFocusRequesters = cardFocusRequesters,
                                                    observation = observation,
                                                    sortRequester = sortRequester,
                                                    focusManager = focusManager,
                                                    policy = LibraryGridPolicy.FirstVisible
                                                )
                                            }
                                        } else {
                                            val reason = when {
                                                typeEmptyText != null -> "type-emptied"
                                                loading || listLoading -> "loading"
                                                else -> "empty"
                                            }
                                            val observed = observation.focusedRailIndex
                                                ?.let { "row-$it" } ?: "none"
                                            traceLibraryFocus(
                                                event = "rail-right",
                                                filter = LibraryFilter.LISTS,
                                                sort = latestSort.value,
                                                items = 0,
                                                target = "none",
                                                index = null,
                                                attempts = 0,
                                                via = "stay",
                                                observed = observed,
                                                result = "stay",
                                                reason = reason
                                            )
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            }
                        }
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = list.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            // Never the accent: a selected row is already an
                            // accent wash (34% under the D-pad), so an accent
                            // title was one colour on one colour - the focused
                            // first row whose photo showed only its count line
                            // ("50 titles · BingeCat", 2026-11-05). Selection is
                            // carried by the wash, the accent focus border and
                            // the bold weight; the title is the same light tone
                            // in every state, exactly like the chips' labels.
                            color = KBTextHi,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val onHome = pinsNamingList(
                            homeRailPins,
                            list.source.name,
                            libraryHomeRailIdSpellings(list),
                            list.name
                        ).isNotEmpty()
                        Text(
                            // Count and source from the one wording module, which
                            // names the OWNER of a saved community list as well as
                            // its vendor (spec F5): the row sits among the viewer's
                            // own lists, and an unowned line would read as one.
                            text = list.controlSummary +
                                if (onHome) " · On Home" else "",
                            style = MaterialTheme.typography.labelSmall,
                            // Brighter while the row is the one under the remote:
                            // the count line is the line the photo showed
                            // surviving on the old lime fill, so it must not be
                            // the OTHER line that goes dim now that the fill is
                            // dark again.
                            color = if (focused || selected) {
                                KBTextHi
                            } else {
                                KBTextLo
                            }
                        )
                    }
                }
            }

            // Create-list affordance at the bottom of the rail.
            item(key = "create_list") {
                if (showCreateField) {
                    Column {
                        // Which account the new list goes on. Drawn above the
                        // field so the destination is chosen before the name is
                        // typed; a single-source rail (local only) draws nothing
                        // extra and behaves exactly as it always did.
                        if (createSources.size > 1) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                createSources.forEach { source ->
                                    LibraryFilterChip(
                                        label = libraryCreateSourceLabelLocalized(source),
                                        selected = createSource == source,
                                        onClick = { createSource = source }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        KBTextField(
                            value = newListName,
                            onValueChange = { newListName = it },
                            placeholder = stringResource(R.string.library_picker_new_list_placeholder),
                            modifier = Modifier.fillMaxWidth(),
                            onDone = {
                                if (newListName.isNotBlank()) {
                                    onCreateList(createSource, newListName)
                                    newListName = ""
                                    onShowCreateFieldChange(false)
                                }
                            }
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        LibraryFilterChip(
                            label = stringResource(R.string.library_picker_create),
                            selected = false,
                            // A blank name is disabled rather than refused after
                            // the press: the same rule the picker's create row
                            // follows.
                            onClick = {
                                if (newListName.isNotBlank()) {
                                    onCreateList(createSource, newListName)
                                    newListName = ""
                                    onShowCreateFieldChange(false)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    LibraryFilterChip(
                        label = stringResource(R.string.library_new_list),
                        selected = false,
                        onClick = { onShowCreateFieldChange(true) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                // F18: import a curated TVDB list as a local snapshot list.
                if (showTvdbField) {
                    KBTextField(
                        value = tvdbListId,
                        onValueChange = { value ->
                            tvdbListId = value.filter { it.isDigit() }
                        },
                        placeholder = stringResource(R.string.library_tvdb_list_id),
                        modifier = Modifier.fillMaxWidth(),
                        onDone = {
                            val id = tvdbListId.toIntOrNull()
                            if (id != null) {
                                onImportTvdbList(id)
                                tvdbListId = ""
                                onShowTvdbFieldChange(false)
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LibraryFilterChip(
                        label = stringResource(R.string.action_import),
                        selected = false,
                        onClick = {
                            val id = tvdbListId.toIntOrNull()
                            if (id != null) {
                                onImportTvdbList(id)
                                tvdbListId = ""
                                onShowTvdbFieldChange(false)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LibraryFilterChip(
                        label = stringResource(R.string.library_import_tvdb_list),
                        selected = false,
                        onClick = { onShowTvdbFieldChange(true) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(20.dp))

        ItemGrid(
            items = listItems,
            emptyText = when {
                loading && selectedList == null -> stringResource(R.string.library_picker_loading)
                // m5: with no lists at all there is nothing to select, so "Select
                // a list on the left" pointed at an empty rail and named no way
                // out. The only path forward is the + NEW LIST chip above it.
                selectedList == null && lists.isEmpty() ->
                    stringResource(R.string.library_no_lists_left)
                selectedList == null ->
                    stringResource(R.string.library_select_list_left)
                // F2: BEFORE the empty sentence, or a switch reads as "this
                // list is empty" while its rows are still arriving.
                listLoading -> stringResource(R.string.library_loading_list)
                // Library L1: a read that did not answer is not an empty list
                // (BingeCat's >1,000-row walk and any failed page both answer
                // nothing, and used to draw the sentence below).
                listReadFailed -> stringResource(R.string.library_list_load_failed)
                // F4: the list HAS rows, the type chips hid them all - the
                // narrower reason, so it names it rather than claiming an
                // empty list.
                typeEmptyText != null -> typeEmptyText
                else -> when {
                    selectedList?.source?.let {
                        it.isTraktShelf || it.isSimklShelf ||
                            it == com.kennyb1201.kbstream.data.library.LibrarySource.SIMKL_LIST
                    } == true ->
                        libraryListEmptyTextLocalized(selectedList)
                    else -> stringResource(R.string.library_empty_generic)
                }
            },
            // The wait the copy names is the list's own, so the status plate
            // draws the spinner for it.
            loading = loading || listLoading,
            sourceLabel = { it.source.label },
            onItemClick = onItemClick,
            onItemLongClick = onItemLongClick,
            onSetWatched = onSetWatched,
            cardFocusRequesters = cardFocusRequesters,
            ratings = ratings,
            watchedKeys = watchedKeys,
            partiallyWatchedKeys = partiallyWatchedKeys,
            gridState = gridState,
            returnTarget = returnTarget,
            returnFocusRequester = returnFocusRequester,
            onReturnHandled = onReturnHandled,
            focusObservation = observation,
            sortRequester = sortRequester,
            landingGeneration = landingGeneration,
            traceFilter = LibraryFilter.LISTS,
            traceSort = sort,
            onUpFromTopRow = onUpToSort,
            onLeftFromStart = {
                val itemsAtPress = latestListItems.value.size
                val token = landingGeneration()
                val context = LibraryFocusPressContext(
                    event = "grid-left",
                    filter = LibraryFilter.LISTS,
                    sort = latestSort.value,
                    items = itemsAtPress,
                    cancelled = { landingGeneration() != token }
                )
                scope.launch {
                    landLibraryRail(
                        context = context,
                        currentLists = { latestLists.value },
                        selectedList = { latestSelectedList.value },
                        railState = listsRailState,
                        rowRequesters = railRowRequesters,
                        observation = observation,
                        sortRequester = sortRequester,
                        focusManager = focusManager,
                        recordTrace = true
                    )
                }
            },
            // Takes the remaining width beside the list rail; fillMaxSize
            // inside a Row measured against the whole row.
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * The personal-lists rail's column: a [LazyColumn] that lands a focused row with
 * the room its focus cue needs on both sides (see
 * [SportsCardBringIntoViewSpec]).
 *
 * The default landing reads the focused row's LAYOUT rectangle and counts it
 * visible the moment it fits the viewport, so a row the D-pad scrolls to came to
 * rest with its grown edge and its glow sheared flat along the column's clip -
 * the first row's top, and the + NEW LIST affordance's whole bottom edge that
 * the photo showed half-cut (2026-11-05). `contentPadding` cannot fix that on
 * its own: it sits inside the clip, and only a bring-into-view spec is handed
 * the viewport to inset. The same switch Home's rail column, the sports hub and
 * the detail screen throw - supplied around the list, so the poster grid beside
 * it keeps its own landing.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RailListColumn(
    // Hoisted so the frame meter can watch the rail it draws (see the LISTS
    // pane's `TrackScrollFrames`). The state is the one the column would have
    // made for itself - a plain [rememberLazyListState] at the call site - so
    // nothing about the rail's scrolling changes here.
    state: LazyListState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit
) {
    val density = LocalDensity.current
    val rowBringIntoViewSpec = remember(density) {
        SportsCardBringIntoViewSpec(
            insetPx = with(density) { KBFocusRowInset.toPx() },
            // This rail's rows carry the small glow, not the shared card's -
            // the landing has to account for what is actually drawn past the
            // layout rect.
            glowPx = with(density) { KBFocusGlowSmall.toPx() },
            // Rail rows grow by the row step of the shared focus scale, and the
            // scale pivots at the centre: half the growth lands on each edge.
            focusedScale = KBFocusRow
        )
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoViewSpec) {
        LazyColumn(
            state = state,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = contentPadding,
            modifier = modifier,
            content = content
        )
    }
}

@Composable
private fun LibraryPosterCard(
    item: LibraryItem,
    sourceLabel: String,
    rating: Double?,
    isWatched: Boolean,
    isPartiallyWatched: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onSetWatched: (LibraryItem, Boolean) -> Unit = { _, _ -> },
    // Stable semantics tag on the focusable poster surface for the D-pad walk
    // test. Null elsewhere so no other screen grows a node.
    testTag: String? = null,
    // Observed focus target for landing verdicts and the library-focus trace.
    focusObservation: LibraryFocusObservation? = null,
    focusKey: String? = null,
    // Requesters ride the focusable poster surface itself, beside its click
    // action and test tag - never a non-focusable wrapper column.
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier
) {
    val posterSize = rememberPosterSize()
    val menuActions = rememberPosterCardMenuActions(
        libraryTarget = LibraryAddTarget(
            mediaType = item.mediaType,
            imdbId = item.imdbId,
            tmdbId = item.tmdbId,
            title = item.title,
            year = item.year,
            posterUrl = item.posterUrl
        ),
        hideTarget = hideTarget(
            item.title,
            item.mediaType,
            item.posterUrl,
            listOf(item.imdbId, item.tmdbId?.toString()),
            year = item.year
        ),
        watched = isWatched,
        partiallyWatched = isPartiallyWatched,
        hasReminder = isSeriesType(item.mediaType),
        onClick = onClick,
        onMarkWatched = { onSetWatched(item, true) },
        onMarkUnwatched = { onSetWatched(item, false) }
    )
    // The tile's own focus drives the caption marquee below.
    var focused by remember { mutableStateOf(false) }
    if (focusKey != null) {
        DisposableEffect(focusKey) {
            onDispose {
                if (focused) focusObservation?.onCardFocus(focusKey, false)
            }
        }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        // Fills the grid cell (a grid picks the cell width), so the caption
        // sits under the poster instead of being measured against a width the
        // cell may not have.
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged {
                focused = it.hasFocus
                if (focusKey != null) {
                    focusObservation?.onCardFocus(focusKey, it.hasFocus)
                }
            }
            .then(modifier)
    ) {
        Box {
            GlobalPosterCard(
                posterUrl = item.posterUrl,
                contentDescription = item.title,
                isWatched = isWatched,
                isPartiallyWatched = isPartiallyWatched,
                onClick = onClick,
                onLongClick = onLongClick,
                semanticsActions = menuActions,
                posterWidth = posterSize.width,
                posterHeight = posterSize.height,
                // A tracker row carries only a poster URL; the shared resolver
                // fills in the backdrop + clearlogo for the landscape shape.
                artId = item.navigationId,
                artType = item.mediaType,
                modifier = Modifier
                    // Same shared key the Library hands to Detail, so a poster
                    // flies into the hero instead of the grid hard-cutting.
                    // navigationId is null for rows with no TMDB id, and those
                    // cannot navigate at all, so the empty key is never a match.
                    .heroSourceElement(item.mediaType, item.navigationId.orEmpty())

                    .then(
                        if (testTag == null) {
                            Modifier
                        } else {
                            Modifier
                                .testTag(testTag)
                                .semantics { contentDescription = item.title }
                        }
                    )
                    .then(focusModifier)
            )
            // The source badge rides ON the poster, not below the captions:
            // D-pad focus scrolls the focusable poster into view on the last
            // row, which left a trailing caption/source line clipped off the
            // bottom edge with no way to reach it. Keeping the badge inside
            // the poster keeps tracker origin visible on every row.
            com.kennyb1201.kbstream.ui.components.KBBadgePill(
                text = sourceLabel,
                contentColor = KBTextLo,
                solid = true,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
            )
        }

        // Captions go through the shared PosterCaptions block so the
        // Settings toggles (poster titles / years / star ratings) behave
        // here exactly like on every other screen.
        PosterCaptions(
            title = item.title,
            year = item.year?.toString(),
            rating = rating,
            focused = focused,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}
