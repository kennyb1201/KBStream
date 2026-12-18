package com.kennyb1201.kbstream.ui.home

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay

/**
 * "The hero is resolving": the lane bulk background work stands aside for
 * (2026-12-11, F1 of the 6880 report).
 *
 * The 6880 paste on a TCL TV says the hero's own resolve is fine on paper and
 * slow on the device: `hero.switch n=7 cached=7 p50=484ms p95=1777ms max=2711ms
 * missed=45` beside a 23 s Continue Watching walk, a 15.5 s Upcoming local leg
 * and a 14 s season fan-out. The hero resolve reads no season and sorts nothing;
 * what it shares with that bulk work is the box's CPU, decode threads and TMDB
 * permits - and every one of those was being spent by a pass that could have
 * waited. [WalkQuietGate] covers the DIRECT gesture (a rail walk); this covers
 * the one thing a viewer sees while the bulk work is still loading: the hero
 * they just stopped on.
 *
 * So a hero resolve declares itself pending for its whole run ([HeroLane.begin]
 * / [HeroLane.end]), and a bulk pass asks [awaitHeroIdle] at an item boundary -
 * the same boundary it asks `yieldToWalk` at. It STANDS ASIDE rather than stopping: the
 * wait is bounded by [HERO_LANE_MAX_WAIT_MS], and a resolve that outlives
 * [HERO_LANE_STALE_MS] stops counting as pending, so a wedged job (a dead
 * socket, a cancelled coroutine whose `finally` has not run yet) can never pin
 * the background work for the rest of the process.
 *
 * A depth counter rather than a Boolean: two hosts (the TV hero and the panel)
 * can each hold a resolve, and the lane is free only when both are done.
 *
 * Deliberately not a semaphore and not a priority queue. Nothing here schedules
 * the hero; it only asks the background work to spend a moment less, and the
 * pause is bounded by a number the caller can read.
 */
internal class HeroLaneGate(
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val staleMs: Long = HERO_LANE_STALE_MS,
    private val stepMs: Long = HERO_LANE_STEP_MS
) {

    private val depth = AtomicInteger(0)

    /** When the outermost resolve began, in the gate's clock. */
    private val sinceMs = AtomicLong(0L)

    /** A hero resolve began. Every [begin] must be paired with an [end]. */
    fun begin() {
        if (depth.incrementAndGet() == 1) sinceMs.set(nowMs())
    }

    /** A hero resolve finished - or was cancelled, from its own `finally`. */
    fun end() {
        if (depth.decrementAndGet() <= 0) {
            depth.set(0)
            sinceMs.set(0L)
        }
    }

    /**
     * Whether a hero resolve is running, or a recent one is still worth
     * protecting.
     *
     * False once the pending resolve has outlived [staleMs]: a job that never
     * ends is a bug in the job, and bulk work must not be its hostage.
     */
    fun isPending(): Boolean {
        if (depth.get() <= 0) return false
        // A gate's clock may legitimately be 0 at its first begin (a test's fake
        // clock, or the device's own monotonic origin), so 0 is a real stamp
        // here, not an "unset" marker: depth is what says the lane is held.
        return nowMs() - sinceMs.get() <= staleMs
    }

    /**
     * Waits for the lane to clear, for at most [maxWaitMs].
     *
     * Called at an item boundary, never inside a lookup - the same contract as
     * the walk gate's `awaitQuiet`. Returns at once when no hero is resolving.
     */
    suspend fun awaitIdle(maxWaitMs: Long = HERO_LANE_MAX_WAIT_MS) {
        if (!isPending()) return
        var waited = 0L
        while (waited < maxWaitMs) {
            if (!isPending()) return
            val wait = minOf(stepMs, maxWaitMs - waited).coerceAtLeast(1L)
            delay(wait)
            waited += wait
        }
    }

    /**
     * [awaitIdle] that reports itself (spec 2026-12-11, F2).
     *
     * [pass] is the name a paste reads: which bulk pass stood aside, for how
     * long, and whether it gave up and went anyway. A pass that never asks
     * cannot show up in that line, which is the point - the 6898 paste could
     * only say `missed=33` because the four asking sites were unnamed.
     */
    suspend fun awaitIdleFor(pass: String, maxWaitMs: Long = HERO_LANE_MAX_WAIT_MS) {
        val started = nowMs()
        awaitIdle(maxWaitMs)
        com.kennyb1201.kbstream.data.reporting.HeroLaneWorkTrace
            .noteWait(pass, (nowMs() - started).coerceAtLeast(0L))
        // Still pending after the bound: this pass did not stand aside any
        // more, it went. Counted apart so a stuck lane is visible as its own
        // fact rather than as a slow pass.
        if (isPending()) {
            com.kennyb1201.kbstream.data.reporting.HeroLaneWorkTrace.noteBypass(pass)
        }
    }

    /** Test hook. */
    fun resetForTest() {
        depth.set(0)
        sinceMs.set(0L)
    }
}

/**
 * The most one bulk item waits for the hero.
 *
 * Long enough to cover the hero's own measured p95 (1.8 s on the 6880 paste)
 * and short enough that a pass with 95 candidates does not multiply a stuck
 * lane into minutes: after this the pass proceeds, because a bulk pass that
 * never runs is a worse failure than a hero that shared a frame.
 */
/**
 * E1 (spec 2026-12-18): bulk-pause lane. Chosen over a priority dispatcher
 * queue: bulk passes pause while any hero resolve is active for the whole
 * wait, and resume the moment the hero settles. Aging applies within bulk.
 */
internal const val BULK_PAUSE_WHILE_HERO_ACTIVE = true
internal const val HERO_LANE_MAX_WAIT_MS = 6_000L

/** A pending resolve older than this no longer holds the lane (no starvation). */
internal const val HERO_LANE_STALE_MS = 15_000L

/** How often the wait re-reads the lane. */
internal const val HERO_LANE_STEP_MS = 8L

/**
 * The process-wide lane every bulk pass asks and the hero resolve holds.
 *
 * One gate for the process, because the passes and the resolve can be in either
 * host (the TV hero and the panel are the two callers of `resolveHeroMeta`).
 */
internal object HeroLane {

    private val gate = HeroLaneGate()

    fun begin() = gate.begin()

    fun end() = gate.end()

    fun isPending(): Boolean = gate.isPending()

    suspend fun awaitIdle(maxWaitMs: Long = HERO_LANE_MAX_WAIT_MS) {
        gate.awaitIdle(maxWaitMs)
    }

    /** [awaitIdle] reported under [pass] (see [HeroLaneGate.awaitIdleFor]). */
    suspend fun awaitIdleFor(pass: String, maxWaitMs: Long = HERO_LANE_MAX_WAIT_MS) {
        gate.awaitIdleFor(pass, maxWaitMs)
    }
}

/**
 * Stands a bulk pass aside while a hero resolve is running - the process-wide
 * form of [HeroLaneGate.awaitIdle].
 */
internal suspend fun awaitHeroIdle(maxWaitMs: Long = HERO_LANE_MAX_WAIT_MS) {
    HeroLane.awaitIdle(maxWaitMs)
}

/**
 * The same wait, named - the form every bulk pass uses since 2026-12-11 (F2),
 * so the diagnostics line says which pass stood aside and for how long.
 */
internal suspend fun awaitHeroIdle(pass: String, maxWaitMs: Long = HERO_LANE_MAX_WAIT_MS) {
    HeroLane.awaitIdleFor(pass, maxWaitMs)
}
