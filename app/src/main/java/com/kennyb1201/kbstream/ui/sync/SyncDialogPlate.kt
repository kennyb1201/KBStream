package com.kennyb1201.kbstream.ui.sync

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.screensaver.ScreensaverShellHold
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel

/**
 * One launch dialog on the app's shared dialog plate.
 *
 * The sync/sign-in dialogs used stock Material3 `AlertDialog`, which was the
 * last launch-interrupting surface outside the plate language. The plate is
 * chosen by form factor: the TV panel is a fixed 560dp focus-group plate, the
 * touch twin caps its width on a phone. Dismiss semantics stay with the
 * caller's [onDismissRequest], exactly as they were on `AlertDialog`.
 */
@Composable
internal fun SyncDialog(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 560.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    ScreensaverShellHold()
    Dialog(onDismissRequest = onDismissRequest) {
        if (FormFactor.isTv) {
            KBDialogPanel(
                title = title,
                modifier = modifier,
                width = width,
                content = content
            )
        } else {
            TouchKBDialogPanel(
                title = title,
                modifier = modifier,
                width = width,
                content = content
            )
        }
    }
}
