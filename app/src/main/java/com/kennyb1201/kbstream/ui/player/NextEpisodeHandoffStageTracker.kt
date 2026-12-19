package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace

/**
 * Shell-owned stage bookkeeping for one pending autoplay launch.
 *
 * The resolve effect records its progress here and the watchdog reads the last
 * stage on timeout. Keyed by instance identity so an older launch can never
 * overwrite or time out a newer pending press.
 */
internal class NextEpisodeHandoffStageTracker {

    private var pending: Any? = null
    private var stage: String = STAGE_NONE
    private var pendingSetNoted = false

    /** Notes the pending set once per instance; returns true if it was new. */
    @Synchronized
    fun begin(pending: Any, label: String): Boolean {
        if (this.pending === pending) return false
        this.pending = pending
        stage = STAGE_PENDING
        pendingSetNoted = true
        PlaybackSessionTrace.note(label)
        return true
    }

    /** Records the latest stage for [pending], ignoring stale launches. */
    @Synchronized
    fun noteStage(pending: Any, stage: String) {
        if (this.pending === pending) this.stage = stage
    }

    /** The last stage recorded for [pending], or "pending" before any. */
    @Synchronized
    fun lastStage(pending: Any): String =
        if (this.pending === pending && stage.isNotBlank()) stage else STAGE_PENDING

    @Synchronized
    fun forget(pending: Any) {
        if (this.pending === pending) {
            this.pending = null
            stage = STAGE_NONE
            pendingSetNoted = false
        }
    }

    fun wasPendingSetNoted(): Boolean = synchronized(this) { pendingSetNoted }

    companion object {
        const val STAGE_NONE = "none"
        const val STAGE_PENDING = "pending"
    }
}
