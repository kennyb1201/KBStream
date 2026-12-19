package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch A: chain/tab contract and wiring for the Ratings heatmap. */
class DetailRatingsContractTest {

    private fun read(fileName: String): String =
        File(
            findMainSourceRoot(),
            "com/kennyb1201/kbstream/ui/detail/$fileName"
        ).readText()

    private fun stripComments(text: String): String =
        text
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("//[^\\n]*"), "")

    private fun normalized(text: String): String =
        stripComments(text).replace(Regex("\\s+"), " ").trim()

    private fun rows(
        episodes: Boolean = false,
        ratingsGrid: Boolean = false
    ) = DetailRowPresence(
        hasGenreRow = false,
        hasKeywordsRow = false,
        hasEpisodesRow = episodes,
        hasRatingsGridRow = ratingsGrid,
        hasPeopleRow = false,
        hasNetworkRow = false,
        hasProductionRow = false,
        hasReviewsRow = false,
        hasCollectionRow = false,
        hasMoreLikeThisRow = false,
        hasMediaRow = false
    )

    @Test
    fun `Ratings tab sits between Episodes and Cast and is series-only`() {
        val order = DetailTab.entries.map { it.name }
        assertEquals(order.indexOf("EPISODES") + 1, order.indexOf("RATINGS"))
        assertEquals(order.indexOf("RATINGS") + 1, order.indexOf("CAST"))
        assertTrue(DetailTabChain.stableTabs(true).contains(DetailTab.RATINGS))
        assertFalse(DetailTabChain.stableTabs(false).contains(DetailTab.RATINGS))
        assertEquals(
            "Loading ratings…",
            DetailTabChain.placeholder(DetailTab.RATINGS, loading = true)
        )
        assertEquals(
            "No episode ratings for this title.",
            DetailTabChain.placeholder(DetailTab.RATINGS, loading = false)
        )
        assertEquals(
            DetailTab.EPISODES,
            DetailTabChain.stableDefaultTab(true)
        )
        assertEquals(
            DetailTab.DETAILS,
            DetailTabChain.historyDefaultTab(true, false)
        )
    }

    @Test
    fun `Ratings tab presence follows the episode shape`() {
        val series = rows(episodes = true, ratingsGrid = true)
        val presence = DetailTabPresence.of(series)
        assertTrue(presence.hasRatingsTab)
        assertTrue(DetailTabChain.exists(DetailTab.RATINGS, presence))
        assertFalse(DetailTabChain.exists(DetailTab.RATINGS, DetailTabPresence.of(rows())))
    }

    @Test
    fun `RATINGS_GRID is scoped to Ratings and sits right after TABS`() {
        val order = DetailRow.entries.map { it.name }
        assertEquals(order.indexOf("TABS") + 1, order.indexOf("RATINGS_GRID"))
        val page = rows(episodes = true, ratingsGrid = true)
        val ratings = DetailTabChain.rowPresence(DetailTab.RATINGS, page)
        assertTrue(DetailFocusChain.exists(DetailRow.RATINGS_GRID, ratings))
        assertEquals(
            DetailRow.RATINGS_GRID,
            DetailFocusChain.nextRow(DetailRow.TABS, DetailFocusDirection.DOWN, ratings)
        )
        assertEquals(
            DetailRow.TABS,
            DetailFocusChain.nextRow(DetailRow.RATINGS_GRID, DetailFocusDirection.UP, ratings)
        )
        assertNull(
            DetailFocusChain.nextRow(DetailRow.RATINGS_GRID, DetailFocusDirection.DOWN, ratings)
        )
        DetailTab.entries
            .filter { it != DetailTab.RATINGS }
            .forEach { tab ->
                assertFalse(
                    "RATINGS_GRID must not exist in $tab",
                    DetailFocusChain.exists(
                        DetailRow.RATINGS_GRID,
                        DetailTabChain.rowPresence(tab, page)
                    )
                )
            }
    }

    @Test
    fun `screen wires the grid row, chain ask, and tab content`() {
        val screen = normalized(read("DetailScreen.kt"))
        assertTrue(screen.contains("if (activeTab == DetailTab.RATINGS)"))
        assertTrue(screen.contains("key = RATINGS_GRID_ROW_KEY"))
        assertTrue(screen.contains("DetailRatingsTab("))
        assertTrue(screen.contains("traceRowFocus(DetailRow.RATINGS_GRID)"))
        assertTrue(screen.contains("DetailRow.RATINGS_GRID -> RATINGS_GRID_ROW_KEY"))
        assertTrue(screen.contains("suspend fun focusRatingsGrid()"))
        assertTrue(screen.contains("DetailRow.RATINGS_GRID -> { if (focusRatingsGrid())"))
        assertTrue(screen.contains("hasRatingsGridRow = normalizedType == \"series\""))
        assertTrue(screen.contains("DetailTab.RATINGS -> if (!ratingsHasScores)"))
        assertTrue(screen.contains("viewModel.ensureRatingsLoaded()"))
    }

    @Test
    fun `grid composable owns 2D keys, Back return, and lazy rows`() {
        val grid = normalized(read("DetailRatingsGrid.kt"))
        assertTrue(grid.contains("Key.DirectionLeft"))
        assertTrue(grid.contains("Key.DirectionRight"))
        assertTrue(grid.contains("Key.DirectionUp"))
        assertTrue(grid.contains("Key.DirectionDown"))
        assertTrue(grid.contains("BackHandler(enabled = focused) { onExitToStrip() }"))
        assertTrue(grid.contains("focusRequester(gridFocusRequester)"))
        assertTrue(grid.contains("LazyColumn("))
        assertTrue(grid.contains("horizontalScroll(hScroll)"))
        assertTrue(grid.contains("ratingHeatStep(score)"))
        assertTrue(grid.contains("KBShapeSmall"))
        assertTrue("the cell shape token is the focus ring shape token", grid.contains("KBAccentFocus"))
        assertFalse("the grid must never mix TMDB votes in", grid.contains("voteAverage"))
        assertFalse("grid paints no spinner", grid.contains("CircularProgressIndicator"))
    }

    @Test
    fun `opening Ratings may trigger only the existing rating leg for the current season`() {
        val vm = normalized(read("DetailViewModel.kt"))
        assertTrue(vm.contains("fun ensureRatingsLoaded()"))
        assertTrue(vm.contains("ratingsTabRequested = true loadEpisodeRatings(season = season, parentId = imdbId)"))
        assertTrue(vm.contains("fun loadRatingsSeasonEpisodes(season: Int)"))
        assertTrue(vm.contains("getSeasonEpisodes(tvId, season, imdbId)"))
        assertFalse(
            "the grid's lazy season loader must not call OMDb",
            vm.substringAfter("fun loadRatingsSeasonEpisodes(")
                .substringBefore("private fun loadEpisodeRatings(")
                .contains("omdbRepository")
        )
    }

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
        throw AssertionError("main source root not found")
    }
}
