package com.kennyb1201.kbstream.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.LaunchSplashMode
import com.kennyb1201.kbstream.ui.SPLASH_CAPSULE_MAX_ALPHA
import com.kennyb1201.kbstream.ui.SPLASH_DISSOLVE_DISTANCE_DP
import com.kennyb1201.kbstream.ui.SPLASH_POINT_BOW_DP
import com.kennyb1201.kbstream.ui.SPLASH_POINT_CORE_RADIUS_DP
import com.kennyb1201.kbstream.ui.SPLASH_POINT_CORE_WHITE_MIX
import com.kennyb1201.kbstream.ui.SPLASH_POINT_HALO_ALPHA
import com.kennyb1201.kbstream.ui.SPLASH_POINT_HALO_RADIUS_DP
import com.kennyb1201.kbstream.ui.SPLASH_POINT_MERGE_SHRINK
import com.kennyb1201.kbstream.ui.SPLASH_POINT_TRAIL_ALPHA_FACTOR
import com.kennyb1201.kbstream.ui.SPLASH_POINT_TRAIL_MS
import com.kennyb1201.kbstream.ui.SPLASH_POINT_TRAIL_WIDTH_DP
import com.kennyb1201.kbstream.ui.SPLASH_PULSE_HALF_PERIOD_MS
import com.kennyb1201.kbstream.ui.SPLASH_PULSE_MIN_ALPHA
import com.kennyb1201.kbstream.ui.SPLASH_RING_RADIUS_FACTOR
import com.kennyb1201.kbstream.ui.SPLASH_RING_STROKE_DP
import com.kennyb1201.kbstream.ui.SPLASH_RULE_ALPHA
import com.kennyb1201.kbstream.ui.SPLASH_RULE_GAP_DP
import com.kennyb1201.kbstream.ui.SPLASH_RULE_WIDTH_DP
import com.kennyb1201.kbstream.ui.SPLASH_SHIMMER_PERIOD_MS
import com.kennyb1201.kbstream.ui.SplashTimeline
import com.kennyb1201.kbstream.ui.easeOutCubic
import com.kennyb1201.kbstream.ui.isSplashDissolvePoint
import com.kennyb1201.kbstream.ui.smoothstep
import com.kennyb1201.kbstream.ui.splashPointBowSign
import com.kennyb1201.kbstream.ui.splashPointPathPoint
import com.kennyb1201.kbstream.ui.splashPointRingPosition
import com.kennyb1201.kbstream.ui.splashPointStartPosition
import com.kennyb1201.kbstream.ui.splashPointTable
import com.kennyb1201.kbstream.ui.theme.KBBrandAccent
import com.kennyb1201.kbstream.ui.theme.KBBrandAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBVoid
import kotlin.math.roundToInt

/**
 * The Compose half of the launch splash.
 *
 * [LaunchSplashMode.ANIMATED_COLD] is the full brand moment on a linear
 * millisecond clock (see [SplashTimeline]): the FIRST frame is the icon-only
 * frame the launch theme's window background already painted (see
 * @drawable/splash_background / Theme.KBStream.Splash), at the same
 * `splash_logo_size` and centred. From there 24 deterministic points drift in
 * from the void to a ring around the whole original mark, merge into that ring
 * with one soft bloom, the whole mark resolves from the handoff bounds, the
 * wordmark staggers in per letter into its tracked settle as the mark eases
 * left, a subset of points dissolves outward while the accent underline rule
 * draws beneath the wordmark, and the finished lockup holds for one sheen.
 * During a genuine loading hold after the reveal the mark breathes and faint
 * arcs shimmer around the ring until the shell fades the cover out.
 *
 * [LaunchSplashMode.ANIMATED_WARM] is the compressed version of the same
 * beats with the fixed 14-point subset and the same late capsule rule.
 *
 * [LaunchSplashMode.STATIC_PROFILE] paints the settled lockup - the whole
 * `ic_brand_mark`, wordmark and capsule - from frame one, with no entrance and
 * no constellation points or underline rule.
 *
 * Reduced motion paints the settled lockup immediately, with no entrance and
 * no floor. The colour comes from [KBVoid], not a literal, so an AMOLED viewer
 * gets the pure-black background the rest of the app is painting under it.
 *
 * The cover takes no focus. When [onSkip] is non-null, one tap on the cover
 * (with no ripple) and its accessibility dismiss action invoke it; the shell
 * owns the matching key/Back skip handling and the one-press consumption.
 */
@Composable
internal fun LaunchSplash(
    mode: LaunchSplashMode = LaunchSplashMode.ANIMATED_COLD,
    showCapsule: Boolean = true,
    onSkip: (() -> Unit)? = null,
) {
    val logoSize = dimensionResource(R.dimen.splash_logo_size)
    val reducedMotion = rememberReducedMotion()
    val animateCold = mode == LaunchSplashMode.ANIMATED_COLD && !reducedMotion
    val animateWarm = mode == LaunchSplashMode.ANIMATED_WARM && !reducedMotion
    val animate = animateCold || animateWarm
    val entrance = remember(mode) { Animatable(if (animate) 0f else 1f) }
    val progress: State<Float> = remember(entrance) { derivedStateOf { entrance.value } }
    // The capsule may appear only from its late reveal window and only while
    // the content behind the cover is still not ready. If it is ready, no
    // loading bar ever paints.
    val capsuleAllowed = showCapsule
    var started by remember(mode) { mutableStateOf(!animate) }
    var entranceComplete by remember(mode) { mutableStateOf(!animate) }
    val holdMotionEnabled = animate && entranceComplete && showCapsule
    val pulse = rememberSplashPulse(enabled = holdMotionEnabled)
    val shimmer = rememberSplashShimmer(enabled = holdMotionEnabled)

    LaunchedEffect(mode, animate) {
        if (animate) {
            // Frame one is the system starting window's icon-only frame. The
            // reveal starts on the next frame so that frame actually gets
            // painted before the wordmark exists.
            withFrameNanos { }
            started = true
        }
    }
    LaunchedEffect(mode, animate, started) {
        if (animate && started) {
            entrance.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (animateCold) {
                        SplashTimeline.COLD_REVEAL_MS.toInt()
                    } else {
                        SplashTimeline.WARM_REVEAL_MS.toInt()
                    },
                    easing = LinearEasing
                )
            )
            // The hold motion starts when the reveal itself ends (2,500ms
            // cold / 1,250ms warm), never after the floor and never during a
            // reveal beat: if readiness is late the breathing and ring
            // shimmer keep moving until the cover is dismissed.
            entranceComplete = true
        }
    }

    val density = LocalDensity.current
    val verticalSettlePx = with(density) {
        ((SpinnerGap + TrackHeight) / 2).toPx()
    }

    val skipModifier = if (onSkip != null) {
        Modifier
            .pointerInput(onSkip) {
                detectTapGestures { onSkip() }
            }
            .semantics {
                dismiss {
                    onSkip()
                    true
                }
            }
    } else {
        Modifier
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            .then(skipModifier),
        contentAlignment = Alignment.Center
    ) {
        val canvasWidth = maxWidth
        val canvasHeight = maxHeight
        if (animate && !started) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.requiredSize(logoSize)
            )
        } else {
            SplashGlow(progress = progress, mode = mode)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    val fraction = capsuleFractionAt(
                        progress = progress.value,
                        mode = mode,
                        animate = animate,
                        capsuleAllowed = capsuleAllowed
                    )
                    translationY = verticalSettlePx * (1f - fraction)
                }
            ) {
                LockupRow(
                    mode = mode,
                    progress = progress,
                    pulse = pulse,
                    shimmer = shimmer,
                    holdMotionEnabled = holdMotionEnabled,
                    canvasWidth = canvasWidth,
                    canvasHeight = canvasHeight
                )
                Spacer(Modifier.height(SpinnerGap))
                Box(
                    modifier = Modifier
                        .width(TrackWidth)
                        .height(TrackHeight)
                ) {
                    if (capsuleAllowed) {
                        SplashProgress(
                            modifier = Modifier.graphicsLayer {
                                alpha = SPLASH_CAPSULE_MAX_ALPHA * capsuleFractionAt(
                                    progress = progress.value,
                                    mode = mode,
                                    animate = animate,
                                    capsuleAllowed = true
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * The settled horizontal lockup: tight whole mark, 12dp visible gap, tracked
 * wordmark, laid out once and animated only through transform and alpha.
 *
 * The wordmark is eight pre-measured letters positioned at the final 6sp
 * tracking; the reveal changes their alpha, rise and letter spread on the draw
 * path, so no frame re-measures the wordmark. The row scales down as one unit
 * on phones when its natural width would exceed 80% of the screen, keeping
 * the wordmark on one line and unclipped.
 */
@Composable
private fun LockupRow(
    mode: LaunchSplashMode,
    progress: State<Float>,
    pulse: State<Float>,
    shimmer: State<Float>,
    holdMotionEnabled: Boolean,
    canvasWidth: Dp,
    canvasHeight: Dp,
) {
    val reducedMotion = rememberReducedMotion()
    val animateCold = mode == LaunchSplashMode.ANIMATED_COLD && !reducedMotion
    val animateWarm = mode == LaunchSplashMode.ANIMATED_WARM && !reducedMotion
    val animate = animateCold || animateWarm
    val wordmark = stringResource(R.string.splash_wordmark)
    val letters = remember(wordmark) { wordmark.map { it.toString() } }
    val wordStyle = MaterialTheme.typography.headlineLarge.copy(
        fontSize = WordmarkSize,
        letterSpacing = 0.sp
    )
    val density = LocalDensity.current
    val trackingPx = with(density) { WordmarkTracking.toPx() }
    val risePx = with(density) { WordmarkRise.toPx() }
    val spreadPx = with(density) {
        (WordmarkTrackingStart.value - WordmarkTracking.value).sp.toPx()
    }

    val markFitScale = remember { mutableStateOf(1f) }
    val lockupMetrics = remember { LockupMetrics() }

    Layout(
        content = {
            BrandMark(
                mode = mode,
                progress = progress,
                pulse = pulse,
                shimmer = shimmer,
                holdMotionEnabled = holdMotionEnabled,
                fitScale = markFitScale,
                canvasWidth = canvasWidth,
                canvasHeight = canvasHeight,
                lockupMetrics = lockupMetrics
            )
            letters.forEachIndexed { index, letter ->
                Text(
                    text = letter,
                    style = wordStyle,
                    color = KBBrandAccentText,
                    maxLines = 1,
                    modifier = Modifier.graphicsLayer {
                        if (animate) {
                            val elapsed = SplashTimeline.elapsedMs(progress.value, mode)
                            val local = SplashTimeline.wordLetterProgress(
                                elapsedMs = elapsed,
                                index = index,
                                count = letters.size,
                                mode = mode
                            )
                            val settle = SplashTimeline.wordSettleFraction(elapsed, mode)
                            alpha = local
                            translationY = risePx * (1f - local)
                            translationX = spreadPx * (1f - settle) *
                                (index - (letters.size - 1) / 2f)
                        } else {
                            alpha = 1f
                            translationX = 0f
                            translationY = 0f
                        }
                    }
                )
            }
            if (animate) {
                Box(
                    modifier = Modifier
                        .drawWithCache {
                            val bandWidth = size.width * 0.34f
                            val sheenBrush = Brush.horizontalGradient(
                                colors = listOf(
                                    KBBrandAccent.copy(alpha = 0f),
                                    KBBrandAccent.copy(alpha = 0.16f),
                                    KBBrandAccent.copy(alpha = 0f)
                                ),
                                startX = 0f,
                                endX = bandWidth
                            )
                            val ruleStroke = SPLASH_RULE_WIDTH_DP.dp.toPx()
                            val ruleGap = SPLASH_RULE_GAP_DP.dp.toPx()
                            onDrawBehind {
                                val elapsed = SplashTimeline.elapsedMs(progress.value, mode)
                                val wordLeft = lockupMetrics.wordmarkLeftPx
                                val wordWidth = lockupMetrics.wordmarkWidthPx
                                if (wordWidth <= 0f) return@onDrawBehind
                                val sweep = SplashTimeline.sheenFraction(elapsed, mode)
                                if (sweep > 0f && sweep < 1f) {
                                    val left = wordLeft - bandWidth +
                                        (wordWidth + bandWidth) * sweep
                                    clipRect(
                                        left = wordLeft,
                                        top = 0f,
                                        right = wordLeft + wordWidth,
                                        bottom = size.height
                                    ) {
                                        translate(left = left) {
                                            drawRect(
                                                brush = sheenBrush,
                                                size = Size(bandWidth, size.height)
                                            )
                                        }
                                    }
                                }
                                val rule = SplashTimeline.ruleFraction(elapsed, mode)
                                if (rule > 0f) {
                                    val fit = lockupMetrics.fitScale.coerceAtLeast(0.01f)
                                    val y = lockupMetrics.wordmarkBottomPx + ruleGap / fit
                                    val endX = wordLeft + wordWidth * easeOutCubic(rule)
                                    drawLine(
                                        color = KBBrandAccentText,
                                        start = Offset(wordLeft, y),
                                        end = Offset(endX, y),
                                        strokeWidth = ruleStroke / fit,
                                        cap = StrokeCap.Round,
                                        alpha = SPLASH_RULE_ALPHA
                                    )
                                }
                            }
                        }
                )
            }
        },
        modifier = Modifier.fillMaxWidth()
    ) { measurables, constraints ->
        val markMeasurable = measurables[0]
        val letterMeasurables = measurables.subList(1, 1 + letters.size)
        val sweepMeasurable = if (animate) measurables[1 + letters.size] else null

        val mark = markMeasurable.measure(Constraints())
        val letterPlaceables = letterMeasurables.map { it.measure(Constraints()) }
        val gap = WordmarkGap.roundToPx()
        val tracking = trackingPx.roundToInt()
        val wordWidth = letterPlaceables.sumOf { it.width } +
            tracking * (letterPlaceables.size - 1).coerceAtLeast(0)
        val naturalTotal = mark.width + gap + wordWidth
        val maxLetterHeight = letterPlaceables.maxOfOrNull { it.height } ?: 0
        val naturalHeight = maxOf(mark.height, maxLetterHeight)
        val maxWidth = constraints.maxWidth
        val fit = if (naturalTotal > 0) {
            minOf(1f, maxWidth * PhoneLockupWidthFraction / naturalTotal)
        } else {
            1f
        }
        val width = maxWidth
        val height = (naturalHeight * fit).roundToInt().coerceAtLeast(1)
        val centerX = width / 2f
        val centerY = height / 2f
        val naturalLeft = centerX - naturalTotal / 2f

        val sweep = sweepMeasurable?.measure(
            Constraints.fixed(
                naturalTotal.coerceAtLeast(1),
                naturalHeight.coerceAtLeast(1)
            )
        )

        layout(width, height) {
            val fitScale = fit
            if (markFitScale.value != fitScale) markFitScale.value = fitScale
            val anchorShiftMaxPx = ((gap + wordWidth) / 2f) * fitScale
            lockupMetrics.anchorShiftMaxPx = anchorShiftMaxPx
            lockupMetrics.fitScale = fitScale
            lockupMetrics.wordmarkLeftPx = (mark.width + gap).toFloat()
            lockupMetrics.wordmarkWidthPx = wordWidth.toFloat()
            lockupMetrics.wordmarkBottomPx =
                naturalHeight / 2f + maxLetterHeight / 2f

            val markCenterNatural = naturalLeft + mark.width / 2f
            val markCenterScaled = centerX + (markCenterNatural - centerX) * fitScale
            mark.placeWithLayer(
                x = (markCenterScaled - mark.width / 2f).roundToInt(),
                y = (centerY - mark.height / 2f).roundToInt()
            ) {
                val elapsed = SplashTimeline.elapsedMs(progress.value, mode)
                val anchorShift = if (animate) {
                    anchorShiftMaxPx * (1f - SplashTimeline.wordSettleFraction(elapsed, mode))
                } else {
                    0f
                }
                scaleX = 1f
                scaleY = 1f
                alpha = 1f
                translationX = anchorShift
            }

            var cursor = naturalLeft + mark.width + gap
            letterPlaceables.forEachIndexed { index, placeable ->
                val letterCenterNatural = cursor + placeable.width / 2f
                val letterCenterScaled =
                    centerX + (letterCenterNatural - centerX) * fitScale
                placeable.placeWithLayer(
                    x = (letterCenterScaled - placeable.width / 2f).roundToInt(),
                    y = (centerY - placeable.height / 2f).roundToInt()
                ) {
                    val elapsed = SplashTimeline.elapsedMs(progress.value, mode)
                    val local = if (animate) {
                        SplashTimeline.wordLetterProgress(
                            elapsedMs = elapsed,
                            index = index,
                            count = letters.size,
                            mode = mode
                        )
                    } else {
                        1f
                    }
                    val settle = if (animate) {
                        SplashTimeline.wordSettleFraction(elapsed, mode)
                    } else {
                        1f
                    }
                    val anchorShift = if (animate) {
                        anchorShiftMaxPx * (1f - settle)
                    } else {
                        0f
                    }
                    scaleX = fitScale
                    scaleY = fitScale
                    alpha = local
                    translationY = risePx * (1f - local)
                    translationX = anchorShift +
                        spreadPx * (1f - settle) *
                        (index - (letters.size - 1) / 2f)
                }
                cursor += placeable.width + tracking
            }

            if (sweep != null) {
                val sweepCenterNatural = naturalLeft + naturalTotal / 2f
                val sweepCenterScaled =
                    centerX + (sweepCenterNatural - centerX) * fitScale
                sweep.placeWithLayer(
                    x = (sweepCenterScaled - sweep.width / 2f).roundToInt(),
                    y = (centerY - sweep.height / 2f).roundToInt()
                ) {
                    val elapsed = SplashTimeline.elapsedMs(progress.value, mode)
                    val anchorShift = anchorShiftMaxPx *
                        (1f - SplashTimeline.wordSettleFraction(elapsed, mode))
                    scaleX = fitScale
                    scaleY = fitScale
                    translationX = anchorShift
                }
            }
        }
    }
}

/**
 * The brand mark, painted whole from `ic_brand_mark` in every mode.
 *
 * There are no split clips: the ring and play triangle cannot be separated, so
 * the settled frame is the picker's mark by construction and the triangle's
 * corners and tip stay intact at every scale. The constellation points, merge
 * ring, bloom glow and hold shimmer paint behind the mark in the mark's
 * scaled position; the whole mark is the last child, so nothing ever paints
 * over the triangle.
 */
@Composable
private fun BrandMark(
    mode: LaunchSplashMode,
    progress: State<Float>,
    pulse: State<Float>,
    shimmer: State<Float>,
    holdMotionEnabled: Boolean,
    fitScale: State<Float>,
    canvasWidth: Dp,
    canvasHeight: Dp,
    lockupMetrics: LockupMetrics,
) {
    val reducedMotion = rememberReducedMotion()
    val animateCold = mode == LaunchSplashMode.ANIMATED_COLD && !reducedMotion
    val animateWarm = mode == LaunchSplashMode.ANIMATED_WARM && !reducedMotion
    val animate = animateCold || animateWarm

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.requiredSize(TightMarkSize)
    ) {
        if (animate) {
            SplashConstellation(
                mode = mode,
                progress = progress,
                fitScale = fitScale,
                canvasWidth = canvasWidth,
                canvasHeight = canvasHeight,
                lockupMetrics = lockupMetrics
            )
            if (holdMotionEnabled) {
                SplashHoldShimmer(
                    mode = mode,
                    progress = progress,
                    pulse = pulse,
                    shimmer = shimmer,
                    fitScale = fitScale,
                    canvasWidth = canvasWidth,
                    canvasHeight = canvasHeight
                )
            }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .requiredSize(TightMarkSize)
                .graphicsLayer {
                    val fit = fitScale.value
                    if (animate) {
                        val elapsed = SplashTimeline.elapsedMs(progress.value, mode)
                        val scale = SplashTimeline.markScale(elapsed, mode, fit)
                        scaleX = scale
                        scaleY = scale
                    } else {
                        scaleX = fit
                        scaleY = fit
                    }
                }
        ) {
            Image(
                painter = painterResource(R.drawable.ic_brand_mark),
                contentDescription = null,
                modifier = Modifier
                    .requiredSize(TightMarkSize)
                    .graphicsLayer {
                        alpha = if (animate) {
                            pulse.value * SplashTimeline.markAlpha(
                                SplashTimeline.elapsedMs(progress.value, mode),
                                mode
                            )
                        } else {
                            1f
                        }
                    }
            )
        }
    }
}

/**
 * The deterministic constellation: 24 cold / 14 warm points converge into the
 * ring, merge into its stroke, then every third point dissolves outward while
 * the underline rule draws in the lockup layer. Every point's geometry is from
 * the fixed table; only the draw lambda reads the clock. No connecting lines,
 * no orbits, no blur, no per-frame lists.
 */
@Composable
private fun SplashConstellation(
    mode: LaunchSplashMode,
    progress: State<Float>,
    fitScale: State<Float>,
    canvasWidth: Dp,
    canvasHeight: Dp,
    lockupMetrics: LockupMetrics,
) {
    val pointVisuals = remember(mode) {
        val table = splashPointTable(mode)
        Array(table.size) { index ->
            val spec = table[index]
            val start = splashPointStartPosition(spec)
            val ring = splashPointRingPosition(spec)
            SplashPointVisual(
                startX = start.x,
                startY = start.y,
                ringX = ring.x,
                ringY = ring.y,
                alphaCap = spec.alphaCap,
                delayFraction = spec.delayFraction,
                bowSign = splashPointBowSign(spec.index),
                dissolve = isSplashDissolvePoint(spec.index)
            )
        }
    }
    val accent = KBBrandAccent
    val coreColor = remember(accent) {
        lerp(accent, Color.White, SPLASH_POINT_CORE_WHITE_MIX)
    }
    val density = LocalDensity.current
    val ringStrokePx = with(density) { SPLASH_RING_STROKE_DP.dp.toPx() }
    val coreRadiusPx = with(density) { SPLASH_POINT_CORE_RADIUS_DP.dp.toPx() }
    val haloRadiusPx = with(density) { SPLASH_POINT_HALO_RADIUS_DP.dp.toPx() }
    val trailWidthPx = with(density) { SPLASH_POINT_TRAIL_WIDTH_DP.dp.toPx() }
    val bowPx = with(density) { SPLASH_POINT_BOW_DP.dp.toPx() }
    val dissolvePx = with(density) { SPLASH_DISSOLVE_DISTANCE_DP.dp.toPx() }

    Spacer(
        modifier = Modifier
            .requiredSize(canvasWidth, canvasHeight)
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val ringStroke = Stroke(width = ringStrokePx)
                val clampMargin = haloRadiusPx
                onDrawBehind {
                    val elapsed = SplashTimeline.elapsedMs(progress.value, mode)
                    if (elapsed <= 0L) return@onDrawBehind
                    val ringRadius = SPLASH_RING_RADIUS_FACTOR *
                        TightMarkSize.toPx() * fitScale.value
                    if (ringRadius <= 0f) return@onDrawBehind

                    val settle = SplashTimeline.wordSettleFraction(elapsed, mode)
                    val xShift = lockupMetrics.anchorShiftMaxPx * settle
                    val minX = clampMargin + xShift
                    val maxX = size.width + xShift - clampMargin
                    val minY = clampMargin
                    val maxY = size.height - clampMargin

                    val ringAlpha = SplashTimeline.ringAlpha(elapsed, mode)
                    if (ringAlpha > 0f) {
                        drawCircle(
                            color = accent,
                            radius = ringRadius,
                            center = center,
                            alpha = ringAlpha,
                            style = ringStroke
                        )
                    }

                    val convergeStart = SplashTimeline.convergeStartMs(mode)
                    val convergeEnd = SplashTimeline.convergeEndMs(mode)
                    val merge = SplashTimeline.mergeFraction(elapsed, mode)
                    val mergeEase = smoothstep(0f, 1f, merge)
                    val fadeOut = 1f - mergeEase
                    val radiusScale = 1f - SPLASH_POINT_MERGE_SHRINK * mergeEase
                    val bowUnits = bowPx / ringRadius
                    val fadeInMs = SplashTimeline.pointFadeInMs(mode).toFloat()

                    if (elapsed >= convergeStart && fadeOut > 0f) {
                        var i = 0
                        while (i < pointVisuals.size) {
                            val point = pointVisuals[i]
                            val startMs = SplashTimeline.pointStartMs(point.delayFraction, mode)
                            if (elapsed > startMs) {
                                val fadeIn = smoothstep(
                                    0f,
                                    fadeInMs,
                                    (elapsed - startMs).toFloat()
                                )
                                val pointAlpha = point.alphaCap * fadeIn * fadeOut
                                if (pointAlpha > 0f) {
                                    val local = SplashTimeline.fraction(
                                        elapsedMs = elapsed,
                                        startMs = startMs,
                                        endMs = convergeEnd
                                    )
                                    val eased = easeOutCubic(local)
                                    val startPxX = (center.x + point.startX * ringRadius)
                                        .coerceIn(minX, maxX)
                                    val startPxY = (center.y + point.startY * ringRadius)
                                        .coerceIn(minY, maxY)
                                    val startNormX = (startPxX - center.x) / ringRadius
                                    val startNormY = (startPxY - center.y) / ringRadius
                                    val current = splashPointPathPoint(
                                        startX = startNormX,
                                        startY = startNormY,
                                        endX = point.ringX,
                                        endY = point.ringY,
                                        eased = eased,
                                        bowRingUnits = bowUnits,
                                        bowSign = point.bowSign
                                    )
                                    val px = (center.x + current.x * ringRadius)
                                        .coerceIn(minX, maxX)
                                    val py = (center.y + current.y * ringRadius)
                                        .coerceIn(minY, maxY)
                                    val position = Offset(px, py)
                                    drawCircle(
                                        color = accent,
                                        radius = haloRadiusPx * radiusScale,
                                        center = position,
                                        alpha = SPLASH_POINT_HALO_ALPHA * pointAlpha
                                    )
                                    drawCircle(
                                        color = coreColor,
                                        radius = coreRadiusPx * radiusScale,
                                        center = position,
                                        alpha = pointAlpha
                                    )
                                    if (local < 1f) {
                                        val previousElapsed =
                                            elapsed - SPLASH_POINT_TRAIL_MS
                                        val previousEased = if (previousElapsed <= startMs) {
                                            0f
                                        } else {
                                            easeOutCubic(
                                                SplashTimeline.fraction(
                                                    previousElapsed,
                                                    startMs,
                                                    convergeEnd
                                                )
                                            )
                                        }
                                        val previous = splashPointPathPoint(
                                            startX = startNormX,
                                            startY = startNormY,
                                            endX = point.ringX,
                                            endY = point.ringY,
                                            eased = previousEased,
                                            bowRingUnits = bowUnits,
                                            bowSign = point.bowSign
                                        )
                                        val previousX =
                                            (center.x + previous.x * ringRadius)
                                                .coerceIn(minX, maxX)
                                        val previousY =
                                            (center.y + previous.y * ringRadius)
                                                .coerceIn(minY, maxY)
                                        drawLine(
                                            color = accent,
                                            start = Offset(previousX, previousY),
                                            end = position,
                                            strokeWidth = trailWidthPx,
                                            cap = StrokeCap.Round,
                                            alpha = pointAlpha *
                                                SPLASH_POINT_TRAIL_ALPHA_FACTOR
                                        )
                                    }
                                }
                            }
                            i++
                        }
                    }

                    val dissolveStart = SplashTimeline.dissolveStartMs(mode)
                    val dissolveEnd = SplashTimeline.dissolveEndMs(mode)
                    if (elapsed >= dissolveStart && elapsed < dissolveEnd) {
                        val local = SplashTimeline.fraction(
                            elapsedMs = elapsed,
                            startMs = dissolveStart,
                            endMs = dissolveEnd
                        )
                        val fade = 1f - smoothstep(0f, 1f, local)
                        if (fade > 0f) {
                            val distance = dissolvePx * easeOutCubic(local)
                            var i = 0
                            while (i < pointVisuals.size) {
                                val point = pointVisuals[i]
                                if (point.dissolve) {
                                    val px = (
                                        center.x + point.ringX * (ringRadius + distance)
                                        ).coerceIn(minX, maxX)
                                    val py = (
                                        center.y + point.ringY * (ringRadius + distance)
                                        ).coerceIn(minY, maxY)
                                    val position = Offset(px, py)
                                    val pointAlpha = point.alphaCap * fade
                                    drawCircle(
                                        color = accent,
                                        radius = haloRadiusPx,
                                        center = position,
                                        alpha = SPLASH_POINT_HALO_ALPHA * pointAlpha
                                    )
                                    drawCircle(
                                        color = coreColor,
                                        radius = coreRadiusPx,
                                        center = position,
                                        alpha = pointAlpha
                                    )
                                }
                                i++
                            }
                        }
                    }
                }
            }
    )
}

/**
 * After the reveal ends (2,500ms cold / 1,250ms warm): two faint accent arcs
 * rotate slowly around the ring and brighten with the breathing pulse, so a
 * genuine loading hold keeps moving until readiness dismisses the cover. They
 * never paint during a reveal beat.
 */
@Composable
private fun SplashHoldShimmer(
    mode: LaunchSplashMode,
    progress: State<Float>,
    pulse: State<Float>,
    shimmer: State<Float>,
    fitScale: State<Float>,
    canvasWidth: Dp,
    canvasHeight: Dp,
) {
    val accent = KBBrandAccent
    val density = LocalDensity.current
    val strokeWidthPx = with(density) { ShimmerStroke.toPx() }
    Spacer(
        modifier = Modifier
            .requiredSize(canvasWidth, canvasHeight)
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val stroke = Stroke(
                    width = strokeWidthPx,
                    cap = StrokeCap.Round
                )
                onDrawBehind {
                    val elapsed = SplashTimeline.elapsedMs(progress.value, mode)
                    if (elapsed < SplashTimeline.revealMs(mode)) return@onDrawBehind
                    val radius = SPLASH_RING_RADIUS_FACTOR *
                        TightMarkSize.toPx() * fitScale.value
                    if (radius <= 0f) return@onDrawBehind
                    val pulseT = (
                        (pulse.value - SPLASH_PULSE_MIN_ALPHA) /
                            (1f - SPLASH_PULSE_MIN_ALPHA)
                        ).coerceIn(0f, 1f)
                    val alpha = 0.05f + 0.11f * pulseT
                    val angle = shimmer.value
                    val topLeft = Offset(center.x - radius, center.y - radius)
                    val arcSize = Size(radius * 2f, radius * 2f)
                    drawArc(
                        color = accent,
                        startAngle = angle,
                        sweepAngle = 62f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        alpha = alpha,
                        style = stroke
                    )
                    drawArc(
                        color = accent,
                        startAngle = angle + 180f,
                        sweepAngle = 34f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        alpha = alpha * 0.6f,
                        style = stroke
                    )
                }
            }
    )
}

/**
 * A low-alpha accent radial glow on the void, behind the mark. The handoff
 * glow fades in to 0.10; the animated modes add the one soft bloom (peak 0.18)
 * and decay back to the base by the end of the merge window. Static profile and
 * reduced motion keep the original settled glow exactly.
 */
@Composable
private fun SplashGlow(
    progress: State<Float>,
    mode: LaunchSplashMode,
) {
    val reducedMotion = rememberReducedMotion()
    val animate = mode != LaunchSplashMode.STATIC_PROFILE && !reducedMotion
    val accent = KBBrandAccent
    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                val radius = size.minDimension * 0.62f
                val center = Offset(size.width / 2f, size.height / 2f)
                val brush = if (animate) {
                    Brush.radialGradient(
                        colors = listOf(
                            accent,
                            accent.copy(alpha = 0.25f),
                            accent.copy(alpha = 0f)
                        ),
                        center = center,
                        radius = radius
                    )
                } else {
                    Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.10f),
                            accent.copy(alpha = 0.03f),
                            accent.copy(alpha = 0f)
                        ),
                        center = center,
                        radius = radius
                    )
                }
                onDrawBehind {
                    val alpha = if (animate) {
                        SplashTimeline.glowAlpha(
                            SplashTimeline.elapsedMs(progress.value, mode),
                            mode
                        )
                    } else {
                        1f
                    }
                    if (alpha <= 0f) return@onDrawBehind
                    drawRect(brush = brush, alpha = alpha)
                }
            }
    )
}

/** Gap between the tight mark and the wordmark in the horizontal lockup. */
private val WordmarkGap = 12.dp

/** Gap between the lockup and the loading track. */
private val SpinnerGap = 28.dp

/** Tight brand-mark box: the scaled-up splash mark. */
private val TightMarkSize = 144.dp

/** The slim capsule track's width, wide enough to read as progress not a bar. */
private val TrackWidth = 160.dp

/** Thin, so it reads as a hairline capsule rather than a second headline. */
private val TrackHeight = 4.dp

/** Where the still track stops, as a fraction of the capsule. */
private const val StillProgress = 0.28f

/** The wordmark size at the splash lockup's larger scale. */
private val WordmarkSize = 48.sp

/** The settled wordmark tracking, matching the profile picker header. */
private val WordmarkTracking = 6.sp

/** The wider tracking the wordmark starts at before settling in. */
private val WordmarkTrackingStart = 14.sp

/** Small rise of each wordmark letter as it resolves. */
private val WordmarkRise = 12.dp

/** Thin stroke of the hold shimmer arcs. */
private val ShimmerStroke = 2.dp

/** On phones the whole lockup fits inside 80% of the screen width. */
private const val PhoneLockupWidthFraction = 0.80f

/** Layout facts the draw-phase constellation and underline need, set during measure. */
private class LockupMetrics {
    var anchorShiftMaxPx = 0f
    var fitScale = 1f
    var wordmarkLeftPx = 0f
    var wordmarkWidthPx = 0f
    var wordmarkBottomPx = 0f
}

private class SplashPointVisual(
    val startX: Float,
    val startY: Float,
    val ringX: Float,
    val ringY: Float,
    val alphaCap: Float,
    val delayFraction: Float,
    val bowSign: Float,
    val dissolve: Boolean,
)

private fun capsuleFractionAt(
    progress: Float,
    mode: LaunchSplashMode,
    animate: Boolean,
    capsuleAllowed: Boolean,
): Float {
    if (!capsuleAllowed) return 0f
    if (!animate) return if (mode == LaunchSplashMode.ANIMATED_WARM) 0f else 1f
    return SplashTimeline.capsuleFraction(
        SplashTimeline.elapsedMs(progress, mode),
        mode
    )
}

/**
 * The splash's loading tick: a slim accent capsule under the lockup.
 *
 * Deliberately NOT the big centred spinner this app uses elsewhere. In KBStream
 * that one means "the video is buffering" - the mid-playback rebuffer
 * treatment - and reusing it here would say the launch is doing the same thing
 * the player does.
 *
 * Reduced motion holds the track still, exactly as it holds every other motion
 * still. An indeterminate indicator's motion lives inside the component, so
 * the still form is the determinate one at a fixed fraction.
 */
@Composable
private fun SplashProgress(modifier: Modifier = Modifier) {
    val track = modifier
        .width(TrackWidth)
        .height(TrackHeight)
        .clip(KBShapePill)
    val trackColor = KBBrandAccent.copy(alpha = 0.22f)
    if (rememberReducedMotion()) {
        LinearProgressIndicator(
            progress = { StillProgress },
            modifier = track,
            color = KBBrandAccentText,
            trackColor = trackColor
        )
    } else {
        LinearProgressIndicator(
            modifier = track,
            color = KBBrandAccentText,
            trackColor = trackColor
        )
    }
}

/**
 * The splash's breathing mark, as a State rather than a plain Float.
 *
 * Reads inside `Modifier.graphicsLayer { }` so it animates on the draw path.
 * Enabled only after the reveal ends (2,500ms cold / 1,250ms warm) and only
 * while the content is still loading, so the hold keeps moving during a
 * genuine loading hold; never during a reveal beat, in static mode, or under
 * reduced motion.
 */
@Composable
private fun rememberSplashPulse(enabled: Boolean): State<Float> {
    val reducedMotion = rememberReducedMotion()
    if (!enabled || reducedMotion) return remember { mutableStateOf(1f) }

    val transition = rememberInfiniteTransition(label = "launchSplash")
    return transition.animateFloat(
        initialValue = 1f,
        targetValue = SPLASH_PULSE_MIN_ALPHA,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = SPLASH_PULSE_HALF_PERIOD_MS,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "launchSplashPulse"
    )
}

/**
 * The hold's ring shimmer angle, as a State read only by the draw cache.
 * Enabled only after the reveal ends; disabled in static mode and under
 * reduced motion.
 */
@Composable
private fun rememberSplashShimmer(enabled: Boolean): State<Float> {
    val reducedMotion = rememberReducedMotion()
    if (!enabled || reducedMotion) return remember { mutableStateOf(0f) }

    val transition = rememberInfiniteTransition(label = "launchSplashShimmer")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = SPLASH_SHIMMER_PERIOD_MS,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "launchSplashShimmerAngle"
    )
}
