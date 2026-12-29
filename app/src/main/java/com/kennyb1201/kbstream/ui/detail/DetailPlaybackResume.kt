package com.kennyb1201.kbstream.ui.detail

import android.app.Application
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.player.fileEpisodeStreamId
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.simkl.SimklPlaybackItem
import com.kennyb1201.kbstream.data.tmdb.displayRuntimeMinutes

/**
 * "RESUME + progress" rows for the Detail screen, derived from a tracker's
 * cloud playback session when local history has no in-progress position.
 *
 * Split out of [DetailViewModel] (a 2,000-line class that had grown past the
 * size where a single file stayed editable). Both sources share one contract:
 *
 *  - the row is SYNTHETIC and display-only — it is never written to disk, and
 *    its id is namespaced (`simkl-playback:` / `mdblist-playback:`) so it can
 *    never collide with a real history row;
 *  - the tracker reports a percentage, not a position, so the position is
 *    estimated from the TMDB runtime and skipped entirely when neither a
 *    position nor a duration can be worked out (a bar with no time reads as a
 *    bug);
 *  - nothing here throws: a tracker being down or unauthorized just means no
 *    resume row.
 */
internal object DetailPlaybackResume {

    /**
     * Short-TTL memo of the Simkl playback feed for the resume fallback ONLY.
     *
     * [SimklRepository.getPlaybackItems] is deliberately uncached — the delete
     * paths have to see the very session they are about to remove — but this
     * lookup sits on the Detail screen's critical path (the spinner waits on
     * it) for every title with no LOCAL resume row, which is almost every
     * first open. Keyed by the account's access token so a profile switch can
     * never show the other account's progress. Only a successful answer is
     * memoized, so a failure stays a failure and the next open retries.
     *
     * TWENTY MINUTES, not one (2026-12-06). A minute made this the app's
     * noisiest read: every title opened after the memo expired cost one
     * `sync/playback`, so a browsing session could spend more requests than the
     * Continue Watching feed spends in a day - on a figure that is a
     * display-only resume BAR, estimated from a percentage the tracker already
     * extrapolates, and only ever shown when this device has no local position
     * at all. Twenty minutes of staleness on a bar is invisible; the request
     * was not.
     */
    private const val SIMKL_PLAYBACK_TTL_MS = 20L * 60L * 1_000L

    @Volatile
    private var cachedSimklPlayback: List<SimklPlaybackItem>? = null

    @Volatile
    private var cachedSimklPlaybackAt = 0L

    @Volatile
    private var cachedSimklPlaybackToken = ""

    private suspend fun simklPlaybackItems(vm: DetailViewModel): List<SimklPlaybackItem> {
        val token = runCatching { vm.simklRepository.getSavedAccessToken() }
            .getOrNull()
            .orEmpty()

        val cached = cachedSimklPlayback
        if (
            cached != null &&
            cachedSimklPlaybackToken == token &&
            System.currentTimeMillis() - cachedSimklPlaybackAt < SIMKL_PLAYBACK_TTL_MS
        ) {
            return cached
        }

        // F1: a parked read leg is not asked. This lookup sits on Detail's
        // critical path and used to fire a live playback read regardless, so
        // during a Simkl rate-limit every title opened answered by spending a
        // call the account had just been told to stop making. The memo it
        // already has is the answer, and with none the row is simply absent -
        // both are what the tracker being briefly unavailable means.
        if (vm.simklRepository.readsAreParked()) {
            return cached
                ?.takeIf { cachedSimklPlaybackToken == token }
                .orEmpty()
        }

        // F2 (spec 2026-12-01, the daily budget): at 55% of the read budget the
        // resume lookup answers its memo (or nothing) exactly as a parked read
        // does. No park is written; the budget already holds the leg until the
        // reset.
        if (!com.kennyb1201.kbstream.data.simkl.SimklDailyBudget.allows(
                com.kennyb1201.kbstream.data.simkl.SimklBudgetLeg.DETAIL_PLAYBACK
            )
        ) {
            return cached
                ?.takeIf { cachedSimklPlaybackToken == token }
                .orEmpty()
        }

        // F0 (spec 2026-11-30): the only live playback read left on a screen
        // path (the CW feed and the deletes count their own).
        com.kennyb1201.kbstream.data.simkl.SimklLegMeter.record(
            com.kennyb1201.kbstream.data.simkl.SimklLegMeter.DETAIL_PLAYBACK
        )

        val fresh = runCatchingCancellable { vm.simklRepository.getPlaybackItems() }.getOrNull()
            ?: return emptyList()

        cachedSimklPlayback = fresh
        cachedSimklPlaybackAt = System.currentTimeMillis()
        cachedSimklPlaybackToken = token
        return fresh
    }

    /** Simkl's paused session for this title, if any. */
    suspend fun simkl(
        vm: DetailViewModel,
        id: String,
        type: String,
        tmdbId: Int?
    ): WatchHistoryEntity? {
        if (!vm.simklRepository.isConfigured() || !vm.simklRepository.hasToken()) {
            return null
        }

        val sessions = simklPlaybackItems(vm)

        val normalizedType = type.lowercase()
        val match = sessions.firstOrNull { session ->
            when (normalizedType) {
                "movie" -> {
                    val ids = session.movie?.ids
                    ids != null && (
                        ids.imdb?.equals(id, ignoreCase = true) == true ||
                            (tmdbId != null && ids.tmdb == tmdbId)
                        )
                }
                "series" -> {
                    val ids = session.show?.ids
                    val ep = session.episode
                    if (ids == null || ep == null) {
                        false
                    } else {
                        ep.season != null && ep.episode != null && (
                            ids.imdb?.equals(id, ignoreCase = true) == true ||
                                (tmdbId != null && ids.tmdb == tmdbId)
                            )
                    }
                }
                else -> false
            }
        } ?: return null

        val progress = (match.progress ?: return null)
            .takeIf { it > 0f && it < 100f }
            ?: return null

        val season: Int?
        val episode: Int?
        var episodeTitle: String? = null
        var name: String
        var runtimeMinutes: Int? = null

        if (normalizedType == "movie") {
            season = null
            episode = null
            name = match.movie?.title ?: "movie-$id"
            // Position estimate needs the movie runtime.
            val movieDetail = tmdbId?.let {
                runCatchingCancellable { vm.tmdbRepository.getDetailByTmdbId(it, "movie") }.getOrNull()
            }
            runtimeMinutes = movieDetail?.displayRuntimeMinutes()
        } else {
            season = match.episode?.season
            episode = match.episode?.episode
            episodeTitle = match.episode?.title
            name = match.show?.title ?: "show-$id"
            // Position estimate needs an episode runtime; TMDB episode
            // runtime is often empty for TV, so also try the show-level
            // episode_run_time list.
            val detail = tmdbId?.let {
                runCatchingCancellable { vm.tmdbRepository.getDetailByTmdbId(it, "tv") }.getOrNull()
            }
            runtimeMinutes = detail?.displayRuntimeMinutes()
        }

        val durationMs = runtimeMinutes?.times(60_000L)?.takeIf { it > 0L } ?: 0L
        val positionMs = if (durationMs > 0L) {
            com.kennyb1201.kbstream.data.history.ProgressUnits
                .fractionFromWholePercent(progress)
                ?.value
                ?.let { (durationMs * it).toLong() } ?: 0L
        } else {
            0L
        }

        // Synthetic row: display-only. Keep positionMs even when the runtime
        // estimate is missing (positionMs = 0) ONLY when a duration exists;
        // otherwise the UI would show a bar with no time.
        if (positionMs <= 0L && durationMs <= 0L) {
            return null
        }

        val syntheticId =
            if (normalizedType == "movie") "simkl-playback:$id"
            else "simkl-playback:$id:$season:$episode"

        return WatchHistoryEntity(
            id = syntheticId,
            parentId = id,
            type = normalizedType,
            name = name,
            episodeTitle = episodeTitle?.takeIf { it.isNotBlank() },
            overview = null,
            clearLogo = null,
            backdropUrl = null,
            totalEpisodesInSeason = null,
            poster = null,
            streamUrl = null,
            season = season,
            episode = episode,
            // Same "imdbId:season:episode" convention TMDB-resolved
            // rows use, so the per-episode progress bar binds - and in FILE
            // numbering, like those rows, so the card this row resumes is the
            // one the addons resolve for the episode (see EpisodeScheme).
            episodeStreamId =
                if (normalizedType == "series" && season != null && episode != null) {
                    fileEpisodeStreamId(
                        context = vm.getApplication(),
                        // The root id the add-ons are asked for, which is not
                        // necessarily the id this screen was opened with (see
                        // [DetailViewModel.streamRootId]): the row has to name the
                        // same episode id the season listing and the player file
                        // their ids under, or resuming it would request another
                        // title's streams.
                        rootId = vm.tmdbRepository.streamRootIdFor(
                            id,
                            tmdbId,
                            normalizedType
                        ),
                        tmdbId = tmdbId,
                        season = season,
                        tmdbEpisode = episode
                    )
                } else {
                    null
                },
            positionMs = positionMs,
            durationMs = durationMs,
            updatedAt = System.currentTimeMillis(),
            isCompleted = false,
            completedAt = null
        )
    }

    /**
     * MDBList playback fallback for the Detail screen.
     *
     * Same synthetic-row contract as [simkl]: when local history and the Simkl
     * cloud session have no in-progress position for this title, derive a
     * display-only resume row from the paused MDBList playback session
     * (GET /sync/playback) so Detail shows RESUME + progress for
     * MDBList-tracked progress too.
     */
    suspend fun mdbList(
        vm: DetailViewModel,
        id: String,
        type: String,
        tmdbId: Int?
    ): WatchHistoryEntity? {
        val appContext = vm.getApplication<Application>()

        if (!MdbListClient.isConfigured(appContext)) {
            return null
        }

        val sessions = runCatchingCancellable {
            MdbListClient.getPlaybackSessions(appContext)
        }.getOrDefault(emptyList())

        val normalizedType = type.lowercase()
        val match = sessions.firstOrNull { session ->
            val idMatch =
                session.imdbId?.equals(id, ignoreCase = true) == true ||
                    (tmdbId != null && session.tmdbId == tmdbId)

            when (normalizedType) {
                "movie" -> session.isMovie && idMatch
                "series" -> !session.isMovie &&
                    session.season != null &&
                    session.episode != null &&
                    idMatch
                else -> false
            }
        } ?: return null

        val progress = match.progress
            .takeIf { it > 0.0 && it < 100.0 }
            ?: return null

        val season: Int?
        val episode: Int?
        val name: String
        var runtimeMinutes: Int? = match.runtimeMinutes.takeIf { it > 0 }

        if (normalizedType == "movie") {
            season = null
            episode = null
            name = match.title ?: "movie-$id"
            // Position estimate needs the movie runtime.
            val movieDetail = tmdbId?.let {
                runCatchingCancellable { vm.tmdbRepository.getDetailByTmdbId(it, "movie") }.getOrNull()
            }
            runtimeMinutes = movieDetail?.displayRuntimeMinutes()
                ?: runtimeMinutes
        } else {
            season = match.season
            episode = match.episode
            name = match.title ?: "show-$id"
            // Position estimate needs an episode runtime; TMDB episode
            // runtime is often empty for TV, so also try the show-level
            // episode_run_time list.
            val detail = tmdbId?.let {
                runCatchingCancellable { vm.tmdbRepository.getDetailByTmdbId(it, "tv") }.getOrNull()
            }
            runtimeMinutes = detail?.displayRuntimeMinutes()
                ?: runtimeMinutes
        }

        val durationMs = runtimeMinutes?.times(60_000L)?.takeIf { it > 0L } ?: 0L
        val positionMs = if (durationMs > 0L) {
            com.kennyb1201.kbstream.data.history.ProgressUnits
                .fractionFromWholePercent(progress)
                ?.value
                ?.let { (durationMs * it).toLong() } ?: 0L
        } else {
            0L
        }

        // Synthetic row: display-only. Keep positionMs even when the
        // runtime estimate is missing (positionMs = 0) ONLY when a
        // duration exists; otherwise the UI would show a bar with no time.
        if (positionMs <= 0L && durationMs <= 0L) {
            return null
        }

        val syntheticId =
            if (normalizedType == "movie") "mdblist-playback:$id"
            else "mdblist-playback:$id:$season:$episode"

        return WatchHistoryEntity(
            id = syntheticId,
            parentId = id,
            type = normalizedType,
            name = name,
            episodeTitle = null,
            overview = null,
            clearLogo = null,
            backdropUrl = null,
            totalEpisodesInSeason = null,
            poster = null,
            streamUrl = null,
            season = season,
            episode = episode,
            // Same "imdbId:season:episode" convention TMDB-resolved
            // rows use, so the per-episode progress bar binds - and in FILE
            // numbering, like those rows, so the card this row resumes is the
            // one the addons resolve for the episode (see EpisodeScheme).
            episodeStreamId =
                if (normalizedType == "series" && season != null && episode != null) {
                    fileEpisodeStreamId(
                        context = vm.getApplication(),
                        // The root id the add-ons are asked for, which is not
                        // necessarily the id this screen was opened with (see
                        // [DetailViewModel.streamRootId]): the row has to name the
                        // same episode id the season listing and the player file
                        // their ids under, or resuming it would request another
                        // title's streams.
                        rootId = vm.tmdbRepository.streamRootIdFor(
                            id,
                            tmdbId,
                            normalizedType
                        ),
                        tmdbId = tmdbId,
                        season = season,
                        tmdbEpisode = episode
                    )
                } else {
                    null
                },
            positionMs = positionMs,
            durationMs = durationMs,
            updatedAt = System.currentTimeMillis(),
            isCompleted = false,
            completedAt = null
        )
    }

    /**
     * Trakt playback fallback for the Detail screen (spec C28).
     *
     * The third tracker leg, on exactly the contract of [simkl] and [mdbList]:
     * a paused Trakt session becomes a display-only resume row, so a viewer who
     * only scrobbles to Trakt still gets RESUME + progress here instead of a
     * plain PLAY. Earlier this leg existed only for the Continue Watching rail,
     * which is why Detail showed nothing for Trakt-only progress.
     *
     * Nothing is written, nothing throws, and [ResumeAuthority]'s chooser is
     * untouched - this only gives it a third synthetic row to consider, in the
     * order it already applies.
     */
    suspend fun trakt(
        vm: DetailViewModel,
        id: String,
        type: String,
        tmdbId: Int?
    ): WatchHistoryEntity? {
        val trakt = vm.traktRepository
        if (!runCatching { trakt.isConfigured() && trakt.hasToken() }.getOrDefault(false)) {
            return null
        }

        val sessions = runCatchingCancellable { trakt.playbackSessions() }
            .getOrDefault(emptyList())

        val normalizedType = type.lowercase()
        val match = sessions.firstOrNull { session ->
            val idMatch =
                session.imdbId?.equals(id, ignoreCase = true) == true ||
                    (tmdbId != null && session.tmdbId == tmdbId)
            when (normalizedType) {
                "movie" -> session.isMovie && idMatch
                "series" -> !session.isMovie &&
                    session.season != null &&
                    session.episode != null &&
                    idMatch
                else -> false
            }
        } ?: return null

        val progress = match.progressPercent
            .takeIf { it > 0.0 && it < 100.0 }
            ?: return null

        val season: Int?
        val episode: Int?
        val name: String
        var runtimeMinutes: Int? = null

        if (normalizedType == "movie") {
            season = null
            episode = null
            name = match.title ?: "movie-$id"
            runtimeMinutes = tmdbId?.let {
                runCatchingCancellable {
                    vm.tmdbRepository.getDetailByTmdbId(it, "movie")
                }.getOrNull()?.displayRuntimeMinutes()
            }
        } else {
            season = match.season
            episode = match.episode
            name = match.title ?: "show-$id"
            runtimeMinutes = tmdbId?.let {
                runCatchingCancellable {
                    vm.tmdbRepository.getDetailByTmdbId(it, "tv")
                }.getOrNull()?.displayRuntimeMinutes()
            }
        }

        val durationMs = runtimeMinutes?.times(60_000L)?.takeIf { it > 0L } ?: 0L
        val positionMs = if (durationMs > 0L) {
            com.kennyb1201.kbstream.data.history.ProgressUnits
                .fractionFromWholePercent(progress)
                ?.value
                ?.let { (durationMs * it).toLong() } ?: 0L
        } else {
            0L
        }

        // A bar with no time reads as a bug; see the two legs above.
        if (positionMs <= 0L && durationMs <= 0L) return null

        val syntheticId =
            if (normalizedType == "movie") "trakt-playback:$id"
            else "trakt-playback:$id:$season:$episode"

        return WatchHistoryEntity(
            id = syntheticId,
            parentId = id,
            type = normalizedType,
            name = name,
            episodeTitle = match.episodeTitle?.takeIf { it.isNotBlank() },
            overview = null,
            clearLogo = null,
            backdropUrl = null,
            totalEpisodesInSeason = null,
            poster = null,
            streamUrl = null,
            season = season,
            episode = episode,
            // FILE numbering, like the other two legs: the card this row
            // resumes has to be the episode id the add-ons resolve.
            episodeStreamId =
                if (normalizedType == "series" && season != null && episode != null) {
                    fileEpisodeStreamId(
                        context = vm.getApplication(),
                        rootId = vm.tmdbRepository.streamRootIdFor(
                            id,
                            tmdbId,
                            normalizedType
                        ),
                        tmdbId = tmdbId,
                        season = season,
                        tmdbEpisode = episode
                    )
                } else {
                    null
                },
            positionMs = positionMs,
            durationMs = durationMs,
            updatedAt = System.currentTimeMillis(),
            isCompleted = false,
            completedAt = null
        )
    }
}
