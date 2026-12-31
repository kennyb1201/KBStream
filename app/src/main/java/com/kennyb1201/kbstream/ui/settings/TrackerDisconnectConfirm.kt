package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * Trackers E: one destructive confirmation for the tracker rows that used to
 * disconnect on the first press (AniList, Kitsu, MAL and BingeCat on TV).
 *
 * CANCEL is the first and default TV focus stop so the safe choice wins a
 * stray D-pad press. The caller gates the press on a kids profile first; this
 * dialog only confirms the action the viewer already unlocked.
 */
@Composable
internal fun TrackerDisconnectConfirmDialog(
    phone: Boolean,
    trackerName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (!phone) landFocusOn(cancelFocusRequester)
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        AnimeDialogPanel(
            phone = phone,
            title = stringResource(R.string.trackers_disconnect_title, trackerName)
        ) {
            Text(
                text = stringResource(R.string.trackers_disconnect_body),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = stringResource(R.string.trackers_disconnect_rating_scope),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 10.dp)
            ) {
                AnimeDialogButton(
                    phone = phone,
                    onClick = onDismiss,
                    focusRequester = if (phone) null else cancelFocusRequester
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
                AnimeDialogButton(phone = phone, onClick = onConfirm) {
                    Text(
                        text = stringResource(R.string.action_disconnect),
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
