package com.kennyb1201.kbstream.ui.sync

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBSecretField
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.launch

/**
 * Asks for the account password when the app is signed in but this device holds
 * no data key and has no profiles to show (release blocker spec 2026-12-12, the
 * Fire Stick downgrade report).
 *
 * What the field saw: a downgrade wiped the token store, the re-upgrade restored
 * the SESSION (the token-store fix) but not the DEK, and the app opened on an
 * empty screen - `profiles: 0`, `ring=locked` - with no way to fix it except
 * signing out and in again. This dialog IS that way: same password, same
 * [SupabaseSync.unlockRingWithPassword] path the sign-in uses, then one
 * pull/push pass, and the profiles come back.
 *
 * It only appears for the case that cannot explain itself: signed in, ring not
 * unlocked, no profiles. A device with profiles on it never sees it, and "Not
 * now" leaves it until the next launch - it is a prompt, not a lockout.
 */
@Composable
fun SyncRingUnlockPrompt() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val ringState by SyncKeyRing.stateFlow.collectAsStateWithLifecycle()
    val profiles by ProfileManager.profiles.collectAsStateWithLifecycle()

    var dismissed by rememberSaveable { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    val signedIn = authState is SupabaseSync.AuthState.SignedIn
    val needsPassword = signedIn &&
        ringState == SyncKeyRing.State.LOCKED &&
        profiles.isEmpty()
    if (!needsPassword || dismissed) return

    AlertDialog(
        onDismissRequest = { /* Explicit buttons only: this is a decision. */ },
        title = { Text(text = "Restore your profiles", color = KBTextHi) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "This device is signed in, but its copy of the sync key is " +
                        "gone (a reinstall or a downgrade removes it). Your profiles, " +
                        "history and settings are still in your account. Enter the " +
                        "account password to bring them back.",
                    color = KBTextLo
                )
                KBSecretField(
                    value = password,
                    onValueChange = {
                        password = it
                        failed = false
                    },
                    placeholder = "Password",
                    keepFocusOnDone = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                )
                if (failed) {
                    Text(
                        text = "That password did not open the sync key. Nothing was " +
                            "changed on this device or in your account.",
                        color = KBDanger,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            KBButton(
                label = if (busy) "UNLOCKING…" else "UNLOCK AND SYNC",
                enabled = !busy && password.isNotBlank(),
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
                            dismissed = true
                        } else {
                            failed = true
                        }
                    }
                }
            )
        },
        dismissButton = {
            KBButton(
                label = "NOT NOW",
                enabled = !busy,
                onClick = { dismissed = true }
            )
        }
    )
}

/**
 * The same explanation for the OTHER unopenable state: the account's key row is
 * present but this device cannot unwrap it (a password reset, or a row changed
 * elsewhere). A password will not help here, so the line names the way back
 * instead of offering a field that must fail.
 */
@Composable
fun SyncRingReconnectNotice() {
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val ringState by SyncKeyRing.stateFlow.collectAsStateWithLifecycle()
    val profiles by ProfileManager.profiles.collectAsStateWithLifecycle()
    var dismissed by rememberSaveable { mutableStateOf(false) }

    val signedIn = authState is SupabaseSync.AuthState.SignedIn
    if (!signedIn || dismissed) return
    if (ringState != SyncKeyRing.State.NEEDS_RECONNECT || profiles.isNotEmpty()) return

    AlertDialog(
        onDismissRequest = { dismissed = true },
        title = { Text(text = "Sync key could not be opened", color = KBTextHi) },
        text = {
            Text(
                text = "This account's sync key does not open on this device, so " +
                    "profiles and synced settings are not shown. That happens after a " +
                    "password change. Sign out in Settings, then sign in again to set " +
                    "up a new key. Nothing in your account was deleted.",
                color = KBTextLo
            )
        },
        confirmButton = {
            KBButton(label = "OK", onClick = { dismissed = true })
        }
    )
}
