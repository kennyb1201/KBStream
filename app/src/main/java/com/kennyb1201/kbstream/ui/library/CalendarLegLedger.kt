package com.kennyb1201.kbstream.ui.library

/**
 * The calendar's show-set legs, counted (spec 2026-11-30, audit L5).
 *
 * Every leg fails soft, so the set cannot say WHY it is empty: a profile whose
 * trackers are all offline and a profile that tracks nothing both arrive as
 * zero shows, and the pane told both of them to "connect a tracker". This keeps
 * the one distinction the copy needs - did every leg that was ASKED fail?
 *
 * Attempts are recorded where a leg is actually started, so a leg that is never
 * attempted (no Simkl account, no Trakt token, BingeCat not ready) is invisible
 * here rather than counted as a failure: an unconnected profile must keep being
 * told to connect one.
 *
 * Thread-safe by construction - the legs run in parallel children - and
 * deliberately dumb: counting only, no state machine.
 */
internal class CalendarLegLedger {

    private val lock = Any()
    private var attempts = 0
    private var failures = 0

    /** One leg is about to read. */
    fun attempted() {
        synchronized(lock) { attempts++ }
    }

    /** One leg could not answer: it threw, timed out, or answered nothing. */
    fun failed() {
        synchronized(lock) { failures++ }
    }

    /** Batch B2: how many legs failed, so partial failures reach the UI. */
    val failedCount: Int
        get() = synchronized(lock) { failures }

    val attemptCount: Int
        get() = synchronized(lock) { attempts }

    /** True when at least one requested leg failed (partial failure). */
    fun someAttemptedFailed(): Boolean = synchronized(lock) {
        attempts > 0 && failures > 0
    }

    /**
     * True when at least one leg was asked and none of them answered.
     *
     * False for a folder with nothing attempted: "every source failed" must not
     * be vacuously true, or every unconnected profile would see a load error.
     */
    fun allAttemptedFailed(): Boolean = synchronized(lock) {
        attempts > 0 && failures >= attempts
    }
}
