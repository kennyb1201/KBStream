package com.kennyb1201.kbstream.data.debrid

import android.content.Context
import com.kennyb1201.kbstream.data.addon.Stream
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pre-resolves the rows at the top of a fresh picker, so a press starts from a
 * warm link instead of paying the whole TorBox chain (spec round 2, F1/F5).
 *
 * The preparer is deliberately small:
 *
 *  - at most [MAX_TOP_CANDIDATES] rows per picker open, run IN PARALLEL;
 *  - one bounded attempt per row, inside an overall budget;
 *  - raised [PER_MINUTE] / [PER_HOUR] request budget for picker opens;
 *  - cached-only create-first (`add_only_if_cached=true`), so it can never add
 *    an uncached torrent to the viewer's account.
 *
 * Kenny ruling 2027-01-01 (Batch C): top three, parallel, raised rate, and the
 * top row's warm link is the one a press reuses.
 */
internal object TorBoxPreparer {

    /** How many top candidates one picker open may pre-resolve. */
    const val MAX_TOP_CANDIDATES = 3

    /** Per-candidate ceiling, matching the resolver's own background bound. */
    const val CANDIDATE_BUDGET_MS = TorBoxResolve.BACKGROUND_PREPARE_BUDGET_MS

    /** Overall ceiling for one picker-open preparer pass. */
    const val TOTAL_BUDGET_MS = 12_000L

    /** Rate limit: enough for picker opens and top rows, never a library sweep. */
    const val PER_MINUTE = 30
    const val PER_HOUR = 180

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
     * Pre-resolves the top candidates IN PARALLEL, answering how many links
     * were ready. Cancellation (picker closed) propagates; failures are
     * fail-soft and each candidate has its own bounded slice.
     */
    suspend fun prepareTop(
        context: Context,
        streams: List<Stream>,
        request: TorBoxResolve.TorBoxRequest?
    ): Int {
        // Background registration is gated by the account-write setting and
        // kids profiles may never register torrents (C2).
        if (!com.kennyb1201.kbstream.data.settings.AppPreferences
                .getTorboxResolveCreate(context)
        ) return 0
        if (TorBoxResolve.isKidsProfile(context)) return 0
        val candidates = topCandidates(streams)
        if (candidates.isEmpty()) return 0
        val deadline = System.currentTimeMillis() + TOTAL_BUDGET_MS
        val started = candidates.filter { acquire(System.currentTimeMillis()) }
        if (started.isEmpty()) return 0
        return withTimeoutOrNull(TOTAL_BUDGET_MS) {
            coroutineScope {
                started.map { stream ->
                    async {
                        val leftMs = deadline - System.currentTimeMillis()
                        if (leftMs <= 0L) return@async false
                        withTimeoutOrNull(minOf(CANDIDATE_BUDGET_MS, leftMs)) {
                            TorBoxResolve.prepareInBackground(context, stream, request) != null
                        } ?: false
                    }
                }.awaitAll().count { it }
            }
        } ?: 0
    }

    /**
     * Batch C: warm the top row's link ahead of a press. The normal picker-open
     * [prepareTop] already starts this for the top three; this helper is the
     * explicit one-row entry used by surfaces that only need the head.
     */
    suspend fun warmTopRow(
        context: Context,
        streams: List<Stream>,
        request: TorBoxResolve.TorBoxRequest?
    ): Stream? {
        if (!com.kennyb1201.kbstream.data.settings.AppPreferences
                .getTorboxResolveCreate(context)
        ) return null
        if (TorBoxResolve.isKidsProfile(context)) return null
        val top = topCandidates(streams, limit = 1).firstOrNull() ?: return null
        if (!acquire(System.currentTimeMillis())) return null
        return withTimeoutOrNull(CANDIDATE_BUDGET_MS) {
            TorBoxResolve.prepareInBackground(context, top, request)
        }
    }
}
