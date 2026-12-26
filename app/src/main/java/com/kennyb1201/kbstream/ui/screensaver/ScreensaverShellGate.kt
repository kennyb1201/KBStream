package com.kennyb1201.kbstream.ui.screensaver

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.kennyb1201.kbstream.FormFactor

/**
 * The one shared registry of shell-level windows that block the TV screensaver.
 *
 * Screens already report their own menus and pickers through the host's
 * `blocked` input. Shell dialogs (kids lock, sync unlock, pairing approval,
 * update offer, exit confirm, poster/rating dialogs) and the shell top bar are
 * separate windows that no screen owns, so they were in nobody's gate. They
 * hold a key here for as long as they are composed, and every shared host reads
 * [blocked].
 *
 * The registry also carries an activity counter: a key pressed inside one of
 * those windows (or typed into a field whose IME is a separate window) resets
 * the idle clock of every host. The close itself is handled by the host's
 * blocked falling edge, so a dialog dismissed with a key still gets a full wait.
 */
internal object ScreensaverShellGate {
    private val holds = mutableStateMapOf<Any, Boolean>()
    private var activityTick by mutableLongStateOf(0L)

    /** True while any shell-level dialog or the shell top bar is open. */
    val blocked: Boolean get() = holds.isNotEmpty()

    /** Changes when a key press happened outside a host's own screen handler. */
    val activity: Long get() = activityTick

    fun hold(key: Any) {
        if (!FormFactor.isTv) return
        holds[key] = true
    }

    fun release(key: Any) {
        if (!FormFactor.isTv) return
        holds.remove(key)
    }

    fun noteActivity() {
        if (!FormFactor.isTv) return
        activityTick += 1L
    }
}

/**
 * Holds the shared shell gate for exactly as long as this call is composed.
 * Every dialog plate and every custom shell window calls it once.
 */
@Composable
internal fun ScreensaverShellHold() {
    if (!FormFactor.isTv) return
    DisposableEffect(Unit) {
        val key = Any()
        ScreensaverShellGate.hold(key)
        onDispose { ScreensaverShellGate.release(key) }
    }
}

/**
 * Reports key presses inside a shell window through the shared registry.
 * Never consumes the press: it still belongs to the dialog's focused control.
 */
@Composable
internal fun Modifier.screensaverShellActivity(): Modifier {
    if (!FormFactor.isTv) return this
    return this.onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) {
            ScreensaverShellGate.noteActivity()
        }
        false
    }
}
