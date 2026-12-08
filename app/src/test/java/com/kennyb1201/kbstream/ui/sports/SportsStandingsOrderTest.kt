package com.kennyb1201.kbstream.ui.sports

import com.kennyb1201.kbstream.data.sports.StandingEntry
import com.kennyb1201.kbstream.data.sports.StandingGroup
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Which row leads a table.
 *
 * ESPN's own order is not a rule: the NBA's standings document arrives
 * worst-first (the reported bug - the 0-3 teams filled the top of the Eastern
 * Conference), while the NFL's and the WNBA's arrive best-first. The rule is
 * pinned here because a table read from the bottom is arithmetic, not layout.
 */
class SportsStandingsOrderTest {

    private fun entry(
        code: String,
        wins: Int,
        losses: Int,
        pct: String,
        points: String = "",
        ties: Int = 0,
    ) =
        StandingEntry(
            abbreviation = code,
            displayName = code,
            logoUrl = null,
            wins = wins,
            losses = losses,
            ties = ties,
            winPercent = pct,
            gamesBehind = "",
            streak = "",
            points = points,
        )

    @Test
    fun `a table that arrives worst-first is read best record first`() {
        val feed = listOf(
            entry("BKN", wins = 0, losses = 3, pct = ".000"),
            entry("MIA", wins = 0, losses = 3, pct = ".000"),
            entry("ORL", wins = 1, losses = 2, pct = ".333"),
            entry("BOS", wins = 3, losses = 0, pct = "1.000"),
        )

        assertEquals(
            listOf("BOS", "ORL", "BKN", "MIA"),
            SportsStandingsOrder.sorted(feed, pointsTable = false).map { it.abbreviation },
        )
    }

    @Test
    fun `a table that arrives sorted is returned in exactly that order`() {
        // The NFL's and the WNBA's documents, and a table whose teams all share a
        // record: ESPN's own tiebreakers (goal difference, division record,
        // playoff seed) live in that order, and a stable sort keeps them.
        val feed = listOf(
            entry("KC", wins = 5, losses = 1, pct = ".833"),
            entry("BUF", wins = 5, losses = 1, pct = ".833"),
            entry("CLE", wins = 5, losses = 2, pct = ".714"),
        )

        assertEquals(
            listOf("KC", "BUF", "CLE"),
            SportsStandingsOrder.sorted(feed, pointsTable = false).map { it.abbreviation },
        )
    }

    @Test
    fun `a points table is ranked on points rather than a win percentage`() {
        // Soccer and the NHL: three wins can be worth nine points or six.
        val feed = listOf(
            entry("ARS", wins = 4, losses = 1, pct = ".800", points = "13"),
            entry("MNC", wins = 7, losses = 1, pct = ".875", points = "21"),
            entry("LIV", wins = 4, losses = 1, pct = ".800", points = "15"),
        )

        assertEquals(
            listOf("MNC", "LIV", "ARS"),
            SportsStandingsOrder.sorted(feed, pointsTable = true).map { it.abbreviation },
        )
    }

    @Test
    fun `a row the feed gave no figure for is not promoted to the lead`() {
        // College football publishes no win percentage before the first
        // conference game; a blank read as zero would still be wrong to LEAD with,
        // so a missing figure ranks last.
        val feed = listOf(
            entry("UTSA", wins = 0, losses = 0, pct = ""),
            entry("MEM", wins = 2, losses = 1, pct = ".667"),
        )

        assertEquals(
            listOf("MEM", "UTSA"),
            SportsStandingsOrder.sorted(feed, pointsTable = false).map { it.abbreviation },
        )
    }

    // ── Audit finding 16 (2026-12-01): a blank figure ranks on the record ──
    //
    // Early-season college tables send no win percentage before a team's first
    // conference game. Ranked on the figure alone, a winning blank row fell below
    // a winless one - the table reading worst-first for exactly the rows the feed
    // left blank, which is the misread this file exists to prevent. It ranks on
    // its own record instead; only a row that has played nothing ranks last.

    @Test
    fun `a winning row with no figure outranks a winless one`() {
        val feed = listOf(
            entry("UTSA", wins = 0, losses = 3, pct = ".000"),
            entry("MEM", wins = 2, losses = 1, pct = ""),
        )

        assertEquals(
            "the reported table: the 2-1 blank row used to sort last",
            listOf("MEM", "UTSA"),
            SportsStandingsOrder.sorted(feed, pointsTable = false).map { it.abbreviation },
        )
    }

    @Test
    fun `a blank undefeated row leads a winless one`() {
        val feed = listOf(
            entry("UTSA", wins = 0, losses = 3, pct = ".000"),
            entry("MEM", wins = 3, losses = 0, pct = ""),
        )

        assertEquals(
            listOf("MEM", "UTSA"),
            SportsStandingsOrder.sorted(feed, pointsTable = false).map { it.abbreviation },
        )
    }

    @Test
    fun `with no figure on either side the records decide`() {
        val feed = listOf(
            entry("UTSA", wins = 0, losses = 1, pct = ""),
            entry("MEM", wins = 1, losses = 0, pct = ""),
        )

        assertEquals(
            "both are derived, so the 1-0 row leads",
            listOf("MEM", "UTSA"),
            SportsStandingsOrder.sorted(feed, pointsTable = false).map { it.abbreviation },
        )
    }

    @Test
    fun `a row that has played nothing still ranks last`() {
        // The -infinity fallback is now reserved for this: no figure AND no games.
        val feed = listOf(
            entry("UTSA", wins = 0, losses = 0, pct = ""),
            entry("MEM", wins = 0, losses = 3, pct = ".000"),
        )

        assertEquals(
            listOf("MEM", "UTSA"),
            SportsStandingsOrder.sorted(feed, pointsTable = false).map { it.abbreviation },
        )
    }

    @Test
    fun `ties are games played in the derived figure`() {
        // 2-2-2 is 2/6, deliberately not the NFL's half-a-win convention: the
        // failing case is early-season college, where ties do not exist, and a
        // derived figure never overrides a sent one.
        val feed = listOf(
            entry("BAL", wins = 2, losses = 2, pct = ".500"),
            entry("PIT", wins = 2, losses = 2, pct = "", ties = 2),
            entry("CLE", wins = 0, losses = 4, pct = ".000"),
        )

        assertEquals(
            listOf("BAL", "PIT", "CLE"),
            SportsStandingsOrder.sorted(feed, pointsTable = false).map { it.abbreviation },
        )
    }

    @Test
    fun `blank rows with equal derived records keep the feed's order`() {
        val feed = listOf(
            entry("PIT", wins = 2, losses = 2, pct = "", ties = 2),
            entry("CIN", wins = 1, losses = 1, pct = "", ties = 1),
        )

        assertEquals(
            "both derive .333, so ESPN's tiebreakers survive - the sort is stable",
            listOf("PIT", "CIN"),
            SportsStandingsOrder.sorted(feed, pointsTable = false).map { it.abbreviation },
        )
    }

    @Test
    fun `a sent figure is never re-derived, even when it disagrees with the counts`() {
        // The feed string is display text held verbatim; a second opinion the app
        // cannot check is not an improvement (SportsModels' own split).
        val feed = listOf(
            entry("UTSA", wins = 3, losses = 0, pct = ".500"),
            entry("MEM", wins = 1, losses = 0, pct = "1.000"),
            entry("UNT", wins = 2, losses = 4, pct = ".333"),
        )
        val sorted = SportsStandingsOrder.sorted(feed, pointsTable = false)

        assertEquals(
            "the 3-0 row ranks on its sent .500, never on a derived 1.000",
            listOf("MEM", "UTSA", "UNT"),
            sorted.map { it.abbreviation },
        )
        assertEquals(
            "and the displayed string is untouched - a blank stays blank",
            ".500",
            sorted[1].winPercent,
        )
    }

    @Test
    fun `a figure that is there but unreadable is as absent as a blank`() {
        // "-" is not a number, and inventing a worse record from it would be a
        // second wrong answer: it takes the same derived path.
        val played = listOf(
            entry("MEM", wins = 2, losses = 1, pct = "-"),
            entry("UTSA", wins = 1, losses = 1, pct = ".500"),
        )
        assertEquals(
            listOf("MEM", "UTSA"),
            SportsStandingsOrder.sorted(played, pointsTable = false).map { it.abbreviation },
        )

        val unplayed = listOf(
            entry("MEM", wins = 0, losses = 0, pct = "-"),
            entry("UTSA", wins = 0, losses = 2, pct = ".000"),
        )
        assertEquals(
            "and with nothing played it still falls to the bottom",
            listOf("UTSA", "MEM"),
            SportsStandingsOrder.sorted(unplayed, pointsTable = false).map { it.abbreviation },
        )
    }

    @Test
    fun `blank points on a points table still rank last, whatever the record`() {
        // Points are not derivable from W-L (3 for a win in soccer, 2 in hockey,
        // one for an overtime loss), so the points branch keeps its old answer.
        val feed = listOf(
            entry("ARS", wins = 7, losses = 1, pct = ".875", points = ""),
            entry("LIV", wins = 4, losses = 2, pct = ".667", points = "21"),
        )

        assertEquals(
            "a 7-1 row with no points sits below a 4-2 row that has them",
            listOf("LIV", "ARS"),
            SportsStandingsOrder.sorted(feed, pointsTable = true).map { it.abbreviation },
        )
    }

    @Test
    fun `a group the feed sent with no figures at all keeps its own order`() {
        val feed = listOf(
            entry("UTSA", wins = 0, losses = 0, pct = ""),
            entry("MEM", wins = 0, losses = 0, pct = ""),
            entry("UNT", wins = 0, losses = 0, pct = ""),
        )

        assertEquals(
            listOf("UTSA", "MEM", "UNT"),
            SportsStandingsOrder.sorted(feed, pointsTable = false).map { it.abbreviation },
        )
    }

    @Test
    fun `an all-blank group with played records orders by those records`() {
        val feed = listOf(
            entry("UTSA", wins = 1, losses = 2, pct = ""),
            entry("MEM", wins = 3, losses = 0, pct = ""),
            entry("UNT", wins = 0, losses = 3, pct = ""),
        )

        assertEquals(
            listOf("MEM", "UTSA", "UNT"),
            SportsStandingsOrder.sorted(feed, pointsTable = false).map { it.abbreviation },
        )
    }

    @Test
    fun `the groups keep their own order and their conference`() {
        // The conferences are the table's own shape (and the picker's choices);
        // sorting is inside a group, never across them.
        val groups = listOf(
            StandingGroup(
                name = "Southeastern Conference",
                entries = listOf(
                    entry("VAN", wins = 0, losses = 3, pct = ".000"),
                    entry("UGA", wins = 3, losses = 0, pct = "1.000"),
                ),
            ),
            StandingGroup(
                name = "Atlantic",
                entries = listOf(entry("BOS", wins = 1, losses = 1, pct = ".500")),
                conference = "Eastern Conference",
            ),
        )

        val sorted = SportsStandingsOrder.sortedGroups(groups, pointsTable = false)

        assertEquals(
            listOf("Southeastern Conference", "Atlantic"),
            sorted.map { it.name },
        )
        assertEquals(listOf("UGA", "VAN"), sorted[0].entries.map { it.abbreviation })
        assertEquals("Eastern Conference", sorted[1].conference)
    }
}
