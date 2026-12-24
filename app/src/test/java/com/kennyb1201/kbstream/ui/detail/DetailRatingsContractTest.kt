package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.R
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

    private fun readMobile(fileName: String): String =
        File(
            findMainSourceRoot(),
            "com/kennyb1201/kbstream/ui/mobile/$fileName"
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
            R.string.detail_placeholder_ratings_loading,
            DetailTabChain.placeholderRes(DetailTab.RATINGS, loading = true)
        )
        assertEquals(
            R.string.detail_placeholder_ratings_empty,
            DetailTabChain.placeholderRes(DetailTab.RATINGS, loading = false)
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

    @Test
    fun `TV cell press branches on auto-select at press time and never uses long press`() {
        val screen = normalized(read("DetailScreen.kt"))
        val grid = read("DetailRatingsGrid.kt")
        assertTrue(
            screen.contains("onCellPress = { season, episode -> pressRatingCell(season, episode) }")
        )
        assertTrue(
            "the shared episode-card target builder exists once",
            screen.contains("internal fun episodeStreamsTarget(")
        )
        assertTrue(
            "the card click uses the shared builder",
            screen.contains(
                "episodeStreamsTarget( episode = ep, season = effectiveSeason ?: 1, " +
                    "resume = resumeRow, totalEpisodesInSeason = airedEpisodesInSeason"
            )
        )
        val press = screen.substringAfter("fun pressRatingCell(")
            .substringBefore("LaunchedEffect( ratingsPendingPlay")
        assertTrue(press.contains("AppPreferences.getAutoSelectStream(context)"))
        assertTrue(press.contains("playRatingEpisode(resolved, season)"))
        assertTrue(press.contains("jumpToRatingEpisode(season, episode)"))
        assertTrue(press.contains("viewModel.loadRatingsSeasonEpisodes(season)"))
        assertTrue(press.contains("ratingsPendingPlay = season to episode"))
        assertTrue(press.contains("isEpisodeUnavailable(resolved.airDate, today)"))
        val play = screen.substringAfter("fun playRatingEpisode(")
            .substringBefore("fun pressRatingCell(")
        assertTrue(play.contains("episodeStreamsTarget("))
        assertTrue(
            "the grid play counts the target season's aired episodes",
            play.contains("totalEpisodesInSeason = seasonEpisodeNumbersFor(season)?.size")
        )
        assertTrue(play.contains("onNavigateStreams("))
        assertTrue(screen.contains("ratingsPendingPlay,"))
        assertTrue(screen.contains("ratingsEpisodesBySeason[pending.first]"))
        assertTrue(screen.contains("playRatingEpisode(episode, pending.first)"))
        assertTrue(screen.contains("jumpToRatingEpisode(pending.first, pending.second)"))
        assertTrue("focus move cancels the pending play", screen.contains("onFocusMoved = { ratingsPendingPlay = null }"))
        assertTrue("the grid reports focus moves", grid.contains("onFocusMoved()"))
        assertTrue("Back cancels the pending play", screen.contains("ratingsPendingPlay = null scope.launch { focusTabStrip() }"))
        assertFalse("no TV long press on the ratings grid", grid.contains("rememberLongPressModifier"))
        assertFalse("no TV long press on the ratings grid", grid.contains("combinedClickable"))

        val jump = screen.substringAfter("fun jumpToRatingEpisode(")
            .substringBefore("suspend fun focusMediaStrip")
        assertTrue(jump.contains("activeTab = DetailTab.EPISODES"))
        assertTrue(jump.contains("DetailTabMemory.record(detailKey, DetailTab.EPISODES)"))
        assertTrue(jump.contains("selectedSeason = season"))
        assertTrue(jump.contains("userManuallyChangedSeason = true"))
        assertTrue(jump.contains("ratingsJumpEpisode = season to episode"))
        assertTrue(jump.contains("viewModel.loadEpisodesForSeason(season)"))
        listOf("startPlayback", "playEpisode", "StreamsTarget", "onPlay").forEach { call ->
            assertFalse("jump must never autoplay: $call", jump.contains(call))
        }
        val effect = screen.substringAfter("val jump = ratingsJumpEpisode ?: return@LaunchedEffect")
        assertTrue(effect.contains("focusEpisodeCard()"))
        assertTrue(effect.contains("focusSeasonChip(season) || focusSeasonOrEpisode()"))
        assertTrue(effect.contains("ratingsJumpEpisode = null"))
    }

    @Test
    fun `TV grid fits the available height and panel has no dead scroll`() {
        val rawGrid = read("DetailRatingsGrid.kt")
        val grid = normalized(rawGrid)
        val screen = normalized(read("DetailScreen.kt"))
        assertFalse("no fixed 430dp grid height", rawGrid.contains("430.dp"))
        assertTrue("grid takes the list viewport height", screen.contains("fillParentMaxHeight()"))
        assertTrue(
            "ratings tab has no top content padding offset",
            screen.contains("top = if (activeTab == DetailTab.RATINGS) 0.dp else 6.dp")
        )
        assertTrue("entering Ratings scrolls the outer list to the grid", screen.contains("if (activeTab == DetailTab.RATINGS) { runCatching { detailListState.scrollToItem(0, 0) } }"))
        assertFalse("panel has no dead vertical scroll", grid.contains("verticalScroll"))
        assertTrue("panel still is height-capped", grid.contains("RATINGS_PANEL_STILL_HEIGHT"))
        assertTrue("panel still has a bounded crop height", grid.contains(".height(RATINGS_PANEL_STILL_HEIGHT)"))
        assertTrue("still width/height aspect box is gone", !grid.contains("aspectRatio(16f / 9f)"))
        assertTrue("overview ellipsizes within its line budget", grid.contains("maxLines = 2, overflow = TextOverflow.Ellipsis"))
    }

    @Test
    fun `watched overlay is drawn from active-profile cells and keeps rating color`() {
        val grid = normalized(read("DetailRatingsGrid.kt"))
        assertTrue(grid.contains("ratingsWatchedCells("))
        assertTrue(grid.contains("watchedCells[column.seasonNumber to episodeNumber] == true"))
        assertTrue(grid.contains("if (watched)"))
        assertTrue("cell corner check", grid.contains("✓"))
        assertTrue(grid.contains("watched = watchedCells["))
        val screen = normalized(read("DetailScreen.kt"))
        assertTrue(screen.contains("simklWatchedEpisodes = simklWatchedEpisodes"))
        assertTrue(screen.contains("watchedEpisodeKeys = watchedEpisodeKeys"))
        assertTrue(screen.contains("completedEpisodeIds = completedEpisodeIds"))
    }

    @Test
    fun `phone has the same tab strip, grid below panel and tap jump`() {
        val phone = normalized(readMobile("DetailScreenMobile.kt"))
        assertTrue(phone.contains("item(key = \"detailtabs\")"))
        assertTrue(
            phone.contains(
                "DetailTabChain.stableTabs(isSeriesTitle, kidsProfile = kidsCeiling != null)"
            )
        )
        assertTrue(phone.contains("DetailTabMemory.record(detailKey, tab)"))
        assertTrue(phone.contains("if (activeTab == DetailTab.RATINGS)"))
        assertTrue(phone.contains("if (activeTab == DetailTab.EPISODES"))
        assertTrue(phone.contains("if (activeTab == DetailTab.CAST"))
        assertTrue(phone.contains("if (activeTab == DetailTab.DETAILS"))
        assertTrue(phone.contains("if (activeTab == DetailTab.MORE_LIKE_THIS"))
        assertTrue(phone.contains("if (activeTab == DetailTab.REVIEWS)"))
        assertTrue(phone.contains("if (activeTab == DetailTab.MEDIA"))
        assertTrue(phone.contains("DetailRatingsPhone("))
        assertTrue(
            phone.contains(
                "onLongPress = { seasonNumber, episodeNumber -> " +
                    "openRatingEpisodeMenu(seasonNumber, episodeNumber) }"
            )
        )
        assertTrue("selection move cancels a pending menu", phone.contains("onSelectionMoved = { ratingsPendingMenu = null }"))
        val jump = phone.substringAfter("fun jumpToRatingEpisode(")
            .substringBefore("val ratingsColumns")
        assertTrue(jump.contains("activeTab = DetailTab.EPISODES"))
        assertTrue(jump.contains("DetailTabMemory.record(detailKey, DetailTab.EPISODES)"))
        assertTrue(jump.contains("season = targetSeason"))
        assertTrue(jump.contains("viewModel.loadEpisodesForSeason(targetSeason)"))
        assertTrue(
            "the phone jump has one definition and two callers - the ratings grid's callback " +
                "and the long-press Go to episode card action",
            Regex(Regex.escape("jumpToRatingEpisode(")).findAll(phone).count() == 3
        )
        assertTrue(phone.contains("R.string.detail_go_to_episode_card"))
        assertTrue(phone.contains("R.string.picker_play"))
        assertTrue(phone.contains("R.string.detail_play_manually"))
        assertTrue(phone.contains("R.string.detail_play_from_beginning"))
        assertTrue(phone.contains("manual = true"))
        assertTrue(
            "grid-origin unaired cells offer only Go to episode card",
            phone.contains("!target.fromRatingsGrid || !isEpisodeUnavailable(episode.airDate, today)")
        )
        assertTrue(phone.contains("preserveActionOrder = target.fromRatingsGrid"))
        assertTrue(phone.contains("fun openRatingEpisodeMenu(targetSeason: Int, episodeNumber: Int)"))
        assertTrue(phone.contains("ratingsPendingMenu = targetSeason to episodeNumber"))
        assertTrue(phone.contains("viewModel.loadRatingsSeasonEpisodes(targetSeason)"))
        assertTrue(phone.contains("fromRatingsGrid = true"))
        assertTrue(phone.contains("ratingsEpisodesBySeason[pending.first]"))
        assertTrue(phone.contains("BackHandler(enabled = ratingsPendingMenu != null)"))
        assertTrue(phone.contains("viewModel.ensureRatingsLoaded()"))
        assertTrue(phone.contains("spoilerFree = spoilerFreeEnabled"))

        val grid = normalized(read("DetailRatingsPhone.kt"))
        assertTrue(grid.contains("horizontalScroll(hScroll)"))
        assertTrue(grid.contains("DetailRatingsMemory.read(detailKey)"))
        assertTrue("long-press menu is wired", grid.contains("combinedClickable(onClick = onClick, onLongClick = onLongClick)"))
        assertTrue(grid.contains("onLongPress( column.seasonNumber, episodeNumber )"))
        assertTrue("tap and long-press cancel a pending menu", Regex(Regex.escape("onSelectionMoved()")).findAll(grid).count() == 2)
        assertTrue("panel anchor exists", grid.contains("BringIntoViewRequester"))
        assertTrue("tap brings the panel into view", grid.contains("panelAnchor.bringIntoView()"))
        assertTrue("panel bring-into-view modifier", grid.contains("bringIntoViewRequester(panelAnchor)"))
        assertFalse("the phone grid has no old onActivate callback", grid.contains("onActivate"))
        assertFalse("tap never jumps from the grid", grid.contains("jumpToRatingEpisode"))
        assertTrue(grid.contains("ratingCellScore("))
        assertTrue(grid.contains("SpoilerFree.hidesIdentity("))
        assertTrue(grid.contains("KBSurfaceRaised"))
        assertTrue(grid.contains("KBShapeSmall"))
        assertFalse("phone grid must never mix TMDB votes in", grid.contains("voteAverage"))
        assertTrue(
            "panel is painted after the grid rows",
            grid.indexOf("SpoilerFree.hidesIdentity(") >
                grid.indexOf("horizontalScroll(hScroll)")
        )
    }

    @Test
    fun `legend matches the pure scale and is painted under the grid`() {
        val grid = normalized(read("DetailRatingsGrid.kt"))
        assertTrue(grid.contains("RatingHeatLegend("))
        assertTrue(grid.contains("ratingHeatLegendEntries()"))
        assertTrue(grid.contains("entry.step.backgroundArgb"))
        assertTrue(grid.contains("entry.range"))
        assertTrue(
            "legend is painted under the grid rows",
            grid.indexOf("RatingHeatLegend(modifier = Modifier.padding(top = 8.dp))") >
                grid.indexOf("LazyColumn(")
        )
        val phone = normalized(read("DetailRatingsPhone.kt"))
        assertTrue(phone.contains("RatingHeatLegend("))

        val entries = ratingHeatLegendEntries()
        assertEquals(5, entries.size)
        assertEquals(
            listOf("9.0+", "8.0–8.9", "7.0–7.9", "6.0–6.9", "< 6.0"),
            entries.map { it.range }
        )
        assertEquals(entries[0].step, ratingHeatStep(9.0))
        assertEquals(entries[1].step, ratingHeatStep(8.0))
        assertEquals(entries[2].step, ratingHeatStep(7.0))
        assertEquals(entries[3].step, ratingHeatStep(6.0))
        assertEquals(entries[4].step, ratingHeatStep(5.99))
    }

    @Test
    fun `diagnostics record on tab entry and source resolution, not per focus move`() {
        val screen = normalized(read("DetailScreen.kt"))
        assertTrue(screen.contains("if (activeTab == DetailTab.RATINGS) { recordDetailRatingsDiagnostics("))
        assertTrue(screen.contains("recordDetailRatingsDiagnostics( detailKey = detailKey"))
        val phone = normalized(readMobile("DetailScreenMobile.kt"))
        assertTrue(phone.contains("if (activeTab == DetailTab.RATINGS) { recordDetailRatingsDiagnostics("))
        val grid = normalized(read("DetailRatingsGrid.kt"))
        assertFalse("grid focus path never records diagnostics", grid.contains("Diagnostics"))
        assertFalse("grid focus path never records diagnostics", grid.contains("recordDetailRatings"))
        assertTrue("phone empty wording uses the shared placeholder", phone.contains("DetailTab.RATINGS, isLoading || episodesLoading"))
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
