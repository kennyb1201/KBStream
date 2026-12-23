package com.kennyb1201.kbstream.ui.sports

import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.SportsLeagues
import com.kennyb1201.kbstream.data.sports.SportsTeam
import com.kennyb1201.kbstream.data.sports.TournamentEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The live tick's decision: whether to poll at all, and which leagues one poll
 * covers.
 *
 * Pinned here because the ViewModel that owns the Job cannot be observed in CI
 * (it wants an Application, a network and a clock), and because the two faults
 * this prevents are both silent: polling a league nobody is watching wastes the
 * viewer's data, and polling a finished slate forever is a battery drain that
 * never shows up as a bug report.
 */
class SportsLivePollRulesTest {

    private fun team(abbreviation: String, id: String? = null, name: String = abbreviation) =
        SportsTeam(
            id = id,
            abbreviation = abbreviation,
            displayName = name,
            logoUrl = null,
            score = null,
            isHome = false,
            record = null,
        )

    private fun game(
        id: String,
        league: String,
        state: GameState,
        away: SportsTeam = team("AWY"),
        home: SportsTeam = team("HOM"),
    ) = SportsGame(
        id = id,
        league = league,
        name = "away at home",
        dateMs = 0L,
        state = state,
        statusDetail = "",
        away = away,
        home = home,
        broadcastNames = emptyList(),
    )

    private fun event(id: String, league: String, state: GameState) = TournamentEvent(
        id = id,
        league = league,
        name = "event",
        dateMs = 0L,
        state = state,
        statusDetail = "",
        leaders = emptyList(),
        broadcastNames = emptyList(),
    )

    private fun section(
        path: String,
        games: List<SportsGame> = emptyList(),
        tournaments: List<TournamentEvent> = emptyList(),
    ) = LeagueSection(
        league = SportsLeagues.byPath(path) ?: SportsLeagues.FAVORITES,
        games = games,
        tournaments = tournaments,
    )

    private val nfl = section("football/nfl", games = listOf(game("1", "football/nfl", GameState.LIVE)))
    private val nba = section("basketball/nba", games = listOf(game("2", "basketball/nba", GameState.FINAL)))

    @Test
    fun `a league with a live game is polled`() {
        assertEquals(
            listOf("football/nfl"),
            SportsLivePollRules.liveLeagues(listOf(nfl, nba), "football/nfl", emptySet())
        )
    }

    @Test
    fun `a league with nothing in play is not polled`() {
        assertTrue(
            SportsLivePollRules.liveLeagues(listOf(nfl, nba), "basketball/nba", emptySet()).isEmpty()
        )
    }

    @Test
    fun `no selection polls nothing`() {
        assertTrue(SportsLivePollRules.liveLeagues(listOf(nfl), null, emptySet()).isEmpty())
    }

    @Test
    fun `an unknown selection polls nothing`() {
        // The selected league's section has not arrived yet: there is nothing to
        // poll for, and the next refresh re-aims the tick.
        assertTrue(
            SportsLivePollRules.liveLeagues(listOf(nfl), "hockey/nhl", emptySet()).isEmpty()
        )
    }

    @Test
    fun `the favourites tab polls the leagues holding a followed live game`() {
        val followed = team("NYY", id = "10")
        val stranger = team("BOS", id = "11")
        val followedLeague = section(
            "baseball/mlb",
            games = listOf(game("3", "baseball/mlb", GameState.LIVE, away = followed, home = stranger))
        )
        val otherLeague = section(
            "basketball/nba",
            games = listOf(game("4", "basketball/nba", GameState.LIVE, away = stranger, home = team("LAL", id = "13")))
        )

        assertEquals(
            listOf("baseball/mlb"),
            SportsLivePollRules.liveLeagues(
                sections = listOf(followedLeague, otherLeague),
                selectedPath = SportsLeagues.FAVORITES_PATH,
                favoriteKeys = setOf("10"),
            )
        )
    }

    @Test
    fun `the favourites tab polls nothing when none of your games are live`() {
        assertTrue(
            SportsLivePollRules.liveLeagues(
                sections = listOf(nfl),
                selectedPath = SportsLeagues.FAVORITES_PATH,
                favoriteKeys = setOf("10"),
            ).isEmpty()
        )
    }

    @Test
    fun `a live tournament counts as something in play`() {
        val golf = section("golf/pga", tournaments = listOf(event("g1", "golf/pga", GameState.LIVE)))
        assertTrue(SportsLivePollRules.hasLive(golf))
        assertEquals(
            listOf("golf/pga"),
            SportsLivePollRules.liveLeagues(listOf(golf), "golf/pga", emptySet())
        )
    }

    @Test
    fun `an empty section is not live`() {
        assertFalse(SportsLivePollRules.hasLive(section("football/nfl")))
        assertFalse(SportsLivePollRules.hasLive(null))
    }

    // ── Force scope on return / manual refresh ───────────────────────────

    @Test
    fun `force refresh scope is the selected league, favorites live leagues and the open sheet`() {
        val followed = team("NYY", id = "10")
        val stranger = team("BOS", id = "11")
        val mlb = section(
            "baseball/mlb",
            games = listOf(game("3", "baseball/mlb", GameState.LIVE, away = followed, home = stranger))
        )
        val nba = section(
            "basketball/nba",
            games = listOf(game("4", "basketball/nba", GameState.LIVE, away = stranger, home = team("LAL", id = "13")))
        )
        val nflFinal = section(
            "football/nfl",
            games = listOf(game("5", "football/nfl", GameState.FINAL))
        )

        assertEquals(
            "force refresh covers every enabled league",
            setOf("baseball/mlb", "basketball/nba", "football/nfl"),
            SportsLivePollRules.forceRefreshLeagues(
                sections = listOf(mlb, nba, nflFinal),
                selectedPath = "football/nfl",
                favoriteKeys = emptySet()
            )
        )
        assertEquals(
            "Favorites force refresh still covers every enabled league",
            setOf("baseball/mlb", "basketball/nba"),
            SportsLivePollRules.forceRefreshLeagues(
                sections = listOf(mlb, nba),
                selectedPath = SportsLeagues.FAVORITES_PATH,
                favoriteKeys = setOf("10")
            )
        )
        assertEquals(
            "Favorites force refresh covers all enabled league sections",
            setOf("baseball/mlb", "football/nfl"),
            SportsLivePollRules.forceRefreshLeagues(
                sections = listOf(mlb, nflFinal),
                selectedPath = SportsLeagues.FAVORITES_PATH,
                favoriteKeys = setOf("99")
            )
        )
        assertEquals(
            "force refresh remains all enabled leagues with a sheet open",
            setOf("baseball/mlb", "basketball/nba"),
            SportsLivePollRules.forceRefreshLeagues(
                sections = listOf(mlb, nba),
                selectedPath = SportsLeagues.FAVORITES_PATH,
                favoriteKeys = setOf("10"),
                sheetLeaguePath = "basketball/nba"
            )
        )
        assertEquals(
            "force refresh with a sheet open covers every enabled league",
            setOf("football/nfl", "basketball/nba"),
            SportsLivePollRules.forceRefreshLeagues(
                sections = listOf(nflFinal, nba),
                selectedPath = "football/nfl",
                favoriteKeys = emptySet(),
                sheetLeaguePath = "basketball/nba"
            )
        )
        assertEquals(
            "no selection still covers every enabled league",
            setOf("baseball/mlb"),
            SportsLivePollRules.forceRefreshLeagues(
                sections = listOf(mlb),
                selectedPath = null,
                favoriteKeys = emptySet()
            )
        )
    }

    // ── An open live sheet keeps its league polled ─────────────────────────

    @Test
    fun `a live sheet game arms the tick even in a league the tab would not pick`() {
        val nfl = section("football/nfl", games = listOf(game("1", "football/nfl", GameState.LIVE)))
        val nba = section("basketball/nba", games = listOf(game("2", "basketball/nba", GameState.LIVE)))
        val nflFinal = section("football/nfl", games = listOf(game("5", "football/nfl", GameState.FINAL)))
        val nbaFinal = section("basketball/nba", games = listOf(game("2", "basketball/nba", GameState.FINAL)))

        assertEquals(
            "Favorites with no followed live game picks the live sheet league",
            listOf("basketball/nba"),
            SportsLivePollRules.liveLeagues(
                sections = listOf(nfl, nba),
                selectedPath = SportsLeagues.FAVORITES_PATH,
                favoriteKeys = emptySet(),
                sheetLeaguePath = "basketball/nba"
            )
        )
        assertEquals(
            "a league tab adds the live sheet league it would not otherwise pick",
            listOf("football/nfl", "basketball/nba"),
            SportsLivePollRules.liveLeagues(
                sections = listOf(nfl, nba),
                selectedPath = "football/nfl",
                favoriteKeys = emptySet(),
                sheetLeaguePath = "basketball/nba"
            )
        )
        assertEquals(
            "the sheet league follows section order when it comes first",
            listOf("basketball/nba", "football/nfl"),
            SportsLivePollRules.liveLeagues(
                sections = listOf(nba, nfl),
                selectedPath = "football/nfl",
                favoriteKeys = emptySet(),
                sheetLeaguePath = "basketball/nba"
            )
        )
        assertTrue(
            "a final sheet game arms nothing in an unpicked league",
            SportsLivePollRules.liveLeagues(
                sections = listOf(nfl, nbaFinal),
                selectedPath = SportsLeagues.FAVORITES_PATH,
                favoriteKeys = emptySet(),
                sheetLeaguePath = "basketball/nba"
            ).isEmpty()
        )
        assertEquals(
            "a final sheet game leaves the selected tab's own pick untouched",
            listOf("football/nfl"),
            SportsLivePollRules.liveLeagues(
                sections = listOf(nfl, nbaFinal),
                selectedPath = "football/nfl",
                favoriteKeys = emptySet(),
                sheetLeaguePath = "basketball/nba"
            )
        )
        assertEquals(
            "a live sheet game still arms when the selected league went final",
            listOf("basketball/nba"),
            SportsLivePollRules.liveLeagues(
                sections = listOf(nflFinal, nba),
                selectedPath = "football/nfl",
                favoriteKeys = emptySet(),
                sheetLeaguePath = "basketball/nba"
            )
        )
        val followed = team("NYY", id = "10")
        val mlb = section(
            "baseball/mlb",
            games = listOf(
                game("3", "baseball/mlb", GameState.LIVE, away = followed, home = team("BOS", id = "11"))
            )
        )
        assertEquals(
            "Favorites keeps both its followed live league and the live sheet league",
            listOf("baseball/mlb", "basketball/nba"),
            SportsLivePollRules.liveLeagues(
                sections = listOf(mlb, nba),
                selectedPath = SportsLeagues.FAVORITES_PATH,
                favoriteKeys = setOf("10"),
                sheetLeaguePath = "basketball/nba"
            )
        )
        val golf = section("golf/pga", tournaments = listOf(event("g1", "golf/pga", GameState.LIVE)))
        assertTrue(
            "kickoff-arming and live tournaments do not extend to the sheet league",
            SportsLivePollRules.liveLeagues(
                sections = listOf(golf, nflFinal),
                selectedPath = SportsLeagues.FAVORITES_PATH,
                favoriteKeys = emptySet(),
                sheetLeaguePath = "golf/pga"
            ).isEmpty()
        )
        assertEquals(
            "a null sheet leaves today's sets byte-identical",
            SportsLivePollRules.liveLeagues(listOf(nfl, nba), "football/nfl", emptySet()),
            SportsLivePollRules.liveLeagues(
                listOf(nfl, nba),
                "football/nfl",
                emptySet(),
                sheetLeaguePath = null
            )
        )
        assertTrue(
            "a null sheet on Favorites keeps today's empty set",
            SportsLivePollRules.liveLeagues(
                listOf(nfl, nba),
                SportsLeagues.FAVORITES_PATH,
                emptySet(),
                sheetLeaguePath = null
            ).isEmpty()
        )
    }

    // ── Favorites is scoped to what it actually follows ────────────────────

    /** A followed game and a stranger's, both in one league. */
    private fun mixedLeague(
        followedState: GameState,
        strangerState: GameState = GameState.LIVE,
        followedDateMs: Long = 0L,
        strangerDateMs: Long = 0L,
    ): LeagueSection {
        val followed = team("NYY", id = "10")
        val stranger = team("BOS", id = "11")
        return section(
            "baseball/mlb",
            games = listOf(
                game("f1", "baseball/mlb", followedState, away = followed, home = stranger)
                    .copy(dateMs = followedDateMs),
                game("s1", "baseball/mlb", strangerState, away = stranger, home = team("TOR", id = "12"))
                    .copy(dateMs = strangerDateMs),
            )
        )
    }

    @Test
    fun `the favourites tab stops polling a league whose followed game is final`() {
        // The league tab still has a game to watch; Favorites does not. This is
        // the whole-section test the tick used to ask (hasLive), and why a tab
        // with nothing of its own in play kept polling every 30s.
        val league = mixedLeague(followedState = GameState.FINAL)
        val keys = setOf("10")

        assertTrue("the section is still live for the league tab", SportsLivePollRules.hasLive(league))
        assertFalse(
            "but nothing the favourites tab follows is",
            SportsLivePollRules.hasFavoriteLive(league, keys)
        )
        assertFalse(
            "and nothing it follows is about to start",
            SportsLivePollRules.hasFavoriteKickoffArmed(league, keys, System.currentTimeMillis())
        )
    }

    @Test
    fun `a followed game inside the kickoff arm keeps the favourites tab alive`() {
        val now = 1_000_000_000L
        val keys = setOf("10")
        val armed = mixedLeague(
            followedState = GameState.UPCOMING,
            followedDateMs = now + 2 * 60_000L,
        )
        val later = mixedLeague(
            followedState = GameState.UPCOMING,
            followedDateMs = now + SportsLivePollRules.KICKOFF_ARM_MS + 60_000L,
        )

        assertTrue(SportsLivePollRules.hasFavoriteKickoffArmed(armed, keys, now))
        assertFalse(
            "the arm is the five-minute window, not every upcoming game",
            SportsLivePollRules.hasFavoriteKickoffArmed(later, keys, now)
        )
        assertFalse(
            "and no clock is no answer, exactly as the whole-section arm reads it",
            SportsLivePollRules.hasFavoriteKickoffArmed(armed, keys, 0L)
        )
    }

    // ── Audit finding 17 (2026-12-01): the arm's lower bound ────────────────
    //
    // An UPCOMING game whose start is in the past is armed on purpose - a hub
    // that missed kickoff because its polls were failing must still arm when
    // they recover. Unbounded, though, a POSTPONED game (UPCOMING with its
    // original past date, and no end time for ESPN's staleness check to work
    // from) held the loop in its 30s beat for the rest of the day. Six hours is
    // the bound: a rain delay or an evening's outage still wakes the tick, a
    // postponement does not.

    private fun upcomingAt(now: Long, dateMs: Long) = section(
        "football/nfl",
        games = listOf(game("p1", "football/nfl", GameState.UPCOMING).copy(dateMs = dateMs))
    )

    @Test
    fun `a game whose start is seven hours past no longer arms the tick`() {
        val now = 1_000_000_000L

        assertFalse(
            "the postponed-NFL shape: UPCOMING on its original past date, and nothing else stops it",
            SportsLivePollRules.hasKickoffArmed(upcomingAt(now, now - 7 * hourMs), now)
        )
    }

    @Test
    fun `the stale window is six hours and its edge is inclusive`() {
        assertEquals("the number is pinned, not just the comparison", 6L * hourMs, SportsLivePollRules.STALE_ARM_MS)
        val now = 1_000_000_000L

        assertTrue(
            "one second inside the window still arms",
            SportsLivePollRules.hasKickoffArmed(
                upcomingAt(now, now - SportsLivePollRules.STALE_ARM_MS + 1_000L),
                now
            )
        )
        assertFalse(
            "one second outside does not",
            SportsLivePollRules.hasKickoffArmed(
                upcomingAt(now, now - SportsLivePollRules.STALE_ARM_MS - 1_000L),
                now
            )
        )
    }

    @Test
    fun `a rain-delayed game two hours past its start still arms`() {
        // The rationale the unbounded past existed for, kept.
        val now = 1_000_000_000L
        assertTrue(SportsLivePollRules.hasKickoffArmed(upcomingAt(now, now - 2 * hourMs), now))
    }

    @Test
    fun `an evening of failed polls recovering five hours later still arms`() {
        // A hub that missed kickoff must still arm when its polls come back - do
        // not "fix" this bound down to the five-minute arm.
        val now = 1_000_000_000L
        assertTrue(SportsLivePollRules.hasKickoffArmed(upcomingAt(now, now - 5 * hourMs), now))
    }

    @Test
    fun `the arm itself is unchanged - ahead of the start, undated, or no clock`() {
        val now = 1_000_000_000L

        assertTrue(
            "four minutes to kickoff arms",
            SportsLivePollRules.hasKickoffArmed(upcomingAt(now, now + 4 * 60_000L), now)
        )
        assertFalse(
            "six minutes out does not - the five-minute window is untouched",
            SportsLivePollRules.hasKickoffArmed(upcomingAt(now, now + 6 * 60_000L), now)
        )
        assertFalse(
            "an undated game cannot arm",
            SportsLivePollRules.hasKickoffArmed(upcomingAt(now, 0L), now)
        )
        assertFalse(
            "and no clock is no answer",
            SportsLivePollRules.hasKickoffArmed(upcomingAt(now, now - hourMs), 0L)
        )
    }

    @Test
    fun `favorites inherits the bound, and the poll set drops the league`() {
        val now = 1_000_000_000L
        val followed = team("LV", id = "14")
        fun staleGameAt(dateMs: Long) = section(
            "football/nfl",
            games = listOf(
                game("f1", "football/nfl", GameState.UPCOMING, away = followed, home = team("KC", id = "17"))
                    .copy(dateMs = dateMs)
            )
        )
        val keys = setOf("14")

        assertFalse(
            "a followed game seven hours past its start does not arm the favourites tick",
            SportsLivePollRules.hasFavoriteKickoffArmed(staleGameAt(now - 7 * hourMs), keys, now)
        )
        assertTrue(
            "and its league is not picked for the favourites poll on that game alone",
            SportsLivePollRules.liveLeagues(
                listOf(staleGameAt(now - 7 * hourMs)),
                SportsLeagues.FAVORITES_PATH,
                keys,
                now
            ).isEmpty()
        )
        assertTrue(
            "while the two-hour rain delay still arms and still keeps the league",
            SportsLivePollRules.hasFavoriteKickoffArmed(staleGameAt(now - 2 * hourMs), keys, now) &&
                SportsLivePollRules.liveLeagues(
                    listOf(staleGameAt(now - 2 * hourMs)),
                    SportsLeagues.FAVORITES_PATH,
                    keys,
                    now
                ) == listOf("football/nfl")
        )
    }

    @Test
    fun `a disarmed stale game falls through to the existing wait, not a spin`() {
        val now = 1_000_000_000L
        val staleOnly = upcomingAt(now, now - 7 * hourMs)
        assertNull(
            "the wait already excludes a past start, so the loop breaks instead of waiting on it",
            SportsLivePollRules.delayUntilNextStartMs(listOf(staleOnly), listOf("football/nfl"), now)
        )

        val tomorrow = section(
            "football/nfl",
            games = listOf(
                game("p1", "football/nfl", GameState.UPCOMING).copy(dateMs = now - 7 * hourMs),
                game("p2", "football/nfl", GameState.UPCOMING).copy(dateMs = now + hourMs)
            )
        )
        assertEquals(
            "and a real next start is what it waits for",
            hourMs,
            SportsLivePollRules.delayUntilNextStartMs(listOf(tomorrow), listOf("football/nfl"), now)
        )
    }

    @Test
    fun `the waits differ only by whose games they are`() {
        val now = 1_000_000_000L
        val keys = setOf("10")
        val league = mixedLeague(
            followedState = GameState.FINAL,
            strangerState = GameState.UPCOMING,
            strangerDateMs = now + 10 * 60_000L,
        )

        assertEquals(
            "a league tab still wakes for the next game in the league (the doubleheader fix)",
            10 * 60_000L,
            SportsLivePollRules.delayUntilNextStartMs(listOf(league), listOf("baseball/mlb"), now)
        )
        assertNull(
            "and the favourites tab has no start of its own to wake for",
            SportsLivePollRules.delayUntilNextStartMs(
                sections = listOf(league),
                paths = listOf("baseball/mlb"),
                nowMs = now,
                favoriteKeys = keys,
                favoritesOnly = true,
            )
        )
    }

    @Test
    fun `the favourites tab wakes for its own next start`() {
        val now = 1_000_000_000L
        val keys = setOf("10")
        val league = mixedLeague(
            followedState = GameState.UPCOMING,
            followedDateMs = now + 60 * 60_000L,
            strangerState = GameState.UPCOMING,
            strangerDateMs = now + 10 * 60_000L,
        )

        assertEquals(
            "it sleeps until the followed game, not the nearer game nobody follows",
            60 * 60_000L,
            SportsLivePollRules.delayUntilNextStartMs(
                sections = listOf(league),
                paths = listOf("baseball/mlb"),
                nowMs = now,
                favoriteKeys = keys,
                favoritesOnly = true,
            )
        )
        assertEquals(
            "while a league tab still takes the nearest game",
            10 * 60_000L,
            SportsLivePollRules.delayUntilNextStartMs(listOf(league), listOf("baseball/mlb"), now)
        )
    }

    // ── Audit finding 13 (2026-12-01): the WAIT spans the tab's whole scope ─
    //
    // The loop captured its league set at arming and computed its sleep over that
    // same capture. Favorites, asleep after the Lakers' 9pm final, could not be
    // woken by the followed Raiders' 10pm kickoff in the NFL: the league was
    // never in the set, so no wake was ever computed for it - the game played out
    // unscored until a tab switch. The rules below are the pairs the ViewModel
    // now asks: the set per wake, and the wait over every enabled league on this
    // tab (a league tab keeps its own league).

    private val hourMs = 60L * 60_000L

    /**
     * The reported 9pm: the Lakers' game already final, their next start
     * tomorrow, and a FOLLOWED Raiders kickoff in one hour - in another league.
     */
    private fun fridayNight(): Triple<List<LeagueSection>, Set<String>, Long> {
        val now = 1_000_000_000L
        val lakers = team("LAL", id = "13")
        val raiders = team("LV", id = "14")
        val nba = section(
            "basketball/nba",
            games = listOf(
                game("n1", "basketball/nba", GameState.FINAL, away = lakers, home = team("BOS", id = "15"))
                    .copy(dateMs = now - hourMs),
                game("n2", "basketball/nba", GameState.UPCOMING, away = lakers, home = team("MIA", id = "16"))
                    .copy(dateMs = now + 24 * hourMs)
            )
        )
        val nfl = section(
            "football/nfl",
            games = listOf(
                game("f1", "football/nfl", GameState.UPCOMING, away = raiders, home = team("KC", id = "17"))
                    .copy(dateMs = now + hourMs)
            )
        )
        return Triple(listOf(nba, nfl), setOf("13", "14"), now)
    }

    @Test
    fun `favorites wakes for a followed start in a league it was not polling`() {
        val (sections, keys, now) = fridayNight()

        assertTrue(
            "nothing is live or armed once the followed game is final - the loop must sleep, not end",
            SportsLivePollRules.liveLeagues(sections, SportsLeagues.FAVORITES_PATH, keys, now).isEmpty()
        )
        assertEquals(
            "the frozen wait: the one league the loop had captured, clamped to six hours",
            SportsLivePollRules.MAX_REARM_MS,
            SportsLivePollRules.delayUntilNextStartMs(
                sections = sections,
                paths = listOf("basketball/nba"),
                nowMs = now,
                favoriteKeys = keys,
                favoritesOnly = true,
            )
        )
        assertEquals(
            "and the fixed wait: the NFL's followed kickoff, an hour out",
            hourMs,
            SportsLivePollRules.delayUntilNextStartMs(
                sections = sections,
                paths = sections.map { it.league.path },
                nowMs = now,
                favoriteKeys = keys,
                favoritesOnly = true,
            )
        )
    }

    @Test
    fun `a league tab still waits for its own league`() {
        val now = 1_000_000_000L
        val lakers = team("LAL", id = "13")
        val nba = section(
            "basketball/nba",
            games = listOf(
                game("n1", "basketball/nba", GameState.FINAL, away = lakers, home = team("BOS", id = "15"))
                    .copy(dateMs = now - hourMs),
                game("n2", "basketball/nba", GameState.UPCOMING, away = lakers, home = team("MIA", id = "16"))
                    .copy(dateMs = now + 40 * 60_000L)
            )
        )
        val nfl = section(
            "football/nfl",
            games = listOf(
                game("f1", "football/nfl", GameState.UPCOMING, away = team("LV", id = "14"), home = team("KC", id = "17"))
                    .copy(dateMs = now + 10 * 60_000L)
            )
        )

        assertEquals(
            "the NBA's own next tip, not the NFL's nearer kickoff",
            40 * 60_000L,
            SportsLivePollRules.delayUntilNextStartMs(
                sections = listOf(nba, nfl),
                paths = listOf("basketball/nba"),
                nowMs = now,
            )
        )
    }

    @Test
    fun `a stranger's start still does not wake favorites`() {
        val now = 1_000_000_000L
        val nfl = section(
            "football/nfl",
            games = listOf(
                game("f1", "football/nfl", GameState.UPCOMING, away = team("LV", id = "14"), home = team("KC", id = "17"))
                    .copy(dateMs = now + 30 * 60_000L)
            )
        )

        assertNull(
            "widening the SCOPE must not widen the wake: nobody follows this game",
            SportsLivePollRules.delayUntilNextStartMs(
                sections = listOf(nfl),
                paths = listOf("football/nfl"),
                nowMs = now,
                favoriteKeys = setOf("99"),
                favoritesOnly = true,
            )
        )
    }

    @Test
    fun `the widened wait is still clamped to six hours`() {
        val now = 1_000_000_000L
        val mlb = section(
            "baseball/mlb",
            games = listOf(
                game("m1", "baseball/mlb", GameState.UPCOMING, away = team("NYY", id = "10"), home = team("BOS", id = "11"))
                    .copy(dateMs = now + 2 * 24 * hourMs)
            )
        )

        assertEquals(
            "a game two days out is re-checked, not slept through - an ESPN date can move",
            SportsLivePollRules.MAX_REARM_MS,
            SportsLivePollRules.delayUntilNextStartMs(
                sections = listOf(mlb),
                paths = listOf("baseball/mlb"),
                nowMs = now,
                favoriteKeys = setOf("10"),
                favoritesOnly = true,
            )
        )
    }

    @Test
    fun `the doubleheader wait is unchanged on a league tab`() {
        val now = 1_000_000_000L
        val league = section(
            "baseball/mlb",
            games = listOf(
                game("a1", "baseball/mlb", GameState.FINAL).copy(dateMs = now - hourMs),
                game("a2", "baseball/mlb", GameState.UPCOMING).copy(dateMs = now + 40 * 60_000L)
            )
        )

        assertEquals(
            "game 2 tips in forty minutes and the loop wakes for it, exactly as the 2026-10-23 fix left it",
            40 * 60_000L,
            SportsLivePollRules.delayUntilNextStartMs(listOf(league), listOf("baseball/mlb"), now)
        )
    }

    @Test
    fun `a tournament is never a favourites start`() {
        val now = 1_000_000_000L
        val golf = section(
            "golf/pga",
            tournaments = listOf(event("g1", "golf/pga", GameState.UPCOMING).copy(dateMs = now + 10 * 60_000L))
        )

        assertEquals(
            "a league tab wakes for it",
            10 * 60_000L,
            SportsLivePollRules.delayUntilNextStartMs(listOf(golf), listOf("golf/pga"), now)
        )
        assertNull(
            "a field is not a team, so Favorites has nothing here",
            SportsLivePollRules.delayUntilNextStartMs(
                sections = listOf(golf),
                paths = listOf("golf/pga"),
                nowMs = now,
                favoriteKeys = setOf("10"),
                favoritesOnly = true,
            )
        )
    }
}
