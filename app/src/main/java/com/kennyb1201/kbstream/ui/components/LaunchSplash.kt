package com.kennyb1201.kbstream.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBVoid

/**
 * The Compose half of the launch splash.
 *
 * The FIRST frame is the icon-only frame the launch theme's window background
 * already painted (see @drawable/splash_background / Theme.KBStream.Splash):
 * the same vector at the same `splash_logo_size`, centred. After that frame the
 * splash settles into the same horizontal lockup the profile picker header
 * uses, with a slim capsule progress track under it. The lockup arrives through
 * a short crossfade (cut under reduced motion), never by moving the window
 * frame the viewer already saw.
 *
 * Purely visual, on purpose. It takes no focus, handles no D-pad key and
 * intercepts no Back: the screen underneath is already composing and already
 * owns the input, and a splash that swallowed a press would lose it on the
 * frame it disappears. It goes away by itself the moment the content behind it
 * is ready (see launchSplashVisible), never on a timer.
 *
 * The colour comes from [KBVoid], not a literal, so an AMOLED viewer gets the
 * pure-black background the rest of the app is painting under it.
 */
@Composable
fun LaunchSplash() {
    val logoSize = dimensionResource(R.dimen.splash_logo_size)
    val pulse = rememberSplashPulse()
    val reducedMotion = rememberReducedMotion()
    var lockup by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        lockup = true
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(
            targetState = lockup,
            animationSpec = if (reducedMotion) snap() else tween(durationMillis = 180),
            label = "splashLockup"
        ) { settled ->
            if (!settled) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier
                        .size(logoSize)
                        .graphicsLayer { alpha = pulse.value }
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = null,
                            modifier = Modifier
                                .size(logoSize)
                                .graphicsLayer { alpha = pulse.value }
                        )
                        Spacer(Modifier.width(WordmarkGap))
                        Text(
                            text = "KBSTREAM",
                            style = MaterialTheme.typography.headlineLarge.copy(
                                letterSpacing = 6.sp
                            ),
                            color = KBAccent
                        )
                    }
                    Spacer(Modifier.height(SpinnerGap))
                    SplashProgress()
                }
            }
        }
    }
}

/** Gap between the mark's box and the wordmark in the horizontal lockup. */
private val WordmarkGap = 8.dp

/** Gap between the lockup and the loading track. */
private val SpinnerGap = 18.dp

/** The slim capsule track's width, wide enough to read as progress not a bar. */
private val TrackWidth = 96.dp

/** Thin, so it reads as a hairline capsule rather than a second headline. */
private val TrackHeight = 4.dp

/** Where the still track stops, as a fraction of the capsule. */
private const val StillProgress = 0.28f

/**
 * The splash's loading tick: a slim brass capsule under the lockup.
 *
 * Deliberately NOT the big centred spinner this app uses elsewhere. In KBStream
 * that one means "the video is buffering" - the mid-playback rebuffer
 * treatment - and reusing it here would say the launch is doing the same thing
 * the player does. This is the splash's own small signal, and it is also how a
 * viewer can tell the splash appeared at all: the logo's alpha pulse reads as
 * branding, not as work in progress.
 *
 * Reduced motion holds the track still, exactly as it holds the pulse still. An
 * indeterminate indicator's motion lives inside the component, so the still
 * form is the determinate one at a fixed fraction - the same track, drawn once.
 */
@Composable
private fun SplashProgress() {
    val track = Modifier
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
 * Same reasoning as the skeleton's pulse: the caller reads it inside
 * `Modifier.graphicsLayer { }`, so it animates on the draw path instead of
 * recomposing the splash at 60fps. Reduced motion holds it still - the logo is
 * already the one thing on screen, so it does not need to move to be read.
 */
@Composable
private fun rememberSplashPulse(): State<Float> {
    if (rememberReducedMotion()) return remember { mutableStateOf(1f) }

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
