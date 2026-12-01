package com.kennyb1201.kbstream.data.simkl

/**
 * How long a FAILED movies pair is held off (spec 2026-12-01, the movies-pair
 * park gate, F3).
 *
 * The park gate (F1) covers 429s, because those park the reads. Timeouts, 500s
 * and offline throw instead of parking, and on that path `keepPreviousOnFailure`
 * records the failure and never advances the caller's stamp - so every preload
 * re-attempts the pair. The 23:50 paste's storm was 429s; the same storm exists
 * one size smaller for every outage, and this is its bound.
 *
 * Five minutes is a judgement call, not a measured optimum: long enough that a
 * preload every ~2 minutes becomes at most one attempt per window instead of one
 * per preload, short enough that a transient outage recovers on its own without
 * a force-stop. Deliberately shorter than the pair's 15-minute TTL - a failure
 * is not a fresh answer, and the first preload after the window may ask again.
 *
 * In memory only, by design: a persisted failed-at would let a stale failure
 * outlive the outage it measured, and a restart re-asking once costs one pair.
 *
 * Pure and Android-free, so the window is pinned by a plain JVM test.
 */
internal object SimklMoviesPairGate {

    /** How long a failed pair stays held off, in milliseconds. */
    const val FAILED_RETRY_WINDOW_MS = 5L * 60L * 1_000L

    /**
     * Whether a pair that failed at [failedAtMs] is still inside its window at
     * [nowMs]. Zero means "never failed" and is checked explicitly rather than
     * left to the arithmetic (the `MdbListBudgetBlock` rule: an unstamped field
     * would read as a fresh failure on a clock that is early enough).
     */
    fun isHeldAfterFailure(failedAtMs: Long, nowMs: Long): Boolean =
        failedAtMs > 0L && nowMs - failedAtMs < FAILED_RETRY_WINDOW_MS
}
