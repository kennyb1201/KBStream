package com.kennyb1201.kbstream.data.update

import java.util.concurrent.atomic.AtomicInteger

/**
 * Whether the app has a foreground activity, and how long it has been away
 * (spec 2026-12-08, F2).
 *
 * The idle gate needs one fact no worker can observe about itself: a
 * WorkManager job runs off the UI, so "am I backgrounded?" has to be recorded
 * while the app is actually in front. The shell enters on start and exits on
 * stop, and the moment of the exit is the grace period's clock.
 *
 * A counter, not a boolean, for the same reason as [PlaybackPresence]: a
 * configuration change or a two-activity hand-over can overlap the two calls.
 */
internal object AppPresence {

    private val foreground = AtomicInteger(0)

    @Volatile
    private var leftForegroundAtMs = 0L

    fun enter() {
        leftForegroundAtMs = 0L
        foreground.incrementAndGet()
    }

    fun exit(nowMs: Long = System.currentTimeMillis()) {
        while (true) {
            val current = foreground.get()
            if (current <= 0) {
                if (leftForegroundAtMs == 0L) leftForegroundAtMs = nowMs
                return
            }
            if (foreground.compareAndSet(current, current - 1)) {
                if (foreground.get() == 0) leftForegroundAtMs = nowMs
                return
            }
        }
    }

    val isForeground: Boolean get() = foreground.get() > 0

    /** How long the app has been out of the foreground, 0 while it is in front. */
    fun backgroundedForMs(nowMs: Long = System.currentTimeMillis()): Long {
        if (isForeground) return 0L
        val left = leftForegroundAtMs
        return if (left <= 0L) 0L else (nowMs - left).coerceAtLeast(0L)
    }

    internal fun reset() {
        foreground.set(0)
        leftForegroundAtMs = 0L
    }
}
