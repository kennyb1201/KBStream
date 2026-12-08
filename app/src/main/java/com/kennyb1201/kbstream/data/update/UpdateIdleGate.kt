package com.kennyb1201.kbstream.data.update

/**
 * When a background update may install itself (spec 2026-12-08, F2).
 *
 * A silent install replaces the app, which kills the process: fine between
 * sessions, catastrophic mid-film. "Idle" is therefore not "the screen is off" -
 * it is every one of these, and the rules are pure so the table can be pinned
 * without a player, a window or a release.
 *
 * The asymmetry is the point, and the spec states it: a missed silent install is
 * invisible (the tap path is still there, the download is already staged), while
 * an install that fires during a film restarts the app and loses the viewer's
 * place. Uncertainty therefore always answers NO.
 */
internal data class UpdateIdleState(
    /** Playback is running right now (either engine, live included). */
    val playbackActive: Boolean,
    /** A player activity exists or is being rebuilt - covers the pause between a stop and a resume. */
    val playerSessionActive: Boolean = false,
    /** The channel guide owns the screen. */
    val guideSessionActive: Boolean = false,
    /** The app has a foreground activity. */
    val appForeground: Boolean,
    /** How long the app has been in the background; 0 while foreground. */
    val backgroundedForMs: Long
)

internal object UpdateIdleGate {

    /**
     * How long the app must have been out of the foreground before an install is
     * considered idle.
     *
     * Long enough to ride out the pass-through of a Home-and-back, an app
     * switch, or the moment between two episodes; short enough that an
     * overnight box installs the release and the morning launch is the new
     * build.
     */
    const val GRACE_MS = 90_000L

    /** Whether a staged download may be installed now, with no user action. */
    fun mayInstall(state: UpdateIdleState): Boolean {
        if (state.playbackActive) return false
        if (state.playerSessionActive) return false
        if (state.guideSessionActive) return false
        if (state.appForeground) return false
        return state.backgroundedForMs >= GRACE_MS
    }

    /**
     * Whether a background download attempt may be spent on [versionCode].
     *
     * One per version per day, and the marker is written when the attempt is
     * SPENT rather than when it succeeds - a failing download must not be
     * retried on every launch, which is the loop the spec forbids. A tap is not
     * subject to this: the tap path is unchanged.
     */
    fun attemptAllowed(
        lastVersionCode: Long,
        lastAttemptAtMs: Long,
        versionCode: Long,
        nowMs: Long,
        intervalMs: Long = ATTEMPT_INTERVAL_MS
    ): Boolean {
        if (lastVersionCode != versionCode) return true
        if (lastAttemptAtMs <= 0L) return true
        return nowMs - lastAttemptAtMs >= intervalMs
    }

    /** The one-attempt-per-version window: a day. */
    const val ATTEMPT_INTERVAL_MS = 24L * 60 * 60 * 1000
}
