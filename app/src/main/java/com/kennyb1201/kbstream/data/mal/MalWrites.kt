package com.kennyb1201.kbstream.data.mal

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.anime.AnimeIdHub
import com.kennyb1201.kbstream.data.anime.AnimeIdentity
import com.kennyb1201.kbstream.data.anime.AnimeSeasonRules
import com.kennyb1201.kbstream.data.library.TasteRatingSubmission
import com.kennyb1201.kbstream.data.library.TasteRatingTracker

/**
 * The player-facing MAL write: one call per completed episode, and one per status
 * change (spec 2026-11-29, F1 - the F3 write leg of the MAL integration).
 *
 * It exists so the three engines say "this episode finished" in exactly one way,
 * and every rule about WHEN a MAL write may happen lives here - the same shape as
 * [com.kennyb1201.kbstream.data.anime.AniListWrites] and
 * [com.kennyb1201.kbstream.data.kitsu.KitsuWrites]:
 *
 *  - no session, no call - gated on the connection, never on a setting, and
 *    nothing is queued while disconnected;
 *  - no MAL id, no call - a title the ID hub cannot place is simply not written,
 *    silently, and the other trackers are unaffected;
 *  - the session's profile must still be the active one - the same TOCTOU guard
 *    Simkl, Trakt, MDBList, Kitsu and AniList use, because the token is the
 *    ACTIVE profile's;
 *  - only for a series episode - MAL's progress is episodes watched, and a film
 *    has no count to send;
 *  - a failure here never fails the player's completion path.
 *
 * THE PROGRESS WRITE IS QUEUED, NOT SENT (spec 2026-11-28, F2, extended to MAL
 * here). A network blip at the moment an episode ends used to lose the write; the
 * entry now waits in TasteRatingQueue and is retried under the leg's rules (five
 * attempts, 1/5/30/120/720-minute backoff, a 429 park that spends no attempt, a
 * revoked grant that closes the leg). The queue's coalescing owns
 * once-per-episode: two reports of the same episode supersede into one entry, and
 * a newer episode supersedes a still-pending older one.
 *
 * There is deliberately no `rate` here. `AniListWrites.rate` and
 * `KitsuWrites.rate` exist but have no callers - the wired rating path is the
 * queue ([MalRatingWrites]) - and copying a dead wrapper would copy the wart.
 */
internal object MalWrites {

    private const val TAG = "MalWrites"

    /**
     * An episode finished: ENQUEUE the authoritative count. The queue's drain
     * sends it, so this call costs the player one SharedPreferences write and a
     * scheduling hop, never a network round trip.
     *
     * [episode] is the count, not an increment (MAL's `num_watched_episodes` is
     * "episodes watched"), and [totalEpisodes] decides whether this completion
     * finishes the title. Both null-safe: no episode number means nothing to
     * queue.
     */
    suspend fun markEpisodeWatched(
        context: Context,
        showTitle: String?,
        episode: Int?,
        totalEpisodes: Int? = null,
        sessionProfileId: String? = null,
        season: Int = 1
    ) {
        val episodeNumber = episode?.takeIf { it > 0 } ?: return
        if (!connected(context)) return
        if (sessionProfileId != null && !sessionStillActive(context, sessionProfileId)) return

        val identity = identityFor(showTitle, season) ?: return
        val malId = identity.malId ?: return
        try {
            val entryTotal = AnimeSeasonRules.entryTotal(identity.episodes, totalEpisodes)
            TasteRatingSubmission.submitProgress(
                context = context,
                tracker = TasteRatingTracker.MAL,
                keys = listOf("mal:$malId"),
                title = showTitle?.trim().orEmpty(),
                progress = episodeNumber,
                totalEpisodes = entryTotal,
                season = season,
                remoteId = malId.toString(),
                entryTotal = entryTotal
            )
        } catch (error: Exception) {
            Log.w(TAG, "MAL progress enqueue failed: ${error.javaClass.simpleName}")
        }
    }

    /** Explicit unmark: lower progress to [remainingProgress], or remove at 0. */
    suspend fun markProgressRemoved(
        context: Context,
        showTitle: String?,
        season: Int,
        remainingProgress: Int,
        totalEpisodes: Int? = null,
        sessionProfileId: String? = null
    ): Boolean {
        if (!connected(context)) return false
        if (sessionProfileId != null && !sessionStillActive(context, sessionProfileId)) return false
        val identity = identityFor(showTitle, season) ?: return false
        val malId = identity.malId ?: return false
        return try {
            val entryTotal = AnimeSeasonRules.entryTotal(identity.episodes, totalEpisodes)
            TasteRatingSubmission.submitProgress(
                context = context,
                tracker = TasteRatingTracker.MAL,
                keys = listOf("mal:$malId"),
                title = showTitle?.trim().orEmpty(),
                progress = remainingProgress.coerceAtLeast(0),
                totalEpisodes = entryTotal,
                season = season,
                remoteId = malId.toString(),
                entryTotal = entryTotal,
                explicitUnmark = true
            )
        } catch (error: Exception) {
            Log.w(TAG, "MAL unmark enqueue failed: ${error.javaClass.simpleName}")
            false
        }
    }

    /** True when this profile holds a MAL session that may write. */
    fun connected(context: Context): Boolean =
        MalAuth.connectionState(context) == MalConnectionState.Connected

    /**
     * The show's MAL id from the ID hub, which resolves MAL-first (MAL API, then
     * AniList's `idMal`, then Kitsu mappings, then Jikan) once per title per
     * process. A hub failure is "no id" and nothing else.
     */
    private suspend fun identityFor(showTitle: String?, season: Int): AnimeIdentity? {
        val title = showTitle?.trim().orEmpty()
        if (title.isEmpty()) return null
        return runCatching { AnimeIdHub.resolve(title, season = season) }.getOrNull()
    }

    private fun sessionStillActive(context: Context, sessionProfileId: String): Boolean =
        com.kennyb1201.kbstream.data.history.PlaybackHistoryWriter
            .sessionStillActive(context, sessionProfileId)
}
