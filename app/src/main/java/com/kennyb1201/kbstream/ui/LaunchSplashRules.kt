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
    /** Cold open: icon-only first frame, then the full brand-moment entrance. */
    ANIMATED_COLD("cold"),

    /** Launcher re-entry into the resident process: compressed reveal. */
    ANIMATED_WARM("warm"),

    /** Profile pick: settled lockup from frame one, loading capsule only. */
    STATIC_PROFILE("profile"),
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
 * The Who's Watching beat's failsafe. The profile list is synchronous in
 * practice, so this only bounds a pathological hang.
 */
internal const val LAUNCH_SPLASH_TIMEOUT_MS = 8_000L

/**
 * The Home beat's hard cap, measured from arm (profile pick and cold-direct
 * Home alike). Readiness is the exit; if this cap becomes the norm, that is a
 * load regression to fix, not a cap to raise.
 */
internal const val LAUNCH_SPLASH_HOME_CAP_MS = 3_400L

/** No rail insert/replace for this long before Home counts as settled. */
internal const val LAUNCH_SPLASH_PUBLISH_QUIET_MS = 350L

/**
 * The cold-only brand floor: the minimum time the animated lockup stays on
 * screen so its entrance actually completes, even when the content behind it
 * is ready sooner.
 *
 * This is the one deliberate exception to "readiness dismisses, never a timer".
 * It applies only to the initial cold open with animation enabled - never to
 * profile picks, restore/recreate, or reduced motion - and one skip press ends
 * it early.
 */
internal const val LAUNCH_SPLASH_COLD_FLOOR_MS = 2_650L

/**
 * The warm launcher greeting's floor: the compressed 1,250ms reveal (fewer
 * points, merge/bloom, quick letter stagger, dissolve/rule and sheen) plus a
 * brief hold so the beat reads as a greeting, not a flicker. It applies only to
 * [LaunchSplashMode.ANIMATED_WARM] with motion not reduced, and one skip press
 * ends it early.
 */
internal const val LAUNCH_SPLASH_WARM_FLOOR_MS = 1_350L

/** The Main action a plain launcher tap delivers. */
internal const val LAUNCHER_INTENT_ACTION_MAIN = "android.intent.action.MAIN"

/** A phone/tablet launcher category. */
internal const val LAUNCHER_CATEGORY_LAUNCHER = "android.intent.category.LAUNCHER"

/** The Android TV launcher category. */
internal const val LAUNCHER_CATEGORY_LEANBACK_LAUNCHER =
    "android.intent.category.LEANBACK_LAUNCHER"

/**
 * Whether an intent is a plain launcher tap: MAIN with a launcher category,
 * no data URI and no extras. Any data, share, card, reminder or search extra
 * is a route and must not get the warm cover.
 */
internal fun isPlainLauncherIntent(
    action: String?,
    categories: Collection<String>?,
    hasData: Boolean,
    hasExtras: Boolean,
): Boolean = action == LAUNCHER_INTENT_ACTION_MAIN &&
    (
        categories?.contains(LAUNCHER_CATEGORY_LAUNCHER) == true ||
            categories?.contains(LAUNCHER_CATEGORY_LEANBACK_LAUNCHER) == true
        ) &&
    !hasData &&
    !hasExtras

/**
 * Whether a plain launcher arrival into the resident process may arm the warm
 * beat. Non-resident creates are cold launches; reduced motion gets no warm
 * beat at all.
 */
internal fun launchSplashWarmEligible(
    plainLauncherIntent: Boolean,
    residentProcess: Boolean,
    reducedMotion: Boolean,
): Boolean = plainLauncherIntent && residentProcess && !reducedMotion

/** How the hero/billboard leg of Home readiness landed. */
internal enum class LaunchSplashHeroLeg(val wire: String) {
    SETTLED("settled"),
    LOAD_FINISHED("load-finished"),
    NOT_APPLICABLE("not-applicable"),
    PENDING("pending"),
}

/**
 * Whether the settled hero key belongs to the current build. A key left over
 * from the previous profile must not count while the rails still belong to it.
 */
internal fun launchSplashHeroSettled(
    heroSettledKey: String?,
    railsProfileId: String?,
    activeProfileId: String?,
): Boolean = heroSettledKey != null &&
    (railsProfileId == null || railsProfileId == activeProfileId)

/** Classify the hero/billboard leg for the readiness rule and diagnostics. */
internal fun launchSplashHeroLeg(
    heroApplicable: Boolean,
    heroSettled: Boolean,
    loadFinished: Boolean,
): LaunchSplashHeroLeg = when {
    !heroApplicable -> LaunchSplashHeroLeg.NOT_APPLICABLE
    heroSettled -> LaunchSplashHeroLeg.SETTLED
    loadFinished -> LaunchSplashHeroLeg.LOAD_FINISHED
    else -> LaunchSplashHeroLeg.PENDING
}

/**
 * Whether a profile pick must arm the static cover. Re-choosing the already
 * active profile while its rails are current is not an entry into Home.
 */
internal fun launchSplashShouldArmProfileCover(
    pickedProfileId: String?,
    activeProfileBeforePickId: String?,
    railsProfileId: String?,
    railsPresent: Boolean,
): Boolean {
    val sameProfile = pickedProfileId != null && pickedProfileId == activeProfileBeforePickId
    val currentRails = sameProfile && railsProfileId == pickedProfileId && railsPresent
    return !currentRails
}

/** Whether the target's own readiness condition is met. */
internal fun launchSplashReady(
    target: LaunchSplashTarget,
    profilesEmitted: Boolean,
    homeLoading: Boolean,
    railsPresent: Boolean,
    railsStale: Boolean = false,
    railsForActiveProfile: Boolean = !railsStale && railsPresent,
    loadFinished: Boolean = !homeLoading,
    heroLegSettled: Boolean = true,
    publishQuiet: Boolean = true,
): Boolean = when (target) {
    LaunchSplashTarget.PROFILE_PICKER -> profilesEmitted
    LaunchSplashTarget.HOME -> !railsStale &&
        (railsForActiveProfile || loadFinished) &&
        heroLegSettled &&
        publishQuiet
}

/**
 * Whether the launch splash is still covering the screen, and why it ended
 * when it is dismissed.
 *
 *  - [LaunchSplashTarget.PROFILE_PICKER] ends the moment the profile list has
 *    emitted.
 *  - [LaunchSplashTarget.HOME] ends when the active profile's rails are present
 *    (or the load finished), the hero/billboard leg is settled (or load
 *    finished / not applicable), and 350ms of publish-quiet has elapsed. Rails
 *    belonging to the profile just left ([railsStale]) never satisfy it. The
 *    HOME cap is 3.4s; the picker keeps the 8s failsafe.
 *
 * [coldFloor] is true only for the initial cold open with animation enabled.
 * With that true and motion not reduced, a ready beat still holds until
 * [LAUNCH_SPLASH_COLD_FLOOR_MS] so the entrance completes. A warm arm with
 * motion not reduced holds a ready beat until [LAUNCH_SPLASH_WARM_FLOOR_MS].
 * [skipPressed] ends the floor early; for the warm and profile covers it
 * dismisses outright. [elapsedMs] is the arm-relative elapsed time supplied by
 * the shell's deadline timers, and the cap outranks every other input.
 */
internal fun launchSplashDecision(
    target: LaunchSplashTarget,
    profilesEmitted: Boolean,
    homeLoading: Boolean,
    railsPresent: Boolean,
    elapsedMs: Long,
    railsStale: Boolean = false,
    railsForActiveProfile: Boolean = !railsStale && railsPresent,
    loadFinished: Boolean = !homeLoading,
    heroLegSettled: Boolean = true,
    publishQuiet: Boolean = true,
    mode: LaunchSplashMode = LaunchSplashMode.ANIMATED_COLD,
    coldFloor: Boolean = false,
    reducedMotion: Boolean = false,
    skipPressed: Boolean = false,
    readyBeforeFloor: Boolean = false,
): LaunchSplashDecision {
    val capMs = if (target == LaunchSplashTarget.HOME) {
        LAUNCH_SPLASH_HOME_CAP_MS
    } else {
        LAUNCH_SPLASH_TIMEOUT_MS
    }
    if (elapsedMs >= capMs) {
        return LaunchSplashDecision(visible = false, dismissReason = LaunchSplashDismissReason.CAP)
    }

    val ready = launchSplashReady(
        target = target,
        profilesEmitted = profilesEmitted,
        homeLoading = homeLoading,
        railsPresent = railsPresent,
        railsStale = railsStale,
        railsForActiveProfile = railsForActiveProfile,
        loadFinished = loadFinished,
        heroLegSettled = heroLegSettled,
        publishQuiet = publishQuiet
    )
    if (
        skipPressed &&
        (mode == LaunchSplashMode.STATIC_PROFILE || mode == LaunchSplashMode.ANIMATED_WARM)
    ) {
        return LaunchSplashDecision(visible = false, dismissReason = LaunchSplashDismissReason.SKIP)
    }
    if (skipPressed && ready) {
        return LaunchSplashDecision(visible = false, dismissReason = LaunchSplashDismissReason.SKIP)
    }

    if (!ready) {
        return LaunchSplashDecision(visible = true)
    }

    val floorMs = when {
        mode == LaunchSplashMode.ANIMATED_COLD && coldFloor && !reducedMotion ->
            LAUNCH_SPLASH_COLD_FLOOR_MS
        mode == LaunchSplashMode.ANIMATED_WARM && !reducedMotion ->
            LAUNCH_SPLASH_WARM_FLOOR_MS
        else -> null
    }
    if (floorMs != null && elapsedMs < floorMs) {
        return LaunchSplashDecision(visible = true)
    }
    if (skipPressed) {
        return LaunchSplashDecision(visible = false, dismissReason = LaunchSplashDismissReason.SKIP)
    }
    val reason = if (floorMs != null && readyBeforeFloor) {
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
    railsForActiveProfile: Boolean = !railsStale && railsPresent,
    loadFinished: Boolean = !homeLoading,
    heroLegSettled: Boolean = true,
    publishQuiet: Boolean = true,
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
    railsForActiveProfile = railsForActiveProfile,
    loadFinished = loadFinished,
    heroLegSettled = heroLegSettled,
    publishQuiet = publishQuiet,
    mode = mode,
    coldFloor = coldFloor,
    reducedMotion = reducedMotion,
    skipPressed = skipPressed,
    readyBeforeFloor = readyBeforeFloor
).visible
