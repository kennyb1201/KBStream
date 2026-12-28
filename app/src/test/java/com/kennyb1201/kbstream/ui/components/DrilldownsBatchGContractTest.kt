package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.data.kb.KBContentItem
import com.kennyb1201.kbstream.data.kb.KBRail
import com.kennyb1201.kbstream.data.reporting.DrilldownsTrace
import com.kennyb1201.kbstream.ui.search.TitleTypeFilter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drilldowns Batch G contracts: in-grid tools, TV see-all stop, per-folder
 * synced pins, composition/fan-out bounds, geometry parity and the diagnostics
 * line. Pure tool filtering/sorting and the trace are driven directly; wiring
 * that lives in Android ViewModels/screens is pinned in source.
 */
class DrilldownsBatchGContractTest {

    private val sourceRoot: File by lazy {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return@lazy candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

    private data class Row(
        val title: String,
        val type: String,
        val year: Int? = null,
        val rating: Double? = null,
        val watched: Boolean = false
    )

    private fun sortRows(items: List<Row>, tools: DrilldownTools): List<Row> =
        applyDrilldownTools(
            items = items,
            tools = tools,
            titleOf = { it.title },
            typeOf = { it.type },
            yearOf = { it.year },
            ratingOf = { it.rating },
            isWatched = { it.watched }
        )

    private val rows = listOf(
        Row("Bravo", "series", 2020, 7.2, watched = true),
        Row("alpha", "movie", 1994, 8.4),
        Row("Charlie", "movie", 2010, 6.9)
    )

    @Test
    fun `in-grid tools sort, filter, search and hide watched deterministically`() {
        assertEquals(
            listOf("alpha", "Bravo", "Charlie"),
            sortRows(rows, DrilldownTools(sort = DrilldownSort.TITLE)).map { it.title }
        )
        assertEquals(
            listOf("Bravo", "Charlie", "alpha"),
            sortRows(rows, DrilldownTools(sort = DrilldownSort.NEWEST)).map { it.title }
        )
        assertEquals(
            listOf("alpha", "Charlie", "Bravo"),
            sortRows(rows, DrilldownTools(sort = DrilldownSort.OLDEST)).map { it.title }
        )
        assertEquals(
            listOf("alpha", "Bravo", "Charlie"),
            sortRows(rows, DrilldownTools(sort = DrilldownSort.RATING)).map { it.title }
        )
        assertEquals(
            listOf("Charlie"),
            sortRows(rows, DrilldownTools(typeFilter = TitleTypeFilter.MOVIES, search = "char"))
                .map { it.title }
        )
        assertEquals(
            listOf("alpha", "Charlie"),
            sortRows(rows, DrilldownTools(hideWatched = true)).map { it.title }
        )
    }

    @Test
    fun `tools wrap the loaded rails and the wires are on TV and phone`() {
        val rail = KBRail(
            sourceId = "s",
            title = "Rail",
            providerLabel = "Provider",
            items = listOf(
                KBContentItem(
                    id = "1",
                    type = "movie",
                    title = "Alpha",
                    posterUrl = null,
                    backdropUrl = null,
                    year = null,
                    rating = null
                ),
                KBContentItem(
                    id = "2",
                    type = "series",
                    title = "Beta",
                    posterUrl = null,
                    backdropUrl = null,
                    year = null,
                    rating = null
                )
            )
        )
        val filtered = applyDrilldownToolsToKbRails(
            rails = listOf(rail),
            tools = DrilldownTools(search = "alpha"),
            isWatched = { false }
        )
        assertEquals(listOf("Alpha"), filtered.single().items.map { it.title })
        assertTrue(
            "a rail whose every item is filtered out is dropped",
            applyDrilldownToolsToKbRails(
                rails = listOf(rail),
                tools = DrilldownTools(search = "nothing"),
                isWatched = { false }
            ).isEmpty()
        )

        val catalogTv = source("com/kennyb1201/kbstream/ui/home/CatalogGridScreen.kt")
        val catalogMobile =
            source("com/kennyb1201/kbstream/ui/mobile/CatalogGridScreenMobile.kt")
        listOf("catalog TV" to catalogTv, "catalog phone" to catalogMobile).forEach { (name, src) ->
            assertTrue("$name paints the tool bar", src.contains("DrilldownToolsBar("))
            assertTrue("$name applies tools over loaded items", src.contains("applyDrilldownToolsToMetas("))
            assertTrue("$name names loaded vs visible", src.contains("loadedCount = loadedCount"))
        }
        assertTrue(
            "phone tools are the touch twin (>=48dp chips in DrilldownToolsBar)",
            catalogMobile.contains("touch = true")
        )

        val layouts = source("com/kennyb1201/kbstream/ui/kb/KBFolderLayouts.kt")
        val mobileKb = source("com/kennyb1201/kbstream/ui/mobile/KBFolderScreenMobile.kt")
        assertTrue(layouts.contains("DrilldownToolsBar("))
        assertTrue(layouts.contains("applyDrilldownToolsToKbRails("))
        assertTrue(mobileKb.contains("DrilldownToolsBar("))
        assertTrue(mobileKb.contains("applyDrilldownToolsToKbRails("))
        assertTrue(mobileKb.contains("tools = tools"))

        val tools = source("com/kennyb1201/kbstream/ui/components/DrilldownTools.kt")
        assertTrue(tools.contains("val minHeight = if (touch) 48.dp else 36.dp"))
        assertTrue(tools.contains("drilldown_tools_showing_loaded"))
    }

    @Test
    fun `TV Home rails do not add a see-all stop after the last card`() {
        val home = source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
        assertFalse("the end-of-rail see-all button is gone", home.contains("HomeSeeAllStop("))
        assertFalse("no catalog or pinned rail appends a see-all item", home.contains("key = \"seeall"))
        assertFalse("the removed stop used the see-all label", home.contains("R.string.home_see_all"))
        assertTrue(
            "long-press still opens the grid",
            home.contains("R.string.library_open_in_grid") &&
                home.contains("onOpenCatalogGrid") &&
                home.contains("onOpenPinnedListGrid")
        )
    }

    @Test
    fun `KBFolder pin is per folder and per profile and syncs with tombstones`() {
        val prefs = source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
        assertTrue(prefs.contains("KEY_KB_FOLDER_GRID_PINS"))
        assertTrue(prefs.contains("fun getKbFolderGridPin(context: Context, folderId: String)"))
        assertTrue(prefs.contains("fun setKbFolderGridPin(context: Context, folderId: String, pinned: Boolean)"))
        assertTrue(prefs.contains("pins[folderId] = if (pinned) \"grid\" else \"\""))
        assertTrue(prefs.contains("fun mergeKbFolderGridPinMaps("))

        val payload = source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
        assertTrue(payload.contains("\"kb_folder_grid_pins\""))
        assertTrue(payload.contains("mergeKbFolderGridPinMaps("))

        val vm = source("com/kennyb1201/kbstream/ui/kb/KBFolderViewModel.kt")
        assertTrue(vm.contains("AppPreferences.getKbFolderGridPin(getApplication(), folderKey)"))
        assertTrue(vm.contains("AppPreferences.setKbFolderGridPin(getApplication(), target, folderId != null)"))
        assertTrue(
            "a profile switch resets the in-memory pin; the store is re-read for the incoming profile",
            vm.substringAfter("private fun dropForProfileSwitch()").contains("gridOverrideFolderId = null")
        )
    }

    @Test
    fun `fan-out is bounded, focus registries prune, and negative IMDb hits cache`() {
        val loader = source("com/kennyb1201/kbstream/data/kb/KBContentLoader.kt")
        assertTrue(loader.contains("const val SOURCE_FAN_OUT = 4"))
        assertTrue(loader.contains("Semaphore(permits = SOURCE_FAN_OUT)"))
        assertTrue(loader.contains("fanOut.withPermit { loadSource(source) }"))

        val catalog = source("com/kennyb1201/kbstream/ui/home/CatalogGridScreen.kt")
        assertTrue(
            "display tools are keyed on the pager count, not the snapshot list identity",
            catalog.contains("val displayItems = remember(lazyItems, loadedCount, tools, watchedKeys)")
        )
        assertTrue(catalog.contains("cardFocusRequesters.remove(cardKey)"))
        val layouts = source("com/kennyb1201/kbstream/ui/kb/KBFolderLayouts.kt")
        assertTrue(layouts.contains("focusRegistry.remove(cardKey)"))

        val repo = source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        assertTrue(repo.contains("resolutionNegativeHeld(\"i:\$key\", now)"))
        assertTrue(repo.contains("recordResolutionMissPersisted(\"i:\$key\", now)"))
        assertTrue(repo.contains("negres:i:\$key"))
    }

    @Test
    fun `geometry parity and Studio bounds`() {
        val layouts = source("com/kennyb1201/kbstream/ui/kb/KBFolderLayouts.kt")
        assertTrue(layouts.contains("val posterSize = rememberPosterSize()"))
        assertTrue(layouts.contains("GridCells.Adaptive(minSize = gridTileWidth)"))
        assertTrue(layouts.contains("landscapeTileWidth(posterSize.width)"))
        assertTrue(layouts.contains("TextOverflow.Ellipsis"))
        assertTrue(layouts.contains("contentDescription = titleText"))
        val chips = source("com/kennyb1201/kbstream/ui/components/touch/TouchChips.kt")
        assertTrue(chips.contains("contentDescription = label"))
        assertTrue(chips.contains("TextOverflow.Ellipsis"))

        val studio = source("com/kennyb1201/kbstream/ui/studio/StudioViewModel.kt")
        assertTrue(studio.contains("private val studioResolutionLimit = 300"))
        assertTrue(studio.contains(".take(studioResolutionLimit)"))
        assertTrue(studio.contains("DrilldownsTrace.recordStudio("))
    }

    @Test
    fun `drilldowns diagnostics carry counts only`() {
        DrilldownsTrace.resetForTest()
        DrilldownsTrace.recordFolder(
            railsPainted = 3,
            railsFailed = 1,
            pagingDepth = 2,
            pinScope = "profile-folder",
            sourceFanOut = 5
        )
        DrilldownsTrace.recordPinScope("profile-1", "folder-1", pinned = true)
        DrilldownsTrace.noteGenreId(28, isTv = false, sentId = 28)
        DrilldownsTrace.noteGenreId(28, isTv = true, sentId = 10759)
        val lines = DrilldownsTrace.lines()
        val all = lines.joinToString("\n")
        assertTrue(all.contains("drilldowns.folder: railsPainted=3 railsFailed=1 pagingDepth=2"))
        assertTrue(all.contains("pinScope=profile-folder sources=5"))
        assertTrue(all.contains("drilldowns.pin: scope=profile-folder pinned=true"))
        assertTrue(all.contains("drilldowns.genre: id=28 movie=28 tv=10759"))
        assertTrue("no folder/profile ids in the paste", !all.contains("folder-1"))
        assertTrue("no profile ids in the paste", !all.contains("profile-1"))
        assertTrue("no URLs in the paste", !all.contains("http"))

        for (i in 0 until 100) DrilldownsTrace.noteGenreId(i, isTv = false, sentId = i)
        assertTrue(DrilldownsTrace.lines().size <= 68)

        val diagnostics = source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        assertTrue(diagnostics.contains("DrilldownsTrace.lines().forEach { report.appendLine(it) }"))
        DrilldownsTrace.resetForTest()
    }
}
