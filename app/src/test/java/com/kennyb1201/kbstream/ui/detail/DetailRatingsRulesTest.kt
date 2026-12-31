package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.omdb.alignOmdbRatingsToEpisodes
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbSeasonSummary
import com.kennyb1201.kbstream.data.watched.WatchedEpisodeState
import java.time.LocalDate
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch A: whole-series Ratings heatmap pure rules. */
class DetailRatingsRulesTest {

    private val today = LocalDate.of(2026, 12, 19)

    private fun luminance(argb: Long): Double {
        fun channel(shift: Int): Double {
            val v = ((argb shr shift) and 0xFFL) / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    private fun contrast(a: Long, b: Long): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun `scale boundaries step by the raw value and print one decimal`() {
        assertEquals(RatingHeatStep.BRIGHT_GREEN, ratingHeatStep(9.0))
        assertEquals(RatingHeatStep.BRIGHT_GREEN, ratingHeatStep(9.8))
        assertEquals(RatingHeatStep.GREEN, ratingHeatStep(8.95))
        assertEquals("9.0", formatRatingScore(8.95))
        assertEquals(RatingHeatStep.GREEN, ratingHeatStep(8.0))
        assertEquals(RatingHeatStep.YELLOW, ratingHeatStep(7.99))
        assertEquals(RatingHeatStep.YELLOW, ratingHeatStep(7.0))
        assertEquals(RatingHeatStep.ORANGE, ratingHeatStep(6.99))
        assertEquals(RatingHeatStep.ORANGE, ratingHeatStep(6.0))
        assertEquals(RatingHeatStep.RED, ratingHeatStep(5.99))
        assertNull(ratingHeatStep(null))
        assertNull(ratingHeatStep(0.0))
        assertNull(ratingHeatStep(-1.0))
        assertNull(ratingHeatStep(Double.NaN))
        assertEquals("–", ratingCellDisplay(null))
        assertEquals("–", ratingCellDisplay(0.0))
        assertEquals("8.1", ratingCellDisplay(8.1))
    }

    @Test
    fun `every step has readable contrast and bright cells use dark text`() {
        RatingHeatStep.entries.forEach { step ->
            assertTrue(
                "$step contrast too low",
                contrast(step.backgroundArgb, step.foregroundArgb) >= 4.5
            )
        }
        listOf(
            RatingHeatStep.BRIGHT_GREEN,
            RatingHeatStep.GREEN,
            RatingHeatStep.YELLOW,
            RatingHeatStep.ORANGE
        ).forEach { step ->
            assertTrue(
                "$step must carry dark text",
                luminance(step.foregroundArgb) < luminance(step.backgroundArgb)
            )
        }
        assertTrue(
            "red must carry light text",
            luminance(RatingHeatStep.RED.foregroundArgb) >
                luminance(RatingHeatStep.RED.backgroundArgb)
        )
    }

    @Test
    fun `one source per grid with MAL preferred for anime`() {
        val imdb = mapOf(1 to mapOf(1 to 8.0))
        val mal = mapOf(1 to mapOf(1 to 7.5))
        assertEquals(RatingsSource.IMDB, ratingsSource(imdb, emptyMap()))
        assertEquals(RatingsSource.MAL, ratingsSource(imdb, mal))
        assertEquals(RatingsSource.MAL.label, "MAL")
        assertEquals(RatingsSource.IMDB.label, "IMDb")
        assertTrue(ratingsMapFor(RatingsSource.MAL, imdb, mal) === mal)
        assertTrue(ratingsMapFor(RatingsSource.IMDB, imdb, mal) === imdb)
    }

    @Test
    fun `columns come from summaries, ascending, with S0 only when scores are in hand`() {
        val summaries = listOf(
            TmdbSeasonSummary(seasonNumber = 2, episodeCount = 7, airDate = "2025-01-01"),
            TmdbSeasonSummary(seasonNumber = 0, episodeCount = 2, airDate = "2024-01-01"),
            TmdbSeasonSummary(seasonNumber = 1, episodeCount = 13, airDate = "2024-02-01"),
            TmdbSeasonSummary(seasonNumber = 3, episodeCount = 0, airDate = "2026-01-01")
        )
        val noS0 = ratingSeasonColumns(
            summaries,
            imdbRatings = mapOf(1 to mapOf(1 to 8.0)),
            malRatings = emptyMap()
        )
        assertEquals(listOf(1, 2), noS0.map { it.seasonNumber })
        val withS0 = ratingSeasonColumns(
            summaries,
            imdbRatings = mapOf(0 to mapOf(1 to 7.2), 1 to mapOf(1 to 8.0)),
            malRatings = emptyMap()
        )
        assertEquals(listOf(0, 1, 2), withS0.map { it.seasonNumber })
        assertEquals(13, maxRatingEpisodeCount(withS0))
    }

    @Test
    fun `missing, zero and unaired scores are neutral`() {
        val column = RatingSeasonColumn(1, 7, "2024-02-01")
        val ratings = mapOf(1 to mapOf(1 to 8.4, 2 to 0.0, 3 to -1.0))
        assertEquals(8.4, ratingCellScore(column, 1, ratings, null, today))
        assertNull(ratingCellScore(column, 2, ratings, null, today))
        assertNull(ratingCellScore(column, 3, ratings, null, today))
        assertNull(ratingCellScore(column, 4, ratings, null, today))
        assertNull("an eighth episode does not exist in this column", ratingCellScore(column, 8, ratings, null, today))
        assertNull(
            "an episode dated in the future suppresses an early score",
            ratingCellScore(column, 1, ratings, "2027-01-01", today)
        )
        val futureSeason = RatingSeasonColumn(4, 10, "2027-01-01")
        assertNull(
            ratingCellScore(futureSeason, 1, mapOf(4 to mapOf(1 to 8.0)), null, today)
        )
        assertTrue(isRatingCellUnaired(null, "2026-12-20", today))
        assertFalse(isRatingCellUnaired(null, "2026-12-19", today))
    }

    @Test
    fun `short season clamps and the remembered row returns`() {
        // S1 has 13 episodes; S2 is shorter with 7.
        val counts = listOf(13, 7)
        val start = RatingsGridFocusState(seasonIndex = 0, episode = 10)
        val right = moveRatingsGridFocus(start, RatingsGridDirection.RIGHT, counts)
        assertTrue(right.moved)
        assertEquals(1, right.state.seasonIndex)
        assertEquals("moving into a shorter season clamps to its last episode", 7, right.state.episode)
        val left = moveRatingsGridFocus(right.state, RatingsGridDirection.LEFT, counts)
        assertTrue(left.moved)
        assertEquals(0, left.state.seasonIndex)
        assertEquals("moving back returns to the remembered row", 10, left.state.episode)
    }

    @Test
    fun `edge presses clamp without moving and ragged cells are not focusable`() {
        val counts = listOf(7, 13, 13, 13, 16)
        val first = RatingsGridFocusState(0, 1)
        assertFalse(moveRatingsGridFocus(first, RatingsGridDirection.LEFT, counts).moved)
        assertFalse(moveRatingsGridFocus(first, RatingsGridDirection.UP, counts).moved)
        val last = RatingsGridFocusState(4, 16)
        assertFalse(moveRatingsGridFocus(last, RatingsGridDirection.RIGHT, counts).moved)
        assertFalse(moveRatingsGridFocus(last, RatingsGridDirection.DOWN, counts).moved)
        val down = moveRatingsGridFocus(first, RatingsGridDirection.DOWN, counts)
        assertTrue(down.moved)
        assertEquals(2, down.state.episode)
        val up = moveRatingsGridFocus(down.state, RatingsGridDirection.UP, counts)
        assertTrue(up.moved)
        assertEquals(1, up.state.episode)
    }

    @Test
    fun `first entry is S1E1, or first scored cell when S1 is absent`() {
        val columns = listOf(
            RatingSeasonColumn(2, 10, "2025-01-01"),
            RatingSeasonColumn(3, 8, "2026-01-01")
        )
        val source = RatingsSource.IMDB
        val ratings = mapOf(2 to mapOf(4 to 8.2), 3 to mapOf(1 to 7.1))
        val initial = initialRatingsGridFocus(columns, source, ratings, emptyMap(), today)
        assertNotNull(initial)
        assertEquals(0, initial!!.seasonIndex)
        assertEquals(4, initial.episode)

        val withS1 = listOf(
            RatingSeasonColumn(0, 2, "2024-01-01"),
            RatingSeasonColumn(1, 10, "2025-01-01")
        )
        val s1e1 = initialRatingsGridFocus(withS1, source, ratings, emptyMap(), today)
        assertEquals(1, s1e1!!.seasonIndex)
        assertEquals(1, s1e1.episode)

        val unscored = initialRatingsGridFocus(columns, source, emptyMap(), emptyMap(), today)
        assertEquals(0, unscored!!.seasonIndex)
        assertEquals(1, unscored.episode)
        assertNull(initialRatingsGridFocus(emptyList(), source, ratings, emptyMap(), today))
    }

    @Test
    fun `watched overlay map comes only from the active profile inputs`() {
        val columns = listOf(RatingSeasonColumn(1, 2, "2025-01-01"))
        val episodes = mapOf(
            1 to listOf(
                ResolvedEpisode(
                    streamId = "s1e1",
                    episodeNumber = 1,
                    name = null,
                    overview = null,
                    thumbnail = null,
                    runtimeMinutes = null,
                    airDate = null,
                    voteAverage = null
                ),
                ResolvedEpisode(
                    streamId = "s1e2",
                    episodeNumber = 2,
                    name = null,
                    overview = null,
                    thumbnail = null,
                    runtimeMinutes = null,
                    airDate = null,
                    voteAverage = null
                )
            )
        )
        val fromCompleted = ratingsWatchedCells(
            parentId = "tv:1",
            columns = columns,
            episodesBySeason = episodes,
            completedEpisodeIds = setOf("s1e1"),
            watchedEpisodeKeys = emptySet(),
            simklWatchedEpisodes = emptySet()
        )
        assertEquals(true, fromCompleted[1 to 1])
        assertNull(fromCompleted[1 to 2])

        val keyForA = WatchedEpisodeState.buildEpisodeKey("tv:1", 1, 2)
            ?: error("episode key must be built")
        val localA = ratingsWatchedCells(
            parentId = "tv:1",
            columns = columns,
            episodesBySeason = episodes,
            completedEpisodeIds = emptySet(),
            watchedEpisodeKeys = setOf(keyForA),
            simklWatchedEpisodes = emptySet()
        )
        assertEquals(true, localA[1 to 2])
        val localB = ratingsWatchedCells(
            parentId = "tv:2",
            columns = columns,
            episodesBySeason = episodes,
            completedEpisodeIds = emptySet(),
            watchedEpisodeKeys = setOf(keyForA),
            simklWatchedEpisodes = emptySet()
        )
        assertNull("another parent id does not inherit the watched key", localB[1 to 2])

        val simkl = ratingsWatchedCells(
            parentId = "tv:1",
            columns = columns,
            episodesBySeason = episodes,
            completedEpisodeIds = emptySet(),
            watchedEpisodeKeys = emptySet(),
            simklWatchedEpisodes = setOf(1 to 1)
        )
        assertEquals(true, simkl[1 to 1])
        assertNull(simkl[1 to 2])
    }

    @Test
    fun `legend entries match the pure scale steps and boundaries`() {
        val entries = ratingHeatLegendEntries()
        assertEquals(
            listOf(
                RatingHeatStep.BRIGHT_GREEN,
                RatingHeatStep.GREEN,
                RatingHeatStep.YELLOW,
                RatingHeatStep.ORANGE,
                RatingHeatStep.RED
            ),
            entries.map { it.step }
        )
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
    fun `grid counts include cells and exclude unaired scored cells`() {
        val columns = listOf(RatingSeasonColumn(1, 2, "2026-01-01"))
        val episodes = mapOf(
            1 to listOf(
                ResolvedEpisode(
                    streamId = "s1e1",
                    episodeNumber = 1,
                    name = null,
                    overview = null,
                    thumbnail = null,
                    runtimeMinutes = null,
                    airDate = "2026-01-01",
                    voteAverage = null
                ),
                ResolvedEpisode(
                    streamId = "s1e2",
                    episodeNumber = 2,
                    name = null,
                    overview = null,
                    thumbnail = null,
                    runtimeMinutes = null,
                    airDate = "2027-01-01",
                    voteAverage = null
                )
            )
        )
        val (cells, scored) = ratingsGridCounts(
            columns = columns,
            source = RatingsSource.IMDB,
            imdbRatings = mapOf(1 to mapOf(1 to 8.4, 2 to 9.2)),
            malRatings = emptyMap(),
            episodesBySeason = episodes,
            today = LocalDate.of(2026, 12, 19)
        )
        assertEquals(2, cells)
        assertEquals(1, scored)
    }

    private fun ep(number: Int, airDate: String? = "2026-01-01") = ResolvedEpisode(
        streamId = "s1e$number",
        episodeNumber = number,
        name = null,
        overview = null,
        thumbnail = null,
        runtimeMinutes = null,
        airDate = airDate,
        voteAverage = null
    )

    @Test
    fun `E2 MAL wins only with a strict majority of aired episodes`() {
        val columns = listOf(RatingSeasonColumn(1, 4, "2026-01-01"))
        val episodes = mapOf(1 to (1..4).map { ep(it) })
        val imdb = mapOf(1 to mapOf(1 to 8.0, 2 to 8.0, 3 to 8.0, 4 to 8.0))
        val oneMal = mapOf(1 to mapOf(1 to 9.0))
        val twoMal = mapOf(1 to mapOf(1 to 9.0, 2 to 9.0))
        val threeMal = mapOf(1 to mapOf(1 to 9.0, 2 to 9.0, 3 to 9.0))
        assertEquals(
            RatingsSource.IMDB,
            ratingsSource(imdb, oneMal, columns, episodes, today)
        )
        assertEquals(
            RatingsSource.IMDB,
            ratingsSource(imdb, twoMal, columns, episodes, today)
        )
        assertEquals(
            RatingsSource.MAL,
            ratingsSource(imdb, threeMal, columns, episodes, today)
        )
    }

    @Test
    fun `E3 S0 includes when episodes shows it and OMDb alignment drops extras`() {
        val summaries = listOf(
            TmdbSeasonSummary(seasonNumber = 0, episodeCount = 2, airDate = "2025-01-01"),
            TmdbSeasonSummary(seasonNumber = 1, episodeCount = 2, airDate = "2026-01-01")
        )
        val episodes = mapOf(0 to listOf(ep(1), ep(2)))
        val columns = ratingSeasonColumns(
            summaries = summaries,
            imdbRatings = emptyMap(),
            malRatings = emptyMap(),
            episodesBySeason = episodes,
            includeSpecials = true
        )
        assertEquals(listOf(0, 1), columns.map { it.seasonNumber })
        val aligned = alignOmdbRatingsToEpisodes(
            ratings = mapOf(1 to 8.1, 3 to 7.0),
            episodes = listOf(ep(101), ep(102))
        )
        assertEquals(mapOf(101 to 8.1), aligned.byEpisode)
        assertEquals(1, aligned.dropped)
    }

    @Test
    fun `E4 placeholders are skipped by focus and paint no score`() {
        val columns = listOf(RatingSeasonColumn(1, 3, "2026-01-01"))
        val episodes = mapOf(1 to listOf(ep(1, "2026-01-01"), ep(2, null), ep(3, "2026-01-03")))
        assertTrue(isRatingCellPlaceholder(columns[0], 2, episodes, today))
        val ratings = mapOf(1 to mapOf(2 to 9.5))
        assertNull(
            ratingCellScore(
                columns[0], 2, ratings, null, today,
                placeholder = isRatingCellPlaceholder(columns[0], 2, episodes, today)
            )
        )
        val selectable: (Int, Int) -> Boolean = { si, e ->
            !isRatingCellPlaceholder(columns[si], e, episodes, today)
        }
        val first = initialRatingsGridFocus(
            columns, RatingsSource.IMDB, ratings, emptyMap(), today, selectable
        )
        assertEquals(RatingsGridFocusState(0, 1), first)
        val moved = moveRatingsGridFocus(
            RatingsGridFocusState(0, 1),
            RatingsGridDirection.DOWN,
            listOf(3),
            selectable
        )
        assertTrue(moved.moved)
        assertEquals(3, moved.state.episode)
    }

    @Test
    fun `E5 spoiler-free hides scores and watched until reveal or watched`() {
        assertTrue(spoilerGridCellHidden(spoilerFree = true, watched = false, revealed = false))
        assertFalse(spoilerGridCellHidden(spoilerFree = true, watched = true, revealed = false))
        assertFalse(spoilerGridCellHidden(spoilerFree = true, watched = false, revealed = true))
        assertFalse(spoilerGridCellHidden(spoilerFree = false, watched = false, revealed = false))
        assertNull(shownGridScore(8.4, hidden = true))
        assertEquals(8.4, shownGridScore(8.4, hidden = false))
    }

    @Test
    fun `focused cell memory is per title and can be reset`() {
        DetailRatingsMemory.reset()
        DetailRatingsMemory.record("tv:1", RatingsGridFocusState(2, 5))
        DetailRatingsMemory.record("tv:2", RatingsGridFocusState(1, 3))
        assertEquals(5, DetailRatingsMemory.read("tv:1")?.episode)
        assertEquals(3, DetailRatingsMemory.read("tv:2")?.episode)
        DetailRatingsMemory.reset()
        assertNull(DetailRatingsMemory.read("tv:1"))
    }
}
