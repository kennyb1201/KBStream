package com.kennyb1201.kbstream.data.sync

import kotlinx.serialization.json.JsonObject

/**
 * Sync discipline while a player session is alive (spec 2026-12-16, F10).
 *
 * A progress save every few seconds used to flush the outbox and remote
 * history/watched rows used to write Room mid-playback, feeding the Home CW
 * merge on the device that is decoding. Flush and realtime applies hold until
 * the session ends, with three escape hatches: completion writes flush
 * immediately, the hold is capped so a long film still syncs eventually, and
 * sign-in/restore pulls never pass through this gate.
 */
internal object SyncPlaybackHold {

    /** Longest a playback session may hold the outbox before one flush lands. */
    const val FLUSH_HOLD_CAP_MS = 5L * 60_000L

    /** Foreground pulls wait past the first frame instead of racing it. */
    const val FOREGROUND_PULL_DELAY_MS = 2_000L

    /** Realtime history/watched rows kept while playing; overflow falls back to a pull. */
    const val REMOTE_QUEUE_LIMIT = 256

    enum class FlushDecision { ALLOW, HOLD }

    /**
     * Whether a flush may spend network now.
     *
     * Completion is urgent and always allowed. Outside playback everything is
     * allowed. During playback the hold lifts at [FLUSH_HOLD_CAP_MS].
     */
    fun flushDecision(
        playbackActive: Boolean,
        heldForMs: Long,
        urgent: Boolean
    ): FlushDecision =
        if (!playbackActive || urgent || heldForMs >= FLUSH_HOLD_CAP_MS) {
            FlushDecision.ALLOW
        } else {
            FlushDecision.HOLD
        }

    /** Delay before a foreground pull runs, so it never races the first frame. */
    fun foregroundPullDelayMs(): Long = FOREGROUND_PULL_DELAY_MS

    /** History/watched realtime rows hold while a player session exists. */
    fun shouldHoldRemoteApply(playbackActive: Boolean): Boolean = playbackActive
}

/**
 * Newest-wins coalescing queue for realtime history/watched rows received while
 * playback is active. A row replaces any earlier row for the same table+key.
 * Overflow clears the queue (the caller triggers a full pull on exit instead of
 * applying a partial window).
 */
internal class RemoteChangeQueue(private val limit: Int = SyncPlaybackHold.REMOTE_QUEUE_LIMIT) {

    internal data class Entry(
        val table: String,
        val key: String,
        val record: JsonObject
    )

    private val entries = LinkedHashMap<String, Entry>()

    val size: Int get() = entries.size

    /**
     * Offers [entry]. Returns false when the cap would be exceeded: the queue
     * is cleared and the caller must plan a pull on exit.
     */
    @Synchronized
    fun offer(entry: Entry): Boolean {
        val id = entry.table + "\u0000" + entry.key
        val existing = entries.remove(id)
        if (existing == null && entries.size >= limit) {
            entries.clear()
            return false
        }
        entries[id] = entry
        return true
    }

    /** Removes and returns every queued entry in arrival order. */
    @Synchronized
    fun drain(): List<Entry> {
        val out = entries.values.toList()
        entries.clear()
        return out
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }
}
