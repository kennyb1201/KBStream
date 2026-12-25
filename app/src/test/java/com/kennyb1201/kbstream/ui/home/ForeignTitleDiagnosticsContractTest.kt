package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.reporting.HomeLanguageTrace
import java.io.File
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-25, Batch C: per-surface `droppedForeign=N` diagnostics.
 *
 * Billboard and addon catalog surfaces report how many known-foreign titles the
 * language verdict dropped; Top Today reports `droppedForeign=exempt` because
 * its ranked feed is never filtered; the Diagnostics paste carries the lines.
 */
class ForeignTitleDiagnosticsContractTest {

    private val vm by lazy { source(HOME_VM) }
    private val tmdb by lazy { source(TMDB) }
    private val diagnostics by lazy { source(DIAGNOSTICS) }

    @After
    fun tearDown() {
        HomeLanguageTrace.clearForTest()
    }

    @Test
    fun `per-surface trace names billboard and addon catalog ids`() {
        HomeLanguageTrace.clearForTest()
        val billboard = HomeLanguageTrace.recordBillboard(droppedForeign = 7, pages = 3)
        val catalog = HomeLanguageTrace.recordAddonCatalog(
            addonName = "AIOStreams",
            catalogId = "aiostreams.movie.top",
            railKey = "addon::aiostreams.movie.top::movie",
            droppedForeign = 4
        )
        val grid = HomeLanguageTrace.recordAddonGrid(
            addonName = "AIOStreams",
            catalogId = "aiostreams.movie.top",
            droppedForeign = 2
        )
        val topToday = HomeLanguageTrace.recordTopTodayExempt("top.movies.today")
        val lines = HomeLanguageTrace.lines()

        assertTrue(
            billboard.contains("surface=billboard") &&
                billboard.contains("droppedForeign=7") &&
                billboard.contains("pages=3")
        )
        assertTrue(
            catalog.contains("surface=addonCatalog") &&
                catalog.contains("addon=AIOStreams") &&
                catalog.contains("catalog=aiostreams.movie.top") &&
                catalog.contains("droppedForeign=4")
        )
        assertTrue(
            grid.contains("surface=addonGrid") &&
                grid.contains("catalog=aiostreams.movie.top") &&
                grid.contains("droppedForeign=2")
        )
        assertTrue(
            "Top Today reports exempt, not dropped",
            topToday.contains("surface=topToday") &&
                topToday.contains("catalog=top.movies.today") &&
                topToday.contains("droppedForeign=exempt") &&
                !topToday.contains("droppedForeign=0")
        )
        assertTrue(lines.containsAll(listOf(billboard, catalog, grid, topToday)))
    }

    @Test
    fun `the latest line per surface replaces rather than grows without bound`() {
        HomeLanguageTrace.clearForTest()
        HomeLanguageTrace.recordBillboard(2, 1)
        val latest = HomeLanguageTrace.recordBillboard(5, 2)
        val lines = HomeLanguageTrace.lines()
        assertTrue(lines.contains(latest))
        assertFalse(lines.any { it.contains("droppedForeign=2") })
        repeat(HomeLanguageTrace.MAX_SURFACES + 10) { index ->
            HomeLanguageTrace.recordAddonCatalog("addon", "catalog$index", "key$index", 0)
        }
        assertTrue(HomeLanguageTrace.lines().size <= HomeLanguageTrace.MAX_SURFACES)
    }

    @Test
    fun `Home logs billboard and catalog drops and Diagnostics prints the trace`() {
        assertTrue(
            "the billboard walk accumulates page drops and logs the surface",
            vm.contains("droppedForeignTotal += (moviePage?.droppedForeign ?: 0)") &&
                vm.contains("HomeLanguageTrace.recordBillboard(droppedForeignTotal, walked)") &&
                vm.contains("Log.i(\n                \"HOME_LANG\",")
        )
        assertTrue(
            "the addon behind-row pass reports drops with addon and catalog id",
            vm.contains("recordCatalogLanguageDrop(\n                    railKey,") &&
                vm.contains("HomeLanguageTrace.recordAddonCatalog(") &&
                vm.contains("addonName = info?.addonName ?: \"unknown\"") &&
                vm.contains("catalogId = info?.catalogId ?: railKey")
        )
        assertTrue(
            "paging and the open grid report their drops too",
            vm.contains("recordCatalogLanguageDrop(railKey, filteredBase, filtered)") &&
                vm.contains("HomeLanguageTrace.recordAddonGrid(")
        )
        assertTrue(
            "the repository exposes the drop count without a second fetch",
            tmdb.contains("filterByBrowseLanguageMetasWithCount(") &&
                tmdb.contains("BrowseLanguageFilterResult(kept, metas.size - kept.size)")
        )
        assertTrue(
            "the Diagnostics paste includes the lang.rail lines",
            diagnostics.contains("HomeLanguageTrace.lines().forEach { report.appendLine(it) }")
        )
    }

    @Test
    fun `Top Today logs and traces the exemption without filtering`() {
        val pinned = vm.substringAfter("private suspend fun loadPinnedTopTodayRails(")
            .substringBefore("private val _libraryRailItems")
        assertTrue(
            pinned.contains("HomeLanguageTrace.recordTopTodayExempt(catalogId)")
        )
        assertFalse(
            pinned.contains("filterByBrowseLanguageMetas") ||
                pinned.contains("recordCatalogLanguageDrop")
        )
    }

    @Test
    fun `sibling surfaces stay filtered by inheritance or named exempt`() {
        val screens = source(HOME_SCREEN)
        assertTrue(
            "Home screensaver pool comes from the filtered rails (Top Today exempt on its own rail)",
            screens.contains("screensaverSlides(rails.flatMap { rail -> rail.items })")
        )
        val libraryLoader = source(LIBRARY_LOADER)
        assertFalse(
            "pinned Library rails are own content, never language-filtered",
            libraryLoader.contains("filterByBrowseLanguageMetas") ||
                libraryLoader.contains("browseLanguageAllowsOriginal")
        )
        val sports = source(SPORTS_VM)
        assertFalse(
            "Sports Hub uses scores/guide data, not the TMDB title catalog",
            sports.contains("filterByBrowseLanguageMetas") ||
                sports.contains("trendingDayPage")
        )
    }

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val HOME_VM = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val HOME_SCREEN = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
        const val TMDB = "com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt"
        const val DIAGNOSTICS = "com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"
        const val LIBRARY_LOADER =
            "com/kennyb1201/kbstream/ui/home/LibraryHomeRailLoader.kt"
        const val SPORTS_VM =
            "com/kennyb1201/kbstream/ui/sports/SportsHubViewModel.kt"
    }
}
