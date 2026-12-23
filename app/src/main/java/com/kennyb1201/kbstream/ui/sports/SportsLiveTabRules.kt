package com.kennyb1201.kbstream.ui.sports

import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.SportsLeagues
import com.kennyb1201.kbstream.data.sports.TournamentEvent
import com.kennyb1201.kbstream.data.sports.involvesFavorite

/**
 * Batch F1: the LIVE tab and the per-league live counts.
 *
 * Pure rules so the aggregate, its ordering and the badges are testable
 * without a ViewModel. Kids filtering already happened when the sections were
 * built, so the LIVE tab is kids-gated exactly like every other slate.
 */
internal object SportsLiveTabRules {

    /** Live counts per league path: games plus live tournaments. */
    fun liveCounts(sections: List<LeagueSection>): Map<String, Int> =
        sections.associate { section ->
            section.league.path to
                section.games.count { it.state == GameState.LIVE } +
                section.tournaments.count { it.state == GameState.LIVE }
        }.filterValues { it > 0 }

    /** One league's live count, for a tab badge. */
    fun liveCount(sections: List<LeagueSection>, path: String): Int =
        sections.firstOrNull { it.league.path == path }?.let { section ->
            section.games.count { it.state == GameState.LIVE } +
                section.tournaments.count { it.state == GameState.LIVE }
        } ?: 0

    /**
     * The LIVE section: live cards only, ordered favorites-first, then the
     * viewer's league order. Tournaments are live-only too.
     */
    fun liveSection(
        sections: List<LeagueSection>,
        favoriteKeys: Set<String>,
        leagueOrder: List<String>,
    ): LeagueSection {
        val rank = leagueOrder.withIndex().associate { (index, path) -> path to index }
        val games = sections.flatMap { it.games }
            .filter { it.state == GameState.LIVE }
            .sortedWith(
                compareByDescending<com.kennyb1201.kbstream.data.sports.SportsGame> {
                    it.involvesFavorite(favoriteKeys)
                }.thenBy { rank[it.league] ?: Int.MAX_VALUE }
            )
        val events = sections.flatMap { it.tournaments }
            .filter { it.state == GameState.LIVE }
            .sortedBy { rank[it.league] ?: Int.MAX_VALUE }
        return LeagueSection(
            league = SportsLeagues.LIVE,
            games = games,
            tournaments = events,
        )
    }

    /** Soonest upcoming kickoff in the loaded sections, or null when none has a date. */
    fun nextKickoffMs(sections: List<LeagueSection>, nowMs: Long): Long? {
        val gameTimes = sections.flatMap { it.games }.asSequence()
            .filter { it.state == GameState.UPCOMING && it.dateMs > nowMs }
            .map { it.dateMs }
        val eventTimes = sections.flatMap { it.tournaments }.asSequence()
            .filter { it.state == GameState.UPCOMING && it.dateMs > nowMs }
            .map { it.dateMs }
        return (gameTimes + eventTimes).minOrNull()
    }

    /** Whether [event] is one of the live cards currently in [section]. */
    fun containsLive(section: LeagueSection, event: TournamentEvent): Boolean =
        section.tournaments.any { it.id == event.id }
}
