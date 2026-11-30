package com.kennyb1201.kbstream.ui.home

import java.time.LocalDate

/**
 * One episode as the "N left" count sees it: its number in the season, and the
 * air-date string the listing gave it (null when TMDB has none).
 */
internal data class EpisodeAirRecord(
    val episodeNumber: Int,
    val airDate: String?
)

/**
 * How many AIRED episodes of one season are still unwatched from a start
 * position (spec 2026-11-30, F3).
 *
 * The label is printed beside the Gate 2 totals, so it follows the same rule
 * they do: only an episode with a KNOWN past air date counts as aired, and only
 * an unwatched one is "left". Two things fall out of that, both of them wanted:
 *
 * - A mid-season break is not a backlog. Animal Control S5 after E9 (aired
 *   Nov 29) has E10 dated Dec 13, E11/E12 dated Dec 20 and E13 undated; on
 *   Nov 30 the count is 0, which matches the show reading as caught up. The old
 *   fail-open count said 4 - the future episodes plus the undated one - while
 *   the viewer was as up to date as the schedule allowed.
 * - A future episode someone pre-marked watched still does not count: it is not
 *   aired, so it is not aired-and-watched either.
 *
 * The start floor applies to the starting season only, exactly as the walk it
 * serves does: earlier episodes of that season are behind the viewer, while
 * every episode of a later season is ahead.
 *
 * [today] is injectable so the break can be pinned without a clock.
 */
internal fun remainingAiredEpisodesInSeason(
    season: Int,
    startingSeason: Int,
    startingEpisode: Int,
    episodes: List<EpisodeAirRecord>,
    watchedEpisodes: Set<Int>,
    today: LocalDate = LocalDate.now()
): Int {

    if (season < startingSeason) {
        return 0
    }

    return episodes.count { episode ->

        isKnownAired(episode.airDate, today) &&

            !(
                season == startingSeason &&
                    episode.episodeNumber < startingEpisode
                ) &&

            episode.episodeNumber !in watchedEpisodes
    }
}
