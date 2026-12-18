package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.tmdb.KidsPageStats

/**
 * Kids built-in rails self-heal rules (spec 2026-12-18).
 *
 * Pure so classification, retry timing, hold-don't-drop merging and the
 * diagnostics line can be pinned by JVM tests without Home's Android graph.
 */

/** Per-query outcome of one kids leg attempt (Batch A2). */
sealed class KidsRailOutcome {
    abstract val key: String
    abstract val stats: KidsPageStats
    abstract val outcome: String

    data class Hidden(
        override val key: String
    ) : KidsRailOutcome() {
        override val stats: KidsPageStats = KidsPageStats()
        override val outcome: String = "hidden"
    }

    data class Built(
        override val key: String,
        override val stats: KidsPageStats,
        val partial: Boolean
    ) : KidsRailOutcome() {
        override val outcome: String = if (partial) "partial" else "built"
    }

    data class LegitEmpty(
        override val key: String,
        override val stats: KidsPageStats
    ) : KidsRailOutcome() {
        override val outcome: String = "legit-empty"
    }

    data class FetchFailed(
        override val key: String,
        override val stats: KidsPageStats,
        val reason: String
    ) : KidsRailOutcome() {
        override val outcome: String = "fetch-failed"
    }
}

/** Classification table from Batch A2; no Android types. */
object KidsRailClassifier {

    fun classify(
        key: String,
        stats: KidsPageStats,
        kept: Int,
        thrown: Boolean = false
    ): KidsRailOutcome {
        if (thrown) return KidsRailOutcome.FetchFailed(key, stats, "fetch")
        if (kept > 0) {
            val partial = stats.fetchFailed ||
                stats.certFailed > 0 ||
                stats.timedOut
            return KidsRailOutcome.Built(key, stats.copy(kept = kept), partial)
        }
        if (stats.fetchFailed || stats.certFailed > 0 || stats.timedOut) {
            val reason = when {
                stats.timedOut -> "timeout"
                stats.fetchFailed && stats.parked -> "park"
                stats.fetchFailed -> "fetch"
                else -> "cert"
            }
            return KidsRailOutcome.FetchFailed(key, stats, reason)
        }
        return KidsRailOutcome.LegitEmpty(key, stats)
    }
}

/** Backoff + park-aware retry schedule (Batch B2). Deterministic, no jitter. */
object KidsRailRetryPolicy {
    val BACKOFF_MS: LongArray = longArrayOf(15_000L, 30_000L, 60_000L, 120_000L, 300_000L)
    const val WATCHDOG_FIRST_MS = 60_000L
    const val PARK_MARGIN_MS = 2_000L

    /** [attempt] is zero-based; the cap repeats every 300s. */
    fun backoffMs(attempt: Int): Long =
        BACKOFF_MS[attempt.coerceIn(0, BACKOFF_MS.lastIndex)]

    fun delayMs(attempt: Int, parked: Boolean, parkRemainingMs: Long): Long {
        val base = backoffMs(attempt)
        return if (parked) maxOf(base, parkRemainingMs.coerceAtLeast(0L) + PARK_MARGIN_MS) else base
    }

    /** A failed parked attempt does not consume a backoff step. */
    fun nextAttempt(attempt: Int, parkedFailure: Boolean): Int =
        if (parkedFailure) attempt else attempt + 1

    fun nextDelayFromOutcomes(
        outcomes: List<KidsRailOutcome>,
        attempt: Int,
        parked: Boolean,
        parkRemainingMs: Long
    ): Long? {
        if (outcomes.none { it is KidsRailOutcome.FetchFailed }) return null
        return delayMs(attempt, parked, parkRemainingMs)
    }
}

/**
 * Snapshot merge-by-key for a kids leg with failed keys (Batch C2).
 *
 * Fresh rows win for keys the leg answered/built. Failed keys keep their
 * previous snapshot row byte-for-byte. Other keys keep today's replace rule.
 */
object KidsRailSnapshotMerge {
    fun merge(
        previous: List<Rail>,
        fresh: List<Rail>,
        failedKeys: Set<String>,
        keyOf: (Rail) -> String
    ): List<Rail> {
        if (failedKeys.isEmpty()) return fresh
        val freshByKey = fresh.associateBy(keyOf)
        val previousByKey = previous.associateBy(keyOf)
        val ordered = LinkedHashMap<String, Rail>()
        previous.forEach { rail ->
            val key = keyOf(rail)
            val replacement = freshByKey[key]
            when {
                replacement != null -> ordered[key] = replacement
                key in failedKeys -> ordered[key] = rail
            }
        }
        fresh.forEach { rail ->
            val key = keyOf(rail)
            ordered.putIfAbsent(key, rail)
        }
        // A previous failed row that was not in the previous list cannot be
        // held; everything else was visited above.
        previousByKey.keys.forEach { key ->
            if (key in failedKeys && key !in ordered) {
                previousByKey[key]?.let { ordered[key] = it }
            }
        }
        return ordered.values.toList()
    }
}

/** Batch D1 diagnostics formatter: bounded, one line per query, max six. */
object KidsRailDiagnostics {
    fun format(
        ceiling: Int?,
        attempt: Int,
        outcomes: List<KidsRailOutcome>,
        nextRetryInMs: Long?,
        reason: String?
    ): String {
        val visible = outcomes.count { it !is KidsRailOutcome.Hidden }
        val built = outcomes.count { it is KidsRailOutcome.Built }
        val failed = outcomes.count { it is KidsRailOutcome.FetchFailed }
        val hidden = outcomes.count { it is KidsRailOutcome.Hidden }
        val head = StringBuilder()
            .append("kids.rails: profile=kids(ceil=")
            .append(ceiling ?: 0)
            .append(") attempt=")
            .append(attempt)
            .append(" visible=")
            .append(visible)
            .append(" built=")
            .append(built)
            .append(" failed=")
            .append(failed)
            .append(" hidden=")
            .append(hidden)
        if (nextRetryInMs != null) {
            head.append(" nextRetryIn=")
                .append((nextRetryInMs + 999L) / 1000L)
                .append('s')
        } else {
            head.append(" nextRetryIn=none")
        }
        if (reason != null) head.append(" reason=").append(reason)
        val lines = ArrayList<String>()
        lines += head.toString()
        outcomes.take(6).forEach { outcome ->
            val stats = outcome.stats
            lines += "  ${outcome.key}[raw=${stats.raw} kept=${stats.kept} " +
                "pages=${stats.pages} certFail=${stats.certFailed} " +
                "certUnknown=${stats.certUnknown} parked=${if (stats.parked) 1 else 0} " +
                "outcome=${outcome.outcome}]"
        }
        return lines.joinToString("\n")
    }
}

/** Latest diagnostics text for COPY DIAGNOSTICS; null until a kids leg ran. */
object KidsRailDiagStore {
    @Volatile
    private var latest: String? = null

    fun record(line: String) {
        latest = line
    }

    fun clear() {
        latest = null
    }

    fun line(): String? = latest
}
