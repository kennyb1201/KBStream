package com.kennyb1201.kbstream.data.bingecat

import kotlinx.serialization.Serializable

/**
 * Which way a queued favorites write goes.
 *
 * REMOVE is queued, unlike a history remove (see [BingeCatPendingHistoryRules]).
 * The asymmetry is real and not an oversight: a replayed history remove could
 * delete a play the viewer made since, on another device, so a lost history
 * remove leaves a stale badge while a late one destroys data. A favorites
 * remove is replayable because MEMBERSHIP IS RE-READABLE - the drain checks the
 * account before it sends, and a title that is no longer a member drops as
 * already-gone. An add that is already a member drops the same way.
 */
/**
 * Why a queued Favorites write exists: the press added the title or removed it.
 *
 * Public, like the entry that carries it: the queue object that owns the blob is
 * public and its members take and return these values, and a public function may
 * not expose an `internal` type (the release build caught exactly that). The
 * RULES object stays internal - nothing outside this module needs the arithmetic.
 */
enum class BingeCatFavoriteDirection {
    ADD,
    REMOVE;

    companion object {
        /** The direction a stored entry names, or null for a value this build does not know. */
        fun from(value: String?): BingeCatFavoriteDirection? =
            entries.firstOrNull { it.name == value }
    }
}

/**
 * One favorites write BingeCat never confirmed (spec 2026-11-29, audit G11).
 *
 * [mappedProfileId] is the BingeCat profile the press was made FOR. No replay may
 * ever deliver it to a different one: favorites belong to the mapped profile, and
 * a mapping change drops the entry rather than filing it against another person.
 *
 * Everything the replay needs is on the entry, because the surface that pressed
 * the thumb is gone long before the write can be retried: [mediaType] (the app's
 * own spelling, which decides movie vs show), [isMovie] (what the batch builder
 * reads), the two id flavours, and [title] for the log line and diagnostics only.
 *
 * [attempts] / [lastAttemptAt] / [lastError] are the retry bookkeeping
 * ([BingeCatFavoritesQueueRules] owns its arithmetic).
 */
@Serializable
data class BingeCatPendingFavorite(
    val mappedProfileId: Long,
    val key: String,
    /** [BingeCatFavoriteDirection.name]; a string so a stored blob survives a rename. */
    val direction: String = BingeCatFavoriteDirection.ADD.name,
    val mediaType: String = "",
    val isMovie: Boolean = false,
    val imdbId: String? = null,
    val tmdbId: Int? = null,
    val title: String = "",
    val queuedAtMs: Long = 0L,
    val attempts: Int = 0,
    val lastAttemptAt: Long = 0L,
    val lastError: String? = null
) {
    /** The direction this entry names, or null when the blob outlived a rename. */
    val directionOrNull: BingeCatFavoriteDirection?
        get() = BingeCatFavoriteDirection.from(direction)
}

/**
 * The favorites queue's decisions, with no Android and no network in them
 * (spec 2026-11-29, audit G11).
 *
 * The gap these rules close: `launchFavoritesLeg` called the BingeCat leg and
 * threw its answer away - "a failure here is not the thumb's business, because
 * the local signal stands". True, but the failure was nobody else's business
 * either: a failed add died with the process, a failed remove left a stale
 * favorites row on the account, and nothing recorded that either had happened.
 *
 * The arithmetic is the house's, borrowed rather than invented:
 *
 *  - **Coalescing and backoff** are [com.kennyb1201.kbstream.data.library.TasteRatingQueueRules]'
 *    and [com.kennyb1201.kbstream.data.simkl.SimklCompletionQueueRules]': a newer
 *    press replaces the pending one IN PLACE and the attempt count carries over,
 *    so a like -> dislike flip while offline sends only the dislike, a later
 *    press cancels a stale opposite direction, and re-pressing a title the
 *    tracker keeps refusing cannot make it immortal.
 *  - **Bounds** are [BingeCatPendingHistoryRules]': [MAX_ENTRIES] and
 *    [MAX_AGE_MS], so a device offline for weeks cannot grow the queue without
 *    limit.
 *
 * A 429 park is deliberately not a failed attempt here either: it is the server
 * asking for silence, so it spends no attempt and moves no entry along the
 * schedule (the drain decides that, by re-reading the park after a `false`).
 */
internal object BingeCatFavoritesQueueRules {

    /** The most writes one device will hold, newest kept. */
    const val MAX_ENTRIES = 40

    /** How long a write survives in the queue. */
    const val MAX_AGE_MS = 7L * 24L * 60L * 60L * 1_000L

    /** How many failed attempts an entry may make before it is dropped. */
    const val MAX_ATTEMPTS = 5

    /** The waits between attempts, indexed by attempts ALREADY made. */
    val BACKOFF_MS: List<Long> = listOf(1L, 5L, 30L, 120L, 720L).map { it * 60_000L }

    /**
     * The identity of one favorites write: the media plus both id flavours.
     *
     * Mirrors [BingeCatPendingHistoryRules.key]'s discipline - `-` stands in for
     * an absent id so `imdb = null, tmdb = 5` cannot collide with
     * `imdb = "5", tmdb = null`. The direction is NOT part of the key: an add and
     * a remove for one title are the same write with a newer answer, which is
     * exactly what makes a later press cancel a stale opposite direction.
     */
    fun key(mediaType: String, imdbId: String?, tmdbId: Int?): String = listOf(
        mediaType.trim().lowercase(java.util.Locale.ROOT),
        imdbId?.trim()?.takeIf { it.isNotBlank() } ?: "-",
        tmdbId?.takeIf { it > 0 }?.toString() ?: "-"
    ).joinToString("|")

    /** True when two entries name the same title on the same mapped profile. */
    fun sameTarget(a: BingeCatPendingFavorite, b: BingeCatPendingFavorite): Boolean =
        a.mappedProfileId == b.mappedProfileId && a.key == b.key

    /**
     * [incoming] placed into [pending]: same-key replacement IN PLACE, then the
     * cap and the age bound.
     *
     * The replacement keeps the previous entry's ATTEMPT COUNT and nothing else:
     * the count is what keeps the five-attempt drop reachable, while the backoff
     * clock and the old error belong to the press that was superseded - the
     * viewer has just asked for this write again, so it is due now rather than
     * behind a 12 h wait it did not earn.
     */
    fun coalesce(
        pending: List<BingeCatPendingFavorite>,
        incoming: BingeCatPendingFavorite,
        nowMs: Long
    ): List<BingeCatPendingFavorite> {
        val index = pending.indexOfFirst { sameTarget(it, incoming) }
        val replaced =
            if (index < 0) {
                pending + incoming
            } else {
                pending.toMutableList().apply {
                    this[index] = incoming.copy(attempts = pending[index].attempts)
                }
            }
        return prune(replaced, nowMs)
    }

    /**
     * What may be replayed now, oldest first.
     *
     * Only [mappedProfileId]'s entries survive - the rest belong to another
     * BingeCat profile and are DROPPED, not deferred: the only two outcomes for
     * them are "replayed into the wrong profile" and "dropped", and the first is
     * worse than losing the write. Safe to call on every door: it is pure and
     * idempotent.
     */
    fun usable(
        entries: List<BingeCatPendingFavorite>,
        mappedProfileId: Long,
        nowMs: Long
    ): List<BingeCatPendingFavorite> =
        prune(entries.filter { it.mappedProfileId == mappedProfileId }, nowMs)
            .sortedBy { it.queuedAtMs }

    /** Age pruning plus the cap; oldest first. */
    fun prune(
        entries: List<BingeCatPendingFavorite>,
        nowMs: Long
    ): List<BingeCatPendingFavorite> {
        val fresh = entries.filter { entry ->
            nowMs - entry.queuedAtMs <= MAX_AGE_MS
        }
        return if (fresh.size <= MAX_ENTRIES) fresh else fresh.takeLast(MAX_ENTRIES)
    }

    /** The wait after [attempts] failed attempts. */
    fun backoffFor(attempts: Int): Long =
        BACKOFF_MS[(attempts - 1).coerceIn(0, BACKOFF_MS.lastIndex)]

    /** When [entry] may be tried again: immediately while it has never been tried. */
    fun dueAt(entry: BingeCatPendingFavorite): Long =
        if (entry.attempts <= 0) 0L else entry.lastAttemptAt + backoffFor(entry.attempts)

    /** True when [entry] is due at [nowMs]. */
    fun isDue(entry: BingeCatPendingFavorite, nowMs: Long): Boolean = nowMs >= dueAt(entry)

    /** True when [entry] has spent its attempts and must be dropped instead. */
    fun isSpent(entry: BingeCatPendingFavorite): Boolean = entry.attempts >= MAX_ATTEMPTS

    /** [entry] after a failed attempt, or null when the cap drops it instead. */
    fun afterFailure(
        entry: BingeCatPendingFavorite,
        nowMs: Long,
        message: String?
    ): BingeCatPendingFavorite? =
        if (isSpent(entry)) null
        else entry.copy(
            attempts = entry.attempts + 1,
            lastAttemptAt = nowMs,
            lastError = message
        )
}
