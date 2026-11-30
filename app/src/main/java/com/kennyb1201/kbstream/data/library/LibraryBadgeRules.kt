package com.kennyb1201.kbstream.data.library

import com.kennyb1201.kbstream.data.watched.LocalSeriesProgress

/**
 * Whether BingeCat's watched pairs cover a series' full AIRED run, so the
 * Library may claim the checkmark - or null when this pass cannot tell, which
 * means the checkmark stands as it did before the pass could see episodes
 * (spec 2026-11-29, audit G9 F2).
 *
 * The remote watched set Library used to badge from is title-level PRESENCE:
 * one history page, folded to "this show was played". A series with any entry
 * therefore read as fully watched, so a half-watched BingeCat show and a
 * finished one wore the same checkmark - while the same show on Simkl/Trakt
 * showed the eye for the partial case. This is the evidence that tells them
 * apart, and it is the SAME rule the caught-up rails use
 * ([LocalSeriesProgress.isCaughtUp]): every episode of every season up to the
 * last aired one has to be in the watched set, and the currently-airing
 * season is judged only up to its aired frontier.
 *
 * Three answers, and the difference between the last two is deliberate:
 *
 *  - `true` - the run is covered: file the checkmark.
 *  - `false` - the title is watched and episodes are missing: file the eye.
 *  - `null` - no verdict: no walked timeline, no TMDB record, no BingeCat pairs
 *    for the title (the snapshot keys shows by IMDb-first, `tmdb:<n>` otherwise,
 *    so a row carrying only the other id form resolves nothing), a last aired
 *    episode that has not aired yet, or no season counts to prove a finished
 *    season. Guessing an eye here would take a badge away from a title the
 *    viewer did finish, which is worse than the imprecision this rule removes,
 *    so the caller keeps today's behaviour instead.
 *
 * @param watchedEpisodes BingeCat's `(season, episode)` pairs for this title.
 * @param seasonEpisodeCounts TMDB's declared episode count per season, season 0
 *   (specials) excluded by the caller - the same map [LocalSeriesProgress]
 *   takes.
 * @param lastAiredSeason season of TMDB's `next/last episode to air`, or null.
 * @param lastAiredEpisode its episode number, or null.
 * @param lastAiredIsAired false when that episode's date is still in the
 *   future: an announced premiere is not an aired run, so the coverage cannot
 *   be judged from it.
 */
internal fun bingeCatAiredRunCoverage(
    watchedEpisodes: Set<Pair<Int, Int>>,
    seasonEpisodeCounts: Map<Int, Int>,
    lastAiredSeason: Int?,
    lastAiredEpisode: Int?,
    lastAiredIsAired: Boolean
): Boolean? {
    if (!lastAiredIsAired) return null
    if (lastAiredSeason == null || lastAiredEpisode == null) return null
    if (watchedEpisodes.isEmpty()) return null
    if (seasonEpisodeCounts.isEmpty()) return null

    // Every season up to the frontier needs a declared count, or the walk below
    // answers `false` for "cannot count" - which here would mean "take the eye",
    // a badge claimed on missing data. The frontier season alone may go without:
    // its aired episode IS the count.
    if ((1 until lastAiredSeason).any { season -> season !in seasonEpisodeCounts }) return null

    return LocalSeriesProgress.isCaughtUp(
        completedEpisodes = watchedEpisodes,
        seasonEpisodeCounts = seasonEpisodeCounts,
        lastAiredSeason = lastAiredSeason,
        lastAiredEpisode = lastAiredEpisode
    )
}
