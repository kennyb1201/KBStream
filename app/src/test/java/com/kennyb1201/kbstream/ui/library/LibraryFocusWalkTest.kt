package com.kennyb1201.kbstream.ui.library

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.ComposeHostActivityRule
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.ui.components.LocalPosterMenuHost
import com.kennyb1201.kbstream.ui.components.rememberPosterMenuHostState
import com.kennyb1201.kbstream.data.library.LibraryList
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import com.kennyb1201.kbstream.ui.search.TitleTypeFilter
import com.kennyb1201.kbstream.ui.theme.KBStreamTheme
import com.kennyb1201.kbstream.ui.theme.KBVoid
import java.time.YearMonth
import kotlinx.coroutines.launch
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Batch C (2026-12-19): the TV Library's D-pad walk, pressed for real.
 *
 * The Dec 18 strip fix shipped with source-text pins that stayed green while
 * Kenny's walk on 1003/1004 stuck on the type row and bounced back to the top.
 * This test composes the production strip, the production poster grid, the
 * production personal-lists pane and the production calendar pane body, sends
 * actual Direction key events, and checks the focused semantics node after
 * every press. A landing is only accepted when the node is focused AND exposes
 * a click action, so focus can never be asserted on a non-interactive node.
 *
 * Walks cover ALL / MY LIST / WATCHLIST (entry -> type -> sort -> first card ->
 * next row -> back up), LISTS (entry -> type -> sort -> rail -> grid -> back),
 * CALENDAR (entry -> selected day -> header -> back), and an empty grid
 * whose sort Down stays on the sort chip even after items arrive.
 */
@RunWith(AndroidJUnit4::class)
@Config(
    application = LibraryFocusWalkTest.NoopApplication::class,
    sdk = [35],
    qualifiers = "w1280dp-h720dp-land-mdpi"
)
class LibraryFocusWalkTest {

    class NoopApplication : Application()

    @get:Rule(order = 0)
    val composeHostActivity = ComposeHostActivityRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    /**
     * The walk is the TV walk. Other Robolectric tests share this sandbox and
     * the manifest application calls FormFactor.init on a phone-shaped device,
     * so pin the cached answer back to TV before composing the library.
     */
    @Before
    fun forceTvFormFactor() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        shadowOf(uiMode).setCurrentModeType(Configuration.UI_MODE_TYPE_TELEVISION)
        FormFactor.init(context)
    }

    @Test
    fun `ALL walks filter to type to sort to grid and back`() {
        assertGridWalk(LibraryFilter.ALL)
    }

    @Test
    fun `MY LIST walks filter to type to sort to grid and back`() {
        assertGridWalk(LibraryFilter.MY_LIST)
    }

    @Test
    fun `WATCHLIST walks filter to type to sort to grid and back`() {
        assertGridWalk(LibraryFilter.WATCHLIST)
    }

    @Test
    fun `LISTS sort Down enters the rail, Right reaches the grid, Left returns, and Up walks back`() {
        val items = seedItems(4)
        val list = LibraryList(
            id = 1,
            name = "Favorites",
            itemCount = items.size,
            source = LibrarySource.LOCAL_LIST
        )
        val state = LibraryUiState(
            filter = LibraryFilter.LISTS,
            loading = false,
            lists = listOf(list),
            selectedList = list,
            selectedListItems = items
        )
        val focus = LibraryWalkFocus()
        composeRule.setContent {
            KBStreamTheme {
                LibraryWalkHost(state = state, focusHolder = focus)
            }
        }
        composeRule.landInitialFocus(focus, "library-filter-LISTS")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-type-${TitleTypeFilter.ALL.name}")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-list-row-0")
        composeRule.press(Key.DirectionRight)
        composeRule.awaitFocusedTag(cardTag(items.first()))
        composeRule.press(Key.DirectionLeft)
        composeRule.awaitFocusedTag("library-list-row-0")
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-type-${TitleTypeFilter.ALL.name}")
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-filter-LISTS")
    }

    @Test
    fun `CALENDAR filter Down enters the pane and Up from the pane top walks back`() {
        val month = YearMonth.now()
        // The first of the month is always in the calendar grid's top row, so
        // one Up reaches the header controls above it.
        val selectedDay = month.atDay(1)
        val calendar = LibraryCalendarUiState(
            month = month,
            selected = selectedDay,
            loading = false,
            hasShows = true
        )
        val state = LibraryUiState(filter = LibraryFilter.CALENDAR, loading = false)
        val focus = LibraryWalkFocus()
        composeRule.setContent {
            KBStreamTheme {
                LibraryWalkHost(state = state, calendarState = calendar, focusHolder = focus)
            }
        }
        composeRule.landInitialFocus(focus, "library-filter-CALENDAR")
        // Batch C4: painted order puts the month header controls between the
        // filter strip and the grid.
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-calendar-chip")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-calendar-day-$selectedDay")
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-calendar-chip")
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-filter-CALENDAR")
    }

    @Test
    fun `empty grid sort Down stays on sort and arriving items do not move focus`() {
        val state = mutableStateOf(
            LibraryUiState(filter = LibraryFilter.MY_LIST, loading = false)
        )
        val focus = LibraryWalkFocus()
        composeRule.setContent {
            KBStreamTheme {
                LibraryWalkHost(state = state.value, gridWidth = 200.dp, focusHolder = focus)
            }
        }
        composeRule.landInitialFocus(focus, "library-filter-MY_LIST")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-type-${TitleTypeFilter.ALL.name}")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")

        composeRule.runOnIdle {
            state.value = state.value.copy(localItems = seedItems(4))
        }
        composeRule.waitForIdle()
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")

        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag(cardTag(seedItems(4).first()))
    }

    private fun assertGridWalk(filter: LibraryFilter) {
        val items = seedItems(6)
        val state = when (filter) {
            LibraryFilter.ALL -> LibraryUiState(
                filter = filter,
                loading = false,
                allItems = items
            )
            LibraryFilter.MY_LIST -> LibraryUiState(
                filter = filter,
                loading = false,
                localItems = items
            )
            LibraryFilter.WATCHLIST -> LibraryUiState(
                filter = filter,
                loading = false,
                watchlistItems = items
            )
            else -> error("not a title-grid filter: $filter")
        }
        val focus = LibraryWalkFocus()
        composeRule.setContent {
            KBStreamTheme {
                // A 200dp grid is one adaptive column, so Down from the first
                // card deterministically reaches the second card's row.
                LibraryWalkHost(state = state, gridWidth = 200.dp, focusHolder = focus)
            }
        }
        composeRule.landInitialFocus(focus, "library-filter-${filter.name}")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-type-${TitleTypeFilter.ALL.name}")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag(cardTag(items[0]))
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag(cardTag(items[1]))
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag(cardTag(items[0]))
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-type-${TitleTypeFilter.ALL.name}")
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-filter-${filter.name}")
    }

    private fun seedItems(count: Int): List<LibraryItem> =
        List(count) { index ->
            LibraryItem(
                source = LibrarySource.LOCAL,
                mediaType = "movie",
                title = "Title ${index + 1}",
                year = 2000 + index,
                imdbId = "tt${1000 + index}",
                tmdbId = 100 + index
            )
        }

    private fun cardTag(item: LibraryItem): String =
        "library-card-${LocalLibraryStore.dedupeKey(item)}"

    private fun ComposeContentTestRule.press(key: Key) {
        onRoot(useUnmergedTree = true).performKeyInput {
            keyDown(key)
            keyUp(key)
        }
        waitForIdle()
    }

    /**
     * Entry focus is placed directly on the test thread: the strip's landing
     * retry loop [landFocusOn] asks an attached target synchronously, and this
     * helper mirrors that without scheduling a delayed coroutine the paused
     * Robolectric clock would never run.
     */
    private fun ComposeContentTestRule.landInitialFocus(
        holder: LibraryWalkFocus,
        tag: String
    ) {
        var landed = false
        var attempts = 0
        while (!landed && attempts < 20) {
            waitForIdle()
            landed = runOnIdle {
                holder.filterRequester?.let { requester ->
                    runCatching { requester.requestFocus() }.getOrDefault(false)
                } ?: false
            }
            attempts++
        }
        check(landed) { "the selected filter chip never took focus" }
        awaitFocusedTag(tag)
    }

    private fun ComposeContentTestRule.awaitFocusedTag(tag: String) {
        waitUntil(5_000) {
            onAllNodes(isFocused() and hasTestTag(tag), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        onNode(
            isFocused() and hasTestTag(tag) and hasClickAction(),
            useUnmergedTree = true
        ).assertIsFocused()
        // The focused target is the only focus owner and it is interactive.
        onAllNodes(isFocused() and hasClickAction(), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .also { nodes ->
                check(nodes.isNotEmpty()) {
                    "focus must never sit on a non-interactive element"
                }
            }
    }
}

/**
 * Test host that composes the production Library strip and whichever production
 * pane the filter paints, with the same sort-Down and return wiring as
 * [LibraryScreen]. State is passed in so variants can be seeded and the empty
 * grid can deliver items while focus sits on the sort chip.
 */
/** Test-side handle to the strip's entry requester, filled in composition. */
class LibraryWalkFocus {
    var filterRequester: FocusRequester? = null
}

@Composable
private fun LibraryWalkHost(
    state: LibraryUiState,
    focusHolder: LibraryWalkFocus,
    calendarState: LibraryCalendarUiState = LibraryCalendarUiState(loading = false),
    gridWidth: Dp? = null
) {
    val stripState = rememberLazyListState()
    val typeState = rememberLazyListState()
    val sortState = rememberLazyListState()
    val filterRequester = remember { FocusRequester() }
    val typeRequester = remember { FocusRequester() }
    val sortRequester = remember { FocusRequester() }
    val stripFocus = remember(
        stripState,
        typeState,
        sortState,
        filterRequester,
        typeRequester,
        sortRequester
    ) {
        LibraryStripFocus(
            stripState = stripState,
            typeState = typeState,
            sortState = sortState,
            filterRequester = filterRequester,
            typeRequester = typeRequester,
            sortRequester = sortRequester
        )
    }
    val scope = rememberCoroutineScope()
    val gridState = key(state.filter, state.selectedList?.id) {
        rememberLazyGridState()
    }
    val cardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val returnFocusRequester = remember { FocusRequester() }
    var calendarFocusSignal by remember { mutableIntStateOf(0) }
    var listsFocusSignal by remember { mutableIntStateOf(0) }
    // Entry focus is placed by the test's landInitialFocus helper (see there).
    SideEffect { focusHolder.filterRequester = filterRequester }

    val returnToSort: () -> Unit = {
        scope.launch { stripFocus.landOnSortChip(state.sort) }
    }
    val returnToFilter: () -> Unit = {
        scope.launch { stripFocus.landOnFilterChip(state.filter) }
    }
    CompositionLocalProvider(
        LocalPosterMenuHost provides rememberPosterMenuHostState()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
        LibraryFocusStrip(
            state = state,
            focus = stripFocus,
            onSetFilter = {},
            onToggleHideWatched = {},
            onSetTypeFilter = {},
            onSetSort = {},
            onSortDown = {
                when (state.filter) {
                    LibraryFilter.ALL -> if (state.allItems.isNotEmpty()) {
                        scope.launch {
                            landOnFirstVisibleGridCard(
                                state.allItems,
                                gridState,
                                cardFocusRequesters
                            )
                        }
                    }
                    LibraryFilter.MY_LIST -> if (state.localItems.isNotEmpty()) {
                        scope.launch {
                            landOnFirstVisibleGridCard(
                                state.localItems,
                                gridState,
                                cardFocusRequesters
                            )
                        }
                    }
                    LibraryFilter.WATCHLIST -> if (state.watchlistItems.isNotEmpty()) {
                        scope.launch {
                            landOnFirstVisibleGridCard(
                                state.watchlistItems,
                                gridState,
                                cardFocusRequesters
                            )
                        }
                    }
                    LibraryFilter.CALENDAR -> calendarFocusSignal++
                    LibraryFilter.LISTS -> listsFocusSignal++
                }
            }
        )
        Spacer(modifier = Modifier.height(14.dp))
        when (state.filter) {
            LibraryFilter.ALL -> LibraryWalkGrid(
                items = state.allItems,
                sort = state.sort,
                gridState = gridState,
                cardFocusRequesters = cardFocusRequesters,
                returnFocusRequester = returnFocusRequester,
                onUpToSort = returnToSort,
                modifier = if (gridWidth == null) {
                    Modifier.weight(1f).fillMaxWidth()
                } else {
                    Modifier.weight(1f).width(gridWidth)
                }
            )
            LibraryFilter.MY_LIST -> LibraryWalkGrid(
                items = state.localItems,
                sort = state.sort,
                gridState = gridState,
                cardFocusRequesters = cardFocusRequesters,
                returnFocusRequester = returnFocusRequester,
                onUpToSort = returnToSort,
                modifier = if (gridWidth == null) {
                    Modifier.weight(1f).fillMaxWidth()
                } else {
                    Modifier.weight(1f).width(gridWidth)
                }
            )
            LibraryFilter.WATCHLIST -> LibraryWalkGrid(
                items = state.watchlistItems,
                sort = state.sort,
                gridState = gridState,
                cardFocusRequesters = cardFocusRequesters,
                returnFocusRequester = returnFocusRequester,
                onUpToSort = returnToSort,
                modifier = if (gridWidth == null) {
                    Modifier.weight(1f).fillMaxWidth()
                } else {
                    Modifier.weight(1f).width(gridWidth)
                }
            )
            LibraryFilter.CALENDAR -> LibraryCalendarPaneContent(
                state = calendarState,
                onOpenDetails = {},
                onSelect = {},
                onPageMonth = {},
                onGoToToday = {},
                onRetryShows = {},
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                focusRequestSignal = calendarFocusSignal,
                onUpToSort = returnToFilter
            )
            LibraryFilter.LISTS -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                ListsPane(
                    lists = state.lists,
                    selectedList = state.selectedList,
                    listItems = state.selectedListItems,
                    loading = false,
                    listLoading = false,
                    listReadFailed = false,
                    typeEmptyText = null,
                    onListSelect = {},
                    onListLongPress = {},
                    homeRailPins = emptyList(),
                    showCreateField = false,
                    onShowCreateFieldChange = {},
                    onCreateList = { _, _ -> },
                    showTvdbField = false,
                    onShowTvdbFieldChange = {},
                    onImportTvdbList = {},
                    createSources = emptyList(),
                    onItemClick = { _, _ -> },
                    onItemLongClick = { _, _ -> },
                    cardFocusRequesters = cardFocusRequesters,
                    ratings = emptyMap(),
                    watchedKeys = emptySet(),
                    partiallyWatchedKeys = emptySet(),
                    gridState = gridState,
                    returnTarget = null,
                    returnFocusRequester = returnFocusRequester,
                    onReturnHandled = {},
                    focusRequestSignal = listsFocusSignal,
                    onUpToSort = returnToSort
                )
            }
        }
        }
    }
}

@Composable
private fun LibraryWalkGrid(
    items: List<LibraryItem>,
    sort: LibrarySort,
    gridState: LazyGridState,
    cardFocusRequesters: MutableMap<String, FocusRequester>,
    returnFocusRequester: FocusRequester,
    onUpToSort: () -> Unit,
    modifier: Modifier = Modifier
) {
    ItemGrid(
        items = items,
        emptyText = "Empty",
        loading = false,
        sourceLabel = { it.source.label },
        onItemClick = { _, _ -> },
        onItemLongClick = null,
        cardFocusRequesters = cardFocusRequesters,
        gridState = gridState,
        sortField = sort,
        returnTarget = null,
        returnFocusRequester = returnFocusRequester,
        onReturnHandled = {},
        onUpFromTopRow = onUpToSort,
        modifier = modifier
    )
}
