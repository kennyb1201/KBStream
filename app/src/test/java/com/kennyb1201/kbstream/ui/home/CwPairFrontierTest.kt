package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbEpisodeAirInfo
import com.kennyb1201.kbstream.data.tmdb.TmdbSeasonSummary
import com.kennyb1201.kbstream.data.reporting.CwHistoryDiagnostics
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CwPairFrontierTest {

    private fun detail(
        seasonCount: Int?,
        lastSeason: Int?,
        lastEpisode: Int?
    ): TmdbDetail = TmdbDetail(
        id = 1,
        name = "Show",
        seasons = listOf(TmdbSeasonSummary(seasonNumber = 1, episodeCount = seasonCount)),
        lastEpisodeToAir = if (lastSeason != null && lastEpisode != null) {
            TmdbEpisodeAirInfo(
                seasonNumber = lastSeason,
                episodeNumber = lastEpisode,
                airDate = "2026-01-01",
                name = "Last"
            )
        } else {
            null
        }
    )

    @Test
    fun `a pair past the declared episode count is held with a named reason`() {
        val frontier = cwPairFrontierOf(detail(seasonCount = 10, lastSeason = 1, lastEpisode = 10))
        val verdict = validateCwPair(1, 17, frontier)
        assertFalse(verdict.allowed)
        assertTrue(verdict.reason.contains("declared"))
        assertTrue(verdict.label.startsWith("held:"))
    }

    @Test
    fun `a pair past the last aired frontier is held`() {
        val frontier = cwPairFrontierOf(detail(seasonCount = 20, lastSeason = 1, lastEpisode = 6))
        val verdict = validateCwPair(1, 17, frontier)
        assertFalse(verdict.allowed)
        assertTrue(verdict.reason.contains("last-aired"))
    }

    @Test
    fun `unknown listing fails open to the session pair`() {
        val verdict = validateCwPair(1, 17, CwPairFrontier())
        assertTrue(verdict.allowed)
        assertTrue(verdict.reason.contains("fail-open"))
    }

    @Test
    fun `the Lowdown fixture never yields S1E17`() {
        assertEqualsPair(3 to 17, upNextCardEpisodePair(1, null, 3, 17))
        val frontier = cwPairFrontierOf(detail(seasonCount = 10, lastSeason = 1, lastEpisode = 10))
        assertFalse(validateCwPair(1, 17, frontier).allowed)
        assertTrue(validateCwPair(1, 7, frontier).allowed)
    }

    @Test
    fun `cw-card diagnostics are bounded and carry the pair source`() {
        CwHistoryDiagnostics.clearCards()
        repeat(40) { index ->
            CwHistoryDiagnostics.recordCard(
                leg = "local",
                cardId = "history:show:$index",
                season = 1,
                episode = index,
                pairSource = "row",
                frontier = "ok"
            )
        }
        val lines = CwHistoryDiagnostics.lines().filter { it.startsWith("cw-card:") }
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.size <= 24)
        assertTrue(lines.last().contains("source=row"))
    }

    private fun assertEqualsPair(expected: Pair<Int?, Int?>, actual: Pair<Int?, Int?>) {
        org.junit.Assert.assertEquals(expected, actual)
    }
}
