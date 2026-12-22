package com.kennyb1201.kbstream.ui

import kotlin.math.roundToLong

/**
 * The launch splash's linear millisecond timeline.
 *
 * The reveal is a clock, not one globally eased fraction: each stage owns its
 * window and its own easing, so a dropped frame can never jump the mark or the
 * wordmark from one stage straight to settled. The empty profile cover and
 * reduced motion do not read this clock at all - they paint the settled frame
 * from frame one.
 */
internal object SplashTimeline {

    /** Cold reveal, then hold until Home is ready. */
    const val COLD_REVEAL_MS = 1_500L

    /** Compressed warm reveal, then hold until Home is ready. */
    const val WARM_REVEAL_MS = 800L

    // Cold stage windows. Order and overlaps are part of the choreography.
    const val COLD_STREAK_START_MS = 0L
    const val COLD_STREAK_END_MS = 700L
    const val COLD_RING_START_MS = 250L
    const val COLD_RING_END_MS = 950L
    const val COLD_MARK_START_MS = 300L
    const val COLD_MARK_END_MS = 1_000L
    const val COLD_LETTER_START_MS = 550L
    const val COLD_LETTER_END_MS = 1_300L
    const val COLD_LETTER_STAGGER_MS = 45L
    const val COLD_LETTER_DURATION_MS = 420L
    const val COLD_SHEEN_START_MS = 1_100L
    const val COLD_SHEEN_END_MS = 1_500L
    const val COLD_CAPSULE_START_MS = 1_300L
    const val COLD_CAPSULE_END_MS = 1_500L

    // Warm stage windows: the same reveal compressed, without streaks or ring.
    const val WARM_MARK_START_MS = 0L
    const val WARM_MARK_END_MS = 500L
    const val WARM_LETTER_START_MS = 200L
    const val WARM_LETTER_END_MS = 700L
    const val WARM_LETTER_STAGGER_MS = 30L
    const val WARM_LETTER_DURATION_MS = 280L
    const val WARM_SHEEN_START_MS = 500L
    const val WARM_SHEEN_END_MS = 800L
    const val WARM_CAPSULE_START_MS = 800L
    const val WARM_CAPSULE_END_MS = 1_000L

    /** How long the reveal clock runs for [mode]. */
    fun revealMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_REVEAL_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_REVEAL_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    /** Elapsed reveal time for a linear 0..1 clock. */
    fun elapsedMs(progress: Float, mode: LaunchSplashMode): Long =
        (progress.coerceIn(0f, 1f) * revealMs(mode)).roundToLong()

    /** Linear fraction of [elapsedMs] through one stage window. */
    fun fraction(elapsedMs: Long, startMs: Long, endMs: Long): Float {
        if (endMs <= startMs) return if (elapsedMs >= endMs) 1f else 0f
        return (
            (elapsedMs - startMs).toFloat() / (endMs - startMs).toFloat()
            ).coerceIn(0f, 1f)
    }

    fun streakFraction(elapsedMs: Long): Float =
        fraction(elapsedMs, COLD_STREAK_START_MS, COLD_STREAK_END_MS)

    fun ringFraction(elapsedMs: Long): Float =
        fraction(elapsedMs, COLD_RING_START_MS, COLD_RING_END_MS)

    /** Raw progress of the mark resolve window. */
    fun resolveFraction(elapsedMs: Long, mode: LaunchSplashMode): Float = when (mode) {
        LaunchSplashMode.ANIMATED_COLD ->
            fraction(elapsedMs, COLD_MARK_START_MS, COLD_MARK_END_MS)
        LaunchSplashMode.ANIMATED_WARM ->
            fraction(elapsedMs, WARM_MARK_START_MS, WARM_MARK_END_MS)
        LaunchSplashMode.STATIC_PROFILE -> 1f
    }

    /**
     * Whole-mark screen-space scale: the system frame's painted bounds at
     * 0.64 (absolute, so phone lockup fit cannot shrink the handoff), an
     * overshoot to 1.04 of [fitScale], then settled at [fitScale]. The mark
     * is never clipped.
     */
    fun markScale(
        elapsedMs: Long,
        mode: LaunchSplashMode,
        fitScale: Float = 1f,
    ): Float {
        val t = resolveFraction(elapsedMs, mode)
        val fittedOvershoot = MARK_OVERSHOOT_SCALE * fitScale
        val peak = maxOf(fittedOvershoot, MARK_HANDOFF_SCALE)
        return if (t <= MARK_OVERSHOOT_AT) {
            val u = easeOutCubic(t / MARK_OVERSHOOT_AT)
            MARK_HANDOFF_SCALE + (peak - MARK_HANDOFF_SCALE) * u
        } else {
            val u = smoothstep(0f, 1f, (t - MARK_OVERSHOOT_AT) / (1f - MARK_OVERSHOOT_AT))
            peak + (fitScale - peak) * u
        }
    }

    /** Mark alpha: present from the handoff frame, then resolves to full. */
    fun markAlpha(elapsedMs: Long, mode: LaunchSplashMode): Float {
        val t = resolveFraction(elapsedMs, mode)
        return MARK_HANDOFF_ALPHA +
            (1f - MARK_HANDOFF_ALPHA) * easeOutCubic(t)
    }

    private fun letterStartMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_LETTER_START_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_LETTER_START_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    private fun letterEndMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_LETTER_END_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_LETTER_END_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    private fun letterStaggerMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_LETTER_STAGGER_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_LETTER_STAGGER_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    private fun letterDurationMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_LETTER_DURATION_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_LETTER_DURATION_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    /** Wordmark tracking and anchor settle across the letters window. */
    fun wordSettleFraction(elapsedMs: Long, mode: LaunchSplashMode): Float =
        easeOutCubic(fraction(elapsedMs, letterStartMs(mode), letterEndMs(mode)))

    /** One letter's eased progress: rise, alpha and spread all read this. */
    fun wordLetterProgress(
        elapsedMs: Long,
        index: Int,
        count: Int,
        mode: LaunchSplashMode,
    ): Float {
        val safeIndex = index.coerceAtMost((count - 1).coerceAtLeast(0))
        val startMs = letterStartMs(mode) + safeIndex * letterStaggerMs(mode)
        return easeOutCubic(
            fraction(elapsedMs, startMs, startMs + letterDurationMs(mode))
        )
    }

    fun sheenFraction(elapsedMs: Long, mode: LaunchSplashMode): Float = when (mode) {
        LaunchSplashMode.ANIMATED_COLD ->
            fraction(elapsedMs, COLD_SHEEN_START_MS, COLD_SHEEN_END_MS)
        LaunchSplashMode.ANIMATED_WARM ->
            fraction(elapsedMs, WARM_SHEEN_START_MS, WARM_SHEEN_END_MS)
        LaunchSplashMode.STATIC_PROFILE -> 1f
    }

    fun capsuleFraction(elapsedMs: Long, mode: LaunchSplashMode): Float = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> easeOutCubic(
            fraction(elapsedMs, COLD_CAPSULE_START_MS, COLD_CAPSULE_END_MS)
        )
        LaunchSplashMode.ANIMATED_WARM -> easeOutCubic(
            fraction(elapsedMs, WARM_CAPSULE_START_MS, WARM_CAPSULE_END_MS)
        )
        LaunchSplashMode.STATIC_PROFILE -> 1f
    }

    /** Glow follows the streak gather on cold and the mark resolve on warm. */
    fun glowFraction(elapsedMs: Long, mode: LaunchSplashMode): Float = when (mode) {
        LaunchSplashMode.ANIMATED_COLD ->
            smoothstep(0f, COLD_STREAK_END_MS.toFloat(), elapsedMs.toFloat())
        LaunchSplashMode.ANIMATED_WARM ->
            smoothstep(0f, WARM_MARK_END_MS.toFloat(), elapsedMs.toFloat())
        LaunchSplashMode.STATIC_PROFILE -> 1f
    }

    /** The reveal stage reached at [elapsedMs], for the diagnostics line. */
    fun stageAt(
        mode: LaunchSplashMode,
        elapsedMs: Long,
        reducedMotion: Boolean,
    ): String = when {
        mode == LaunchSplashMode.STATIC_PROFILE || reducedMotion -> "settled"
        mode == LaunchSplashMode.ANIMATED_COLD -> when {
            elapsedMs >= COLD_REVEAL_MS -> "hold"
            elapsedMs >= COLD_SHEEN_START_MS -> "sheen"
            elapsedMs >= COLD_LETTER_START_MS -> "letters"
            elapsedMs >= COLD_RING_START_MS -> "ring"
            else -> "streaks"
        }
        else -> when {
            elapsedMs >= WARM_REVEAL_MS -> "hold"
            elapsedMs >= WARM_SHEEN_START_MS -> "sheen"
            elapsedMs >= WARM_LETTER_START_MS -> "letters"
            else -> "mark"
        }
    }
}

internal const val MARK_HANDOFF_SCALE = 0.64f
internal const val MARK_OVERSHOOT_SCALE = 1.04f
internal const val MARK_OVERSHOOT_AT = 0.72f
internal const val MARK_HANDOFF_ALPHA = 0.88f

/** The hold's gentle breathing: 1.0 down to 0.88 and back over 1.6s. */
internal const val SPLASH_PULSE_MIN_ALPHA = 0.88f
internal const val SPLASH_PULSE_HALF_PERIOD_MS = 800

/** A slow rotation of the faint hold arcs around the ring. */
internal const val SPLASH_SHIMMER_PERIOD_MS = 3_200

/** Capsule is a status hint, never the show. */
internal const val SPLASH_CAPSULE_MAX_ALPHA = 0.72f

/** The reveal stage at dismissal, including reduced motion and profile. */
internal fun launchSplashRevealStage(
    mode: LaunchSplashMode,
    elapsedMs: Long,
    reducedMotion: Boolean,
): String = SplashTimeline.stageAt(mode, elapsedMs, reducedMotion)

internal fun easeOutCubic(t: Float): Float {
    val inverse = 1f - t.coerceIn(0f, 1f)
    return 1f - inverse * inverse * inverse
}

internal fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
    if (edge1 <= edge0) return if (value >= edge1) 1f else 0f
    val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
