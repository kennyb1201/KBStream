package com.kennyb1201.kbstream.ui.search

/**
 * Per-process throttle for the exported voice-search activity.
 *
 * Any installed app can send search or play intents to the activity, and a
 * play intent can spend up to 8 seconds on TMDB lookups. A small sliding window
 * keeps normal remote use (and the assistant's retry) working while stopping a
 * flood of prompts and lookups.
 */
internal object VoiceSearchRateLimit {

    const val WINDOW_MS = 10_000L

    const val MAX_REQUESTS = 5

    private val timestamps = ArrayDeque<Long>()

    @Synchronized
    fun allow(nowMs: Long): Boolean {
        while (timestamps.isNotEmpty() && nowMs - timestamps.first() >= WINDOW_MS) {
            timestamps.removeFirst()
        }
        if (timestamps.size >= MAX_REQUESTS) return false
        timestamps.addLast(nowMs)
        return true
    }

    fun allow(): Boolean = allow(System.nanoTime() / 1_000_000L)

    @Synchronized
    fun resetForTest() {
        timestamps.clear()
    }
}
