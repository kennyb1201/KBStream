package com.kennyb1201.kbstream.ui.sports

import com.kennyb1201.kbstream.data.sports.StandingGroup

/**
 * Which of a league's tables the standings body is reading.
 *
 * The NFL, NBA, MLB and the NHL publish BOTH: the same season read as two
 * conferences (the default document) and as its divisions
 * (see the catalog's `SportsLeague.hasDivisions`, and ESPN's `level=3`). The two are different
 * questions - who is making the playoffs, and who is winning the division - so
 * the body offers them as a switch rather than choosing one for the viewer. A
 * league that publishes only one table never sees the switch.
 */
enum class StandingsSplit { CONFERENCE, DIVISION }

/**
 * How a league's table is split across the screen: one column, or two
 * conferences side by side.
 *
 * A two-conference league (NFL AFC/NFC, NBA and NHL East/West, MLB AL/NL) drawn
 * as one column is a full page of rows read on a TV; the same table split by
 * conference takes half the vertical scroll and keeps each conference a single
 * glance. A single-table league (the Premier League, MLS, the WNBA) has nothing
 * to split, and a college league's ten-plus conferences cannot sit in two
 * columns at all - both scroll as one list, grouped by conference as the feed
 * ordered them.
 *
 * Pure and separate from the composition so the rule the viewer sees is the one
 * a unit test can pin without a TV: the repository has already flattened the
 * conferences into their divisions, so all this needs is the conference each
 * group came from ([StandingGroup.conference]) and the screen width.
 */
internal object SportsStandingsLayout {

    /**
     * Below this width two tables side by side stop being readable, so the body
     * collapses to one column. The same threshold the game grid uses, so the hub
     * changes shape at ONE width rather than two.
     */
    const val TWO_COLUMN_MIN_WIDTH_DP = 900

    /**
     * The table's columns, in feed order.
     *
     * One column for a single-table league (a single group, or a league whose
     * groups do not fall into two conferences), for a narrow screen, and for a
     * league with more than two conferences - which can only be a long list.
     * Two columns when the groups belong to exactly two conferences: each
     * column is one conference's divisions, in order.
     */
    fun columns(groups: List<StandingGroup>, widthDp: Int): List<List<StandingGroup>> {
        if (groups.size <= 1) return listOf(groups)
        if (widthDp < TWO_COLUMN_MIN_WIDTH_DP) return listOf(groups)
        val byConference = byConference(groups)
        return if (byConference.size == 2) byConference.values.map { it.toList() } else listOf(groups)
    }

    /**
     * A DIVISION table told which conference its divisions sit in.
     *
     * ESPN's `level=3` document is the divisions on their own: the conference a
     * division belongs to is not on the row, so a table read straight from it
     * counts eight top-level groups (see [conferences]) - eight chips above a
     * table that is really two conferences of four divisions, and one long
     * column instead of two. The league's conference table already states the
     * answer team by team, so its groups give each division the conference it
     * was nested under in the default document.
     *
     * Narrow on purpose:
     *
     *  - a document that already carries conferences (the nested feed) is
     *    returned unchanged, so this cannot overwrite the feed's own answer;
     *  - a division whose teams the conference table does not carry keeps its
     *    null conference and is its own top level, exactly as before;
     *  - an empty conference table (it failed, or was never read) changes
     *    nothing.
     */
    fun withConferences(
        divisions: List<StandingGroup>,
        conferences: List<StandingGroup>
    ): List<StandingGroup> {
        if (divisions.isEmpty() || conferences.isEmpty()) return divisions
        if (divisions.any { it.conference != null }) return divisions
        // Keyed by ESPN's team id, the same key the two documents share; the
        // abbreviation is the fallback for a row the feed gave no id.
        val teamConference = HashMap<String, String>()
        conferences.forEach { group ->
            val name = group.conference ?: group.name
            if (name.isBlank()) return@forEach
            group.entries.forEach { entry ->
                val key = entry.teamId?.takeIf { it.isNotBlank() } ?: entry.abbreviation
                if (key.isNotBlank()) teamConference[key] = name
            }
        }
        if (teamConference.isEmpty()) return divisions
        return divisions.map { division ->
            val conference = division.entries.firstNotNullOfOrNull { entry ->
                val key = entry.teamId?.takeIf { it.isNotBlank() } ?: entry.abbreviation
                teamConference[key]
            } ?: return@map division
            division.copy(conference = conference)
        }
    }

    /**
     * The table's top-level groups - the conferences a viewer can pick from.
     *
     * A group the feed nested under a conference keys on that conference, so a
     * league that splits into divisions (the NFL's AFC East and AFC North) names
     * two conferences rather than eight divisions; a flat group IS its own top
     * level and keys on its own name, which is the college case - ESPN ships
     * every conference as a sibling under one document.
     */
    fun conferences(groups: List<StandingGroup>): List<String> =
        groups.map { it.conference ?: it.name }
            .filter { it.isNotBlank() }
            .distinct()

    /**
     * Whether the table is long enough to need a conference picker.
     *
     * Only a table with more than two top-level groups: those are the ones
     * [columns] cannot split, so they scroll as one list - and a college
     * document ships every conference it has (31 for basketball, 11 for
     * football), which is the giant list a viewer had to scroll past to reach the
     * one they wanted. A two-conference league (the NFL, the NBA, MLB) already
     * fits one screen per conference on TV, and its phone body is short enough to
     * read straight through.
     */
    fun needsConferenceFilter(groups: List<StandingGroup>): Boolean =
        conferences(groups).size > 2

    /**
     * A conference's name as a chip reads it: the feed spells every one of them
     * "... Conference" ("Southeastern Conference", "Big Ten Conference"), and
     * the trailing word is the one that says the least on a pill.
     */
    fun label(conference: String): String =
        conference.removeSuffix(" Conference").trim().ifBlank { conference }

    /**
     * [groups] narrowed to [conference], in feed order. Null is the whole table,
     * which is what "ALL" means; a name this table does not carry is also the
     * whole table rather than an empty one, so a stale selection after a refresh
     * can never blank the view.
     */
    fun filter(groups: List<StandingGroup>, conference: String?): List<StandingGroup> =
        conference?.let { name -> groups.filter { (it.conference ?: it.name) == name } }
            ?.takeIf { it.isNotEmpty() }
            ?: groups

    private fun byConference(groups: List<StandingGroup>): LinkedHashMap<String, MutableList<StandingGroup>> {
        val out = LinkedHashMap<String, MutableList<StandingGroup>>()
        groups.forEach { group -> out.getOrPut(group.conference ?: group.name) { mutableListOf() } += group }
        return out
    }
}
