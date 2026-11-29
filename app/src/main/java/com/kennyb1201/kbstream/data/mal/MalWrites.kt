package com.kennyb1201.kbstream.data.mal

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.anime.AnimeIdHub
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
        sessionProfileId: String? = null
    ) {
        val episodeNumber = episode?.takeIf { it > 0 } ?: return
        if (!connected(context)) return
        if (sessionProfileId != null && !sessionStillActive(context, sessionProfileId)) return

        val malId = malIdFor(showTitle) ?: return
        try {
            TasteRatingSubmission.submitProgress(
                context = context,
                tracker = TasteRatingTracker.MAL,
                // The show's own id, in this leg's namespace: coalescing is per
                // title, and this is the one identity the hub has already proved.
                keys = listOf("mal:$malId"),
                // Non-blank by construction: `malIdFor` refused a blank one.
                title = showTitle?.trim().orEmpty(),
                progress = episodeNumber,
                totalEpisodes = totalEpisodes
            )
        } catch (error: Exception) {
            // A failed enqueue must never fail the player's completion path.
            Log.w(TAG, "MAL progress enqueue failed: ${error.javaClass.simpleName}")
        }
    }

    /**
     * A title status change, by KBStream's own spelling (see
     * [MalWriteRules.statusFor]). A status MAL does not have answers null from
     * the rule and sends nothing.
     */
    suspend fun setStatus(
        context: Context,
        showTitle: String?,
        appStatus: String
    ): MalWriteResult? {
        if (!connected(context)) return null
        val malId = malIdFor(showTitle) ?: return null
        val status = MalWriteRules.statusFor(appStatus) ?: return null
        return try {
            MalApiClient.updateListStatus(
                context = context,
                malId = malId,
                params = mapOf("status" to status)
            ).also { result -> note(malId, "status $appStatus", result) }
        } catch (error: Exception) {
            Log.w(TAG, "MAL status write failed: ${error.javaClass.simpleName}")
            null
        }
    }

    /**
     * Taking a title off the list. MAL's DELETE is the only write that removes an
     * entry (a `score=0` PATCH just clears the score), so this is its own call.
     */
    suspend fun removeFromList(
        context: Context,
        showTitle: String?
    ): MalWriteResult? {
        if (!connected(context)) return null
        val malId = malIdFor(showTitle) ?: return null
        return try {
            MalApiClient.deleteListStatus(context, malId)
                .also { result -> note(malId, "removal", result) }
        } catch (error: Exception) {
            Log.w(TAG, "MAL removal failed: ${error.javaClass.simpleName}")
            null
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
    private suspend fun malIdFor(showTitle: String?): Int? {
        val title = showTitle?.trim().orEmpty()
        if (title.isEmpty()) return null
        return runCatching { AnimeIdHub.resolve(title).malId }
            .getOrNull()
            ?.takeIf { it > 0 }
    }

    private fun sessionStillActive(context: Context, sessionProfileId: String): Boolean =
        com.kennyb1201.kbstream.data.history.PlaybackHistoryWriter
            .sessionStillActive(context, sessionProfileId)

    private fun note(malId: Int, what: String, result: MalWriteResult) {
        when (result) {
            is MalWriteResult.Written ->
                Log.d(TAG, "MAL $what ok for $malId (${result.method})")
            is MalWriteResult.Failed ->
                Log.w(TAG, "MAL $what failed for $malId: ${result.statusCode} ${result.reason}")
            is MalWriteResult.Skipped ->
                Log.i(TAG, "MAL $what skipped for $malId: ${result.reason}")
        }
    }
}
