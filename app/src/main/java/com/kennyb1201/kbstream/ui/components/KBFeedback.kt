package com.kennyb1201.kbstream.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.delay

/** How long a plain acknowledgment ("Added to list") stays up. */
private const val FEEDBACK_VISIBLE_MS = 3_500L

/** Messages that ask something of the viewer get longer — see [visibleMillisFor]. */
private const val FEEDBACK_ACTION_VISIBLE_MS = 6_000L
private const val FEEDBACK_ERROR_VISIBLE_MS = 7_000L

/**
 * How long a message stays up, by what it asks of the viewer. Everything used
 * to get 3.5s: right for "Added to list", which only has to be noticed, and
 * wrong for a failure or an action, where the viewer has to read the text,
 * find the button and press it from ten feet away. A timeout that expires
 * mid-read is the same as no message at all.
 */
private fun visibleMillisFor(message: KBFeedbackMessage): Long = when {
    message.isError -> FEEDBACK_ERROR_VISIBLE_MS
    message.actionLabel != null -> FEEDBACK_ACTION_VISIBLE_MS
    else -> FEEDBACK_VISIBLE_MS
}

/**
 * One transient message: what just happened, and optionally the one thing the
 * user can do about it.
 *
 * [id] exists so showing the same text twice in a row still restarts the
 * dismiss timer and re-announces — without it, "Added to list" followed by
 * "Added to list" would be silently treated as no change.
 */
data class KBFeedbackMessage(
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val isError: Boolean = false,
    val id: Long = System.nanoTime()
)

/**
 * The app's one transient-feedback channel.
 *
 * Before this the app had four ways of saying "something happened": an Android
 * `Toast` in the player and the profile editor, a dismissible `StatusBanner` in
 * add-ons, an `InlineErrorChip` in the guide and a plain `Text` line in the
 * Simkl screen. The system Toast is the worst of them on a TV — small, gray,
 * phone-shaped, and gone before a viewer sitting ten feet away has finished
 * reading it.
 */
class KBFeedbackState {

    var current by mutableStateOf<KBFeedbackMessage?>(null)
        private set

    fun show(
        text: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
        isError: Boolean = false
    ) {
        current = KBFeedbackMessage(
            text = text,
            actionLabel = actionLabel,
            onAction = onAction,
            isError = isError
        )
    }

    fun dismiss() {
        current = null
    }
}

@Composable
fun rememberKBFeedbackState(): KBFeedbackState = remember { KBFeedbackState() }

/**
 * Null when there is no host above this node — the player Activities are
 * separate Activities with their own chrome and never provide one.
 */
val LocalKBFeedback = staticCompositionLocalOf<KBFeedbackState?> { null }

/**
 * Post a transient message from any screen. Returns the host's state, or a
 * state nothing is listening to when called outside the app shell — callers
 * that care should check [LocalKBFeedback] instead.
 */
@Composable
fun rememberKBFeedback(): KBFeedbackState =
    LocalKBFeedback.current ?: rememberKBFeedbackState()

/**
 * Renders the current message bottom-center, above everything else in the app
 * shell. Auto-dismisses; a new message replaces the old one outright rather
 * than queueing, because on a TV these are acknowledgments, not a log.
 *
 * The container carries `liveRegion = Polite`, so TalkBack reads each message
 * as it appears. Nothing in the app announced state changes before this:
 * adding to a list, hiding a title or switching a profile all happened in
 * silence for a screen-reader user.
 */
@Composable
fun KBFeedbackHost(
    state: KBFeedbackState,
    modifier: Modifier = Modifier
) {
    val message = state.current

    // Reduced motion collapses the enter/exit to an instant appear, the same
    // as every other animation in the app shell.
    val motionMs = screenTransitionMs(rememberReducedMotion())

    LaunchedEffect(message?.id) {
        if (message != null) {
            delay(visibleMillisFor(message))
            state.dismiss()
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = message != null,
            enter = fadeIn(tween(motionMs)) +
                slideInVertically(tween(motionMs)) { height -> height / 2 },
            exit = fadeOut(tween(motionMs)) +
                slideOutVertically(tween(motionMs)) { height -> height / 2 }
        ) {
            message?.let { current ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start,
                    modifier = Modifier
                        .padding(bottom = 40.dp)
                        .widthIn(max = 720.dp)
                        .shadow(12.dp, KBShapePill)
                        .background(KBPillSurface, KBShapePill)
                        .border(
                            1.dp,
                            if (current.isError) {
                                KBDanger.copy(alpha = 0.45f)
                            } else {
                                KBHairline
                            },
                            KBShapePill
                        )
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                ) {
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .background(if (current.isError) KBDanger else KBAccent, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = current.text,
                        color = KBTextHi,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.widthIn(max = 560.dp)
                    )
                    if (current.actionLabel != null && current.onAction != null) {
                        Spacer(modifier = Modifier.width(18.dp))
                        KBCard(onClick = current.onAction, shape = KBShapePill) {
                            CompositionLocalProvider(LocalContentColor provides KBAccentText) {
                                Text(
                                    text = current.actionLabel,
                                    color = KBAccentText,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(
                                        horizontal = 14.dp,
                                        vertical = 8.dp
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
