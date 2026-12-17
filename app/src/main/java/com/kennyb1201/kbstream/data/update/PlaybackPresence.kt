package com.kennyb1201.kbstream.data.update

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether a playback session exists right now, process-wide (spec 2026-12-08,
 * F2).
 *
 * The background updater must never install over a running film, and installing
 * over one is not the engine's problem to avoid - the updater needs to ask a
 * question no player activity can answer for it from another thread. Both
 * players [enter] on start and [exit] on stop, and the count survives the
 * hand-over between them (an engine switch, a source change) where there is
 * briefly no player at all but the viewer is still mid-session.
 *
 * A counter rather than a boolean: two activities can legitimately overlap during
 * a hand-off, and the second one's stop must not clear the first one's claim.
 */
internal object PlaybackPresence {

    private val activeCount = AtomicInteger(0)

    private val activeFlow = MutableStateFlow(false)

    /** Observable form of [isActive], for passes that hold until playback ends. */
    val active: StateFlow<Boolean> = activeFlow.asStateFlow()

    /** A player session started (either engine, live included). */
    fun enter() {
        activeCount.incrementAndGet()
        activeFlow.value = true
    }

    /** A player session stopped. Never goes negative, so a double exit cannot poison it. */
    fun exit() {
        while (true) {
            val current = activeCount.get()
            if (current <= 0) return
            if (activeCount.compareAndSet(current, current - 1)) {
                activeFlow.value = activeCount.get() > 0
                return
            }
        }
    }

    /** Whether any player session is alive. */
    val isActive: Boolean get() = activeCount.get() > 0

    /** Test seam: the counter outlives a test's process otherwise. */
    internal fun reset() {
        activeCount.set(0)
        activeFlow.value = false
    }
}
