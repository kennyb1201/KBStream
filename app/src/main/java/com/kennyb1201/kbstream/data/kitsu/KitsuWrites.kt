package com.kennyb1201.kbstream.data.kitsu

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.anime.AnimeIdHub
import com.kennyb1201.kbstream.data.anime.AnimeIdentity
import com.kennyb1201.kbstream.data.anime.AnimeSeasonRules
import com.kennyb1201.kbstream.data.library.TasteRatingSubmission
import com.kennyb1201.kbstream.data.library.TasteRatingTracker

/**
 * The player-facing Kitsu write: one call per completed episode, and one per
 * rating (spec 2026-11-13 phase 2, F4/F5).
 *
 * It exists so the three engines say "this episode finished" in exactly one way
 * and every rule about WHEN a Kitsu write may happen lives here:
 *
 *  - no session, no call - a Kitsu leg is gated on the connection, never on a
 *    setting, and never queues anything while disconnected;
 *  - no Kitsu id, no call - a title the ID hub cannot place is simply not
 *    written, silently (the other trackers are unaffected);
 *  - the session's profile must still be the active one - the same TOCTOU guard
 *    Simkl, Trakt and MDBList use, because the token is the ACTIVE profile's;
 *  - once per episode per process - a completion can be reported by two paths
 *    (the end of playback and the advance write), and Kitsu's progress is an
 *    authoritative count, so a duplicate call is harmless but pointless. Since
 *    the write is QUEUED (below), that is the queue's coalescing rule rather
 *    than a set held here: two reports of the same episode supersede each other
 *    into one entry, and a newer episode supersedes a still-pending older one;
 *  - only for series with an episode number: Kitsu's progress is episodes
 *    watched, and a movie has no count to send.
 *
 * THE WRITE IS QUEUED, NOT SENT (spec 2026-11-28, F2). It still mirrors what the
 * viewer did locally, and the local write has still already succeeded - there is
 * still no toast, no banner and no snackbar, and a failure here is still
 * invisible to the viewer. What changed is only WHOSE job the retry is: a failed
 * send is retried by TasteRatingSubmission under the rating leg's rules (five
 * attempts, 1/5/30/120/720-minute backoff, a 429 park that spends no attempt, a
 * revoked grant that closes the leg) instead of being dropped after one attempt.
 * A network blip at the moment an episode ends therefore no longer loses the
 * write: the entry waits in TasteRatingQueue until the next drain.
 */
internal object KitsuWrites {

    private const val TAG = "KitsuWrites"

    /**
     * An episode finished: ENQUEUE the authoritative count (spec 2026-11-28,
     * F2). The queue's drain sends it, and its first attempt is the first send -
     * so this call costs the player one SharedPreferences write and a scheduling
     * hop, never a network round trip.
     *
     * [episode] is the count, not an increment (Kitsu's `progress` is "episodes
     * watched"), and [totalEpisodes] decides whether this completion finishes the
     * title. Both null-safe: no episode number means nothing to queue.
     *
     * Every gate above stays where it is, including the id: a title the ID hub
     * cannot place queues nothing, exactly as it wrote nothing before.
     */
    suspend fun markEpisodeWatched(
        context: Context,
        showTitle: String?,
        episode: Int?,
        totalEpisodes: Int? = null,
        sessionProfileId: String? = null,
        season: Int = 1
    ): KitsuWriteOutcome? {
        val episodeNumber = episode?.takeIf { it > 0 } ?: return null
        if (!connected(context)) return null
        if (sessionProfileId != null && !sessionStillActive(context, sessionProfileId)) return null

        val identity = identityFor(showTitle, season) ?: return null
        val kitsuId = identity.kitsuId?.takeIf { it.isNotBlank() } ?: return null
        return try {
            val entryTotal = AnimeSeasonRules.entryTotal(identity.episodes, totalEpisodes)
            TasteRatingSubmission.submitProgress(
                context = context,
                tracker = TasteRatingTracker.KITSU,
                keys = listOf("kitsu:$kitsuId"),
                title = showTitle?.trim().orEmpty(),
                progress = episodeNumber,
                totalEpisodes = entryTotal,
                season = season,
                remoteId = kitsuId,
                entryTotal = entryTotal
            )
            // Nothing has been SENT yet, so there is no outcome to report - the
            // drain records what happens to the entry.
            null
        } catch (error: Exception) {
            // A failed enqueue must never fail the player's completion path.
            Log.w(TAG, "Kitsu progress enqueue failed: ${error.javaClass.simpleName}")
            null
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
        val kitsuId = identity.kitsuId?.takeIf { it.isNotBlank() } ?: return false
        return try {
            val entryTotal = AnimeSeasonRules.entryTotal(identity.episodes, totalEpisodes)
            TasteRatingSubmission.submitProgress(
                context = context,
                tracker = TasteRatingTracker.KITSU,
                keys = listOf("kitsu:$kitsuId"),
                title = showTitle?.trim().orEmpty(),
                progress = remainingProgress.coerceAtLeast(0),
                totalEpisodes = entryTotal,
                season = season,
                remoteId = kitsuId,
                entryTotal = entryTotal,
                explicitUnmark = true
            )
        } catch (error: Exception) {
            Log.w(TAG, "Kitsu unmark enqueue failed: ${error.javaClass.simpleName}")
            false
        }
    }

    /** True when this profile holds a Kitsu session that may write. */
    fun connected(context: Context): Boolean =
        KitsuAuth.connectionState(context) == KitsuConnectionState.Connected

    /**
     * The show's Kitsu id from the ID hub (phase 1), which resolves once per
     * title per process. A hub failure is "no id" and nothing else.
     */
    private suspend fun identityFor(showTitle: String?, season: Int): AnimeIdentity? {
        val title = showTitle?.trim().orEmpty()
        if (title.isEmpty()) return null
        return runCatching { AnimeIdHub.resolve(title, season = season) }.getOrNull()
    }

    private fun sessionStillActive(context: Context, sessionProfileId: String): Boolean =
        com.kennyb1201.kbstream.data.history.PlaybackHistoryWriter
            .sessionStillActive(context, sessionProfileId)

    private fun note(kitsuId: String, what: String, outcome: KitsuWriteOutcome) {
        when (outcome) {
            is KitsuWriteOutcome.Success -> Log.d(TAG, "Kitsu $what ok for $kitsuId")
            is KitsuWriteOutcome.NeedsReconnect ->
                Log.w(TAG, "Kitsu $what stopped: reconnect needed")
            is KitsuWriteOutcome.EntryGone,
            is KitsuWriteOutcome.NotTracked ->
                Log.i(TAG, "Kitsu $what: entry gone, will re-create")
            is KitsuWriteOutcome.RateLimited ->
                Log.i(TAG, "Kitsu $what parked until ${outcome.parkedUntilMs}")
            is KitsuWriteOutcome.Failed ->
                Log.w(TAG, "Kitsu $what failed: ${outcome.reason}")
        }
    }
}
