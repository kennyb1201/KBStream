package com.kennyb1201.kbstream.data.anime

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.library.TasteRatingSubmission
import com.kennyb1201.kbstream.data.library.TasteRatingTracker

/**
 * The player-facing AniList write: one call per completed episode, and one per
 * rating or status change (spec 2026-11-13 phase 2, F3/F5).
 *
 * THE TERMS GATE — OWNER DECISION PENDING (spec 2026-12-16, F7). AniList's terms
 * prohibit API use "within competing, non-complementary services of the same
 * nature ... including ... anime and manga list or tracker services". KBStream
 * is a player mirroring progress the viewer already made locally INTO AniList,
 * which is complementary to a list service rather than competing. That reading
 * is NOT the recorded decision: docs/release_checks.md F7 must carry the date,
 * terms URL, conclusion and either AniList's written answer or Kenny's explicit
 * acceptance of revocation risk before public release with writes enabled. The
 * code comment and the checklist must agree, so this stays pending until that
 * record line is filled.
 *
 * Fallback switch: [ANILIST_WRITES_ENABLED] in AniListRatingWrites.kt. Set it
 * false for the read-only fallback (public/private list reads and scores still
 * work; no progress/rating writes or progress removals are queued).
 *
 * It exists so the three engines say "this episode finished" in exactly one way,
 * and every rule about WHEN an AniList write may happen lives here:
 *
 *  - no session, no call - the leg is gated on the connection, never on a
 *    setting, and never queues anything while disconnected;
 *  - no AniList id, no call - a title the ID hub cannot place is simply not
 *    written, silently (the other trackers are unaffected, nothing is shown);
 *  - the session's profile must still be the active one - the same TOCTOU guard
 *    Simkl, Trakt, MDBList and Kitsu use, because the token is the ACTIVE
 *    profile's;
 *  - once per episode per process - a completion can be reported by two paths,
 *    and AniList's progress is an authoritative count, so a duplicate is
 *    harmless but pointless. Since the write is QUEUED (below), that is the
 *    queue's coalescing rule rather than a set held here: two reports of the
 *    same episode supersede each other into one entry, and a newer episode
 *    supersedes a still-pending older one;
 *  - only for a series episode: AniList's progress is episodes watched, and a
 *    film has no count to send.
 *
 * THE WRITE IS QUEUED, NOT SENT (spec 2026-11-28, F2). It still mirrors what the
 * viewer did locally, and the local write has still already succeeded - there is
 * still no toast, no banner and no snackbar, and a failure here is still
 * invisible to the viewer. What changed is only WHOSE job the retry is: a failed
 * send is retried by [TasteRatingSubmission] under the rating leg's rules
 * (five attempts, 1/5/30/120/720-minute backoff, a 429 park that spends no
 * attempt, a revoked grant that closes the leg) instead of being dropped after
 * one attempt. A network blip at the moment an episode ends therefore no longer
 * loses the write: the entry waits in TasteRatingQueue until the next drain.
 */
internal object AniListWrites {

    private const val TAG = "AniListWrites"

    /** Test hook: forgets the library's cached session state. */
    internal fun resetForTest() {
        AniListLibrary.resetForTest()
    }

    /**
     * An episode finished: ENQUEUE the authoritative count (spec 2026-11-28,
     * F2). The queue's drain sends it, and its first attempt is the first send -
     * so this call costs the player one SharedPreferences write and a scheduling
     * hop, never a network round trip.
     *
     * [episode] is the count, not an increment (AniList's `progress` is "episodes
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
    ): AniListWriteOutcome? {
        if (!ANILIST_WRITES_ENABLED) return null
        val episodeNumber = episode?.takeIf { it > 0 } ?: return null
        if (!connected(context)) return null
        if (sessionProfileId != null && !sessionStillActive(context, sessionProfileId)) return null

        val identity = identityFor(showTitle, season) ?: return null
        val mediaId = identity.anilistId ?: return null
        return try {
            val entryTotal = AnimeSeasonRules.entryTotal(identity.episodes, totalEpisodes)
            TasteRatingSubmission.submitProgress(
                context = context,
                tracker = TasteRatingTracker.ANILIST,
                keys = listOf("anilist:$mediaId"),
                title = showTitle?.trim().orEmpty(),
                progress = episodeNumber,
                totalEpisodes = entryTotal,
                season = season,
                remoteId = mediaId.toString(),
                entryTotal = entryTotal
            )
            // Nothing has been SENT yet, so there is no outcome to report - the
            // drain records what happens to the entry.
            null
        } catch (error: Exception) {
            // A failed enqueue must never fail the player's completion path.
            Log.w(TAG, "AniList progress enqueue failed: ${error.javaClass.simpleName}")
            null
        }
    }

    /**
     * Explicit unmark: lower progress to [remainingProgress], or remove the
     * entry when it reaches 0. Queued through the same queue as marks.
     */
    suspend fun markProgressRemoved(
        // Flag: see ANILIST_WRITES_ENABLED (read-only fallback).

        context: Context,
        showTitle: String?,
        season: Int,
        remainingProgress: Int,
        totalEpisodes: Int? = null,
        sessionProfileId: String? = null
    ): Boolean {
        if (!ANILIST_WRITES_ENABLED) return false
        if (!connected(context)) return false
        if (sessionProfileId != null && !sessionStillActive(context, sessionProfileId)) return false
        val identity = identityFor(showTitle, season) ?: return false
        val mediaId = identity.anilistId ?: return false
        return try {
            val entryTotal = AnimeSeasonRules.entryTotal(identity.episodes, totalEpisodes)
            TasteRatingSubmission.submitProgress(
                context = context,
                tracker = TasteRatingTracker.ANILIST,
                keys = listOf("anilist:$mediaId"),
                title = showTitle?.trim().orEmpty(),
                progress = remainingProgress.coerceAtLeast(0),
                totalEpisodes = entryTotal,
                season = season,
                remoteId = mediaId.toString(),
                entryTotal = entryTotal,
                explicitUnmark = true
            )
        } catch (error: Exception) {
            Log.w(TAG, "AniList unmark enqueue failed: ${error.javaClass.simpleName}")
            false
        }
    }

    /** True when this profile holds an AniList session that may write. */
    fun connected(context: Context): Boolean =
        AniListAuth.connectionState(context) == AniListConnectionState.Connected

    /**
     * The show's AniList id from the ID hub (phase 1), which resolves once per
     * title per process. A hub failure is "no id" and nothing else.
     */
    private suspend fun identityFor(showTitle: String?, season: Int): AnimeIdentity? {
        val title = showTitle?.trim().orEmpty()
        if (title.isEmpty()) return null
        return runCatching { AnimeIdHub.resolve(title, season = season) }
            .getOrNull()
    }

    private fun sessionStillActive(context: Context, sessionProfileId: String): Boolean =
        com.kennyb1201.kbstream.data.history.PlaybackHistoryWriter
            .sessionStillActive(context, sessionProfileId)

    private fun note(mediaId: Int, what: String, outcome: AniListWriteOutcome) {
        when (outcome) {
            is AniListWriteOutcome.Success -> Log.d(TAG, "AniList $what ok for $mediaId")
            is AniListWriteOutcome.NeedsReconnect ->
                Log.w(TAG, "AniList $what stopped: reconnect needed")
            is AniListWriteOutcome.EntryGone ->
                Log.i(TAG, "AniList $what: entry gone, will re-resolve")
            is AniListWriteOutcome.RateLimited ->
                Log.i(TAG, "AniList $what parked until ${outcome.parkedUntilMs}")
            is AniListWriteOutcome.Failed ->
                Log.w(TAG, "AniList $what failed: ${outcome.reason}")
        }
    }
}
