package com.kennyb1201.kbstream.data.omdb

import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode

/**
 * The episode scores in a `Season=<n>` answer (2026-12-06).
 *
 * Episode cards show TMDB's `vote_average` when TMDB has one and nothing when it
 * does not. This is the SECOND fallback for that case: SeriesGraph covers a
 * whole show with no key, and OMDb - already wired with the viewer's key - fills
 * the seasons it omits (specials, a show it has no data for, or no TMDB id).
 *
 * Pure so the parse is covered by the JVM suite: the shapes here are OMDb's,
 * not ours, and every one of them has to degrade to "no score" rather than to a
 * chip reading 0.0 or NaN:
 *
 *  - a failed lookup (`Response = "False"`: unknown id, bad key, spent quota);
 *  - `Episode` that is absent, blank or not a number - the card keys scores by
 *    number, so an unusable number is not a score to file under 0;
 *  - `imdbRating` absent, blank, the literal `"N/A"`, or out of the 0..10 range
 *    IMDb uses (a parse that produced 79 from `"7.9"` must not print).
 */
internal data class AlignedOmdbRatings(
    val byEpisode: Map<Int, Double>,
    val dropped: Int
)

/**
 * E3: key OMDb's season scores to the TMDB episode identity the Episodes tab
 * paints. OMDb numbers its season sequentially; the loaded TMDB listing is the
 * same order. Scores with no listing slot are dropped and counted, never
 * shifted onto a neighbouring episode. With no listing the raw map is kept.
 */
internal fun alignOmdbRatingsToEpisodes(
    ratings: Map<Int, Double>,
    episodes: List<ResolvedEpisode>
): AlignedOmdbRatings {
    if (ratings.isEmpty()) return AlignedOmdbRatings(emptyMap(), 0)
    if (episodes.isEmpty()) return AlignedOmdbRatings(ratings, 0)
    val ordered = episodes.sortedBy { it.episodeNumber }
    val out = LinkedHashMap<Int, Double>()
    var dropped = 0
    ratings.forEach { (omdbNumber, score) ->
        val target = ordered.getOrNull(omdbNumber - 1)
        if (target == null || target.episodeNumber <= 0) {
            dropped++
        } else {
            out.putIfAbsent(target.episodeNumber, score)
        }
    }
    return AlignedOmdbRatings(out, dropped)
}

internal fun omdbEpisodeRatingsOrEmpty(response: OmdbSeasonResponse?): Map<Int, Double> {
    if (response == null) return emptyMap()
    if (response.response?.trim().equals("False", ignoreCase = true)) return emptyMap()
    val ratings = LinkedHashMap<Int, Double>()
    response.episodes.orEmpty().forEach { episode ->
        val number = episode.episode?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: return@forEach
        val score = episode.imdbRating?.trim()?.toDoubleOrNull() ?: return@forEach
        if (score > 0.0 && score <= 10.0) ratings.putIfAbsent(number, score)
    }
    return ratings
}
