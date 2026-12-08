package com.kennyb1201.kbstream.data.sports

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * What the hub remembers about the viewer's own channel corrections.
 *
 * Reported problem: the matcher guessed a channel, the viewer knew it was wrong
 * and picked another, and the correction evaporated - the next game with that
 * team went back to the same wrong guess. Pinned here: a pick comes back, a
 * pick whose channel is gone does NOT (so the caller falls through to the
 * tiers), and the store stays bounded.
 *
 * The second report (2026-12-01) is the other half of the same store: a
 * correction made on Lightning-Panthers opened Lightning-Bruins and
 * Panthers-Bruins, because a pick was filed under the TEAMS only and could not
 * tell "my provider puts the Lightning on 2100" from "the regional feed carried
 * this game tonight". So a pick is now recorded under the MATCHUP as the
 * primary record, with the team entries kept as the demoted fallback - see T1-T3
 * below, which are the reported game itself.
 */
@RunWith(AndroidJUnit4::class)
class SportsChannelMemoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun clearStore() {
        prefs().edit().clear().commit()
    }

    private fun prefs() =
        Prefs.file(context, ProfileStorage.prefsName(context, "sports_channel_memory"))

    private fun channel(id: String, name: String = id) = IptvChannel(
        id = id,
        name = name,
        displayName = name,
        streamUrl = "http://playlist.test/$id",
        groupTitle = null,
        logoUrl = null,
        tvgId = null,
        tvgName = null,
        tvgChno = null,
        catchup = null,
        catchupDays = null,
        catchupSource = null,
        providerChannelId = null,
    )

    private fun team(abbreviation: String, name: String, home: Boolean) = SportsTeam(
        abbreviation = abbreviation,
        displayName = name,
        logoUrl = null,
        score = null,
        isHome = home,
        record = null,
    )

    private fun game(away: SportsTeam, home: SportsTeam) = SportsGame(
        id = "401",
        league = "baseball/mlb",
        name = "${away.displayName} at ${home.displayName}",
        dateMs = 1_700_000_000_000L,
        state = GameState.UPCOMING,
        statusDetail = "",
        away = away,
        home = home,
        broadcastNames = emptyList(),
    )

    @Test
    fun `a remembered pick comes back for the same team`() {
        val remembered = channel("ch2100", "Lightning Channel")
        SportsChannelMemory.remember(context, "TBL", remembered.id)

        val hit = SportsChannelMemory.recall(context, "TBL", listOf(channel("other", "Other"), remembered))

        assertEquals(remembered, hit)
    }

    @Test
    fun `nothing remembered recalls null`() {
        assertNull(SportsChannelMemory.recall(context, "TBL", listOf(channel("ch2100"))))
    }

    @Test
    fun `a remembered channel that is gone recalls null`() {
        SportsChannelMemory.remember(context, "TBL", "ch2100")

        // The playlist no longer carries ch2100: it must not hand back a dead
        // id, so the caller falls through to the tiers instead.
        assertNull(SportsChannelMemory.recall(context, "TBL", listOf(channel("ch9", "Renumbered"))))
    }

    // ── The matchup scope (2026-12-01) ───────────────────────────────

    private val lightning = team("TB", "Tampa Bay Lightning", home = false)
    private val panthers = team("FLA", "Florida Panthers", home = true)
    private val bruins = team("BOS", "Boston Bruins", home = true)

    /** T1: the reported game. One correction, two later games that must not inherit it. */
    @Test
    fun `a pick does not answer for a different matchup of either team`() {
        val chosen = channel("ch2100", "Lightning Channel")

        SportsChannelMemory.rememberPick(context, game(lightning, panthers), chosen.id)

        // Next week: Lightning-Bruins. The guide will match ESPN on it, and the
        // regional feed that carried Lightning-Panthers must not win - nor even
        // answer - for a game it was never chosen on.
        assertNull(
            "Lightning-Bruins is not the matchup the viewer corrected",
            SportsChannelMemory.recallMatchup(context, game(lightning, bruins), listOf(chosen))
        )
        // And the bleed to the OTHER team: the pick was filed under both, so
        // Panthers-Bruins used to open it too.
        assertNull(
            "and neither is Panthers-Bruins",
            SportsChannelMemory.recallMatchup(context, game(panthers, bruins), listOf(chosen))
        )
    }

    /** T2: the correction is scoped, not deleted - and a home/away flip is one matchup. */
    @Test
    fun `the same matchup still recalls, whichever side is home`() {
        val chosen = channel("ch2100", "Lightning Channel")

        SportsChannelMemory.rememberPick(context, game(lightning, panthers), chosen.id)

        assertEquals(
            "the same two teams meeting again is what the correction was made for",
            chosen,
            SportsChannelMemory.recallMatchup(context, game(lightning, panthers), listOf(chosen))
        )
        assertEquals(
            "and the key is sorted, so Panthers at Lightning is the same matchup",
            chosen,
            SportsChannelMemory.recallMatchup(context, game(panthers, lightning), listOf(chosen))
        )
        assertEquals(
            "both favoriteKeys, sorted, is the key itself",
            listOf(panthers.favoriteKey, lightning.favoriteKey).sorted().joinToString("|"),
            SportsChannelMemory.matchupKey(game(panthers, lightning))
        )
        assertEquals(
            "which is order-insensitive by construction",
            SportsChannelMemory.matchupKey(game(panthers, lightning)),
            SportsChannelMemory.matchupKey(game(lightning, panthers))
        )
    }

    /**
     * T3: the per-team records are still written - they are the provider-mapping
     * fallback, demoted in the matcher, not deleted here.
     *
     * This replaces the old `a manual pick records both teams` test, which pinned
     * the buggy rule as written. It asserts only what is still true: the write
     * happens, so `remembered` has something to answer with where the guide has
     * no strong row. That a per-team pick is NOT the operative answer for a
     * different matchup is pinned in [SportsChannelMatcherTest].
     */
    @Test
    fun `a manual pick still records both teams as the fallback`() {
        val chosen = channel("ch2100", "Lightning Channel")

        SportsChannelMemory.rememberPick(context, game(lightning, panthers), chosen.id)

        assertEquals(
            "the Lightning's provider mapping survives",
            chosen,
            SportsChannelMemory.recall(context, lightning.favoriteKey, listOf(chosen))
        )
        assertEquals(
            "and so does the Panthers'",
            chosen,
            SportsChannelMemory.recall(context, panthers.favoriteKey, listOf(chosen))
        )
    }

    /** T4: the matchup map is bounded on its own, like the team map. */
    @Test
    fun `matchup entries are capped and evict the oldest correction`() {
        val opponents = (1..SportsChannelMemory.MAX_ENTRIES + 1).map { index ->
            team("O$index", "Opponent $index", home = true)
        }
        opponents.forEachIndexed { index, opponent ->
            SportsChannelMemory.rememberPick(context, game(lightning, opponent), "ch${index + 1}")
        }
        val all = (1..opponents.size).map { index -> channel("ch$index") }

        assertNull(
            "the first matchup is over the cap and must be the one evicted",
            SportsChannelMemory.recallMatchup(context, game(lightning, opponents.first()), all)
        )
        assertEquals(
            "and the newest is kept",
            "ch${opponents.size}",
            SportsChannelMemory.recallMatchup(context, game(lightning, opponents.last()), all)?.id
        )
    }

    /**
     * T5: a blob written before the matchup key existed still decodes - no
     * migration. `matchups` is defaulted and [kotlinx.serialization.json.Json]
     * ignores unknown keys, so the old team entries keep answering as the
     * fallback and nothing has to rewrite the file.
     */
    @Test
    fun `a blob written before the matchup key decodes with no matchups`() {
        // The exact shape the pre-fix build wrote: one map, keyed by team.
        prefs().edit()
            .putString("sports_channel_memory", """{"teams":{"TB":"ch2100"}}""")
            .commit()

        val chosen = channel("ch2100", "Lightning Channel")
        assertEquals(
            "the old team record still answers as the fallback",
            chosen,
            SportsChannelMemory.recall(context, "TB", listOf(chosen))
        )
        assertNull(
            "and it was never a matchup record, so it does not answer as one",
            SportsChannelMemory.recallMatchup(context, game(lightning, panthers), listOf(chosen))
        )
    }

    @Test
    fun `a manual tournament pick is remembered under the event's own name`() {
        // A tournament has no teams, so its pick hangs off the event's stable
        // name (see TournamentEvent.favoriteKey) - the missing half of the
        // tournament correction-memory fix.
        val golf = channel("golf", "Golf Channel")
        val event = TournamentEvent(
            id = "t1",
            league = "golf/pga",
            name = "Baycurrent Classic",
            dateMs = 1_700_000_000_000L,
            state = GameState.LIVE,
            statusDetail = "",
            leaders = emptyList(),
            broadcastNames = emptyList(),
        )

        SportsChannelMemory.rememberTournamentPick(context, event, golf.id)

        assertEquals(golf, SportsChannelMemory.recall(context, event.favoriteKey, listOf(golf)))
        assertNull(
            "and a tournament the viewer never picked recalls nothing",
            SportsChannelMemory.recall(context, "some other event", listOf(golf))
        )
    }

    @Test
    fun `the newest correction for a team wins`() {
        SportsChannelMemory.remember(context, "TBL", "ch1")
        SportsChannelMemory.remember(context, "TBL", "ch2")

        val hit = SportsChannelMemory.recall(context, "TBL", listOf(channel("ch1"), channel("ch2")))

        assertEquals("ch2", hit?.id)
    }

    @Test
    fun `the store is capped and evicts the oldest correction`() {
        val teams = (1..SportsChannelMemory.MAX_ENTRIES + 1).map { "T$it" }
        teams.forEachIndexed { index, key ->
            SportsChannelMemory.remember(context, key, "ch${index + 1}")
        }

        val all = teams.mapIndexed { index, _ -> channel("ch${index + 1}") }
        assertNull(
            "the first correction is over the cap and must be the one evicted",
            SportsChannelMemory.recall(context, teams.first(), all)
        )
        assertEquals(
            "and the newest is kept",
            "ch${teams.size}",
            SportsChannelMemory.recall(context, teams.last(), all)?.id
        )
    }

    @Test
    fun `clear forgets every mapping`() {
        SportsChannelMemory.remember(context, "TBL", "ch2100")
        SportsChannelMemory.remember(context, "FLA", "ch2200")
        val chosen = channel("ch2100")
        SportsChannelMemory.rememberPick(context, game(lightning, panthers), chosen.id)

        SportsChannelMemory.clear(context)

        assertNull(SportsChannelMemory.recall(context, "TBL", listOf(channel("ch2100"))))
        assertNull(SportsChannelMemory.recall(context, "FLA", listOf(channel("ch2200"))))
        assertNull(
            "and the matchup records go with them: the settings row means everything",
            SportsChannelMemory.recallMatchup(context, game(lightning, panthers), listOf(chosen))
        )
    }
}
