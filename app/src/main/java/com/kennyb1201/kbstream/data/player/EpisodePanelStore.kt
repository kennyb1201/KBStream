package com.kennyb1201.kbstream.data.player

import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail

/**
 * In-memory holder for the season episodes a Detail page already loaded.
 *
 * The player launch payload is built in MainActivity, which only sees the
 * current title id, season and episode. This store hands it the episode object
 * Detail already parsed (guest cast, Director/Writer crew, episode_type, still,
 * overview, dates) without a fetch and without threading a large payload
 * through every navigation callback. It is a cache of data in hand, never a
 * source of truth: a cold path (no Detail visit, or a fresh process) misses and
 * the launch falls back to the regular cast exactly as before.
 */
object EpisodePanelStore {

    private const val KEEP_SEASONS = 16

    private val seasons = object : LinkedHashMap<String, List<ResolvedEpisode>>(KEEP_SEASONS, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, List<ResolvedEpisode>>
        ): Boolean = size > KEEP_SEASONS
    }

    private val details = object : LinkedHashMap<String, TmdbDetail>(KEEP_SEASONS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TmdbDetail>): Boolean =
            size > KEEP_SEASONS
    }

    private fun key(routeId: String, season: Int): String = "$routeId|$season"

    /** Publishes the loaded list for [routeId] and [season]; called on Detail's publish points. */
    @Synchronized
    fun publishSeason(routeId: String, season: Int, episodes: List<ResolvedEpisode>) {
        if (routeId.isBlank() || episodes.isEmpty()) return
        seasons[key(routeId, season)] = episodes
    }

    /** The loaded episode, or null when this route/season/episode was never published. */
    @Synchronized
    fun episode(routeId: String?, season: Int?, episode: Int?): ResolvedEpisode? {
        if (routeId.isNullOrBlank() || season == null || episode == null) return null
        if (season < 0 || episode < 0) return null
        return seasons[key(routeId, season)]?.firstOrNull { it.episodeNumber == episode }
    }

    /** The loaded season list, or empty when it is not in hand. */
    @Synchronized
    fun season(routeId: String?, season: Int?): List<ResolvedEpisode> {
        if (routeId.isNullOrBlank() || season == null || season < 0) return emptyList()
        return seasons[key(routeId, season)].orEmpty()
    }

    /** Publishes the parsed TMDB detail for title-level panel sections. */
    @Synchronized
    fun publishDetail(routeId: String, detail: TmdbDetail?) {
        if (routeId.isBlank() || detail == null) return
        details[routeId] = detail
    }

    /** The parsed TMDB detail in hand for [routeId], or null for a cold launch. */
    @Synchronized
    fun detail(routeId: String?): TmdbDetail? {
        if (routeId.isNullOrBlank()) return null
        return details[routeId]
    }
}
