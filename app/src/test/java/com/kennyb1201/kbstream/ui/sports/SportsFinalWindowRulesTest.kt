package com.kennyb1201.kbstream.ui.sports

import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.SportsTeam
import com.kennyb1201.kbstream.data.sports.involvesFavorite
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How long a final stays on the hub (spec 2026-11-15, Sports Hub Favorites FINAL).
 *
 * The field: the 2026 World Series final (October 28) was still the first card in
 * Favorites' FINAL section on November 15. The section had no age-out at all - it
 * drew every FINAL game the section carried, and the section carries whatever the
 * feed still answers for a league whose season has ended.
 */
class SportsFinalWindowRulesTest {

    private val day = 24L * 60L * 60L * 1000L
    private val now = 1_700_000_000_000L

    private fun game(daysAgo: Long, state: GameState = GameState.FINAL) = SportsGame(
        id = "g$daysAgo$state",
        league = "baseball/mlb",
        name = "Away at Home",
        dateMs = now - daysAgo * day,
        state = state,
        statusDetail = "Final",
        away = SportsTeam(
            abbreviation = "MIL",
            displayName = "Brewers",
            logoUrl = null,
            score = "4",
            isHome = false,
            record = null
        ),
        home = SportsTeam(
            abbreviation = "TB",
            displayName = "Rays",
            logoUrl = null,
            score = "1",
            isHome = true,
            record = null
        ),
        broadcastNames = emptyList()
    )

    @Test
    fun `an eighteen-day-old final is dropped`() {
        // The field's game, exactly: the World Series final was 18 days old.
        val expired = game(daysAgo = 18)
        assertTrue(SportsFinalWindowRules.isExpiredFinal(expired, now))
        assertEquals(
            "and it does not survive the merge",
            emptyList<SportsGame>(),
            SportsFinalWindowRules.keepCurrent(listOf(expired), now)
        )
    }

    @Test
    fun `yesterday's final is kept`() {
        val yesterday = game(daysAgo = 1)
        assertFalse(SportsFinalWindowRules.isExpiredFinal(yesterday, now))
        assertEquals(
            listOf(yesterday),
            SportsFinalWindowRules.keepCurrent(listOf(yesterday), now)
        )
    }

    @Test
    fun `the window is seven days, and the boundary is inclusive`() {
        assertEquals(7L, SportsFinalWindowRules.FINAL_WINDOW_DAYS)
        assertEquals(7 * day, SportsFinalWindowRules.finalWindowMs)
        assertFalse(
            "a final dated exactly seven days ago is still a score to check",
            SportsFinalWindowRules.isExpiredFinal(game(daysAgo = 7), now)
        )
        assertTrue(
            "one millisecond past it is not",
            SportsFinalWindowRules.isExpiredFinal(
                game(daysAgo = 7).copy(dateMs = now - 7 * day - 1),
                now
            )
        )
    }

    @Test
    fun `live and upcoming are never aged out, however old their date looks`() {
        listOf(GameState.LIVE, GameState.UPCOMING).forEach { state ->
            val old = game(daysAgo = 30, state = state)
            assertFalse("$state is never history", SportsFinalWindowRules.isExpiredFinal(old, now))
            assertEquals(
                "$state survives the filter",
                listOf(old),
                SportsFinalWindowRules.keepCurrent(listOf(old), now)
            )
        }
    }

    // ── Audit finding 11 (2026-12-01): a dateless final is a gap, not an age ──
    //
    // The window is measured from the date, so dateMs = 0 read as ~56 years old:
    // every ESPN final whose competition and event dates were both missing or
    // malformed was dropped on arrival, silently, from every tab including
    // Favorites. The state is FINAL from the status alone, so the two can happen
    // in the same object; only the producer's date is absent.

    @Test
    fun `a final with no date is kept, not aged out`() {
        val undated = game(daysAgo = 0).copy(dateMs = 0L)
        assertFalse(
            "zero minus now is a gap in the feed, not fifty-six years of age",
            SportsFinalWindowRules.isExpiredFinal(undated, now)
        )
        assertEquals(
            "so the merge keeps it, and the viewer sees the score",
            listOf(undated),
            SportsFinalWindowRules.keepCurrent(listOf(undated), now)
        )
    }

    @Test
    fun `a negative date is the same gap`() {
        // `<= 0`, not `== 0`: no producer promises never to hand the rule a
        // negative, and a negative is no more a kick-off than a zero is.
        val negative = game(daysAgo = 0).copy(dateMs = -1L)
        assertFalse(SportsFinalWindowRules.isExpiredFinal(negative, now))
        assertEquals(
            listOf(negative),
            SportsFinalWindowRules.keepCurrent(listOf(negative), now)
        )
    }

    @Test
    fun `a dateless live or upcoming game is still never expired by the date guard`() {
        // The state check returns first, so it - not the new guard - is what saves
        // these: if the guard moved above it, a dateless LIVE would be exempt for
        // the wrong reason and a dateless UPCOMING would read as a permanent card.
        listOf(GameState.LIVE, GameState.UPCOMING).forEach { state ->
            val undated = game(daysAgo = 0, state = state).copy(dateMs = 0L)
            assertFalse("$state with no date", SportsFinalWindowRules.isExpiredFinal(undated, now))
        }
    }

    @Test
    fun `a mixed list keeps the undated final in place and drops only the old one`() {
        val undatedFinal = game(daysAgo = 0).copy(id = "undated-final", dateMs = 0L)
        val old = game(daysAgo = 20).copy(id = "old")
        val recent = game(daysAgo = 1).copy(id = "recent")
        val undatedLive = game(daysAgo = 0, state = GameState.LIVE).copy(id = "undated-live", dateMs = 0L)

        assertEquals(
            "no re-sorting by the filter: the survivors stay where they were",
            listOf(undatedFinal, recent, undatedLive),
            SportsFinalWindowRules.keepCurrent(
                listOf(undatedFinal, old, recent, undatedLive),
                now
            )
        )
    }

    @Test
    fun `a final dated in the future is not dropped by accident`() {
        val future = game(daysAgo = 3).copy(dateMs = now + 3 * day)
        assertFalse(SportsFinalWindowRules.isExpiredFinal(future, now))
    }

    @Test
    fun `the kept games hold their order`() {
        val games = listOf(
            game(daysAgo = 1),
            game(daysAgo = 20),
            game(daysAgo = 2),
            game(daysAgo = 9)
        )
        assertEquals(
            "the survivors, in the order the section had them",
            listOf(games[0], games[2]),
            SportsFinalWindowRules.keepCurrent(games, now)
        )
    }

    @Test
    fun `the final partition is capped at twenty, newest first`() {
        assertEquals(20, SportsFinalWindowRules.FINAL_CARD_CAP)
        val many = (0 until 30).map { index -> game(daysAgo = index.toLong()).copy(id = "g$index") }
        val capped = SportsFinalWindowRules.finalCards(many)
        assertEquals(20, capped.size)
        assertEquals("newest first", "g0", capped.first().id)
        assertEquals("the newest twenty, not the oldest", "g19", capped.last().id)
    }

    // ── Audit finding 9 (2026-12-01): the cap reserves the followed finals ──
    //
    // The cap ran on the DATE order before any favorites knowledge existed, so on
    // a heavy Saturday a followed team's early final was 21st-newest and was
    // dropped for 20 newer strangers' finals - while the Favorites tab, whose
    // FINAL list is much smaller, still showed it. Sorting favorites first could
    // not fix it: finalCards re-sorts by date, discarding that order. The cap
    // itself has to know about favorites.

    /** A final [hoursAgo] hours back, its home side named [team]. */
    private fun finalOn(id: String, hoursAgo: Long, team: String): SportsGame =
        game(daysAgo = 0).copy(
            id = id,
            dateMs = now - hoursAgo * 60L * 60_000L,
            home = SportsTeam(
                abbreviation = team,
                displayName = "$team Club",
                logoUrl = null,
                score = "3",
                isHome = true,
                record = null
            ),
            away = SportsTeam(
                abbreviation = "AWAY$id",
                displayName = "Away $id",
                logoUrl = null,
                score = "1",
                isHome = false,
                record = null
            )
        )

    private fun keysFor(game: SportsGame): Set<String> = setOf(game.home.favoriteKey)

    @Test
    fun `the cap keeps a followed final that is twenty-first newest`() {
        val followed = finalOn("fav", hoursAgo = 20L, team = "MIL")
        val strangers = (0 until 20).map { index ->
            finalOn("s$index", hoursAgo = index.toLong(), team = "T$index")
        }
        val many = strangers + followed

        assertFalse(
            "before: the date-ordered cap drops it",
            "fav" in SportsFinalWindowRules.finalCards(many).map { it.id }
        )
        val capped = SportsFinalWindowRules.finalCards(many, keysFor(followed))
        assertEquals("after: it is kept, and it leads", "fav", capped.first().id)
        assertEquals(20, capped.size)
    }

    @Test
    fun `every followed final survives when there are fewer than twenty`() {
        // Three followed finals, all older than the 20th-newest stranger.
        val followed = listOf(
            finalOn("f22", hoursAgo = 22L, team = "MIL"),
            finalOn("f23", hoursAgo = 23L, team = "TB"),
            finalOn("f24", hoursAgo = 24L, team = "BOS")
        )
        val strangers = (0 until 22).map { index ->
            finalOn("s$index", hoursAgo = index.toLong(), team = "T$index")
        }
        val keys = followed.flatMap { keysFor(it) }.toSet()
        val capped = SportsFinalWindowRules.finalCards(strangers + followed, keys)

        assertEquals(20, capped.size)
        assertEquals(
            "the followed finals lead, newest first among themselves",
            listOf("f22", "f23", "f24"),
            capped.take(3).map { it.id }
        )
        assertEquals(
            "and strangers fill the rest, newest first among themselves",
            (0 until 17).map { "s$it" },
            capped.drop(3).map { it.id }
        )
    }

    @Test
    fun `a followed final is dropped only for a newer followed final`() {
        // The honest limit: with more followed finals than the cap, the newest
        // twenty followed ones win - still never a stranger in their place.
        val all = (0 until 25).map { index -> finalOn("f$index", hoursAgo = index.toLong(), team = "T$index") }
        val keys = all.flatMap { keysFor(it) }.toSet()
        val capped = SportsFinalWindowRules.finalCards(all, keys)

        assertEquals(20, capped.size)
        assertTrue(
            "every survivor is a followed final - no stranger took a slot",
            capped.all { it.involvesFavorite(keys) }
        )
        assertEquals("the oldest followed five are the ones dropped", "f19", capped.last().id)
    }

    @Test
    fun `no favorites is the newest twenty, exactly as before`() {
        val many = (0 until 30).map { index -> finalOn("g$index", hoursAgo = index.toLong(), team = "T$index") }
        val expected = (0 until 20).map { "g$it" }

        assertEquals(
            "the default argument keeps the single-argument callers on today's behaviour",
            expected,
            SportsFinalWindowRules.finalCards(many).map { it.id }
        )
        assertEquals(
            "and so does an explicitly empty follow set",
            expected,
            SportsFinalWindowRules.finalCards(many, emptySet()).map { it.id }
        )
    }

    @Test
    fun `the reserve keeps the cap and the grouping stable`() {
        assertEquals(20, SportsFinalWindowRules.FINAL_CARD_CAP)
        assertEquals(
            "an empty list still caps to nothing",
            emptyList<SportsGame>(),
            SportsFinalWindowRules.finalCards(emptyList(), setOf("baseball/mlb:x"))
        )
        val followed = finalOn("fav", hoursAgo = 5L, team = "MIL")
        val many = (0 until 25).map { index -> finalOn("g$index", hoursAgo = index.toLong(), team = "T$index") }
        val capped = SportsFinalWindowRules.finalCards(many + followed, keysFor(followed))

        assertEquals("the followed final leads, however old it is", "fav", capped.first().id)
        assertEquals(
            "and the rest keep newest-first",
            (0 until 19).map { "g$it" },
            capped.drop(1).map { it.id }
        )
    }

    @Test
    fun `the merge drops the final and the section draws the cap`() {
        // The two call sites the rules exist for: the section's games are built in
        // the ViewModel (so every tab is covered), and the FINAL partition in the
        // shared section body is capped.
        val viewModel = read("ui/sports/SportsHubViewModel.kt")
        assertTrue(
            "the age-out runs where a section's games are built",
            viewModel.contains("SportsFinalWindowRules.keepCurrent(section.games")
        )
        assertEquals(
            "once, in the one place every tab goes through",
            1,
            Regex("keepCurrent\\(").findAll(viewModel).count()
        )
        val screen = read("ui/sports/SportsHubScreen.kt")
        assertTrue(
            "the cap is on the FINAL partition, which both tabs draw through",
            screen.contains("SportsFinalWindowRules.finalCards(") &&
                screen.contains("section.games.filter { it.state == GameState.FINAL },")
        )
        assertTrue(
            "and it is given the follow set, so the reserve is real (audit finding 9)",
            screen.contains("SportsFinalWindowRules.finalCards(") &&
                screen.contains("                favoriteKeys\n            ),")
        )
        assertFalse(
            "the date-only cap that dropped a followed final for strangers' is gone",
            screen.contains(
                "SportsFinalWindowRules.finalCards(section.games.filter { it.state == GameState.FINAL })"
            )
        )
        assertFalse(
            "and nothing else filters a final by age at draw time - the merge owns it",
            screen.contains("isExpiredFinal(")
        )
        assertFalse(
            "and the ViewModel never calls the age test itself - keepCurrent is the only way in, " +
                "so the guard cannot be bypassed by a caller that asked directly",
            viewModel.contains("isExpiredFinal(")
        )
        // The dateless guard is in the RULE (audit finding 11, 2026-12-01): a
        // producer-side fix would fabricate a kick-off or lose the game one layer
        // earlier, and a ViewModel-side one would miss every other caller. This
        // pins it inside isExpiredFinal, where `keepCurrent` and every tab it
        // feeds already read it.
        val rules = read("ui/sports/SportsFinalWindowRules.kt")
        val start = rules.indexOf("fun isExpiredFinal(")
        assertTrue("isExpiredFinal is in the rules", start >= 0)
        val body = rules.substring(start, rules.indexOf("fun keepCurrent(", start))
        assertTrue(
            "the guard is `<= 0`, inside isExpiredFinal, above the age it measures",
            body.contains("if (game.dateMs <= 0L) return false") &&
                body.indexOf("if (game.dateMs <= 0L) return false") <
                body.indexOf("val age = (nowMs - game.dateMs)")
        )
        assertTrue(
            "and the state check still comes first, so LIVE and UPCOMING are exempt by state",
            body.indexOf("game.state != GameState.FINAL") <
                body.indexOf("if (game.dateMs <= 0L) return false")
        )
    }

    @Test
    fun `a kept dateless final is counted, and only as a count`() {
        // F2: the feed gap the viewer cannot otherwise see. The count is recorded
        // once per section pass, from the SECTIONS (already filtered by the merge,
        // so nothing is counted twice), and the report renders a number - never a
        // team or a title, because that report gets pasted into chats.
        val viewModel = read("ui/sports/SportsHubViewModel.kt")
        assertTrue(
            "recorded through the existing count recorder, not a new channel",
            viewModel.contains(
                "PerfTrace.recordCount(\n                \"sports.match.undated_final\""
            )
        )
        assertTrue(
            "counted from the sections' finals with no date",
            viewModel.contains("game.state == GameState.FINAL && game.dateMs <= 0L")
        )
        val diagnostics = read("data/reporting/Diagnostics.kt")
        assertTrue(
            "and the line appends it only when a pass kept one",
            diagnostics.contains("count(\"sports.match.undated_final\") > 0") &&
                diagnostics.contains("\" UNDATED FINAL KEPT\"")
        )
    }

    private fun read(relative: String): String {
        val prefixes = listOf("", "app/src/main/java/com/kennyb1201/kbstream/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "$prefix$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
