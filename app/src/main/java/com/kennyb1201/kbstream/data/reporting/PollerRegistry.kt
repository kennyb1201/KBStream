package com.kennyb1201.kbstream.data.reporting

/**
 * What each repeating poll in the app is doing, and when it last fired (spec
 * 2026-12-08: polling only while visible).
 *
 * The field problem was never "the app polls" - it is that a viewer cannot tell
 * from a paste which loop was still running after they left a screen, so a
 * battery or data complaint had no answer and every poller looked equally
 * guilty. This holds one entry per poller the app owns, so the diagnostics
 * report can say, for each of them, its name, its interval, whether it is
 * running, and how long ago it last fired.
 *
 * A fixed catalogue rather than whatever has registered: a line that only lists
 * the pollers that have run cannot say "the guide watchdog is stopped", which is
 * exactly the sentence a paste is read for. A name that is not in the catalogue
 * is ignored, so a typo in a caller cannot invent a poller.
 *
 * The state is written from whatever thread owns the loop and read by the
 * diagnostics builder on another, so every access is under one lock - and the
 * work done inside it is a map write, never a fetch.
 */
internal object PollerRegistry {

    /** The app's repeating polls, in the order the report reads them out. */
    private val catalogue = listOf(
        Poller("sports-hub", 30_000L),
        Poller("live-scores", 30_000L),
        Poller("epg-watchdog", 5_000L)
    )

    private class Poller(val name: String, val intervalMs: Long)

    private data class State(
        val running: Boolean = false,
        /** 0 means "has not fired since the app started". */
        val lastFireAtMs: Long = 0L
    )

    private val lock = Any()

    private val states = HashMap<String, State>()

    /** The poller's loop exists and may fire. */
    fun start(name: String) {
        synchronized(lock) {
            if (catalogue.none { it.name == name }) return
            states[name] = (states[name] ?: State()).copy(running = true)
        }
    }

    /** The poller's loop is gone: no interval, no wake-up, no request. */
    fun stop(name: String) {
        synchronized(lock) {
            if (catalogue.none { it.name == name }) return
            states[name] = (states[name] ?: State()).copy(running = false)
        }
    }

    /** One pass ran, now. */
    fun fire(name: String, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            if (catalogue.none { it.name == name }) return
            states[name] = State(running = true, lastFireAtMs = nowMs)
        }
    }

    fun isRunning(name: String): Boolean = synchronized(lock) {
        states[name]?.running == true
    }

    /**
     * The one line the diagnostics report carries: every poller, its interval,
     * whether it is running, and how long ago it fired.
     *
     * Formatted here rather than in the report so a test can pin it, and so the
     * paste reads the same wherever it is taken.
     */
    fun line(nowMs: Long = System.currentTimeMillis()): String {
        val parts = synchronized(lock) {
            catalogue.map { poller ->
                val state = states[poller.name] ?: State()
                buildString {
                    append(poller.name)
                    append(' ')
                    append(seconds(poller.intervalMs))
                    append(if (state.running) " running" else " stopped")
                    append(" last ")
                    append(if (state.lastFireAtMs <= 0L) "never" else ago(nowMs - state.lastFireAtMs))
                }
            }
        }
        return "pollers: " + parts.joinToString(" | ")
    }

    /** Tests only: forget every state, so one case cannot set up the next. */
    internal fun reset() {
        synchronized(lock) { states.clear() }
    }

    private fun seconds(ms: Long): String = "${ms / 1000}s"

    private fun ago(ms: Long): String = when {
        ms < 0L -> "0s ago"
        ms < 60_000L -> "${ms / 1000}s ago"
        ms < 3_600_000L -> "${ms / 60_000L}m ago"
        else -> "${ms / 3_600_000L}h ago"
    }
}
