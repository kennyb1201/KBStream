package com.kennyb1201.kbstream.data.sync

/**
 * One dismissal key's local record (Batch C1/C2).
 *
 * [dismissedAt] is the edit stamp when the card was dismissed; [removedAt] is
 * the edit stamp when the dismissal was re-armed/cleared. Each key carries its
 * own stamp, so payload arrival time is never used as edit recency.
 */
data class DismissalRecord(
    val dismissedAt: Long = 0L,
    val removedAt: Long = 0L
) {
    val isRemoved: Boolean get() = removedAt > 0L && removedAt >= dismissedAt
    val stamp: Long get() = maxOf(dismissedAt, removedAt)
}

/**
 * Per-key merge for Continue Watching dismissals.
 *
 * Two devices dismissing different titles offline keep both, and a re-arm
 * tombstone on one device is not reinstated by a sibling's older active
 * record. Future timestamps are clamped to [nowMs] plus [futureSkewMs] so a
 * fast-clock sibling cannot pin an entry forever.
 */
object DismissalSyncRules {

    const val MAX_FUTURE_SKEW_MS = 5 * 60_000L

    fun clampStamp(stamp: Long, nowMs: Long, futureSkewMs: Long = MAX_FUTURE_SKEW_MS): Long =
        stamp.coerceAtMost(nowMs + futureSkewMs)

    /**
     * Merge local and remote records per key. The newer edit stamp wins; on a
     * tie a removal tombstone wins over an active dismissal.
     */
    fun merge(
        local: Map<String, DismissalRecord>,
        remote: Map<String, DismissalRecord>,
        nowMs: Long = System.currentTimeMillis(),
        futureSkewMs: Long = MAX_FUTURE_SKEW_MS
    ): Map<String, DismissalRecord> {
        if (local.isEmpty() && remote.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, DismissalRecord>(local.size + remote.size)
        val keys = LinkedHashSet<String>(local.keys).apply { addAll(remote.keys) }
        for (key in keys) {
            val localRecord = local[key]?.clamped(nowMs, futureSkewMs)
            val remoteRecord = remote[key]?.clamped(nowMs, futureSkewMs)
            out[key] = when {
                localRecord == null && remoteRecord == null -> continue
                localRecord == null -> remoteRecord!!
                remoteRecord == null -> localRecord
                localRecord.stamp > remoteRecord.stamp -> localRecord
                remoteRecord.stamp > localRecord.stamp -> remoteRecord
                localRecord.isRemoved -> localRecord
                remoteRecord.isRemoved -> remoteRecord
                else -> localRecord
            }
        }
        // Batch I5: one retention horizon for dismissal tombstones.
        return TombstoneHorizon.prune(
            out,
            stampOf = { it.removedAt },
            keep = { !it.isRemoved },
            nowMs = nowMs
        )
    }

    /** Batch I5: GC expired tombstones before a merge or publish. */
    fun pruneTombstones(
        records: Map<String, DismissalRecord>,
        nowMs: Long = System.currentTimeMillis()
    ): Map<String, DismissalRecord> =
        TombstoneHorizon.prune(
            records,
            stampOf = { it.removedAt },
            keep = { !it.isRemoved },
            nowMs = nowMs
        )

    /** Split merged records into the live dismissal epoch map and tombstones. */
    fun activeMap(records: Map<String, DismissalRecord>): Map<String, Long> =
        records.filterValues { !it.isRemoved && it.dismissedAt > 0L }
            .mapValues { it.value.dismissedAt }

    fun removedMap(records: Map<String, DismissalRecord>): Map<String, Long> =
        records.filterValues { it.isRemoved && it.removedAt > 0L }
            .mapValues { it.value.removedAt }

    private fun DismissalRecord.clamped(nowMs: Long, futureSkewMs: Long): DismissalRecord {
        val dismissed = clampStamp(dismissedAt, nowMs, futureSkewMs)
        val removed = clampStamp(removedAt, nowMs, futureSkewMs)
        return copy(dismissedAt = dismissed, removedAt = removed)
    }
}
