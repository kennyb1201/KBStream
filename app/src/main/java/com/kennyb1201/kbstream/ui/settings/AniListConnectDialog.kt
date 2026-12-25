package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.anime.AniListAuth
import com.kennyb1201.kbstream.data.anime.AniListConnectionState
import com.kennyb1201.kbstream.data.anime.AniListLinks
import com.kennyb1201.kbstream.ui.components.KBQrCode
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.launch

/**
 * AniList's connect (spec 2026-11-13 phase 2, F1; the code grant by spec
 * 2026-11-14, F3).
 *
 * THE FLOW IS A BROWSER ROUND TRIP THAT COMES BACK ON ITS OWN. A phone opens
 * AniList's authorize page, the viewer approves KBStream, and AniList redirects
 * to `kbstream://oauth/anilist` - `MainActivity` captures the code and exchanges
 * it, so the ordinary path pastes nothing (S1). The TV cannot do that, so it
 * prints the same URL and a QR of it: the PHONE approves, the phone exchanges,
 * and the session reaches the TV through the profile's `anilist_auth` sync (S2).
 *
 * THE FIELD IS A FALLBACK, not the flow. If the browser cannot hand the code
 * back, the viewer pastes the code (or the whole redirect URL) and the same
 * exchange runs from here (S3). A TOKEN pasted here is refused with its own
 * sentence: the old implicit-grant flow handed tokens out, and AniList removed
 * that grant, so a token is a stale instruction rather than a code.
 *
 * THE SECRET IS THE BUILD'S, never typed. It rides the exchange POST only; this
 * dialog never sees it, logs it or says it. A build without one says so and
 * offers no button that could not work.
 *
 * The public-username row stays, because the phase-1 read needs no account at
 * all and a viewer who only wants their public list keeps it.
 */
@Composable
internal fun AniListConnectDialog(
    state: AniListConnectionState,
    authorizeUrl: String?,
    currentUsername: String?,
    /**
     * True on the phone, whose plate, buttons and fields are all the touch twins
     * (see [AnimeDialogPanel]).
     */
    phone: Boolean = false,
    /**
     * An app id with no secret beside it (spec 2026-11-14, F1): the connect cannot
     * run, and saying "no app id" would be a lie about a different problem.
     */
    missingClientSecret: Boolean = false,
    onDismiss: () -> Unit,
    onConnect: suspend (token: String) -> String?,
    /**
     * TV ONLY: one pull, so a session the PHONE approved shows up here without
     * waiting for the periodic round (field report 2026-12-12: "on TV, Authorize
     * opens the KBStream phone app instead of completing on TV" - the phone
     * catching `kbstream://oauth/anilist` is how that flow works, and this device
     * only learns about it on a sync).
     */
    onCheckPhone: (suspend () -> Unit)? = null,
    onDisconnect: () -> Unit,
    onSaveUsername: (String?) -> Unit
) {
    var token by remember { mutableStateOf("") }
    var username by remember { mutableStateOf(currentUsername.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // TV only: the state of the "CHECK FOR APPROVAL" press, kept apart from
    // [error] because it is news, not a failure.
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    val kidsGate = rememberSettingsKidsGate()

    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val notApprovedMessage = stringResource(R.string.anilist_not_approved)
    val emptyPhoneMessage = stringResource(R.string.anilist_empty_error_phone)
    val emptyTvMessage = stringResource(R.string.anilist_empty_error_tv)
    // A phone with nothing that handles https (rare, but possible on a stripped
    // build) falls back to the link and QR rather than a button that does nothing.
    var browserUnavailable by remember { mutableStateOf(false) }

    SettingsKidsGateHost(kidsGate)
    if (confirmDisconnect) {
        TrackerDisconnectConfirmDialog(
            phone = phone,
            trackerName = "AniList",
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
        AnimeDialogPanel(phone = phone, title = stringResource(R.string.anilist_title)) {
            val dialogCopy = if (state == AniListConnectionState.Connected) {
                stringResource(R.string.anilist_dialog_connected, state.label)
            } else {
                stringResource(R.string.anilist_dialog_disconnected, state.label)
            }
            Text(
                text = dialogCopy,
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )

            if (state != AniListConnectionState.Connected) {
                Spacer(modifier = Modifier.height(10.dp))
                when {
                    authorizeUrl == null && missingClientSecret -> Text(
                        text = stringResource(R.string.anilist_no_backend),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelMedium
                    )
                    authorizeUrl == null -> Text(
                        text = stringResource(R.string.anilist_no_app_id),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelMedium
                    )
                    else -> {
                        // The code and the link are the same URL. Typing it with a
                        // remote was the only way in before, and it is a long URL
                        // that carries a client id - a phone camera is that step
                        // without the keyboard, and the QR panel prints the URL
                        // itself as well.
                        //
                        // TV ONLY. On the phone CONNECT opens the authorize page in
                        // the browser, so a code there would be scanned by the very
                        // device holding it.
                        if (phone) {
                            Text(
                                text = if (browserUnavailable) {
                                    stringResource(R.string.anilist_phone_no_browser)
                                } else {
                                    stringResource(R.string.anilist_phone_approve)
                                },
                                color = KBTextHi,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        if (!phone || browserUnavailable) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // The phone MUST have KBStream on it (spec audit
                                // 2026-11-18, Onboarding L3). The callback is
                                // `kbstream://oauth/anilist`, so on a phone without
                                // the app the browser fails at the last hop and the
                                // TV said nothing about why - the MAL dialog already
                                // names its requirement, this one did not.
                                Text(
                                    text = stringResource(
                                        R.string.anilist_tv_steps,
                                        authorizeUrl
                                    ),
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                if (!phone) {
                                    KBQrCode(url = authorizeUrl)
                                }
                            }
                        }
                        if (!phone && onCheckPhone != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AnimeDialogButton(
                                    phone = phone,
                                    onClick = {
                                        if (checking) return@AnimeDialogButton
                                        checking = true
                                        status = null
                                        scope.launch {
                                            onCheckPhone()
                                            checking = false
                                            if (AniListAuth.connectionState(context) ==
                                                AniListConnectionState.Connected
                                            ) {
                                                onDismiss()
                                            } else {
                                                status = notApprovedMessage
                                            }
                                        }
                                    }
                                ) {
                                    Text(
                                        text = if (checking) {
                                            stringResource(R.string.anilist_checking)
                                        } else {
                                            stringResource(R.string.anilist_check_for_approval)
                                        },
                                        color = KBTextHi,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.anilist_tv_pull_note),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            status?.let { line ->
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = line,
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        // The fallback, not the flow: only needed when the browser
                        // could not hand the code back to this device.
                        AnimeDialogField(
                            phone = phone,
                            value = token,
                            onValueChange = { entered -> token = entered },
                            placeholder = stringResource(R.string.anilist_code_placeholder),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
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
                if (state == AniListConnectionState.Connected) {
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
                            // A label that fits on Kenny's phone today can still
                            // starve on a narrower one; wrapping a button's own
                            // word is never the right answer (spec 2026-11-14).
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                    // F8: AniList cannot cancel a token, and it lives about a
                    // year. The press disconnects KBStream; the grant needs the
                    // provider's own page, so that page is named here.
                    Text(
                        text = stringResource(com.kennyb1201.kbstream.data.trackers.TrackerDisconnectCopy.ANILIST),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                } else if (authorizeUrl != null) {
                    AnimeDialogButton(
                        phone = phone,
                        onClick = {
                            if (busy) return@AnimeDialogButton
                            // THE PHONE STARTS THE FLOW IN THE BROWSER (S1): the
                            // state is stored, AniList's page opens, and the code
                            // comes back to the app on its own. The typed field is
                            // the fallback, so an empty one here is not an error.
                            if (phone && !browserUnavailable && token.isBlank()) {
                                keyboard?.hide()
                                error = null
                                if (!AniListLinks.openAuthorize(context)) {
                                    browserUnavailable = true
                                }
                                return@AnimeDialogButton
                            }
                            val pasted = token.trim()
                            if (pasted.isEmpty()) {
                                error = if (phone) {
                                    emptyPhoneMessage
                                } else {
                                    emptyTvMessage
                                }
                                return@AnimeDialogButton
                            }
                            keyboard?.hide()
                            busy = true
                            error = null
                            scope.launch {
                                val failure = onConnect(pasted)
                                // The pasted value does not outlive this attempt,
                                // win or lose.
                                token = ""
                                busy = false
                                if (failure == null) {
                                    onDismiss()
                                } else {
                                    error = failure
                                }
                            }
                        }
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
                text = stringResource(R.string.anilist_public_profile_note),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
            )
            Spacer(modifier = Modifier.height(6.dp))
            AnimeDialogField(
                phone = phone,
                value = username,
                onValueChange = { entered -> username = entered },
                placeholder = stringResource(R.string.anilist_username_placeholder),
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
