package com.kennyb1201.kbstream.ui.mobile

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Library's turn at Phase 2's rule: one `FormFactor` branch in the TV file,
 * the phone layout in a new tv-free file, and the same activity-scoped
 * `LibraryViewModel` behind both.
 *
 * Pinned here because a JVM test cannot compose either layout: the dispatch,
 * the filter/sort strip, the hidden-title filter, the return-to-poster record,
 * the personal-lists pane and the per-source row menu at their contract level.
 */
class LibraryScreenMobileContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

    private fun libraryScreen(): String =
        source("com/kennyb1201/kbstream/ui/library/LibraryScreen.kt")

    private fun mobileLibrary(): String =
        source("com/kennyb1201/kbstream/ui/mobile/LibraryScreenMobile.kt")

    @Test
    fun `library dispatches on the form factor at its entry point`() {
        val library = libraryScreen()
        val dispatch = library.indexOf("if (!com.kennyb1201.kbstream.FormFactor.isTv)")
        val mobileCall = library.indexOf("LibraryScreenMobile(")
        assertTrue("LibraryScreen must branch on FormFactor.isTv", dispatch >= 0)
        assertTrue("the mobile branch must call LibraryScreenMobile", mobileCall > dispatch)
        val callBlock = library.substring(mobileCall)
            .substringBefore("val context = LocalContext.current")
        assertTrue(
            "the branch must hand over the same callback and ViewModel",
            callBlock.contains("onItemClick = onItemClick") &&
                callBlock.contains("viewModel = viewModel")
        )
        assertTrue(
            "the branch must return, so the TV page never composes on a phone",
            callBlock.contains("return")
        )
        assertTrue(
            "the TV page must still be the focus grid it was",
            library.substringAfter("val context = LocalContext.current")
                .contains("ItemGrid(")
        )
    }

    @Test
    fun `the mobile library is built on the touch twins and the mobile theme`() {
        val mobile = mobileLibrary()
        assertTrue(
            "the screen must apply MobileTheme",
            mobile.contains("MobileTheme {")
        )
        assertTrue(
            "posters are touch tiles that follow the global landscape switch",
            mobile.contains("ui.components.touch.TouchGlobalPosterTile")
        )
        assertTrue(
            "the row menu is the touch sheet",
            mobile.contains("ui.components.touch.PosterContextMenu")
        )
        assertTrue(
            "the filter and sort chips are the shared touch pill",
            mobile.contains("ui.components.touch.TouchChoiceChip")
        )
        assertTrue(
            "the create-list field and its confirm are the touch controls",
            mobile.contains("ui.components.touch.KBTextField") &&
                mobile.contains("ui.components.touch.KBButton")
        )
        assertFalse(
            "the mobile library must not import a tv-material3 widget",
            mobile.contains("import androidx.tv.material3.")
        )
    }

    @Test
    fun `the mobile library reads the tv library view model`() {
        val mobile = mobileLibrary()
        listOf(
            "viewModel.uiState",
            "viewModel.refresh()",
            "viewModel.setFilter(",
            "viewModel.setSort(",
            "viewModel.toggleHideWatched()",
            "viewModel.selectList(",
            // The create names its destination now, so the phone calls the same
            // per-source entry the TV rail does (local is one of its four).
            "viewModel.createList(",
            "viewModel.deleteLocalList(",
            "viewModel.removeItem("
        ).forEach { read ->
            assertTrue("mobile Library must use $read", mobile.contains(read))
        }
        listOf(
            "state.allItems",
            "state.localItems",
            "state.watchlistItems",
            "state.selectedListItems",
            "state.lists",
            "state.selectedList",
            "state.ratings",
            "state.watchedKeys",
            "state.partiallyWatchedKeys",
            "state.simklConnected",
            "state.mdbListConfigured"
        ).forEach { read ->
            assertTrue("mobile Library must read $read", mobile.contains(read))
        }
    }

    @Test
    fun `hidden titles drop out of every list, as on tv`() {
        val mobile = mobileLibrary()
        assertTrue(
            "the shared hidden-title filter, read once for the screen",
            mobile.contains("HiddenTitles.hides(") &&
                mobile.contains("rememberHiddenTitleKeys()")
        )
        listOf(
            "localItems = stateRaw.localItems.filterNot(::hiddenItem)",
            "allItems = stateRaw.allItems.filterNot(::hiddenItem)",
            "watchlistItems = stateRaw.watchlistItems.filterNot(::hiddenItem)",
            "selectedListItems = stateRaw.selectedListItems.filterNot(::hiddenItem)"
        ).forEach { filter ->
            assertTrue(
                "a hidden title must leave every library view: $filter",
                mobile.contains(filter)
            )
        }
    }

    @Test
    fun `the filter and sort strip is the tv one`() {
        val mobile = mobileLibrary()
        assertTrue(
            "all four filters are offered",
            mobile.contains("LibraryFilter.entries")
        )
        assertTrue(
            "all four sort fields are offered",
            mobile.contains("LibrarySort.entries")
        )
        assertTrue(
            "the selected sort carries its direction, so a second tap is not a no-op",
            mobile.contains("▲") && mobile.contains("▼")
        )
        assertTrue(
            "UNWATCHED toggles watched rows out of the grid",
            (mobile.contains("WATCHED HIDDEN") ||
                mobile.contains("R.string.library_watched_hidden")) &&
                mobile.contains("viewModel.toggleHideWatched()")
        )
        assertTrue(
            "each filter states its own empty case, and the watchlist's comes " +
                "from the one shared sentence the TV pane draws (waiting, " +
                "unreachable, not connected, genuinely empty)",
            mobile.contains("libraryWatchlistEmptyTextLocalized(") &&
                mobile.contains("failed = state.failedRemotes")
        )
    }

    @Test
    fun `a tap records the poster a back from detail returns to`() {
        val mobile = mobileLibrary()
        assertTrue(
            "the same record key the TV grid uses, so one page has one place",
            mobile.contains("BrowseReturnFocus.record(") &&
                mobile.contains("LIBRARY_BROWSE_SCREEN_KEY")
        )
        assertTrue(
            "and it is consumed on entry and scrolled to",
            mobile.contains("BrowseReturnFocus.consume(LIBRARY_BROWSE_SCREEN_KEY)") &&
                // scrollToItem counts ITEMS and this grid puts its full-span
                // rows first, so the poster offset is part of the restore.
                mobile.contains("gridState.scrollToItem(posterOffset + index)")
        )
        assertTrue(
            "the record is the dedupe key, not a position that re-sorting moves",
            mobile.contains("itemId = LocalLibraryStore.dedupeKey(")
        )
    }

    @Test
    fun `the personal-lists pane is a list, with a confirmed delete`() {
        val mobile = mobileLibrary()
        // The count-and-source line is now built by the shared wording module,
        // so the row
        // and the TV's row (and the action dialogs) cannot drift apart - the
        // saved community list's owner is added there, once.
        val wording =
            source("com/kennyb1201/kbstream/data/library/ListControlWording.kt")
        assertTrue(
            "rows show their count and source, from the wording both surfaces share",
            mobile.contains("text = list.controlSummary") &&
                wording.contains("fun summary(") &&
                wording.contains("\"\$itemCount titles\"")
        )
        // Spec audit 2026-11-18, Library H2: the gate is ownership, not locality.
        // A list this account owns is deletable from the phone whichever service
        // it lives on (the TV always allowed it); a SAVED community list is not -
        // it leaves by UNLIKING, which is the next branch.
        assertTrue(
            "only a list this account owns can be deleted, and a saved one leaves by unliking",
            mobile.contains("if (list.source.canManageList && !list.liked) {") &&
                mobile.contains("listPendingDelete = list") &&
                mobile.contains("if (list.liked) {")
        )
        assertTrue(
            "the press opens a confirmation, never the delete itself",
            mobile.contains("Dialog(onDismissRequest = { listPendingDelete = null })") &&
                mobile.contains("title = libraryRemoveConfirmTitleLocalized(list)") &&
                wording.contains("\"Delete list?\"") &&
                mobile.contains("viewModel.deleteLocalList(list.id)")
        )
        assertTrue(
            "a new list can be created from the phone",
            mobile.contains("\"+ NEW LIST\"") &&
                mobile.contains("viewModel.createList(createSource, newListName)")
        )
    }

    @Test
    fun `the phone create field picks its destination, as the rail does`() {
        val mobile = mobileLibrary()
        val field = mobile.substringAfter("if (showCreateField) {")
            .substringBefore("R.string.library_new_list")

        // The TV rail's four destinations, in its order, behind its gates: local
        // always, a tracker only when it is connected, BingeCat only when it is
        // connected AND mapped (an unmapped profile has no lists API to call).
        var cursor = -1
        listOf(
            "LibrarySource.LOCAL_LIST",
            "LibrarySource.TRAKT_LIST.takeIf { state.traktConnected }",
            "LibrarySource.MDBLIST_LIST.takeIf { state.mdbListConfigured }",
            "LibrarySource.BINGECAT_LIST.takeIf { state.bingecatConnected }"
        ).forEach { entry ->
            val at = field.indexOf(entry)
            assertTrue("the picker must offer $entry, in the rail's order", at > cursor)
            cursor = at
        }
        assertFalse(
            "Simkl has no custom-lists API, so it is never a create source",
            field.substringAfter("val createSources = listOfNotNull(").substringBefore(")")
                .contains("SIMKL")
        )

        // One label per destination, from the wording the TV rail now shares,
        // and the choice is what the create sends - THIS DEVICE too, so the
        // local list keeps exactly the behaviour it had.
        assertTrue(
            "each chip is named by the same wording the TV rail uses",
            field.contains("label = libraryCreateSourceLabelLocalized(source)")
        )
        assertTrue(
            "the chip press moves the choice the field sends",
            mobile.contains("var createSource by remember") &&
                field.contains("onClick = { createSource = source }")
        )
        assertEquals(
            "both the field's DONE and its CREATE button send the chosen source",
            2,
            Regex(Regex.escape("viewModel.createList(createSource, newListName)"))
                .findAll(field).count()
        )
        assertFalse(
            "nothing in the create field bypasses the picker for a local-only list",
            field.contains("viewModel.createLocalList(newListName)")
        )
    }

    @Test
    fun `a refused list write is said out loud, as on the TV`() {
        val mobile = mobileLibrary()
        assertTrue(
            "the phone reads the rail's one failure message",
            mobile.contains("val message = state.listActionMessage ?: return@LaunchedEffect") &&
                mobile.contains("listFeedback.show(message)") &&
                mobile.contains("viewModel.clearListActionMessage()")
        )
    }

    @Test
    fun `the row menu covers every source family`() {
        val mobile = mobileLibrary()
        listOf(
            "LibrarySource.LOCAL",
            "LibrarySource.MDBLIST_WATCHLIST",
            "LibrarySource.LOCAL_LIST",
            "LibrarySource.MDBLIST_LIST",
            "LibrarySource.TRAKT_WATCHLIST",
            "LibrarySource.TRAKT_LIST",
            "LibrarySource.SIMKL_WATCHLIST",
            "LibrarySource.SIMKL_LIST",
            // Step 3 gives BingeCat a watchlist and a list remove; its saved
            // list stays read-only and deliberately adds no action - the menu
            // still has to NAME every source rather than fall through an
            // omitted case.
            "LibrarySource.BINGECAT_WATCHLIST",
            "LibrarySource.BINGECAT_SAVED",
            "LibrarySource.BINGECAT_LIST"
        ).forEach { source ->
            assertTrue("the menu must handle $source", mobile.contains(source))
        }
        assertTrue(
            "removal is the view model's, and it is destructive",
            mobile.contains("viewModel.removeItem(selected)") &&
                (mobile.contains("Remove from this list") ||
                    mobile.contains("R.string.library_remove_from_this_list"))
        )
        assertTrue(
            "Simkl rows link back to their own page, as its attribution rules ask",
            mobile.contains("simklItemUrl(") &&
                (mobile.contains("\"View on Simkl\"") ||
                    mobile.contains("R.string.detail_view_on_simkl"))
        )
        // The watchlist's removal is the TV's real one. The old "Managed on
        // Simkl" row promised a removal and only dismissed the menu, and the
        // list bucket has no removal API - so it is a real Remove row for the
        // watchlist and no row at all for a SIMKL_LIST entry.
        assertTrue(
            "the Simkl watchlist can be removed from here, as on the TV",
            (mobile.contains("\"Remove from Simkl\"") ||
                mobile.contains("R.string.library_remove_from_simkl")) &&
                mobile.contains("viewModel.removeItem(selected)")
        )
        assertFalse(
            "and the dead row the phone used to draw is gone",
            mobile.contains("label = \"Managed on Simkl\"") ||
                mobile.contains("Remove it from your watchlist on simkl.com")
        )
        assertTrue(
            "and every row can go to its details, be added to a list and be hidden",
            mobile.contains("item.navigationId?.let") &&
                mobile.contains("LibraryAddTarget(") &&
                mobile.contains("hideTarget(")
        )
    }

    @Test
    fun `the header names every connected source and never ellipsizes one away`() {
        val mobile = mobileLibrary()
        val header = mobile.substringAfter("item(key = \"header\"")
            .substringBefore("item(key = \"filters\"")

        // Reading order, the same as the TV. Five names on a 360dp phone is
        // longer than the space beside the title used to be, and the ellipsis
        // ate the last one - which is BINGECAT, the feed that was there.
        var cursor = -1
        listOf(
            "add(\"LOCAL\")",
            "R.string.library_trakt",
            "R.string.library_simkl",
            "R.string.library_mdblist",
            "add(\"BINGECAT\")"
        ).forEach { anchor ->
            val at = header.indexOf(anchor)
            assertTrue("the header must name $anchor", at > cursor)
            cursor = at
        }

        // The gates are the Library section's own: connected, and for BingeCat
        // mapped too - an unmapped profile has no rows to offer, so naming it
        // would advertise nothing.
        assertTrue(
            "only a connected tracker is named",
            header.contains("if (state.traktConnected) add(stringResource(R.string.library_trakt))") &&
                header.contains("if (state.simklConnected) add(stringResource(R.string.library_simkl))") &&
                header.contains("if (state.mdbListConfigured) add(stringResource(R.string.library_mdblist))") &&
                header.contains("if (state.bingecatConnected) add(\"BINGECAT\")")
        )

        // The bug: the line shared the title's row, took weight(1f) and ended
        // in an ellipsis, so the last name was rendered off-screen. It now has
        // its own full-width line and wraps instead of clipping.
        val line = header.substringAfter(".joinToString(\" + \"),")
            .substringBefore("notice?.let")
        assertTrue(
            "the source line gets the full width under the title",
            line.contains("modifier = Modifier.fillMaxWidth()")
        )
        assertFalse(
            "a capped source line is how BINGECAT disappeared",
            line.contains("maxLines") ||
                line.contains("TextOverflow") ||
                line.contains("Modifier.weight(") ||
                line.contains("textAlign")
        )
        assertTrue(
            "the LIBRARY title keeps its own line at the left edge",
            (header.contains("text = \"LIBRARY\", color = KBAccent") ||
                (header.contains("text = stringResource(R.string.addons_library)") &&
                    header.contains("color = KBAccent"))) &&
                header.indexOf("R.string.addons_library") < header.indexOf("add(\"LOCAL\")")
        )
    }

    @Test
    fun `a row with no ids says so instead of swallowing the tap`() {
        val mobile = mobileLibrary()
        assertTrue(
            "a tracker row can carry only a title and a poster - it has no " +
                "detail page, and the tap reports that",
            mobile.contains("val navigationId = item.navigationId") &&
                mobile.contains("notice = libraryResources.getString(") &&
                mobile.contains("R.string.library_no_details_page,") &&
                mobile.contains("if (navigationId == null)")
        )
    }
}
