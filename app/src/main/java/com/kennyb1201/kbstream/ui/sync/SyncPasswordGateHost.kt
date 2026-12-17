package com.kennyb1201.kbstream.ui.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBSecretField
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.launch

const val SYNC_PASSWORD_CREATE_TITLE = "SET A SYNC PASSWORD"
const val SYNC_PASSWORD_CREATE_BODY =
    "This password encrypts your synced keys and connected services. Google signs " +
        "you in, but only this password unlocks them. We can't recover it for you."
const val SYNC_PASSWORD_UNLOCK_TITLE = "UNLOCK YOUR KEYS"
const val SYNC_PASSWORD_UNLOCK_BODY =
    "Enter your sync password to unlock your keys on this device. This is not your " +
        "Google password."
const val SYNC_PASSWORD_SKIP_CONSEQUENCE =
    "Sync will work, but your connected services and API keys won't sync to this " +
        "device until you unlock."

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

    AlertDialog(
        onDismissRequest = { /* Explicit buttons only: this is a decision. */ },
        title = {
            Text(
                text = if (creating) {
                    SYNC_PASSWORD_CREATE_TITLE
                } else {
                    SYNC_PASSWORD_UNLOCK_TITLE
                },
                color = KBTextHi
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = if (creating) {
                        SYNC_PASSWORD_CREATE_BODY
                    } else {
                        SYNC_PASSWORD_UNLOCK_BODY
                    },
                    color = KBTextLo
                )
                KBSecretField(
                    value = password,
                    onValueChange = { password = it },
                    placeholder = if (creating) "Sync password (6+)" else "Sync password",
                    keepFocusOnDone = !creating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                )
                if (creating) {
                    KBSecretField(
                        value = confirm,
                        onValueChange = { confirm = it },
                        placeholder = "Confirm sync password",
                        keepFocusOnDone = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    )
                    Text(
                        text = "A short phrase you won't forget beats a short password.",
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Text(
                        text = SYNC_PASSWORD_SKIP_CONSEQUENCE,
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
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KBButton(
                    label = if (busy) {
                        if (creating) "CREATING…" else "UNLOCKING…"
                    } else {
                        if (creating) "SET SYNC PASSWORD" else "UNLOCK AND SYNC"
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
                    label = "NOT NOW",
                    enabled = !busy,
                    onClick = { SupabaseSync.skipPostAuthGate() }
                )
            }
        }
    )
}

/** One-time heuristic notice for a fresh Google-created account. */
@Composable
fun EmptyAccountNoticeHost() {
    val context = LocalContext.current
    val state = SupabaseSync.authState.collectAsStateWithLifecycle().value
    val gate = SupabaseSync.postAuthGate.collectAsStateWithLifecycle().value
    val signedIn = state as? SupabaseSync.AuthState.SignedIn ?: return
    if (gate != null || !signedIn.emptyAccountNotice) return
    AlertDialog(
        onDismissRequest = { SupabaseSync.dismissEmptyAccountNotice() },
        title = { Text(text = "New KBStream account", color = KBTextHi) },
        text = {
            Text(
                text = "This Google account created a new, empty KBStream account. If you " +
                    "meant to use your existing account, sign out and sign in with that " +
                    "email instead.",
                color = KBTextLo
            )
        },
        confirmButton = {
            KBButton(
                label = "OK",
                onClick = { SupabaseSync.dismissEmptyAccountNotice() }
            )
        },
        dismissButton = {
            KBButton(
                label = "SIGN OUT",
                onClick = { SupabaseSync.signOut(context) }
            )
        }
    )
}
