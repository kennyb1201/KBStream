package com.kennyb1201.kbstream.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.trakt.TraktWatchedCounts
import com.kennyb1201.kbstream.ui.components.KBQrCode
import com.kennyb1201.kbstream.ui.components.KBReadoutPill
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.kbPillPanel
import com.kennyb1201.kbstream.ui.theme.KBRust
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme
import com.kennyb1201.kbstream.ui.trakt.TraktViewModel

/**
 * Trakt connect, for a finger.
 *
 * The same activity-scoped [TraktViewModel] as the TV page, so the device-code
 * request, the poll loop, the parent-PIN gate and the disconnect are one
 * implementation with two layouts - not a copy. The only touch-specific parts
 * are the widgets (the touch twins) and the absence of D-pad focus plumbing.
 *
 * DISCONNECT keeps a confirmation even though this one no longer wipes local
 * data: unlinking an account by mis-tap is still worth one question, and the
 * dialog says what is kept.
 */
@Composable
fun TraktConnectScreenMobile(
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    vm: TraktViewModel = hiltViewModel()
) {
    // Leaving ends the attempt (spec audit 2026-11-18, Onboarding M1).
    DisposableEffect(Unit) {
        onDispose { vm.stopPolling() }
    }
    // The phone twin answers Back itself, as the television page does: the
    // shell's global handler stands down for a migrated kind, so a page without
    // this one would let Back finish the app.
    BackHandler(onBack = onBack)
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    var showDisconnectConfirm by remember { mutableStateOf(false) }

    // The store is the truth on entry, exactly as on the TV page: a session
    // saved by an earlier attempt shows as Connected rather than as that
    // attempt's failure.
    LaunchedEffect(Unit) { vm.refreshConnectionState() }

    // Once per entry into the connected state, never per recomposition.
    LaunchedEffect(uiState.isConnected) {
        if (uiState.isConnected) vm.refreshWatchedCounts()
    }

    MobileTheme {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // One back control for the whole page, top-left of the header:
                // the same arrow as every other mobile screen. The per-state
                // word buttons it replaces sat at the bottom of each branch.
                Row(modifier = Modifier.fillMaxWidth()) {
                    MobileBackButton(onBack = onBack)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .kbDialogPlate()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = stringResource(R.string.trakt_connect_title),
                        color = KBAccentText,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold
                    )

                    Text(
                        text = stringResource(R.string.trakt_connect_body),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )

                    when {
                        !uiState.isConfigured -> {
                            TraktStatusPanel(
                                title = stringResource(R.string.trakt_unconfigured_title),
                                message = stringResource(R.string.trakt_unconfigured_body)
                            )
                        }

                        uiState.requiresParentPin -> {
                            TraktParentPinGateMobile(vm = vm, onBack = onBack)
                        }

                        // No parent PIN on the device at all (spec audit
                        // 2026-11-18, Onboarding M4): set it here, then the flow
                        // runs - instead of the sentence that used to be the end
                        // of the road.
                        uiState.parentPinCreate -> {
                            TraktParentPinCreateGateMobile(vm = vm, onBack = onBack)
                        }

                        // D2: linking outranks needsReconnect, identical to TV.
                        uiState.isLinking || !uiState.isConnected -> {
                            TraktStatusPanel(
                                title = stringResource(R.string.trakt_device_link_title),
                                message = stringResource(R.string.trakt_device_link_body)
                            )

                            // Linking only: the connected branch has no URL.
                            // Bigger than the TV panel: this page scrolls by
                            // finger, so height is not the constraint.
                            uiState.verificationUrl?.let { url ->
                                KBQrCode(url = url, size = 200.dp)
                                // A QR is for the OTHER device. On the phone that
                                // is showing it, it is unscannable, so a
                                // phone-first user had to hand-type the address
                                // from a QR they cannot read. One tap opens the
                                // verification page in whatever browser is
                                // installed; the code still has to be typed.
                                val context = LocalContext.current
                                KBButton(
                                    label = stringResource(R.string.trakt_open_verification),
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                            )
                                        }
                                    }
                                )
                            }

                            uiState.userCode?.let { code ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .kbPillPanel()
                                        .padding(horizontal = 18.dp, vertical = 20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = stringResource(R.string.trakt_code_label),
                                        color = KBAccentText,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    KBReadoutPill(
                                        text = code,
                                        color = KBTextHi,
                                        style = MaterialTheme.typography.displaySmall,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                }
                            }

                            uiState.statusMessage?.let { TraktLine(it) }
                            uiState.errorMessage?.let { TraktErrorLine(it) }

                            uiState.expiresInSeconds?.let { seconds ->
                                Text(
                                    text = stringResource(
                                        R.string.simkl_expires_in,
                                        "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
                                    ),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                KBButton(
                                    label = if (uiState.isLoading || uiState.isPolling) {
                                        stringResource(R.string.trakt_working)
                                    } else {
                                        stringResource(R.string.trakt_generate_code)
                                    },
                                    // Disabled only while the code REQUEST is in
                                    // flight; with a live code a re-press re-shows
                                    // it (D3), never silently restarts the flow.
                                    enabled = !uiState.isLoading,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = vm::startConnect
                                )
                                if (uiState.isLoading || uiState.isPolling || uiState.userCode != null) {
                                    KBButton(
                                        label = stringResource(R.string.action_cancel),
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = vm::cancelDeviceFlow
                                    )
                                }
                            }
                        }

                        // Dead grant (spec audit 2026-11-18, Onboarding M2):
                        // before this, a refused session read as "Account
                        // connected" over silently dead scrobbles and totals.
                        uiState.isConnected && uiState.needsReconnect -> {
                            TraktStatusPanel(
                                title = stringResource(R.string.trakt_needs_reconnect_title),
                                message = uiState.statusMessage
                                    ?: stringResource(R.string.trakt_session_refused)
                            )
                            uiState.errorMessage?.let { TraktErrorLine(it) }
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                KBButton(
                                    label = if (uiState.isLoading || uiState.isPolling) {
                                        stringResource(R.string.trakt_working)
                                    } else {
                                        stringResource(R.string.action_reconnect)
                                    },
                                    enabled = !uiState.isLoading && !uiState.isPolling,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = vm::startConnect
                                )
                                KBButton(
                                    label = stringResource(R.string.action_disconnect),
                                    danger = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { showDisconnectConfirm = true }
                                )
                            }
                        }

                        else -> {
                            val accountSlug = uiState.accountSlug
                            val connectedMessage = if (accountSlug != null) {
                                stringResource(R.string.trakt_signed_in_as, accountSlug)
                            } else {
                                stringResource(R.string.trakt_connected_body)
                            }
                            TraktStatusPanel(
                                title = stringResource(R.string.trakt_connected_title),
                                message = connectedMessage
                            )
                            uiState.watchedCounts?.let { counts ->
                                TraktWatchedCountsRow(counts = counts)
                            }

                            uiState.statusMessage?.let { TraktLine(it) }
                            uiState.errorMessage?.let { TraktErrorLine(it) }

                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                // Same REFRESH the TV page and Simkl's phone page
                                // carry: a failed totals read left the row hidden
                                // with no way to ask again (trackers I1).
                                KBButton(
                                    label = if (uiState.isLoadingCounts) {
                                        stringResource(R.string.trakt_refreshing)
                                    } else {
                                        stringResource(R.string.trakt_refresh)
                                    },
                                    enabled = !uiState.isLoadingCounts,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = vm::refreshWatchedCountsNow
                                )
                                KBButton(
                                    label = stringResource(R.string.action_disconnect),
                                    danger = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { showDisconnectConfirm = true }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showDisconnectConfirm) {
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { showDisconnectConfirm = false }
            ) {
                KBDialogPanel(title = stringResource(R.string.trakt_disconnect_title)) {
                    Text(
                        text = stringResource(R.string.trakt_disconnect_body_phone),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        // CANCEL first: on a destructive confirm the safe
                        // choice is the left-hand one, as on Remove add-on.
                        KBButton(
                            label = stringResource(R.string.action_cancel),
                            onClick = { showDisconnectConfirm = false }
                        )
                        KBButton(
                            label = stringResource(R.string.action_disconnect),
                            danger = true,
                            onClick = {
                                showDisconnectConfirm = false
                                vm.disconnect()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TraktParentPinCreateGateMobile(
    vm: TraktViewModel,
    onBack: () -> Unit
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }

    TraktStatusPanel(
        title = stringResource(R.string.trakt_parent_pin_create_title),
        message = stringResource(R.string.trakt_parent_pin_create_body)
    )
    KBTextField(
        value = newPin,
        onValueChange = {
            newPin = it.filter(Char::isDigit).take(4)
            vm.clearError()
        },
        placeholder = stringResource(R.string.trakt_new_pin_placeholder),
        keyboardType = KeyboardType.NumberPassword,
        visualTransformation = PasswordVisualTransformation()
    )
    KBTextField(
        value = confirmPin,
        onValueChange = {
            confirmPin = it.filter(Char::isDigit).take(4)
            vm.clearError()
        },
        placeholder = stringResource(R.string.trakt_confirm_pin_placeholder),
        keyboardType = KeyboardType.NumberPassword,
        visualTransformation = PasswordVisualTransformation()
    )
    uiState.parentPinMessage?.let { TraktErrorLine(it) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        KBButton(
            label = stringResource(R.string.trakt_set_pin),
            modifier = Modifier.fillMaxWidth(),
            onClick = { vm.submitParentPinCreation(newPin, confirmPin) }
        )
        KBButton(
            label = stringResource(R.string.action_cancel),
            modifier = Modifier.fillMaxWidth(),
            onClick = onBack
        )
    }
}

@Composable
private fun TraktParentPinGateMobile(
    vm: TraktViewModel,
    onBack: () -> Unit
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    var pin by remember { mutableStateOf("") }

    TraktStatusPanel(
        title = stringResource(R.string.trakt_parent_pin_title),
        message = stringResource(R.string.trakt_parent_pin_body)
    )
    KBTextField(
        value = pin,
        onValueChange = {
            pin = it.filter(Char::isDigit).take(4)
            vm.clearError()
        },
        placeholder = stringResource(R.string.trakt_pin_placeholder),
        keyboardType = KeyboardType.NumberPassword,
        visualTransformation = PasswordVisualTransformation()
    )
    if (uiState.pinError) {
        TraktErrorLine(stringResource(R.string.trakt_wrong_pin))
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        KBButton(
            label = stringResource(R.string.trakt_unlock),
            modifier = Modifier.fillMaxWidth(),
            onClick = { vm.submitParentPin(pin) }
        )
        KBButton(
            label = stringResource(R.string.action_cancel),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                vm.cancelParentPin()
                onBack()
            }
        )
    }
}

@Composable
private fun TraktStatusPanel(
    title: String,
    message: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .kbPillPanel()
            .padding(16.dp)
    ) {
        Text(
            text = title.uppercase(),
            color = KBTextHi,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = message,
            color = KBTextLo,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

/** Simkl's two tiles in the same shape; Trakt's own noun is SHOWS. */
@Composable
private fun TraktWatchedCountsRow(counts: TraktWatchedCounts) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        TraktWatchedCountTile(
            label = stringResource(R.string.trakt_movies_watched),
            value = counts.movies,
            modifier = Modifier.weight(1f)
        )
        TraktWatchedCountTile(
            label = stringResource(R.string.trakt_shows_watched),
            value = counts.shows,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TraktWatchedCountTile(
    label: String,
    value: Int,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .kbPillPanel()
            .padding(horizontal = 14.dp, vertical = 14.dp)
    ) {
        Text(
            text = value.toString(),
            color = KBAccentText,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Text(
            text = label,
            color = KBTextLo,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun TraktLine(message: String) {
    Text(
        text = message,
        color = KBTextLo,
        style = MaterialTheme.typography.bodyMedium
    )
}

@Composable
private fun TraktErrorLine(message: String) {
    Text(
        text = message,
        color = KBRust,
        style = MaterialTheme.typography.bodyMedium
    )
}
