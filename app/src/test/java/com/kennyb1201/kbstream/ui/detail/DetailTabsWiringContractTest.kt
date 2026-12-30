package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 2026-11-21 Detail tabbed revamp, as wiring.
 *
 * [DetailTabsTest] pins the rules (which tabs exist, which one a page opens on,
 * what LEFT/RIGHT does, which rows a tab owns). What that cannot check is that
 * the screen actually USES them: that every section renders behind its tab,
 * that the strip is painted where it can be reached, that a tab choice survives
 * the trip to the player, and that the vertical chain is narrowed to the tab
 * the viewer is looking at. That is a composable and a key handler, so it is
 * pinned from the source in the style of the page's other wiring tests.
 */
class DetailTabsWiringContractTest {

    /** The detail screen, comments removed, then whitespace collapsed. */
    private val screen: String by lazy { normalized(stripComments(read(SCREEN_FILE))) }

    @Test
    fun `the strip is painted under the header and above the list`() {
        val strip = screen.indexOf("DetailTabStrip(")
        assertTrue("the page paints the tab strip", strip >= 0)
        assertTrue(
            "the strip is composed before the list, so it is pinned above the " +
                "content rather than scrolling with it",
            // `state = detailListState,` with the comma is the LazyColumn's own
            // argument; the frame meter above it names the same state with a
            // closing paren (`TrackScrollFrames(...)`), so the bare form would
            // now find the meter and prove nothing about the strip.
            strip < screen.indexOf("state = detailListState,")
        )
        assertTrue(
            "and it is handed the tab set, the selection and the per-pill " +
                "requesters the chain lands with",
            screen.contains("DetailTabStrip( tabs = availableTabs, selected = activeTab,") &&
                screen.contains("requesters = tabFocusRequesters,")
        )
    }

    @Test
    fun `every section renders behind its tab`() {
        // The gating is ONE condition added to the guard each section already
        // had, so "the tab exists" (DetailTabPresence, read from the same row
        // presence) and "the section renders" cannot drift.
        val genrePillGate =
            "if (activeTab == DetailTab.DETAILS && genreChips.isNotEmpty()) {"
        val keywordPillGate =
            "if (activeTab == DetailTab.DETAILS && keywords.isNotEmpty()) {"
        assertTrue(
            "both pill rows are in the fixed header above the strip, on Details only",
            screen.contains(genrePillGate) &&
                screen.contains(keywordPillGate) &&
                screen.indexOf(genrePillGate) < screen.indexOf(keywordPillGate) &&
                screen.indexOf(keywordPillGate) < screen.indexOf("DetailTabStrip(")
        )
        assertFalse(
            "the old Ratings-only pill gate is gone",
            screen.contains("if (activeTab != DetailTab.RATINGS && genreChips") ||
                screen.contains("if (activeTab != DetailTab.RATINGS && keywords")
        )
        assertTrue(
            "switching to any non-Details tab with focus on a hidden pill row moves focus to the keyed strip",
            screen.contains("activeTab != DetailTab.DETAILS && (focusedRowNow") &&
                screen.contains(
                    "focusedRowNow == DetailRow.GENRE || focusedRowNow == DetailRow.KEYWORDS"
                ) &&
                screen.contains("focusTabStrip()")
        )
        assertTrue(
            "the episode section is behind the Episodes tab",
            screen.contains("activeTab == DetailTab.EPISODES &&")
        )
        assertTrue(
            "cast, More Like This, reviews and media each behind their own",
            screen.contains("if (activeTab == DetailTab.CAST && hasPeopleRow) {") &&
                screen.contains(
                    "if (activeTab == DetailTab.MORE_LIKE_THIS && hasCollectionRow) {"
                ) &&
                // The reviews section is no longer gated on having rows: the
                // "Write a review" tile lives in it (spec 2026-11-29, E2/F5), so
                // the tab always paints it - and 
                // `hasReviewsRow = true` is the same answer the chain reads.
                screen.contains("if (activeTab == DetailTab.REVIEWS) {") &&
                screen.contains("hasReviewsRow = true") &&
                screen.contains("if (activeTab == DetailTab.MEDIA && hasMediaRow) {")
        )
        assertTrue(
            "and the details tab keeps the network and production chips",
            screen.contains("if (activeTab == DetailTab.DETAILS && hasNetworkRow) {") &&
                screen.contains("if (activeTab == DetailTab.DETAILS && hasProductionRow) {")
        )
    }

    @Test
    fun `a tab choice is remembered per title, before the content composes`() {
        assertTrue(
            "the page opens on the remembered tab only for a return, not a fresh open",
            screen.contains("DetailTabMemory.consumeEntryKind(detailKey)") &&
                screen.contains("if (entryKind == DetailTabEntryKind.RETURN) {") &&
                screen.contains(
                    "DetailTabMemory.read(detailKey)?.takeIf { it in availableTabs }"
                ) &&
                screen.contains("DetailTabChain.entryTab(")
        )
        assertTrue(
            "and every change is recorded for that title",
            screen.contains("DetailTabMemory.record(detailKey, tab)") &&
                screen.contains("DetailTabMemory.record(detailKey, next)") &&
                screen.contains("DetailTabMemory.record(detailKey, activeTab)")
        )
    }

    @Test
    fun `only an unstarted series stays on Details`() {
        // Batch A (2026-12-30): the page paints Details first frame; the
        // history correction moves a watched series to Episodes, while explicit
        // episode intent, a remembered return tab and interaction fence it.
        assertTrue(
            "the screen reads the ViewModel's presence instead of re-reading history",
            screen.contains(
                "val historyPresence by viewModel.historyPresence.collectAsStateWithLifecycle()"
            )
        )
        assertTrue(
            "explicit episode intent is read from the route",
            screen.contains(
                "val explicitEpisodeIntent = isSeriesTitle && (initialTarget != null || autoPlay)"
            )
        )
        assertTrue(
            "the correction is the shared rule, fenced by strip/content interaction",
            screen.contains("DetailTabChain.historyCorrection(") &&
                screen.contains("explicitEpisodeIntent = explicitEpisodeIntent,") &&
                screen.contains("fenced = tabChosenByViewer || detailTabInteractionFence") &&
                screen.contains("DetailTabChain.historyDefaultTab(")
        )
        assertTrue(
            "the strip's own presses pin the tab before the move can run",
            screen.contains("onSelect = { tab -> tabChosenByViewer = true") &&
                screen.contains("tabChosenByViewer = true activeTab = next")
        )
        assertTrue(
            "and any content focus or scroll fences a late move",
            screen.contains("row != DetailRow.HEADER && row != DetailRow.TABS") &&
                screen.contains("detailTabInteractionFence = true") &&
                screen.contains("snapshotFlow { detailListState.isScrollInProgress }")
        )
        assertTrue(
            "and a move while the viewer stands on the strip puts the focus on " +
                "the pill it selected, not on the one it left",
            screen.contains(
                "if (focusedRowNow == DetailRow.TABS) { runCatching { tabFocusRequesters[derived]?.requestFocus() } }"
            )
        )
        assertTrue(
            "and the derived tab is always one the series strip paints: the rule " +
                "answers only Details or Episodes, and a series strip always has " +
                "Episodes",
            DetailTabChain.historyDefaultTab(isSeries = true, hasHistory = true) in
                DetailTabChain.stableTabs(isSeries = true)
        )
    }

    @Test
    fun `each tab has its own list state and its own memory of where the viewer was`() {
        assertTrue(
            "the list is handed the state of the SELECTED tab",
            screen.contains("val detailListState = when (activeTab) {")
        )
        listOf(
            "episodesTabListState",
            "detailsTabListState",
            "ratingsTabListState",
            "castTabListState",
            "moreLikeThisTabListState",
            "reviewsTabListState",
            "mediaTabListState"
        ).forEach { state ->
            assertTrue("$state exists", screen.contains("val $state = rememberIdleLazyListState()"))
        }
        assertTrue(
            "the rows published to the presses are the selected tab's own",
            screen.contains("DetailTabChain.rowPresence(activeTab, pageRowPresence)")
        )
        assertTrue(
            "and the screen remembers the row the viewer left each tab on, so DOWN " +
                "out of the strip comes back to it",
            screen.contains("val tabLastRow = remember { mutableStateMapOf<DetailTab, DetailRow>() }") &&
                screen.contains("tabLastRow[activeTab] = target")
        )
    }

    @Test
    fun `the strip owns its presses and the content is entered through it`() {
        assertTrue(
            "LEFT/RIGHT switch tabs through the chain's clamp rule",
            screen.contains("val next = DetailTabChain.step(activeTab, delta, availableTabs)")
        )
        assertTrue(
            "DOWN enters the selected tab's content through one function",
            screen.contains("suspend fun enterTabContent(): Boolean") &&
                screen.contains("DetailTabChain.firstRow(activeTab, rows)")
        )
        assertTrue(
            "and the strip itself is a chain row the focus can land on - from a " +
                "rail's UP and from the genre chips' DOWN",
            screen.contains("suspend fun focusTabStrip") &&
                screen.contains("DetailRow.TABS -> { if (focusTabStrip())")
        )
    }

    @Test
    fun `the chain is narrowed to the selected tab`() {
        assertTrue(
            "the chain a press is answered with is the SELECTED tab's row presence, " +
                "so a press inside a tab can never walk into a row painted in another",
            screen.contains(
                "DetailTabChain.rowPresence(activeTab, pageRowPresence)"
            ) && screen.contains("DetailTabChain.rowPresence(activeTab, page)")
        )
        assertTrue(
            "the overview toggle is a Details-tab-only stop again (2026-11-22), " +
                "so it is part of that tab's row presence",
            screen.contains("hasOverviewRow = overviewToggleAvailable")
        )
        assertTrue(
            "the page declares one tab list, and DetailTab.DETAILS is always in it",
            DetailTabChain.tabs(
                DetailTabPresence(
                    hasEpisodesTab = false,
                    hasCastTab = false,
                    hasMoreLikeThisTab = false,
                    hasReviewsTab = false,
                    hasMediaTab = false
                )
            ) == listOf(DetailTab.DETAILS)
        )
    }

    @Test
    fun `the strip is the stable, keyed, title-decided one`() {
        assertTrue(
            "the pills come from the title, not the payload",
            screen.contains(
                "DetailTabChain.stableTabs(isSeriesTitle, kidsProfile = kidsCeiling != null)"
            ) &&
                !screen.contains("DetailTabChain.tabs(tabPresence)")
        )
        assertTrue(
            "each pill is keyed by its tab, so a recomposition cannot recreate " +
                "the focused node",
            screen.contains("key(tab) { DetailTabPill(")
        )
    }

    @Test
    fun `the view model feeds the persisted answer into the tab default`() {
        // Field report 2026-12-02: with a tracker leg parked, presence stayed
        // UNKNOWN and every series kept the first-frame Episodes default, even
        // with no history anywhere - while the poster beside it showed no eye.
        // The persisted show-level row (the eye's own table) is what answers,
        // so it has to reach the rule.
        val model =
            normalized(
                stripComments(
                    read("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt")
                )
            )

        assertTrue(
            "the view model reads the persisted answer for this title's flavors",
            model.contains("watchedStatusRepository.cachedHistoryEvidence(") &&
                model.contains("ids = historyParentIds + listOfNotNull(")
        )
        assertTrue(
            "and hands it to the rule",
            model.contains("cachedHistory = cachedHistoryEvidence")
        )
        assertTrue(
            "a different title must not inherit it",
            model.contains("cachedHistoryEvidence = null")
        )
    }

    @Test
    fun `the six labels are the ones the page names`() {
        assertEquals(
            listOf("Details", "Episodes", "Ratings", "Cast", "More Like This", "Reviews", "Media"),
            DetailTab.entries.map { it.label }
        )
    }

    private fun read(relative: String): String =
        File(findMainSourceRoot(), relative).readText()

    private fun stripComments(text: String): String =
        text.lineSequence()
            .joinToString("\n") { line ->
                val marker = line.indexOf("//")
                if (marker < 0) line else line.substring(0, marker)
            }

    private fun normalized(text: String): String =
        text.replace(Regex("\\s+"), " ").trim()

    private fun findMainSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val SCREEN_FILE = "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt"
    }
}
