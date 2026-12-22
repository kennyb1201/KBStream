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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.LaunchSplashMode
import com.kennyb1201.kbstream.ui.SPLASH_CAPSULE_MAX_ALPHA
import com.kennyb1201.kbstream.ui.SPLASH_PULSE_HALF_PERIOD_MS
import com.kennyb1201.kbstream.ui.SPLASH_PULSE_MIN_ALPHA
import com.kennyb1201.kbstream.ui.SPLASH_SHIMMER_PERIOD_MS
import com.kennyb1201.kbstream.ui.SplashTimeline
import com.kennyb1201.kbstream.ui.easeOutCubic
import com.kennyb1201.kbstream.ui.smoothstep
import com.kennyb1201.kbstream.ui.theme.KBAccent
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
 * `splash_logo_size` and centred. From there accent streaks gather toward the
 * mark, an accent ring draws around it and hands over to the baked ring, the
 * whole original mark resolves from those exact painted bounds, the wordmark
 * staggers in per letter into its tracked settle, one low-alpha light sweep
 * crosses the lockup, and the capsule arrives late as a demoted status hint.
 * During the hold the mark breathes and faint arcs shimmer around the ring
 * until the shell fades the cover out.
 *
 * [LaunchSplashMode.ANIMATED_WARM] is the compressed version of the same
 * reveal: no streaks or ring, but the mark resolve, a quick letter stagger,
 * the sheen and the late capsule if the screen behind it is not ready yet.
 *
 * [LaunchSplashMode.STATIC_PROFILE] paints the settled lockup - the whole
 * `ic_brand_mark`, wordmark and capsule - from frame one, with no entrance.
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
    val capsuleAllowed = when (mode) {
        LaunchSplashMode.ANIMATED_WARM -> showCapsule
        else -> true
    }
    var started by remember(mode) { mutableStateOf(!animate) }
    var entranceComplete by remember(mode) { mutableStateOf(!animateCold) }
    val pulse = rememberSplashPulse(enabled = animateCold && entranceComplete)
    val shimmer = rememberSplashShimmer(enabled = animateCold && entranceComplete)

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
            if (animateCold) {
                // The hold starts when the reveal itself ends, never after the
                // floor: if readiness is late the breathing and ring shimmer
                // keep moving until the cover is dismissed.
                entranceComplete = true
            }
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            .then(skipModifier),
        contentAlignment = Alignment.Center
    ) {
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
                    shimmer = shimmer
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

    Layout(
        content = {
            BrandMark(
                mode = mode,
                progress = progress,
                pulse = pulse,
                shimmer = shimmer,
                fitScale = markFitScale
            )
            letters.forEachIndexed { index, letter ->
                Text(
                    text = letter,
                    style = wordStyle,
                    color = KBAccent,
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
                        .clipToBounds()
                        .drawWithCache {
                            val bandWidth = size.width * 0.34f
                            val sheenBrush = Brush.horizontalGradient(
                                colors = listOf(
                                    KBAccent.copy(alpha = 0f),
                                    KBAccent.copy(alpha = 0.16f),
                                    KBAccent.copy(alpha = 0f)
                                ),
                                startX = 0f,
                                endX = bandWidth
                            )
                            onDrawBehind {
                                val elapsed = SplashTimeline.elapsedMs(progress.value, mode)
                                val sweep = SplashTimeline.sheenFraction(elapsed, mode)
                                if (sweep <= 0f || sweep >= 1f) return@onDrawBehind
                                val left = -bandWidth + (size.width + bandWidth) * sweep
                                translate(left = left) {
                                    drawRect(
                                        brush = sheenBrush,
                                        size = Size(bandWidth, size.height)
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
        val naturalHeight = maxOf(
            mark.height,
            letterPlaceables.maxOfOrNull { it.height } ?: 0
        )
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
 * corners and tip stay intact at every scale. During the cold reveal the
 * accent streaks, ring build and hold shimmer draw around the mark in the same
 * scaled layer; the warm reveal uses only the mark resolve.
 */
@Composable
private fun BrandMark(
    mode: LaunchSplashMode,
    progress: State<Float>,
    pulse: State<Float>,
    shimmer: State<Float>,
    fitScale: State<Float>,
) {
    val reducedMotion = rememberReducedMotion()
    val animateCold = mode == LaunchSplashMode.ANIMATED_COLD && !reducedMotion
    val animateWarm = mode == LaunchSplashMode.ANIMATED_WARM && !reducedMotion
    val animate = animateCold || animateWarm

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
        if (animateCold) {
            SplashStreaks(progress = progress)
            SplashRingBuild(progress = progress)
            SplashHoldShimmer(
                progress = progress,
                pulse = pulse,
                shimmer = shimmer
            )
        }
        Image(
            painter = painterResource(R.drawable.ic_brand_mark),
            contentDescription = null,
            modifier = Modifier
                .requiredSize(TightMarkSize)
                .graphicsLayer {
                    alpha = when {
                        animateCold -> pulse.value * SplashTimeline.markAlpha(
                            SplashTimeline.elapsedMs(progress.value, mode),
                            mode
                        )
                        animateWarm -> SplashTimeline.markAlpha(
                            SplashTimeline.elapsedMs(progress.value, mode),
                            mode
                        )
                        else -> 1f
                    }
                }
        )
    }
}

/**
 * Cold-only: up to ten accent streaks sweep in from the void around the mark
 * toward the ring radius, ease out, brighten and merge. All arc specs, strokes
 * and radii are cached; only the progress read and draw run per frame.
 */
@Composable
private fun SplashStreaks(progress: State<Float>) {
    Spacer(
        modifier = Modifier
            .requiredSize(StreakCanvasSize)
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val targetRadius = (
                    (TightMarkSize + RingSweepOverhang * 2f).toPx() / 2f -
                        RingSweepStroke.toPx() / 2f
                    )
                val reach = StreakReach.toPx()
                val specs = Array(SPLASH_STREAK_COUNT) { index ->
                    StreakSpec(
                        baseAngle = -90f +
                            index * (360f / SPLASH_STREAK_COUNT) +
                            (index % 3) * 6f,
                        sweepAngle = 10f + (index % 4) * 4f,
                        delayMs = (index * 29L) % StreakDelaySpanMs,
                        stroke = Stroke(
                            width = (1.5f + (index % 3) * 0.5f).dp.toPx(),
                            cap = StrokeCap.Round
                        ),
                        alphaScale = 0.38f + (index % 4) * 0.07f
                    )
                }
                onDrawBehind {
                    val elapsed = SplashTimeline.elapsedMs(
                        progress.value,
                        LaunchSplashMode.ANIMATED_COLD
                    )
                    if (elapsed <= SplashTimeline.COLD_STREAK_START_MS) {
                        return@onDrawBehind
                    }
                    for (spec in specs) {
                        val local = SplashTimeline.fraction(
                            elapsedMs = elapsed,
                            startMs = spec.delayMs,
                            endMs = SplashTimeline.COLD_STREAK_END_MS
                        )
                        if (local <= 0f || local >= 1f) continue
                        val eased = easeOutCubic(local)
                        val fadeIn = smoothstep(0f, 0.30f, local)
                        val fadeOut = 1f - smoothstep(0.68f, 1f, local)
                        val alpha = spec.alphaScale * fadeIn * fadeOut
                        if (alpha <= 0f) continue
                        val radius = targetRadius + reach * (1f - eased)
                        val diameter = radius * 2f
                        drawArc(
                            color = KBAccent.copy(alpha = alpha),
                            startAngle = spec.baseAngle + 54f * (1f - eased),
                            sweepAngle = spec.sweepAngle,
                            useCenter = false,
                            topLeft = Offset(center.x - radius, center.y - radius),
                            size = Size(diameter, diameter),
                            style = spec.stroke
                        )
                    }
                }
            }
    )
}

/** Cold-only: accent arc draws around the mark and fades as the baked ring lands. */
@Composable
private fun SplashRingBuild(progress: State<Float>) {
    Spacer(
        modifier = Modifier
            .requiredSize(RingSweepCanvasSize)
            .drawWithCache {
                val stroke = Stroke(
                    width = RingSweepStroke.toPx(),
                    cap = StrokeCap.Round
                )
                val inset = stroke.width / 2f
                val arcSize = Size(size.width - stroke.width, size.height - stroke.width)
                onDrawBehind {
                    val elapsed = SplashTimeline.elapsedMs(
                        progress.value,
                        LaunchSplashMode.ANIMATED_COLD
                    )
                    val raw = SplashTimeline.ringFraction(elapsed)
                    if (raw <= 0f || raw >= 1f) return@onDrawBehind
                    val fade = 1f - smoothstep(0.72f, 1f, raw)
                    if (fade <= 0f) return@onDrawBehind
                    drawArc(
                        color = KBAccent.copy(alpha = 0.9f * fade),
                        startAngle = -90f,
                        sweepAngle = 360f * easeOutCubic(raw),
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = stroke
                    )
                }
            }
    )
}

/**
 * Cold-only, during the hold: two faint accent arcs rotate slowly around the
 * ring and brighten with the breathing pulse, so there is always visible
 * motion until readiness dismisses the cover.
 */
@Composable
private fun SplashHoldShimmer(
    progress: State<Float>,
    pulse: State<Float>,
    shimmer: State<Float>,
) {
    Spacer(
        modifier = Modifier
            .requiredSize(RingSweepCanvasSize)
            .drawWithCache {
                val stroke = Stroke(
                    width = ShimmerStroke.toPx(),
                    cap = StrokeCap.Round
                )
                val inset = stroke.width / 2f
                val arcSize = Size(size.width - stroke.width, size.height - stroke.width)
                onDrawBehind {
                    val elapsed = SplashTimeline.elapsedMs(
                        progress.value,
                        LaunchSplashMode.ANIMATED_COLD
                    )
                    if (elapsed < SplashTimeline.COLD_REVEAL_MS) return@onDrawBehind
                    val pulseT = (
                        (pulse.value - SPLASH_PULSE_MIN_ALPHA) /
                            (1f - SPLASH_PULSE_MIN_ALPHA)
                        ).coerceIn(0f, 1f)
                    val alpha = 0.05f + 0.11f * pulseT
                    val angle = shimmer.value
                    drawArc(
                        color = KBAccent.copy(alpha = alpha),
                        startAngle = angle,
                        sweepAngle = 62f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = stroke
                    )
                    drawArc(
                        color = KBAccent.copy(alpha = alpha * 0.6f),
                        startAngle = angle + 180f,
                        sweepAngle = 34f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = stroke
                    )
                }
            }
    )
}

/** A low-alpha accent radial glow on the void; alpha follows the gather stage. */
@Composable
private fun SplashGlow(
    progress: State<Float>,
    mode: LaunchSplashMode,
) {
    val reducedMotion = rememberReducedMotion()
    val animate = mode != LaunchSplashMode.STATIC_PROFILE && !reducedMotion
    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                val radius = size.minDimension * 0.62f
                val brush = Brush.radialGradient(
                    colors = listOf(
                        KBAccent.copy(alpha = 0.10f),
                        KBAccent.copy(alpha = 0.03f),
                        KBAccent.copy(alpha = 0f)
                    ),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = radius
                )
                onDrawBehind {
                    val alpha = if (animate) {
                        SplashTimeline.glowFraction(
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

/** Extra distance from the mark where the accent ring draws. */
private val RingSweepOverhang = 6.dp

/** Stroke of the accent ring sweep. */
private val RingSweepStroke = 4.dp

/** Extra distance from the mark where the cold streaks begin to gather. */
private val StreakReach = 80.dp

/** Canvas around the mark for the cold streaks (mark + ring gap + reach). */
private val StreakCanvasSize =
    TightMarkSize + RingSweepOverhang * 2f + StreakReach * 2f

/** Canvas around the mark for the ring build and hold shimmer. */
private val RingSweepCanvasSize = TightMarkSize + RingSweepOverhang * 2f

/** Thin stroke of the hold shimmer arcs. */
private val ShimmerStroke = 2.dp

/** At most twelve streaks; cold uses ten. */
internal const val SPLASH_STREAK_COUNT = 10

/** Stagger span of the cold streaks inside the gather window. */
private const val StreakDelaySpanMs = 140L

/** On phones the whole lockup fits inside 80% of the screen width. */
private const val PhoneLockupWidthFraction = 0.80f

private class StreakSpec(
    val baseAngle: Float,
    val sweepAngle: Float,
    val delayMs: Long,
    val stroke: Stroke,
    val alphaScale: Float,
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
 * The splash's loading tick: a slim brass capsule under the lockup.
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
    val trackColor = KBAccent.copy(alpha = 0.22f)
    if (rememberReducedMotion()) {
        LinearProgressIndicator(
            progress = { StillProgress },
            modifier = track,
            color = KBAccent,
            trackColor = trackColor
        )
    } else {
        LinearProgressIndicator(
            modifier = track,
            color = KBAccent,
            trackColor = trackColor
        )
    }
}

/**
 * The splash's breathing mark, as a State rather than a plain Float.
 *
 * Reads inside `Modifier.graphicsLayer { }` so it animates on the draw path.
 * Enabled when the cold reveal ends, so the hold keeps moving until readiness
 * dismisses the cover; never in static or warm modes and under reduced motion.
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
 * Disabled in static and warm modes and under reduced motion.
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
