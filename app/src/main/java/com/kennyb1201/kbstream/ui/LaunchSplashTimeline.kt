package com.kennyb1201.kbstream.ui

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The launch splash's linear millisecond timeline.
 *
 * The reveal is a clock, not one globally eased fraction: each beat owns its
 * window and its own easing, so a dropped frame can never jump the mark or the
 * wordmark from one stage straight to settled. The empty profile cover and
 * reduced motion do not read this clock at all - they paint the settled frame
 * from frame one.
 */
internal object SplashTimeline {

    /** Cold reveal, then hold until Home is ready. */
    const val COLD_REVEAL_MS = 2_500L

    /** Compressed warm reveal, then hold until Home is ready. */
    const val WARM_REVEAL_MS = 1_250L

    // Cold stage windows. Order and overlaps are part of the choreography.
    const val COLD_HANDOFF_END_MS = 250L
    const val COLD_POINTS_START_MS = 200L
    const val COLD_POINTS_END_MS = 1_050L
    const val COLD_CONVERGE_START_MS = COLD_POINTS_START_MS
    const val COLD_CONVERGE_END_MS = COLD_POINTS_END_MS
    const val COLD_CONVERGE_DELAY_SPAN_MS = 250L
    const val COLD_POINT_FADE_IN_MS = 150L
    const val COLD_RING_START_MS = 950L
    const val COLD_RING_END_MS = 1_350L
    const val COLD_MERGE_START_MS = COLD_RING_START_MS
    const val COLD_MERGE_END_MS = COLD_RING_END_MS
    const val COLD_MARK_START_MS = COLD_MERGE_START_MS
    const val COLD_MARK_END_MS = COLD_MERGE_END_MS
    const val COLD_LETTER_START_MS = 1_200L
    const val COLD_LETTER_END_MS = 1_850L
    const val COLD_LETTER_STAGGER_MS = 55L
    const val COLD_LETTER_DURATION_MS = 420L
    const val COLD_DISSOLVE_START_MS = 1_800L
    const val COLD_DISSOLVE_END_MS = 2_150L
    const val COLD_RULE_START_MS = COLD_DISSOLVE_START_MS
    const val COLD_RULE_END_MS = COLD_DISSOLVE_END_MS
    const val COLD_HOLD_START_MS = 2_100L
    const val COLD_HOLD_END_MS = COLD_REVEAL_MS
    const val COLD_SHEEN_START_MS = 2_200L
    const val COLD_SHEEN_END_MS = 2_500L
    const val COLD_CAPSULE_START_MS = 2_050L
    const val COLD_CAPSULE_END_MS = 2_500L

    // Warm stage windows: the same beats compressed, with the fixed 14-point subset.
    const val WARM_HANDOFF_END_MS = 120L
    const val WARM_POINTS_START_MS = 100L
    const val WARM_POINTS_END_MS = 560L
    const val WARM_CONVERGE_START_MS = WARM_POINTS_START_MS
    const val WARM_CONVERGE_END_MS = WARM_POINTS_END_MS
    const val WARM_CONVERGE_DELAY_SPAN_MS = 130L
    const val WARM_POINT_FADE_IN_MS = 80L
    const val WARM_RING_START_MS = 500L
    const val WARM_RING_END_MS = 720L
    const val WARM_MERGE_START_MS = WARM_RING_START_MS
    const val WARM_MERGE_END_MS = WARM_RING_END_MS
    const val WARM_MARK_START_MS = WARM_MERGE_START_MS
    const val WARM_MARK_END_MS = WARM_MERGE_END_MS
    const val WARM_LETTER_START_MS = 640L
    const val WARM_LETTER_END_MS = 980L
    const val WARM_LETTER_STAGGER_MS = 20L
    const val WARM_LETTER_DURATION_MS = 200L
    const val WARM_DISSOLVE_START_MS = 950L
    const val WARM_DISSOLVE_END_MS = 1_120L
    const val WARM_RULE_START_MS = WARM_DISSOLVE_START_MS
    const val WARM_RULE_END_MS = WARM_DISSOLVE_END_MS
    const val WARM_HOLD_START_MS = 1_100L
    const val WARM_HOLD_END_MS = WARM_REVEAL_MS
    const val WARM_SHEEN_START_MS = 1_100L
    const val WARM_SHEEN_END_MS = 1_250L
    const val WARM_CAPSULE_START_MS = 1_050L
    const val WARM_CAPSULE_END_MS = 1_250L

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

    fun handoffEndMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_HANDOFF_END_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_HANDOFF_END_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    fun convergeStartMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_CONVERGE_START_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_CONVERGE_START_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    fun convergeEndMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_CONVERGE_END_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_CONVERGE_END_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    fun convergeDelaySpanMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_CONVERGE_DELAY_SPAN_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_CONVERGE_DELAY_SPAN_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    fun pointFadeInMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_POINT_FADE_IN_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_POINT_FADE_IN_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    fun mergeStartMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_MERGE_START_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_MERGE_START_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    fun mergeEndMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_MERGE_END_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_MERGE_END_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    fun dissolveStartMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_DISSOLVE_START_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_DISSOLVE_START_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    fun dissolveEndMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_DISSOLVE_END_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_DISSOLVE_END_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    fun holdStartMs(mode: LaunchSplashMode): Long = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> COLD_HOLD_START_MS
        LaunchSplashMode.ANIMATED_WARM -> WARM_HOLD_START_MS
        LaunchSplashMode.STATIC_PROFILE -> 0L
    }

    /** Raw progress of the merge window. */
    fun mergeFraction(elapsedMs: Long, mode: LaunchSplashMode): Float =
        fraction(elapsedMs, mergeStartMs(mode), mergeEndMs(mode))

    /** Raw progress of the ring fade-in window, kept for the draw contract. */
    fun ringFraction(
        elapsedMs: Long,
        mode: LaunchSplashMode = LaunchSplashMode.ANIMATED_COLD,
    ): Float = fraction(elapsedMs, mergeStartMs(mode), mergeEndMs(mode))

    /** Continuous ring alpha: fades in over merge, holds, then fades out over dissolve. */
    fun ringAlpha(elapsedMs: Long, mode: LaunchSplashMode): Float {
        if (mode == LaunchSplashMode.STATIC_PROFILE) return 0f
        val fadeIn = smoothstep(
            mergeStartMs(mode).toFloat(),
            mergeEndMs(mode).toFloat(),
            elapsedMs.toFloat()
        )
        val fadeOut = 1f - smoothstep(
            dissolveStartMs(mode).toFloat(),
            dissolveEndMs(mode).toFloat(),
            elapsedMs.toFloat()
        )
        return (SPLASH_RING_PEAK_ALPHA * fadeIn * fadeOut)
            .coerceIn(0f, SPLASH_RING_PEAK_ALPHA)
    }

    /** Raw progress of the dissolve + rule window. */
    fun dissolveFraction(elapsedMs: Long, mode: LaunchSplashMode): Float =
        fraction(elapsedMs, dissolveStartMs(mode), dissolveEndMs(mode))

    /** Raw progress of the underline rule window. */
    fun ruleFraction(elapsedMs: Long, mode: LaunchSplashMode): Float = when (mode) {
        LaunchSplashMode.ANIMATED_COLD ->
            fraction(elapsedMs, COLD_RULE_START_MS, COLD_RULE_END_MS)
        LaunchSplashMode.ANIMATED_WARM ->
            fraction(elapsedMs, WARM_RULE_START_MS, WARM_RULE_END_MS)
        LaunchSplashMode.STATIC_PROFILE -> 0f
    }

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
     * overshoot to 1.03 of [fitScale], then settled at [fitScale]. The mark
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
        val windowEnd = letterEndMs(mode)
        val startMs = (letterStartMs(mode) + safeIndex * letterStaggerMs(mode))
            .coerceAtMost(windowEnd)
        val finishMs = (startMs + letterDurationMs(mode)).coerceAtMost(windowEnd)
        return easeOutCubic(fraction(elapsedMs, startMs, finishMs))
    }

    /** One point's convergence start offset from its deterministic delay fraction. */
    fun pointStartMs(delayFraction: Float, mode: LaunchSplashMode): Long {
        if (mode == LaunchSplashMode.STATIC_PROFILE) return 0L
        val start = convergeStartMs(mode)
        val span = convergeDelaySpanMs(mode)
        return start + (delayFraction.coerceIn(0f, 1f) * span.toFloat()).roundToLong()
    }

    /** Every point arrives at the same converge end; only the start offsets stagger. */
    fun pointEndMs(mode: LaunchSplashMode): Long = convergeEndMs(mode)

    /** A convergence point's alpha: deterministic cap, fade-in, then merge fade-out. */
    fun pointAlpha(
        delayFraction: Float,
        alphaCap: Float,
        mode: LaunchSplashMode,
        elapsedMs: Long,
    ): Float {
        if (mode == LaunchSplashMode.STATIC_PROFILE) return 0f
        val startMs = pointStartMs(delayFraction, mode)
        if (elapsedMs <= startMs) return 0f
        val fadeIn = smoothstep(
            0f,
            pointFadeInMs(mode).toFloat(),
            (elapsedMs - startMs).toFloat()
        )
        val fadeOut = 1f - smoothstep(0f, 1f, mergeFraction(elapsedMs, mode))
        return alphaCap * fadeIn * fadeOut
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

    /**
     * The centre glow's actual peak alpha: the handoff glow fades in to 0.10,
     * then one soft bloom adds up to 0.08 and decays back to the base by the
     * end of the merge window (peak <= 0.18, handoff peak <= 0.12).
     */
    fun glowAlpha(elapsedMs: Long, mode: LaunchSplashMode): Float = when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> glowValue(
            elapsedMs = elapsedMs,
            handoffEndMs = COLD_HANDOFF_END_MS,
            mergeStartMs = COLD_MERGE_START_MS,
            mergeEndMs = COLD_MERGE_END_MS
        )
        LaunchSplashMode.ANIMATED_WARM -> glowValue(
            elapsedMs = elapsedMs,
            handoffEndMs = WARM_HANDOFF_END_MS,
            mergeStartMs = WARM_MERGE_START_MS,
            mergeEndMs = WARM_MERGE_END_MS
        )
        LaunchSplashMode.STATIC_PROFILE -> SPLASH_GLOW_HANDOFF_ALPHA
    }

    /** Glow as a 0..1 fraction of the bloom brush's peak. */
    fun glowFraction(elapsedMs: Long, mode: LaunchSplashMode): Float = when (mode) {
        LaunchSplashMode.STATIC_PROFILE -> 1f
        else -> (glowAlpha(elapsedMs, mode) / SPLASH_GLOW_BLOOM_PEAK_ALPHA)
            .coerceIn(0f, 1f)
    }

    private fun glowValue(
        elapsedMs: Long,
        handoffEndMs: Long,
        mergeStartMs: Long,
        mergeEndMs: Long,
    ): Float {
        val base = SPLASH_GLOW_HANDOFF_ALPHA * smoothstep(
            0f,
            handoffEndMs.toFloat(),
            elapsedMs.toFloat()
        )
        val riseEndMs = mergeStartMs +
            ((mergeEndMs - mergeStartMs).toFloat() * SPLASH_GLOW_BLOOM_RISE_FRACTION)
                .roundToLong()
        val rise = smoothstep(
            mergeStartMs.toFloat(),
            riseEndMs.toFloat(),
            elapsedMs.toFloat()
        )
        val fall = 1f - smoothstep(
            riseEndMs.toFloat(),
            mergeEndMs.toFloat(),
            elapsedMs.toFloat()
        )
        val bloom = SPLASH_GLOW_BLOOM_EXTRA_ALPHA * rise * fall
        return (base + bloom).coerceIn(0f, SPLASH_GLOW_BLOOM_PEAK_ALPHA)
    }

    /** The reveal stage reached at [elapsedMs], for the diagnostics line. */
    fun stageAt(
        mode: LaunchSplashMode,
        elapsedMs: Long,
        reducedMotion: Boolean,
    ): String = when {
        mode == LaunchSplashMode.STATIC_PROFILE || reducedMotion -> "settled"
        mode == LaunchSplashMode.ANIMATED_COLD -> when {
            elapsedMs >= COLD_HOLD_START_MS -> "hold"
            elapsedMs >= COLD_DISSOLVE_START_MS -> "dissolve"
            elapsedMs >= COLD_LETTER_START_MS -> "letters"
            elapsedMs >= COLD_RING_START_MS -> "ring"
            else -> "points"
        }
        else -> when {
            elapsedMs >= WARM_HOLD_START_MS -> "hold"
            elapsedMs >= WARM_DISSOLVE_START_MS -> "dissolve"
            elapsedMs >= WARM_LETTER_START_MS -> "letters"
            elapsedMs >= WARM_RING_START_MS -> "ring"
            else -> "points"
        }
    }
}

internal const val MARK_HANDOFF_SCALE = 0.64f
internal const val MARK_OVERSHOOT_SCALE = 1.03f
internal const val MARK_OVERSHOOT_AT = 0.72f
internal const val MARK_HANDOFF_ALPHA = 0.88f

/** The hold's gentle breathing: 1.0 down to 0.88 and back over 1.6s. */
internal const val SPLASH_PULSE_MIN_ALPHA = 0.88f
internal const val SPLASH_PULSE_HALF_PERIOD_MS = 800

/** A slow rotation of the faint hold arcs around the ring. */
internal const val SPLASH_SHIMMER_PERIOD_MS = 3_200

/** Capsule is a status hint, never the show. */
internal const val SPLASH_CAPSULE_MAX_ALPHA = 0.72f

// ------------------------------------------------------------------ glow

internal const val SPLASH_GLOW_HANDOFF_ALPHA = 0.10f
internal const val SPLASH_GLOW_BLOOM_EXTRA_ALPHA = 0.08f
internal const val SPLASH_GLOW_BLOOM_PEAK_ALPHA = 0.18f
private const val SPLASH_GLOW_BLOOM_RISE_FRACTION = 0.35f

// ----------------------------------------------------------- geometry values

internal const val SPLASH_COLD_POINT_COUNT = 24
internal const val SPLASH_WARM_POINT_COUNT = 14
internal const val SPLASH_WARM_POINT_MODULUS = 12
internal const val SPLASH_WARM_POINT_REMAINDER = 7
internal const val SPLASH_DISSOLVE_POINT_STEP = 3
internal const val SPLASH_RING_RADIUS_FACTOR = 0.78f
internal const val SPLASH_RING_STROKE_DP = 2f
internal const val SPLASH_RING_PEAK_ALPHA = 0.85f
internal const val SPLASH_POINT_RING_STEP_DEGREES = 15f
internal const val SPLASH_POINT_CORE_RADIUS_DP = 2.5f
internal const val SPLASH_POINT_HALO_RADIUS_DP = 5f
internal const val SPLASH_POINT_CORE_WHITE_MIX = 0.35f
internal const val SPLASH_POINT_HALO_ALPHA = 0.25f
internal const val SPLASH_POINT_TRAIL_MS = 90L
internal const val SPLASH_POINT_TRAIL_WIDTH_DP = 1.5f
internal const val SPLASH_POINT_TRAIL_ALPHA_FACTOR = 0.35f
internal const val SPLASH_POINT_BOW_DP = 5f
internal const val SPLASH_POINT_MERGE_SHRINK = 0.65f
internal const val SPLASH_DISSOLVE_DISTANCE_DP = 18f
internal const val SPLASH_RULE_WIDTH_DP = 2f
internal const val SPLASH_RULE_ALPHA = 0.8f
internal const val SPLASH_RULE_GAP_DP = 10f

/** A single deterministic constellation point, in normalised ring-radius units. */
internal data class SplashPointSpec(
    val index: Int,
    val ringAngleDegrees: Float,
    val startAngleOffsetDegrees: Float,
    val startRadiusFactor: Float,
    val alphaCap: Float,
    val delayFraction: Float,
)

// Fixed per-index tables: same 24 points, same paths, every launch and device.
private val SPLASH_POINT_START_RADIUS = floatArrayOf(
    2.55f, 2.10f, 1.93f, 2.42f, 2.27f, 1.98f, 2.60f, 2.16f,
    1.90f, 2.48f, 2.33f, 2.04f, 2.58f, 2.21f, 1.96f, 2.45f,
    2.30f, 2.00f, 2.53f, 2.12f, 1.91f, 2.38f, 2.25f, 2.06f
)

private val SPLASH_POINT_ALPHA = floatArrayOf(
    0.88f, 0.64f, 0.78f, 0.92f, 0.58f, 0.84f, 0.71f, 0.95f,
    0.61f, 0.82f, 0.73f, 0.90f, 0.56f, 0.79f, 0.86f, 0.67f,
    0.94f, 0.60f, 0.76f, 0.89f, 0.62f, 0.83f, 0.70f, 0.55f
)

private val SPLASH_POINT_DELAY = floatArrayOf(
    0.00f, 0.62f, 0.28f, 0.90f, 0.44f, 0.12f, 0.76f, 0.55f,
    1.00f, 0.35f, 0.70f, 0.05f, 0.83f, 0.20f, 0.48f, 0.95f,
    0.15f, 0.66f, 0.40f, 0.88f, 0.25f, 0.58f, 0.78f, 0.08f
)

// Golden-angle scatter (i * 137.5 degrees, baked as constants).
private val SPLASH_POINT_ANGLE_OFFSET = floatArrayOf(
    0.0f, 137.5f, 275.0f, 52.5f, 190.0f, 327.5f, 105.0f, 242.5f,
    20.0f, 157.5f, 295.0f, 72.5f, 210.0f, 347.5f, 125.0f, 262.5f,
    40.0f, 177.5f, 315.0f, 92.5f, 230.0f, 7.5f, 145.0f, 282.5f
)

private fun splashPointSpec(index: Int): SplashPointSpec = SplashPointSpec(
    index = index,
    ringAngleDegrees = index * SPLASH_POINT_RING_STEP_DEGREES - 90f,
    startAngleOffsetDegrees = SPLASH_POINT_ANGLE_OFFSET[index],
    startRadiusFactor = SPLASH_POINT_START_RADIUS[index],
    alphaCap = SPLASH_POINT_ALPHA[index],
    delayFraction = SPLASH_POINT_DELAY[index]
)

private val COLD_POINT_TABLE: List<SplashPointSpec> =
    List(SPLASH_COLD_POINT_COUNT) { splashPointSpec(it) }

private val WARM_POINT_TABLE: List<SplashPointSpec> =
    COLD_POINT_TABLE.filter { isSplashWarmPointIndex(it.index) }

internal fun isSplashWarmPointIndex(index: Int): Boolean =
    index % SPLASH_WARM_POINT_MODULUS < SPLASH_WARM_POINT_REMAINDER

internal fun isSplashDissolvePoint(index: Int): Boolean =
    index % SPLASH_DISSOLVE_POINT_STEP == 0

/** The fixed cold (24) or warm (14) point table; the same objects on every call. */
internal fun splashPointTable(mode: LaunchSplashMode): List<SplashPointSpec> = when (mode) {
    LaunchSplashMode.ANIMATED_COLD -> COLD_POINT_TABLE
    LaunchSplashMode.ANIMATED_WARM -> WARM_POINT_TABLE
    LaunchSplashMode.STATIC_PROFILE -> emptyList()
}

internal fun splashPointTable(warm: Boolean): List<SplashPointSpec> =
    if (warm) WARM_POINT_TABLE else COLD_POINT_TABLE

/** Ring endpoint for [spec], normalised so the ring radius is exactly 1. */
internal fun splashPointRingPosition(spec: SplashPointSpec): Offset {
    val radians = spec.ringAngleDegrees * (PI / 180.0)
    return Offset(cos(radians).toFloat(), sin(radians).toFloat())
}

/** Scatter start for [spec], in normalised ring-radius units. */
internal fun splashPointStartPosition(spec: SplashPointSpec): Offset {
    val degrees = spec.ringAngleDegrees + spec.startAngleOffsetDegrees
    val radians = degrees * (PI / 180.0)
    return Offset(
        cos(radians).toFloat() * spec.startRadiusFactor,
        sin(radians).toFloat() * spec.startRadiusFactor
    )
}

/** Alternating bow sign by index parity. */
internal fun splashPointBowSign(index: Int): Float = if (index % 2 == 0) 1f else -1f

/**
 * One point's path position in normalised ring units: straight start-to-ring
 * interpolation at [eased] progress plus a perpendicular bow that peaks at the
 * midpoint and returns to zero on the ring. No orbit, no angular sweep.
 */
internal fun splashPointPathPoint(
    startX: Float,
    startY: Float,
    endX: Float,
    endY: Float,
    eased: Float,
    bowRingUnits: Float,
    bowSign: Float,
): Offset {
    val chordX = endX - startX
    val chordY = endY - startY
    val squared = chordX.toDouble() * chordX + chordY.toDouble() * chordY
    val length = sqrt(squared).toFloat()
    val perpX = if (length > 0f) -chordY / length else 0f
    val perpY = if (length > 0f) chordX / length else 0f
    val bow = bowRingUnits * sin(PI * eased.toDouble()).toFloat() * bowSign
    return Offset(
        startX + chordX * eased + perpX * bow,
        startY + chordY * eased + perpY * bow
    )
}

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
