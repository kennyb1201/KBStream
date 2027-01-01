package com.kennyb1201.kbstream.ui.components

import java.util.PriorityQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The order deferred work is let go again after a walk settles.
 *
 * A hero resolve is the one thing the viewer is waiting for, then the cards on
 * screen, then the rails behind them, then everything else. The queue is sorted
 * on this order and never on arrival order.
 */
internal enum class SettlePriority {
    HERO,
    VISIBLE,
    RAIL,
    BACKGROUND
}

/**
 * Releases work that stood aside for a walk on a staggered, frame-sized budget.
 *
 * Before this, every `walkQuiet.awaitQuiet()` caller woke in the same tick when
 * the walk window closed: a long walk could park a dozen rail publishes, tile
 * warms and artwork passes, and all of them resumed together on the first still
 * frame. That is the same herd the walk gate had just removed, just moved one
 * frame later.
 *
 * Here one dispatcher drains a priority queue:
 *
 *  - hero work is released first, one item per frame, so a hero resolve never
 *    shares its release tick with a herd of rail work;
 *  - the rest releases in batches whose size comes from the frame time
 *    ([frameMs] / [workUnitMs]), never from a fixed guessed ceiling;
 *  - every waiter is eventually released - the budget decides the PACE, not
 *    whether work completes, so a still viewer drains the whole queue;
 *  - the queue is priority ordered (hero > visible cards > rails > background)
 *    and includes an aging escape so lower work cannot starve behind an endless
 *    series of hero requests.
 *
 * The clock and work unit are injected so the arithmetic is testable on the JVM.
 */
internal class SettleReleaseScheduler(
    private val frameMs: () -> Long = { DEFAULT_SETTLE_FRAME_MS },
    private val workUnitMs: Long = DEFAULT_SETTLE_WORK_UNIT_MS,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {

    private class Waiter(
        val pass: String,
        val priority: SettlePriority,
        val seq: Long,
        val enqueuedAtMs: Long,
        val gate: CompletableDeferred<Unit> = CompletableDeferred()
    )

    private val lock = Any()

    private val queue =
        PriorityQueue<Waiter>(
            compareBy<Waiter> { it.priority.ordinal }.thenBy { it.seq }
        )

    private var seq = 0L
    private var dispatching = false

    private val deferredByProducer = LinkedHashMap<String, Long>()
    private val releasedByProducer = LinkedHashMap<String, Long>()
    private var totalDeferred = 0L
    private var released = 0L
    private var staggerTicks = 0L
    private var maxBurst = 0
    private var starvingReleases = 0L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** How many waiters one batch may carry at the current frame time. */
    fun budgetPerTick(): Int {
        val frame = frameMs().coerceAtLeast(1L)
        val unit = workUnitMs.coerceAtLeast(1L)
        return ((frame + unit - 1L) / unit).toInt().coerceAtLeast(1)
    }

    /** Registers one deferred item and waits for its release tick. */
    suspend fun await(pass: String, priority: SettlePriority) {
        val waiter =
            synchronized(lock) {
                totalDeferred += 1
                deferredByProducer[pass] = (deferredByProducer[pass] ?: 0L) + 1L
                Waiter(
                    pass = pass,
                    priority = priority,
                    seq = seq++,
                    enqueuedAtMs = nowMs()
                ).also {
                    queue.add(it)
                    if (!dispatching) {
                        dispatching = true
                        scope.launch { dispatchLoop() }
                    }
                }
            }
        try {
            waiter.gate.await()
        } catch (cancelled: CancellationException) {
            synchronized(lock) {
                queue.remove(waiter)
                if (waiter.gate.isCompleted) {
                    // Granted as cancellation arrived: the release already
                    // happened, so do not let the counters miss it.
                    released += 1
                    releasedByProducer[pass] = (releasedByProducer[pass] ?: 0L) + 1L
                }
            }
            throw cancelled
        }
        synchronized(lock) {
            released += 1
            releasedByProducer[pass] = (releasedByProducer[pass] ?: 0L) + 1L
        }
    }

    private suspend fun dispatchLoop() {
        // Let waiters enqueued in the same tick register before the first pick,
        // so priority ordering (hero first) is not raced by whichever await
        // happened to launch the dispatcher first.
        delay(frameMs().coerceAtLeast(1L))
        while (true) {
            val picked =
                synchronized(lock) {
                    if (queue.isEmpty()) {
                        dispatching = false
                        return@synchronized emptyList<Waiter>()
                    }
                    val now = nowMs()
                    val frame = frameMs().coerceAtLeast(1L)
                    val budget = budgetPerTick()
                    val starveMs = frame * SETTLE_STARVE_FRAMES
                    val picked = ArrayList<Waiter>(budget + 1)
                    val hero = queue.firstOrNull { it.priority == SettlePriority.HERO }
                    if (hero != null) {
                        // Hero resolve goes first and alone on its release tick.
                        queue.remove(hero)
                        picked += hero
                        val starving =
                            queue.firstOrNull { waiter ->
                                waiter.priority != SettlePriority.HERO &&
                                    now - waiter.enqueuedAtMs >= starveMs
                            }
                        if (starving != null) {
                            queue.remove(starving)
                            picked += starving
                            starvingReleases += 1
                        } else if (budget > 1) {
                            // Keep a slot for the next lower-priority pass if it
                            // has waited; hero work still owns the first slot.
                            val lower = queue.poll()
                            if (lower != null) picked += lower
                        }
                    } else {
                        var remaining = budget
                        while (remaining > 0 && queue.isNotEmpty()) {
                            val next = queue.poll()
                            if (next == null) break
                            picked += next
                            remaining -= 1
                        }
                    }
                    if (picked.isNotEmpty()) {
                        staggerTicks += 1
                        if (picked.size > maxBurst) maxBurst = picked.size
                    }
                    picked
                }
            if (picked.isEmpty()) return
            picked.forEach { it.gate.complete(Unit) }
            delay(frameMs().coerceIn(1L, MAX_SETTLE_STAGGER_FRAME_MS))
        }
    }

    fun line(): String =
        synchronized(lock) {
            val frame = frameMs().coerceAtLeast(1L)
            "settleRelease: deferred=$totalDeferred released=$released " +
                "staggerTicks=$staggerTicks releaseBurstMax=$maxBurst " +
                "budgetPerTick=${budgetPerTick()} frameMs=${frame}ms " +
                "starvingReleases=$starvingReleases " +
                "passes=" + producerList(deferredByProducer)
        }

    private fun producerList(counts: Map<String, Long>): String =
        if (counts.isEmpty()) "none"
        else counts.entries.joinToString(",") { (pass, count) -> "$pass:$count" }

    internal fun deferredForTest(pass: String): Long =
        synchronized(lock) { deferredByProducer[pass] ?: 0L }

    internal fun releasedForTest(): Long = synchronized(lock) { released }

    internal fun staggerTicksForTest(): Long = synchronized(lock) { staggerTicks }

    internal fun resetForTest() {
        synchronized(lock) {
            queue.forEach { it.gate.cancel() }
            queue.clear()
            seq = 0L
            dispatching = false
            deferredByProducer.clear()
            releasedByProducer.clear()
            totalDeferred = 0L
            released = 0L
            staggerTicks = 0L
            maxBurst = 0
            starvingReleases = 0L
        }
    }
}

/** 60 Hz frame period; the real budget is derived from this, not a count cap. */
internal const val DEFAULT_SETTLE_FRAME_MS = 16L

/** Estimated cost of one released unit; the frame budget divides by this. */
internal const val DEFAULT_SETTLE_WORK_UNIT_MS = 4L

/** Lower work older than this many frames is released beside a hero. */
internal const val SETTLE_STARVE_FRAMES = 12L

/** Upper bound on the delay between release batches, so a slow clock cannot park work. */
internal const val MAX_SETTLE_STAGGER_FRAME_MS = 32L

/** The process-wide released-work scheduler (see [SettleReleaseScheduler]). */
internal val settleRelease = SettleReleaseScheduler()

