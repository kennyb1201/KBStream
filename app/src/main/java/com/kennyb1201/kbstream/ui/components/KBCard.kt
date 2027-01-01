package com.kennyb1201.kbstream.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Glow
import com.kennyb1201.kbstream.data.reporting.ComposeChurn
import com.kennyb1201.kbstream.ui.theme.CardShape
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBFocusBorder
import com.kennyb1201.kbstream.ui.theme.KBFocusCard
import com.kennyb1201.kbstream.ui.theme.KBFocusGlow
import com.kennyb1201.kbstream.ui.theme.KBFocusNone
import com.kennyb1201.kbstream.ui.theme.KBFocusPressed
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Minimum hold duration (ms) between KeyDown and KeyUp for Select/Enter to
 * count as a long press. Measured by wall-clock time rather than the OS's
 * key-repeat mechanism, because many TV remotes / emulators / ADB-injected
 * key events never emit repeat KeyDown events at all - they send a single
 * KeyDown then KeyUp regardless of how long the physical button was held.
 * Timestamp-based detection works no matter how the platform reports it.
 */
private const val LONG_PRESS_THRESHOLD_MS = 450L

/**
 * How long a card must hold the focus before its glow is worth painting.
 *
 * The glow is a BLURRED SHADOW behind the card, re-rasterized on every frame of
 * the focus-scale animation. On a TV, scrolling IS focus movement: a held D-pad
 * moves focus every 100-150 ms, so a rail walk asked for one full-screen blur
 * per card per step, at 3840×2160 on the boxes the 2026-11-14 scrolling spec was
 * written on (see F4). Scale-only at first is nearly free and reads the same at
 * a glance; the glow is what a viewer looks at once the focus has STOPPED, so
 * it is deferred to then.
 *
 * 220 ms: longer than a repeat press, shorter than a viewer's pause. Purposeful
 * stopped focus keeps today's look, one fifth of a second late.
 */
private const val FOCUS_GLOW_SETTLE_MS = 220L

/**
 * Batch B (fifth sweep): the same 220ms settle gate KBCard uses, for direct
 * tv-material3 Glow sites (Search, Library, Detail, chips, profile picker).
 * The glow keeps the exact settled color/alpha/radius; only its arming waits
 * for focus to stop moving. Reduced motion arms without delay.
 */
@Composable
fun rememberSettledGlow(
    focused: Boolean,
    elevation: Dp = KBFocusGlow,
    color: Color = KBAccent
): Glow {
    val reducedMotion = rememberReducedMotion()
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(focused, reducedMotion) {
        if (!focused) {
            armed = false
            return@LaunchedEffect
        }
        if (reducedMotion) {
            armed = true
            return@LaunchedEffect
        }
        delay(FOCUS_GLOW_SETTLE_MS)
        armed = true
    }
    return remember(armed, elevation, color) {
        Glow(
            elevationColor = color,
            elevation = if (armed) elevation else 0.dp
        )
    }
}

/**
 * Whether the viewer is HOLDING a direction to glide a list rather than stepping
 * focus through it (see `rememberHoldToGlide`).
 *
 * True only while the glide runs. A card uses it to drop the focus chrome it
 * would otherwise paint for a focus that is about to leave the screen: while the
 * list glides, focus is deliberately NOT moving, so the card that still holds it
 * is the one scrolling away - its ring and its glow would be drawn on a tile the
 * viewer is watching leave. Chrome comes back the moment the glide lands, and a
 * card at rest always paints it exactly as before.
 */
val LocalGlideActive = compositionLocalOf { false }

/** Holds one [PinnableContainer.PinnedHandle] without a snapshot write. */
private class FocusPin {
    var handle: PinnableContainer.PinnedHandle? = null
}

/**
 * Keep this node composed while it, or something focusable inside it, holds
 * focus.
 *
 * A lazy list disposes the items that leave its window, and a disposed focus
 * target takes the FOCUS with it. A glide (see `rememberHoldToGlide`) scrolls the
 * list under a focus that deliberately does not move, so its focused card is
 * exactly the item that gets disposed - and with it goes the key handling that
 * ends the glide on release. Pinning the item for as long as it is focused is the
 * framework's own answer: the lazy layout offers each item a [PinnableContainer]
 * (null outside a lazy list, which is why this is a no-op everywhere else).
 *
 * Applied to a card (for a glide along its ROW) and to a rail row (for a glide
 * down the rails COLUMN, where the row leaves the column's window with the
 * focused card still inside it). It costs a pin only while something inside is
 * focused, and one composed item while it is - released the moment focus leaves.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.keepComposedWhileFocused(): Modifier {
    val pinnable = LocalPinnableContainer.current ?: return this
    val pin = remember(pinnable) { FocusPin() }
    DisposableEffect(pinnable) {
        onDispose {
            pin.handle?.release()
            pin.handle = null
        }
    }
    return this.onFocusChanged { state ->
        if (state.hasFocus) {
            if (pin.handle == null) pin.handle = pinnable.pin()
        } else {
            pin.handle?.release()
            pin.handle = null
        }
    }
}

@Composable
fun KBCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    // Which step of the shared focus scale this surface is (see KBFocus* in the
    // theme). The default is the card step; a surface that is much wider or
    // taller than a tile -- a full-width list or guide row -- passes its own
    // class so that growing it does not shove the rows around it.
    focusedScale: Float = KBFocusCard,
    // D1: picker chrome pills turn the settled glow off so the ring is the
    // only focus cue and its bounds are the pill's explicit geometry.
    glowEnabled: Boolean = true,
    // D1: transparent container lets the child paint the visible pill inside
    // its own bounds (including an explicit ring inset), while the Card's
    // focused border wraps that pill at the uniform token inset.
    chrome: Boolean = false,
    // The corner shape, and the shape the focused border follows. Defaults to
    // the app's card shape; a poster tile passes the viewer's chosen edge
    // (see PosterEdge) so its artwork and its focus ring stay in step.
    shape: Shape = CardShape,
    semanticsActions: List<KBCustomAction> = emptyList(),
    // Round 2 C1: null means read the host-hoisted bundle once, never build a
    // Configuration/prefs lookup in a default argument on every card execution.
    semanticsMoreActionsLabel: String? = null,
    // Tabs carry Role.Tab (SourcePicker Batch G6); every other card stays a button.
    semanticsRole: Role = Role.Button,
    content: @Composable ColumnScope.() -> Unit
) {
    // Walk diagnostics: every focus surface in the app goes through this body,
    // so its count is the card-wide churn a walk pays (see ComposeChurn).
    ComposeChurn.note("kbcard")
    // Timestamp of the most recent "fresh" KeyDown (repeatCount == 0), or 0L
    // when no Select/Enter press is armed. The sentinel is the point: a KeyUp
    // that arrives WITHOUT its own KeyDown - the press began before this card
    // composed, or focus moved onto the card while the button was already down
    // - used to be measured against this 0L, read as "held since the epoch",
    // and fired onLongClick on a press the viewer never held. Cleared again on
    // KeyUp, so one press yields exactly one verdict.
    var pressStartTime by remember { mutableLongStateOf(0L) }
    // Whether the current press has already fired onLongClick, so the
    // matching KeyUp can be swallowed instead of also firing onClick.
    var longPressTriggered by remember { mutableStateOf(false) }
    // Draw-phase hold cue: a subtle scale that fills over the same 450ms
    // window. It never delays or changes the long-press verdict, and reduced
    // motion leaves it at rest.
    val holdProgress = remember { Animatable(0f) }
    val holdScope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()

    // F4 of the 2026-11-14 scrolling spec: the glow waits for the focus to
    // SETTLE. While a D-pad walk is moving focus from card to card, this flag is
    // false at every step, so the blurred shadow is never rasterized for a card
    // the viewer is about to leave - the scale (cheap, transform-only) still
    // animates, which is the beat the walk reads. 220 ms after the focus stops,
    // the glow arms and the card looks exactly as it always did at rest.
    var focused by remember { mutableStateOf(false) }
    var glowArmed by remember { mutableStateOf(false) }
    // A glide is not a focus landing: no ring, no glow, no scale lift while the
    // list is moving under a held key.
    val gliding = LocalGlideActive.current

    // Glide landing rows (2026-12-05, the all-screens pass): a pane whose rows a
    // glide cannot name publishes a registry, and every card in it files its own
    // node and its top edge so the pane can land on the row nearest the top of
    // the viewport when the hold ends (see GlideRowRegistry). Null on every other
    // screen, where the rail lands by the key its cards registered under and this
    // costs nothing but the requester below.
    val glideRows = LocalGlideRowRegistry.current
    // Null on every other screen: a card outside a pane that publishes a
    // registry allocates nothing and composes no layout callback.
    val glideNode = remember(glideRows) {
        if (glideRows != null) FocusRequester() else null
    }
    DisposableEffect(glideRows, glideNode) {
        onDispose {
            if (glideRows != null && glideNode != null) glideRows.forget(glideNode)
        }
    }
    LaunchedEffect(focused) {
        if (!focused) {
            // Blurring disarms immediately: a card that loses focus must not
            // keep a shadow it is no longer earning.
            glowArmed = false
            return@LaunchedEffect
        }
        delay(FOCUS_GLOW_SETTLE_MS)
        glowArmed = true
    }

    // The Card below recomposes on every focus gain and loss - that is what a
    // D-pad walk does - and its defaults used to be rebuilt for each one, two
    // cards per step. The plain builders and the Border objects are remembered
    // on the values that shape them; only `colors` stays inline because it is a
    // @Composable defaults call and cannot be remembered. It is built from
    // constants, so its result compares equal either way.
    val cardShape = remember(shape) { CardDefaults.shape(shape = shape) }
    val cardFocusBorder = remember(shape, KBAccent) {
        Border(border = KBFocusBorder, shape = shape)
    }
    val cardScale = remember(gliding, focusedScale) {
        CardDefaults.scale(
            scale = 1f,
            focusedScale = if (gliding) KBFocusNone else focusedScale,
            pressedScale = KBFocusPressed
        )
    }
    val cardGlow = remember(glowArmed, gliding, KBAccent, glowEnabled) {
        if (glowEnabled) {
            CardDefaults.glow(
                focusedGlow = Glow(
                    elevationColor = KBAccent,
                    elevation = if (glowArmed && !gliding) KBFocusGlow else 0.dp
                )
            )
        } else {
            CardDefaults.glow(
                focusedGlow = Glow(elevationColor = KBAccent, elevation = 0.dp)
            )
        }
    }

    Card(
        onClick = onClick,
        shape = cardShape,
        colors = CardDefaults.colors(
            containerColor = if (chrome) Color.Transparent else KBSurface,
            contentColor = KBTextHi,
            focusedContainerColor = if (chrome) Color.Transparent else KBSurfaceRaised,
            // Focus is spoken by the ring, the lift and the glow - not by the
            // label. Turning the text accent-colored on focus made a card's
            // own copy change color every time the D-pad crossed it, and it
            // left accent-on-accent cards (a chip already tinted accent)
            // unreadable while selected. Content stays bright in both states.
            focusedContentColor = KBTextHi
        ),
        // Focus grows the tile and lifts it; press pulls it back toward the
        // plate. Every poster, tile and button that goes through KBCard gets
        // the same two beats for free - see the KBFocus* scale in the theme.
        scale = cardScale,
        border = CardDefaults.border(focusedBorder = cardFocusBorder),
        glow = cardGlow,
        // onPreviewKeyEvent runs on the way DOWN the tree, before Card's own
        // internal clickable sees the event, so we get first refusal on it.
        modifier = modifier
            .graphicsLayer {
                val hold = if (reducedMotion) 0f else holdProgress.value
                scaleX = 1f + 0.03f * hold
                scaleY = 1f + 0.03f * hold
            }
            .then(
                if (glideRows != null && glideNode != null) {
                    Modifier
                        .focusRequester(glideNode)
                        .onGloballyPositioned { coordinates ->
                            // Window pixels: the pane and its rows are measured
                            // against different parents (see GlideRowRegistry).
                            glideRows.note(
                                glideNode,
                                coordinates.boundsInWindow().top
                            )
                        }
                } else {
                    Modifier
                }
            )
            .keepComposedWhileFocused()
            .onFocusChanged { focused = it.isFocused }
            .kbCardSemantics(
                actions = semanticsActions,
                moreActionsLabel = semanticsMoreActionsLabel ?: posterMoreActionsLabel(),
                onMoreActions = onLongClick,
                semanticsRole = semanticsRole
            )
            .onPreviewKeyEvent { event ->
            // Remote MENU key opens the focused item's context menu, identical
            // to a long press on Select.
            if (onLongClick != null &&
                event.key.nativeKeyCode == android.view.KeyEvent.KEYCODE_MENU
            ) {
                if (event.type == KeyEventType.KeyDown &&
                    event.nativeKeyEvent.repeatCount == 0
                ) {
                    onLongClick()
                }
                return@onPreviewKeyEvent event.type != KeyEventType.KeyUp
            }
            val isSelectKey =
                event.key.nativeKeyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER ||
                    event.key.nativeKeyCode == android.view.KeyEvent.KEYCODE_ENTER

            if (onLongClick == null || !isSelectKey) return@onPreviewKeyEvent false

            when (event.type) {
                KeyEventType.KeyDown -> {
                    // Only reset the timer on the initial press, not on any
                    // OS-generated repeat events (if the platform sends them).
                    if (event.nativeKeyEvent.repeatCount == 0) {
                        pressStartTime = System.currentTimeMillis()
                        longPressTriggered = false
                        if (!reducedMotion) {
                            holdScope.launch {
                                holdProgress.snapTo(0f)
                                holdProgress.animateTo(
                                    1f,
                                    tween(
                                        durationMillis = LONG_PRESS_THRESHOLD_MS.toInt(),
                                        easing = LinearEasing
                                    )
                                )
                            }
                        }
                    }
                    // Never consume KeyDown - let focus/ripple behave normally.
                    false
                }

                KeyEventType.KeyUp -> {
                    if (pressStartTime == 0L) return@onPreviewKeyEvent false
                    val heldMs = System.currentTimeMillis() - pressStartTime
                    pressStartTime = 0L
                    holdScope.launch { holdProgress.snapTo(0f) }
                    if (heldMs >= LONG_PRESS_THRESHOLD_MS) {
                        longPressTriggered = true
                        onLongClick()
                        true // swallow so Card doesn't also fire onClick
                    } else {
                        false // short press - let Card handle its own onClick
                    }
                }

                else -> false
            }
        },
        content = content
    )
}

/**
 * Long-press detection for surfaces that cannot use [KBCard] — the search
 * browse chips, whose border/colors differ from the shared card. Returns a
 * modifier that fires [onLongClick] once Select/Enter has been held past
 * [LONG_PRESS_THRESHOLD_MS], and swallows the matching KeyUp so the
 * surface's own onClick does not also fire. Timestamp-based for the same
 * reason as [KBCard]: many TV remotes never emit repeat KeyDown events, so
 * key-repeat cannot be used to measure the hold.
 */
@Composable
fun rememberLongPressModifier(onLongClick: (() -> Unit)?): Modifier {
    // 0L = no press armed, for the same reason [KBCard]'s own timestamp has one:
    // a KeyUp whose KeyDown this surface never saw must not be read as a hold
    // since the epoch, and must not fire onLongClick.
    var pressStartTime by remember { mutableLongStateOf(0L) }

    return Modifier.onPreviewKeyEvent { event ->
        if (onLongClick != null &&
            event.key.nativeKeyCode == android.view.KeyEvent.KEYCODE_MENU
        ) {
            if (event.type == KeyEventType.KeyDown &&
                event.nativeKeyEvent.repeatCount == 0
            ) {
                onLongClick()
            }
            return@onPreviewKeyEvent event.type != KeyEventType.KeyUp
        }
        val isSelectKey =
            event.key.nativeKeyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER ||
                event.key.nativeKeyCode == android.view.KeyEvent.KEYCODE_ENTER

        if (onLongClick == null || !isSelectKey) return@onPreviewKeyEvent false

        when (event.type) {
            KeyEventType.KeyDown -> {
                if (event.nativeKeyEvent.repeatCount == 0) {
                    pressStartTime = System.currentTimeMillis()
                }
                // Never consume KeyDown - focus/ripple behave normally.
                false
            }

            KeyEventType.KeyUp -> {
                if (pressStartTime == 0L) return@onPreviewKeyEvent false
                val heldMs = System.currentTimeMillis() - pressStartTime
                pressStartTime = 0L
                if (heldMs >= LONG_PRESS_THRESHOLD_MS) {
                    onLongClick()
                    true // swallow so the surface does not also fire onClick
                } else {
                    false // short press - let the surface handle its onClick
                }
            }

            else -> false
        }
    }
}
