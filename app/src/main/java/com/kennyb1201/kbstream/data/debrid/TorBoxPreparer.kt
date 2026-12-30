package com.kennyb1201.kbstream.data.debrid

import android.content.Context
import com.kennyb1201.kbstream.data.addon.Stream
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Background link preparer for the source picker.
 *
 * When the picker opens, the top candidate(s) are resolved ahead of the press
 * so the CDN link is often already in the resolver's link memo by the time the
 * viewer selects a row. The preparer is deliberately small:
 *
 *  - at most [MAX_TOP_CANDIDATES] rows per picker open;
 *  - one bounded attempt per row, inside an overall budget;
 *  - [PER_MINUTE] / [PER_HOUR] request budget;
 *  - cached-only create-first (`add_only_if_cached=true`), so it can never add
 *    an uncached torrent to the viewer's account.
 */
internal object TorBoxPreparer {

    /** How many top candidates one picker open may pre-resolve. */
    const val MAX_TOP_CANDIDATES = 2

    /** Per-candidate ceiling, matching the resolver's own background bound. */
    const val CANDIDATE_BUDGET_MS = TorBoxResolve.BACKGROUND_PREPARE_BUDGET_MS

    /** Overall ceiling for one picker-open preparer pass. */
    const val TOTAL_BUDGET_MS = 12_000L

    /** Rate limit: enough for a few picker opens, never a library-wide sweep. */
    const val PER_MINUTE = 6
    const val PER_HOUR = 30

    private val lock = Any()
    private val starts = java.util.ArrayDeque<Long>()

    /** Pure candidate rule: prepared rows in list order, capped. */
    fun topCandidates(
        streams: List<Stream>,
        limit: Int = MAX_TOP_CANDIDATES
    ): List<Stream> = streams
        .asSequence()
        .filter { TorBoxResolve.needsPreparation(it) }
        .take(limit.coerceAtLeast(0))
        .toList()

    private fun acquire(nowMs: Long): Boolean {
        synchronized(lock) {
            while (starts.isNotEmpty() && nowMs - starts.peekFirst() >= 3_600_000L) {
                starts.removeFirst()
            }
            val lastMinute = starts.count { nowMs - it < 60_000L }
            if (lastMinute >= PER_MINUTE || starts.size >= PER_HOUR) return false
            starts.addLast(nowMs)
            return true
        }
    }

    /** Clears the rate window (tests / profile reset). */
    fun resetForTest() {
        synchronized(lock) { starts.clear() }
    }

    /**
     * Pre-resolves the top candidates, answering how many links were ready.
     * Cancellation (picker closed) propagates; failures are fail-soft.
     */
    suspend fun prepareTop(
        context: Context,
        streams: List<Stream>,
        request: TorBoxResolve.TorBoxRequest?
    ): Int {
        val candidates = topCandidates(streams)
        if (candidates.isEmpty()) return 0
        val deadline = System.currentTimeMillis() + TOTAL_BUDGET_MS
        var ready = 0
        for (stream in candidates) {
            val leftMs = deadline - System.currentTimeMillis()
            if (leftMs <= 0L) break
            if (!acquire(System.currentTimeMillis())) break
            val prepared = withTimeoutOrNull(minOf(CANDIDATE_BUDGET_MS, leftMs)) {
                TorBoxResolve.prepareInBackground(context, stream, request)
            }
            if (prepared != null) ready++
        }
        return ready
    }
}
