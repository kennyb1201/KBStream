package com.kennyb1201.kbstream.data.tvdb

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.player.fileEpisodeStreamId
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode

/**
 * Fetches and applies TVDB episode gap-fill (spec 2026-12-14, F2).
 *
 * Lazy per show on Detail open, cached with the order catalogue TTL (24h in
 * memory / 7d on disk). Built-in key: only the show the viewer opened is asked,
 * never a sweep. The cached copy is also read by the season reader so CW and
 * Upcoming date decisions see a filled unknown date without any extra request.
 */
internal object TvdbEpisodeGapRepository {

    private const val TAG = "TvdbGapFill"

    private fun orderType(context: Context?, stableShowId: String?, seasonType: String?): String {
        val explicit = seasonType?.trim()?.takeIf { it.isNotEmpty() }
        if (explicit != null) {
            return if (TvdbOrders.isOfficial(explicit)) "default" else explicit
        }
        val chosen = TvdbOrderStore.chosen(context, stableShowId)
        return chosen ?: "default"
    }

    /**
     * The TVDB episode records for one show and order, cache first.
     * Null means "no usable answer": failure, park, yield, or the invalid-type
     * empty trap (which is never cached as an order).
     */
    suspend fun loadEpisodes(
        context: Context,
        stableShowId: String?,
        tvdbId: Int?,
        seasonType: String? = null,
        background: Boolean = false
    ): List<TvdbEpisodeRecord>? {
        val key = stableShowId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val id = tvdbId?.takeIf { it > 0 } ?: return null
        if (!TvdbConfig.isConfigured(context)) return null
        val type = orderType(context, key, seasonType)

        TvdbOrderStore.episodes(context, key, type)?.let { return it }
        if (TvdbOrderStore.recentlyFailed(context, key)) return null
        if (TvdbApiClient.isParked()) return null

        val read = TvdbApiClient.seriesEpisodes(context, id, type, background)
        return when (read) {
            is TvdbEpisodesRead.Ok -> {
                TvdbOrderStore.clearFailed(context, key)
                TvdbOrderStore.putTvdbId(context, key, id)
                TvdbOrderStore.putEpisodes(context, key, type, read.episodes)
                read.episodes
            }
            TvdbEpisodesRead.Empty -> {
                // The invalid-season-type trap: an empty 200 is never an order.
                Log.i(TAG, "TVDB answered no episodes for '$type'; not caching or filling")
                null
            }
            TvdbEpisodesRead.Parked -> null
            TvdbEpisodesRead.Yielded -> null
            TvdbEpisodesRead.NotConfigured -> null
            is TvdbEpisodesRead.Failed -> null
        }
    }

    /**
     * The season's episodes with TMDB's missing fields filled from TVDB
     * (spec 2026-12-14, F2). TMDB-present values are untouched.
     */
    suspend fun fillSeason(
        context: Context,
        stableShowId: String?,
        tvdbId: Int?,
        season: Int,
        seasonType: String?,
        episodes: List<ResolvedEpisode>,
        background: Boolean = false
    ): List<ResolvedEpisode> {
        if (episodes.isEmpty()) return episodes
        val records = loadEpisodes(context, stableShowId, tvdbId, seasonType, background)
            ?: return episodes
        val catalogue = TvdbOrderStore.catalogue(context, stableShowId)
        return applyGapFill(episodes, season, records, catalogue)
    }

    /**
     * Applies TVDB gap-fill from the CACHE only (no network). Called by the
     * season reader so CW/Upcoming date decisions can see a filled unknown
     * air date without paying a TVDB request on every season load.
     */
    fun fillFromCache(
        context: Context?,
        stableShowId: String?,
        season: Int,
        episodes: List<ResolvedEpisode>
    ): List<ResolvedEpisode> {
        if (episodes.isEmpty()) return episodes
        val key = stableShowId?.trim()?.takeIf { it.isNotBlank() } ?: return episodes
        val chosen = TvdbOrderStore.chosen(context, key)
        val records = (if (chosen != null) TvdbOrderStore.episodes(context, key, chosen) else null)
            ?: TvdbOrderStore.episodes(context, key, "default")
            ?: return episodes
        val catalogue = TvdbOrderStore.catalogue(context, key)
        return applyGapFill(episodes, season, records, catalogue)
    }

    /**
     * F11/F8: maps this season's TMDB/order rows to TVDB episode ids using the
     * chosen order's numbering. Empty when no row matches.
     */
    internal fun episodeIdsForSeason(
        episodes: List<ResolvedEpisode>,
        season: Int,
        records: List<TvdbEpisodeRecord>,
        catalogue: TvdbCatalogue?
    ): Map<Int, Int> {
        if (episodes.isEmpty() || records.isEmpty()) return emptyMap()
        val tmdbEpisodes = episodes.map { episode ->
            TvdbTmdbEpisode(
                season = season,
                episode = episode.episodeNumber,
                airDate = episode.airDate
            )
        }
        return matchTvdbEpisodes(records, season, catalogue, tmdbEpisodes)
            .mapNotNull { match ->
                match.tvdb.id?.takeIf { it > 0 }?.let { id -> match.tmdbEpisode to id }
            }
            .toMap()
    }

    /**
     * F11/F8: episode-level guest stars, directors and translations from TVDB.
     * Bounded to [MAX_EPISODE_EXTRA_FETCHES] episode records per season, cached
     * with the extras TTL and run as background calls so a foreground TVDB
     * read (the episode picker) is never held back. Names only.
     */
    suspend fun fillSeasonExtras(
        context: Context,
        stableShowId: String?,
        tvdbId: Int?,
        season: Int,
        seasonType: String?,
        episodes: List<ResolvedEpisode>,
        language: String?,
        background: Boolean = true
    ): List<ResolvedEpisode> {
        if (episodes.isEmpty() || season <= 0) return episodes
        val records = loadEpisodes(context, stableShowId, tvdbId, seasonType, background)
            ?: return episodes
        val catalogue = TvdbOrderStore.catalogue(context, stableShowId)
        val ids = episodeIdsForSeason(episodes, season, records, catalogue)
        if (ids.isEmpty()) return episodes
        val tvdbLang = tvdbTranslationLanguage(language)
        var out = episodes
        var tried = 0
        for ((episodeNumber, episodeId) in ids) {
            if (tried >= MAX_EPISODE_EXTRA_FETCHES) break
            tried++
            val extras = runCatching {
                TvdbExtrasRepository.episodeExtras(context, episodeId, background = background)
            }.getOrNull() ?: continue
            val index = out.indexOfFirst { it.episodeNumber == episodeNumber }
            if (index < 0) continue
            val episode = out[index]
            val credits = tvdbEpisodeCreditsFill(
                tmdbCastNames = episode.guestStars,
                tmdbDirectors = episode.directors,
                characters = extras.characters,
                crewNames = extras.directors
            )
            val translation = tvdbTranslationGap(
                tmdbName = episode.name,
                tmdbOverview = episode.overview,
                translations = extras.translations,
                language = tvdbLang
            )
            val updated = episode.copy(
                name = translation?.name ?: episode.name,
                overview = translation?.overview ?: episode.overview,
                guestStars = credits?.guestStars?.takeIf { it.isNotEmpty() }
                    ?: episode.guestStars,
                directors = credits?.directors?.takeIf { it.isNotEmpty() }
                    ?: episode.directors,
                finaleMarker = tvdbFinaleFill(episode.finaleMarker, extras.finaleType)
                    ?: episode.finaleMarker
            )
            if (updated != episode) {
                out = out.toMutableList().also { it[index] = updated }
            }
        }
        return out
    }

    /** Cap on episode-extended calls per season (F11/F8 bounded read). */
    private const val MAX_EPISODE_EXTRA_FETCHES = 12

    /** TVDB specials for the show from cache (null when nothing is cached). */
    fun cachedSpecials(context: Context?, stableShowId: String?): List<TvdbEpisodeRecord>? {
        val key = stableShowId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val chosen = TvdbOrderStore.chosen(context, key)
        val records = (if (chosen != null) TvdbOrderStore.episodes(context, key, chosen) else null)
            ?: TvdbOrderStore.episodes(context, key, "default")
            ?: return null
        return tvdbSpecials(records)
    }

    /**
     * Specials as row models (spec 2026-12-14, F2: "specials (S0) presence").
     * Only used for specials TMDB does not carry; TDMB rows are never replaced.
     */
    suspend fun specialsResolved(
        context: Context,
        stableShowId: String?,
        tvdbId: Int?,
        rootId: String,
        tmdbId: Int?,
        seasonType: String? = null,
        background: Boolean = false
    ): List<ResolvedEpisode> {
        val records = loadEpisodes(context, stableShowId, tvdbId, seasonType, background)
            ?: return emptyList()
        val specials = tvdbSpecials(records)
        if (specials.isEmpty()) return emptyList()
        return specials.map { record ->
            ResolvedEpisode(
                streamId = fileEpisodeStreamId(
                    context = context,
                    rootId = rootId,
                    tmdbId = tmdbId,
                    season = 0,
                    tmdbEpisode = record.number
                ),
                episodeNumber = record.number,
                name = record.name,
                overview = record.overview,
                thumbnail = record.image,
                runtimeMinutes = record.runtimeMinutes,
                airDate = record.airDate,
                voteAverage = null,
                finaleMarker = tvdbFinaleMarker(record.finaleType)
            )
        }
    }

    /** Pure application of the gap-fill rules to one season's TMDB rows. */
    internal fun applyGapFill(
        episodes: List<ResolvedEpisode>,
        season: Int,
        records: List<TvdbEpisodeRecord>,
        catalogue: TvdbCatalogue?
    ): List<ResolvedEpisode> {
        if (episodes.isEmpty() || records.isEmpty()) return episodes
        val tmdbEpisodes = episodes.map { episode ->
            TvdbTmdbEpisode(
                season = season,
                episode = episode.episodeNumber,
                airDate = episode.airDate
            )
        }
        val matches = matchTvdbEpisodes(records, season, catalogue, tmdbEpisodes)
        if (matches.isEmpty()) return episodes
        val byEpisode = matches.associateBy { it.tmdbEpisode }
        return episodes.map { episode ->
            val match = byEpisode[episode.episodeNumber] ?: return@map episode
            val fill = tvdbGapFill(
                tmdbName = episode.name,
                tmdbOverview = episode.overview,
                tmdbAirDate = episode.airDate,
                tmdbRuntimeMinutes = episode.runtimeMinutes,
                tmdbImage = episode.thumbnail,
                fill = tvdbEpisodeFill(match.tvdb)
            ) ?: return@map episode
            episode.copy(
                name = fill.name ?: episode.name,
                overview = fill.overview ?: episode.overview,
                airDate = fill.airDate ?: episode.airDate,
                runtimeMinutes = fill.runtimeMinutes ?: episode.runtimeMinutes,
                thumbnail = fill.image ?: episode.thumbnail,
                finaleMarker = tvdbFinaleFill(episode.finaleMarker, match.tvdb.finaleType)
                    ?: episode.finaleMarker
            )
        }
    }
}
