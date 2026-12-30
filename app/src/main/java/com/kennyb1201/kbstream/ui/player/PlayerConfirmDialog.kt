package com.kennyb1201.kbstream.ui.player

import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.theme.KBStreamTheme
import com.kennyb1201.kbstream.ui.theme.KBTextHi

/**
 * The player's one confirmation plate (modernize Batch B, 2026-12-17).
 *
 * Replaces the two stock alert confirms in the Exo and MPV
 * player Activities with the app's shared 24dp dialog plate. Copy and default
 * focus stay the same (the confirm action starts focused), and Back cancels
 * because the dialog is cancelable. The Compose content is hosted in a plain
 * Dialog window over the existing player Activity, so no player state changes.
 */
internal fun showPlayerConfirmDialog(
    activity: ComponentActivity,
    title: String,
    message: String,
    confirmLabel: String,
    alpha: Float = 1f,
    onConfirm: () -> Unit
) {
    val dialog = android.app.Dialog(
        activity,
        android.R.style.Theme_Translucent_NoTitleBar
    )
    val content = ComposeView(activity)
    content.setContent {
        KBStreamTheme {
            val confirmFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                runCatching { confirmFocus.requestFocus() }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(alpha)
                    .background(Color.Black.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                KBDialogPanel(title = title, width = 520.dp) {
                    Text(
                        text = message,
                        color = KBTextHi,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                    ) {
                        KBButton(
                            label = stringResource(R.string.player_cancel),
                            onClick = { dialog.dismiss() }
                        )
                        KBButton(
                            label = confirmLabel,
                            modifier = Modifier.focusRequester(confirmFocus),
                            onClick = {
                                dialog.dismiss()
                                onConfirm()
                            }
                        )
                    }
                }
            }
        }
    }
    dialog.setContentView(content)
    dialog.window?.setLayout(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    )
    dialog.window?.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
    dialog.setOnCancelListener { /* Back = cancel, same as the stock dialog */ }
    dialog.show()
}
