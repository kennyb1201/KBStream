package com.kennyb1201.kbstream.ui.sports

import com.kennyb1201.kbstream.data.sports.GameState
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.sports.SportsLeague
import com.kennyb1201.kbstream.data.sports.SportsLeagues
import com.kennyb1201.kbstream.data.sports.TournamentEvent
import com.kennyb1201.kbstream.data.sports.involvesFavorite

/**
 * The visible-first partition of a Sports slate (spec 2026-12-22, Batch B).
 *
 * Matching cost is unchanged; what changes is who goes first. The selected
 * tab's watchable cards lead, then followed teams' games elsewhere, then live
 * cards anywhere, and finals always stay in the rest phase because they are
 * not watchable.
 */
internal data class SportsMatchPartition(
    val priorityGames: List<SportsGame>,
    val priorityEvents: List<TournamentEvent>,
    val restGames: List<SportsGame>,
    val restEvents: List<TournamentEvent>,
) {
    val priorityGameIds: Set<String> = priorityGames.mapTo(HashSet()) { it.id }
    val priorityEventIds: Set<String> = priorityEvents.mapTo(HashSet()) { it.id }
    val restGameIds: Set<String> = restGames.mapTo(HashSet()) { it.id }
    val restEventIds: Set<String> = restEvents.mapTo(HashSet()) { it.id }
}

/**
 * The tab the screen opens on, mirrored here so matching and paint cannot
 * drift: Favorites when the viewer follows anyone, else the first enabled
 * league. The screen's own LaunchedEffect keeps the same rule (pinned by test).
 */
internal fun defaultSportsTabPath(
    leagues: List<SportsLeague>,
    favoriteKeys: Set<String>,
): String? =
    if (favoriteKeys.isNotEmpty()) SportsLeagues.FAVORITES_PATH
    else leagues.firstOrNull()?.path

internal fun effectiveSelectedPath(
    selectedPath: String?,
    leagues: List<SportsLeague>,
    favoriteKeys: Set<String>,
): String? {
    val valid = selectedPath != null &&
        (selectedPath == SportsLeagues.FAVORITES_PATH ||
            selectedPath == SportsLeagues.LIVE_PATH ||
            leagues.any { it.path == selectedPath })
    return if (valid) selectedPath else defaultSportsTabPath(leagues, favoriteKeys)
}

internal fun partitionSportsCards(
    sections: List<LeagueSection>,
    selectedPath: String?,
    favoriteKeys: Set<String>,
): SportsMatchPartition {
    val selected = selectedPath
    val favoritesTab = selected == SportsLeagues.FAVORITES_PATH
    val allGames = sections.flatMap { it.games }
    val allEvents = sections.flatMap { it.tournaments }

    val priorityGames = LinkedHashMap<String, SportsGame>()
    fun addGame(game: SportsGame) {
        if (game.state != GameState.FINAL) priorityGames.putIfAbsent(game.id, game)
    }

    // 1. The selected tab.
    if (favoritesTab) {
        allGames.forEach { game -> if (game.involvesFavorite(favoriteKeys)) addGame(game) }
    } else if (selected != null) {
        sections.firstOrNull { it.league.path == selected }?.games?.forEach(::addGame)
    }
    // 2. Followed teams' games in other leagues.
    if (!favoritesTab) {
        allGames.forEach { game -> if (game.involvesFavorite(favoriteKeys)) addGame(game) }
    }
    // 3. Live games anywhere.
    allGames.forEach { game -> if (game.state == GameState.LIVE) addGame(game) }

    val priorityEvents = LinkedHashMap<String, TournamentEvent>()
    fun addEvent(event: TournamentEvent) {
        if (event.state != GameState.FINAL) priorityEvents.putIfAbsent(event.id, event)
    }
    // Selected league tab owns its tournaments; Favorites never shows them.
    if (!favoritesTab && selected != null) {
        sections.firstOrNull { it.league.path == selected }
            ?.tournaments
            ?.forEach(::addEvent)
    }
    allEvents.forEach { event -> if (event.state == GameState.LIVE) addEvent(event) }

    return SportsMatchPartition(
        priorityGames = priorityGames.values.toList(),
        priorityEvents = priorityEvents.values.toList(),
        restGames = allGames.filterNot { it.id in priorityGames },
        restEvents = allEvents.filterNot { it.id in priorityEvents },
    )
}
