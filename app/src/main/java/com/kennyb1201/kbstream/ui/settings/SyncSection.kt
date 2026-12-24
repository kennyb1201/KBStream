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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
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
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val lastSync by SupabaseSync.lastSyncAtMs.collectAsStateWithLifecycle()
    val syncError by SupabaseSync.syncError.collectAsStateWithLifecycle()

    // Read once for the row below (and stable across the section's
    // recompositions): a kids profile does not get the account controls.
    val activeProfile = com.kennyb1201.kbstream.data.sync.ProfileManager
        .activeProfile.collectAsStateWithLifecycle().value
    val kidsProfile = activeProfile?.kidsMaxAge != null

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    // B5: sign-out asks first, and the armed confirmation dies on profile switch.
    var confirmSignOut by remember(activeProfile?.id) { mutableStateOf(false) }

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
        // B3: a password never survives sign-in, sign-out or a profile switch.
        if (authState is SupabaseSync.AuthState.SignedIn) password = ""
    }
    LaunchedEffect(activeProfile?.id) {
        password = ""
        confirmSignOut = false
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
            val accountLabel = if (state.email.isBlank()) {
                stringResource(R.string.sync_your_account)
            } else {
                state.email
            }
            Text(
                text = stringResource(R.string.sync_signed_in_as, accountLabel),
                color = KBTextHi,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val lastSyncLine = if (lastSync > 0L) {
                stringResource(
                    R.string.sync_last_sync,
                    android.text.format.DateFormat.getTimeFormat(context).format(lastSync)
                )
            } else {
                stringResource(R.string.sync_syncing)
            }
            Text(
                text = lastSyncLine,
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
                    label = stringResource(R.string.sync_now),
                    onClick = { SupabaseSync.syncNow(context) },
                    enabled = !busy
                )
                // m10 (audit): signing the household out of the sync account
                // is not a kids-profile action - it is the account the parent
                // set up, and the press is one tap with no confirmation. Not
                // drawn here; an adult profile still signs out normally.
                if (!kidsProfile) {
                    KBButton(
                        label = stringResource(R.string.sync_sign_out),
                        onClick = {
                            if (confirmSignOut) {
                                password = ""
                                confirmSignOut = false
                                SupabaseSync.signOut(context)
                            } else {
                                confirmSignOut = true
                            }
                        }
                    )
                    if (confirmSignOut) {
                        KBButton(
                            label = stringResource(R.string.action_cancel),
                            onClick = { confirmSignOut = false }
                        )
                    }
                }
            }

            com.kennyb1201.kbstream.ui.sync.ChangePasswordControl(
                modifier = Modifier.padding(top = 12.dp).fillMaxWidth(),
                // Inline on the scrolling TV pane: D-pad focus crosses these
                // fields silently; OK starts editing and opens the keyboard.
                openKeyboardOnFocus = false
            )

            if (!kidsProfile) {
                com.kennyb1201.kbstream.ui.sync.SyncKeyRingSettingsRow(
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .fillMaxWidth()
                        .searchAnchor(SettingsSearchIndex.entryFor("sync.keys-ring")),
                    openKeyboardOnFocus = false
                )
                Text(
                    text = stringResource(R.string.sync_sign_in_methods),
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 14.dp)
                )
                val passwordMethodLabel = if (state.hasPassword) {
                    stringResource(R.string.sync_set)
                } else {
                    stringResource(R.string.sync_not_set)
                }
                Text(
                    text = stringResource(R.string.sync_email_password_line, passwordMethodLabel),
                    color = KBTextLo,
                    modifier = Modifier.padding(top = 4.dp)
                )
                if (SupabaseSync.isGoogleConfigured()) {
                    val googleMethodLabel = state.googleEmail
                        ?: if (state.hasGoogle) {
                            stringResource(R.string.sync_linked)
                        } else {
                            stringResource(R.string.sync_not_linked)
                        }
                    Text(
                        text = stringResource(R.string.sync_google_line, googleMethodLabel),
                        color = KBTextLo,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    if (!state.hasGoogle) {
                        Text(
                            text = stringResource(R.string.sync_link_google_note),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    if (state.hasGoogle && state.hasPassword) {
                        KBButton(
                            label = stringResource(R.string.sync_unlink_google),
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
                text = stringResource(R.string.sync_scope_note),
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
                    text = stringResource(R.string.sync_delete_account_title),
                    color = KBTextHi,
                    modifier = Modifier.padding(top = 14.dp)
                )
                if (!deleteOpen) {
                    KBButton(
                        label = stringResource(R.string.sync_delete_account_button),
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
                        text = stringResource(R.string.sync_delete_account_warning),
                        color = KBTextLo,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    KBTextField(
                        value = deleteEmail,
                        onValueChange = { deleteEmail = it },
                        placeholder = stringResource(
                            R.string.sync_confirm_email_placeholder,
                            state.email
                        ),
                        keyboardType = KeyboardType.Email,
                        keepFocusOnDone = true,
                        openKeyboardOnFocus = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .settingsTextEntryHold()
                    )
                    KBSecretField(
                        value = deletePassword,
                        onValueChange = { deletePassword = it },
                        placeholder = stringResource(R.string.password_placeholder),
                        keepFocusOnDone = true,
                        openKeyboardOnFocus = false,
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
                                stringResource(R.string.sync_delete_also_local_on)
                            } else {
                                stringResource(R.string.sync_delete_also_local_off)
                            },
                            enabled = !deleteBusy,
                            onClick = { deleteAlsoLocal = !deleteAlsoLocal }
                        )
                        KBButton(
                            label = if (deleteBusy) {
                                stringResource(R.string.sync_deleting)
                            } else {
                                stringResource(R.string.sync_delete_forever)
                            },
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
                                                kbResources.getString(R.string.sync_account_deleted)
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
                            label = stringResource(R.string.action_cancel),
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
                placeholder = stringResource(R.string.email_placeholder),
                keyboardType = KeyboardType.Email,
                // Modal-style form on a scrolling page: committing a field
                // must not drop focus or the next Down escapes into the
                // page scroll behind the form.
                keepFocusOnDone = true,
                // Inline sign-in field on the scrolling pane: focus is
                // silent, OK starts editing and opens the keyboard.
                openKeyboardOnFocus = false,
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
                placeholder = stringResource(R.string.sync_password_hint),
                keepFocusOnDone = true,
                openKeyboardOnFocus = false,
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
                    label = if (busy) {
                        stringResource(R.string.sync_signing_in)
                    } else {
                        stringResource(R.string.sync_sign_in)
                    },
                    onClick = { SupabaseSync.signIn(context, email, password) },
                    enabled = !busy && credentialsValid
                )
                KBButton(
                    label = stringResource(R.string.sync_create_account),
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
                text = stringResource(R.string.sync_account_footer),
                color = KBTextLo,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}



