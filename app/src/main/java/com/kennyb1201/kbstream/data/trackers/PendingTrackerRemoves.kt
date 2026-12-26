package com.kennyb1201.kbstream.data.trackers

import kotlinx.serialization.Serializable

/**
 * The tracker removes an explicit unmark still owes, per leg, with no Android
 * in this file.
 *
 * Layer 2 of the CW unmark spec (docs/cw_unmark_layers.md) was the one left
 * open: all four legs were called from `WatchedStatusRepository` inside a
 * `runCatching` that only logged, so a failed remove was dropped and nothing
 * recorded that it had failed. The 2026-12-13 paste shows what that costs -
 * `bingecat=5(cached)` still ticks the cleared episodes, `last_write deleted=0
 * unresolved=1`, and an unresolved selector is exactly a remove that has to be
 * asked again later, not a remove that did not happen.
 *
 * A remove is now parked ([PendingTrackerRemove]) before it is sent, and the
 * entry is dropped only when the leg says it landed. The schedule is the
 * completion queue's (1, 5, 30, 120, 720 minutes, six attempts): the same
 * arithmetic, for the same reason - a leg that cannot answer must not be
 * hammered, and must not hold a title forever.
 */

/** The legs a remove can be owed to, as the strings the store keeps. */
enum class TrackerRemoveLeg {
    SIMKL,
    MDBLIST,
    TRAKT,
    BINGECAT;

    companion object {
        fun from(value: String?): TrackerRemoveLeg? = entries.firstOrNull { it.name == value }
    }
}

/**
 * One tracker write still owed to one leg: an unmark remove, or the re-add half
 * of a whole-show rewrite (`kind = "readd"`).
 *
 * [episodes] is the exact set the viewer cleared, so a retry sends the same
 * request the first attempt did. [season] is 0 with no episodes for a
 * whole-title remove, which is what `markUnwatchedLocal` writes (a movie, or a
 * show removed outright). [mediaType] tells a movie remove from a series one;
 * [altIds] carries the other id forms resolved when the entry was parked so
 * the mask matches any rail spelling.
 *
 * [unresolved] is the BingeCat selector case: the leg answered that it could
 * not map the show yet, which is not a failed request. It stays queued and is
 * retried on the slow schedule without spending the attempts that a real
 * failure spends.
 */
@Serializable
data class PendingTrackerRemove(
    val leg: String = "",
    val showId: String = "",
    val tmdbId: Int? = null,
    val title: String? = null,
    val season: Int = 0,
    val episodes: List<Int> = emptyList(),
    val mediaType: String = "",
    val altIds: List<String> = emptyList(),
    val kind: String = KIND_REMOVE,
    val profileId: String = "",
    val enqueuedAt: Long = 0L,
    val attempts: Int = 0,
    val lastAttemptAt: Long = 0L,
    val lastError: String? = null,
    val holdUntil: Long = 0L,
    val unresolved: Int = 0,
    /** Last leg outcome label, for COPY DIAGNOSTICS. */
    val lastOutcome: String? = null,
    /** Last outcome's counts/detail (counts only; never a title, URL or token). */
    val lastDetail: String? = null
) {

    val legOrNull: TrackerRemoveLeg? get() = TrackerRemoveLeg.from(leg)

    /** True when this entry removes the whole title (movie or series). */
    val isWholeTitle: Boolean
        get() = season <= 0 && episodes.isEmpty()

    /** True for the re-add half of a whole-show partial-unmark rewrite. */
    val isReadd: Boolean
        get() = kind == KIND_READD

    /** Every id spelling this entry can be reached by. */
    val allShowIds: List<String>
        get() = (listOf(showId) + altIds).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /**
     * Which request this is: the leg, the show and the season - NOT the episode
     * set.
     *
     * A leg's remove names a season and a list of episodes in one call, so two
     * unmarks of the same season are one request with both sets unioned (see
     * [PendingTrackerRemoveRules.coalesce]). Keying on the episodes instead
     * left two entries for one season, and the second remove's `false` then
     * dropped the first one's episodes from the retry. Re-adds carry their own
     * kind so they never coalesce into a remove.
     */
    val targetKey: String
        get() = if (isReadd) "$leg|$showId|$season|readd" else "$leg|$showId|$season"

    companion object {
        const val KIND_REMOVE = "remove"
        const val KIND_READD = "readd"
    }
}

/** The queue's arithmetic, without Android (see [PendingTrackerRemovesStore]). */
internal object PendingTrackerRemoveRules {

    /** How many failed attempts a parked remove may make before it is dropped. */
    const val MAX_ATTEMPTS = 6

    /** The waits between attempts, indexed by attempts ALREADY made. */
    val BACKOFF_MS: List<Long> = listOf(1L, 5L, 30L, 120L, 720L).map { it * 60_000L }

    /** The wait after [attempts] failed attempts. */
    fun backoffFor(attempts: Int): Long =
        BACKOFF_MS[(attempts - 1).coerceIn(0, BACKOFF_MS.lastIndex)]

    /** When [entry] may be tried again: at once until it has failed once. */
    fun dueAt(entry: PendingTrackerRemove): Long {
        // An unresolved selector is not a failure: it is asked again on the
        // slowest schedule, so a leg that needs a map fetched first is retried
        // long after the map would have landed.
        if (entry.unresolved > 0) {
            return maxOf(
                entry.lastAttemptAt + BACKOFF_MS.last(),
                entry.holdUntil
            )
        }
        val retryAt =
            if (entry.attempts <= 0) 0L else entry.lastAttemptAt + backoffFor(entry.attempts)
        return maxOf(retryAt, entry.holdUntil)
    }

    fun isDue(entry: PendingTrackerRemove, nowMs: Long): Boolean = nowMs >= dueAt(entry)

    /** True when [entry] has spent its attempts and must be dropped instead. */
    fun isSpent(entry: PendingTrackerRemove): Boolean = entry.attempts >= MAX_ATTEMPTS

    /** True when [entry] is a remove owed for one of [showKeys]. */
    fun matchesShow(entry: PendingTrackerRemove, showKeys: Collection<String>): Boolean {
        if (entry.isReadd) return false
        if (showKeys.isEmpty()) return false
        val wanted = showKeys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (wanted.isEmpty()) return false
        return entry.allShowIds.any { id -> id in wanted }
    }

    /**
     * True when [entry] says the episode must not paint watched: a whole-title
     * remove covers every episode, and a season entry covers its own set.
     */
    fun masksEpisode(
        entry: PendingTrackerRemove,
        showKeys: Collection<String>,
        season: Int,
        episode: Int
    ): Boolean {
        if (!matchesShow(entry, showKeys)) return false
        if (entry.isWholeTitle) return true
        return entry.season == season && episode in entry.episodes
    }

    /** True when a whole-title remove for one of [showKeys] is still owed. */
    fun masksWholeTitle(entry: PendingTrackerRemove, showKeys: Collection<String>): Boolean =
        matchesShow(entry, showKeys) && entry.isWholeTitle

    /**
     * [incoming] placed into [pending], replacing anything parked for the same
     * request IN PLACE.
     *
     * The episode sets are unioned: clearing E03 and then E05 of one season is
     * one remove, and the second press must not forget the first.
     */
    fun coalesce(
        pending: List<PendingTrackerRemove>,
        incoming: PendingTrackerRemove
    ): List<PendingTrackerRemove> {
        val index = pending.indexOfFirst {
            it.targetKey == incoming.targetKey && it.profileId == incoming.profileId
        }
        if (index < 0) return pending + incoming
        val previous = pending[index]
        return pending.toMutableList().apply {
            this[index] = incoming.copy(
                episodes = (previous.episodes + incoming.episodes).distinct().sorted(),
                altIds = (previous.altIds + incoming.altIds).distinct(),
                attempts = previous.attempts,
                enqueuedAt = previous.enqueuedAt
            )
        }
    }

    /** [entry] after a failed attempt, or null when the cap drops it instead. */
    fun afterFailure(
        entry: PendingTrackerRemove,
        nowMs: Long,
        message: String?,
        detail: String? = null
    ): PendingTrackerRemove? =
        if (isSpent(entry)) null
        else entry.copy(
            attempts = entry.attempts + 1,
            lastAttemptAt = nowMs,
            lastError = message,
            unresolved = 0,
            lastOutcome = TrackerRemoveOutcome.FAILED.label,
            lastDetail = detail ?: message
        )

    /**
     * [entry] after a leg answered "I cannot map this show yet" - kept, with no
     * attempt spent, and asked again on the slow schedule.
     */
    fun afterUnresolved(
        entry: PendingTrackerRemove,
        nowMs: Long,
        detail: String? = null
    ): PendingTrackerRemove =
        entry.copy(
            lastAttemptAt = nowMs,
            lastError = "unresolved_selector",
            unresolved = entry.unresolved + 1,
            lastOutcome = TrackerRemoveOutcome.UNRESOLVED.label,
            lastDetail = detail ?: entry.lastDetail
        )

    /** [entry] held while the leg is not configured/refused, without spending an attempt. */
    fun heldUntil(
        entry: PendingTrackerRemove,
        untilMs: Long,
        outcome: TrackerRemoveOutcome = TrackerRemoveOutcome.NOT_CONFIGURED,
        detail: String? = null
    ): PendingTrackerRemove =
        entry.copy(
            holdUntil = maxOf(entry.holdUntil, untilMs),
            lastOutcome = outcome.label,
            lastDetail = detail ?: entry.lastDetail
        )
}
