package com.kennyb1201.kbstream.ui.detail

/**
 * Deduped gate trace for one Detail delivery effect (CW splash fix, Batch A).
 *
 * Recomposition re-runs the delivery effect many times while a press waits for
 * metadata, episodes, resume or the stream root id. Only a CHANGE of the
 * holding gate is worth a ring line, so a paste's last `prephase: waiting`
 * line names where the press parked without evicting the handoff chain.
 */
internal class DetailPrephaseGateTrace(
    private val noteLine: (String) -> Unit = {
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(it)
    }
) {
    private var lastGate: String? = null
    private var lastLine: String? = null
    private var pendingDetail: String? = null

    /** Attaches shape facts to the next [note] line for [gate]. */
    fun detail(detail: String) {
        pendingDetail = detail
    }

    fun note(gate: String, onGate: (String) -> Unit = {}) {
        val detail = pendingDetail
        pendingDetail = null
        val line = "prephase: waiting gate=$gate" + if (detail.isNullOrBlank()) "" else " $detail"
        if (lastGate == gate && lastLine == line) return
        lastGate = gate
        lastLine = line
        noteLine(line)
        onGate(gate)
    }

    fun reset() {
        lastGate = null
        lastLine = null
        pendingDetail = null
    }
}
