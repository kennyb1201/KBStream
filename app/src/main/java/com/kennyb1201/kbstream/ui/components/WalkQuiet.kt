package com.kennyb1201.kbstream.ui.components

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay

/**
 * "The viewer is moving": the window in which the app's bulk background work
 * stands aside, and the counters the paste reads it by (2026-12-06).
 *
 * The field case is build 0.9.675 on a TCL TV: a Home walk measured
 * `frame: home-walk frames=12 p50=33ms totalP50=59ms` in a process that was
 * still running its own load - `home.cwFirstPaint` max 164s, `calls: tmdb=6049`
 * with `season=3794`, `cwload ... walk=+57056ms rows=2595`, and
 * `image: decode ... duringFrame=67`. Every frame the viewer asked for was queued
 * behind work that could have waited. None of that work is urgent: it feeds the
 * background half of a rail, it fills caches, and it can be a few hundred
 * milliseconds later without anything on screen changing.
 *
 * So a walk publishes "moving" for [WALK_QUIET_WINDOW_MS] after each press, and
 * a bulk pass asks [yieldToWalk] before its next item. The pass does not stop -
 * it STANDS ASIDE, re-checking the window until the walk ends or
 * [WALK_QUIET_MAX_WAIT_MS] has passed, so a held glide keeps the device's CPU,
 * decode threads and network permits for the frames being watched, and the pass
 * resumes the moment the keys stop. A build that would take 35s of that
 * device's attention takes a little longer, and the viewer never sees the bill.
 *
 * This is not [com.kennyb1201.kbstream.data.bingecat.BingeCatWalkGate]: that one
 * exists because a history walk spends a read budget and has to stop. Nothing
 * here is about a budget, or a rate limit, or a failure - the work is simply
 * worth less than the frame it would land in.
 *
 * Armed from the two places a walk is already detected - [TrackFocusSteps] for
 * the steps and `rememberHoldToGlide` for a hold's frames - so a screen that uses
 * those is covered without a third wiring, and a surface that adds a walk adds
 * its arming by adding one of them.
 *
 * Counters are cumulative for the process on purpose, like [GlideProbe]'s: a
 * paste is taken after the walk it is about, and `yields=0` in a paste that shows
 * a walk is itself the finding (nothing asked, or nothing was armed).
 */
internal class WalkQuietGate(
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val windowMs: Long = WALK_QUIET_WINDOW_MS
) {

    /**
     * The end of the current quiet window, in the gate's own clock.
     *
     * Zero, not `Long.MIN_VALUE`: a sentinel that far below the clock underflows
     * when it is subtracted from it, and the wrap reads as a window that never
     * ends. The clock is monotonic and positive, so 0 is already in the past.
     */
    private val quietUntilMs = AtomicLong(0L)

    private val yields = AtomicLong(0L)
    private val waitedMs = AtomicLong(0L)
    private val deferred = AtomicLong(0L)
    private val deferredByProducer = ConcurrentHashMap<String, AtomicLong>()

    /**
     * A key was pressed, or a glide drew a frame: keep the window open from now.
     *
     * Called per glide frame as well as per step, because a hold moves no focus
     * - [TrackFocusSteps] sees nothing for the whole scroll, which is exactly the
     * gesture that most needs the device's attention.
     */
    fun noteMotion() {
        quietUntilMs.set(nowMs() + windowMs)
    }

    /** How much of the window is left, in ms - 0 when the viewer is still. */
    fun remainingMs(): Long = (quietUntilMs.get() - nowMs()).coerceAtLeast(0L)

    /** Whether the viewer moved inside the last [windowMs]. */
    fun isQuiet(): Boolean = remainingMs() > 0L

    /**
     * What one yield would wait for now, in ms - the shorter of the rest of the
     * window and [capMs], and 0 when there is nothing to wait for.
     *
     * [yieldToWalk] asks this again after each wait, so the answer follows the
     * walk rather than the press that started it.
     */
    fun waitMs(capMs: Long = WALK_QUIET_MAX_WAIT_MS): Long {
        val remaining = remainingMs()
        return if (remaining <= 0L) 0L else minOf(remaining, capMs).coerceAtLeast(0L)
    }

    /**
     * Stands this caller aside while the viewer is moving, for at most
     * [maxWaitMs], then lets it carry on.
     *
     * Called at an item boundary, never inside a lookup: a pass asks "is this a
     * good moment for the next one?" and never suspends in the middle of work
     * that is already under way. When the viewer is still this is a load and a
     * compare.
     *
     * The loop is what makes a walk a stand-aside rather than a single 400ms
     * pause: after each wait the window is read again, so a hold that keeps
     * pressing keeps the pass waiting (up to the cap), and a press that has
     * already ended costs the pass only the rest of its window.
     */
    suspend fun awaitQuiet(maxWaitMs: Long) {
        if (waitMs(maxWaitMs) <= 0L) return
        var waited = 0L
        while (waited < maxWaitMs) {
            val wait = waitMs(capMs = maxWaitMs - waited)
            if (wait <= 0L) break
            delay(wait)
            waited += wait
        }
        if (waited > 0L) noteYield(waited)
    }

    /**
     * B1: stands aside until the walk actually settles, with no cap-resume.
     *
     * The bounded [awaitQuiet] above is kept for short caller caps and tests;
     * production background passes use this overload so a held glide or a run
     * of presses cannot expire the 2.5 s budget and let bulk work resume in the
     * middle of the walk. Once the cap is crossed the wait is counted as
     * `deferred` and keeps waiting for the 400 ms window to drain.
     */
    suspend fun awaitQuiet() {
        if (!isQuiet()) return
        var waited = 0L
        var deferredAfterCap = false
        while (isQuiet()) {
            val wait = remainingMs().coerceIn(1L, WALK_QUIET_WINDOW_MS)
            delay(wait)
            waited += wait
            if (waited > WALK_QUIET_MAX_WAIT_MS) deferredAfterCap = true
        }
        if (waited > 0L) noteYield(waited)
        if (deferredAfterCap) deferred.incrementAndGet()
    }

    /**
     * Stands a named background producer aside and returns through the shared
     * settle-release scheduler, so deferred work does not resume as a herd.
     *
     * [producer] is the paste-visible name (for example `art-warm`, `rail-tiles`,
     * `library-reconcile`); [priority] decides release order after the walk.
     */
    suspend fun awaitQuiet(
        producer: String,
        priority: SettlePriority = SettlePriority.RAIL
    ) {
        if (!isQuiet()) return
        awaitQuiet()
        noteProducerDeferred(producer)
        settleRelease.await(producer, priority)
    }

    /** Counts one deferred pass for [producer] (gate coverage in the paste). */
    fun noteProducerDeferred(producer: String) {
        deferredByProducer.computeIfAbsent(producer) { AtomicLong(0L) }.incrementAndGet()
    }

    /** Records one yield of [waitedForMs], for the report. */
    fun noteYield(waitedForMs: Long) {
        yields.incrementAndGet()
        waitedMs.addAndGet(waitedForMs)
    }

    /** How many times a pass has stood aside. */
    val yieldCount: Long get() = yields.get()

    /** How long those yields waited, summed. */
    val totalWaitedMs: Long get() = waitedMs.get()

    /** How many waits crossed the cap and stayed deferred until settled. */
    val deferredCount: Long get() = deferred.get()

    /** The `walkQuiet:` line the paste prints (see [com.kennyb1201.kbstream.data.reporting.Diagnostics]). */
    fun line(): String = "walkQuiet: yields=$yieldCount waited=${totalWaitedMs}ms" +
        if (deferredCount > 0L) " deferred=$deferredCount" else ""

    /**
     * Gate coverage: how many deferred passes each producer took. The paste
     * prints this next to `walkQuiet:` so a producer that never wired the gate
     * is visible instead of being assumed covered.
     */
    fun coverageLine(): String {
        val total = deferredByProducer.values.sumOf { it.get() }
        val producers =
            if (deferredByProducer.isEmpty()) "none"
            else deferredByProducer.entries.sortedBy { it.key }
                .joinToString(",") { (name, count) -> "$name:${count.get()}" }
        return "walkGate: deferredTotal=$total deferredByProducer=$producers"
    }

    fun deferredForProducer(producer: String): Long =
        deferredByProducer[producer]?.get() ?: 0L

    fun resetForTest() {
        quietUntilMs.set(0L)
        yields.set(0L)
        waitedMs.set(0L)
        deferred.set(0L)
        deferredByProducer.clear()
    }
}

/** How long one press keeps a bulk pass out of the way. */
internal const val WALK_QUIET_WINDOW_MS = 400L

/** How often a held touch scroll re-arms the walk gate while it keeps moving. */
internal const val WALK_QUIET_REARM_MS = 100L

/**
 * The most one yield waits.
 *
 * Long enough to cover a whole walk - a run of presses, or a hold's glide across
 * a rail - and settle the frames it asked for, so a pass that was mid-build when
 * the viewer moved comes back to a still screen rather than racing the last
 * card's hero. Short enough that a pass is never parked indefinitely by a remote
 * whose release was lost: nothing arms the window but an observed step or glide
 * frame, so a lost release expires with the 400ms window and only a genuine
 * hold can spend the whole budget.
 */
internal const val WALK_QUIET_MAX_WAIT_MS = 2_500L

/** The process-wide gate every screen's walk arms and every bulk pass asks. */
internal val walkQuiet = WalkQuietGate()

/**
 * Stands a bulk pass aside while the viewer is moving - the process-wide form of
 * [WalkQuietGate.awaitQuiet], for the passes that ask.
 */
internal suspend fun yieldToWalk(maxWaitMs: Long = WALK_QUIET_MAX_WAIT_MS) {
    // B1: production yields wait for the walk to settle; the cap cannot let a
    // bulk pass resume mid-walk. Kept as an overload-shaped function signature
    // because callers and source contracts name it.
    walkQuiet.awaitQuiet("background", SettlePriority.RAIL)
}


/**
 * Named yield: stands [pass] aside, records it in the gate coverage line, and
 * releases it through [settleRelease] at [priority] after the walk stops.
 */
internal suspend fun yieldToWalk(
    pass: String,
    priority: SettlePriority = SettlePriority.RAIL
) {
    walkQuiet.awaitQuiet(pass, priority)
}
