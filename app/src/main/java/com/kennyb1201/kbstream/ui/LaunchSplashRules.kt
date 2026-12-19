package com.kennyb1201.kbstream.ui

/**
 * Which loading beat the launch splash is standing in front of, and which
 * visual mode it uses.
 *
 * The target is where the app is going; the mode is how the splash paints.
 * `ANIMATED_COLD` is the one cold-open brand beat. The mode is chosen at arm
 * time in the shell and never changes mid-beat.
 */
internal enum class LaunchSplashTarget {
    /** Who's Watching: held until `ProfileManager.profiles` has emitted. */
    PROFILE_PICKER,

    /** Home: held until the viewer has something to look at. */
    HOME,
}

internal enum class LaunchSplashMode(val wire: String) {
    /** Cold open: icon-only first frame, then the animated lockup. */
    ANIMATED_COLD("cold"),
}

/** Why a beat ended, for the single diagnostics line per beat. */
internal enum class LaunchSplashDismissReason(val wire: String) {
    READY("ready"),
    CAP("cap"),
    SKIP("skip"),
    FLOOR("floor"),
}

/** A pure visibility verdict plus the reason when the beat is dismissed. */
internal data class LaunchSplashDecision(
    val visible: Boolean,
    val dismissReason: LaunchSplashDismissReason? = null,
)

/**
 * The longest the splash may hold the screen.
 *
 * Readiness is normally the exit. This is only the failsafe for a load that
 * never lands - airplane mode, a hanging add-on, a broken playlist - so the
 * viewer is never trapped on a logo with no way forward.
 */
internal const val LAUNCH_SPLASH_TIMEOUT_MS = 8_000L

/**
 * The cold-only brand floor: the minimum time the animated lockup stays on
 * screen so its entrance actually completes, even when the content behind it
 * is ready sooner.
 *
 * This is the one deliberate exception to "readiness dismisses, never a timer".
 * It applies only to the initial cold open with animation enabled - never to
 * profile picks, warm returns, restore/recreate, or reduced motion - and one
 * skip press ends it early.
 */
internal const val LAUNCH_SPLASH_COLD_FLOOR_MS = 700L

/** Whether the target's own readiness condition is met. */
internal fun launchSplashReady(
    target: LaunchSplashTarget,
    profilesEmitted: Boolean,
    homeLoading: Boolean,
    railsPresent: Boolean,
    railsStale: Boolean = false,
): Boolean = when (target) {
    LaunchSplashTarget.PROFILE_PICKER -> profilesEmitted
    LaunchSplashTarget.HOME -> !((homeLoading && !railsPresent) || railsStale)
}

/**
 * Whether the launch splash is still covering the screen, and why it ended
 * when it is dismissed.
 *
 *  - [LaunchSplashTarget.PROFILE_PICKER] ends the moment the profile list has
 *    emitted.
 *  - [LaunchSplashTarget.HOME] ends as soon as Home has something to show:
 *    either the load has finished or rails exist to look at, and never while
 *    rails still belong to the profile just left ([railsStale]).
 *
 * [coldFloor] is true only for the initial cold open with animation enabled.
 * With that true and motion not reduced, a ready beat still holds until
 * [LAUNCH_SPLASH_COLD_FLOOR_MS] so the entrance completes. [skipPressed] ends
 * the floor early; for the profile cover it dismisses outright. [elapsedMs]
 * is the arm-relative elapsed time supplied by the shell's deadline timers,
 * and the failsafe outranks every other input.
 */
internal fun launchSplashDecision(
    target: LaunchSplashTarget,
    profilesEmitted: Boolean,
    homeLoading: Boolean,
    railsPresent: Boolean,
    elapsedMs: Long,
    railsStale: Boolean = false,
    mode: LaunchSplashMode = LaunchSplashMode.ANIMATED_COLD,
    coldFloor: Boolean = false,
    reducedMotion: Boolean = false,
    skipPressed: Boolean = false,
    readyBeforeFloor: Boolean = false,
): LaunchSplashDecision {
    if (elapsedMs >= LAUNCH_SPLASH_TIMEOUT_MS) {
        return LaunchSplashDecision(visible = false, dismissReason = LaunchSplashDismissReason.CAP)
    }

    val ready = launchSplashReady(
        target = target,
        profilesEmitted = profilesEmitted,
        homeLoading = homeLoading,
        railsPresent = railsPresent,
        railsStale = railsStale
    )
    if (skipPressed && ready) {
        return LaunchSplashDecision(visible = false, dismissReason = LaunchSplashDismissReason.SKIP)
    }

    if (!ready) {
        return LaunchSplashDecision(visible = true)
    }

    val floorApplies = mode == LaunchSplashMode.ANIMATED_COLD && coldFloor && !reducedMotion
    if (floorApplies && elapsedMs < LAUNCH_SPLASH_COLD_FLOOR_MS) {
        return LaunchSplashDecision(visible = true)
    }
    if (skipPressed) {
        return LaunchSplashDecision(visible = false, dismissReason = LaunchSplashDismissReason.SKIP)
    }
    val reason = if (floorApplies && readyBeforeFloor) {
        LaunchSplashDismissReason.FLOOR
    } else {
        LaunchSplashDismissReason.READY
    }
    return LaunchSplashDecision(visible = false, dismissReason = reason)
}

/** Boolean form kept for callers that only need visibility. */
internal fun launchSplashVisible(
    target: LaunchSplashTarget,
    profilesEmitted: Boolean,
    homeLoading: Boolean,
    railsPresent: Boolean,
    elapsedMs: Long,
    railsStale: Boolean = false,
    mode: LaunchSplashMode = LaunchSplashMode.ANIMATED_COLD,
    coldFloor: Boolean = false,
    reducedMotion: Boolean = false,
    skipPressed: Boolean = false,
    readyBeforeFloor: Boolean = false,
): Boolean = launchSplashDecision(
    target = target,
    profilesEmitted = profilesEmitted,
    homeLoading = homeLoading,
    railsPresent = railsPresent,
    elapsedMs = elapsedMs,
    railsStale = railsStale,
    mode = mode,
    coldFloor = coldFloor,
    reducedMotion = reducedMotion,
    skipPressed = skipPressed,
    readyBeforeFloor = readyBeforeFloor
).visible
