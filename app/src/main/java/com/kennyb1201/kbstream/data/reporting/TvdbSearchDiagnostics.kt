package com.kennyb1201.kbstream.data.reporting

/**
 * One narrow counts-only line per merged search wave's TVDB leg
 * (spec 2026-12-16).
 *
 * Format:
 * `search.tvdb qlen=<n> outcome=ok|failed|parked|timeout|skipped|cache hits=<n>
 * dup=<n> added=<n> kids=<n> digital=<n> unresolved=<n> late=<0|1> ms=<n>`
 *
 * Never contains query text, titles, ids, URLs or credential material.
 */
internal object TvdbSearchDiagnostics {

    private val lock = Any()

    private var last: String? = null

    fun format(
        qlen: Int,
        outcome: String,
        hits: Int = 0,
        dup: Int = 0,
        added: Int = 0,
        kids: Int = 0,
        digital: Int = 0,
        unresolved: Int = 0,
        late: Boolean = false,
        ms: Long = 0L
    ): String = buildString {
        append("search.tvdb qlen=").append(qlen)
        append(" outcome=").append(outcome)
        append(" hits=").append(hits)
        append(" dup=").append(dup)
        append(" added=").append(added)
        append(" kids=").append(kids)
        append(" digital=").append(digital)
        append(" unresolved=").append(unresolved)
        append(" late=").append(if (late) 1 else 0)
        append(" ms=").append(ms.coerceAtLeast(0L))
    }

    fun record(
        qlen: Int,
        outcome: String,
        hits: Int = 0,
        dup: Int = 0,
        added: Int = 0,
        kids: Int = 0,
        digital: Int = 0,
        unresolved: Int = 0,
        late: Boolean = false,
        ms: Long = 0L
    ) {
        val line = format(
            qlen = qlen,
            outcome = outcome,
            hits = hits,
            dup = dup,
            added = added,
            kids = kids,
            digital = digital,
            unresolved = unresolved,
            late = late,
            ms = ms
        )
        synchronized(lock) {
            last = line
        }
    }

    fun line(): String? = synchronized(lock) { last }

    fun reset() {
        synchronized(lock) {
            last = null
        }
    }
}
