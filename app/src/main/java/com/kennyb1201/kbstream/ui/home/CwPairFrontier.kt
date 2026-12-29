package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.namedEpisodeNumber
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail

/**
 * Positive listing evidence for a Continue Watching episode pair (spec
 * 2026-12-29, Batch A2).
 *
 * Only what TMDB actually declared is carried: a season's episode count and
 * the last-aired frontier. An absent value is unknown, never zero, so an
 * offline or partial answer fails open to the session pair instead of guessing.
 */
internal data class CwPairFrontier(
    val declaredEpisodeCounts: Map<Int, Int?> = emptyMap(),
    val lastAiredSeason: Int? = null,
    val lastAiredEpisode: Int? = null
)

/** The verdict of [validateCwPair]. */
internal data class CwPairVerdict(
    val allowed: Boolean,
    val reason: String
) {
    /** Bounded diagnostics word; a held pair names its reason. */
    val label: String
        get() = if (allowed) reason else "held:$reason"
}

internal fun cwPairFrontierOf(detail: TmdbDetail?): CwPairFrontier {
    if (detail == null) return CwPairFrontier()
    return CwPairFrontier(
        declaredEpisodeCounts = detail.seasons
            .associate { season -> season.seasonNumber to season.episodeCount },
        lastAiredSeason = detail.lastEpisodeToAir?.seasonNumber,
        lastAiredEpisode = detail.lastEpisodeToAir?.episodeNumber
    )
}

/**
 * Checks a pair against positive listing evidence. Returns allowed for unknown
 * or incomplete pairs: validation never invents a frontier.
 */
internal fun validateCwPair(
    season: Int?,
    episode: Int?,
    frontier: CwPairFrontier
): CwPairVerdict {
    val namedEpisode = namedEpisodeNumber(episode)
        ?: return CwPairVerdict(allowed = true, reason = "no-episode")
    if (season == null) {
        return CwPairVerdict(allowed = true, reason = "no-season")
    }

    val declaredCount = frontier.declaredEpisodeCounts[season]?.takeIf { it > 0 }
    if (declaredCount != null && namedEpisode > declaredCount) {
        return CwPairVerdict(allowed = false, reason = "past-declared-count")
    }

    val lastSeason = frontier.lastAiredSeason
    val lastEpisode = frontier.lastAiredEpisode
    if (
        lastSeason != null &&
        lastEpisode != null &&
        lastEpisode > 0 &&
        (season > lastSeason || (season == lastSeason && namedEpisode > lastEpisode))
    ) {
        return CwPairVerdict(allowed = false, reason = "past-last-aired")
    }

    val hasEvidence = declaredCount != null || (lastSeason != null && lastEpisode != null)
    return CwPairVerdict(
        allowed = true,
        reason = if (hasEvidence) "ok" else "fail-open-unknown"
    )
}
