package com.kennyb1201.kbstream.ui.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBSecretField
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.launch

/** Shared post-auth keyring gate for Google, OTP and pairing sign-ins. */
@Composable
fun SyncPasswordGateHost() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gate by SupabaseSync.postAuthGate.collectAsStateWithLifecycle()
    val error by SupabaseSync.postAuthGateError.collectAsStateWithLifecycle()
    val current = gate ?: return
    val creating = current is SupabaseSync.PostAuthGate.CreateSyncPassword

    var password by remember(current) { mutableStateOf("") }
    var confirm by remember(current) { mutableStateOf("") }
    var busy by remember(current) { mutableStateOf(false) }

    if (!LaunchDialogAdmission(LaunchDialogGate.Request.SYNC_PASSWORD_GATE)) return

    SyncDialog(
        title = if (creating) {
            stringResource(R.string.sync_password_create_title)
        } else {
            stringResource(R.string.sync_password_unlock_title)
        },
        onDismissRequest = { /* Explicit buttons only: this is a decision. */ }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = if (creating) {
                    stringResource(R.string.sync_password_create_body)
                } else {
                    stringResource(R.string.sync_password_unlock_body)
                },
                color = KBTextLo
            )
            KBSecretField(
                value = password,
                onValueChange = { password = it },
                placeholder = if (creating) {
                    stringResource(R.string.sync_password_placeholder_new)
                } else {
                    stringResource(R.string.sync_password_placeholder)
                },
                keepFocusOnDone = !creating,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            )
            if (creating) {
                KBSecretField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    placeholder = stringResource(R.string.sync_password_confirm_placeholder),
                    keepFocusOnDone = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
                Text(
                    text = stringResource(R.string.sync_password_phrase_hint),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Text(
                    text = stringResource(R.string.sync_password_skip_consequence),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            error?.let { line ->
                Text(
                    text = line,
                    color = KBDanger,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 10.dp)
            ) {
                KBButton(
                    label = if (busy) {
                        if (creating) {
                            stringResource(R.string.sync_password_creating)
                        } else {
                            stringResource(R.string.sync_password_unlocking)
                        }
                    } else {
                        if (creating) {
                            stringResource(R.string.sync_password_set_button)
                        } else {
                            stringResource(R.string.sync_password_unlock_button)
                        }
                    },
                    enabled = !busy &&
                        password.length >= 6 &&
                        (!creating || password == confirm),
                    onClick = {
                        busy = true
                        scope.launch {
                            if (creating) {
                                SupabaseSync.resolvePostAuthGateCreate(context, password)
                            } else {
                                SupabaseSync.resolvePostAuthGateUnlock(context, password)
                            }
                            busy = false
                        }
                    }
                )
                KBButton(
                    label = stringResource(R.string.sync_password_not_now),
                    enabled = !busy,
                    onClick = { SupabaseSync.skipPostAuthGate() }
                )
            }
        }
    }
}

/** One-time heuristic notice for a fresh Google-created account. */
@Composable
fun EmptyAccountNoticeHost() {
    val context = LocalContext.current
    val state = SupabaseSync.authState.collectAsStateWithLifecycle().value
    val gate = SupabaseSync.postAuthGate.collectAsStateWithLifecycle().value
    val signedIn = state as? SupabaseSync.AuthState.SignedIn ?: return
    if (gate != null || !signedIn.emptyAccountNotice) return
    SyncDialog(
        title = stringResource(R.string.empty_account_notice_title),
        onDismissRequest = { SupabaseSync.dismissEmptyAccountNotice() }
    ) {
        Text(
            text = stringResource(R.string.empty_account_notice_body),
            color = KBTextLo
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 10.dp)
        ) {
            KBButton(
                label = stringResource(R.string.action_ok),
                onClick = { SupabaseSync.dismissEmptyAccountNotice() }
            )
            KBButton(
                label = stringResource(R.string.sync_sign_out),
                onClick = { SupabaseSync.signOut(context) }
            )
        }
    }
}
