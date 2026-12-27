package com.kennyb1201.kbstream.ui.navigation

import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.PosterMenuLabelBundle
import com.kennyb1201.kbstream.ui.components.PosterMenuSpec
import com.kennyb1201.kbstream.ui.components.WatchedState
import com.kennyb1201.kbstream.ui.components.posterMenuRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drilldowns Batch C: focus, state and return on the Collection / Studio / Tag
 * / Decade / CatalogGrid / KBFolder surfaces, on TV and phone.
 */
class DrilldownsBatchCContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    // ── C1: genre press keeps focus on the chip ─────────────────────────

    @Test
    fun `genre chips keep focus and the phone list is keyed per genre`() {
        listOf(STUDIO, DECADE).forEach { path ->
            val screen = code(path)
            assertTrue(
                "$path: the press records that the chip must keep the D-pad",
                screen.contains("keepChipFocus = it != selectedGenreId")
            )
            assertTrue(
                "$path: the first-card landing is suppressed while the chip owns the press",
                screen.contains("focusPlaced = if (keepChipFocus) {") &&
                    screen.contains("keepChipFocus = false")
            )
        }
        val mobile = code(BROWSE_MOBILE)
        assertTrue(
            "the phone's outer list starts with the genre, not the previous genre's offset",
            mobile.contains("val listState = key(screenKey, selectedGenreId) { rememberLazyListState() }")
        )
    }

    // ── C2: a removed card hands focus to a survivor ────────────────────

    @Test
    fun `removing menu actions arm a surviving neighbour`() {
        val collection = code(COLLECTION_TV)
        assertTrue(collection.contains("fun armPartMenuSuccessor()"))
        assertTrue(collection.contains("onBeforeHide = { armPartMenuSuccessor() }"))
        assertTrue(collection.contains("if (hideWatched) armPartMenuSuccessor()"))
        assertTrue(
            "a collection mark that removes the card hands focus to the armed requester",
            collection.contains("val targetRequester = lastPartFocusRequester")
        )

        listOf(STUDIO, DECADE, TAG).forEach { path ->
            val screen = code(path)
            assertTrue("$path: hide arms the next card", screen.contains("fun armMenuSuccessor()"))
            assertTrue(
                "$path: the Hide row calls the arm before the card leaves",
                screen.contains("onBeforeHide = { armMenuSuccessor() }")
            )
            assertTrue(
                "$path: a watch-toggle that hides the card arms the successor too",
                screen.contains("if (hideWatched) armMenuSuccessor()")
            )
        }

        val grid = code(GRID_TV)
        assertTrue(grid.contains("var menuSuccessorKey by remember"))
        assertTrue(grid.contains("cardFocusRequesters[key]?.requestFocus()"))
        assertTrue(grid.contains("menuCardKey = null"))

        val folder = code(KB_TV)
        assertTrue(folder.contains("closeMenu(if (wasHidden) menuSuccessorKey else menuCardKey)"))
        assertTrue(
            "an emptied rail falls back to the source tabs or the entry card",
            folder.contains("val fallback = if (state.showAllTab && state.rails.size >= 2) {")
        )
    }

    // ── C3: return place is restored everywhere ─────────────────────────

    @Test
    fun `trailer, phone rails and catalog grid restore the pressed place`() {
        val collection = code(COLLECTION_TV)
        assertTrue(
            "the trailer row dismisses through the same focus handback as the other rows",
            collection.contains("onDismissFirst = { dismissPartMenu() }")
        )

        val mobile = code(BROWSE_MOBILE)
        val effect = mobile
            .substringAfter("LaunchedEffect(returnTarget, sections) {")
            .substringBefore("fun record(")
        assertTrue(
            "the phone holds its return record until the rails have answered",
            effect.contains("revealBrowseReturnRail(") &&
                effect.contains("returnTarget = null") &&
                effect.indexOf("revealBrowseReturnRail(") < effect.indexOf("returnTarget = null")
        )
        assertTrue(
            "the phone's per-rail offsets survive streamed rail arrivals and stay per genre",
            mobile.contains("val rowStates: MutableMap<String, LazyListState> = rememberSaveable(") &&
                mobile.contains("mapSaver(") &&
                mobile.contains("rowStates[section.title] ?: LazyListState()")
        )

        val home = code(HOME_VM)
        assertTrue(home.contains("fun rememberCatalogGridTile(cardKey: String?, fallbackKey: String? = null)"))
        assertTrue(home.contains("fun catalogGridReturnTileKey(): String?"))
        assertTrue(home.contains("fun catalogGridReturnFallbackKey(): String?"))

        listOf(GRID_TV, GRID_PHONE).forEach { path ->
            val screen = code(path)
            assertTrue("$path records the pressed tile", screen.contains("viewModel.rememberCatalogGridTile("))
            assertTrue(
                "$path reads the pressed tile back",
                screen.contains("val restoredTileKey = viewModel.catalogGridReturnTileKey()")
            )
            assertTrue(
                "$path reads the neighbour fallback back",
                screen.contains("val restoredFallbackKey = viewModel.catalogGridReturnFallbackKey()")
            )
            assertTrue(
                "$path keeps the pinned viewport restore call",
                screen.contains("val restored = viewModel.catalogGridReturnIndex()") &&
                    screen.contains("gridState.scrollToItem(restored)")
            )
        }
    }

    // ── C4: TV source tabs are reachable ────────────────────────────────

    @Test
    fun `source tabs scroll and bring the focused or selected tab on screen`() {
        val layouts = code(KB_LAYOUTS)
        assertTrue(
            "the source-tab row fits the TV viewport by scrolling horizontally",
            layouts.contains(".horizontalScroll(rememberScrollState())")
        )
        assertTrue(
            "each tab owns a bring-into-view anchor",
            layouts.contains("val anchor = remember { BringIntoViewRequester() }") &&
                layouts.contains(".bringIntoViewRequester(anchor)")
        )
        assertTrue(
            "focusing a tab reveals it",
            layouts.contains("onFocusChanged { if (it.isFocused) scope.launch { anchor.bringIntoView() } }")
        )
        assertTrue(
            "the selected tab is revealed on entry",
            layouts.contains("LaunchedEffect(selected) {") &&
                layouts.contains("if (selected) {") &&
                layouts.contains("anchor.bringIntoView()")
        )
    }

    // ── C5: dead taps speak and double taps push once ───────────────────

    @Test
    fun `unresolvable presses speak and navigation is guarded`() {
        val folder = code(KB_TV)
        val mobile = code(KB_PHONE)
        assertEquals(3, folder.split("onUnresolvable = {").size - 1)
        assertEquals(2, mobile.split("onUnresolvable = {").size - 1)
        assertTrue(folder.contains("R.string.library_no_details_page"))
        assertTrue(mobile.contains("R.string.library_no_details_page"))

        val loader = code(KB_LOADER)
        assertTrue(
            "unknown add-on types, including channels, are never coerced to movies",
            loader.contains("else -> type.lowercase()")
        )
        val viewModel = code(KB_VM)
        assertTrue(
            "only movie/series are routable; everything else refuses honestly",
            viewModel.contains("\"movie\" -> \"movie\"") &&
                viewModel.contains("\"tv\", \"series\" -> \"series\"") &&
                viewModel.contains("else -> null")
        )
        assertTrue(
            "a repeated press on the same item inside the guard window is ignored",
            viewModel.contains("if (pressKey == lastNavigateKey && nowMs - lastNavigateAtMs < 650L) return")
        )

        assertEquals(
            "every TV and phone drilldown navigation path uses the shared press guard",
            7,
            code(MAIN_ACTIVITY).split("DrilldownPressGuard.allow(").size - 1
        )
        assertEquals(7, code(NAV_GRAPH).split("DrilldownPressGuard.allow(").size - 1)
    }

    @Test
    fun `the shared press guard allows one press and then the next gesture`() {
        val key = "movie:batch-c-guard-${System.nanoTime()}"
        val start = 5_000_000_000L
        assertTrue(DrilldownPressGuard.allow(key, start))
        assertFalse(DrilldownPressGuard.allow(key, start + 100L))
        assertTrue(DrilldownPressGuard.allow("series:other", start + 100L))
        assertTrue(DrilldownPressGuard.allow(key, start + 700L))
    }

    // ── C6: partial-watched menu offers both rows ───────────────────────

    @Test
    fun `partial watched titles offer mark watched and mark unwatched`() {
        val model = code(MODEL)
        assertTrue(
            model.contains("if (spec.watched == WatchedState.NONE || spec.watched == WatchedState.PARTLY)") &&
                model.contains("if (spec.watched == WatchedState.PARTLY || spec.watched == WatchedState.FULLY)")
        )
        val semantics = code(SEMANTICS)
        assertTrue(semantics.contains("val markWatched = onMarkWatched ?: onWatched"))
        assertTrue(semantics.contains("val markUnwatched = onMarkUnwatched ?: onWatched"))

        listOf(STUDIO, DECADE, TAG, COLLECTION_TV, GRID_TV, KB_TV).forEach { path ->
            assertTrue("$path builds explicit watched actions", code(path).contains("watchedActions = if ("))
            assertTrue("$path passes explicit mark handlers", code(path).contains("onMarkWatched ="))
        }
        listOf(GRID_PHONE, BROWSE_MOBILE, COLLECTION_PHONE, KB_PHONE).forEach { path ->
            assertTrue("$path builds explicit watched actions", code(path).contains("watchedActions = if ("))
            assertTrue("$path passes explicit mark handlers", code(path).contains("onMarkWatched ="))
        }
    }

    @Test
    fun `the pure menu model emits both watched rows for a partial title`() {
        val labels = PosterMenuLabelBundle(
            goToDetails = "Details",
            playManually = "Play",
            playFromBeginning = "Restart",
            addToLibrary = "Add",
            inLibrary = "In library",
            addToList = "List",
            like = "Like",
            dislike = "Dislike",
            rate = "Rate",
            remindMe = "Remind",
            reminderOn = "Reminder on",
            hideEverywhere = "Hide",
            markWatched = "Mark watched",
            markUnwatched = "Mark unwatched",
            unavailableSuffix = "unavailable"
        )
        val rows = posterMenuRows(
            labels,
            PosterMenuSpec(hasWatchedToggle = true, watched = WatchedState.PARTLY)
        )
        assertEquals(
            listOf(PosterMenuActionId.MARK_WATCHED, PosterMenuActionId.MARK_UNWATCHED),
            rows.map { it.id }
        )
        assertEquals(listOf("Mark watched", "Mark unwatched"), rows.map { it.label })
    }

    // ── helpers ─────────────────────────────────────────────────────────

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    /** Source with comment-only lines dropped, so a rule grades code. */
    private fun code(path: String): String =
        source(path)
            .lines()
            .filterNot { line ->
                val trimmed = line.trimStart()
                trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")
            }
            .joinToString("\n")

    private fun findSourceRoot(): File {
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
        const val UI = "com/kennyb1201/kbstream/ui/"

        const val STUDIO = "${UI}studio/StudioScreen.kt"
        const val DECADE = "${UI}decade/DecadeScreen.kt"
        const val TAG = "${UI}tag/TagScreen.kt"
        const val COLLECTION_TV = "${UI}collection/CollectionScreen.kt"
        const val GRID_TV = "${UI}home/CatalogGridScreen.kt"
        const val KB_TV = "${UI}kb/KBFolderScreen.kt"
        const val KB_LAYOUTS = "${UI}kb/KBFolderLayouts.kt"
        const val KB_VM = "${UI}kb/KBFolderViewModel.kt"
        const val KB_LOADER = "com/kennyb1201/kbstream/data/kb/KBContentLoader.kt"
        const val HOME_VM = "${UI}home/HomeViewModel.kt"
        const val MODEL = "${UI}components/PosterMenuModel.kt"
        const val SEMANTICS = "${UI}components/PosterCardMenuSemantics.kt"

        const val BROWSE_MOBILE = "${UI}mobile/BrowseSectionsMobile.kt"
        const val COLLECTION_PHONE = "${UI}mobile/CollectionScreenMobile.kt"
        const val GRID_PHONE = "${UI}mobile/CatalogGridScreenMobile.kt"
        const val KB_PHONE = "${UI}mobile/KBFolderScreenMobile.kt"

        const val MAIN_ACTIVITY = "com/kennyb1201/kbstream/MainActivity.kt"
        const val NAV_GRAPH = "${UI}navigation/NavHostGraph.kt"
    }
}
