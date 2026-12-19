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

    fun note(gate: String, onGate: (String) -> Unit = {}) {
        if (lastGate == gate) return
        lastGate = gate
        noteLine("prephase: waiting gate=$gate")
        onGate(gate)
    }

    fun reset() {
        lastGate = null
    }
}
