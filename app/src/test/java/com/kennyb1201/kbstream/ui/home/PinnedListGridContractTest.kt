package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SEE ALL on pinned Library list rails, phone first and TV parity.
 *
 * The pill was catalog-only because [com.kennyb1201.kbstream.ui.mobile.MobileSection]
 * took an optional `onSeeAll` and only the add-on rail passed it. A pinned rail
 * is already fully loaded and filtered, so the grid reuses the existing
 * seed-only CatalogGrid pager instead of reading around the loader or building
 * a second grid screen.
 */
class PinnedListGridContractTest {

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

    private fun window(text: String, start: String, end: String): String {
        val from = text.indexOf(start)
        assertTrue("missing start marker: $start", from >= 0)
        val to = text.indexOf(end, from + start.length)
        assertTrue("missing end marker: $end after $start", to > from)
        return text.substring(from, to)
    }

    private fun count(text: String, needle: String): Int =
        Regex(Regex.escape(needle)).findAll(text).count()

    private val mobileHome =
        source("com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt")
    private val tvHome =
        source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
    private val activity =
        source("com/kennyb1201/kbstream/MainActivity.kt")
    private val viewModel =
        source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
    private val loader =
        source("com/kennyb1201/kbstream/ui/home/LibraryHomeRailLoader.kt")
    private val navRoutes =
        source("com/kennyb1201/kbstream/ui/navigation/NavRoutes.kt")
    private val navGraph =
        source("com/kennyb1201/kbstream/ui/navigation/NavHostGraph.kt")
    private val serialization =
        source("com/kennyb1201/kbstream/NavStateSerialization.kt")
    private val tvGrid =
        source("com/kennyb1201/kbstream/ui/home/CatalogGridScreen.kt")
    private val phoneGrid =
        source("com/kennyb1201/kbstream/ui/mobile/CatalogGridScreenMobile.kt")

    @Test
    fun `the pinned rail is wired to the same SEE ALL pill as catalogs`() {
        assertTrue(
            "the phone Home takes the pinned grid callback beside the catalog one",
            mobileHome.contains("onOpenCatalogGrid: (Rail) -> Unit,") &&
                mobileHome.contains("onOpenPinnedListGrid: (LibraryHomeRailUi) -> Unit,")
        )
        val rail = window(
            mobileHome,
            "private fun MobileLibraryListRail(",
            "A Continue Watching card, in the television rail's own design."
        )
        assertTrue(
            "the pinned rail takes onSeeAll and hands it to MobileSection",
            rail.contains("onSeeAll: () -> Unit") &&
                rail.contains("onSeeAll = onSeeAll")
        )
        assertTrue(
            "the merged-order pinned call site passes the pill callback with the rail",
            mobileHome.contains(
                "onSeeAll = { onOpenPinnedListGrid(pinnedRail) }"
            )
        )
        assertTrue(
            "the TV Home threads the callback too (for its long-press door)",
            tvHome.contains("onOpenPinnedListGrid: (LibraryHomeRailUi) -> Unit = {}") &&
                tvHome.contains("onOpenPinnedListGrid = onOpenPinnedListGrid")
        )
    }

    @Test
    fun `the grid route carries the pin identity and the shell seeds it`() {
        val route = window(activity, "data class CatalogGrid(", ") : Screen()")
        assertTrue(
            "the route gains nullable pin fields with defaults for old state",
            route.contains("val pinSource: String? = null,") &&
                route.contains("val pinId: String? = null,")
        )
        assertTrue(
            "the shell seeds from the rail and routes the pin, title and blank addon",
            activity.contains("onOpenPinnedListGrid = { rail ->") &&
                activity.contains("shellHomeVmRef[0]?.openPinnedListInGrid(rail)") &&
                activity.contains("title = rail.pin.name,") &&
                activity.contains("addonName = \"\",") &&
                activity.contains("pinSource = rail.pin.source,") &&
                activity.contains("pinId = rail.pin.id,")
        )
        assertTrue(
            "both grid screens receive the pin fields from the route",
            count(activity, "pinSource = current.pinSource,") >= 2 &&
                count(activity, "pinId = current.pinId,") >= 2
        )
        assertTrue(
            "NavRoutes maps the fields both ways and NavHostGraph keeps them",
            navRoutes.contains("val pinSource: String? = null,") &&
                navRoutes.contains("val pinId: String? = null,") &&
                navRoutes.contains("pinSource = screen.pinSource,") &&
                navRoutes.contains("pinId = screen.pinId,") &&
                navRoutes.contains("pinSource = route.pinSource,") &&
                navRoutes.contains("pinId = route.pinId,") &&
                navGraph.contains("pinSource = route.pinSource,") &&
                navGraph.contains("pinId = route.pinId,")
        )
        assertTrue(
            "the saved state keeps the pin fields, not the catalog fallback",
            serialization.contains("screen.pinSource?.let { put(\"pinSource\", it) }") &&
                serialization.contains("screen.pinId?.let { put(\"pinId\", it) }") &&
                serialization.contains("pinSource = json.optNullableString(\"pinSource\"),") &&
                serialization.contains("pinId = json.optNullableString(\"pinId\"),")
        )
        assertEquals(
            "still one CatalogGrid route - no second grid destination",
            1,
            count(navRoutes, "@SerialName(\"catalog-grid\")")
        )
    }

    @Test
    fun `TV pinned card long-press reaches the shared menu and one grid door`() {
        assertTrue(
            "the poster menu target carries the pinned rail beside the catalog rail",
            tvHome.contains(
                "val pinnedRail: LibraryHomeRailUi? = null"
            )
        )
        val pinnedRailBlock = window(
            tvHome,
            "fun PinnedLibraryRail(",
            "/** The loaded rail behind one merged pin entry"
        )
        assertTrue(
            "the TV pinned rail opens the standard poster menu and remembers its card",
            pinnedRailBlock.contains("onLongPress = { meta, requester ->") &&
                pinnedRailBlock.contains("lastPosterFocusRequester = requester") &&
                pinnedRailBlock.contains(
                    "posterMenu = PosterMenuTarget(meta, pinnedRail = rail)"
                )
        )
        val tvRail = window(
            tvHome,
            "private fun LibraryListHomeRail(",
            "private fun BuiltinTopPicksRail("
        )
        assertTrue(
            "the TV pinned rail cards take long-press and pass it to both card shapes",
            tvRail.contains("onLongPress: (MetaPreview, FocusRequester) -> Unit") &&
                tvRail.contains("val cardLongClick = remember(meta, requester)") &&
                count(tvRail, "onLongClick = cardLongClick") >= 2
        )
        val menu = window(
            tvHome,
            "posterMenu?.let { target ->",
            "// Long-press menu for a tile on a Browse rail"
        )
        assertTrue(
            "the menu has exactly one conditional grid door: pinned list or catalog",
            menu.contains("val openInGridAction =") &&
                menu.contains("target.pinnedRail != null ->") &&
                menu.contains("target.rail != null ->") &&
                menu.contains("else -> null") &&
                menu.contains("listOfNotNull(") &&
                menu.contains("openInGridAction,") &&
                count(menu, "R.string.library_open_in_grid") == 2
        )
        assertTrue(
            "pinned copy speaks of the list and calls the pinned grid callback",
            (menu.contains("description = \"Browse this whole list as a poster grid\"") ||
                menu.contains("R.string.library_browse_this_whole_list_as_a_poster")) &&
                menu.contains("target.pinnedRail?.let(onOpenPinnedListGrid)")
        )
        assertTrue(
            "catalog copy and callback are unchanged",
            (menu.contains("description = \"Browse this whole catalog as a poster grid\"") ||
                menu.contains("R.string.library_browse_this_whole_catalog_as_a_poster")) &&
                menu.contains("target.rail?.let(onOpenCatalogGrid)")
        )
        assertTrue(
            "Top Picks has neither rail nor pin, so the conditional row is omitted",
            tvHome.contains("posterMenu = PosterMenuTarget(meta)")
        )
        assertTrue(
            "TV pinned rails keep the grid door only on the long-press menu",
            !tvHome.contains("HomeSeeAllStop(") &&
                !tvHome.contains("onSeeAll = { onOpenPinnedListGrid(rail) }")
        )
    }

    @Test
    fun `the pin grid seeds from the rail and restores through the shared loader passes`() {
        val press = window(
            viewModel,
            "fun openPinnedListInGrid(rail: LibraryHomeRailUi)",
            "fun closeCatalogGrid()"
        )
        assertTrue(
            "the press seed is identified by pin.key and seeds the rail's items",
            press.contains("val pinKey = rail.pin.key") &&
                press.contains("identity = pinKey") &&
                press.contains("flowOf(PagingData.from(rail.items))") &&
                press.contains(".cachedIn(gridScope)") &&
                press.contains("_catalogGridServedItems.value = rail.items.isNotEmpty()") &&
                press.contains("catalogGridScrollIdentity = null") &&
                press.contains("catalogGridScrollIndex = 0")
        )
        val route = window(
            viewModel,
            "suspend fun openPinnedListInGrid(",
            "fun openPinnedListInGrid(rail: LibraryHomeRailUi)"
        )
        assertTrue(
            "restore rebuilds the pin and guards an already-open same-pin grid",
            route.contains("LibraryHomeRailPin(") &&
                route.contains("source = pinSource, id = pinId, name = title") &&
                route.contains("if (_catalogGridHeader.value?.identity == pin.key) { return }")
        )
        assertTrue(
            "restore reads and filters through the shared loader helpers, never copies",
            route.contains("LibraryHomeRailItems.loadOrNull(getApplication(), pin)") &&
                route.contains("rows.mapNotNull { it.homeRailMeta() }") &&
                route.contains("filtered(metas, tmdbRepository)")
        )
        assertTrue(
            "a null restore fails through the paging source so the grid can " +
                "show failure with RETRY, and never falls back to a catalog lookup",
            route.contains("PinnedListGridPagingSource") &&
                route.contains("?: throw IllegalStateException(\"pinned list unavailable\")") &&
                route.contains("_catalogGridServedItems.value = items.isNotEmpty()") &&
                !route.contains(".getOrNull().orEmpty()") &&
                !route.contains("openCatalogInGrid")
        )
        assertTrue(
            "the conversion and filter passes are shared internal helpers",
            loader.contains("internal fun LibraryItem.homeRailMeta(): MetaPreview?") &&
                loader.contains("internal suspend fun filtered(") &&
                loader.contains("internal data class RailPass(")
        )
        assertTrue(
            "both grid screens take the pin arm and reopen with the pin identity",
            tvGrid.contains("pinSource: String? = null,") &&
                tvGrid.contains("pinId: String? = null,") &&
                tvGrid.contains("viewModel.openPinnedListInGrid(title, pinSource, pinId)") &&
                phoneGrid.contains("pinSource: String? = null,") &&
                phoneGrid.contains("pinId: String? = null,") &&
                phoneGrid.contains("viewModel.openPinnedListInGrid(title, pinSource, pinId)") &&
                !tvGrid.contains("openPinnedListInGrid(rail)") &&
                !phoneGrid.contains("openPinnedListInGrid(rail)")
        )
        assertFalse(
            "the catalog seed-only pager is reused, not replaced by a second grid screen",
            activity.contains("data class PinnedListGrid")
        )
    }
}
