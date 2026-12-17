package com.kennyb1201.kbstream.data.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The priority lanes one Home TMDB lookup can run in (smoothness round 2, F8).
 *
 * The single FIFO semaphore let background tracker and verdict work queue in
 * front of the rows the viewer is looking at. Lanes make the on-screen work
 * first, and aging keeps the background from starving.
 */
enum class TmdbLane(val priority: Int) {
    /** Hero, Continue Watching and the rows on screen. */
    ON_SCREEN(0),
    /** Pinned "Top ... Today" and kids rails. */
    PINNED(1),
    /** Tracker next-up legs (Trakt, Simkl, MDBList, BingeCat). */
    TRACKER_TAIL(2),
    /** Upcoming repair, verdicts and other behind-the-screen work. */
    BACKGROUND(3)
}

/**
 * A bounded permit gate with priority lanes and aging.
 *
 * Within one lane waiters are served FIFO. Across lanes the lowest
 * [TmdbLane.priority] wins, except that a waiter gains one lane of priority
 * for every [agingStepMs] it has waited, so a background waiter reaches the
 * front in a bounded time instead of starving behind a steady stream of
 * on-screen work.
 *
 * Cancellation is safe: a cancelled waiter is removed from the queue, or, if
 * it was already granted a permit, the permit is handed to the next waiter.
 */
internal class PriorityLaneGate(
    permits: Int,
    private val agingStepMs: Long = 250L,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {

    private data class Waiter(
        val lane: TmdbLane,
        val seq: Long,
        val enqueuedAtMs: Long,
        val granted: CompletableDeferred<Unit>
    )

    private val mutex = Mutex()
    private var available = permits.coerceAtLeast(1)
    private var nextSeq = 0L
    private val waiters = ArrayList<Waiter>()

    suspend fun <T> withPermit(lane: TmdbLane, block: suspend () -> T): T {
        acquire(lane)
        try {
            return block()
        } finally {
            release()
        }
    }

    private suspend fun acquire(lane: TmdbLane) {
        val immediate = mutex.withLock {
            if (available > 0 && waiters.isEmpty()) {
                available--
                true
            } else {
                false
            }
        }
        if (immediate) return

        val waiter = mutex.withLock {
            val created = Waiter(lane, nextSeq++, nowMs(), CompletableDeferred())
            if (available > 0) {
                available--
                created.granted.complete(Unit)
            } else {
                waiters.add(created)
            }
            created
        }
        try {
            waiter.granted.await()
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            val wasGranted = mutex.withLock {
                if (waiters.remove(waiter)) {
                    false
                } else {
                    // Granted between the cancellation and this lock: hand the
                    // permit back so it is not lost.
                    grantNextLocked()
                    true
                }
            }
            if (wasGranted) {
                // The permit was already handed to us; release it.
                release()
            }
            throw cancellation
        }
    }

    private suspend fun release() {
        mutex.withLock {
            available++
            grantNextLocked()
        }
    }

    /** Grants one waiting permit if one is free. Caller holds [mutex]. */
    private fun grantNextLocked() {
        if (available <= 0 || waiters.isEmpty()) return
        val now = nowMs()
        val next = waiters.minWithOrNull(
            compareBy<Waiter> { effectivePriority(it, now) }.thenBy { it.seq }
        ) ?: return
        waiters.remove(next)
        available--
        next.granted.complete(Unit)
    }

    private fun effectivePriority(waiter: Waiter, now: Long): Int {
        val waited = (now - waiter.enqueuedAtMs).coerceAtLeast(0L)
        val boost = (waited / agingStepMs).toInt()
        return (waiter.lane.priority - boost).coerceAtLeast(0)
    }
}
