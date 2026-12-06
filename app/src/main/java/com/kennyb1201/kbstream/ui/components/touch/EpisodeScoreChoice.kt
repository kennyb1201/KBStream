package com.kennyb1201.kbstream.ui.components.touch

/**
 * Which score the phone's episode row shows, and where it came from
 * (2026-12-06).
 *
 * The TV card has drawn this rule since the OMDb fallback: TMDB's
 * `vote_average` whenever it has one, the fallback source's score when it does
 * not, and the plate says which. The phone's row and rail drew TMDB's only, so
 * an episode TMDB had no score for showed nothing even when the Detail page had
 * already fetched one.
 *
 * A zero or negative score is "no score" on both sides: an unscored episode
 * must stay blank rather than draw a 0.0 plate. Pure, so the rule has a JVM test
 * instead of two Compose call sites that can drift.
 */
internal data class TouchEpisodeScore(
    val value: Double,
    /** True when this is the fallback source's score, so the plate says IMDB. */
    val fromImdb: Boolean
)

/** The score to draw for the pair, or null when neither source has one. */
internal fun touchEpisodeScore(
    tmdbVote: Double?,
    imdbFallback: Double?
): TouchEpisodeScore? {
    tmdbVote?.takeIf { it > 0.0 }?.let { score ->
        return TouchEpisodeScore(value = score, fromImdb = false)
    }
    return imdbFallback
        ?.takeIf { it > 0.0 }
        ?.let { score -> TouchEpisodeScore(value = score, fromImdb = true) }
}
