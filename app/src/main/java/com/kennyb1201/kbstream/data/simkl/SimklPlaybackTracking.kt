package com.kennyb1201.kbstream.data.simkl

import android.util.Log
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/*
 * Playback-side Simkl tracking for [SimklRepository]:
 *
 *  - [SimklRepository.deletePlaybackSessionImpl] etc: delete the paused
 *    playback sessions behind the Continue Watching feed, so a title that
 *    was marked watched / removed stops coming back from /sync/playback.
 *  - [SimklRepository.scrobbleImpl]: live POST /scrobble/start|pause|stop.
 *
 * These live outside SimklRepository.kt only to keep that file readable.
 * The repository keeps same-named members that delegate here, so callers
 * are unchanged. Every entry point logs and returns false/0 instead of
 * throwing, so playback is never blocked by tracking failures.
 */

/**
 * HTTP codes that mean "there is no such playback session", i.e. the stop
 * succeeded in effect: Simkl returns 409 when the session was already ended
 * (the body repeats the session it dropped) and 404 when it never had one.
 * Anything else — 400 in particular — is a real failure and is left to log.
 */
private val TERMINAL_STOP_CODES = setOf(404, 409)

/*
 * Outbound "Remove from Continue Watching" for Simkl-backed cards:
 * deletes the paused playback session (the progress record behind the
 * Continue Watching feed) so the title stops coming back from the
 * remote feed even though watch history is stored separately. Used
 * together with the history removals in SimklHistoryWrites.kt.
 */
suspend fun SimklRepository.deletePlaybackSessionImpl(
    playbackId: Int?,
    leg: String = SimklLegMeter.DELETES
): Boolean {

    if (
        !isConfigured() ||
        !hasToken() ||
        playbackId == null ||
        playbackId <= 0
    ) {
        Log.i(
            "SIMKL_REPO",
            "deletePlaybackSession skipped: " +
                "no valid playback id=$playbackId"
        )
        return false
    }

    return try {
        // F0 (spec 2026-11-30): the one place a session DELETE is issued. The
        // CW feed passes its own leg, so the feed's deletes and everyone else's
        // are separable in the paste without double counting either.
        SimklLegMeter.record(leg)

        val response = api.deletePlaybackSession(
            id = playbackId,
            authorization = trackedAuthHeader()
        )

        val alreadyGone =
            response.code() == 404

        if (!response.isSuccessful && !alreadyGone) {
            val errorText = try {
                response.errorBody()?.string()
            } catch (e: Exception) {
                "unreadable: ${e.message}"
            }
            Log.e(
                "SIMKL_REPO",
                "deletePlaybackSession failed " +
                    "code=${response.code()} body=$errorText"
            )
        } else {
            // Drop the Continue Watching snapshot so the next rail
            // refresh sees the updated remote state instead of
            // resurrecting the deleted session from the stale copy.
            // 404 means the session is already gone (204 is the
            // success code) - count it as removed so a stale snapshot
            // can't keep a ghost card around until its disk TTL ends.
            clearContinueWatchingCache()

            Log.i(
                "SIMKL_REPO",
                "deletePlaybackSession ok id=$playbackId" +
                    if (alreadyGone) " (already gone)" else ""
            )
        }

        response.isSuccessful || alreadyGone
    } catch (e: Exception) {
        Log.e(
            "SIMKL_REPO",
            "deletePlaybackSession error: ${e.message}",
            e
        )
        false
    }
}

/**
 * One playback-session delete the parked read leg could not run (F1).
 *
 * Carries everything the delete needs to be repeated later WITHOUT the call
 * site's arguments - which parent, which episode scope, and (for the watched
 * sweep) the progress threshold - because the mark-watched that recorded it has
 * long returned by the time the replay runs. [kind] separates the two deletes:
 * [Kind.PARENT] is the Continue-Watching card delete (a whole parent, optionally
 * narrowed to some episodes) and [Kind.WATCHED] is the post-completion sweep,
 * which also filters by progress.
 */
internal data class PendingPlaybackDelete(
    val parentId: String,
    val tmdbId: Int? = null,
    val title: String? = null,
    val seasonsEpisodes: Set<Pair<Int, Int>>? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val episodes: List<Int>? = null,
    val minProgress: Float = 95f,
    val kind: Kind = Kind.WATCHED,
    val accountKey: String = ""
) {
    enum class Kind { PARENT, WATCHED }

    companion object {
        fun forParent(
            parentId: String,
            tmdbId: Int? = null,
            title: String? = null,
            seasonsEpisodes: Set<Pair<Int, Int>>? = null
        ) = PendingPlaybackDelete(
            parentId = parentId,
            tmdbId = tmdbId,
            title = title,
            seasonsEpisodes = seasonsEpisodes,
            kind = Kind.PARENT
        )

        fun forWatched(
            parentId: String,
            tmdbId: Int? = null,
            season: Int? = null,
            episode: Int? = null,
            episodes: List<Int>? = null,
            minProgress: Float = 95f
        ) = PendingPlaybackDelete(
            parentId = parentId,
            tmdbId = tmdbId,
            season = season,
            episode = episode,
            episodes = episodes,
            minProgress = minProgress,
            kind = Kind.WATCHED
        )
    }
}

/**
 * The pending deletes as one prefs string (F3, 2026-11-19).
 *
 * They became persistent with the read park: a spent daily quota parks for the
 * header's ~16 hours, and a delete recorded in hour 1 of that park has to still
 * replay when it lifts, across the update/force-stop/reboot in between. Written
 * only on record and forget - never per read. JSON rather than a Room table: it
 * is one small bounded list, and a table would owe a migration for it.
 */
internal fun encodePendingPlaybackDeletes(deletes: Collection<PendingPlaybackDelete>): String {
    val array = org.json.JSONArray()
    for (delete in deletes) {
        val row = org.json.JSONObject()
        row.put("parentId", delete.parentId)
        delete.tmdbId?.let { row.put("tmdbId", it) }
        delete.title?.let { row.put("title", it) }
        delete.seasonsEpisodes?.let { pairs ->
            row.put(
                "seasonsEpisodes",
                org.json.JSONArray(pairs.map { (season, episode) -> "$season:$episode" })
            )
        }
        delete.season?.let { row.put("season", it) }
        delete.episode?.let { row.put("episode", it) }
        delete.episodes?.let { row.put("episodes", org.json.JSONArray(it)) }
        row.put("minProgress", delete.minProgress.toDouble())
        row.put("kind", delete.kind.name)
        row.put("accountKey", delete.accountKey)
        array.put(row)
    }
    return array.toString()
}

/**
 * The pending deletes back, skipping anything unreadable.
 *
 * A record that cannot be addressed (no parent id) or a blob this build cannot
 * parse costs the record, never the app: the worst case is today's behaviour -
 * the session lingers until that title is marked again.
 */
internal fun decodePendingPlaybackDeletes(raw: String?): List<PendingPlaybackDelete> {
    if (raw.isNullOrBlank()) return emptyList()

    val parsed = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return emptyList()
    val deletes = ArrayList<PendingPlaybackDelete>(parsed.length())

    for (index in 0 until parsed.length()) {
        val row = parsed.optJSONObject(index) ?: continue
        val parentId = row.optString("parentId").takeIf { it.isNotBlank() } ?: continue

        val seasonsRaw = row.optJSONArray("seasonsEpisodes")
        val seasonsEpisodes =
            seasonsRaw?.let { pairs ->
                buildSet {
                    for (pairIndex in 0 until pairs.length()) {
                        val parts = pairs.optString(pairIndex).split(":")
                        if (parts.size != 2) continue
                        val season = parts[0].toIntOrNull() ?: continue
                        val episode = parts[1].toIntOrNull() ?: continue
                        add(season to episode)
                    }
                }
            }

        val episodesRaw = row.optJSONArray("episodes")
        val episodes =
            episodesRaw?.let { list ->
                (0 until list.length()).mapNotNull { episodeIndex ->
                    list.optInt(episodeIndex, -1).takeIf { it >= 0 }
                }
            }

        deletes += PendingPlaybackDelete(
            parentId = parentId,
            tmdbId = if (row.has("tmdbId")) row.optInt("tmdbId") else null,
            title = if (row.has("title")) row.optString("title") else null,
            seasonsEpisodes = seasonsEpisodes,
            season = if (row.has("season")) row.optInt("season") else null,
            episode = if (row.has("episode")) row.optInt("episode") else null,
            episodes = episodes,
            minProgress = row.optDouble("minProgress", 95.0).toFloat(),
            kind =
                if (row.optString("kind") == PendingPlaybackDelete.Kind.PARENT.name) {
                    PendingPlaybackDelete.Kind.PARENT
                } else {
                    PendingPlaybackDelete.Kind.WATCHED
                },
            accountKey = row.optString("accountKey")
        )
    }

    return deletes
}

/**
 * Replays the deletes recorded while the read leg was parked (F1).
 *
 * Called from `getPlaybackItemsImpl` - the one place a SUCCESSFUL session fetch
 * happens - which makes "the first successful fetch after the park lifts" the
 * replay trigger without a timer: the fetch that finally gets through is the
 * same call that carries the list the delete needs. That list is the one just
 * read, never a pre-park copy, so a session the viewer reopened in the meantime
 * is judged on its CURRENT progress, and one already gone server-side is simply
 * absent.
 *
 * Returns the ids it deleted, so the caller can drop them from its own answer
 * (the fetch that replayed them would otherwise hand a just-deleted paused
 * session to Continue Watching for one more build). An entry whose delete
 * FAILED is kept for the next fetch; one whose parent no longer parses is
 * dropped, because it can never be addressed.
 */
internal suspend fun SimklRepository.replayPendingPlaybackDeletes(
    sessions: List<SimklPlaybackItem>
): Set<Int> {
    val pending = pendingPlaybackDeleteSnapshot()
    if (pending.isEmpty()) return emptySet()

    val removed = LinkedHashSet<Int>()
    val applied = ArrayList<PendingPlaybackDelete>(pending.size)

    val currentAccount = playbackAccountKeyForQueue()
    for (delete in pending) {
        if (!com.kennyb1201.kbstream.data.trackers.TrackerQueueAccountRules.fenceAllows(
                delete.accountKey, currentAccount
            )
        ) {
            // Another account's delete stays parked, untouched.
            continue
        }
        val ref = parsePlaybackIds(delete.parentId, delete.tmdbId)
        if (ref == null) {
            applied += delete
            continue
        }

        var allDeleted = true
        for (item in sessions) {
            if (!pendingDeleteMatches(item, ref, delete)) continue
            val sessionId = item.id
            if (sessionId == null) {
                // A session with no id cannot be DELETE'd; it is not one this
                // replay can act on, and it is not the record's fault.
                continue
            }
            if (deletePlaybackSessionImpl(sessionId)) {
                removed += sessionId
            } else {
                allDeleted = false
            }
        }
        if (allDeleted) applied += delete
    }

    forgetPendingPlaybackDeletes(applied)

    if (removed.isNotEmpty()) {
        Log.i(
            "SIMKL_REPO",
            "replayed ${pending.size} parked playback delete(s): removed=${removed.size}"
        )
    }

    return removed
}

/** Whether one open session is what [delete] was recorded to remove. */
private fun pendingDeleteMatches(
    item: SimklPlaybackItem,
    ref: SimklPlaybackIdsRef,
    delete: PendingPlaybackDelete
): Boolean {
    if (!playbackItemMatchesParent(item, ref.imdb, ref.tmdb, delete.title)) return false

    return when (delete.kind) {
        PendingPlaybackDelete.Kind.PARENT ->
            playbackSessionMatchesEpisodeScope(item, delete.seasonsEpisodes)

        PendingPlaybackDelete.Kind.WATCHED -> {
            val scope = when {
                delete.episodes != null && delete.season != null ->
                    item.episode?.season == delete.season &&
                        item.episode?.episode?.let { it in delete.episodes } == true

                delete.season != null && delete.episode != null ->
                    item.episode?.season == delete.season &&
                        item.episode?.episode == delete.episode

                else -> true
            }
            scope && (item.progress ?: 0f) >= delete.minProgress
        }
    }
}

/**
 * Deletes every open Simkl playback session whose show/movie matches the
 * given parent, regardless of which deduped card surfaced it. A paused
 * title is usually backed by BOTH a local resume row and a Simkl paused
 * session; when the local twin wins the rail dedupe the visible card
 * carries no playbackId, so deleting only the card's own session (or none
 * at all) leaves the remote session open and the title gets re-added from
 * /sync/playback on the very next feed refresh. Returns how many sessions
 * were removed (including ones already gone server-side).
 */
suspend fun SimklRepository.deletePlaybackSessionsForParentImpl(
    parentId: String,
    title: String? = null,
    /**
     * When set, only sessions for these (season, episode) pairs are closed.
     * Marking ONE episode - or one season - watched must not take a paused
     * session on a *different* episode with it: that show is still being
     * watched, just not there. Null means every episode of the parent.
     */
    seasonsEpisodes: Set<Pair<Int, Int>>? = null
): Int {

    if (
        !isConfigured() ||
        !hasToken()
    ) {
        Log.i(
            "SIMKL_REPO",
            "deletePlaybackSessionsForParent skipped: " +
                "not configured/authenticated"
        )
        return 0
    }

    val ref =
        parsePlaybackIds(
            parentId
        )
            ?: return 0

    // F1: the session list this delete needs is a READ, so a parked read leg
    // must not be asked for it. Answering 0 alone would silently drop the
    // delete, so it is recorded for the first successful fetch after the park
    // lifts (see [replayPendingPlaybackDeletes]).
    if (readsAreParked()) {
        notePendingPlaybackDelete(
            PendingPlaybackDelete.forParent(
                parentId = parentId,
                tmdbId = ref.tmdb,
                title = title,
                seasonsEpisodes = seasonsEpisodes
            )
        )
        Log.i(
            "SIMKL_REPO",
            "deletePlaybackSessionsForParent parked: queued parent=$parentId"
        )
        return 0
    }

    return try {

        val matchingSessions =
            getPlaybackItems()
                .filter { item ->
                    playbackItemMatchesParent(
                        item = item,
                        imdb = ref.imdb,
                        tmdb = ref.tmdb,
                        title = title
                    )
                }
                .filter { item ->
                    playbackSessionMatchesEpisodeScope(
                        item = item,
                        seasonsEpisodes = seasonsEpisodes
                    )
                }

        if (matchingSessions.isEmpty()) {
            Log.i(
                "SIMKL_REPO",
                "deletePlaybackSessionsForParent: no open session " +
                    "for parent=$parentId"
            )
            return 0
        }

        var removed =
            0

        matchingSessions.forEach { item ->
            if (
                deletePlaybackSession(
                    item.id
                )
            ) {
                removed += 1
            }
        }

        Log.i(
            "SIMKL_REPO",
            "deletePlaybackSessionsForParent parent=$parentId " +
                "matched=${matchingSessions.size} removed=$removed"
        )

        removed
    } catch (
        e: kotlinx.coroutines.CancellationException
    ) {
        throw e
    } catch (e: Exception) {
        Log.e(
            "SIMKL_REPO",
            "deletePlaybackSessionsForParent error: ${e.message}",
            e
        )
        0
    }
}

/**
 * Deletes every open Simkl playback session for a title whose watched
 * position has passed the given threshold. Called right after a title
 * (or a specific episode of a show) is marked completed so the paused
 * pre-completion session record can't keep resurfacing in Continue
 * Watching at its old progress (e.g. "99% watched"). Returns the number
 * of sessions removed. Failures are logged, never thrown.
 */
suspend fun SimklRepository.deleteOpenPlaybackSessionsForWatchedImpl(
    parentId: String,
    tmdbId: Int? = null,
    season: Int? = null,
    episode: Int? = null,
    episodes: List<Int>? = null,
    minProgress: Float = 95f
): Int {

    if (
        !isConfigured() ||
        !hasToken()
    ) {
        return 0
    }

    val ref =
        parsePlaybackIds(parentId, tmdbId)
            ?: return 0

    val episodeSet =
        episodes?.toSet()

    // F1: the delete's own list read is what the park gates - the write legs
    // already park, and the deletes went around them. Recorded, not dropped:
    // this runs right after a title was completed, and there is no next
    // mark-watched for that title to retry on.
    if (readsAreParked()) {
        notePendingPlaybackDelete(
            PendingPlaybackDelete.forWatched(
                parentId = parentId,
                tmdbId = ref.tmdb,
                season = season,
                episode = episode,
                episodes = episodes,
                minProgress = minProgress
            )
        )
        Log.i(
            "SIMKL_REPO",
            "deleteOpenPlaybackSessionsForWatched parked: queued " +
                "parent=$parentId s=$season e=$episode"
        )
        return 0
    }

    return try {
        val matchingSessions =
            getPlaybackItems()
                .filter { item ->
                    playbackItemMatchesParent(
                        item = item,
                        imdb = ref.imdb,
                        tmdb = ref.tmdb,
                        title = null
                    ) &&
                        // When specific episode(s) were completed, only
                        // those episodes' sessions are stale; a paused
                        // session on another episode must survive.
                        when {
                            episodeSet != null && season != null ->
                                item.episode?.season == season &&
                                    item.episode?.episode
                                        ?.let { it in episodeSet } == true

                            season != null && episode != null ->
                                item.episode?.season == season &&
                                    item.episode?.episode == episode

                            else -> true
                        }
                }
                .filter { item ->
                    (item.progress ?: 0f) >= minProgress
                }

        var removed = 0

        matchingSessions.forEach { item ->
            if (deletePlaybackSession(item.id)) {
                removed += 1
            }
        }

        if (removed > 0) {
            Log.i(
                "SIMKL_REPO",
                "deleteOpenPlaybackSessionsForWatched " +
                    "parent=$parentId s=$season e=$episode removed=$removed"
            )
        }

        removed
    } catch (
        e: kotlinx.coroutines.CancellationException
    ) {
        throw e
    } catch (e: Exception) {
        Log.e(
            "SIMKL_REPO",
            "deleteOpenPlaybackSessionsForWatched error: ${e.message}",
            e
        )
        0
    }
}

/**
 * Whether a paused session belongs to the episodes that are being marked.
 *
 * [seasonsEpisodes] null means "every episode of the parent" - the whole-show
 * sweep a series mark wants. Otherwise the session must name one of the marked
 * episodes exactly, because a paused session on ANOTHER episode is still in
 * progress and belongs on the rail: marking S3E1 watched must not take S3E2's
 * resume point with it.
 *
 * A session carrying no episode numbers is left alone rather than deleted on
 * a guess.
 */
internal fun playbackSessionMatchesEpisodeScope(
    item: SimklPlaybackItem,
    seasonsEpisodes: Set<Pair<Int, Int>>?
): Boolean {
    if (seasonsEpisodes == null) return true

    val sessionSeason =
        item.episode?.season
            ?: return false

    val sessionEpisode =
        item.episode?.episode
            ?: return false

    return (sessionSeason to sessionEpisode) in seasonsEpisodes
}

private fun playbackItemMatchesParent(
    item: SimklPlaybackItem,
    imdb: String?,
    tmdb: Int?,
    title: String?
): Boolean {

    // A session is exactly one movie OR one show, and the two model
    // types share no interface, so read ids/title off each side
    // instead of combining them (item.movie ?: item.show would infer
    // Any and make these members unresolvable).
    val ids =
        item.movie?.ids
            ?: item.show?.ids

    if (
        imdb != null &&
        ids?.imdb?.equals(
            imdb,
            ignoreCase = true
        ) == true
    ) {
        return true
    }

    if (
        tmdb != null &&
        ids?.tmdb == tmdb
    ) {
        return true
    }

    // The Simkl id is not in the ref (it is resolved from the remote
    // feed, never derived from a local parent id); only fall back to
    // the title when the session carries no ids at all.
    if (
        ids == null &&
        title != null
    ) {
        val mediaTitle =
            item.movie?.title
                ?: item.show?.title

        return mediaTitle
            ?.equals(
                title,
                ignoreCase = true
            ) == true
    }

    return false
}

/*
 * Runs [block]'s suspending work on a job the caller cannot cancel, so an
 * in-flight scrobble request survives the player canceling the coroutine
 * that launched it. Matches MdbListClient.postScrobble().
 */
private suspend fun <T> uncancellable(block: suspend () -> T): T =
    withContext(NonCancellable) { block() }

/*
 * Live scrobble (POST /scrobble/start|pause|stop). Called from the
 * player on play/pause/end so Simkl records in-progress playback and
 * extrapolates the watch between events.
 */
suspend fun SimklRepository.scrobbleImpl(
    action: String,
    parentId: String,
    parentType: String,
    season: Int? = null,
    episode: Int? = null,
    title: String? = null,
    progress: Double,
    tmdbId: Int? = null
): Boolean {

    if (!isConfigured() || !hasToken()) {
        Log.i("SIMKL_REPO", "scrobble/$action skipped: not configured/authenticated")
        return false
    }

    val ids = parsePlaybackIds(parentId, tmdbId)
    if (ids == null) {
        Log.i("SIMKL_REPO", "scrobble/$action skipped: unparseable id=$parentId")
        return false
    }

    // A 429 on an earlier write parked this leg (see
    // noteSimklPlaybackRateLimit). Sending while parked only earns another
    // bare 429 - the ratings leg's rule, now applied to playback (spec C14).
    // The caller gets a plain false, which is what a failed scrobble already
    // means: the next event tries again.
    // F2 (spec 2026-12-01, the daily budget): scrobbles are best-effort events,
    // so past the total ceiling they are skipped exactly as while parked - the
    // next playback event retries and the completion carries the durable state.
    if (!SimklDailyBudget.allows(SimklBudgetLeg.SCROBBLE)) {
        Log.i("SIMKL_REPO", "scrobble/$action skipped: local Simkl budget spent")
        return false
    }

    val parkedMs = simklPlaybackParkMs()
    if (parkedMs > 0L) {
        Log.i(
            "SIMKL_REPO",
            "scrobble/$action skipped: parked for ${parkedMs}ms after a 429"
        )
        return false
    }

    val isMovie =
        parentType.lowercase() == "movie"

    val body =
        SimklScrobbleRequest(
            progress = progress,
            movie =
                if (isMovie) {
                    SimklScrobbleMovie(
                        title = title,
                        ids = ids
                    )
                } else {
                    null
                },
            show =
                if (!isMovie) {
                    SimklScrobbleShow(
                        title = title,
                        ids = ids
                    )
                } else {
                    null
                },
            episode =
                if (!isMovie && season != null && episode != null) {
                    SimklScrobbleEpisode(
                        season = season,
                        number = episode
                    )
                } else {
                    null
                }
        )

    return try {
        // The player runs these on a job it cancels the moment the next
        // playback event arrives (buffering -> playing toggles more than once
        // on a slow start), and cancellation killed the request mid-flight:
        // the log showed "scrobble/start error: x0 was canceled" a fraction
        // of a second after the start was sent, so Simkl was never told the
        // session began and the title never showed as now-playing — while the
        // independently-sent MDBList mirror did get through (its postScrobble
        // is already uncancellable) and merely failed its own validation.
        // Let the request finish out of cancellation's reach: /scrobble/start
        // replaces any existing session, so a late duplicate is harmless.
        val response =
            uncancellable {
                // Inside the uncancellable block, so a queued scrobble is not
                // dropped by the player cancelling the coroutine while it
                // waits its turn: play-then-exit is exactly the case where the
                // waiting request is the one that must still be sent.
                scrobbleSendMutex.withLock {
                // F0: one scrobble request, counted once for all three
                // actions - they are the same edit heard at three moments.
                SimklLegMeter.record(
                    SimklLegMeter.SCROBBLE
                )

                when (action) {
                    "pause" ->
                        api.scrobblePause(
                            authorization =
                                trackedAuthHeader(),

                            body =
                                body
                        )

                    "stop" ->
                        api.scrobbleStop(
                            authorization =
                                trackedAuthHeader(),

                            body =
                                body
                        )

                    else ->
                        api.scrobbleStart(
                            authorization =
                                trackedAuthHeader(),

                            body =
                                body
                        )
                }
                }
            }

        // A stop for a session Simkl has ALREADY ended answers 409 Conflict,
        // with the session it dropped in the body (and 404 when it never saw
        // one). That is the ordinary end of a finished episode, not a failure:
        // logging it as an error put a red line in the log per playback, and
        // reporting it as a failure told the caller to retry a stop that can
        // never succeed. Success here means "the session is over", which is
        // exactly what this call is for.
        if (action == "stop" && response.code() in TERMINAL_STOP_CODES) {
            Log.i(
                "SIMKL_REPO",
                "scrobble/stop already ended " +
                    "code=${response.code()}"
            )

            return true
        }

        if (!response.isSuccessful) {
            // A 429 is an instruction, not a plain failure: park the leg for
            // its Retry-After (default a minute) and say so in the log, so the
            // next playback write is held back instead of earning the same
            // 429 again within the same second (spec C14).
            val errorText =
                try {
                    response
                        .errorBody()
                        ?.string()
                } catch (e: Exception) {
                    "unreadable: " +
                        e.message
                }

            // F3.2 (spec 2026-12-01): the park call now follows the body read
            // (it used to precede it), so the class the body named can travel
            // with the park. The body is read once - never twice.
            val rateLimited = noteSimklPlaybackRateLimit(
                response.code(),
                response.headers()["Retry-After"],
                errorFieldOf(errorText)
            )

            Log.e(
                "SIMKL_REPO",
                "scrobble/$action " +
                    (if (rateLimited) "rate-limited " else "failed ") +
                    "code=${response.code()} " +
                    "body=$errorText"
            )
            // The diagnostics report's tracker-health line (spec C11): the last
            // outcome of this leg, with a status and nothing else.
            com.kennyb1201.kbstream.data.reporting.TrackerHealth.note(
                kind = "scrobble",
                tracker = "simkl",
                ok = false,
                detail = "HTTP ${response.code()}"
            )
        } else {
            com.kennyb1201.kbstream.data.reporting.TrackerHealth.note(
                kind = "scrobble",
                tracker = "simkl",
                ok = true
            )
            Log.i(
                "SIMKL_REPO",
                "scrobble/$action ok " +
                    "id=$parentId tmdb=$tmdbId progress=$progress"
            )
        }

        response.isSuccessful
    } catch (e: Exception) {
        Log.e(
            "SIMKL_REPO",
            "scrobble/$action error: " +
                e.message,
            e
        )

        false
    }
}
