package com.kennyb1201.kbstream.data.watched

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Coalesces bursts of [WatchStateUpdate]s into one window (spec 2026-12-16,
 * F14b).
 *
 * A bulk season mark or import emits hundreds of bus events in a few
 * milliseconds. Copying and publishing both badge sets for every event made
 * Home and Search pay a copy plus two StateFlow writes per event on Main.
 * Pending updates are kept last-write-wins per key until the 50 ms window
 * closes, then one batch is applied with one copy/publish. A single mark still
 * paints inside one 50 ms window (sub-perceptual), and a profile switch clears
 * the pending old-profile batch instead of letting it land on the new profile.
 */
internal class WatchStateCoalescerWindow(
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private val pending = LinkedHashMap<String, WatchStateUpdate>()
    private var windowStartMs: Long? = null

    /** Adds [update]; a later update for the same key replaces the earlier one. */
    @Synchronized
    fun offer(update: WatchStateUpdate) {
        pending[update.key] = update
        if (windowStartMs == null) windowStartMs = clockMs()
    }

    /** Milliseconds until the current window can drain; 0 when none is open. */
    @Synchronized
    fun delayUntilReadyMs(): Long {
        val start = windowStartMs ?: return 0L
        return (start + windowMs - clockMs()).coerceAtLeast(0L)
    }

    /** The batch if the window closed, else empty. Draining starts a new window. */
    @Synchronized
    fun drainIfReady(): List<WatchStateUpdate> {
        if (pending.isEmpty()) {
            windowStartMs = null
            return emptyList()
        }
        val start = windowStartMs
        if (start != null && clockMs() < start + windowMs) return emptyList()
        val batch = pending.values.toList()
        pending.clear()
        windowStartMs = null
        return batch
    }

    /** Drops pending updates, for a profile switch. */
    @Synchronized
    fun clear() {
        pending.clear()
        windowStartMs = null
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 50L
    }
}

/**
 * Applies a coalesced batch in one pass. Returns the new watched/partial pair,
 * or null when the final sets are unchanged (a no-op burst publishes nothing).
 */
internal fun applyWatchStateBatch(
    watched: Set<String>,
    partial: Set<String>,
    updates: List<WatchStateUpdate>
): Pair<Set<String>, Set<String>>? {
    val nextWatched = watched.toMutableSet()
    val nextPartial = partial.toMutableSet()
    updates.forEach { update ->
        if (update.isWatched) {
            nextWatched.add(update.key)
        } else {
            nextWatched.remove(update.key)
        }
        if (update.isPartiallyWatched) {
            nextPartial.add(update.key)
        } else {
            nextPartial.remove(update.key)
        }
    }
    if (nextWatched == watched && nextPartial == partial) return null
    return nextWatched to nextPartial
}

/**
 * Shared collector for Home and Search. Starts the bus collector, clears the
 * pending window when [profileChanges] emits, and calls [onBatch] at most once
 * per [windowMs] window. Cancelling the returned job cancels the collector.
 */
internal fun CoroutineScope.launchWatchStateUpdates(
    profileChanges: Flow<*>? = null,
    windowMs: Long = WatchStateCoalescerWindow.DEFAULT_WINDOW_MS,
    onBatch: suspend (List<WatchStateUpdate>) -> Unit
): Job = launch {
    val coalescer = WatchStateCoalescerWindow(windowMs)
    val signal = Channel<Unit>(Channel.CONFLATED)
    val busJob = launch {
        WatchStateBus.updates.collect { update ->
            coalescer.offer(update)
            signal.trySend(Unit)
        }
    }
    val profileJob = profileChanges?.let { flow ->
        launch {
            flow.collect {
                coalescer.clear()
            }
        }
    }
    try {
        for (ready in signal) {
            while (isActive) {
                val waitMs = coalescer.delayUntilReadyMs()
                if (waitMs > 0L) delay(waitMs)
                val batch = coalescer.drainIfReady()
                if (batch.isNotEmpty()) onBatch(batch)
                // Either a batch was published, or a profile switch cleared the
                // window. Wait for the next event after one window.
                break
            }
        }
    } finally {
        busJob.cancel()
        profileJob?.cancel()
    }
}
