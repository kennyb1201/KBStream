package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.library.TasteRatingSubmission
import com.kennyb1201.kbstream.data.library.TasteRatingTracker
import com.kennyb1201.kbstream.data.mal.MalAuth
import com.kennyb1201.kbstream.data.mal.MalConnectionState
import com.kennyb1201.kbstream.data.mal.MalLinks
import com.kennyb1201.kbstream.data.mal.MalStartOutcome
import com.kennyb1201.kbstream.ui.components.KBQrCode
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * MyAnimeList's Settings row copy, and the one dialog behind it
 * (spec 2026-11-13, MAL row F1).
 *
 * The row's three states are the ones [MalConfig]'s doc already promised, and
 * they are deliberately three different sentences: a build with no client id
 * says so (Connect can do nothing, and nothing in Settings can fix it), a
 * disconnected profile is offered the connect, and a session MAL refused (401)
 * says it needs a reconnect instead of looking finished. "connected as <name>" is
 * the integration rows' display rule; the name comes from MAL's own `/users/@me`
 * read, cached per profile, so the row never invents a second profile source.
 *
 * THE FLOW IS THE LANDED ONE. `MalLinks.openAuthorize` runs `MalAuth.beginConnect`
 * (PKCE verifier stored before the URL exists) and opens MAL's authorize page;
 * MAL returns to `kbstream://oauth/mal`, which `MainActivity` already exchanges.
 * On a TV there is no usable browser for that round trip, so the dialog shows
 * `MalLinks.startLink()` as a QR instead: scanning it opens KBStream on the phone,
 * the phone runs the connect, and the session reaches the TV through the
 * profile's already-enrolled `KEY_MAL_AUTH`.
 *
 * NO CLIENT ID AND NO SECRET IS EVER TYPED HERE. MAL issues no secret to an
 * android client, and the app's client id is a build value.
 */
@Composable
internal fun MalConnectDialog(
    state: MalConnectionState,
    viewerName: String?,
    phone: Boolean,
    onDismiss: () -> Unit,
    onDisconnect: () -> Unit
) {
    val context = LocalContext.current
    // A phone with nothing to open https (rare, but possible on a stripped
    // build) falls back to the QR rather than a button that does nothing.
    var browserUnavailable by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    val kidsGate = rememberSettingsKidsGate()

    SettingsKidsGateHost(kidsGate)
    if (confirmDisconnect) {
        TrackerDisconnectConfirmDialog(
            phone = phone,
            trackerName = "MyAnimeList",
            onDismiss = { confirmDisconnect = false },
            onConfirm = {
                MalAuth.disconnect(context)
                // A queued MAL write must not fire into whatever grant a
                // later re-link produces (spec 2026-11-29, F4); the other
                // legs' entries are untouched.
                TasteRatingSubmission.onTrackerDisconnected(
                    context,
                    TasteRatingTracker.MAL
                )
                onDisconnect()
                onDismiss()
            }
        )
        return
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        AnimeDialogPanel(phone = phone, title = stringResource(R.string.mal_title)) {
            Text(
                text = malDialogCopy(state, viewerName),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )

            val canConnect = state == MalConnectionState.Disconnected ||
                state == MalConnectionState.NeedsReconnect

            if (canConnect && phone) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (browserUnavailable) {
                        stringResource(R.string.mal_no_browser)
                    } else {
                        stringResource(R.string.mal_phone_approve)
                    },
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelMedium
                )
            }

            if (canConnect && (!phone || browserUnavailable)) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    KBQrCode(url = MalLinks.startLink())
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.mal_qr_caption),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall
                    )
                    // spec 2026-11-14, F2a: the one thing this device cannot see.
                    // A phone build without the app id opens from the scan and can
                    // do nothing, and the viewer would read that as the QR being
                    // broken.
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.mal_qr_phone_needs_app_id),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (canConnect && phone && !browserUnavailable) {
                    AnimeDialogButton(
                        phone = phone,
                        onClick = {
                            // The flow starts HERE: the verifier is stored before
                            // the URL is handed to the browser, so a redirect into
                            // a fresh process still has what the exchange needs.
                            browserUnavailable =
                                MalLinks.openAuthorize(context) == MalStartOutcome.NoBrowser
                        }
                    ) {
                        Text(
                            text = if (state == MalConnectionState.NeedsReconnect) {
                                stringResource(R.string.action_reconnect)
                            } else {
                                stringResource(R.string.action_connect)
                            },
                            color = KBTextHi,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                }
                if (state == MalConnectionState.Connected ||
                    state == MalConnectionState.NeedsReconnect
                ) {
                    AnimeDialogButton(
                        phone = phone,
                        onClick = {
                            kidsGate.gate("trackers.disconnect") { confirmDisconnect = true }
                        }
                    ) {
                        Text(
                            text = stringResource(R.string.action_disconnect),
                            color = KBTextHi,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                    // What the press cannot do (F8): MAL has no revocation
                    // endpoint, so the grant outlives the disconnect. Said
                    // BEFORE the press, where it can still change the choice.
                    Text(
                        text = stringResource(com.kennyb1201.kbstream.data.trackers.TrackerDisconnectCopy.MAL),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                AnimeDialogButton(phone = phone, onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.action_close),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

/** The row's label, per the integration rows' "connected as" rule. */
@Composable
internal fun malRowLabel(state: MalConnectionState, viewerName: String?): String {
    val name = viewerName?.trim().orEmpty()
    return when (state) {
        MalConnectionState.NotConfigured -> stringResource(R.string.mal_label_not_configured)
        MalConnectionState.NeedsReconnect -> stringResource(R.string.mal_label_needs_reconnect)
        MalConnectionState.Connected ->
            if (name.isEmpty()) {
                stringResource(R.string.mal_label_connected)
            } else {
                stringResource(R.string.mal_label_connected_as, name)
            }
        MalConnectionState.Disconnected -> stringResource(R.string.mal_title)
    }
}

/**
 * The row's description.
 *
 * The disconnected sentence is the spec's own: the row has to say what MAL feeds
 * and what it writes back, because that is the whole reason to connect. The
 * connected sentence says whose account it is and that disconnecting is local
 * history-safe; the not-configured sentence is the build problem, which no
 * setting can fix.
 */
@Composable
internal fun malRowDescription(state: MalConnectionState, viewerName: String?): String =
    when (state) {
        MalConnectionState.NotConfigured -> stringResource(R.string.mal_row_not_configured)
        MalConnectionState.NeedsReconnect -> stringResource(R.string.mal_row_needs_reconnect)
        MalConnectionState.Connected -> {
            val suffix = viewerName?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { " ($it)" } ?: ""
            stringResource(R.string.mal_row_connected, suffix)
        }
        MalConnectionState.Disconnected -> stringResource(R.string.mal_row_disconnected)
    }

/** The dialog's opening sentence - the row's state, spelled out for the flow. */
@Composable
internal fun malDialogCopy(state: MalConnectionState, viewerName: String?): String =
    when (state) {
        MalConnectionState.NotConfigured -> stringResource(R.string.mal_dialog_not_configured)
        MalConnectionState.NeedsReconnect -> stringResource(R.string.mal_dialog_needs_reconnect)
        MalConnectionState.Connected -> {
            val name = viewerName?.trim()?.takeIf { it.isNotEmpty() }
            if (name != null) {
                stringResource(R.string.mal_dialog_connected_with_viewer, name)
            } else {
                stringResource(R.string.mal_dialog_connected)
            }
        }
        MalConnectionState.Disconnected -> stringResource(R.string.mal_dialog_disconnected)
    }
