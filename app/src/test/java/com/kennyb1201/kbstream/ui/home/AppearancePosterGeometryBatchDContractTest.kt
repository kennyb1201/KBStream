package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Appearance Batch D: poster geometry denominator.
 *
 * Every poster grid/rail family reads Poster Size (or its touch twin) or is
 * named fixed with a reason. A new grid that ignores Poster Size should fail
 * this contract until it is added here or documented as a fixed exception.
 */
class AppearancePosterGeometryBatchDContractTest {

    @Test
    fun `poster grids and rails read Poster Size or the touch twin`() {
        val posterReaders = listOf(
            "ui/home/HomeScreen.kt" to "rememberHomeRailCardSize(",
            "ui/home/HomeViewModel.kt" to "posterWidthDp = posterSize.width.value",
            "ui/home/CatalogGridScreen.kt" to "rememberPosterSize()",
            "ui/kb/KBFolderLayouts.kt" to "rememberFolderCardSize(",
            "ui/kb/KBHomeSlots.kt" to "folderTileSize(folder.tileShape, rememberPosterSize())",
            "ui/collection/CollectionScreen.kt" to "rememberPosterSize()",
            "ui/search/SearchScreen.kt" to "rememberPosterSize()",
            "ui/browse/BrowseRailSeeAll.kt" to "rememberPosterSize()",
            "ui/search/PickerScreen.kt" to "rememberPosterSize()",
            "ui/actor/ActorScreen.kt" to "rememberPosterSize()",
            "ui/library/LibraryScreen.kt" to "rememberPosterSize()",
            "ui/decade/DecadeScreen.kt" to "rememberPosterSize()",
            "ui/tag/TagScreen.kt" to "rememberPosterSize()",
            "ui/studio/StudioScreen.kt" to "rememberPosterSize()"
        )
        posterReaders.forEach { (file, token) ->
            assertTrue("$file must read Poster Size via $token", source(file).contains(token))
        }
        val touchReaders = listOf(
            "ui/mobile/HomeScreenMobile.kt",
            "ui/mobile/DetailScreenMobile.kt",
            "ui/mobile/SearchScreenMobile.kt",
            "ui/mobile/LibraryScreenMobile.kt",
            "ui/mobile/CollectionScreenMobile.kt",
            "ui/mobile/ActorScreenMobile.kt",
            "ui/mobile/CatalogGridScreenMobile.kt",
            "ui/mobile/KBFolderScreenMobile.kt"
        )
        touchReaders.forEach { file ->
            assertTrue("$file must read the touch Poster Size", source(file).contains("rememberTouchPosterSize"))
        }
    }

    @Test
    fun `named fixed Home episode card geometry stays deliberate`() {
        val home = source("ui/home/HomeScreen.kt")
        assertTrue(
            "home names its fixed episode-card exception",
            home.contains("D6 named fixed: schedule/upcoming episode tiles") &&
                home.contains("D6 named fixed: continue-watching/next-up episode cards")
        )
        assertTrue(
            "legacy rail defaults stay documented for the warm contract",
            home.contains("HomeRailMetrics.LANDSCAPE_WIDTH_DP.dp")
        )
    }

    @Test
    fun `TV Home rails and skeletons follow Poster Size and landscape`() {
        val home = source("ui/home/HomeScreen.kt")
        assertTrue(home.contains("val cardSize = rememberHomeRailCardSize(landscapeCards)"))
        assertTrue(home.contains("landscapeTileWidth(posterSize.width)"))
        assertTrue(home.contains("landscapeTileHeight(posterSize.width)"))
        val skeleton = home.substringAfter("val skeletonSize = rememberPosterSize()")
            .substringBefore("val error = homeError", missingDelimiterValue = home)
        assertTrue(skeleton.contains("val skeletonLandscape = rememberHomeLandscape()"))
        assertTrue(skeleton.contains("landscapeTileWidth(skeletonSize.width)"))
        assertTrue(skeleton.contains("landscapeTileHeight(skeletonSize.width)"))
        assertTrue(skeleton.contains("shape = posterEdgeShape()"))
        assertTrue(source("ui/home/HomeViewModel.kt").contains("HomeRailMetrics.artSizePx("))
    }

    @Test
    fun `KB folder grids fit landscape cards without double scaling`() {
        val kb = source("ui/kb/KBFolderLayouts.kt")
        assertTrue(kb.contains("posterWidth = gridPosterSize.width"))
        assertTrue(kb.contains("posterHeight = gridPosterSize.height"))
        assertTrue(kb.contains("columns = if (gridLandscape) 4 else 6"))
        assertTrue(kb.contains("shape = posterEdgeShape()"))
        assertTrue(kb.contains("val gridTileWidth = if (gridLandscape)"))
        val slots = source("ui/kb/KBHomeSlots.kt")
        assertTrue(slots.contains("val tileSize = folderTileSize(folder.tileShape, rememberPosterSize())"))
        assertTrue(slots.contains("val shortcutPosterSize = rememberPosterSize()"))
    }

    @Test
    fun `every skeleton caller takes edge shape and landscape-aware dimensions`() {
        val callers = listOf(
            "ui/home/HomeScreen.kt",
            "ui/home/CatalogGridScreen.kt",
            "ui/kb/KBFolderLayouts.kt",
            "ui/actor/ActorScreen.kt",
            "ui/search/SearchScreen.kt",
            "ui/decade/DecadeScreen.kt",
            "ui/tag/TagScreen.kt",
            "ui/studio/StudioScreen.kt",
            "ui/mobile/HomeScreenMobile.kt",
            "ui/mobile/DetailScreenMobile.kt",
            "ui/mobile/SearchScreenMobile.kt"
        )
        callers.forEach { file ->
            val src = source(file)
            assertTrue("$file: skeleton shape", src.contains("shape = posterEdgeShape()") ||
                src.contains("shape = skeletonShape"))
            assertTrue("$file: landscape width", src.contains("landscapeTileWidth("))
            assertTrue("$file: landscape height", src.contains("landscapeTileHeight("))
            assertTrue("$file: poster edge imported", src.contains("posterEdgeShape"))
        }
    }

    @Test
    fun `poster grids leave at least the focus glow radius at top and sides`() {
        val catalog = source("ui/home/CatalogGridScreen.kt")
        val grid = catalog.substringAfter("LazyVerticalGrid(").substringBefore("itemsIndexed(")
        assertTrue(grid.contains("start = KBScreenEdge"))
        assertTrue(grid.contains("end = KBScreenEdge"))
        assertTrue(grid.contains("top = KBFocusRowInset"))
        assertFalse("CatalogGrid must not clip first-row glow with 4dp top", grid.contains("top = 4.dp"))

        listOf(
            "ui/browse/BrowseRailSeeAll.kt" to "top = KBFocusRowInset",
            "ui/search/PickerScreen.kt" to "top = KBFocusRowInset"
        ).forEach { (file, token) ->
            val src = source(file)
            assertTrue("$file: $token", src.contains(token))
        }
        listOf(
            "ui/mobile/KBFolderScreenMobile.kt",
            "ui/mobile/BrowseSectionsMobile.kt"
        ).forEach { file ->
            val grid = source(file).substringAfter("LazyVerticalGrid(").take(800)
            assertFalse("$file must not keep an under-glow grid top", grid.contains("top = 6.dp") ||
                grid.contains("top = 8.dp"))
        }
        assertTrue("glow radius token", source("ui/theme/Theme.kt").contains("val KBFocusGlow = 12.dp"))
        assertTrue("grid inset token", source("ui/theme/Theme.kt").contains("val KBFocusRowInset = 16.dp"))
    }

    private fun source(relative: String): String {
        val file = File(mainRoot(), "com/kennyb1201/kbstream/$relative")
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun mainRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
