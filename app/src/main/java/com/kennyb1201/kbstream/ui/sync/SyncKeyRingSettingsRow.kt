package com.kennyb1201.kbstream.ui.sync

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBSecretField
import com.kennyb1201.kbstream.ui.settings.SettingsSearchIndex
import com.kennyb1201.kbstream.ui.settings.settingsTextEntryHold
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import kotlinx.coroutines.launch

/**
 * The Settings → Sync ring row (spec 2026-12-21, Batch D).
 *
 * Adult signed-in surfaces only; the callers keep the same kids-profile gate as
 * Sign out. UNLOCKED is a quiet status line, LOCKED offers the password field
 * and UNLOCK AND SYNC (existing SupabaseSync path, no sign-out), and
 * NEEDS_RECONNECT routes to the existing start-fresh dialog.
 */
@Composable
fun SyncKeyRingSettingsRow(
    modifier: Modifier = Modifier,
    openKeyboardOnFocus: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ringState by SyncKeyRing.stateFlow.collectAsStateWithLifecycle()
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var reconnectOpen by remember { mutableStateOf(false) }
    var restoreFocusAfterReconnect by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val buttonFocus = remember { FocusRequester() }

    // Returning from the reconnect dialog puts focus back on the row's button.
    LaunchedEffect(reconnectOpen) {
        if (!reconnectOpen && restoreFocusAfterReconnect) {
            restoreFocusAfterReconnect = false
            runCatching { buttonFocus.requestFocus() }
        }
    }

    val status = when (ringState) {
        SyncKeyRing.State.UNLOCKED -> stringResource(R.string.sync_keys_unlocked_status)
        SyncKeyRing.State.LOCKED -> stringResource(R.string.sync_keys_locked_status)
        SyncKeyRing.State.NEEDS_RECONNECT -> stringResource(R.string.sync_keys_reconnect_status)
    }
    val searchEntry = SettingsSearchIndex.entryFor("sync.keys-ring")
    val anchored = if (searchEntry != null) {
        modifier.bringIntoViewRequester(searchEntry.anchor)
    } else {
        modifier
    }
    val unlockLabel = if (busy) {
        stringResource(R.string.sync_password_unlocking)
    } else {
        stringResource(R.string.sync_password_unlock_button)
    }

    Column(modifier = anchored.fillMaxWidth().animateContentSize()) {
        Text(
            text = status,
            color = KBTextHi,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = status }
        )
        when (ringState) {
            SyncKeyRing.State.LOCKED -> {
                KBSecretField(
                    value = password,
                    onValueChange = {
                        password = it
                        failed = false
                    },
                    placeholder = stringResource(R.string.sync_password_placeholder),
                    focusRequester = fieldFocus,
                    keepFocusOnDone = true,
                    openKeyboardOnFocus = openKeyboardOnFocus,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .focusProperties { down = buttonFocus }
                        .settingsTextEntryHold()
                )
                KBButton(
                    label = unlockLabel,
                    enabled = !busy && password.isNotBlank(),
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .focusRequester(buttonFocus)
                        .focusProperties { up = fieldFocus }
                        .semantics { contentDescription = unlockLabel },
                    onClick = {
                        busy = true
                        failed = false
                        scope.launch {
                            val opened = runCatching {
                                SupabaseSync.unlockRingWithPassword(context, password)
                            }.getOrDefault(false)
                            busy = false
                            if (opened) {
                                password = ""
                                failed = false
                            } else {
                                failed = true
                            }
                        }
                    }
                )
                if (failed) {
                    Text(
                        text = stringResource(R.string.sync_ring_unlock_failed),
                        color = KBDanger,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
            SyncKeyRing.State.NEEDS_RECONNECT -> {
                KBButton(
                    label = stringResource(R.string.sync_ring_start_fresh),
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .focusRequester(buttonFocus),
                    onClick = {
                        restoreFocusAfterReconnect = true
                        reconnectOpen = true
                    }
                )
                if (reconnectOpen) {
                    SyncRingReconnectDialog(onDismiss = { reconnectOpen = false })
                }
            }
            SyncKeyRing.State.UNLOCKED -> Unit
        }
    }
}
