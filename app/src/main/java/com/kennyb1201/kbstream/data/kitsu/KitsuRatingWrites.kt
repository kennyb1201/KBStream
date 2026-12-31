package com.kennyb1201.kbstream.data.kitsu

import android.content.Context
import com.kennyb1201.kbstream.data.anime.AnimeIdHub
import com.kennyb1201.kbstream.data.anime.AnimeProgressHighWater
import com.kennyb1201.kbstream.data.anime.AnimeSeasonRules

/**
 * The Kitsu leg of the taste-rating fan-out (spec 2026-11-13 phase 2, F4).
 *
 * Ratings reach the trackers through ONE durable queue
 * (`TasteRatingSubmission`), and this is what its Kitsu leg calls. It exists as
 * a function of its own rather than inline in the drain for the reason the other
 * three legs do: the drain is the queue's business, and what a Kitsu write looks
 * like is Kitsu's.
 *
 * Two differences from the other legs, both forced by Kitsu's shape:
 *
 *  - Kitsu is addressed by ITS OWN anime id, not by IMDb/TMDB - so the title is
 *    resolved through the phase-1 ID hub, once per title per process.
 *  - a cleared signal is `ratingTwenty: null` on the existing entry, not a
 *    status change, and a title with no entry has nothing to clear.
 *
 * A removed rating and a set one both go through the same entry-id resolution
 * and cache as a progress write, so a rating after an episode costs no extra
 * lookup.
 */
internal const val KITSU_RATINGS_ENABLED = true

/** What one Kitsu rating attempt produced - the queue's own vocabulary. */
internal enum class KitsuRatingOutcome {
    LANDED,

    /** Kitsu has no id for this title, or this profile has no session. */
    NO_IDS,

    /** The title exists on Kitsu but the write could not be matched to it. */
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
 * [title] is the only identity the queue has that Kitsu can be asked about;
 * [rating] is KBStream's 1-10 (null with [removal] means "take it back").
 */
internal suspend fun submitKitsuRating(
    context: Context,
    title: String?,
    rating: Int?,
    removal: Boolean,
    mediaType: String = "",
    year: Int? = null,
    createdByRating: Boolean = false
): KitsuRatingOutcome {
    if (!KitsuWrites.connected(context)) return KitsuRatingOutcome.NO_IDS

    val identity = runCatching {
        AnimeIdHub.resolve(
            showTitle = title,
            mediaType = mediaType.takeIf { it.isNotBlank() },
            year = year
        )
    }.getOrNull()
    val kitsuId = identity?.kitsuId?.takeIf { it.isNotBlank() }
    if (kitsuId == null) {
        return if (identity?.resolutionFailed == true) {
            KitsuRatingOutcome.NO_ANSWER
        } else {
            KitsuRatingOutcome.NOT_TRACKED
        }
    }

    if (removal) {
        return when (
            val outcome = KitsuLibrary.clearRating(
                context,
                kitsuId,
                removeIfCreatedByRating = createdByRating
            )
        ) {
            is KitsuWriteOutcome.Success -> KitsuRatingOutcome.LANDED
            is KitsuWriteOutcome.NeedsReconnect -> KitsuRatingOutcome.AUTH
            is KitsuWriteOutcome.NotTracked -> KitsuRatingOutcome.NOT_TRACKED
            is KitsuWriteOutcome.EntryGone -> KitsuRatingOutcome.LANDED
            is KitsuWriteOutcome.RateLimited -> KitsuRatingOutcome.PAUSED
            is KitsuWriteOutcome.Failed -> KitsuRatingOutcome.NO_ANSWER
        }
    }

    val score = rating ?: return KitsuRatingOutcome.NOT_TRACKED
    return when (val outcome = KitsuLibrary.pushRating(context, kitsuId, score)) {
        is KitsuWriteOutcome.Success -> KitsuRatingOutcome.LANDED
        is KitsuWriteOutcome.NeedsReconnect -> KitsuRatingOutcome.AUTH
        is KitsuWriteOutcome.NotTracked -> KitsuRatingOutcome.NOT_TRACKED
        is KitsuWriteOutcome.EntryGone -> KitsuRatingOutcome.NOT_FOUND
        is KitsuWriteOutcome.RateLimited -> KitsuRatingOutcome.PAUSED
        is KitsuWriteOutcome.Failed -> KitsuRatingOutcome.NO_ANSWER
    }
}

/**
 * One PROGRESS attempt for the queue (spec 2026-11-28, F3).
 *
 * The same resolution and the same vocabulary as [submitKitsuRating], because a
 * queued progress write is the same kind of work as a queued rating: the entry
 * carries only the title, so Kitsu's own anime id comes from the phase-1 ID hub
 * (cached per title per process), and each outcome means what the rating leg's
 * means - LANDED clears the entry, NO_IDS/NOT_FOUND drop it with a cause, AUTH
 * closes the leg, PAUSED leaves it queued without spending an attempt, and
 * NO_ANSWER spends one on the backoff schedule.
 */
internal suspend fun submitKitsuProgress(
    context: Context,
    title: String?,
    progress: Int,
    totalEpisodes: Int?,
    remoteId: String? = null,
    season: Int = 1,
    explicitUnmark: Boolean = false
): KitsuRatingOutcome {
    if (!KitsuWrites.connected(context)) return KitsuRatingOutcome.NO_IDS

    val kitsuId = remoteId?.takeIf { it.isNotBlank() }
        ?: runCatching { AnimeIdHub.resolve(title, season = season).kitsuId }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        ?: return KitsuRatingOutcome.NO_IDS
    val hwKey = "kitsu:$kitsuId"

    if (explicitUnmark && progress <= 0) {
        return when (val removed = KitsuLibrary.remove(context, kitsuId)) {
            is KitsuWriteOutcome.Success -> {
                AnimeProgressHighWater.record(context, hwKey, 0)
                KitsuRatingOutcome.LANDED
            }
            is KitsuWriteOutcome.NeedsReconnect -> KitsuRatingOutcome.AUTH
            is KitsuWriteOutcome.NotTracked -> KitsuRatingOutcome.LANDED
            is KitsuWriteOutcome.EntryGone -> KitsuRatingOutcome.LANDED
            is KitsuWriteOutcome.RateLimited -> KitsuRatingOutcome.PAUSED
            is KitsuWriteOutcome.Failed -> KitsuRatingOutcome.NO_ANSWER
        }
    }

    val last = AnimeProgressHighWater.last(context, hwKey)
    val target = if (explicitUnmark) progress else AnimeSeasonRules.maxProgress(last, progress)
    if (!explicitUnmark && last > 0 && target <= last) return KitsuRatingOutcome.LANDED

    return when (
        val outcome = KitsuLibrary.pushProgress(
            context = context,
            kitsuAnimeId = kitsuId,
            progress = target,
            totalEpisodes = totalEpisodes
        )
    ) {
        is KitsuWriteOutcome.Success -> {
            AnimeProgressHighWater.record(context, hwKey, target)
            KitsuRatingOutcome.LANDED
        }
        is KitsuWriteOutcome.NeedsReconnect -> KitsuRatingOutcome.AUTH
        is KitsuWriteOutcome.NotTracked,
        is KitsuWriteOutcome.EntryGone -> KitsuRatingOutcome.NOT_FOUND
        is KitsuWriteOutcome.RateLimited -> KitsuRatingOutcome.PAUSED
        is KitsuWriteOutcome.Failed -> KitsuRatingOutcome.NO_ANSWER
    }
}
