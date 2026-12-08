package com.kennyb1201.kbstream.ui.sports

import com.kennyb1201.kbstream.data.sports.StandingEntry
import com.kennyb1201.kbstream.data.sports.StandingGroup

/**
 * The order a league's table is read in: the best record at the top.
 *
 * ESPN does not send every standings document sorted the same way - the NBA's
 * arrives worst-first (the 0-3 Nets led the Eastern Conference, and the 0-3
 * teams filled the top of every group), and so does college basketball's, while
 * the NFL's and the WNBA's arrive best-first. The feed's own order is therefore
 * not a rule the hub can lean on, and a table read from the bottom is the one
 * report a standings screen must never produce.
 *
 * Every group is ordered by the figure its table is read on: league points where
 * the sport is ranked that way (soccer, the NHL), the win percentage everywhere
 * else.
 *
 * Stable, deliberately: equal records keep ESPN's order, because that is where
 * its own tiebreakers live (goal difference, division record, playoff seed). Only
 * the rows that are genuinely out of place move, so a table that arrives already
 * sorted is returned in exactly the order it arrived.
 *
 * Pure, and here rather than inline in the ViewModel, because the interesting
 * property is an ORDER and an order is arithmetic a unit test can pin exactly,
 * with no TV and no ESPN payload: see [SportsStandingsOrderTest].
 */
internal object SportsStandingsOrder {

    /**
     * [groups] with every group's rows in rank order, the groups themselves
     * untouched.
     *
     * Named apart from the row sort below on purpose: `List<StandingGroup>` and
     * `List<StandingEntry>` erase to the same JVM signature, so two `sorted`
     * overloads clash at compile time ("Platform declaration clash ...
     * sorted(Ljava/util/List;Z)"). The compiler caught it on the first CI run
     * of the release that added this file; the names keep the two call shapes
     * distinguishable to a reader as well.
     */
    fun sortedGroups(groups: List<StandingGroup>, pointsTable: Boolean): List<StandingGroup> =
        groups.map { group -> group.copy(entries = sorted(group.entries, pointsTable)) }

    /**
     * [entries] best record first.
     *
     * A row the feed gave no win percentage for ranks on its OWN record: early
     * season tables publish no figure before a team's first conference game, and
     * a blank is a feed gap, not a 0.000 (audit finding 16, 2026-12-01). Ranking
     * it on the figure alone put a winning blank row below a winless one, which
     * is the same misread as promoting it - the file exists to stop the table
     * reading worst-first, in either direction. Only a row that has played
     * nothing (0-0-0, no sent figure) ranks last.
     *
     * A sent figure always wins, even when it disagrees with the counts: the feed
     * string is display text held verbatim, and a second opinion the app cannot
     * check is not an improvement. The derivation is a SORT KEY only - the
     * displayed win% is untouched, so a blank stays blank on screen.
     *
     * A points table is out of scope for that derivation: points are not
     * derivable from W-L (3 for a win in soccer, 2 in hockey, one for an overtime
     * loss), so blank points still rank last there.
     *
     * When the feed sends no figure for ANY row of a group, every row is equal
     * and the feed's own order stands, unchanged - equal derived ranks too, since
     * the sort is stable and that is where ESPN's own tiebreakers live.
     */
    fun sorted(entries: List<StandingEntry>, pointsTable: Boolean): List<StandingEntry> =
        entries.sortedByDescending { entry -> rank(entry, pointsTable) }

    /**
     * The one number this table ranks on, or negative infinity when the row has
     * played nothing.
     */
    private fun rank(entry: StandingEntry, pointsTable: Boolean): Double =
        if (pointsTable) {
            // Unchanged: a blank on a points table is still last, and is never
            // reconstructed from W-L (see [sorted]).
            entry.points.toDoubleOrNull() ?: Double.NEGATIVE_INFINITY
        } else {
            entry.winPercent.toDoubleOrNull()
                ?: derivedWinPercent(entry)
                ?: Double.NEGATIVE_INFINITY
        }

    /**
     * The record's own win percentage, or null when the row has played nothing.
     *
     * Ties count as games played (a 2-2-2 row is 2/6), deliberately not the NFL's
     * half-a-win convention: the failing case is early-season college tables,
     * where ties do not exist, and a derived figure never overrides a sent one -
     * an NFL row carries its own figure and this never runs for it.
     */
    private fun derivedWinPercent(entry: StandingEntry): Double? {
        val played = entry.wins + entry.losses + entry.ties
        return if (played == 0) null else entry.wins.toDouble() / played
    }
}
