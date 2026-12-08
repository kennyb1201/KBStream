package com.kennyb1201.kbstream.data.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The adoption of the league-scoped favourite key: rewriting a store written
 * before the scope existed against the slate the hub just loaded.
 *
 * The keys used to be a team's bare ESPN id. The scope is what stops one
 * league's favourite from starring another league's team, but it also means an
 * old key would never match again - so without this rewrite a viewer's teams
 * would go quiet instead of following them onto the new format. What is pinned
 * here is therefore the three answers: a key that names exactly one side on the
 * slate migrates to that side's scoped key, and a key that names nothing - or
 * that names a side in more than one league - is handed back rather than
 * dropped or guessed at (defer until one of them is alone on the slate).
 *
 * The last of those is audit finding 15 (2026-12-01): expanding an ambiguous id
 * to every league that publishes it starred a team the viewer never picked, and
 * a wrong scoped key cannot be told apart from a real follow afterwards, so the
 * mistake was permanent. Deferral is one day's delay at worst.
 */
class SportsFavoriteKeysTest {

    private fun team(
        id: String? = null,
        displayName: String = "Los Angeles Lakers",
        league: String = "basketball/nba",
    ) = SportsTeam(
        id = id,
        abbreviation = "LAL",
        displayName = displayName,
        logoUrl = null,
        score = null,
        isHome = false,
        record = null,
        league = league,
    )

    private fun game(league: String, away: SportsTeam, home: SportsTeam) = SportsGame(
        id = "g-$league",
        league = league,
        name = "${away.displayName} at ${home.displayName}",
        dateMs = 0L,
        state = GameState.UPCOMING,
        statusDetail = "",
        away = away,
        home = home,
        broadcastNames = emptyList(),
    )

    private val lakersGame = game(
        league = "basketball/nba",
        away = team(id = "13"),
        home = team(id = "2", displayName = "Boston Celtics"),
    )

    private val raidersGame = game(
        league = "football/nfl",
        away = team(id = "13", displayName = "Las Vegas Raiders", league = "football/nfl"),
        home = team(id = "12", displayName = "Kansas City Chiefs", league = "football/nfl"),
    )

    @Test
    fun `a legacy bare id is rewritten to the scoped key of the side it names`() {
        assertEquals(
            setOf("basketball/nba:13"),
            SportsFavoriteKeys.migrate(setOf("13"), listOf(lakersGame))
        )
    }

    @Test
    fun `an id that means a team in two leagues is deferred, not expanded`() {
        // The reported case: the viewer followed the Lakers (bare id 13) and the
        // Raiders share the id. Expanding would star the Raiders too, and a wrong
        // scoped key is indistinguishable from a real follow - permanent. So the
        // bare key is handed back untouched and migrates on a day its team plays
        // alone.
        val stored = setOf("13")

        assertSame(
            stored,
            SportsFavoriteKeys.migrate(stored, listOf(lakersGame, raidersGame))
        )
    }

    @Test
    fun `a deferred key migrates when its team appears alone`() {
        // The self-healing half: the deferral is a wait, not a loss.
        val deferred = SportsFavoriteKeys.migrate(setOf("13"), listOf(lakersGame, raidersGame))

        assertEquals(
            setOf("basketball/nba:13"),
            SportsFavoriteKeys.migrate(deferred, listOf(lakersGame))
        )
    }

    @Test
    fun `one deferred key does not stop an unambiguous one in the same store`() {
        // Per key, not per store: bare id 2 is only the Celtics on this slate.
        assertEquals(
            setOf("13", "basketball/nba:2"),
            SportsFavoriteKeys.migrate(setOf("13", "2"), listOf(lakersGame, raidersGame))
        )
    }

    @Test
    fun `an id that means a team in three leagues is deferred too`() {
        // The rule is "exactly one distinct scoped key", not "at most two".
        val mlbGame = game(
            league = "baseball/mlb",
            away = team(id = "13", displayName = "New York Yankees", league = "baseball/mlb"),
            home = team(id = "14", displayName = "Boston Red Sox", league = "baseball/mlb"),
        )
        val stored = setOf("13")

        assertSame(
            stored,
            SportsFavoriteKeys.migrate(stored, listOf(lakersGame, raidersGame, mlbGame))
        )
    }

    @Test
    fun `one team appearing twice is not ambiguity - it is the same scoped key`() {
        // The Lakers are the away side of one game and the home side of another.
        // The expansion is a SET of scoped keys, so it still holds exactly one.
        val lakersHomeGame = game(
            league = "basketball/nba",
            away = team(id = "7", displayName = "Miami Heat"),
            home = team(id = "13"),
        )

        assertEquals(
            setOf("basketball/nba:13"),
            SportsFavoriteKeys.migrate(setOf("13"), listOf(lakersGame, lakersHomeGame))
        )
    }

    @Test
    fun `display-name keys follow the same rule`() {
        // The rule is the size of the expansion, not whether the bare key looks
        // like an id: the same name in two leagues is the same ambiguity.
        val atp = game(
            league = "tennis/atp",
            away = team(id = null, displayName = "Alex Smith", league = "tennis/atp"),
            home = team(id = "901", displayName = "Player One", league = "tennis/atp"),
        )
        val wta = game(
            league = "tennis/wta",
            away = team(id = null, displayName = "Alex Smith", league = "tennis/wta"),
            home = team(id = "902", displayName = "Player Two", league = "tennis/wta"),
        )
        val stored = setOf("alex smith")

        assertSame(stored, SportsFavoriteKeys.migrate(stored, listOf(atp, wta)))
        assertEquals(
            "and alone on the slate it still migrates",
            setOf("tennis/atp:alex smith"),
            SportsFavoriteKeys.migrate(setOf("alex smith"), listOf(atp))
        )
    }

    @Test
    fun `a legacy display-name key is scoped too`() {
        val tennis = game(
            league = "tennis/atp",
            away = team(id = null, displayName = "Carlos Alcaraz", league = "tennis/atp"),
            home = team(id = "900", displayName = "Alexander Zverev", league = "tennis/atp"),
        )

        assertEquals(
            setOf("tennis/atp:carlos alcaraz"),
            SportsFavoriteKeys.migrate(setOf("carlos alcaraz"), listOf(tennis))
        )
    }

    @Test
    fun `an already-scoped store is handed back, the same instance`() {
        // The ordinary case on every refresh after the first: the identity
        // return is what lets the caller skip the write entirely.
        val stored = setOf("basketball/nba:13")

        assertSame(stored, SportsFavoriteKeys.migrate(stored, listOf(lakersGame)))
    }

    @Test
    fun `a key naming nothing on the slate is kept, not dropped`() {
        // A team whose game is not on today's board must not lose its follow -
        // the rewrite runs on every refresh, so the key migrates the first time
        // its team appears.
        val stored = setOf("999")

        assertSame(stored, SportsFavoriteKeys.migrate(stored, listOf(lakersGame, raidersGame)))
    }

    @Test
    fun `nothing to rewrite is nothing to say`() {
        val nobodyFollowed = emptySet<String>()
        assertSame(nobodyFollowed, SportsFavoriteKeys.migrate(nobodyFollowed, listOf(lakersGame)))

        // No slate yet is the ordinary case on a hub whose fetch has not landed:
        // it must neither rewrite a key nor drop one.
        val legacy = setOf("13")
        assertSame(legacy, SportsFavoriteKeys.migrate(legacy, emptyList()))
    }

    @Test
    fun `the rewrite is idempotent, so a second refresh is a no-op`() {
        val once = SportsFavoriteKeys.migrate(setOf("13"), listOf(lakersGame))
        assertSame(once, SportsFavoriteKeys.migrate(once, listOf(lakersGame)))

        // And a deferred store costs a comparison on every refresh, never a write:
        // the identity return is what makes the retry loop free.
        val deferred = SportsFavoriteKeys.migrate(setOf("13"), listOf(lakersGame, raidersGame))
        assertSame(
            deferred,
            SportsFavoriteKeys.migrate(deferred, listOf(lakersGame, raidersGame))
        )
    }
}
