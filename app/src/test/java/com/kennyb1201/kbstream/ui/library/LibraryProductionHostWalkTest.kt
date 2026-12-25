package com.kennyb1201.kbstream.ui.library

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.ComposeHostActivityRule
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.LibraryList
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import com.kennyb1201.kbstream.data.reporting.LibraryFocusTrace
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.browse.BrowseReturnFocus
import com.kennyb1201.kbstream.ui.browse.BrowseReturnTarget
import com.kennyb1201.kbstream.ui.components.LocalPosterMenuHost
import com.kennyb1201.kbstream.ui.components.rememberPosterMenuHostState
import com.kennyb1201.kbstream.ui.search.TitleTypeFilter
import com.kennyb1201.kbstream.ui.theme.KBStreamTheme
import java.time.YearMonth
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Batch D: the acceptance walk composes the production TV Library host itself
 * — root focus restorer and screensaver preview handler, header, strip,
 * weighted pane, entry landing and overlays — through [LibraryScreenContent].
 *
 * State is republished mid-landing to cover the production condition the old
 * fake host never did. Assertions read the focused semantics node, its click
 * action and the card's title content description; the trace line must name
 * the observed key and `result=landed`.
 */
@RunWith(AndroidJUnit4::class)
@Config(
    application = LibraryProductionHostWalkTest.NoopApplication::class,
    sdk = [35],
    qualifiers = "w1280dp-h720dp-land-mdpi"
)
class LibraryProductionHostWalkTest {

    class NoopApplication : Application()

    @get:Rule(order = 0)
    val composeHostActivity = ComposeHostActivityRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        shadowOf(uiMode).setCurrentModeType(Configuration.UI_MODE_TYPE_TELEVISION)
        FormFactor.init(context)
        AppPreferences.setLandscapePosters(context, false)
        BrowseReturnFocus.consume(LIBRARY_BROWSE_SCREEN_KEY)
        LibraryFocusTrace.reset()
    }

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppPreferences.setLandscapePosters(context, false)
        BrowseReturnFocus.consume(LIBRARY_BROWSE_SCREEN_KEY)
        LibraryFocusTrace.reset()
    }

    @Test
    fun `ALL walks the production host filter to type to sort to grid and back`() {
        assertProductionGridWalk(LibraryFilter.ALL)
    }

    @Test
    fun `MY LIST walks the production host filter to type to sort to grid and back`() {
        assertProductionGridWalk(LibraryFilter.MY_LIST)
    }

    @Test
    fun `WATCHLIST walks the production host filter to type to sort to grid and back`() {
        assertProductionGridWalk(LibraryFilter.WATCHLIST)
    }

    @Test
    fun `PERSONAL LISTS walks rail to grid and back in the production host`() {
        val items = seedItems(12)
        val list = LibraryList(
            id = 1,
            name = "Favorites",
            itemCount = items.size,
            source = LibrarySource.LOCAL_LIST
        )
        val state = mutableStateOf(
            LibraryUiState(
                filter = LibraryFilter.LISTS,
                loading = false,
                lists = listOf(list),
                selectedList = list,
                selectedListItems = items
            )
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions)
        composeRule.awaitFocusedTag("library-filter-LISTS")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-type-${TitleTypeFilter.ALL.name}")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-list-row-0")
        composeRule.press(Key.DirectionRight)
        composeRule.awaitFocusedCard(items.first())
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
    fun `CALENDAR walks selected day and header in the production host`() {
        val month = YearMonth.now()
        val selectedDay = month.atDay(1)
        val calendar = LibraryCalendarUiState(
            month = month,
            selected = selectedDay,
            loading = false,
            hasShows = true
        )
        val state = mutableStateOf(
            LibraryUiState(filter = LibraryFilter.CALENDAR, loading = false)
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions, calendar = calendar)
        composeRule.awaitFocusedTag("library-filter-CALENDAR")
        // Batch C4: the month header is always the first stop below the strip.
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
    fun `empty grid sort Down stays with reason and arriving items wait for the next press`() {
        val state = mutableStateOf(
            LibraryUiState(filter = LibraryFilter.MY_LIST, loading = false)
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions)
        composeRule.walkToSort("library-filter-MY_LIST", LibraryFilter.MY_LIST)
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        composeRule.awaitTraceLine {
            it.contains("event=sort-down filter=MY_LIST") &&
                it.contains("via=stay") &&
                it.contains("result=stay reason=empty")
        }

        val arrived = seedItems(12)
        composeRule.runOnIdle {
            state.value = state.value.copy(localItems = arrived)
        }
        composeRule.waitForIdle()
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedCard(arrived.first())
        composeRule.awaitTraceLine {
            it.contains("event=sort-down filter=MY_LIST") &&
                it.contains("result=landed") &&
                it.contains("observed=${cardKey(arrived.first())}")
        }
    }

    @Test
    fun `type-emptied and loading-empty grids stay with their own reasons`() {
        val state = mutableStateOf(
            LibraryUiState(
                filter = LibraryFilter.MY_LIST,
                loading = true,
                typeFilterEmptied = setOf(LibraryFilter.MY_LIST)
            )
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions)
        composeRule.walkToSort("library-filter-MY_LIST", LibraryFilter.MY_LIST)
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        composeRule.awaitTraceLine {
            it.contains("event=sort-down filter=MY_LIST") &&
                it.contains("result=stay reason=type-emptied")
        }

        composeRule.runOnIdle {
            state.value = state.value.copy(typeFilterEmptied = emptySet(), loading = true)
        }
        composeRule.recomposeThenStayOnSort(expectedStay = "reason=loading")
    }

    @Test
    fun `loading with visible items still lands on the first poster`() {
        val items = seedItems(12)
        val state = mutableStateOf(
            LibraryUiState(
                filter = LibraryFilter.ALL,
                loading = true,
                allItems = items
            )
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions)
        composeRule.walkToSort("library-filter-ALL", LibraryFilter.ALL)
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedCard(items.first())
    }

    @Test
    fun `reordering items mid-landing lands on the current first card and traces it`() {
        val original = seedItems(24)
        val reordered = original.reversed()
        val state = mutableStateOf(
            LibraryUiState(filter = LibraryFilter.ALL, loading = false, allItems = original)
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions)
        composeRule.walkToSort("library-filter-ALL", LibraryFilter.ALL)
        LibraryFocusTrace.reset()
        composeRule.mainClock.autoAdvance = false
        composeRule.pressRaw(Key.DirectionDown)
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            state.value = state.value.copy(allItems = reordered)
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.awaitFocusedCard(reordered.first())
        composeRule.awaitTraceLine {
            it.contains("event=sort-down filter=ALL") &&
                it.contains("result=landed") &&
                it.contains("target=${cardKey(reordered.first())}") &&
                it.contains("observed=${cardKey(reordered.first())}")
        }
    }

    @Test
    fun `removing the press-time target mid-landing lands on the current first card`() {
        val original = seedItems(24)
        val removed = original.first()
        val current = original.drop(1)
        val state = mutableStateOf(
            LibraryUiState(filter = LibraryFilter.ALL, loading = false, allItems = original)
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions)
        composeRule.walkToSort("library-filter-ALL", LibraryFilter.ALL)
        LibraryFocusTrace.reset()
        composeRule.mainClock.autoAdvance = false
        composeRule.pressRaw(Key.DirectionDown)
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            state.value = state.value.copy(allItems = current)
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.awaitFocusedCard(current.first())
        composeRule.awaitTraceLine {
            it.contains("event=sort-down filter=ALL") &&
                it.contains("result=landed") &&
                it.contains("observed=${cardKey(current.first())}") &&
                !it.contains("observed=${cardKey(removed)}")
        }
    }

    @Test
    fun `scrolled grid sort Down lands the top visible row, not index zero, and Up returns to sort`() {
        val items = seedItems(60)
        val state = mutableStateOf(
            LibraryUiState(filter = LibraryFilter.ALL, loading = false, allItems = items)
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions)
        composeRule.awaitFocusedTag("library-filter-ALL")
        composeRule.onAllNodes(hasScrollAction(), useUnmergedTree = true)
            .onLast()
            .performScrollToIndex(27)
        composeRule.waitForIdle()
        composeRule.walkToSort("library-filter-ALL", LibraryFilter.ALL, alreadyOnFilter = true)
        LibraryFocusTrace.reset()
        composeRule.press(Key.DirectionDown)
        composeRule.awaitTraceLine {
            it.contains("event=sort-down filter=ALL") && it.contains("result=landed")
        }
        val line = LibraryFocusTrace.lines().last {
            it.contains("event=sort-down filter=ALL") && it.contains("result=landed")
        }
        val target = line.substringAfter("target=").substringBefore(" index=")
        val observed = line.substringAfter("observed=").substringBefore(" result=")
        assertEquals("the trace observed the key it declares", target, observed)
        assertFalse(
            "a scrolled grid must not teleport to index zero",
            target == cardKey(items.first())
        )
        assertFalse("the resolved index is the top visible row, not 0", line.contains(" index=0 "))
        val targetItem = items.first { cardKey(it) == target }
        composeRule.awaitFocusedCard(targetItem)
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
    }

    @Test
    fun `landscape tiles keep the focused poster label and interactive surface`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppPreferences.setLandscapePosters(context, true)
        val items = seedItems(20)
        val state = mutableStateOf(
            LibraryUiState(filter = LibraryFilter.ALL, loading = false, allItems = items)
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions)
        composeRule.walkToSort("library-filter-ALL", LibraryFilter.ALL)
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedCard(items.first())
        val node = composeRule.onNode(
            isFocused() and hasTestTag(cardTag(items.first())) and hasClickAction(),
            useUnmergedTree = true
        ).fetchSemanticsNode()
        assertTrue(
            "landscape tile is wider than tall (${node.boundsInRoot})",
            node.boundsInRoot.width > node.boundsInRoot.height
        )
    }

    @Test
    fun `long titles keep the focused surface, bounds and label intact`() {
        val longTitle =
            "The Very Long Library Title That Must Ellipsize In Its Caption Without Losing Its Label"
        val items = seedItems(20).toMutableList().also { list ->
            list[0] = list[0].copy(title = longTitle)
        }
        val state = mutableStateOf(
            LibraryUiState(filter = LibraryFilter.ALL, loading = false, allItems = items)
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions)
        composeRule.walkToSort("library-filter-ALL", LibraryFilter.ALL)
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedCard(items.first())
        val node = composeRule.onNode(
            isFocused() and hasTestTag(cardTag(items.first())) and hasClickAction(),
            useUnmergedTree = true
        ).fetchSemanticsNode()
        assertTrue("the focused card has non-zero bounds", node.boundsInRoot.width > 0f)
        assertTrue("the card stays inside the 720dp host", node.boundsInRoot.bottom <= 720f)
        assertTrue(
            "the title label survives a long title",
            composeRule.onAllNodes(
                isFocused() and hasTestTag(cardTag(items.first())) and
                    hasContentDescription(longTitle),
                useUnmergedTree = false
            ).fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun `Back from Detail lands the same poster in the production host`() {
        val items = seedItems(24)
        val returned = items[10]
        BrowseReturnFocus.record(
            BrowseReturnTarget(
                screenKey = LIBRARY_BROWSE_SCREEN_KEY,
                itemId = cardKey(returned),
                position = 10
            )
        )
        val state = mutableStateOf(
            LibraryUiState(filter = LibraryFilter.ALL, loading = false, allItems = items)
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions)
        composeRule.awaitFocusedCard(returned)
    }

    @Test
    fun `sort-field press lands the first poster and a direction flip keeps focus on the chip`() {
        val items = seedItems(24)
        val state = mutableStateOf(
            LibraryUiState(filter = LibraryFilter.ALL, loading = false, allItems = items)
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions)
        composeRule.walkToSort("library-filter-ALL", LibraryFilter.ALL)
        composeRule.press(Key.DirectionRight)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.TITLE.name}")
        composeRule.press(Key.DirectionCenter)
        composeRule.awaitFocusedCard(items.first())
        assertEquals(LibrarySort.TITLE, state.value.sort)
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.TITLE.name}")
        composeRule.press(Key.DirectionCenter)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.TITLE.name}")
        assertTrue("the second press flips the direction", !state.value.sortAscending)
    }

    private fun assertProductionGridWalk(filter: LibraryFilter) {
        val items = seedItems(24)
        val state = mutableStateOf(
            when (filter) {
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
        )
        val actions = TestLibraryActions(state)
        composeRule.composeProductionHost(state, actions)
        composeRule.awaitFocusedTag("library-filter-${filter.name}")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-type-${TitleTypeFilter.ALL.name}")
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        LibraryFocusTrace.reset()
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedCard(items.first())
        composeRule.awaitTraceLine {
            it.contains("event=sort-down filter=${filter.name}") &&
                it.contains("result=landed") &&
                it.contains("observed=${cardKey(items.first())}")
        }
        composeRule.press(Key.DirectionDown)
        composeRule.awaitFocusedOtherCard(items, exclude = items.first())
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedCard(items.first())
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-type-${TitleTypeFilter.ALL.name}")
        composeRule.press(Key.DirectionUp)
        composeRule.awaitFocusedTag("library-filter-${filter.name}")
    }

    private fun ComposeContentTestRule.recomposeThenStayOnSort(expectedStay: String) {
        waitForIdle()
        awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        press(Key.DirectionDown)
        awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
        awaitTraceLine {
            it.contains("event=sort-down filter=MY_LIST") &&
                it.contains("via=stay") &&
                it.contains("result=stay") &&
                it.contains(expectedStay)
        }
    }

    private fun ComposeContentTestRule.walkToSort(
        filterTag: String,
        filter: LibraryFilter,
        alreadyOnFilter: Boolean = false
    ) {
        if (!alreadyOnFilter) {
            awaitFocusedTag(filterTag)
            press(Key.DirectionDown)
            if (filter != LibraryFilter.CALENDAR) {
                awaitFocusedTag("library-type-${TitleTypeFilter.ALL.name}")
                press(Key.DirectionDown)
            }
        } else {
            press(Key.DirectionDown)
            if (filter != LibraryFilter.CALENDAR) {
                awaitFocusedTag("library-type-${TitleTypeFilter.ALL.name}")
                press(Key.DirectionDown)
            }
        }
        awaitFocusedTag("library-sort-${LibrarySort.ADDED.name}")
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

    private fun cardKey(item: LibraryItem): String = LocalLibraryStore.dedupeKey(item)

    private fun cardTag(item: LibraryItem): String = "library-card-${cardKey(item)}"

    private fun ComposeContentTestRule.composeProductionHost(
        state: MutableState<LibraryUiState>,
        actions: LibraryHostActions,
        calendar: LibraryCalendarUiState? = null
    ) {
        setContent {
            KBStreamTheme {
                CompositionLocalProvider(
                    LocalPosterMenuHost provides rememberPosterMenuHostState()
                ) {
                    LibraryScreenContent(
                        stateRaw = state.value,
                        hiddenTitleKeys = emptySet(),
                        actions = actions,
                        calendarPane = if (calendar == null) {
                            null
                        } else {
                            { slot -> SeededCalendarPane(calendar, slot) }
                        }
                    )
                }
            }
        }
    }

    private fun ComposeContentTestRule.press(key: Key) {
        onRoot(useUnmergedTree = true).performKeyInput {
            keyDown(key)
            keyUp(key)
        }
        waitForIdle()
    }

    private fun ComposeContentTestRule.pressRaw(key: Key) {
        onRoot(useUnmergedTree = true).performKeyInput {
            keyDown(key)
            keyUp(key)
        }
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
        assertFocusedInteractive()
    }

    private fun ComposeContentTestRule.awaitFocusedCard(item: LibraryItem) {
        val tag = cardTag(item)
        waitUntil(5_000) {
            onAllNodes(isFocused() and hasClickAction(), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .any { node ->
                    node.config.getOrNull(SemanticsProperties.TestTag) == tag
                }
        }
        onNode(
            isFocused() and hasTestTag(tag) and hasClickAction(),
            useUnmergedTree = true
        ).assertIsFocused()
        val merged = onAllNodes(
            isFocused() and hasTestTag(tag) and hasClickAction() and
                hasContentDescription(item.title),
            useUnmergedTree = false
        ).fetchSemanticsNodes()
        check(merged.isNotEmpty()) {
            "the focused card $tag must carry its title content description '${item.title}'"
        }
        assertFocusedInteractive()
    }

    private fun ComposeContentTestRule.awaitFocusedOtherCard(
        items: List<LibraryItem>,
        exclude: LibraryItem
    ) {
        val byTag = items.associateBy(::cardTag)
        val excludeTag = cardTag(exclude)
        waitUntil(5_000) {
            onAllNodes(isFocused() and hasClickAction(), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .any { node ->
                    val tag = node.config.getOrNull(SemanticsProperties.TestTag)
                    tag != null && tag != excludeTag && tag in byTag
                }
        }
        val focused = onAllNodes(isFocused() and hasClickAction(), useUnmergedTree = true)
            .fetchSemanticsNodes()
        val tag = focused.firstNotNullOfOrNull { node ->
            val candidate = node.config.getOrNull(SemanticsProperties.TestTag)
            candidate?.takeIf { it != excludeTag && it in byTag }
        } ?: error("Down did not focus another poster card")
        awaitFocusedCard(byTag.getValue(tag))
    }

    private fun ComposeContentTestRule.awaitTraceLine(predicate: (String) -> Boolean) {
        waitUntil(5_000) {
            LibraryFocusTrace.lines().any(predicate)
        }
    }

    private fun ComposeContentTestRule.assertFocusedInteractive() {
        val focused = onAllNodes(isFocused() and hasClickAction(), useUnmergedTree = true)
            .fetchSemanticsNodes()
        check(focused.isNotEmpty()) {
            "focus must never sit on a non-interactive element"
        }
    }

    private class TestLibraryActions(
        private val state: MutableState<LibraryUiState>
    ) : LibraryHostActions {
        override fun onItemClick(mediaType: String, id: String) = Unit
        override fun setFilter(filter: LibraryFilter) {
            state.value = state.value.copy(filter = filter)
        }
        override fun toggleHideWatched() {
            state.value = state.value.copy(hideWatched = !state.value.hideWatched)
        }
        override fun setTypeFilter(filter: TitleTypeFilter) {
            state.value = state.value.copy(typeFilter = filter)
        }
        override fun setSort(sort: LibrarySort) {
            val current = state.value
            state.value = current.copy(
                sort = sort,
                sortAscending = if (current.sort == sort) {
                    !current.sortAscending
                } else {
                    sort == LibrarySort.TITLE
                }
            )
        }
        override fun selectList(list: LibraryList?) {
            state.value = state.value.copy(selectedList = list)
        }
        override fun removeItem(item: LibraryItem) {
            val current = state.value
            state.value = current.copy(
                localItems = current.localItems.filterNot { it == item },
                allItems = current.allItems.filterNot { it == item },
                watchlistItems = current.watchlistItems.filterNot { it == item },
                selectedListItems = current.selectedListItems.filterNot { it == item }
            )
        }
    }
}

@Composable
private fun SeededCalendarPane(
    calendar: LibraryCalendarUiState,
    slot: LibraryCalendarHostSlot
) {
    LibraryCalendarPaneContent(
        state = calendar,
        onOpenDetails = {},
        onSelect = {},
        onPageMonth = {},
        onGoToToday = {},
        onRetryShows = {},
        modifier = slot.modifier,
        takeInitialFocus = slot.takeInitialFocus,
        focusRequestSignal = slot.focusRequestSignal,
        onUpToSort = slot.onUpToSort,
        sort = slot.sort,
        focusObservation = slot.focusObservation,
        sortRequester = slot.sortRequester,
        landingGeneration = slot.landingGeneration
    )
}
