package com.kennyb1201.kbstream.ui.components.touch

import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import com.kennyb1201.kbstream.ui.components.rememberReducedMotion

/**
 * Batch J (spec 2026-12-18): one subtle tick helper for phone affordances.
 *
 * Respects the system haptic setting (`isHapticFeedbackEnabled`) and the app's
 * reduced-motion/accessibility gate. Never used for scroll or TV.
 */
@Composable
fun rememberKBHapticTick(): () -> Unit {
    val view = LocalView.current
    val reducedMotion = rememberReducedMotion()
    return remember(view, reducedMotion) {
        {
            if (!reducedMotion && view.isHapticFeedbackEnabled) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        }
    }
}

/** Non-composable form for View-owning call sites. */
fun kbHapticTick(view: android.view.View) {
    if (view.isHapticFeedbackEnabled) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }
}
