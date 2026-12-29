package com.kennyb1201.kbstream.data.trackers

import kotlinx.serialization.Serializable

/**
 * Batch H6: the tracker mark writes a profile still owes, per leg.
 *
 * A manual mark used to call each tracker inside a try/catch that only logged:
 * offline or before a tracker was connected the write was lost, and a failed
 * push left no trace at all. The mark is now parked before it is sent and is
 * dropped only when the leg answers landed - the same outcome truth the
 * unmark queue consumes ([TrackerRemoveOutcome]). Whole-title marks carry the
 * anime legs too (AniList, Kitsu, MyAnimeList), because a poster mark means
 * every episode there as well.
 */
enum class TrackerMarkLeg(val displayName: String) {
    SIMKL("Simkl"),
    MDBLIST("MDBList"),
    TRAKT("Trakt"),
    BINGECAT("BingeCat"),
    ANILIST("AniList"),
    KITSU("Kitsu"),
    MAL("MyAnimeList");

    companion object {
        fun from(value: String?): TrackerMarkLeg? = entries.firstOrNull { it.name == value }
    }
}

@Serializable
data class PendingTrackerMark(
    val leg: String = "",
    val parentId: String = "",
    val tmdbId: Int? = null,
    val title: String? = null,
    val mediaType: String = "",
    val altIds: List<String> = emptyList(),
    val season: Int = 1,
    val totalEpisodes: Int? = null,
    val profileId: String = "",
    val enqueuedAt: Long = 0L,
    val attempts: Int = 0,
    val lastAttemptAt: Long = 0L,
    val lastError: String? = null,
    val holdUntil: Long = 0L,
    val lastOutcome: String? = null,
    val lastDetail: String? = null
) {
    val legOrNull: TrackerMarkLeg? get() = TrackerMarkLeg.from(leg)

    val allIds: List<String>
        get() = (listOf(parentId) + altIds)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    val targetKey: String get() = "$leg|$parentId"
}

internal object PendingTrackerMarkRules {
    const val MAX_ATTEMPTS = 6
    val BACKOFF_MS: List<Long> = listOf(1L, 5L, 30L, 120L, 720L).map { it * 60_000L }

    fun backoffFor(attempts: Int): Long =
        BACKOFF_MS[(attempts - 1).coerceIn(0, BACKOFF_MS.lastIndex)]

    fun dueAt(entry: PendingTrackerMark): Long {
        val retryAt = if (entry.attempts <= 0) 0L else entry.lastAttemptAt + backoffFor(entry.attempts)
        return maxOf(retryAt, entry.holdUntil)
    }

    fun isDue(entry: PendingTrackerMark, nowMs: Long): Boolean = nowMs >= dueAt(entry)

    fun isSpent(entry: PendingTrackerMark): Boolean = entry.attempts >= MAX_ATTEMPTS

    fun coalesce(pending: List<PendingTrackerMark>, incoming: PendingTrackerMark): List<PendingTrackerMark> {
        val index = pending.indexOfFirst {
            it.targetKey == incoming.targetKey && it.profileId == incoming.profileId
        }
        if (index < 0) return pending + incoming
        val previous = pending[index]
        return pending.toMutableList().apply {
            this[index] = incoming.copy(
                altIds = (previous.altIds + incoming.altIds).distinct(),
                totalEpisodes = incoming.totalEpisodes ?: previous.totalEpisodes,
                enqueuedAt = previous.enqueuedAt,
                attempts = previous.attempts
            )
        }
    }

    fun afterFailure(entry: PendingTrackerMark, nowMs: Long, message: String?, detail: String? = null): PendingTrackerMark? =
        if (isSpent(entry)) null
        else entry.copy(
            attempts = entry.attempts + 1,
            lastAttemptAt = nowMs,
            lastError = message,
            lastOutcome = TrackerRemoveOutcome.FAILED.label,
            lastDetail = detail ?: message
        )

    fun heldUntil(
        entry: PendingTrackerMark,
        untilMs: Long,
        outcome: TrackerRemoveOutcome = TrackerRemoveOutcome.NOT_CONFIGURED,
        detail: String? = null
    ): PendingTrackerMark = entry.copy(
        holdUntil = maxOf(entry.holdUntil, untilMs),
        lastOutcome = outcome.label,
        lastDetail = detail ?: entry.lastDetail
    )
}
