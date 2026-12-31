package com.kennyb1201.kbstream.ui.simkl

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
import com.kennyb1201.kbstream.data.simkl.SimklWatchedCounts
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBPageTitle
import com.kennyb1201.kbstream.ui.components.KBQrCode
import com.kennyb1201.kbstream.ui.components.KBReadoutPill
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.mobile.SimklConnectScreenMobile
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.kbPillPanel
import com.kennyb1201.kbstream.ui.theme.KBRust
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid

@Composable
fun SimklConnectScreen(
    modifier: Modifier = Modifier,
    // Just "back": the page carries its own return destination now (Settings'
    // tracker row and onboarding's setup card open it from different places),
    // so a label naming one of them was wrong on the other.
    onBack: () -> Unit,
    vm: SimklViewModel = hiltViewModel()
) {
    // Leaving ends the attempt (spec audit 2026-11-18, Onboarding M1): the
    // ViewModel outlives this page, so without it the poll kept running - and a
    // code approved after the viewer left still connected the profile.
    DisposableEffect(Unit) {
        onDispose { vm.stopPolling() }
    }
    // The phone entry: the same ViewModel, device-code flow, counts and
    // disconnect gate, laid out for touch. One branch; the TV page below is
    // unchanged (see SimklConnectScreenMobile).
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        SimklConnectScreenMobile(
            modifier = modifier,
            onBack = onBack,
            vm = vm
        )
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
    // Raised by DISCONNECT; see the button's own note for what it is protecting.
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    // The pairing row is a focus stop of its own (it is not a button), so it
    // needs to say when it holds the D-pad: without a ring, focus would look lost.
    var pairingFocused by remember { mutableStateOf(false) }
    // A kids profile gets BOTH controls now, and both behind the parent PIN
    // (spec 2026-11-16, kids-profile disconnect/reconnect F1-F3).
    //
    // The old note here claimed DISCONNECT destroyed local history, which is why
    // a kids profile got no button at all. That stopped being true at playback
    // spec C4/D1: `clearAuth()` revokes the V2 grant and drops the tracker
    // session, and local watch data is not part of it. What is left is the rule
    // that always mattered - this is a parent's action - and the app already has
    // the apparatus for that: the same PIN gate the first-time link uses.
    val kidsProfile = com.kennyb1201.kbstream.data.sync.ProfileManager
        .activeProfile.collectAsStateWithLifecycle().value
        ?.kidsMaxAge != null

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
                // The screen's name, through the shared page title (Batch F
                // item 38), accent-colored like Library's: it was a labelLarge
                // caption, so this screen - the one place the app asks the
                // viewer to connect an account - named itself smaller than a
                // rail heading did.
                KBPageTitle(text = stringResource(R.string.simkl_title), color = KBAccentText)

                Text(
                    text = stringResource(R.string.simkl_intro),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )

                if (!uiState.isConfigured) {
                    // Trakt's page has always had this branch; Simkl's missing
                    // client id surfaced only as the code request's thrown error
                    // (trackers I2).
                    SimklStatusPanel(
                        title = stringResource(R.string.simkl_unconfigured_title),
                        message = stringResource(R.string.simkl_unconfigured_body)
                    )
                    // A control for the D-pad: without one this branch is a dead
                    // end with nothing to focus below the panel.
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        KBButton(label = stringResource(R.string.action_back), onClick = onBack)
                    }
                } else if (uiState.requiresParentPin) {
                    // The gate comes BEFORE the connected branch (F1/F2): a kids
                    // profile that is already connected is exactly where RECONNECT
                    // and DISCONNECT live, so the gate has to be able to replace
                    // that branch rather than only the linking one. It used to sit
                    // after it, where it was unreachable from a connected kids
                    // profile.
                    SimklParentPinGate(vm = vm, onBack = onBack, isConnected = uiState.isConnected)
                } else if (uiState.isConnected) {
                    val accountName = uiState.accountName
                    val connectedMessage = if (accountName != null) {
                        stringResource(R.string.simkl_connected_signed_in, accountName)
                    } else {
                        stringResource(R.string.simkl_connected_ready)
                    }
                    SimklStatusPanel(
                        title = stringResource(R.string.simkl_connected_title),
                        message = connectedMessage
                    )

                    uiState.watchedCounts?.let { counts ->
                        SimklWatchedCountsRow(counts = counts)
                    }

                    if (uiState.isLoadingWatching) {
                        SimklStatusLine(stringResource(R.string.simkl_fetching_continue))
                    }

                    uiState.statusMessage?.let { message ->
                        SimklStatusLine(message)
                    }

                    uiState.errorMessage?.let { error ->
                        SimklErrorLine(error)
                    }

                    // The legacy state (spec 2026-11-16, F4): a session minted by
                    // AUTH V1 keeps working until Simkl retires it, and this is
                    // where the viewer is told - and offered the way forward -
                    // without a forced sign-out.
                    if (uiState.isLegacySession) {
                        SimklStatusLine(
                            stringResource(R.string.simkl_legacy_session_notice)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // The app's one button (KBButton), not a hand-rolled
                        // KBCard + titleMedium label: the same "REFRESH" was a
                        // size bigger and a pixel taller here than in every
                        // other panel.
                        KBButton(
                            label = stringResource(R.string.simkl_refresh),
                            onClick = vm::refreshSimklNow
                        )

                        // Legacy only: the same device flow every new sign-in
                        // uses, one button away from where the state is named.
                        // Drawn on a kids profile too (F1) - the ViewModel is
                        // what asks for the parent PIN, so the button and the
                        // gate cannot disagree.
                        if (uiState.isLegacySession) {
                            KBButton(
                                label = stringResource(R.string.action_reconnect),
                                onClick = vm::generateCode
                            )
                        }

                        KBButton(label = stringResource(R.string.action_back), onClick = onBack)

                        // The destructive one carries the danger tint: it was
                        // drawn in the same bright label as REFRESH, so the row
                        // that unlinks the account looked like the row that
                        // refreshes it. It also asks first: unlink drops the
                        // account's tracker state and the app has no revoke to
                        // call (Simkl keeps the grant until the viewer removes
                        // it on simkl.com), so the confirmation is where that is
                        // said. Local watch data is NOT part of it any more
                        // (playback spec C4/D1: disconnect never wipes).
                        // Drawn on a kids profile as well (F2). The PIN, when
                        // that profile needs one, comes first and the
                        // confirmation still comes after it - the Dialog is not
                        // a substitute for the gate.
                        KBButton(
                            label = stringResource(R.string.action_disconnect),
                            danger = true,
                            onClick = {
                                if (kidsProfile) {
                                    vm.requestDisconnect()
                                } else {
                                    showDisconnectConfirm = true
                                }
                            }
                        )
                    }
                } else {
                    // F3: the profile is V2-linked on ANOTHER device and this one
                    // holds no session. Named here, directly above the button
                    // that acts on it - the offer is a line on a screen the
                    // viewer opened, never a popup, and nothing starts by itself.
                    uiState.linkedElsewhereName?.let { name ->
                        SimklStatusLine(stringResource(SimklLinkOfferCopy.LINE, name))
                        SimklStatusLine(stringResource(SimklLinkOfferCopy.EXPLANATION))
                    }

                    SimklStatusPanel(
                        title = stringResource(R.string.simkl_device_link_title),
                        message = stringResource(R.string.simkl_device_link_body)
                    )

                    // Only while linking: the connected branch above has no
                    // address left to open, so it never draws a QR. Side by
                    // side, not stacked: a tall QR above the code pushed the
                    // code below the fold, and a D-pad cannot scroll to it.
                    if (uiState.verificationUrl != null || uiState.userCode != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            // A landing target above the buttons: the view lands
                            // here on Down and brings the code into view even
                            // when the page is scrolled.
                            modifier = Modifier
                                .fillMaxWidth()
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
                                        text = stringResource(R.string.simkl_code_label),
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
                                    // The code's own lifetime, counting down: a
                                    // dead code left on screen was the old flow's
                                    // worst state (spec F1).
                                    uiState.secondsRemaining?.let { left ->
                                        Text(
                                            text = stringResource(
                                                R.string.simkl_expires_in,
                                                "${left / 60}:" +
                                                    "${(left % 60).toString().padStart(2, '0')}"
                                            ),
                                            color = KBTextLo,
                                            style = MaterialTheme.typography.labelMedium,
                                            modifier = Modifier
                                                .padding(top = 8.dp)
                                                .semantics { liveRegion = LiveRegionMode.Polite }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    uiState.statusMessage?.let { message ->
                        SimklStatusLine(message)
                    }

                    uiState.errorMessage?.let { error ->
                        SimklErrorLine(error)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // The stranded-code way out (spec 2026-11-16, F4), and
                        // first in the row: a code that is still valid, and may
                        // already be approved on the web, resumes here.
                        if (uiState.canResumePoll) {
                            KBButton(
                                label = stringResource(R.string.action_retry),
                                onClick = vm::retryPoll
                            )
                        }

                        // The same control either way: when the offer above is
                        // showing, this IS "Connect this device" - one tap, one
                        // code, one approval through the flow that already
                        // exists. No second sign-in path.
                        KBButton(
                            label = when {
                                uiState.isLoading ->
                                    stringResource(R.string.simkl_working)
                                uiState.linkedElsewhereName != null ->
                                    stringResource(SimklLinkOfferCopy.ACTION)
                                else -> stringResource(R.string.action_generate_code)
                            },
                            onClick = vm::generateCode
                        )

                        KBButton(label = stringResource(R.string.action_back), onClick = onBack)
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    // A PIN accepted for DISCONNECT does not disconnect by itself (F2): it hands
    // the approval back here so the confirmation below runs first, exactly as it
    // does for a non-kids profile.
    LaunchedEffect(uiState.approvedParentAction) {
        if (uiState.approvedParentAction == SimklParentAction.DISCONNECT) {
            showDisconnectConfirm = true
            vm.consumeParentApproval()
        }
    }

    if (showDisconnectConfirm) {
        DisconnectConfirmDialog(
            onConfirm = {
                showDisconnectConfirm = false
                vm.disconnect()
            },
            onDismiss = { showDisconnectConfirm = false },
            isLegacySession = uiState.isLegacySession
        )
    }
}

/**
 * A kids profile may not link an account without the parent PIN.
 *
 * The same field the lock veil uses (digits only, four of them), because that is
 * the credential this app already asked parents to set - and the same gate
 * Trakt's page draws, so both trackers state one rule (trackers C1).
 */
@Composable
private fun SimklParentPinGate(
    vm: SimklViewModel,
    onBack: () -> Unit,
    // CANCEL goes back to the CONNECTED page when there is one (F3): the gate
    // replaces that branch now, so leaving the screen would be a bigger step
    // than cancel asks for.
    isConnected: Boolean
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    // One gate, two modes, and the mode is a fact about the DEVICE (F1,
    // 2026-11-17): the field below verifies a PIN this device holds, and the
    // prompt on the right of this branch CREATES the one it does not. The TV had
    // no PIN and used to get the sentence alone - nowhere to enter anything.
    if (uiState.parentPinCreate) {
        SimklParentPinCreateGate(vm = vm, onBack = onBack, isConnected = isConnected)
        return
    }
    var pin by remember { mutableStateOf("") }
    val pinField = remember { FocusRequester() }
    LaunchedEffect(Unit) { landFocusOn(pinField) }

    SimklStatusPanel(
        title = stringResource(R.string.trakt_parent_pin_title),
        // "Changing" rather than "linking": this gate now covers disconnect too
        // (F2), and the old sentence would be a lie in front of that button.
        message = stringResource(R.string.simkl_parent_pin_kids_action)
    )
    KBTextField(
        value = pin,
        onValueChange = {
            pin = it.filter(Char::isDigit).take(4)
            vm.clearPinError()
        },
        placeholder = stringResource(R.string.trakt_pin_placeholder),
        focusRequester = pinField,
        keyboardType = KeyboardType.NumberPassword,
        visualTransformation = PasswordVisualTransformation(),
        keepFocusOnDone = true
    )
    if (uiState.pinError) {
        SimklErrorLine(stringResource(R.string.trakt_wrong_pin))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        KBButton(
            label = stringResource(R.string.simkl_unlock),
            onClick = { vm.submitParentPin(pin) }
        )
        KBButton(label = stringResource(R.string.action_cancel), onClick = {
            vm.cancelParentPin()
            if (!isConnected) onBack()
        })
    }
}

/**
 * The CREATE half of the parent-PIN gate (F1/F2, 2026-11-17).
 *
 * A kids profile on a device with no parent PIN used to be told a parent needs to
 * set one and left with nothing to press - which read as a dead end on the TV,
 * the one surface that had no PIN. Here the PIN is SET, through the shared prompt
 * rules ([com.kennyb1201.kbstream.ui.profiles.parentPinPromptSpec] CREATE and
 * [com.kennyb1201.kbstream.ui.profiles.submitParentPin]): new + confirm, written,
 * then the act that opened the gate runs without asking again.
 *
 * A rejected PIN - short, mismatched, or a write that failed - is shown inline and
 * this prompt stays up, exactly as the profile editors' prompt does. The panel and
 * field are this screen's own visuals (the same ones the VERIFY gate draws); only
 * the rules are shared.
 */
@Composable
private fun SimklParentPinCreateGate(
    vm: SimklViewModel,
    onBack: () -> Unit,
    isConnected: Boolean
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    val newPinField = remember { FocusRequester() }
    val confirmPinField = remember { FocusRequester() }
    LaunchedEffect(Unit) { landFocusOn(newPinField) }

    SimklStatusPanel(
        title = stringResource(R.string.trakt_parent_pin_create_title),
        // F3: the sentence survives as the prompt's REASON, never as the whole of
        // what the screen shows.
        message = stringResource(SimklParentPinCopy.MISSING)
    )
    KBTextField(
        value = newPin,
        onValueChange = {
            newPin = it.filter(Char::isDigit).take(4)
            vm.clearPinError()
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
            vm.clearPinError()
        },
        placeholder = stringResource(R.string.trakt_confirm_pin_placeholder),
        focusRequester = confirmPinField,
        keyboardType = KeyboardType.NumberPassword,
        visualTransformation = PasswordVisualTransformation(),
        keepFocusOnDone = true
    )
    uiState.parentPinMessage?.let { message -> SimklErrorLine(message) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        KBButton(
            label = stringResource(R.string.trakt_set_pin),
            onClick = { vm.submitParentPinCreation(newPin, confirmPin) }
        )
        KBButton(label = stringResource(R.string.action_cancel), onClick = {
            vm.cancelParentPin()
            if (!isConnected) onBack()
        })
    }
}

/**
 * The DISCONNECT gate.
 *
 * Wording names the wipe, not just the unlink, because that is what the button
 * actually does (see SimklViewModel.disconnect). CANCEL takes focus through the
 * app's own verified retry ([landFocusOn]) — the dialog enters the tree this
 * same frame and a fresh FocusRequester answers false until it is attached.
 */
@Composable
private fun DisconnectConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    // Which body sentence to state: a V2 session revokes its own grant, a V1
    // one cannot (see SimklDisconnectCopy).
    isLegacySession: Boolean
) {
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { landFocusOn(cancelFocusRequester) }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(title = stringResource(SimklDisconnectCopy.TITLE_TV)) {
            Text(
                // No local-data consequence any more, because there is none:
                // disconnect unlinks the account and drops its tracker state,
                // and this device's history, resume rows, markers and Continue
                // Watching stay (playback spec C4/D1). The sentence after that
                // is version-specific: V2 revokes its own grant, V1 never could
                // (spec 2026-11-16, phone dialog F3). This panel is wide enough
                // for the naming title, so it keeps it.
                text = stringResource(SimklDisconnectCopy.bodyRes(isLegacySession)),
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
private fun SimklWatchedCountsRow(counts: SimklWatchedCounts) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        SimklWatchedCountTile(
            label = stringResource(R.string.simkl_movies_watched),
            value = counts.movies,
            modifier = Modifier.weight(1f)
        )
        SimklWatchedCountTile(
            label = stringResource(R.string.simkl_series_watched),
            value = counts.series,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SimklWatchedCountTile(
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
private fun SimklStatusPanel(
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

@Composable
private fun SimklStatusLine(message: String) {
    Text(
        text = message,
        color = KBTextLo,
        style = MaterialTheme.typography.bodyMedium
    )
}

@Composable
private fun SimklErrorLine(message: String) {
    Text(
        text = message,
        color = KBRust,
        style = MaterialTheme.typography.bodyMedium
    )
}
