package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.player.PlayerEngine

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

    enum class DropDestination { STAY_SILENT, OPEN_DETAIL }

    /**
     * What a dropped handoff should do. A live, playing session of another
     * title keeps today's silent stay (the 2026-11-23 hijack fence); when the
     * shell is sitting on the finished session (no live player behind
     * `Screen.Player`), the viewer lands on the pending show's Detail rather
     * than a stale Player screen.
     */
    fun dropDestination(
        livePlayerSessionActive: Boolean,
        pendingStreamId: String,
        liveParentId: String?
    ): DropDestination {
        val liveOther = livePlayerSessionActive &&
            !PlayerEngine.nextEpisodeHandoffMatches(pendingStreamId, liveParentId)
        return if (liveOther) DropDestination.STAY_SILENT else DropDestination.OPEN_DETAIL
    }

    /**
     * Whether a player-result action is an explicit press that owns the exit.
     *
     * These results carry the viewer's own destination, so a next-episode
     * ticket left over from an earlier press must be retired rather than
     * consulted. Anything absent, unknown or `next_episode` keeps the
     * persisted-ticket path it has always had.
     */
    fun explicitActionOwnsExit(action: String?): Boolean = when (action) {
        "go_details", "play_now", "navigate_actor" -> true
        else -> false
    }

    enum class ResumeRouteDecision {
        NONE,
        ROUTE,
        RETIRE_PICKER,
        SKIP_LIVE_PLAYER,
        SKIP_PENDING_AUTOPLAY,
        RETIRE_DELIBERATE_NAV
    }

    /**
     * The ON_RESUME guard matrix for a persisted handoff with no live player.
     * Picker entry retires it (never route past Who's Watching); a live player
     * or an already-pending resolve leaves it for its own path. [pendingByw]
     * feeds the same matrix: a BYW ticket's own resurrection path must obey the
     * same picker/live-player/pending/deliberate guards as the next-episode
     * ticket.
     */
    fun resumeRouteDecision(
        persistedHandoff: Boolean,
        profilePickerOnScreen: Boolean,
        pendingAutoPlaySet: Boolean,
        livePlayerSession: Boolean,
        deliberateDestination: Boolean,
        pendingByw: Boolean = false
    ): ResumeRouteDecision = when {
        !persistedHandoff && !pendingByw -> ResumeRouteDecision.NONE
        profilePickerOnScreen -> ResumeRouteDecision.RETIRE_PICKER
        livePlayerSession -> ResumeRouteDecision.SKIP_LIVE_PLAYER
        pendingAutoPlaySet -> ResumeRouteDecision.SKIP_PENDING_AUTOPLAY
        deliberateDestination -> ResumeRouteDecision.RETIRE_DELIBERATE_NAV
        else -> ResumeRouteDecision.ROUTE
    }

    /**
     * Whether a suspended next-episode recovery has been superseded by a newer
     * destination or a fresh explicit intent while it yielded. Screen identity
     * is reference identity: a recreated shell or callback destination is a new
     * instance, while the generation catches any write even to an equal value.
     */
    fun recoverySuperseded(
        startScreen: Any?,
        currentScreen: Any?,
        startGeneration: Long,
        currentGeneration: Long,
        pendingByw: Boolean,
        pendingActor: Boolean,
        pendingAutoPlaySet: Boolean
    ): Boolean = currentScreen !== startScreen ||
        currentGeneration != startGeneration ||
        pendingByw ||
        pendingActor ||
        pendingAutoPlaySet
}
