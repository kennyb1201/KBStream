package com.kennyb1201.kbstream.ui.components

/**
 * The one score an episode card draws, and where it came from (2026-12-06).
 *
 * Three sources answer for an episode: TMDB's `vote_average`, the fallback
 * fetch (SeriesGraph, then OMDb) where TMDB has none, and MyAnimeList's episode
 * score where the title is anime. The cards used to draw the first two as one
 * plate and MAL as a second beside them, which put two plates on one anime card
 * and pushed the phone row's air date out of the line.
 *
 * So an anime episode now shows MAL and nothing else: it is the score anime
 * viewers judge an episode by, and of the three it is the only one that speaks
 * about anime specifically. Where MAL has no score the card falls back exactly
 * as a live-action one does - TMDB, then the fallback fetch - because a blank
 * plate is still worse than a sourced one.
 *
 * A zero or negative score is "no score" on every source: an unscored episode
 * must stay blank rather than draw a 0.0 plate. Pure, so the rule has a JVM
 * test instead of a Compose call site per screen that can drift.
 */
internal enum class EpisodeScoreSource {
    MAL,
    TMDB,
    IMDB
}

internal data class EpisodeScore(
    val value: Double,
    val source: EpisodeScoreSource
) {
    /**
     * The plate's word: a number never wears a source it did not come from
     * (spec audit 2026-11-18, Detail H1).
     */
    val label: String
        get() = when (source) {
            EpisodeScoreSource.MAL -> "MAL"
            EpisodeScoreSource.TMDB -> "TMDB"
            EpisodeScoreSource.IMDB -> "IMDB"
        }
}

/** The score to draw for the triple, or null when no source has one. */
internal fun episodeScorePlate(
    tmdbVote: Double?,
    imdbFallback: Double?,
    malScore: Double?
): EpisodeScore? {
    malScore
        ?.takeIf { it > 0.0 }
        ?.let { score -> return EpisodeScore(value = score, source = EpisodeScoreSource.MAL) }
    tmdbVote
        ?.takeIf { it > 0.0 }
        ?.let { score -> return EpisodeScore(value = score, source = EpisodeScoreSource.TMDB) }
    return imdbFallback
        ?.takeIf { it > 0.0 }
        ?.let { score -> EpisodeScore(value = score, source = EpisodeScoreSource.IMDB) }
}
