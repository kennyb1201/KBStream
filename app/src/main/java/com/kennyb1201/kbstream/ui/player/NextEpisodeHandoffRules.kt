package com.kennyb1201.kbstream.ui.player

/**
 * Pure rules for the next-episode handoff's splash lifetime and drop handling.
 *
 * They live outside MainActivity so the identity/branching behaviour is pinned
 * by unit tests rather than only by reading the composable.
 */
internal object NextEpisodeHandoffRules {

    /** The splash's minimum ceiling, independent of the Auto-play Wait setting. */
    const val SPLASH_CAP_FLOOR_MS = 60_000L

    /**
     * Headroom above the viewer's Auto-play Wait: collection grace plus the
     * walk's 20s budget plus premint/prefetch headroom.
     */
    const val SPLASH_CAP_HEADROOM_MS = 45_000L

    /**
     * How long the "Finding sources…" cover may stay up for one pending
     * launch: 60s, or Auto-play Wait + 45s when the viewer chose a longer wait.
     */
    fun splashCapMs(autoPlayWaitMs: Long): Long = maxOf(
        SPLASH_CAP_FLOOR_MS,
        autoPlayWaitMs.coerceAtLeast(0L) + SPLASH_CAP_HEADROOM_MS
    )

    /**
     * A watchdog may finish only the exact pending instance it was armed for:
     * a newer press must not be killed by the older launch's timer.
     */
    fun watchdogOwnsPending(watchedPending: Any?, currentPending: Any?): Boolean =
        watchedPending != null && currentPending != null && watchedPending === currentPending
}
