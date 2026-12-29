package com.kennyb1201.kbstream.data.sync

/**
 * Batch I5: one retention horizon for history, dismissal and suppression
 * tombstones (Sync I horizon, consumed rather than forked).
 *
 * Tombstones exist long enough to outlive an offline sibling's replay, then
 * go. Keeping them forever lets a long-lived profile accumulate one entry per
 * delete; dropping them too early lets a stale sibling resurrect a delete.
 */
object TombstoneHorizon {

    /** 30 days, the same horizon profile tombstones use. */
    const val RETENTION_MS: Long = 30L * 24 * 60 * 60 * 1000L

    fun isExpired(
        stampMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        retentionMs: Long = RETENTION_MS
    ): Boolean = stampMs > 0L && nowMs - stampMs > retentionMs

    fun <T> prune(
        entries: Map<String, T>,
        stampOf: (T) -> Long,
        keep: (T) -> Boolean = { true },
        nowMs: Long = System.currentTimeMillis(),
        retentionMs: Long = RETENTION_MS
    ): Map<String, T> =
        entries.filterValues { value ->
            keep(value) || !isExpired(stampOf(value), nowMs, retentionMs)
        }
}
