package com.kennyb1201.kbstream.data.seriesgraph

/**
 * A show's per-episode scores from SeriesGraph, filed by TMDB season and
 * episode (2026-12-06).
 *
 * Two figures come out of one row, and they answer different questions:
 *
 *  - [imdb] is the IMDb score. It is the Detail page's fallback where TMDB's
 *    `vote_average` is null, which is what the episode card's score plate reads.
 *  - [mal] is the MyAnimeList score. It is only ever present for anime (empty
 *    for every episode of a live-action show), and anime viewers judge an
 *    episode by it, so it gets its own plate rather than replacing the IMDb
 *    one. It is never a fallback: it does not fill the IMDb plate.
 *
 * Both maps are keyed the same way, so a card looks up its one season and
 * episode number in each.
 */
data class SeriesGraphScores(
    val imdb: Map<Int, Map<Int, Double>>,
    val mal: Map<Int, Map<Int, Double>>,
) {
    /** True when the show answered nothing at all - neither score, any season. */
    val isEmpty: Boolean
        get() = imdb.isEmpty() && mal.isEmpty()
}

/**
 * Maps SeriesGraph's payload onto [SeriesGraphScores].
 *
 * Pure so the rules are covered by the JVM suite: the payload is a third party's
 * shape, not ours, and every field can be absent.
 *
 *  - **TMDB numbering wins.** The card keys a score by the season and episode
 *    TMDB listed, and SeriesGraph's own `season_number`/`episode_number` can be
 *    an absolute count (anime, long-running shows). The `tmdb_*` pair is used
 *    when present; SeriesGraph's own pair is the fallback when it is not.
 *  - **A season is filed even at 0.** Season 0 is TMDB's specials, and a special
 *    with a score is a score the cards can show. A NEGATIVE season cannot be, so
 *    it is dropped.
 *  - **No score is no entry.** A null, 0.0 or out-of-range score is not filed:
 *    an unscored episode must stay blank rather than draw a 0.0 chip - the whole
 *    point is that TMDB had nothing and this source does.
 *  - **First answer wins** for a repeated pair, so a duplicate in the payload
 *    cannot overwrite the score already filed for that episode.
 *
 * The two scores are independent: an episode with an IMDb score and no MAL one
 * (or the reverse) files exactly the one it has.
 */
internal fun seriesGraphScoresBySeason(
    seasons: List<SeriesGraphSeason>?,
): SeriesGraphScores {
    if (seasons.isNullOrEmpty()) return SeriesGraphScores(emptyMap(), emptyMap())
    val imdb = LinkedHashMap<Int, LinkedHashMap<Int, Double>>()
    val mal = LinkedHashMap<Int, LinkedHashMap<Int, Double>>()
    seasons.forEach { season ->
        season.episodes.orEmpty().forEach { episode ->
            val (seasonNumber, episodeNumber) = episodeSlot(season, episode) ?: return@forEach
            usableScore(episode.voteAverage)?.let { score ->
                imdb.getOrPut(seasonNumber) { LinkedHashMap() }
                    .putIfAbsent(episodeNumber, score)
            }
            usableScore(episode.malScore)?.let { score ->
                mal.getOrPut(seasonNumber) { LinkedHashMap() }
                    .putIfAbsent(episodeNumber, score)
            }
        }
    }
    return SeriesGraphScores(imdb = imdb, mal = mal)
}

/**
 * The TMDB season and episode this row belongs to, or null when the row has no
 * usable number at all.
 */
private fun episodeSlot(
    season: SeriesGraphSeason,
    episode: SeriesGraphEpisode,
): Pair<Int, Int>? {
    val seasonNumber = episode.tmdbSeasonNumber
        ?: episode.seasonNumber
        ?: season.seasonNumber
        ?: return null
    val episodeNumber = episode.tmdbEpisodeNumber
        ?: episode.episodeNumber
        ?: return null
    if (seasonNumber < 0 || episodeNumber <= 0) return null
    return seasonNumber to episodeNumber
}

/** A score both sources use the same 0..10 scale for; anything else is absent. */
private fun usableScore(score: Double?): Double? =
    score?.takeIf { it > 0.0 && it <= 10.0 }
