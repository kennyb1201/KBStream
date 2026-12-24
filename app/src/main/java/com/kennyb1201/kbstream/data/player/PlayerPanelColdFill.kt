package com.kennyb1201.kbstream.data.player

import android.content.Context
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.mdblist.MdbListRatingsCache
import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbCollectionDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbDetailLookup
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository

/** Outcome of one cold-path panel fill, for the single trace line. */
data class ColdPanelFillResult(
    val panel: PlayerPanelData,
    val outcome: String,
    val changed: Boolean
)

/**
 * Batch B: fills a cold-launch panel (identity only) from the cache-first
 * readers Detail and CW already use. Never called before playback starts, and
 * never blocks first frame or autoplay; a miss returns the input byte-for-byte.
 * Both activities call this one helper so the engines cannot drift.
 */
suspend fun resolveColdPanelFill(
    repository: TmdbRepository,
    current: PlayerPanelData,
    routeId: String?,
    seasonHint: Int?,
    episodeHint: Int?,
    kids: Boolean,
    hideUnreleased: Boolean = false,
    profileLanguage: String = "",
    onlyShowLanguage: String? = null,
    hiddenTitleKeys: Set<String> = emptySet(),
    context: Context? = null
): ColdPanelFillResult {
    val isMovie = current.isMovie || current.type.equals("movie", ignoreCase = true)
    val season = current.season ?: seasonHint
    val episode = current.episode ?: episodeHint
    val isCold = current.crew.isEmpty() && current.fullCast.isEmpty() && current.facts == null &&
        (current.title == null || current.overview == null)
    if (!isCold) {
        trace("skip", current, "already filled")
        return ColdPanelFillResult(current, "skip", false)
    }
    val typeForLookup = if (isMovie) "movie" else "tv"
    var detailSource: String? = null
    val detail: TmdbDetail? = runCatching {
        val tmdbId = current.tmdbId
        if (tmdbId != null && tmdbId > 0) {
            (repository.lookupDetailByTmdbId(
                tmdbId = tmdbId,
                type = typeForLookup,
                onSource = { detailSource = it }
            ) as? TmdbDetailLookup.Found)?.detail
        } else {
            val imdb = current.imdbId ?: routeId?.takeIf { it.startsWith("tt") }
            if (imdb.isNullOrBlank()) null else {
                (repository.lookupDetailByImdbId(
                    imdbId = imdb,
                    type = typeForLookup,
                    onSource = { detailSource = it }
                ) as? TmdbDetailLookup.Found)?.detail
            }
        }
    }.getOrNull()
    val resolvedTmdbId = detail?.id ?: current.tmdbId
    val resolvedImdb = current.imdbId ?: detail?.externalIds?.imdbId ?: routeId?.takeIf { it.startsWith("tt") }
    val storeKey = resolvedImdb ?: routeId ?: resolvedTmdbId?.let { "tmdb:$it" }
    var episodes: List<ResolvedEpisode> = emptyList()
    if (!isMovie && season != null && resolvedTmdbId != null &&
        (current.crew.isEmpty() || current.fullCast.isEmpty())
    ) {
        episodes = runCatching {
            repository.getSeasonEpisodes(
                tvId = resolvedTmdbId,
                season = season,
                imdbId = resolvedImdb.orEmpty(),
                leg = "panel_fill"
            )
        }.getOrNull().orEmpty()
    }
    if (detail == null && episodes.isEmpty()) {
        trace("miss", current, "detail=miss season=miss")
        return ColdPanelFillResult(current, "miss", false)
    }
    val collection: TmdbCollectionDetail? = runCatching {
        if (kids || !isMovie) return@runCatching null
        detail?.belongsToCollection?.id?.let { repository.getCollection(it) }
    }.getOrNull()
    val ratings = runCatching {
        val id = resolvedImdb?.takeIf { it.startsWith("tt") }
            ?: resolvedTmdbId?.toString()
        if (id == null) null else MdbListRatingsCache.lookup(id, if (isMovie) "movie" else "show")
    }.getOrNull()
    if (detail != null && storeKey != null) EpisodePanelStore.publishDetail(storeKey, detail)
    if (episodes.isNotEmpty() && storeKey != null && season != null) {
        EpisodePanelStore.publishSeason(storeKey, season, episodes)
    }
    val nextSeason = if (!isMovie && season != null) season + 1 else null
    val nextEpisodes = if (nextSeason != null && storeKey != null) {
        EpisodePanelStore.season(storeKey, nextSeason)
    } else {
        emptyList()
    }
    // D2: episodes-left is computed from this profile's completed rows for the
    // season, so a mid-season episode shows the remaining count and a finale
    // collapses to no stale number.
    val watchedEpisodes: Set<Int> = if (!isMovie && season != null && context != null && episodes.isNotEmpty()) {
        runCatching {
            val ids = com.kennyb1201.kbstream.ui.home.localHistoryParentIdsForShow(
                parentId = resolvedImdb ?: routeId.orEmpty(),
                tmdbShowId = resolvedTmdbId,
                imdbId = resolvedImdb?.takeIf { it.startsWith("tt") }
            ).ifEmpty { listOfNotNull(resolvedImdb, routeId) }
            WatchHistoryDatabase.getInstanceScoped(context.applicationContext)
                .watchHistoryDao()
                .getCompletedForParents(ids)
                .filter { it.season == season && it.isCompleted }
                .mapNotNull { it.episode }
                .filter { it > 0 }
                .toSet()
        }.getOrDefault(emptySet())
    } else {
        emptySet()
    }
    val rebuilt = buildPlayerPanel(
        routeId = resolvedImdb ?: routeId,
        season = if (isMovie) null else season,
        episode = if (isMovie) null else episode,
        isMovie = isMovie,
        episodes = episodes,
        detail = detail,
        kids = kids,
        nextSeasonEpisodes = nextEpisodes,
        nextSeason = nextSeason,
        ratings = ratings,
        collection = collection,
        hideUnreleased = hideUnreleased,
        profileLanguage = profileLanguage,
        onlyShowLanguage = onlyShowLanguage,
        hiddenTitleKeys = hiddenTitleKeys,
        watchedEpisodes = watchedEpisodes
    )
    if (rebuilt == current) {
        trace("miss", current, "empty rebuild")
        return ColdPanelFillResult(current, "miss", false)
    }
    val outcome = when {
        detailSource == "net" -> "network"
        detailSource != null -> "cache"
        episodes.isNotEmpty() -> "cache"
        else -> "network"
    }
    trace(outcome, rebuilt, "detail=${detailSource ?: "miss"} episodes=${episodes.size}")
    return ColdPanelFillResult(rebuilt, outcome, true)
}

private fun trace(outcome: String, panel: PlayerPanelData, detail: String) {
    val line = "PANEL_FILL: outcome=$outcome type=${panel.type ?: "?"} " +
        "s=${panel.season ?: "-"} e=${panel.episode ?: "-"} $detail"
    PlaybackSessionTrace.note(line)
    runCatching { android.util.Log.i("KBStreamPanelFill", line) }
}
