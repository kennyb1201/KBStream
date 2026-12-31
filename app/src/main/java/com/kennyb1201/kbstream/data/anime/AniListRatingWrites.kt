package com.kennyb1201.kbstream.data.anime

import android.content.Context

/**
 * The AniList leg of the taste-rating fan-out (spec 2026-11-13 phase 2, F3).
 *
 * Ratings reach the trackers through ONE durable queue
 * (`TasteRatingSubmission`), and this is what its AniList leg calls. It exists as
 * a function of its own rather than inline in the drain for the reason the other
 * legs do: the drain is the queue's business, and what an AniList write looks
 * like is AniList's.
 *
 * Two differences from the other legs, both forced by AniList's shape:
 *
 *  - AniList is addressed by ITS OWN media id, not by IMDb/TMDB - so the title is
 *    resolved through the phase-1 ID hub, once per title per process;
 *  - taking a rating back is `scoreRaw: 0`, because AniList's list entry has no
 *    "no score" in a GraphQL input - 0 is the documented "unscored" value, and a
 *    cleared KBStream signal must not leave the viewer's old score standing.
 */
/**
 * F7 fallback switch (spec 2026-12-16): true keeps AniList progress/rating
 * writes; flip to false for the read-only fallback (reads and scores stay).
 */
internal const val ANILIST_WRITES_ENABLED = true
internal const val ANILIST_RATINGS_ENABLED = ANILIST_WRITES_ENABLED

/** What one AniList rating attempt produced - the queue's own vocabulary. */
internal enum class AniListRatingOutcome {
    LANDED,

    /** AniList has no id for this title, or this profile has no session. */
    NO_IDS,

    /** The title exists on AniList but the write could not be matched to it. */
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
 * [title] is the only identity the queue has that AniList can be asked about;
 * [rating] is KBStream's 1-10 (null with [removal] means "take it back").
 */
internal suspend fun submitAniListRating(
    context: Context,
    title: String?,
    rating: Int?,
    removal: Boolean,
    mediaType: String = "",
    year: Int? = null,
    createdByRating: Boolean = false
): AniListRatingOutcome {
    if (!ANILIST_WRITES_ENABLED) return AniListRatingOutcome.NO_IDS
    if (!AniListWrites.connected(context)) return AniListRatingOutcome.NO_IDS

    val identity = runCatching {
        AnimeIdHub.resolve(
            showTitle = title,
            mediaType = mediaType.takeIf { it.isNotBlank() },
            year = year
        )
    }.getOrNull()
    val mediaId = identity?.anilistId?.takeIf { it > 0 }
    if (mediaId == null) {
        // C6: a resolution failure is transient; a proven-absent id is
        // permanent not-tracked.
        return if (identity?.resolutionFailed == true) {
            AniListRatingOutcome.NO_ANSWER
        } else {
            AniListRatingOutcome.NOT_TRACKED
        }
    }

    if (removal) {
        return when (
            AniListLibrary.clearRating(
                context,
                mediaId,
                removeIfCreatedByRating = createdByRating
            )
        ) {
            is AniListWriteOutcome.Success -> AniListRatingOutcome.LANDED
            is AniListWriteOutcome.NeedsReconnect -> AniListRatingOutcome.AUTH
            is AniListWriteOutcome.NotTracked -> AniListRatingOutcome.NOT_TRACKED
            is AniListWriteOutcome.EntryGone -> AniListRatingOutcome.LANDED
            is AniListWriteOutcome.RateLimited -> AniListRatingOutcome.PAUSED
            is AniListWriteOutcome.Failed -> AniListRatingOutcome.NO_ANSWER
        }
    }

    val score = rating ?: return AniListRatingOutcome.NOT_TRACKED
    return when (AniListLibrary.pushRating(context, mediaId, score)) {
        is AniListWriteOutcome.Success -> AniListRatingOutcome.LANDED
        is AniListWriteOutcome.NeedsReconnect -> AniListRatingOutcome.AUTH
        is AniListWriteOutcome.NotTracked -> AniListRatingOutcome.NOT_TRACKED
        is AniListWriteOutcome.EntryGone -> AniListRatingOutcome.NOT_FOUND
        is AniListWriteOutcome.RateLimited -> AniListRatingOutcome.PAUSED
        is AniListWriteOutcome.Failed -> AniListRatingOutcome.NO_ANSWER
    }
}

/**
 * One PROGRESS attempt for the queue (spec 2026-11-28, F3).
 *
 * The same resolution and the same vocabulary as [submitAniListRating]: the
 * entry carries only the title, so AniList's own media id comes from the
 * phase-1 ID hub (cached per title per process), and each outcome means what the
 * rating leg's means - LANDED clears the entry, NO_IDS/NOT_FOUND drop it with a
 * cause, AUTH closes the leg, PAUSED leaves it queued without spending an
 * attempt, and NO_ANSWER spends one on the backoff schedule.
 */
internal suspend fun submitAniListProgress(
    context: Context,
    title: String?,
    progress: Int,
    totalEpisodes: Int?,
    remoteId: String? = null,
    season: Int = 1,
    explicitUnmark: Boolean = false
): AniListRatingOutcome {
    if (!ANILIST_WRITES_ENABLED) return AniListRatingOutcome.NO_IDS
    if (!AniListWrites.connected(context)) return AniListRatingOutcome.NO_IDS

    val mediaId = remoteId?.toIntOrNull()?.takeIf { it > 0 }
        ?: runCatching { AnimeIdHub.resolve(title, season = season).anilistId }
            .getOrNull()
            ?.takeIf { it > 0 }
        ?: return AniListRatingOutcome.NO_IDS
    val hwKey = "anilist:$mediaId"

    if (explicitUnmark && progress <= 0) {
        val removed = AniListLibrary.remove(context, mediaId)
        return when (removed) {
            is AniListWriteOutcome.Success -> {
                AnimeProgressHighWater.record(context, hwKey, 0)
                AniListRatingOutcome.LANDED
            }
            is AniListWriteOutcome.NeedsReconnect -> AniListRatingOutcome.AUTH
            is AniListWriteOutcome.NotTracked -> AniListRatingOutcome.LANDED
            is AniListWriteOutcome.EntryGone -> AniListRatingOutcome.LANDED
            is AniListWriteOutcome.RateLimited -> AniListRatingOutcome.PAUSED
            is AniListWriteOutcome.Failed -> AniListRatingOutcome.NO_ANSWER
        }
    }

    val last = AnimeProgressHighWater.last(context, hwKey)
    val target = if (explicitUnmark) {
        progress
    } else {
        AnimeSeasonRules.maxProgress(last, progress)
    }
    if (!explicitUnmark && last > 0 && target <= last) {
        return AniListRatingOutcome.LANDED
    }

    return when (
        val outcome = AniListLibrary.pushProgress(
            context = context,
            mediaId = mediaId,
            progress = target,
            totalEpisodes = totalEpisodes
        )
    ) {
        is AniListWriteOutcome.Success -> {
            AnimeProgressHighWater.record(context, hwKey, target)
            AniListRatingOutcome.LANDED
        }
        is AniListWriteOutcome.NeedsReconnect -> AniListRatingOutcome.AUTH
        is AniListWriteOutcome.NotTracked,
        is AniListWriteOutcome.EntryGone -> AniListRatingOutcome.NOT_FOUND
        is AniListWriteOutcome.RateLimited -> AniListRatingOutcome.PAUSED
        is AniListWriteOutcome.Failed -> AniListRatingOutcome.NO_ANSWER
    }
}
