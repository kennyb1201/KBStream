package com.kennyb1201.kbstream.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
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
import com.kennyb1201.kbstream.ui.LAUNCH_SPLASH_COLD_FLOOR_MS
import com.kennyb1201.kbstream.ui.LaunchSplashMode
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBVoid
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * The Compose half of the launch splash.
 *
 * [LaunchSplashMode.ANIMATED_COLD] is the full brand moment: the FIRST frame
 * is the icon-only frame the launch theme's window background already painted
 * (see @drawable/splash_background / Theme.KBStream.Splash), at the same
 * `splash_logo_size` and centred, with no wordmark, glow or capsule. From
 * there the mark grows from that exact painted bounds, an accent ring sweeps
 * around it, the play triangle resolves last, the wordmark staggers in per
 * letter into its tracked settle, a single low-alpha light sweep crosses the
 * lockup, and the capsule arrives last as the loading signal. The settled hold
 * is still, then the shell fades the cover out.
 *
 * [LaunchSplashMode.ANIMATED_WARM] is the short launcher greeting: the same
 * settled lockup fades and scales in, with no ring sweep, letter stagger or
 * light sweep. The capsule is only painted when the screen behind it is not
 * ready yet. [LaunchSplashMode.STATIC_PROFILE] paints the same settled lockup
 * from frame one, with no entrance.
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

    LaunchedEffect(mode, animate) {
        if (animate) {
            // Frame one is the system starting window's icon-only frame. The
            // entrance starts on the next frame so that frame actually gets
            // painted before the wordmark exists.
            withFrameNanos { }
            started = true
        }
    }
    LaunchedEffect(mode, animate, started) {
        if (animate && started) {
            entrance.animateTo(
                targetValue = 1f,
                animationSpec = if (animateCold) {
                    tween(
                        durationMillis = SplashEntranceMs,
                        easing = SplashEntranceEasing
                    )
                } else {
                    tween(
                        durationMillis = SplashWarmEntranceMs,
                        easing = FastOutSlowInEasing
                    )
                }
            )
            if (animateCold) {
                // Hold the pulse off until the cold floor has expired too, so
                // it never fights the entrance or the brand beat. The floor is
                // longer than the entrance, so this always remains positive.
                delay(LAUNCH_SPLASH_COLD_FLOOR_MS - SplashEntranceMs)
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
                    logoSize = logoSize,
                    mode = mode,
                    progress = progress,
                    pulse = pulse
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
                                alpha = capsuleFractionAt(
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
 * The settled horizontal lockup: tight mark, 12dp visible gap, tracked
 * wordmark, laid out once and animated only through transform and alpha.
 *
 * The wordmark is eight pre-measured letters positioned at the final 6sp
 * tracking; the cold entrance changes their alpha, rise and letter spread on
 * the draw path, so no frame re-measures the wordmark. The row scales down as
 * one unit on phones when its natural width would exceed 80% of the screen,
 * keeping the wordmark on one line and unclipped.
 */
@Composable
private fun LockupRow(
    logoSize: Dp,
    mode: LaunchSplashMode,
    progress: State<Float>,
    pulse: State<Float>,
) {
    val reducedMotion = rememberReducedMotion()
    val animateCold = mode == LaunchSplashMode.ANIMATED_COLD && !reducedMotion
    val animateWarm = mode == LaunchSplashMode.ANIMATED_WARM && !reducedMotion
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

    Layout(
        content = {
            BrandMark(
                logoSize = logoSize,
                mode = mode,
                progress = progress,
                pulse = pulse
            )
            letters.forEachIndexed { index, letter ->
                Text(
                    text = letter,
                    style = wordStyle,
                    color = KBAccent,
                    maxLines = 1,
                    modifier = Modifier.graphicsLayer {
                        if (animateCold) {
                            val p = progress.value
                            val local = wordLetterProgress(
                                progress = p,
                                index = index,
                                count = letters.size
                            )
                            alpha = local
                            translationY = risePx * (1f - local)
                            val settle = wordSettleFraction(p)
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
            if (animateCold) {
                Box(
                    modifier = Modifier
                        .clipToBounds()
                        .drawBehind {
                            val p = progress.value
                            if (p <= SplashSweepStartFraction) return@drawBehind
                            val sweep = (
                                (p - SplashSweepStartFraction) /
                                    (1f - SplashSweepStartFraction)
                                ).coerceIn(0f, 1f)
                            val bandWidth = size.width * 0.34f
                            val left = -bandWidth + (size.width + bandWidth) * sweep
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        KBAccent.copy(alpha = 0f),
                                        KBAccent.copy(alpha = 0.16f),
                                        KBAccent.copy(alpha = 0f)
                                    ),
                                    startX = left,
                                    endX = left + bandWidth
                                ),
                                topLeft = Offset(left, 0f),
                                size = Size(bandWidth, size.height)
                            )
                        }
                )
            }
        },
        modifier = Modifier.fillMaxWidth()
    ) { measurables, constraints ->
        val markMeasurable = measurables[0]
        val letterMeasurables = measurables.subList(1, 1 + letters.size)
        val sweepMeasurable = if (animateCold) measurables[1 + letters.size] else null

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
            val anchorShiftMaxPx = ((gap + wordWidth) / 2f) * fitScale

            val markCenterNatural = naturalLeft + mark.width / 2f
            val markCenterScaled = centerX + (markCenterNatural - centerX) * fitScale
            mark.placeWithLayer(
                x = (markCenterScaled - mark.width / 2f).roundToInt(),
                y = (centerY - mark.height / 2f).roundToInt()
            ) {
                val p = progress.value
                val warmScale = if (animateWarm) warmScaleAt(p) else 1f
                val warmAlpha = if (animateWarm) warmAlphaAt(p) else 1f
                val anchorShift = if (animateCold) {
                    anchorShiftMaxPx * (1f - wordSettleFraction(p))
                } else {
                    0f
                }
                scaleX = fitScale * warmScale
                scaleY = fitScale * warmScale
                alpha = warmAlpha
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
                    val p = progress.value
                    val warmScale = if (animateWarm) warmScaleAt(p) else 1f
                    val warmAlpha = if (animateWarm) warmAlphaAt(p) else 1f
                    val anchorShift = if (animateCold) {
                        anchorShiftMaxPx * (1f - wordSettleFraction(p))
                    } else {
                        0f
                    }
                    scaleX = fitScale * warmScale
                    scaleY = fitScale * warmScale
                    alpha = warmAlpha
                    translationX = anchorShift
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
                    val p = progress.value
                    val anchorShift = if (animateCold) {
                        anchorShiftMaxPx * (1f - wordSettleFraction(p))
                    } else {
                        0f
                    }
                    scaleX = fitScale
                    scaleY = fitScale
                    translationX = anchorShift
                }
            }
        }
    }
}

/**
 * The brand mark, its inset handoff, the play-triangle resolve and the accent
 * ring sweep.
 *
 * The cold entrance starts at the inset mark's exact painted bounds (the
 * 160dp launcher foreground paints its ring at ~92dp; the tight 144dp mark
 * starts at 0.64 scale, which is that same ring) and grows with a small
 * overshoot before settling. The ring layer is clipped from the tight mark
 * and the play triangle resolves after it from the same artwork, clipped to
 * its centre disc, so the settled frame is the existing brand mark with no
 * new asset and no double mark.
 */
@Composable
private fun BrandMark(
    logoSize: Dp,
    mode: LaunchSplashMode,
    progress: State<Float>,
    pulse: State<Float>,
) {
    val reducedMotion = rememberReducedMotion()
    val animateCold = mode == LaunchSplashMode.ANIMATED_COLD && !reducedMotion

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .requiredSize(TightMarkSize)
            .graphicsLayer {
                if (animateCold) {
                    val p = progress.value
                    alpha = pulse.value
                    val scale = markScaleAt(p)
                    scaleX = scale
                    scaleY = scale
                } else {
                    alpha = 1f
                    scaleX = 1f
                    scaleY = 1f
                }
            }
    ) {
        if (animateCold) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier
                    .requiredSize(logoSize)
                    .graphicsLayer {
                        val p = progress.value
                        alpha = insetAlphaAt(p)
                        // The outer mark layer already applies markScaleAt(p).
                        // The inset starts at the 160dp canvas (ring ~92dp);
                        // the constant 1/0.64 keeps its ring on the tight mark.
                        val scale = 1f / MarkHandoffScale
                        scaleX = scale
                        scaleY = scale
                    }
            )
        }
        Image(
            painter = painterResource(R.drawable.ic_brand_mark),
            contentDescription = null,
            modifier = Modifier
                .requiredSize(TightMarkSize)
                .clipToMarkRing()
        )
        Image(
            painter = painterResource(R.drawable.ic_brand_mark),
            contentDescription = null,
            modifier = Modifier
                .requiredSize(TightMarkSize)
                .clipToMarkDisc()
                .graphicsLayer {
                    if (animateCold) {
                        val p = progress.value
                        val play = playTriangleFraction(p)
                        alpha = play
                        val scale = 0.86f + 0.14f * play
                        scaleX = scale
                        scaleY = scale
                    } else {
                        alpha = 1f
                        scaleX = 1f
                        scaleY = 1f
                    }
                }
        )
        if (animateCold) {
            Canvas(Modifier.requiredSize(TightMarkSize + RingSweepOverhang * 2f)) {
                val p = progress.value
                val ringProgress = (p / SplashRingSweepEndFraction).coerceIn(0f, 1f)
                if (ringProgress <= 0f) return@Canvas
                val fade = 1f - ((ringProgress - 0.72f) / 0.28f).coerceIn(0f, 1f)
                if (fade <= 0f) return@Canvas
                val stroke = RingSweepStroke.toPx()
                val inset = stroke / 2f
                drawArc(
                    color = KBAccent.copy(alpha = 0.9f * fade),
                    startAngle = -90f,
                    sweepAngle = 360f * easeOutCubic(ringProgress),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
    }
}

/** A low-alpha accent radial glow on the void, static during the hold. */
@Composable
private fun SplashGlow(
    progress: State<Float>,
    mode: LaunchSplashMode,
) {
    val reducedMotion = rememberReducedMotion()
    val animateCold = mode == LaunchSplashMode.ANIMATED_COLD && !reducedMotion
    val animateWarm = mode == LaunchSplashMode.ANIMATED_WARM && !reducedMotion
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                val p = progress.value
                val alpha = when {
                    animateCold -> smoothstep(0f, 0.60f, p)
                    animateWarm -> p
                    else -> 1f
                }
                if (alpha <= 0f) return@drawBehind
                val radius = size.minDimension * 0.62f
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            KBAccent.copy(alpha = 0.10f * alpha),
                            KBAccent.copy(alpha = 0.03f * alpha),
                            KBAccent.copy(alpha = 0f)
                        ),
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = radius
                    )
                )
            }
    )
}

/** Clip the tight mark artwork to its outer ring, hiding the play triangle. */
private fun Modifier.clipToMarkRing(): Modifier = drawWithCache {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val outer = size.minDimension / 2f
    val inner = outer * MarkInnerRingRatio
    val path = Path().apply {
        fillType = PathFillType.EvenOdd
        addOval(Rect(cx - outer, cy - outer, cx + outer, cy + outer))
        addOval(Rect(cx - inner, cy - inner, cx + inner, cy + inner))
    }
    onDrawWithContent {
        clipPath(path) {
            this@onDrawWithContent.drawContent()
        }
    }
}

/** Clip the tight mark artwork to its centre disc, isolating the play triangle. */
private fun Modifier.clipToMarkDisc(): Modifier = drawWithCache {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = size.minDimension / 2f * MarkPlayDiscRatio
    val path = Path().apply {
        addOval(Rect(cx - radius, cy - radius, cx + radius, cy + radius))
    }
    onDrawWithContent {
        clipPath(path) {
            this@onDrawWithContent.drawContent()
        }
    }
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

/** Extra distance from the mark before the lockup settles. */
private val RingSweepOverhang = 6.dp

/** Stroke of the accent ring sweep. */
private val RingSweepStroke = 4.dp

/** The share of the tight mark box that is the inner hole of its ring. */
private const val MarkInnerRingRatio = 0.861f

/** Disc radius that isolates the play triangle inside the brand mark ring. */
private const val MarkPlayDiscRatio = 0.42f

/**
 * Start scale of the tight mark box: the 160dp inset foreground paints a
 * ~92dp ring, which is 92 / 144 of the settled tight mark box. Starting here
 * makes the handoff from the system frame continuous.
 */
private const val MarkHandoffScale = 0.64f

/** Overshoot of the mark scale before it settles. */
private const val MarkOvershootScale = 1.04f

/** Entrance progress where the mark scale reaches its overshoot. */
private const val MarkOvershootAt = 0.72f

/** Inset handoff fade window as a share of the cold entrance. */
private const val InsetFadeStart = 0.05f
private const val InsetFadeEnd = 0.50f

/** Play triangle resolves over the last part of the cold entrance. */
private const val PlayStartFraction = 0.46f
private const val PlayEndFraction = 0.88f

/** Ring sweep completes at ~700ms of the 1100ms entrance. */
private const val SplashRingSweepEndFraction = 0.64f

/** One light sweep crosses the settled lockup just before the hold. */
private const val SplashSweepStartFraction = 0.64f

/** Capsule enters only after the lockup has mostly settled. */
private const val ColdCapsuleStartFraction = 0.70f
private const val WarmCapsuleStartFraction = 0.60f

/** On phones the whole lockup fits inside 80% of the screen width. */
private const val PhoneLockupWidthFraction = 0.80f

/** Warm launcher greeting scales from 0.96 to 1.0. */
private const val WarmStartScale = 0.96f
private const val WarmStartAlpha = 0.20f

/** Per-letter stagger of the cold wordmark reveal. */
private const val WordmarkLetterStartMs = 240L
private const val WordmarkLetterStaggerMs = 35L
private const val WordmarkLetterDurationMs = 420L

/** Total cold-open entrance: mark, wordmark, sweep, then capsule settles. */
private const val SplashEntranceMs = 1100

/** Short warm lockup fade/scale. */
private const val SplashWarmEntranceMs = 300

/** Decelerate with a soft overshoot across the full cold entrance. */
private val SplashEntranceEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

private fun markScaleAt(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return if (p <= MarkOvershootAt) {
        val t = p / MarkOvershootAt
        MarkHandoffScale + (MarkOvershootScale - MarkHandoffScale) * t
    } else {
        val t = (p - MarkOvershootAt) / (1f - MarkOvershootAt)
        MarkOvershootScale + (1f - MarkOvershootScale) * t
    }
}

private fun insetAlphaAt(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return 1f - ((p - InsetFadeStart) / (InsetFadeEnd - InsetFadeStart)).coerceIn(0f, 1f)
}

private fun playTriangleFraction(progress: Float): Float =
    ((progress - PlayStartFraction) / (PlayEndFraction - PlayStartFraction)).coerceIn(0f, 1f)

private fun wordSettleFraction(progress: Float): Float =
    ((progress - 0.15f) / 0.85f).coerceIn(0f, 1f)

private fun wordLetterProgress(progress: Float, index: Int, count: Int): Float {
    val safeIndex = index.coerceAtMost((count - 1).coerceAtLeast(0))
    val elapsedMs = progress * SplashEntranceMs
    val startMs = WordmarkLetterStartMs + safeIndex * WordmarkLetterStaggerMs
    return ((elapsedMs - startMs) / WordmarkLetterDurationMs).coerceIn(0f, 1f)
}

private fun warmScaleAt(progress: Float): Float =
    WarmStartScale + (1f - WarmStartScale) * progress.coerceIn(0f, 1f)

private fun warmAlphaAt(progress: Float): Float =
    WarmStartAlpha + (1f - WarmStartAlpha) * progress.coerceIn(0f, 1f)

private fun capsuleFractionAt(
    progress: Float,
    mode: LaunchSplashMode,
    animate: Boolean,
    capsuleAllowed: Boolean,
): Float {
    if (!capsuleAllowed) return 0f
    if (!animate) return if (mode == LaunchSplashMode.ANIMATED_WARM) 0f else 1f
    return when (mode) {
        LaunchSplashMode.ANIMATED_COLD -> (
            (progress - ColdCapsuleStartFraction) / (1f - ColdCapsuleStartFraction)
            ).coerceIn(0f, 1f)
        LaunchSplashMode.ANIMATED_WARM -> (
            (progress - WarmCapsuleStartFraction) / (1f - WarmCapsuleStartFraction)
            ).coerceIn(0f, 1f)
        LaunchSplashMode.STATIC_PROFILE -> 1f
    }
}

private fun easeOutCubic(t: Float): Float {
    val inverse = 1f - t
    return 1f - inverse * inverse * inverse
}

private fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
    if (edge1 <= edge0) return if (value >= edge1) 1f else 0f
    val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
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
 * Disabled until the cold entrance has settled, so it never fights the
 * entrance, and always disabled in static and warm modes and under reduced
 * motion.
 */
@Composable
private fun rememberSplashPulse(enabled: Boolean): State<Float> {
    if (!enabled || rememberReducedMotion()) return remember { mutableStateOf(1f) }

    val transition = rememberInfiniteTransition(label = "launchSplash")
    return transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.76f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_100, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "launchSplashPulse"
    )
}
