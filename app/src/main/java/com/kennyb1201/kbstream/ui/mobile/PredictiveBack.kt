package com.kennyb1201.kbstream.ui.mobile

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.Composable

/**
 * Touch-form-factor predictive back (Batch I, fifth sweep).
 *
 * TV Back is a D-pad contract and stays on the plain [androidx.activity.compose.BackHandler]
 * in MainActivity. Touch and tablet surfaces route system Back through this
 * wrapper so Android 16's back preview can cancel and complete cleanly.
 *
 * The progress flow is collected to completion; the destination only changes
 * after the gesture is committed. A cancelled gesture closes the flow without
 * calling [onBack].
 */
@Composable
fun PhonePredictiveBack(
    enabled: Boolean,
    onBack: () -> Unit
) {
    PredictiveBackHandler(enabled = enabled) { progress ->
        progress.collect { /* progress-driven preview hook */ }
        onBack()
    }
}
