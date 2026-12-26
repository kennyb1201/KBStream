package com.kennyb1201.kbstream.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.kennyb1201.kbstream.ui.screensaver.ScreensaverShellGate

/**
 * What is open on the Settings page right now, for the TV screensaver's gate.
 *
 * The screensaver host already takes a `blocked` input; on Home that is the
 * menus and the top bar, on Detail the page's menus and dialogs. Settings is a
 * page of dozens of rows and a dozen dialogs, and the ones opened from a
 * section are not visible to the screen's own state - so they announce
 * themselves here instead. The host then treats an open picker exactly as Home
 * treats an open tray: the viewer is mid-task, not idle, and the show never
 * arms over it.
 *
 * Text fields are deliberately NOT held by focus: parking focus on a field
 * untouched is not activity and must not wedge the screensaver off forever.
 * Typing is reported through the shared activity tick instead, so the clock
 * resets on input while focus alone lets the wait run.
 */
internal class SettingsModalGate {
    private val dialogs = mutableStateMapOf<Any, Boolean>()

    /** True while any dialog or picker holds the gate. */
    val blocked: Boolean get() = dialogs.isNotEmpty()

    fun holdDialog(key: Any) {
        dialogs[key] = true
    }

    fun releaseDialog(key: Any) {
        dialogs.remove(key)
    }
}

/**
 * The screen's gate, or null outside Settings. A dialog shared with the phone's
 * Settings composes there with no provider, and [SettingsModalHold] is then a
 * no-op rather than a second store.
 */
internal val LocalSettingsModalGate = compositionLocalOf<SettingsModalGate?> { null }

/**
 * Marks the calling surface as open for as long as it is composed.
 *
 * One line at the top of a dialog's content. Keyed on the gate, not on a
 * remembered token: the token is created inside the effect so a dialog that
 * stays composed across a recomposition keeps ONE hold, and disposal releases
 * exactly that hold.
 */
@Composable
internal fun SettingsModalHold() {
    val gate = LocalSettingsModalGate.current ?: return
    DisposableEffect(gate) {
        val key = Any()
        gate.holdDialog(key)
        onDispose { gate.releaseDialog(key) }
    }
}

/**
 * Activity hook for a Settings text-entry surface.
 *
 * Focus alone no longer holds the screensaver gate. Key presses on the field
 * still count as activity here; text committed through the leanback IME resets
 * the clock through the field's own value-change path. The modifier never
 * consumes the press.
 */
@Composable
internal fun Modifier.settingsTextEntryHold(): Modifier {
    return this.onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) {
            ScreensaverShellGate.noteActivity()
        }
        false
    }
}
