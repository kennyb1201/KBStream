package com.kennyb1201.kbstream.ui.trakt

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.trakt.TraktWatchedCounts
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBPageTitle
import com.kennyb1201.kbstream.ui.components.KBQrCode
import com.kennyb1201.kbstream.ui.components.KBReadoutPill
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.mobile.TraktConnectScreenMobile
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.kbPillPanel
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid

/**
 * The Trakt connect page.
 *
 * Deliberately the same shape as the Simkl page beside it: a code the viewer
 * types on another device, a status line, and one destructive action at the
 * bottom. The differences are all Trakt's flow - a real expiry it has to report,
 * a "still waiting" state that is normal rather than an error, and a parent PIN
 * before a kids profile may link an account.
 *
 * Disconnect here is NOT Simkl's. It unlinks the account and leaves every local
 * resume position, watched marker and badge exactly where it was; the confirm
 * dialog says so instead of warning about a wipe that no longer happens.
 */
@Composable
fun TraktConnectScreen(
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    vm: TraktViewModel = hiltViewModel()
) {
    // Leaving ends the attempt (spec audit 2026-11-18, Onboarding M1): stopPolling
    // existed but nothing on the way out called it.
    DisposableEffect(Unit) {
        onDispose { vm.stopPolling() }
    }
    // The phone entry: same ViewModel and flow, laid out for touch.
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        TraktConnectScreenMobile(modifier = modifier, onBack = onBack, vm = vm)
        return
    }

    // The destination's own Back (spec: navcompose, F1). The shell's global
    // handler stands down for a migrated kind, so this is what answers the
    // press - and it lands on returnTo, the same place the header button goes.
    // It sits inside the composable, after the host has registered its pop
    // callback, so the dispatcher's LIFO order still gives it the press.
    BackHandler(onBack = onBack)

    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    // The pairing row is a focus stop of its own (it is not a button), so it
    // needs to say when it holds the D-pad: without a ring, focus would look lost.
    var pairingFocused by remember { mutableStateOf(false) }
    val pairingFocusRequester = remember { FocusRequester() }
    val reconnectFocusRequester = remember { FocusRequester() }

    // D5: focus lands on the code row when it arrives, and returns to
    // RECONNECT when linking ends in failure or cancel.
    LaunchedEffect(uiState.userCode) {
        if (uiState.userCode != null) landFocusOn(pairingFocusRequester)
    }
    LaunchedEffect(uiState.isLinking, uiState.isConnected, uiState.needsReconnect) {
        if (!uiState.isLinking && uiState.isConnected && uiState.needsReconnect) {
            landFocusOn(reconnectFocusRequester)
        }
    }

    // The store is the truth on entry: a session saved by an earlier attempt
    // (even one that died right after saving) shows as Connected, not as that
    // attempt's failure.
    LaunchedEffect(Unit) { vm.refreshConnectionState() }

    // Once per entry into the connected state - a recomposition must not spend
    // another pair of watched reads, and a screen opened already connected still
    // asks for its tiles. Failure just leaves watchedCounts null (row hidden).
    LaunchedEffect(uiState.isConnected) {
        if (uiState.isConnected) vm.refreshWatchedCounts()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(KBVoid)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            KBSurface.copy(alpha = 0.92f),
                            KBVoid.copy(alpha = 0.98f),
                            KBVoid
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
                    // Directional search stays on this page instead of drifting
                    // into the nav rail, so Down walks the content and scrolls
                    // it, rather than needing Right to get there first.
                    .focusGroup()
                    .kbDialogPlate()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                KBPageTitle(text = stringResource(R.string.trakt_connect_title), color = KBAccentText)

                Text(
                    text = stringResource(R.string.trakt_connect_body),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )

                if (!uiState.isConfigured) {
                    TraktStatusPanel(
                        title = stringResource(R.string.trakt_unconfigured_title),
                        message = stringResource(R.string.trakt_unconfigured_body)
                    )
                    // The branch had no control at all, so on a D-pad the page
                    // was a dead end with nothing to focus below the panel.
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        KBButton(label = stringResource(R.string.action_back), onClick = onBack)
                    }
                } else if (uiState.requiresParentPin) {
                    TraktParentPinGate(vm = vm, onBack = onBack)
                } else if (uiState.parentPinCreate) {
                    TraktParentPinCreateGate(vm = vm, onBack = onBack)
                } else if (uiState.isLinking || !uiState.isConnected) {
                    TraktStatusPanel(
                        title = stringResource(R.string.trakt_device_link_title),
                        message = stringResource(R.string.trakt_device_link_body)
                    )

                    // Only while linking: the connected state above never draws
                    // a code for an address there is nothing left to enter on.
                    // Side by side, not stacked: a tall QR above the code pushed
                    // the code below the fold, and a D-pad cannot scroll to it.
                    if (uiState.verificationUrl != null || uiState.userCode != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            // A landing target above the buttons: focus lands
                            // here when the code arrives and returns to
                            // RECONNECT when linking ends.
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(pairingFocusRequester)
                                .focusable()
                                .onFocusChanged { pairingFocused = it.isFocused }
                                .background(
                                    if (pairingFocused) {
                                        KBAccent.copy(alpha = 0.08f)
                                    } else {
                                        Color.Transparent
                                    },
                                    KBShapeCard
                                )
                                .border(
                                    1.dp,
                                    if (pairingFocused) {
                                        KBAccent.copy(alpha = 0.55f)
                                    } else {
                                        Color.Transparent
                                    },
                                    KBShapeCard
                                )
                        ) {
                            uiState.verificationUrl?.let { url ->
                                KBQrCode(url = url, size = 140.dp)
                            }

                            uiState.userCode?.let { code ->
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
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
                        }
                    }

                    uiState.statusMessage?.let { TraktStatusLine(it) }
                    uiState.errorMessage?.let { TraktErrorLine(it) }

                    uiState.expiresInSeconds?.let { seconds ->
                        Text(
                            text = stringResource(R.string.simkl_expires_in, "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"),
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        KBButton(
                            label = if (uiState.isLoading || uiState.isPolling) {
                                stringResource(R.string.trakt_working)
                            } else {
                                stringResource(R.string.trakt_generate_code)
                            },
                            enabled = !uiState.isLoading,
                            onClick = vm::startConnect
                        )
                        if (uiState.isLoading || uiState.isPolling || uiState.userCode != null) {
                            KBButton(
                                label = stringResource(R.string.action_cancel),
                                onClick = vm::cancelDeviceFlow
                            )
                        }
                        KBButton(label = stringResource(R.string.action_back), onClick = onBack)
                    }
                } else if (uiState.isConnected && uiState.needsReconnect) {
                    // The dead-grant state every other tracker has and Trakt did
                    // not (spec audit 2026-11-18, Onboarding M2): a refused
                    // session used to read as "Account connected" with silently
                    // dead scrobbles, ratings and totals.
                    TraktStatusPanel(
                        title = stringResource(R.string.trakt_needs_reconnect_title),
                        message = uiState.statusMessage
                            ?: stringResource(R.string.trakt_session_refused)
                    )
                    uiState.errorMessage?.let { TraktErrorLine(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        KBButton(
                            label = if (uiState.isLoading || uiState.isPolling) {
                                stringResource(R.string.trakt_working)
                            } else {
                                stringResource(R.string.action_reconnect)
                            },
                            enabled = !uiState.isLoading && !uiState.isPolling,
                            modifier = Modifier.focusRequester(reconnectFocusRequester),
                            onClick = vm::startConnect
                        )
                        KBButton(
                            label = stringResource(R.string.action_disconnect),
                            danger = true
                        ) {
                            showDisconnectConfirm = true
                        }
                        KBButton(label = stringResource(R.string.action_back), onClick = onBack)
                    }
                } else {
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

                    uiState.statusMessage?.let { TraktStatusLine(it) }
                    uiState.errorMessage?.let { TraktErrorLine(it) }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Simkl's connected branch has always had this; Trakt's
                        // had no way to re-ask for the totals after a read that
                        // failed (the row just stays hidden), so the only retry
                        // was leaving the page and coming back (trackers I1).
                        KBButton(
                            label = if (uiState.isLoadingCounts) {
                                stringResource(R.string.trakt_refreshing)
                            } else {
                                stringResource(R.string.trakt_refresh)
                            },
                            enabled = !uiState.isLoadingCounts,
                            onClick = vm::refreshWatchedCountsNow
                        )
                        KBButton(
                            label = stringResource(R.string.action_disconnect),
                            danger = true
                        ) {
                            showDisconnectConfirm = true
                        }
                        KBButton(label = stringResource(R.string.action_back), onClick = onBack)
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    if (showDisconnectConfirm) {
        TraktDisconnectConfirmDialog(
            onConfirm = {
                showDisconnectConfirm = false
                vm.disconnect()
            },
            onDismiss = { showDisconnectConfirm = false }
        )
    }
}

/**
 * A kids profile may not link an account without the parent PIN.
 *
 * The same field the lock veil uses (digits only, four of them), because that is
 * the credential this app already asked parents to set.
 */
/**
 * The CREATE half of the parent-PIN gate (spec audit 2026-11-18, Onboarding M4).
 *
 * A kids profile on a device with no parent PIN was told a parent needs to set
 * one, and the page offered only UNLOCK - a button that needs the credential it
 * is asking for. The PIN is SET here through the same shared rules the profile
 * editors and the Simkl gate use ([com.kennyb1201.kbstream.ui.profiles.parentPinPromptSpec]
 * CREATE and [com.kennyb1201.kbstream.ui.profiles.submitParentPinPrompt]): new +
 * confirm, written, then the device flow the gate was blocking starts without
 * asking again. A rejected PIN is shown inline and this prompt stays up.
 */
@Composable
private fun TraktParentPinCreateGate(
    vm: TraktViewModel,
    onBack: () -> Unit
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    val newPinField = remember { FocusRequester() }
    val confirmPinField = remember { FocusRequester() }
    LaunchedEffect(Unit) { landFocusOn(newPinField) }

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
        focusRequester = newPinField,
        keyboardType = KeyboardType.NumberPassword,
        visualTransformation = PasswordVisualTransformation(),
        keepFocusOnDone = true
    )
    KBTextField(
        value = confirmPin,
        onValueChange = {
            confirmPin = it.filter(Char::isDigit).take(4)
            vm.clearError()
        },
        placeholder = stringResource(R.string.trakt_confirm_pin_placeholder),
        focusRequester = confirmPinField,
        keyboardType = KeyboardType.NumberPassword,
        visualTransformation = PasswordVisualTransformation(),
        keepFocusOnDone = true
    )
    uiState.parentPinMessage?.let { TraktErrorLine(it) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        KBButton(
            label = stringResource(R.string.trakt_set_pin),
            onClick = { vm.submitParentPinCreation(newPin, confirmPin) }
        )
        KBButton(label = stringResource(R.string.action_cancel), onClick = onBack)
    }
}

@Composable
private fun TraktParentPinGate(
    vm: TraktViewModel,
    onBack: () -> Unit
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    var pin by remember { mutableStateOf("") }
    val pinField = remember { FocusRequester() }
    LaunchedEffect(Unit) { landFocusOn(pinField) }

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
        focusRequester = pinField,
        keyboardType = KeyboardType.NumberPassword,
        visualTransformation = PasswordVisualTransformation(),
        keepFocusOnDone = true
    )
    if (uiState.pinError) {
        TraktErrorLine(stringResource(R.string.trakt_wrong_pin))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        KBButton(
            label = stringResource(R.string.trakt_unlock),
            onClick = { vm.submitParentPin(pin) }
        )
        KBButton(label = stringResource(R.string.action_cancel), onClick = {
            vm.cancelParentPin()
            onBack()
        })
    }
}

@Composable
private fun TraktDisconnectConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { landFocusOn(cancelFocusRequester) }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(title = stringResource(R.string.trakt_disconnect_title)) {
            Text(
                text = stringResource(R.string.trakt_disconnect_body_tv),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = stringResource(R.string.trackers_disconnect_rating_scope),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 8.dp)
            ) {
                KBButton(
                    label = stringResource(R.string.action_disconnect),
                    danger = true,
                    onClick = onConfirm
                )
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    modifier = Modifier.focusRequester(cancelFocusRequester),
                    onClick = onDismiss
                )
            }
        }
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

/**
 * The two tiles Simkl's screen already had, in the same shape.
 *
 * Trakt calls them SHOWS, not SERIES, because that is the noun its own API and
 * site use. Display-only: Home and the badges read the watched snapshot.
 */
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
private fun TraktStatusLine(message: String) {
    Text(
        text = message,
        color = KBTextLo,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

@Composable
private fun TraktErrorLine(message: String) {
    Text(
        text = message,
        color = com.kennyb1201.kbstream.ui.theme.KBDanger,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}
