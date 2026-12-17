package com.kennyb1201.kbstream.ui.sync

import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
import com.kennyb1201.kbstream.data.sync.secret.SyncSecretTrace
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBSecretField
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Whether one of the two ring dialogs may draw right now (2026-12-13, F1+F2).
 *
 * Pure, so the decision is a test rather than a reading of a composable. Two
 * separate facts feed it, and both come from field reports:
 *
 *  - [restoreSettled] is F1. A process starts with the ring in LOCKED and only
 *    learns otherwise when the local key restores, so a prompt drawn before that
 *    answered is a prompt drawn for a device that is not locked. The phone report
 *    is exactly that: "the sync password dialog keeps showing up in the
 *    background on phone behind the update dialog even after entering pw".
 *  - [launchDialogHeld] is F2. The update popup and these two dialogs are
 *    separate windows, and nothing ordered them, so the password prompt drew
 *    under the update dialog. The update goes first (it is what the viewer saw
 *    first), the password waits for it to go.
 *
 * The genuinely locked device is untouched by both: once a restore answers with
 * no key, `ringState` is LOCKED and [restoreSettled] is true, which is the case
 * this prompt was built for (the 2026-12-12 Fire Stick downgrade).
 */
internal object SyncRingDialogRules {

    /** The password prompt's condition, whole. */
    fun shouldPromptUnlock(
        signedIn: Boolean,
        restoreSettled: Boolean,
        ringState: SyncKeyRing.State,
        profileCount: Int,
        skippedLocked: Int,
        dismissed: Boolean,
        launchDialogHeld: Boolean,
        postAuthGateActive: Boolean = false,
        postAuthSkipped: Boolean = false
    ): Boolean =
        signedIn &&
            restoreSettled &&
            !launchDialogHeld &&
            !postAuthGateActive &&
            !postAuthSkipped &&
            !dismissed &&
            ringState == SyncKeyRing.State.LOCKED &&
            (profileCount == 0 || skippedLocked > 0)

    /** The reconnect notice's condition, whole. It offers no password. */
    fun shouldShowReconnect(
        signedIn: Boolean,
        restoreSettled: Boolean,
        ringState: SyncKeyRing.State,
        dismissed: Boolean,
        launchDialogHeld: Boolean,
        postAuthGateActive: Boolean = false,
        postAuthSkipped: Boolean = false
    ): Boolean =
        signedIn &&
            restoreSettled &&
            !launchDialogHeld &&
            !postAuthGateActive &&
            !postAuthSkipped &&
            !dismissed &&
            ringState == SyncKeyRing.State.NEEDS_RECONNECT
}

/**
 * The launch window's one-dialog rule (2026-12-13, F2).
 *
 * The kids time lock already taught the shell that two windows must not answer
 * the same launch (see the `timeLocked` gate in MainActivity): a Dialog is its own
 * window, so nothing inside the app can cover it. [UpdateAvailablePopup] holds
 * this while it shows a phase, and both ring dialogs read it and stand down. When
 * the update dialog goes - Later, Hide, or install complete - the flag clears and
 * the password prompt may draw if its own condition still holds.
 *
 * Deliberately not a general dialog framework: two dialogs answer one launch and
 * one of them is older.
 */
internal object LaunchDialogGate {

    private val _updateDialogShowing = MutableStateFlow(false)

    /** True while the update popup is drawing a phase of its own. */
    val updateDialogShowing: StateFlow<Boolean> = _updateDialogShowing.asStateFlow()

    /** Called from the update popup's composition: it is showing, or it is gone. */
    fun noteUpdateDialog(showing: Boolean) {
        _updateDialogShowing.value = showing
    }
}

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
 * It first appeared for the case that cannot explain itself (no profiles at all).
 * The 2026-12-13 field report added the other half: Dad's profile was on the Fire
 * Stick, but the tracker keys saved on the other devices never arrived, because a
 * locked ring cannot open the account's SECRET rows - and nothing on screen said
 * why. So the prompt also fires when the pull skipped SECRET rows for want of a
 * key ([SyncSecretTrace.skippedLockedFlow]). A device that holds its own data key
 * is UNLOCKED and never sees it, a device whose account has nothing secret never
 * sees it either, and "Not now" leaves it until the next launch - it is a prompt,
 * not a lockout.
 */
@Composable
fun SyncRingUnlockPrompt() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val ringState by SyncKeyRing.stateFlow.collectAsStateWithLifecycle()
    val restoreSettled by SyncKeyRing.restoreSettledFlow.collectAsStateWithLifecycle()
    val profiles by ProfileManager.profiles.collectAsStateWithLifecycle()
    val skippedLocked by SyncSecretTrace.skippedLockedFlow.collectAsStateWithLifecycle()
    val launchDialogHeld by LaunchDialogGate.updateDialogShowing.collectAsStateWithLifecycle()
    val postAuthGateActive by SupabaseSync.postAuthGate.collectAsStateWithLifecycle()
    val postAuthSkipped by SupabaseSync.postAuthSkipped.collectAsStateWithLifecycle()

    var dismissed by rememberSaveable { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    val signedIn = authState is SupabaseSync.AuthState.SignedIn
    // F-locked (2026-12-13): two cases, one cause. An empty profile list is the
    // old one; a device that HAS profiles but skipped the account's SECRET rows
    // because it holds no key is the field report this widens for. A device with
    // nothing secret in the account sees neither, so it is not nagged.
    //
    // F1 and F2 (2026-12-13) are in the rule, not here: no prompt until a restore
    // has answered, and none while the update dialog holds the launch window.
    val needsPassword =
        SyncRingDialogRules.shouldPromptUnlock(
            signedIn = signedIn,
            restoreSettled = restoreSettled,
            ringState = ringState,
            profileCount = profiles.size,
            skippedLocked = skippedLocked,
            dismissed = dismissed,
            launchDialogHeld = launchDialogHeld,
            postAuthGateActive = postAuthGateActive != null,
            postAuthSkipped = postAuthSkipped
        )
    if (!needsPassword) return

    AlertDialog(
        onDismissRequest = { /* Explicit buttons only: this is a decision. */ },
        title = { Text(text = "Restore your keys", color = KBTextHi) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "This device is signed in, but its copy of the sync key is " +
                        "gone (a reinstall or a downgrade removes it). Your profiles, " +
                        "history and settings are still in your account, and the " +
                        "tracker keys you saved on your other devices cannot open " +
                        "here without it. Enter the account password to bring them back.",
                    color = KBTextLo
                )
                val signedInState = authState as? SupabaseSync.AuthState.SignedIn
                if (signedInState != null && signedInState.method == "google") {
                    Text(
                        text = "This is your sync password, not your Google password.",
                        color = KBTextLo,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val ringState by SyncKeyRing.stateFlow.collectAsStateWithLifecycle()
    val restoreSettled by SyncKeyRing.restoreSettledFlow.collectAsStateWithLifecycle()
    val launchDialogHeld by LaunchDialogGate.updateDialogShowing.collectAsStateWithLifecycle()
    val postAuthGateActive by SupabaseSync.postAuthGate.collectAsStateWithLifecycle()
    val postAuthSkipped by SupabaseSync.postAuthSkipped.collectAsStateWithLifecycle()
    var dismissed by rememberSaveable { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirmStart by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    val signedIn = authState is SupabaseSync.AuthState.SignedIn
    // Same two gates as the prompt above: a restore must have answered, and the
    // update dialog owns the launch window while it is up (F2).
    val showing =
        SyncRingDialogRules.shouldShowReconnect(
            signedIn = signedIn,
            restoreSettled = restoreSettled,
            ringState = ringState,
            dismissed = dismissed,
            launchDialogHeld = launchDialogHeld,
            postAuthGateActive = postAuthGateActive != null,
            postAuthSkipped = postAuthSkipped
        )
    if (!showing) return

    AlertDialog(
        onDismissRequest = { if (!busy) dismissed = true },
        title = { Text(text = "Sync key could not be opened", color = KBTextHi) },
        text = {
            Column {
                Text(
                    text = "Your synced keys and sign-ins were locked with your old " +
                        "password and can't be recovered. Start fresh? This device's " +
                        "current sign-ins and keys will be re-saved under your new " +
                        "password; other devices will need to sign in again.",
                    color = KBTextLo
                )
                if (confirmStart) {
                    KBSecretField(
                        value = password,
                        onValueChange = { password = it; failed = false },
                        placeholder = "New password",
                        keepFocusOnDone = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                    )
                    Text(
                        text = "This abandons the old encrypted data in your account. " +
                            "Nothing is started without your final press below.",
                        color = KBDanger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                if (failed) {
                    Text(
                        text = "Could not start fresh. Check your connection and try again.",
                        color = KBDanger,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            if (!confirmStart) {
                KBButton(
                    label = "START FRESH…",
                    onClick = { confirmStart = true }
                )
            } else {
                KBButton(
                    label = if (busy) "STARTING…" else "START FRESH NOW",
                    enabled = !busy && password.length >= 6,
                    onClick = {
                        busy = true
                        failed = false
                        scope.launch {
                            runCatching {
                                SupabaseSync.startFreshSecretKeyRing(context, password)
                            }
                            busy = false
                            password = ""
                            dismissed = true
                        }
                    }
                )
            }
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
