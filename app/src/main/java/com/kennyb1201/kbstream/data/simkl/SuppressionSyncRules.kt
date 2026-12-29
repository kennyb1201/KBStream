package com.kennyb1201.kbstream.data.simkl

/**
 * One hold/drop suppression key's sync record (Batch B1).
 *
 * [status] is "hold" or "dropped" for an active suppression; [removed] marks a
 * revive tombstone. [stamp] is the edit time of this key, independent of when
 * the payload arrived.
 */
data class SuppressionRecord(
    val status: String? = null,
    val stamp: Long = 0L,
    val removed: Boolean = false
) {
    val isActive: Boolean get() = !removed && SimklStatusRules.reasonWord(status) != null
}

/** Per-key merge for hold/drop suppression sync (Batch B1). */
object SuppressionSyncRules {

    const val MAX_FUTURE_SKEW_MS = 5 * 60_000L

    fun merge(
        local: Map<String, SuppressionRecord>,
        remote: Map<String, SuppressionRecord>,
        nowMs: Long = System.currentTimeMillis(),
        futureSkewMs: Long = MAX_FUTURE_SKEW_MS
    ): Map<String, SuppressionRecord> {
        if (local.isEmpty() && remote.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, SuppressionRecord>(local.size + remote.size)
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
                localRecord.removed -> localRecord
                remoteRecord.removed -> remoteRecord
                else -> localRecord
            }
        }
        return pruneTombstones(out, nowMs)
    }

    /** Batch I5: one retention horizon for suppression tombstones. */
    fun pruneTombstones(
        records: Map<String, SuppressionRecord>,
        nowMs: Long = System.currentTimeMillis(),
        retentionMs: Long = com.kennyb1201.kbstream.data.sync.TombstoneHorizon.RETENTION_MS
    ): Map<String, SuppressionRecord> =
        records.filterValues { record ->
            !record.removed ||
                !com.kennyb1201.kbstream.data.sync.TombstoneHorizon.isExpired(
                    record.stamp,
                    nowMs,
                    retentionMs
                )
        }

    /** Active suppression word per key (legacy map used by Home). */
    fun activeMap(records: Map<String, SuppressionRecord>): Map<String, String> =
        buildMap {
            records.forEach { (key, record) ->
                if (record.isActive) {
                    val word = SimklStatusRules.reasonWord(record.status) ?: return@forEach
                    put(key, word)
                }
            }
        }

    /**
     * Batch B2: active keys whose Simkl status is known and is no longer a
     * hold/drop. A null/blank answer is "no answer" and keeps the suppression.
     */
    fun keysLiftedBySimklStatus(
        records: Map<String, SuppressionRecord>,
        statusByKey: Map<String, String?>
    ): Set<String> =
        buildSet {
            records.forEach { (key, record) ->
                if (!record.isActive) return@forEach
                val status = statusByKey[key]?.trim()?.lowercase()
                if (!status.isNullOrBlank() && SimklStatusRules.reasonWord(status) == null) {
                    add(key)
                }
            }
        }

    /** Parse Home's namespaced `parent:<type>:<id>` suppression key. */
    fun parseParentKey(key: String): SimklKeyQuery? {
        val parts = key.split(':')
        if (parts.size < 3 || parts[0] != "parent") return null
        val type = parts[1].takeIf { it == "movie" || it == "series" } ?: return null
        return when {
            parts.size == 3 && parts[2].startsWith("tt") ->
                SimklKeyQuery(type, imdbId = parts[2])
            parts.size == 4 && parts[2] == "tmdb" ->
                SimklKeyQuery(type, tmdbId = parts[3].toIntOrNull()?.takeIf { it > 0 })
            parts.size == 4 && parts[2] == "simkl" ->
                SimklKeyQuery(type, simklId = parts[3].toIntOrNull()?.takeIf { it > 0 })
            else -> null
        }
    }

    private fun SuppressionRecord.clamped(nowMs: Long, futureSkewMs: Long): SuppressionRecord =
        copy(stamp = stamp.coerceAtMost(nowMs + futureSkewMs))
}

/** One parsed suppression key for the Simkl status revalidation read. */
data class SimklKeyQuery(
    val mediaType: String,
    val imdbId: String? = null,
    val tmdbId: Int? = null,
    val simklId: Int? = null
)
