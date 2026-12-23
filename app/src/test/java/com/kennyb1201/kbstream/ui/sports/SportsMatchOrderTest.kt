package com.kennyb1201.kbstream.ui.sports

import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.SportsLeague
import com.kennyb1201.kbstream.data.sports.SportsLeagues
import com.kennyb1201.kbstream.data.sports.SportsTeam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The visible-first partition behind Batch B (spec 2026-12-22). */
class SportsMatchOrderTest {

    private val nba: SportsLeague = requireNotNull(SportsLeagues.byPath("basketball/nba"))
    private val nhl: SportsLeague = requireNotNull(SportsLeagues.byPath("hockey/nhl"))

    private fun team(league: String, abbreviation: String, name: String, home: Boolean) = SportsTeam(
        abbreviation = abbreviation,
        displayName = name,
        logoUrl = null,
        score = null,
        isHome = home,
        record = null,
        shortName = name.substringAfterLast(' '),
        league = league,
    )

    private fun game(
        id: String,
        leaguePath: String,
        state: GameState = GameState.UPCOMING,
        away: SportsTeam = team(leaguePath, "AWY", "Away Club", false),
        home: SportsTeam = team(leaguePath, "HOM", "Home Club", true),
    ) = SportsGame(
        id = id,
        league = leaguePath,
        name = "${away.displayName} at ${home.displayName}",
        dateMs = 1_700_000_000_000L,
        state = state,
        statusDetail = "7:00 PM ET",
        away = away,
        home = home,
        broadcastNames = emptyList(),
    )

    @Test
    fun `the default tab mirrors the screen rule`() {
        assertEquals("favorites when anyone is followed", SportsLeagues.FAVORITES_PATH, defaultSportsTabPath(listOf(nba, nhl), setOf("basketball/nba:LAL")))
        assertEquals("first enabled league otherwise", nba.path, defaultSportsTabPath(listOf(nba, nhl), emptySet()))
        assertEquals(null, defaultSportsTabPath(emptyList(), emptySet()))
    }

    @Test
    fun `selected league, favorites, live lead and finals stay in rest`() {
        val favorite = team(nba.path, "LAL", "Los Angeles Lakers", true)
        val selectedUpcoming = game("selected", nba.path)
        val selectedFinal = game("selected-final", nba.path, state = GameState.FINAL)
        val favoriteOther = game("fav-other", nhl.path, away = favorite)
        val liveOther = game("live-other", nhl.path, state = GameState.LIVE)
        val restOther = game("rest-other", nhl.path)
        val partition = partitionSportsCards(
            sections = listOf(
                LeagueSection(league = nba, games = listOf(selectedUpcoming, selectedFinal)),
                LeagueSection(league = nhl, games = listOf(favoriteOther, liveOther, restOther)),
            ),
            selectedPath = nba.path,
            favoriteKeys = setOf(favorite.favoriteKey),
        )
        assertEquals(
            "selected tab, then favorite, then live",
            listOf("selected", "fav-other", "live-other"),
            partition.priorityGames.map { it.id },
        )
        assertEquals("finals and everything else wait", listOf("selected-final", "rest-other"), partition.restGames.map { it.id })
        assertFalse("a final can never lead", "selected-final" in partition.priorityGameIds)
        assertTrue("and the priority ids cover the selected game", "selected" in partition.priorityGameIds)
    }

    @Test
    fun `favorites tab prioritizes only followed games`() {
        val favorite = team(nba.path, "LAL", "Los Angeles Lakers", true)
        val followed = game("fav", nba.path, away = favorite)
        val other = game("other", nba.path)
        val live = game("live", nhl.path, state = GameState.LIVE)
        val partition = partitionSportsCards(
            sections = listOf(
                LeagueSection(league = nba, games = listOf(followed, other)),
                LeagueSection(league = nhl, games = listOf(live)),
            ),
            selectedPath = SportsLeagues.FAVORITES_PATH,
            favoriteKeys = setOf(favorite.favoriteKey),
        )
        assertEquals(listOf("fav", "live"), partition.priorityGames.map { it.id })
        assertEquals(listOf("other"), partition.restGames.map { it.id })
    }
}
