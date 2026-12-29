package com.kennyb1201.kbstream.ui.mobile

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.LibraryList
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import com.kennyb1201.kbstream.data.simkl.simklItemUrl
import com.kennyb1201.kbstream.ui.browse.BrowseReturnFocus
import com.kennyb1201.kbstream.ui.browse.BrowseReturnTarget
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import com.kennyb1201.kbstream.ui.components.heroSourceOnPress
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.rememberGlobalLandscape
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyGridState
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.PhonePullRefresh
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.components.touch.TouchGlobalPosterTile
import com.kennyb1201.kbstream.ui.components.isSeriesType
import com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions
import com.kennyb1201.kbstream.ui.components.touch.TouchPosterCaptions
import com.kennyb1201.kbstream.ui.components.LandscapeArtRequest
import com.kennyb1201.kbstream.ui.components.PrefetchLandscapeAhead
import com.kennyb1201.kbstream.ui.components.WarmGridAhead
import com.kennyb1201.kbstream.ui.components.touch.rememberTouchPosterSize
import com.kennyb1201.kbstream.ui.components.touch.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.touch.TouchChoiceChip
import com.kennyb1201.kbstream.ui.library.LIBRARY_BROWSE_SCREEN_KEY
import com.kennyb1201.kbstream.data.library.LibraryHomeRails
import com.kennyb1201.kbstream.data.library.controlSummary
import com.kennyb1201.kbstream.data.library.libraryHomeRailIdSpellings
import com.kennyb1201.kbstream.data.library.libraryHomeRailPinFor
import com.kennyb1201.kbstream.data.library.pinsNamingList
import com.kennyb1201.kbstream.data.library.removeActionLabel
import com.kennyb1201.kbstream.data.library.sameListAs
import com.kennyb1201.kbstream.ui.library.LibraryCalendarEntry
import com.kennyb1201.kbstream.ui.library.LibraryCalendarPane
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.kennyb1201.kbstream.ui.history.HistoryNavigation
import com.kennyb1201.kbstream.ui.library.LibraryFilter
import com.kennyb1201.kbstream.ui.library.LibrarySort
import com.kennyb1201.kbstream.ui.library.LibraryViewModel
import com.kennyb1201.kbstream.ui.library.libraryCreateSourceLabelLocalized
import com.kennyb1201.kbstream.ui.library.libraryRemoveConfirmActionLocalized
import com.kennyb1201.kbstream.ui.library.libraryRenameUnavailableNoteLocalized
import com.kennyb1201.kbstream.ui.library.libraryRemoveConfirmBodyLocalized
import com.kennyb1201.kbstream.ui.library.libraryRemoveConfirmTitleLocalized
import com.kennyb1201.kbstream.ui.library.libraryListLocationLocalized
import com.kennyb1201.kbstream.ui.library.libraryListsWithCounts
import com.kennyb1201.kbstream.ui.library.libraryTypeEmptyTextLocalized
import com.kennyb1201.kbstream.ui.library.libraryTypeFilterLabelLocalized
import com.kennyb1201.kbstream.ui.search.TitleTypeFilter
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBSelectedBorder
import com.kennyb1201.kbstream.ui.theme.KBSelectedFill
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme
import kotlinx.coroutines.delay

/**
 * Library, for a finger.
 *
 * The TV page is one strip of chips over a poster grid, with a side rail for
 * personal lists. The phone keeps every piece of that - the same
 * activity-scoped [LibraryViewModel], the same hidden-title filter, the same
 * four filters, the UNWATCHED toggle, the four sort fields with their
 * direction, the same per-source menus and the same delete confirmation - and
 * lays it out as one vertical grid whose header, chip strips and list rail
 * span the full width.
 *
 * The grid is the ROOT scrollable on purpose: a `LazyVerticalGrid` with
 * full-span header items is the touch-native shape here, whereas a column with
 * a nested grid would give the page two scrollbars.
 *
 * What is ported, not just listed:
 *
 *  - **return-to-poster**: a tap records the same [BrowseReturnTarget] the TV
 *    grid records, so backing out of a Detail page reopens the library on the
 *    poster that was pressed (scrolled to it, without a D-pad to focus);
 *  - **personal lists**: the rail becomes a vertical list of lists with their
 *    counts and source, and a selected row highlights. A long-press opens the
 *    row's actions - rename where the source allows it, SHOW ON HOME / HIDE
 *    FROM HOME for any list, and a confirmed delete for a list this device
 *    owns - and "+ NEW LIST" opens an inline name field;
 *  - **the menu**: Go to Details, watched-independent hide, Add to list, and
 *    the per-source removal row - from this list, from the library, or from a
 *    Simkl watchlist (the TV's real removal; a Simkl LIST entry has no removal
 *    API, so it keeps only the attribution link);
 *  - **a row with no ids** says so instead of swallowing the tap: a tracker
 *    entry can carry only a title and a poster, and those have no detail page.
 *
 * The TV's focus plumbing (per-card requesters, successor keys, the return
 * focus loop) has no phone twin: hiding or removing a card just removes it.
 */
@Composable
private fun LibraryHistoryShelfMobile(
    items: List<LibraryItem>,
    watchedKeys: Set<String>,
    partiallyWatchedKeys: Set<String>,
    openHistory: () -> Unit,
    onItemClick: (String, String) -> Unit
) {
    val scroll = rememberScrollState()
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
            .padding(top = 6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.history_shelf_title),
                color = KBAccent,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.history_open),
                color = KBAccent,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .focusRequester(historyDoorFocus)
                    .clickable(onClick = openHistory)
                    .padding(vertical = 4.dp, horizontal = 6.dp)
            )
        }
        if (items.isEmpty()) {
            Text(
                text = stringResource(R.string.history_shelf_empty),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scroll)
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items.forEach { item ->
                    val id = item.navigationId ?: return@forEach
                    val isWatched = item.watchedKeyCandidates().any { it in watchedKeys }
                    val isPartial = item.watchedKeyCandidates().any { it in partiallyWatchedKeys }
                    Column(
                        modifier = Modifier
                            .width(96.dp)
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

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreenMobile(
    onItemClick: (mediaType: String, id: String) -> Unit,
    onOpenHistory: (() -> Unit)? = null,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    MobileTheme {
        val context = LocalContext.current
        val libraryResources = androidx.compose.ui.platform.LocalResources.current
        // This phone's downloads, so a tile can say the title is here offline
        // (spec §4.4: the badge appears where the surface renders badges, and a
        // library tile already renders the watched marker, so it is one of
        // them). Held as state rather than read per tile from the store, so a
        // download that finishes while the grid is up redraws it.
        val downloads = rememberDownloadRecords()
        // The titles that are here offline, resolved ONCE per download-list
        // change. Each tile used to ask the question by scanning every download
        // record (downloadsHaveAny), so a grid of N tiles over M records paid
        // N x M per composition - and a fling recomposes as it goes.
        val completedDownloadKeys = remember(downloads) {
            downloads.asSequence()
                .filter { record -> record.state.isComplete }
                .map { record -> record.mediaKey }
                .toSet()
        }

        val stateRaw by viewModel.uiState.collectAsStateWithLifecycle()
        // A hidden title leaves My List, the merged All list and every personal
        // list at once - the TV's filter, applied to the same four lists.
        val hiddenTitleKeys = rememberHiddenTitleKeys()
        fun hiddenItem(item: LibraryItem): Boolean =
            HiddenTitles.hides(
                hiddenTitleKeys,
                item.mediaType,
                item.title,
                item.year,
                item.imdbId,
                item.tmdbId?.toString()
            )
        val state = remember(stateRaw, hiddenTitleKeys) {
            val filtered = stateRaw.copy(
                localItems = stateRaw.localItems.filterNot(::hiddenItem),
                allItems = stateRaw.allItems.filterNot(::hiddenItem),
                watchlistItems = stateRaw.watchlistItems.filterNot(::hiddenItem),
                selectedListItems = stateRaw.selectedListItems.filterNot(::hiddenItem),
                historyShelfItems = stateRaw.historyShelfItems.filterNot(::hiddenItem)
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

        // One grid per filter, exactly as on TV: switching filters is a new
        // list, and the old scroll offset means nothing in it. `key` gives each
        // filter its own slot in the saveable registry, so a ROTATION keeps the
        // position inside the filter on screen while a filter switch still
        // starts at the top.
        val gridState = key(state.filter) { rememberIdleLazyGridState() }
        TrackScrollFrames(label = "library", state = gridState)
        var returnTarget by remember { mutableStateOf<BrowseReturnTarget?>(null) }

        var menuItem by remember { mutableStateOf<LibraryItem?>(null) }
        var listMenu by remember { mutableStateOf<LibraryList?>(null) }
        var listPendingDelete by remember { mutableStateOf<LibraryList?>(null) }
        var listPendingRename by remember { mutableStateOf<LibraryList?>(null) }
        var renameListDraft by remember { mutableStateOf("") }
        // Bumped when a pin changes, so the menu's SHOW ON HOME / REMOVE FROM
        // HOME row re-reads the store instead of drawing the state it had when
        // it opened.
        var homeRailRevision by remember { mutableIntStateOf(0) }
        var showCreateField by remember { mutableStateOf(false) }
        var newListName by remember { mutableStateOf("") }
        // F18: the TVDB list import field.
        var showTvdbField by remember { mutableStateOf(false) }
        var tvdbListId by remember { mutableStateOf("") }
        // Where the field's CREATE goes, the same choice the TV rail offers.
        // Local is the default because it is the one source that always exists,
        // so a viewer with no account connected sees the field they always had.
        var createSource by remember { mutableStateOf(LibrarySource.LOCAL_LIST) }
        var notice by remember { mutableStateOf<String?>(null) }

        // A list write that failed, said out loud through the shell's one
        // transient message - the same channel the TV rail reads
        // (`LibraryScreen`'s listFeedback). A create, rename or delete is a
        // remote request behind a field or dialog that has already closed, so
        // without this the refusal is indistinguishable from success.
        val listFeedback = rememberKBFeedback()
        LaunchedEffect(state.listActionMessage) {
            val message = state.listActionMessage ?: return@LaunchedEffect
            listFeedback.show(message)
            viewModel.clearListActionMessage()
        }

        // A row with no ids has no detail page; say so instead of a dead tap.
        LaunchedEffect(notice) {
            if (notice != null) {
                delay(2500)
                notice = null
            }
        }

        LaunchedEffect(Unit) {
            // The Home Upcoming header's shortcut (see LibraryCalendarEntry):
            // arriving on the Calendar pane rather than on a poster grid.
            if (LibraryCalendarEntry.consume()) {
                viewModel.setFilter(LibraryFilter.CALENDAR)
                return@LaunchedEffect
            }

            // Re-read the list on every visit: the ViewModel is activity-scoped,
            // and without this a title added from a Detail page (or removed
            // here) never appeared.
            viewModel.refresh()
            // Then read back where this page's Detail was opened from, if it
            // was opened from here.
            returnTarget = BrowseReturnFocus.consume(LIBRARY_BROWSE_SCREEN_KEY)
        }

        val items = remember(state) {
            when (state.filter) {
                LibraryFilter.ALL -> state.allItems
                LibraryFilter.MY_LIST -> state.localItems
                LibraryFilter.WATCHLIST -> state.watchlistItems
                LibraryFilter.LISTS -> state.selectedListItems
                // The calendar draws itself in one full-span cell below; it
                // has no poster rows to feed this grid.
                LibraryFilter.CALENDAR -> emptyList()
            }
        }

        // Puts the grid back on the poster the viewer pressed. The rows can
        // land after this grid composes (the refresh is in flight), so the
        // record is held until the item is in the list.
        // Where the POSTERS start in the grid. scrollToItem takes an item
        // index, and this grid puts full-span items in front of them (header,
        // filter row, sort row, and the lists row under FILTER=LISTS), so the
        // old items-index target landed that many cells BEFORE the tapped
        // poster - typically a row early. ActorScreenMobile does the same
        // accounting explicitly.
        val posterOffset = 3 + if (state.filter == LibraryFilter.LISTS) 1 else 0

        LaunchedEffect(returnTarget, items, posterOffset) {
            val target = returnTarget ?: return@LaunchedEffect
            val index = items.indexOfFirst {
                LocalLibraryStore.dedupeKey(it) == target.itemId
            }.takeIf { it >= 0 }
                ?: target.position.takeIf { it in items.indices }
                ?: return@LaunchedEffect
            runCatching { gridState.scrollToItem(posterOffset + index) }
            returnTarget = null
        }

        fun openItem(item: LibraryItem, index: Int) {
            val navigationId = item.navigationId
            if (navigationId == null) {
                notice = libraryResources.getString(
                    R.string.library_no_details_page,
                    item.title
                )
                return
            }
            BrowseReturnFocus.record(
                BrowseReturnTarget(
                    screenKey = LIBRARY_BROWSE_SCREEN_KEY,
                    itemId = LocalLibraryStore.dedupeKey(item),
                    position = index
                )
            )
            onItemClick(item.mediaType, navigationId)
        }

        // The type-empty sentence (spec 2026-11-29, F4): only when the type
        // chips are what emptied the view - a view that HAS rows, all hidden -
        // and never over a load still arriving or a read that failed.
        val typeEmptyText =
            if (state.filter in state.typeFilterEmptied) {
                libraryTypeEmptyTextLocalized(state.typeFilter)
            } else {
                null
            }

        val emptyText = when (state.filter) {
            LibraryFilter.ALL -> if (state.loading) {
                stringResource(R.string.library_loading)
            } else if (typeEmptyText != null) {
                typeEmptyText
            } else {
                stringResource(R.string.library_nothing_here_yet_long_press_any_poster)
            }

            LibraryFilter.MY_LIST -> if (state.loading) {
                stringResource(R.string.library_loading)
            } else if (typeEmptyText != null) {
                typeEmptyText
            } else {
                stringResource(R.string.library_your_list_is_empty_long_press_any)
            }

            // The TV pane's own sentence, not a second copy of it: waiting,
            // unreachable, not connected and genuinely empty are four different
            // answers, and the phone used to collapse all four into one
            // finished-looking empty sentence (see
            // [libraryWatchlistEmptyText]).
            LibraryFilter.WATCHLIST ->
                com.kennyb1201.kbstream.ui.library.libraryWatchlistEmptyTextLocalized(
                loading = state.loading,
                remoteLoading = state.remoteLoading,
                simklConnected = state.simklConnected,
                mdbListConfigured = state.mdbListConfigured,
                traktConnected = state.traktConnected,
                failed = state.failedRemotes,
                typeEmptyText = typeEmptyText
            )

            LibraryFilter.LISTS -> when {
                state.loading && state.selectedList == null ->
                    stringResource(R.string.library_picker_loading)
                // m5: the phone's half of the TV label - an empty rail made
                // "Select a list above." a pointer to nothing with no way out.
                state.selectedList == null && state.lists.isEmpty() ->
                    stringResource(R.string.library_no_lists_above)
                state.selectedList == null ->
                    stringResource(R.string.library_select_list_above)
                // F2: BEFORE the empty sentence - a switch clears the rows
                // first, so the phone drew "This list is empty" over a list
                // whose rows were still arriving.
                state.listLoading -> stringResource(R.string.library_loading_list)
                // Library L1, the TV sentence: a read that did not answer is
                // not an empty list.
                state.listReadFailed -> stringResource(R.string.library_list_load_failed)
                // F4: the list has rows, the type chips hid them all.
                typeEmptyText != null -> typeEmptyText
                else -> when {
                    state.selectedList?.source?.let {
                        it.isTraktShelf || it.isSimklShelf ||
                            it == com.kennyb1201.kbstream.data.library.LibrarySource.SIMKL_LIST
                    } == true ->
                        com.kennyb1201.kbstream.ui.library.libraryListEmptyTextLocalized(
                            state.selectedList
                        )
                    else -> stringResource(R.string.library_empty_generic)
                }
            }

            LibraryFilter.CALENDAR -> stringResource(R.string.library_calendar_loads_itself)
        }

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
        var pullRefreshing by remember { mutableStateOf(false) }
        LaunchedEffect(state.loading) {
            if (!state.loading) pullRefreshing = false
        }
        PhonePullRefresh(
            isRefreshing = pullRefreshing,
            onRefresh = {
                if (!pullRefreshing && !state.loading) {
                    pullRefreshing = true
                    viewModel.refresh(force = true)
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            // Round four F5: the next posters, decoded before the thumb reaches
            // them. Keyed on the grid's own content keys, because this grid's
            // index 0 is a header and its filter/sort strips are items too - an
            // index offset would warm the wrong row on any filter change. Sized
            // from the measured cell WIDTH and the tile's own 2:3 / 16:9 shape,
            // since the cell is taller than the artwork it holds.
            if (!landscape) {
                WarmGridAhead(
                    state = gridState,
                    entries = items.map { item ->
                        LocalLibraryStore.dedupeKey(item) to item.posterUrl
                    },
                    sizeFor = { cellWidth ->
                        IntSize(cellWidth, (cellWidth * 3) / 2)
                    }
                )
            } else {
                // Landscape instead (F5's enrichment half): the tile's art is a
                // resolve, not a url, so the upcoming titles' answers are filed
                // before their cells compose. Same request shape the tile builds
                // (see TouchGlobalPosterTile's artId/artType), so the memo keys
                // match.
                PrefetchLandscapeAhead(
                    state = gridState,
                    entries = items.map { item ->
                        LocalLibraryStore.dedupeKey(item) to
                            (item.tmdbId?.toString() ?: item.imdbId)?.let { artId ->
                                LandscapeArtRequest(id = artId, type = item.mediaType)
                            }
                    }
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 14.dp,
                    bottom = MobileNavClearanceDp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .mobileScrollbar(gridState)
            ) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.addons_library),
                            color = KBAccent,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        // The source line is the widest thing in this header
                        // (five connected services is a long string), and on a
                        // 360dp portrait screen the space left beside the title
                        // is not enough for it: sharing the title's row meant
                        // the last name - BINGECAT, last by reading order - went
                        // to the ellipsis, so a connected, mapped BingeCat never
                        // reached the screen. It gets its own full-width line
                        // under the title instead: the title keeps the left edge
                        // to itself, and a line too long for the screen wraps to
                        // a second one rather than dropping a label. No maxLines
                        // and no ellipsis here on purpose - an ellipsized source
                        // list is a lie about what the shelf can show.
                        //
                        // Reading order, the same as the TV: what the shelf
                        // always holds first, then the trackers, then the
                        // read-only feeds. Display only - the merge order
                        // underneath is the ViewModel's.
                        Text(
                            text = buildList {
                                add("LOCAL")
                                if (state.traktConnected) add(stringResource(R.string.library_trakt))
                                if (state.simklConnected) add(stringResource(R.string.library_simkl))
                                if (state.mdbListConfigured) add(stringResource(R.string.library_mdblist))
                                // Connected AND mapped, matching the
                                // Library section's own rule: an unmapped
                                // BingeCat has no rows to offer.
                                if (state.bingecatConnected) add("BINGECAT")
                            }.joinToString(" + "),
                            style = MaterialTheme.typography.labelMedium,
                            color = KBTextLo,
                            modifier = Modifier.fillMaxWidth()
                        )
                        // Spec F2, the phone's half: a mapped BingeCat whose
                        // session is gone is not "connected with no rows". Its
                        // lists cannot be read until the viewer reconnects, and
                        // the pinned rails are kept, so say so here rather than
                        // leaving an empty shelf to explain itself.
                        if (state.bingecatNeedsReconnect) {
                            Text(
                                text = stringResource(R.string.library_bingecat_needs_reconnecting_settings_bingecat_your_profi),
                                color = KBAccent,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        notice?.let { text ->
                            Text(
                                text = text,
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        LibraryHistoryShelfMobile(
                            items = state.historyShelfItems,
                            watchedKeys = state.watchedKeys,
                            partiallyWatchedKeys = state.partiallyWatchedKeys,
                            openHistory = { onOpenHistory?.invoke() },
                            onItemClick = onItemClick
                        )
                    }
                }

                item(key = "filters", span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Filter segment: a floating pill container of true-pill chips.
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KBShapePill)
                                .background(KBPillSurface)
                                .border(1.dp, KBHairline, KBShapePill)
                        ) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                items(LibraryFilter.entries, key = { "filter_${it.name}" }) { filter ->
                                    TouchChoiceChip(
                                        label = filter.label,
                                        selected = state.filter == filter,
                                        onClick = { viewModel.setFilter(filter) }
                                    )
                                }
                                if (state.filter != LibraryFilter.CALENDAR) {
                                    item(key = "unwatched") {
                                        TouchChoiceChip(
                                            label = if (state.hideWatched) {
                                                stringResource(R.string.library_watched_hidden)
                                            } else {
                                                stringResource(R.string.library_unwatched)
                                            },
                                            selected = state.hideWatched,
                                            onClick = { viewModel.toggleHideWatched() }
                                        )
                                    }
                                }
                            }
                        }
                        // Type segment: the TV strip's twin, hidden on CALENDAR.
                        if (state.filter != LibraryFilter.CALENDAR) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(KBShapePill)
                                    .background(KBPillSurface)
                                    .border(1.dp, KBHairline, KBShapePill)
                            ) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    items(
                                        TitleTypeFilter.entries,
                                        key = { "type_${it.name.lowercase()}" }
                                    ) { type ->
                                        TouchChoiceChip(
                                            label = libraryTypeFilterLabelLocalized(type),
                                            selected = state.typeFilter == type,
                                            onClick = { viewModel.setTypeFilter(type) }
                                        )
                                    }
                                }
                            }
                        }
                        // Sort segment: hidden on CALENDAR (Batch A5).
                        if (state.filter != LibraryFilter.CALENDAR) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KBShapePill)
                                .background(KBPillSurface)
                                .border(1.dp, KBHairline, KBShapePill)
                        ) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                items(LibrarySort.entries, key = { "sort_${it.name}" }) { sort ->
                                    val selected = state.sort == sort
                                    TouchChoiceChip(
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
                                        onClick = { viewModel.setSort(sort) }
                                    )
                                }
                            }
                        }
                        }
                    }
                }

                if (state.filter == LibraryFilter.CALENDAR) {
                    item(key = "calendar", span = { GridItemSpan(maxLineSpan) }) {
                        // The pane owns the rest of the viewport: its day list
                        // scrolls inside itself, and the grid only ever scrolls
                        // this one cell. `fillParentMaxHeight` is the grid's own
                        // measure of that viewport, so no device height is
                        // guessed at here.
                        // A bounded height is what the pane needs: its day
                        // list is the only scroller on the phone, so the cell
                        // holding it is sized off the window rather than left
                        // to the grid's own measurement.
                        val viewportHeight = LocalConfiguration.current.screenHeightDp.dp
                        LibraryCalendarPane(
                            onOpenDetails = { navigationId ->
                                onItemClick("series", navigationId)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(viewportHeight * 0.78f),
                            takeInitialFocus = false,
                            returnTarget = returnTarget,
                            onReturnHandled = { returnTarget = null }
                        )
                    }
                }

                if (state.filter == LibraryFilter.LISTS) {
                    // Batch D4: each list row is its own lazy grid cell, so a
                    // long rail does not compose every row in one column cell.
                    gridItems(
                        items = state.lists,
                        key = { list ->
                            "list-${list.source.name}-${list.remoteId ?: list.id}"
                        },
                        span = { GridItemSpan(maxLineSpan) }
                    ) { list ->
                        ListRow(
                            list = list,
                            // F3b: the list's identity, not its id -
                            // a BingeCat row's id is its slot in the
                            // snapshot.
                            selected = list.sameListAs(state.selectedList),
                            onClick = { viewModel.selectList(list) },
                            // Every row gets the menu, not only the ones
                            // this app can rename: "Show on Home" is an
                            // answer about this viewer's Home and needs
                            // no write to the service. Rename and delete
                            // stay gated inside the dialog.
                            onLongClick = { listMenu = list }
                        )
                    }
                    item(key = "list-controls", span = { GridItemSpan(maxLineSpan) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (showCreateField) {
                                // The create destinations, from what is actually
                                // connected - the TV rail's four, in its order and
                                // behind its gates: local always, Trakt when
                                // connected, MDBList when configured, BingeCat
                                // when connected AND mapped (an unmapped profile
                                // has no lists API to call). Simkl is absent by
                                // nature: its API exposes no custom lists at all.
                                val createSources = listOfNotNull(
                                    LibrarySource.LOCAL_LIST,
                                    LibrarySource.TRAKT_LIST.takeIf { state.traktConnected },
                                    LibrarySource.MDBLIST_LIST.takeIf { state.mdbListConfigured },
                                    LibrarySource.BINGECAT_LIST.takeIf { state.bingecatConnected }
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    // Drawn above the field so the destination is
                                    // chosen before the name is typed, as on TV.
                                    // A single-source Library draws nothing extra
                                    // and behaves exactly as it always did.
                                    //
                                    // FlowRow rather than a scroller: the last
                                    // destination must be on screen without a
                                    // swipe, which a horizontal strip would hide.
                                    if (createSources.size > 1) {
                                        FlowRow(
                                            horizontalArrangement =
                                                Arrangement.spacedBy(8.dp),
                                            verticalArrangement =
                                                Arrangement.spacedBy(8.dp)
                                        ) {
                                            createSources.forEach { source ->
                                                TouchChoiceChip(
                                                    label =
                                                        libraryCreateSourceLabelLocalized(source),
                                                    selected = createSource == source,
                                                    onClick = { createSource = source }
                                                )
                                            }
                                        }
                                    }
                                    KBTextField(
                                        value = newListName,
                                        onValueChange = { newListName = it },
                                        placeholder = stringResource(R.string.library_picker_new_list_placeholder),
                                        modifier = Modifier.fillMaxWidth(),
                                        onDone = {
                                            if (newListName.isNotBlank()) {
                                                viewModel.createList(createSource, newListName)
                                                newListName = ""
                                                showCreateField = false
                                            }
                                        }
                                    )
                                    KBButton(
                                        label = stringResource(R.string.library_picker_create),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        if (newListName.isNotBlank()) {
                                            viewModel.createList(createSource, newListName)
                                            newListName = ""
                                            showCreateField = false
                                        }
                                    }
                                }
                            } else {
                                KBButton(
                                    label = stringResource(R.string.library_new_list),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    showCreateField = true
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            // F18: import a curated TVDB list as a local snapshot.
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
                                            viewModel.importTvdbList(id)
                                            tvdbListId = ""
                                            showTvdbField = false
                                        }
                                    }
                                )
                                KBButton(
                                    label = stringResource(R.string.action_import),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    val id = tvdbListId.toIntOrNull()
                                    if (id != null) {
                                        viewModel.importTvdbList(id)
                                        tvdbListId = ""
                                        showTvdbField = false
                                    }
                                }
                            } else {
                                KBButton(
                                    label = stringResource(R.string.library_import_tvdb_list),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    showTvdbField = true
                                }
                            }
                        }
                    }
                }

                if (state.filter != LibraryFilter.CALENDAR && items.isEmpty()) {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            text = emptyText,
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                    }
                } else if (state.filter != LibraryFilter.CALENDAR) {
                    itemsIndexed(
                        items = items,
                        key = { _, item -> LocalLibraryStore.dedupeKey(item) },
                        // A library tile's shape follows its media type (a film
                        // and a series draw different captions), so the two are
                        // never asked to reuse each other's slot.
                        contentType = { _, item -> item.mediaType }
                    ) { index, item ->
                        androidx.compose.runtime.SideEffect {
                            com.kennyb1201.kbstream.data.reporting.RecompositionTrace.noteItem(
                                com.kennyb1201.kbstream.data.reporting
                                    .RecompositionTrace.SURFACE_LIBRARY,
                                android.os.SystemClock.elapsedRealtime()
                            )
                        }
                        // Once per tile, not three times: the watched-check, the
                        // eye badge and the offline mark are all asking about the
                        // same key list.
                        val candidates = item.watchedKeyCandidates()
                        val navigationId = item.navigationId
                        // The show's whole title, not one episode: a library row
                        // is the title, so any downloaded episode of it marks the
                        // row - a set lookup per candidate now, not a scan of
                        // every record.
                        val isDownloaded =
                            candidates.any { key -> key in completedDownloadKeys } ||
                                (navigationId != null && navigationId in completedDownloadKeys)
                        // Stable per-tile handlers and chain (perf spec
                        // 2026-11-22, item 4 remainder): the tile used to be
                        // handed fresh closures and a rebuilt modifier on every
                        // pass, and a paging grid recomposes its cells often.
                        // A local function is not a value, so the trait carries
                        // the call (the tile's own `item` is not shadowed).
                        val currentOpenItem =
                            rememberUpdatedState<(LibraryItem, Int) -> Unit> {
                                clicked, clickedIndex -> openItem(clicked, clickedIndex)
                            }
                        val tileClick = remember(item, index) {
                            { currentOpenItem.value(item, index) }
                        }
                        val tileLongClick = remember(item) { { menuItem = item } }
                        val heroModifier = Modifier.heroSourceOnPress(
                            item.mediaType,
                            item.navigationId.orEmpty()
                        )
                        val tileEntryMotion = kbAnimateItem()
                        val tileModifier = remember(heroModifier, tileEntryMotion) {
                            Modifier
                                // Removals and filter/sort changes stop
                                // teleporting the grid: a tile fading out and
                                // its neighbours closing the gap is the phone's
                                // whole point here.
                                .then(tileEntryMotion)
                                // The phone's poster -> Detail flight: a press
                                // is the source signal (a touch has no focus),
                                // the same hand-off Home's cards make.
                                .then(heroModifier)
                        }
                        LibraryTile(
                            item = item,
                            isDownloaded = isDownloaded,
                            modifier = tileModifier,
                            rating = state.ratings[LocalLibraryStore.dedupeKey(item)],
                            isWatched = candidates.any { key -> key in state.watchedKeys },
                            isPartiallyWatched =
                                candidates.any { key -> key in state.partiallyWatchedKeys },
                            onSetWatched = viewModel::setWatched,
                            onClick = tileClick,
                            onLongClick = tileLongClick
                        )
                    }
                }
            }

            // The row menu: the same rows the TV menu holds, over the touch
            // sheet.
            menuItem?.let { item ->
                val subtitle = listOfNotNull(
                    item.year?.toString(),
                    item.source.label
                ).joinToString(" · ")
                PosterContextMenu(
                    title = item.title,
                    subtitle = subtitle,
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
                        val fullyWatched = item.watchedKeyCandidates().any { it in state.watchedKeys }
                        val partiallyWatched =
                            item.watchedKeyCandidates().any { it in state.partiallyWatchedKeys }
                        if (!fullyWatched || partiallyWatched) {
                            add(
                                PosterContextAction(
                                    menuId = PosterMenuActionId.MARK_WATCHED,
                                    label = com.kennyb1201.kbstream.ui.components.watchedMenuLabel(
                                        false,
                                        item.mediaType
                                    )
                                ) {
                                    val selected = item
                                    menuItem = null
                                    viewModel.setWatched(selected, true)
                                }
                            )
                        }
                        if (fullyWatched || partiallyWatched) {
                            add(
                                PosterContextAction(
                                    menuId = PosterMenuActionId.MARK_UNWATCHED,
                                    label = com.kennyb1201.kbstream.ui.components.watchedMenuLabel(
                                        true,
                                        item.mediaType
                                    )
                                ) {
                                    val selected = item
                                    menuItem = null
                                    viewModel.setWatched(selected, false)
                                }
                            )
                        }
                        item.navigationId?.let { navigationId ->
                            add(
                                PosterContextAction(
                                    menuId = PosterMenuActionId.GO_TO_DETAILS,
                                    label = stringResource(R.string.action_go_to_details),
                                    description = stringResource(R.string.action_open_detail_page)
                                ) {
                                    val selected = item
                                    menuItem = null
                                    BrowseReturnFocus.record(
                                        BrowseReturnTarget(
                                            screenKey = LIBRARY_BROWSE_SCREEN_KEY,
                                            itemId = LocalLibraryStore.dedupeKey(selected),
                                            position = items.indexOf(selected)
                                        )
                                    )
                                    onItemClick(selected.mediaType, navigationId)
                                }
                            )
                        }

                        when (item.source) {
                            LibrarySource.LOCAL,
                            LibrarySource.MDBLIST_WATCHLIST,
                            LibrarySource.TRAKT_WATCHLIST,
                            // Step 3 gives BingeCat a watchlist remove, so the
                            // phone's menu offers it like the TV's.
                            LibrarySource.BINGECAT_WATCHLIST -> add(
                                PosterContextAction(
                                    menuId = PosterMenuActionId.LIBRARY_REMOVE,
                                    label = stringResource(R.string.library_remove_from_library),
                                    description =
                                        stringResource(R.string.library_remove_it_here_and_on_every_connected),
                                    isDestructive = true
                                ) {
                                    val selected = item
                                    menuItem = null
                                    viewModel.removeItem(selected)
                                }
                            )

                            LibrarySource.LOCAL_LIST,
                            LibrarySource.MDBLIST_LIST,
                            LibrarySource.TRAKT_LIST,
                            LibrarySource.TRAKT_COLLECTION,
                            LibrarySource.TRAKT_FAVORITES,
                            LibrarySource.SIMKL_LIST,
                            LibrarySource.BINGECAT_LIST -> add(
                                PosterContextAction(
                                    menuId = PosterMenuActionId.LIBRARY_REMOVE,
                                    label = stringResource(R.string.library_remove_from_this_list),
                                    description = item.listName?.let {
                                        stringResource(R.string.library_take_it_out_of, it)
                                    },
                                    isDestructive = true
                                ) {
                                    val selected = item
                                    menuItem = null
                                    viewModel.removeItem(selected)
                                }
                            )

                            // BingeCat's saved list (favorites) stays read-only,
                            // and no BingeCat row has a link out.
                            LibrarySource.BINGECAT_SAVED -> Unit

                            // Simkl's watchlist is writable now (as a
                            // `plantowatch` entry, and its list-only inverse on
                            // a removal), so this is a real Remove row - the
                            // TV's branch, which had it while the phone still
                            // drew "Managed on Simkl" over a row that only
                            // closed the menu.
                            LibrarySource.SIMKL_WATCHLIST -> add(
                                PosterContextAction(
                                    menuId = PosterMenuActionId.LIBRARY_REMOVE,
                                    label = stringResource(R.string.library_remove_from_simkl),
                                    description =
                                        stringResource(R.string.library_take_it_off_your_simkl_watchlist),
                                    isDestructive = true
                                ) {
                                    val selected = item
                                    menuItem = null
                                    viewModel.removeItem(selected)
                                }
                            )

                            // The list bucket has no removal API to call, so a
                            // Simkl list row keeps the explanatory copy (the
                            // sheet's attribution note) and no dead removal.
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
                                    val selected = item
                                    menuItem = null
                                    viewModel.removeItem(selected)
                                }
                            )

                            // An anime list's rows are the service's: no
                            // remove-from-list write exists for AniList, Kitsu
                            // or MAL, so the phone offers no dead removal either
                            // (the TV's branch, same reason).
                            LibrarySource.ANILIST_LIST,
                            LibrarySource.KITSU_LIST,
                            LibrarySource.MAL_LIST -> Unit
                        }

                        // Simkl's API rules: wherever Simkl data appears, name
                        // Simkl and link back to the page for THAT item - a bare
                        // link to simkl.com is explicitly not attribution. The
                        // id came in with the read itself, so this costs no
                        // request. The TV adds it the same way, outside its own
                        // per-source branch.
                        if (
                                                            item.source == LibrarySource.SIMKL_WATCHLIST ||
                                item.source == LibrarySource.SIMKL_LIST ||
                                item.source.isSimklShelf
                        ) {
                            simklItemUrl(
                                item.mediaType,
                                item.simklId,
                                item.simklSlug
                            )?.let { url ->
                                add(
                                    PosterContextAction(
                                        menuId = PosterMenuActionId.OPEN_ON_SIMKL,
                                        label = stringResource(R.string.detail_view_on_simkl),
                                        description =
                                            stringResource(R.string.detail_open_this_titles_page_on_simkl_com)
                                    ) {
                                        try {
                                            context.startActivity(
                                                Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse(url)
                                                )
                                            )
                                        } catch (_: ActivityNotFoundException) {
                                            // No browser on this device: the
                                            // row is a link out, so there is
                                            // nothing else to do.
                                        }
                                        menuItem = null
                                    }
                                )
                            }
                        }
                    },
                    onDismiss = { menuItem = null }
                )
            }

            // One row's actions: rename where the source allows it, pin it to
            // Home (any list can be a Home rail), delete where this device owns
            // it. The TV reaches the same three through its long-press menu.
            listMenu?.let { list ->
                Dialog(onDismissRequest = { listMenu = null }) {
                    KBDialogPanel(
                        title = list.name,
                        // A saved community list's summary names its owner as
                        // well as its source - the same line the TV dialog uses,
                        // from the same wording (ListControlWording).
                        subtitle = list.controlSummary
                    ) {
                        val pin = libraryHomeRailPinFor(list)
                        // Every pin that names this row, not just the spelling
                        // this build would write today - the TV's rule, on the
                        // phone's menu (spec F3, see pinsNamingList).
                        val pinsForRow = remember(
                            homeRailRevision,
                            list.id,
                            list.source,
                            list.remoteId,
                            list.name
                        ) {
                            pinsNamingList(
                                LibraryHomeRails.pins(context),
                                list.source.name,
                                libraryHomeRailIdSpellings(list),
                                list.name
                            )
                        }
                        val onHome = pinsForRow.isNotEmpty()
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (list.source.canManageList && !list.liked) {
                                KBButton(
                                    label = stringResource(R.string.library_rename_list_2),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    renameListDraft = list.name
                                    listPendingRename = list
                                    listMenu = null
                                }
                            }
                            if (pin != null) {
                                KBButton(
                                    // The TV's own wording: one pin, two states.
                                    label = if (onHome) stringResource(R.string.addons_hide_from_home) else stringResource(R.string.addons_show_on_home),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (onHome) {
                                        // Every spelling goes, or the ghost rail
                                        // stays on Home.
                                        LibraryHomeRails.removePins(context, pinsForRow + pin)
                                    } else {
                                        LibraryHomeRails.setPinned(context, pin, true)
                                        notice = "\"${list.name}\" is now a row on Home."
                                    }
                                    homeRailRevision += 1
                                    listMenu = null
                                }
                            }
                            // Every list this account OWNS can be deleted here
                            // (spec audit 2026-11-18, Library H2): the gate used
                            // to be isLocalList, so a Trakt / MDBList / BingeCat
                            // list created on this very phone could only be
                            // deleted on the TV or on the service's website,
                            // while the TV has always offered it. Same gate the
                            // RENAME button above uses, and the same one the TV
                            // sheet uses for delete; a SAVED community list is
                            // still not ours to delete - it leaves by UNLIKING.
                            if (list.source.canManageList && !list.liked) {
                                KBButton(
                                    label = stringResource(R.string.library_delete_list),
                                    danger = true,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    listMenu = null
                                    listPendingDelete = list
                                }
                            }
                            // A saved community list leaves by UNLIKING it, which
                            // is the only removal this device can honestly offer
                            // for a list it does not own (spec F4): the row goes,
                            // the author's list stays.
                            if (list.liked) {
                                KBButton(
                                    label = list.removeActionLabel,
                                    danger = true,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    listMenu = null
                                    listPendingDelete = list
                                }
                            }
                            // No rename for a saved community list, and the sheet
                            // explains the gap rather than leaving the viewer to
                            // wonder why their own list offers one.
                            libraryRenameUnavailableNoteLocalized(list)?.let { note ->
                                Text(
                                    text = note,
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            KBButton(
                                label = stringResource(R.string.action_cancel),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                listMenu = null
                            }
                        }
                    }
                }
            }

            // Rename is a name-entry dialog, seeded with the list's current
            // name, and the row is repainted by the ViewModel only after the
            // source accepted it.
            listPendingRename?.let { list ->
                Dialog(onDismissRequest = { listPendingRename = null }) {
                    KBDialogPanel(
                        title = stringResource(R.string.library_rename_list),
                        subtitle = libraryListLocationLocalized(list)
                    ) {
                        KBTextField(
                            value = renameListDraft,
                            onValueChange = { renameListDraft = it },
                            placeholder = stringResource(R.string.library_list_name),
                            modifier = Modifier.fillMaxWidth(),
                            // F5: an unchanged name is not a rename. The TV's
                            // dialog refuses it and stays open, and SAVE without
                            // an edit used to dismiss this one silently - it
                            // read as if it had saved.
                            onDone = {
                                if (
                                    renameListDraft.isNotBlank() &&
                                    renameListDraft.trim() != list.name
                                ) {
                                    viewModel.renameList(list, renameListDraft)
                                    listPendingRename = null
                                }
                            }
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(top = 8.dp)
                        ) {
                            KBButton(
                                label = stringResource(R.string.action_cancel),
                                modifier = Modifier.weight(1f)
                            ) {
                                listPendingRename = null
                            }
                            KBButton(
                                label = stringResource(R.string.action_save),
                                enabled = renameListDraft.isNotBlank(),
                                modifier = Modifier.weight(1f)
                            ) {
                                // F5: same rule as Done - the dialog stays open
                                // and nothing is written for an unchanged name.
                                if (
                                    renameListDraft.isNotBlank() &&
                                    renameListDraft.trim() != list.name
                                ) {
                                    viewModel.renameList(list, renameListDraft)
                                    listPendingRename = null
                                }
                            }
                        }
                    }
                }
            }

            // Deleting a list is confirmed, never done by the press itself.
            listPendingDelete?.let { list ->
                Dialog(onDismissRequest = { listPendingDelete = null }) {
                    KBDialogPanel(
                        title = libraryRemoveConfirmTitleLocalized(list),
                        subtitle = list.name
                    ) {
                        Text(
                            text = libraryRemoveConfirmBodyLocalized(list),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(top = 8.dp)
                        ) {
                            KBButton(
                                label = stringResource(R.string.action_cancel),
                                modifier = Modifier.weight(1f)
                            ) {
                                listPendingDelete = null
                            }
                            KBButton(
                                label = libraryRemoveConfirmActionLocalized(list),
                                danger = true,
                                modifier = Modifier.weight(1f)
                            ) {
                                listPendingDelete = null
                                // Local lists are this device's rows; every other
                                // owned source is deleted at the service (the TV
                                // sheet's own routing - see LibraryScreen).
                                if (list.source.isLocalList) {
                                    viewModel.deleteLocalList(list.id)
                                } else {
                                    viewModel.deleteRemoteList(list)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One row of the personal-lists rail: name, count and where it lives. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListRow(
    list: LibraryList,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KBShapeRow)
            .background(if (selected) KBSelectedFill else KBPillSurface, KBShapeRow)
            .border(1.dp, if (selected) KBSelectedBorder else KBHairline, KBShapeRow)

            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = list.name,
            color = KBTextHi,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            // Count and source from the one wording module, so this row says the
            // same thing as the TV's - a saved community list names its owner
            // (spec F5), an ordinary list names only its service.
            text = list.controlSummary,
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1
        )
    }
}

/**
 * One library poster: art, the shared caption block's fields (title, year and
 * rating, all gated by the Settings toggles elsewhere), and the source tag
 * that says which tracker the row lives on.
 */
@Composable
private fun LibraryTile(
    item: LibraryItem,
    rating: Double?,
    isWatched: Boolean,
    isPartiallyWatched: Boolean,
    /** True when a completed download of this title is on this phone (spec §4.4). */
    isDownloaded: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSetWatched: (LibraryItem, Boolean) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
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
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // A library row is a title tile, so it follows Settings' global
        // landscape switch like every other catalog surface.
        TouchGlobalPosterTile(
            posterUrl = item.posterUrl,
            contentDescription = item.title,
            isWatched = isWatched,
            isPartiallyWatched = isPartiallyWatched,
            onClick = onClick,
            onLongClick = onLongClick,
            semanticsActions = menuActions,
            artId = item.tmdbId?.toString() ?: item.imdbId,
            artType = item.mediaType,
            modifier = Modifier.fillMaxWidth()
        )
        // Shared caption block: title/year/rating all follow Settings' three
        // poster-caption switches. The source line below is not one of those -
        // it says where the ENTRY came from, not what the title is.
        TouchPosterCaptions(
            title = item.title,
            year = item.year?.toString(),
            rating = rating
        )
        // The badge sits with the captions rather than over the artwork: the
        // shared poster tile has no slot for it, and a download is a fact about
        // the title, not a mark on its poster.
        if (isDownloaded) {
            DownloadedBadge()
        }
        com.kennyb1201.kbstream.ui.components.KBBadgePill(
            text = item.source.label,
            contentColor = KBTextLo,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}
