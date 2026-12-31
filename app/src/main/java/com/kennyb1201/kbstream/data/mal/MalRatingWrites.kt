package com.kennyb1201.kbstream.data.mal

import android.content.Context
import com.kennyb1201.kbstream.data.anime.AnimeIdHub
import com.kennyb1201.kbstream.data.anime.AnimeProgressHighWater
import com.kennyb1201.kbstream.data.anime.AnimeSeasonRules

/**
 * The MAL leg of the taste-rating fan-out (spec 2026-11-29, F3).
 *
 * Ratings reach the trackers through ONE durable queue (`TasteRatingSubmission`),
 * and this is what its MAL leg calls - the same shape as `AniListRatingWrites`
 * and `KitsuRatingWrites`, for the same reason: the drain is the queue's
 * business, and what a MAL write looks like is MAL's.
 *
 * Differences from the other legs, all forced by MAL's shape:
 *
 *  - MAL is addressed by ITS OWN anime id, not by IMDb/TMDB, so the title is
 *    resolved through the phase-1 ID hub (which asks MAL first) once per title
 *    per process;
 *  - taking a rating back is `score=0`, MAL's own "no score" - a DELETE would take
 *    the whole entry off the list, which is not what clearing a rating means;
 *  - `NOT_FOUND` has no producer here: MAL's PATCH creates the entry, so a title
 *    the write reaches always matches. The value stays in the vocabulary so the
 *    drain's `when` is exhaustive alongside the other legs.
 */
internal const val MAL_RATINGS_ENABLED = true

/** What one MAL rating attempt produced - the queue's own vocabulary. */
internal enum class MalRatingOutcome {
    LANDED,

    /** MAL has no id for this title, or this profile has no session. */
    NO_IDS,

    /** The title exists on MAL but the write could not be matched to it. */
    NOT_FOUND,

    /** C2: the account has no tracked entry; rating never creates one. */
    NOT_TRACKED,

    /** The grant is dead: drop the entry and close the leg until reconnect. */
    AUTH,

    /** A 429 window: leave the entry queued, it is due after the park. */
    PAUSED,

    /** A transport error, a 5xx or an unreadable body. */
    NO_ANSWER
}

/**
 * One rating attempt for the queue.
 *
 * [title] is the only identity the queue has that MAL can be asked about;
 * [rating] is KBStream's 1-10 (null with [removal] means "take it back").
 */
internal suspend fun submitMalRating(
    context: Context,
    title: String?,
    rating: Int?,
    removal: Boolean,
    mediaType: String = "",
    year: Int? = null,
    createdByRating: Boolean = false
): MalRatingOutcome {
    if (!MalWrites.connected(context)) return MalRatingOutcome.NO_IDS

    val identity = runCatching {
        AnimeIdHub.resolve(
            showTitle = title,
            mediaType = mediaType.takeIf { it.isNotBlank() },
            year = year
        )
    }.getOrNull()
    val malId = identity?.malId?.takeIf { it > 0 }
    if (malId == null) {
        return if (identity?.resolutionFailed == true) {
            MalRatingOutcome.NO_ANSWER
        } else {
            MalRatingOutcome.NOT_TRACKED
        }
    }

    // C2: only an existing tracked entry can receive a rating. MAL's PATCH
    // creates an entry, so the read-back proves existence first.
    when (val status = runCatching { MalApiClient.listStatus(context, malId) }.getOrNull()) {
        is MalStatusRead.Found -> Unit
        is MalStatusRead.Absent -> return MalRatingOutcome.NOT_TRACKED
        is MalStatusRead.Unauthorized -> return MalRatingOutcome.AUTH
        is MalStatusRead.Failed -> when (status.statusCode) {
            429 -> return MalRatingOutcome.PAUSED
            else -> return MalRatingOutcome.NO_ANSWER
        }
        null -> return MalRatingOutcome.NO_ANSWER
    }

    if (removal && createdByRating) {
        return when (val removed = MalApiClient.deleteListStatus(context, malId)) {
            is MalWriteResult.Written -> MalRatingOutcome.LANDED
            is MalWriteResult.Skipped -> MalRatingOutcome.NO_IDS
            is MalWriteResult.Failed -> when (removed.statusCode) {
                401 -> MalRatingOutcome.AUTH
                429 -> MalRatingOutcome.PAUSED
                404 -> MalRatingOutcome.LANDED
                else -> MalRatingOutcome.NO_ANSWER
            }
        }
    }

    // A cleared signal sends MAL's own "no score"; a set one goes 1-10 as-is.
    val params =
        if (removal) {
            mapOf("score" to "0")
        } else {
            val score = rating ?: return MalRatingOutcome.NOT_TRACKED
            mapOf("score" to score.toString())
        }

    return MalApiClient.updateListStatus(
        context = context,
        malId = malId,
        params = params
    ).toOutcome()
}

/**
 * One PROGRESS attempt for the queue.
 *
 * The same resolution and the same vocabulary as [submitMalRating]: the entry
 * carries only the title, so MAL's own id comes from the phase-1 ID hub (cached
 * per title per process), and each outcome means what the rating leg's means -
 * LANDED clears the entry, NO_IDS/NOT_FOUND drop it with a cause, AUTH closes the
 * leg, PAUSED leaves it queued without spending an attempt, and NO_ANSWER spends
 * one on the backoff schedule.
 *
 * The count is authoritative, not an increment, and the status rides the same
 * PATCH: reaching the total completes the title, anything short keeps it
 * `watching` (see [MalWriteRules.progressStatus]).
 */
internal suspend fun submitMalProgress(
    context: Context,
    title: String?,
    progress: Int,
    totalEpisodes: Int?,
    remoteId: String? = null,
    season: Int = 1,
    explicitUnmark: Boolean = false
): MalRatingOutcome {
    if (!MalWrites.connected(context)) return MalRatingOutcome.NO_IDS

    val malId = remoteId?.toIntOrNull()?.takeIf { it > 0 }
        ?: runCatching { AnimeIdHub.resolve(title, season = season).malId }
            .getOrNull()
            ?.takeIf { it > 0 }
        ?: return MalRatingOutcome.NO_IDS
    val hwKey = "mal:$malId"

    if (explicitUnmark && progress <= 0) {
        return when (val removed = MalApiClient.deleteListStatus(context, malId)) {
            is MalWriteResult.Written -> {
                AnimeProgressHighWater.record(context, hwKey, 0)
                MalRatingOutcome.LANDED
            }
            is MalWriteResult.Failed -> when (removed.statusCode) {
                401 -> MalRatingOutcome.AUTH
                429 -> MalRatingOutcome.PAUSED
                404 -> MalRatingOutcome.LANDED
                else -> MalRatingOutcome.NO_ANSWER
            }
            is MalWriteResult.Skipped -> MalRatingOutcome.NO_IDS
        }
    }

    val last = AnimeProgressHighWater.last(context, hwKey)
    val target = if (explicitUnmark) progress else AnimeSeasonRules.maxProgress(last, progress)
    if (!explicitUnmark && last > 0 && target <= last) return MalRatingOutcome.LANDED

    val outcome = MalApiClient.updateListStatus(
        context = context,
        malId = malId,
        params = mapOf(
            "num_watched_episodes" to target.toString(),
            "status" to if (explicitUnmark && target < (totalEpisodes ?: Int.MAX_VALUE)) {
                "watching"
            } else {
                MalWriteRules.progressStatus(target, totalEpisodes)
            }
        )
    ).toOutcome()
    if (outcome == MalRatingOutcome.LANDED) {
        AnimeProgressHighWater.record(context, hwKey, target)
    }
    return outcome
}

/**
 * What the client's answer means to the queue.
 *
 * `Failed(401)` is AUTH because the client already refreshed once inside
 * `sendStatusWrite` before returning it: an AUTH here means the refresh failed,
 * so this leg closes instead of spending a second refresh. `Failed(429)` is
 * PAUSED because the client has already parked the shared rate guard - the drain
 * leaves the entry queued and spends no attempt.
 */
private fun MalWriteResult.toOutcome(): MalRatingOutcome = when (this) {
    is MalWriteResult.Written -> MalRatingOutcome.LANDED
    is MalWriteResult.Failed -> when (statusCode) {
        401 -> MalRatingOutcome.AUTH
        429 -> MalRatingOutcome.PAUSED
        else -> MalRatingOutcome.NO_ANSWER
    }
    // "no MAL id" is the hub losing the id between enqueue and drain; anything
    // else the client skips after the connected() gate is defensive and drops
    // the same way.
    is MalWriteResult.Skipped -> MalRatingOutcome.NO_IDS
}
