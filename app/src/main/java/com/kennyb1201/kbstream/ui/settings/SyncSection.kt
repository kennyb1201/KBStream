package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBSecretField
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.sync.EmailOtpControl
import com.kennyb1201.kbstream.ui.sync.GOOGLE_SIGN_IN_NOTE
import com.kennyb1201.kbstream.ui.sync.TvPairingSignInControl
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * Settings → Sync → Account: Supabase-backed cross-device sign-in.
 *
 * It used to render in the Integrations pane under a "Sync (Beta)" heading the
 * pane above drew. Both moved: the pane above no longer draws a heading for it,
 * and the SYNC pane draws "Account" as its first section (settings reorg §10.1,
 * Q1) - an account belongs beside sync health, not above Profiles.
 *
 * TV input model: the sign-in fields use the app's [KBTextField] (bright
 * text, leanback-keyboard friendly, D-pad up/down between fields) and the
 * actions are [KBCard]-based buttons. The previous material3
 * Button/OutlinedTextField combo was phone-style — its buttons never took
 * D-pad focus here (sign in / create account were unclickable) and the
 * typed text rendered in a dark color on the dark surface.
 */
@Composable
fun SyncSection() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val lastSync by SupabaseSync.lastSyncAtMs.collectAsStateWithLifecycle()
    val syncError by SupabaseSync.syncError.collectAsStateWithLifecycle()

    // Read once for the row below (and stable across the section's
    // recompositions): a kids profile does not get the account controls.
    val kidsProfile = com.kennyb1201.kbstream.data.sync.ProfileManager
        .activeProfile.collectAsStateWithLifecycle().value
        ?.kidsMaxAge != null

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    // Account deletion (release blocker spec 2026-12-11, F6). Its own state so
    // the form survives a sync refresh: the press is deliberate, and losing a
    // half-typed confirmation to an unrelated recomposition would read as
    // "nothing happened".
    var deleteOpen by remember { mutableStateOf(false) }
    var deleteEmail by remember { mutableStateOf("") }
    var deletePassword by remember { mutableStateOf("") }
    var deleteBusy by remember { mutableStateOf(false) }
    var deleteAlsoLocal by remember { mutableStateOf(false) }
    var deleteMessage by remember { mutableStateOf<String?>(null) }
    var deleteFailed by remember { mutableStateOf(false) }
    var linkMessage by remember { mutableStateOf<String?>(null) }
    var linkFailed by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    LaunchedEffect(authState) {
        busy = authState is SupabaseSync.AuthState.SigningIn
    }

    // The pane above this section already draws its "SYNC (BETA)" heading (see
    // SettingsScreen's Integrations pane), so a second heading here stacked two
    // labels on the same section.

    val credentialsValid =
        email.isNotBlank() && password.length >= 6

    // Kept OUTSIDE the signed-in branch: a finished deletion signs this device
    // out, and the sentence that says so must not disappear with the branch
    // that started the flow.
    deleteMessage?.let { line ->
        Text(
            text = line,
            color = if (deleteFailed) KBDanger else KBTextLo,
            modifier = Modifier.padding(bottom = 8.dp)
        )
    }

    when (val state = authState) {
        is SupabaseSync.AuthState.SignedIn -> {
            Text(
                text = "Signed in as " + state.email.ifBlank { "your account" },
                color = KBTextHi
            )
            Text(
                text = if (lastSync > 0L) {
                    "Last sync: " + android.text.format.DateFormat.getTimeFormat(context)
                        .format(lastSync)
                } else {
                    "Syncing…"
                },
                color = KBTextLo
            )
            syncError?.let { err ->
                Text(
                    text = err,
                    color = KBDanger,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 8.dp)
            ) {
                KBButton(
                    label = "SYNC NOW",
                    onClick = { SupabaseSync.syncNow(context) },
                    enabled = !busy
                )
                // m10 (audit): signing the household out of the sync account
                // is not a kids-profile action - it is the account the parent
                // set up, and the press is one tap with no confirmation. Not
                // drawn here; an adult profile still signs out normally.
                if (!kidsProfile) {
                    KBButton(
                        label = "SIGN OUT",
                        onClick = { SupabaseSync.signOut(context) }
                    )
                }
            }

            com.kennyb1201.kbstream.ui.sync.ChangePasswordControl(
                modifier = Modifier.padding(top = 12.dp).fillMaxWidth()
            )

            if (!kidsProfile) {
                Text(
                    text = "SIGN-IN METHODS",
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 14.dp)
                )
                Text(
                    text = "Email + password: " +
                        if (state.hasPassword) "Set" else "Not set",
                    color = KBTextLo,
                    modifier = Modifier.padding(top = 4.dp)
                )
                if (SupabaseSync.isGoogleConfigured()) {
                    Text(
                        text = "Google: " + (state.googleEmail
                            ?: if (state.hasGoogle) "Linked" else "Not linked"),
                        color = KBTextLo,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    if (!state.hasGoogle) {
                        Text(
                            text = "To link Google, open KBStream on your phone: " +
                                "Settings → Sync.",
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    if (state.hasGoogle && state.hasPassword) {
                        KBButton(
                            label = "UNLINK GOOGLE",
                            modifier = Modifier.padding(top = 6.dp),
                            onClick = {
                                linkMessage = null
                                linkFailed = false
                                scope.launch {
                                    val result = SupabaseSync.unlinkGoogle(context)
                                    linkFailed = result.isFailure
                                    linkMessage = result.getOrNull()
                                        ?: result.exceptionOrNull()?.message
                                }
                            }
                        )
                    }
                    linkMessage?.let { line ->
                        Text(
                            text = line,
                            color = if (linkFailed) KBDanger else KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }

            Text(
                text = "Syncs watch history, resume positions, watched status, " +
                    "add-ons, IPTV sources, Trakt session, display settings, and " +
                    "your subtitle style + audio/subtitle language choices. " +
                    "Each device connects Simkl separately. Decoder settings " +
                    "stay per-device.",
                color = KBTextLo,
                modifier = Modifier.padding(top = 6.dp)
            )

            // Deletion, not disconnect: this erases the account and everything
            // synced to it, so it is only offered where signing out is (never
            // on a kids profile), it asks for the password again, and it asks
            // the viewer to type the account email - a remote press cannot do
            // that by accident.
            if (!kidsProfile) {
                Text(
                    text = "Delete account and synced data",
                    color = KBTextHi,
                    modifier = Modifier.padding(top = 14.dp)
                )
                if (!deleteOpen) {
                    KBButton(
                        label = "DELETE ACCOUNT…",
                        danger = true,
                        enabled = !deleteBusy,
                        onClick = {
                            deleteEmail = ""
                            deletePassword = ""
                            deleteMessage = null
                            deleteOpen = true
                        }
                    )
                } else {
                    Text(
                        text = "This deletes the account and every row synced to it " +
                            "(history, settings, profiles, tracker sign-ins, saved keys) " +
                            "on every device. Your other devices sign out. It cannot be undone.",
                        color = KBTextLo,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    KBTextField(
                        value = deleteEmail,
                        onValueChange = { deleteEmail = it },
                        placeholder = "Type ${state.email} to confirm",
                        keyboardType = KeyboardType.Email,
                        keepFocusOnDone = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .settingsTextEntryHold()
                    )
                    KBSecretField(
                        value = deletePassword,
                        onValueChange = { deletePassword = it },
                        placeholder = "Password",
                        keepFocusOnDone = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .settingsTextEntryHold()
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        KBButton(
                            label = if (deleteAlsoLocal) {
                                "ALSO CLEAR THIS DEVICE: ON"
                            } else {
                                "ALSO CLEAR THIS DEVICE: OFF"
                            },
                            enabled = !deleteBusy,
                            onClick = { deleteAlsoLocal = !deleteAlsoLocal }
                        )
                        KBButton(
                            label = if (deleteBusy) "DELETING…" else "DELETE FOREVER",
                            danger = true,
                            enabled = !deleteBusy &&
                                deletePassword.isNotBlank() &&
                                deleteEmail.trim().equals(state.email, ignoreCase = true),
                            onClick = {
                                deleteBusy = true
                                deleteMessage = null
                                deleteFailed = false
                                scope.launch {
                                    when (
                                        val result = SupabaseSync.deleteAccount(
                                            context,
                                            deletePassword,
                                            deleteAlsoLocal
                                        )
                                    ) {
                                        is SupabaseSync.DeleteAccountResult.Deleted -> {
                                            deleteMessage =
                                                "Account deleted. This device is signed out."
                                            deleteFailed = false
                                            deleteOpen = false
                                        }
                                        is SupabaseSync.DeleteAccountResult.Failed -> {
                                            deleteMessage = result.message
                                            deleteFailed = true
                                        }
                                    }
                                    deletePassword = ""
                                    deleteBusy = false
                                }
                            }
                        )
                        KBButton(
                            label = "CANCEL",
                            enabled = !deleteBusy,
                            onClick = {
                                deleteOpen = false
                                deletePassword = ""
                                deleteMessage = null
                            }
                        )
                    }
                }
            }
        }

        else -> {
            if (state is SupabaseSync.AuthState.Error) {
                Text(
                    text = state.message,
                    color = KBDanger
                )
            }

            if (SupabaseSync.isTvPairingConfigured()) {
                TvPairingSignInControl(modifier = Modifier.padding(bottom = 6.dp))
                Text(
                    text = GOOGLE_SIGN_IN_NOTE,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            KBTextField(
                value = email,
                onValueChange = { email = it },
                placeholder = "Email",
                keyboardType = KeyboardType.Email,
                // Modal-style form on a scrolling page: committing a field
                // must not drop focus or the next Down escapes into the
                // page scroll behind the form.
                keepFocusOnDone = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    // A focused credential field is a viewer about to type,
                    // not a room left alone: hold the screensaver's gate.
                    .settingsTextEntryHold()
            )
            // A masked KBSecretField rather than a hand-rolled password box:
            // every API key field in this app is a KBSecretField with a reveal
            // chip, and this - the one field a viewer types a password into with
            // a remote - was the only masked input with no way to check what was
            // entered.
            // keepFocusOnDone carries over: this is a modal-style form on a
            // scrolling page, so committing must not drop focus.
            KBSecretField(
                value = password,
                onValueChange = { password = it },
                placeholder = "Password (6+ characters)",
                keepFocusOnDone = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .settingsTextEntryHold()
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp)
            ) {
                KBButton(
                    label = if (busy) "SIGNING IN…" else "SIGN IN",
                    onClick = { SupabaseSync.signIn(context, email, password) },
                    enabled = !busy && credentialsValid
                )
                KBButton(
                    label = "CREATE ACCOUNT",
                    onClick = { SupabaseSync.signUp(context, email, password) },
                    enabled = !busy && credentialsValid
                )
            }
            com.kennyb1201.kbstream.ui.sync.ForgotPasswordControl(
                email = email,
                modifier = Modifier.padding(top = 10.dp).fillMaxWidth()
            )
            EmailOtpControl(
                email = email,
                modifier = Modifier.padding(top = 10.dp)
            )

            Text(
                text = "One account keeps every device in step. New here? " +
                    "Create an account with any email + password (6+ chars).",
                color = KBTextLo,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}



