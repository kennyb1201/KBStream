package com.kennyb1201.kbstream.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.compose.ui.unit.TextUnit
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.LAUNCH_SPLASH_COLD_FLOOR_MS
import com.kennyb1201.kbstream.ui.LaunchSplashMode
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBVoid
import kotlinx.coroutines.delay

/**
 * The Compose half of the launch splash.
 *
 * In [LaunchSplashMode.ANIMATED_COLD] the FIRST frame is the icon-only frame
 * the launch theme's window background already painted (see
 * @drawable/splash_background / Theme.KBStream.Splash): the same inset vector
 * at the same `splash_logo_size`, centred, with no wordmark. After that frame
 * the lockup settles from the inset mark into the tight `ic_brand_mark` at
 * the same painted bounds, and the wordmark tracks in beside it. The slim
 * capsule progress track fades in under the lockup once it is mostly settled.
 * Reduced motion paints the settled lockup immediately, with no entrance and
 * no floor.
 *
 * The colour comes from [KBVoid], not a literal, so an AMOLED viewer gets the
 * pure-black background the rest of the app is painting under it.
 *
 * The cover takes no focus. When [onSkip] is non-null, one tap on the cover
 * (with no ripple) and its accessibility dismiss action invoke it; the shell
 * owns the matching key/Back skip handling and the one-press consumption.
 */
@Composable
internal fun LaunchSplash(
    mode: LaunchSplashMode = LaunchSplashMode.ANIMATED_COLD,
    onSkip: (() -> Unit)? = null,
) {
    val logoSize = dimensionResource(R.dimen.splash_logo_size)
    val reducedMotion = rememberReducedMotion()
    val animate = mode == LaunchSplashMode.ANIMATED_COLD && !reducedMotion
    val entrance = remember { Animatable(if (animate) 0f else 1f) }
    var started by remember { mutableStateOf(!animate) }
    var entranceComplete by remember { mutableStateOf(!animate) }
    val pulse = rememberSplashPulse(enabled = animate && entranceComplete)

    LaunchedEffect(animate) {
        if (animate) {
            // Frame one is the system starting window's icon-only frame. The
            // entrance starts on the next frame so that frame actually gets
            // painted before the wordmark exists.
            withFrameNanos { }
            started = true
        }
    }
    LaunchedEffect(animate, started) {
        if (animate && started) {
            entrance.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = SplashEntranceMs,
                    easing = FastOutSlowInEasing
                )
            )
            // Hold the pulse off until the cold floor has expired too, so it
            // never fights the entrance or the 700ms brand beat.
            delay(LAUNCH_SPLASH_COLD_FLOOR_MS - SplashEntranceMs)
            entranceComplete = true
        }
    }

    val progress = entrance.value
    val markFraction = if (animate) (progress / 0.75f).coerceIn(0f, 1f) else 1f
    val wordFraction = if (animate) ((progress - 0.18f) / 0.82f).coerceIn(0f, 1f) else 1f
    val capsuleFraction = if (animate) ((progress - 0.38f) / 0.62f).coerceIn(0f, 1f) else 1f
    val markAlpha = if (animate) markFraction * pulse.value else 1f
    val markScale = 0.92f + 0.08f * markFraction
    val insetAlpha = if (animate) 1f - markFraction else 0f

    val density = LocalDensity.current
    val verticalSettlePx = with(density) {
        ((SpinnerGap + TrackHeight) / 2).toPx()
    }
    val wordSettlePx = with(density) { WordmarkSettle.toPx() }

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
                modifier = Modifier.size(logoSize)
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    translationY = verticalSettlePx * (1f - capsuleFraction)
                }
            ) {
                LockupRow(
                    logoSize = logoSize,
                    insetAlpha = insetAlpha,
                    markAlpha = markAlpha,
                    markScale = markScale,
                    wordFraction = wordFraction,
                    wordSettlePx = wordSettlePx
                )
                Spacer(Modifier.height(SpinnerGap))
                Box(
                    modifier = Modifier
                        .width(TrackWidth)
                        .height(TrackHeight)
                ) {
                    if (capsuleFraction > 0f) {
                        SplashProgress(
                            modifier = Modifier.graphicsLayer { alpha = capsuleFraction }
                        )
                    }
                }
            }
        }
    }
}

/**
 * The settled horizontal lockup: tight mark, 8dp visible gap, tracked wordmark.
 *
 * The mark's left edge is placed so the initial inset frame's mark is exactly
 * centred while the wordmark is still invisible; as the wordmark tracks in,
 * the row settles into its final centred position. Both edges are driven by
 * the measured row width, so nothing depends on a hardcoded wordmark width.
 */
@Composable
private fun LockupRow(
    logoSize: Dp,
    insetAlpha: Float,
    markAlpha: Float,
    markScale: Float,
    wordFraction: Float,
    wordSettlePx: Float,
) {
    val tracking = textUnitLerp(
        start = WordmarkTrackingStart,
        end = WordmarkTracking,
        fraction = wordFraction
    )
    Layout(
        content = {
            BrandMark(
                logoSize = logoSize,
                insetAlpha = insetAlpha,
                markAlpha = markAlpha,
                markScale = markScale
            )
            Text(
                text = "KBSTREAM",
                style = MaterialTheme.typography.headlineLarge.copy(
                    letterSpacing = tracking
                ),
                color = KBAccent,
                maxLines = 1,
                modifier = Modifier.graphicsLayer {
                    alpha = wordFraction
                    translationX = wordSettlePx * (1f - wordFraction)
                }
            )
        },
        modifier = Modifier.fillMaxWidth()
    ) { measurables, constraints ->
        val mark = measurables[0].measure(Constraints())
        val word = measurables[1].measure(Constraints())
        val gap = WordmarkGap.roundToPx()
        val totalWidth = mark.width + gap + word.width
        val height = maxOf(mark.height, word.height)
        val rowLeft = (constraints.maxWidth - totalWidth) / 2
        val anchorShift =
            ((gap + word.width) / 2f * (1f - wordFraction)).toInt()
        layout(constraints.maxWidth, height) {
            mark.place(
                rowLeft + anchorShift,
                (height - mark.height) / 2
            )
            word.place(
                rowLeft + anchorShift + mark.width + gap,
                (height - word.height) / 2
            )
        }
    }
}

/**
 * The tight brand mark plus the opening inset vector, drawn at the same
 * painted bounds.
 *
 * `ic_launcher_foreground` carries the adaptive-icon tile with its inset; at
 * `splash_logo_size` its brass ring paints ~92dp, which is exactly the tight
 * `ic_brand_mark` box. The inset draws over the tight box during the first
 * frames and crossfades into the tight mark as it settles, so the handoff from
 * the system frame cannot jump and never shows a double mark.
 */
@Composable
private fun BrandMark(
    logoSize: Dp,
    insetAlpha: Float,
    markAlpha: Float,
    markScale: Float,
) {
    val density = LocalDensity.current
    val tightPx = with(density) { TightMarkSize.roundToPx() }
    Layout(
        content = {
            if (insetAlpha > 0f) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.graphicsLayer { alpha = insetAlpha }
                )
            }
            Image(
                painter = painterResource(R.drawable.ic_brand_mark),
                contentDescription = null,
                modifier = Modifier.graphicsLayer {
                    alpha = markAlpha
                    scaleX = markScale
                    scaleY = markScale
                }
            )
        },
        modifier = Modifier.width(TightMarkSize).height(TightMarkSize)
    ) { measurables, constraints ->
        val inset = if (insetAlpha > 0f) {
            val insetPx = with(density) { logoSize.roundToPx() }
            measurables[0].measure(Constraints.fixed(insetPx, insetPx))
        } else {
            null
        }
        val tightIndex = if (insetAlpha > 0f) 1 else 0
        val tight = measurables[tightIndex].measure(Constraints.fixed(tightPx, tightPx))
        layout(tightPx, tightPx) {
            inset?.place(
                (tightPx - inset.width) / 2,
                (tightPx - inset.height) / 2
            )
            tight.place(0, 0)
        }
    }
}

/** Gap between the tight mark and the wordmark in the horizontal lockup. */
private val WordmarkGap = 8.dp

/** Gap between the lockup and the loading track. */
private val SpinnerGap = 18.dp

/** Tight brand-mark box: matches the inset mark's ~92dp painted ring. */
private val TightMarkSize = 92.dp

/** The slim capsule track's width, wide enough to read as progress not a bar. */
private val TrackWidth = 96.dp

/** Thin, so it reads as a hairline capsule rather than a second headline. */
private val TrackHeight = 4.dp

/** Where the still track stops, as a fraction of the capsule. */
private const val StillProgress = 0.28f

/** The settled wordmark tracking, matching the profile picker header. */
private val WordmarkTracking = 6.sp

/** The wider tracking the wordmark starts at before settling in. */
private val WordmarkTrackingStart = 14.sp

/** Slight horizontal settle of the wordmark as it tracks in. */
private val WordmarkSettle = 12.dp

/** Total cold-open entrance: mark, wordmark, then capsule. */
private const val SplashEntranceMs = 650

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
 * Disabled until the entrance has settled, so it never fights the entrance,
 * and always disabled in static mode and under reduced motion.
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

private fun textUnitLerp(
    start: TextUnit,
    end: TextUnit,
    fraction: Float,
): TextUnit = (start.value + (end.value - start.value) * fraction).sp
