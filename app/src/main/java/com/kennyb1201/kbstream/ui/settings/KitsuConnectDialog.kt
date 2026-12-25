package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.kitsu.KitsuConnectionState
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.launch

/**
 * Kitsu's connect (spec 2026-11-13 phase 2, F2).
 *
 * Kitsu's connect is the resource-owner password grant: an email and a password,
 * exchanged once for a token. That is what makes it the one tracker whose connect
 * works identically on a TV and a phone - there is no browser to open, no
 * redirect to catch and no QR code to scan, only text fields a D-pad can drive.
 *
 * THE PASSWORD IS TYPED ONCE AND NEVER STORED. It lives in this dialog's own
 * state until CONNECT is pressed, is handed to [onConnect], and is dropped with
 * the dialog; nothing here logs it, saves it or writes it to a file. What
 * survives the connect is the token, in the encrypted per-profile store - so the
 * account reaches the viewer's other devices through sync without the password
 * ever leaving this screen.
 *
 * The public-username row is still here, because the phase-1 read needs no
 * account at all and a viewer who only wants their public list keeps it.
 */
@Composable
internal fun KitsuConnectDialog(
    state: KitsuConnectionState,
    currentUsername: String?,
    /**
     * The connected account's name, when one resolved (spec 2026-11-14, F1).
     * The dialog says WHICH account for the same reason the row does; null
     * keeps today's copy, because a failed identity read must never block the
     * connect or invent a name.
     */
    viewerName: String? = null,
    /**
     * True on the phone, whose plate, buttons and fields are all the touch twins
     * (see [AnimeDialogPanel]).
     */
    phone: Boolean = false,
    onDismiss: () -> Unit,
    onConnect: suspend (email: String, password: String) -> String?,
    onDisconnect: () -> Unit,
    onSaveUsername: (String?) -> Unit
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var username by remember { mutableStateOf(currentUsername.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    val kidsGate = rememberSettingsKidsGate()

    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val connectFocusRequester = remember { FocusRequester() }
    // TV landing focus (Trackers G3): D-pad starts on CONNECT, like the TV
    // AniList dialog; touch leaves focus to the tap.
    LaunchedEffect(Unit) {
        if (!phone && state == KitsuConnectionState.Disconnected) {
            runCatching { connectFocusRequester.requestFocus() }
        }
    }

    SettingsKidsGateHost(kidsGate)
    if (confirmDisconnect) {
        TrackerDisconnectConfirmDialog(
            phone = phone,
            trackerName = "Kitsu",
            onDismiss = { confirmDisconnect = false },
            onConfirm = {
                keyboard?.hide()
                onDisconnect()
                onDismiss()
            }
        )
        return
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        AnimeDialogPanel(phone = phone, title = stringResource(R.string.kitsu_title)) {
            val connectedAs = viewerName?.trim()?.takeIf { it.isNotEmpty() }
            val dialogCopy = when {
                state == KitsuConnectionState.Connected && connectedAs != null ->
                    stringResource(
                        R.string.kitsu_dialog_connected_with_viewer,
                        state.label,
                        connectedAs
                    )
                state == KitsuConnectionState.Connected ->
                    stringResource(R.string.kitsu_dialog_connected, state.label)
                else ->
                    stringResource(R.string.kitsu_dialog_disconnected, state.label)
            }
            Text(
                text = dialogCopy,
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )

            if (state != KitsuConnectionState.Connected) {
                Spacer(modifier = Modifier.height(10.dp))
                AnimeDialogField(
                    phone = phone,
                    value = email,
                    onValueChange = { entered -> email = entered },
                    placeholder = stringResource(R.string.kitsu_email_placeholder),
                    modifier = Modifier.fillMaxWidth(),
                    keyboardType = KeyboardType.Email
                )
                Spacer(modifier = Modifier.height(8.dp))
                AnimeDialogField(
                    phone = phone,
                    value = password,
                    onValueChange = { entered -> password = entered },
                    placeholder = stringResource(R.string.kitsu_password_placeholder),
                    modifier = Modifier.fillMaxWidth(),
                    keyboardType = KeyboardType.Password,
                    // The password is never drawn on the screen it is typed on.
                    visualTransformation = PasswordVisualTransformation()
                )
            }

            error?.let { message ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelMedium
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state == KitsuConnectionState.Connected) {
                    AnimeDialogButton(
                        phone = phone,
                        onClick = {
                            keyboard?.hide()
                            kidsGate.gate("trackers.disconnect") { confirmDisconnect = true }
                        }
                    ) {
                        Text(
                            text = stringResource(R.string.action_disconnect),
                            color = KBTextHi,
                            style = MaterialTheme.typography.labelLarge,
                            // Never wraps: a label that fits today can starve on
                            // a narrower display (spec 2026-11-14).
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                    // F8: the token is revoked at Kitsu best-effort. When that
                    // request does not land, the grant outlives the press - and
                    // this is where the viewer reads that, not after.
                    Text(
                        text = stringResource(com.kennyb1201.kbstream.data.trackers.TrackerDisconnectCopy.KITSU),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                } else {
                    AnimeDialogButton(
                        phone = phone,
                        onClick = {
                            if (busy) return@AnimeDialogButton
                            val typedEmail = email.trim()
                            if (typedEmail.isEmpty() || password.isEmpty()) {
                                error = kbResources.getString(R.string.kitsu_missing_credentials)
                                return@AnimeDialogButton
                            }
                            keyboard?.hide()
                            busy = true
                            error = null
                            scope.launch {
                                // The password goes straight into the exchange's
                                // frame; it is not copied anywhere that outlives it.
                                val failure = onConnect(typedEmail, password)
                                password = ""
                                busy = false
                                if (failure == null) {
                                    onDismiss()
                                } else {
                                    error = failure
                                }
                            }
                        },
                        // TV only: the D-pad lands on CONNECT. Touch needs no
                        // requester - a tap focuses its own target.
                        focusRequester = connectFocusRequester
                    ) {
                        Text(
                            text = if (busy) {
                                stringResource(R.string.action_connecting)
                            } else {
                                stringResource(R.string.action_connect)
                            },
                            color = KBTextHi,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                AnimeDialogButton(phone = phone, onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.kitsu_public_profile_note),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
            Spacer(modifier = Modifier.height(6.dp))
            AnimeDialogField(
                phone = phone,
                value = username,
                onValueChange = { entered -> username = entered },
                placeholder = stringResource(R.string.kitsu_username_placeholder),
                modifier = Modifier.fillMaxWidth(),
                onDone = {
                    keyboard?.hide()
                    onSaveUsername(username.trim().takeIf { it.isNotEmpty() })
                }
            )
            Spacer(modifier = Modifier.height(8.dp))
            // The row measures its own labels and stacks when both cannot fit:
            // the weighted version clipped SAVE USERNAME's last E (spec
            // 2026-11-14, amendment 3b). See AnimeUsernameActions.
            AnimeUsernameActions(
                phone = phone,
                onSave = {
                    keyboard?.hide()
                    onSaveUsername(username.trim().takeIf { it.isNotEmpty() })
                },
                onClear = {
                    keyboard?.hide()
                    username = ""
                    onSaveUsername(null)
                }
            )
        }
    }
}
