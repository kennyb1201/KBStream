package com.kennyb1201.kbstream.ui.mobile

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.bingecat.BingeCatConfig
import com.kennyb1201.kbstream.data.bingecat.BingeCatProfile
import com.kennyb1201.kbstream.data.bingecat.bingecatActivationUrlForQr
import com.kennyb1201.kbstream.ui.bingecat.BingeCatUiState
import com.kennyb1201.kbstream.ui.bingecat.BingeCatViewModel
import com.kennyb1201.kbstream.ui.components.KBBadgePill
import com.kennyb1201.kbstream.ui.components.KBQrCode
import com.kennyb1201.kbstream.ui.components.KBReadoutPill
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.settings.SettingsKidsGateHost
import com.kennyb1201.kbstream.ui.settings.rememberSettingsKidsGate
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.kbPillPanel
import com.kennyb1201.kbstream.ui.theme.KBRust
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme

/**
 * BingeCat connect, for a finger.
 *
 * The same activity-scoped [BingeCatViewModel] as the TV page, so the device
 * flow, the poll, the mapping step and the disconnect are one implementation
 * with two layouts - not a copy. The TV page's buttons are cards that answer
 * the D-pad, which is why this twin exists at all: on a phone that page took
 * no press, so the connection could not be made from it (see
 * [com.kennyb1201.kbstream.ui.bingecat.BingeCatConnectScreen]).
 *
 * Two things are touch-specific rather than merely re-laid-out:
 *
 *  - **The QR is not the way in.** A code shown on THIS screen cannot be
 *    scanned with the same phone, so the approval page opens in the browser
 *    instead (the URL already carries the code - see [bingecatApprovalUrl]),
 *    exactly as Trakt's phone page does.
 *  - **DISCONNECT asks first.** Unlinking an account by mis-tap is worth one
 *    question even though local data is untouched, and the dialog says what is
 *    kept.
 */
@Composable
fun BingeCatConnectScreenMobile(
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onBrowsePublicLists: () -> Unit = {},
    vm: BingeCatViewModel = hiltViewModel()
) {
    // Leaving ends the attempt (spec audit 2026-11-18, Onboarding M1).
    DisposableEffect(Unit) {
        onDispose { vm.stopPolling() }
    }
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    // Re-mapping is deliberate: the picker only appears once CHANGE PROFILE asks
    // for it, and never replaces a working mapping silently.
    var showPicker by remember { mutableStateOf(false) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    val kidsGate = rememberSettingsKidsGate()

    // The store is the truth on entry, as on the TV page: a session saved by an
    // earlier attempt shows as connected rather than as that attempt's failure.
    LaunchedEffect(Unit) { vm.refreshConnectionState() }

    LaunchedEffect(showPicker) {
        if (showPicker) vm.loadProfiles()
    }

    // A session can arrive from the account with no mapping beside it. That
    // state draws the picker, so the picker has to be FETCHED too - drawn over
    // loaded profiles it read "BingeCat has no profiles" and left the step
    // looking like a dead end (spec F2).
    LaunchedEffect(uiState.isConnected, uiState.isMapped) {
        if (uiState.isConnected && !uiState.isMapped) vm.loadProfiles()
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
                // the same arrow as every other mobile screen.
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
                        text = stringResource(R.string.bingecat_title),
                        color = KBAccentText,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold
                    )

                    // Both write directions are disclosed, because the grant
                    // carries both: what KBStream sends is what the viewer is
                    // approving.
                    Text(
                        text = stringResource(R.string.bingecat_info_phone),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )

                    when {
                        !uiState.isConfigured -> {
                            BingeCatPanelMobile(
                                title = stringResource(R.string.bingecat_unconfigured_title),
                                message = stringResource(R.string.bingecat_unconfigured_body)
                            )
                        }

                        uiState.isLinking || uiState.userCode != null -> {
                            BingeCatLinkingMobile(uiState = uiState)
                            uiState.errorMessage?.let { BingeCatErrorMobile(it) }
                            KBButton(
                                label = stringResource(R.string.action_cancel),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = vm::cancelCode
                            )
                        }

                        uiState.isConnected && uiState.isMapped -> {
                            if (uiState.needsReapproval) {
                                // A grant issued under fewer scopes than KBStream
                                // now asks for cannot write, and no retry changes
                                // that: the fix is a fresh approval (the mapping
                                // and cached rows survive it).
                                BingeCatPanelMobile(
                                    title = stringResource(R.string.bingecat_reapproval_title),
                                    message = stringResource(
                                        R.string.bingecat_reapproval_body_phone
                                    )
                                )
                            } else {
                                val mappedProfileName = uiState.mappedProfileName
                                val connectedMessage = if (mappedProfileName != null) {
                                    stringResource(
                                        R.string.bingecat_connected_profile,
                                        mappedProfileName
                                    )
                                } else {
                                    stringResource(R.string.bingecat_connected_mapped)
                                }
                                BingeCatPanelMobile(
                                    title = stringResource(R.string.bingecat_connected_title),
                                    message = connectedMessage
                                )
                            }
                            uiState.statusMessage?.let { BingeCatLineMobile(it) }
                            uiState.errorMessage?.let { BingeCatErrorMobile(it) }

                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (uiState.needsReapproval) {
                                    KBButton(
                                        label = if (uiState.isRequestingCode) {
                                            stringResource(R.string.action_requesting)
                                        } else {
                                            stringResource(R.string.action_reconnect)
                                        },
                                        enabled = !uiState.isRequestingCode,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = vm::requestCode
                                    )
                                }
                                KBButton(
                                    label = stringResource(R.string.bingecat_change_profile),
                                    modifier = Modifier.fillMaxWidth(),
                                    // Reopening the picker is a mapping change,
                                    // not a disconnect: the grant stays.
                                    onClick = { showPicker = true }
                                )
                                KBButton(
                                    label = stringResource(R.string.bingecat_browse_public_lists),
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = onBrowsePublicLists
                                )
                                KBButton(
                                    label = if (uiState.isDisconnecting) {
                                        stringResource(R.string.action_disconnecting)
                                    } else {
                                        stringResource(R.string.action_disconnect)
                                    },
                                    enabled = !uiState.isDisconnecting,
                                    danger = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        kidsGate.gate("trackers.disconnect") {
                                            showDisconnectConfirm = true
                                        }
                                    }
                                )
                            }
                            if (showPicker) {
                                BingeCatProfilePickerMobile(
                                    state = uiState,
                                    onPick = { profile ->
                                        vm.pickProfile(profile)
                                        showPicker = false
                                    },
                                    onReload = vm::loadProfiles
                                )
                                uiState.profilesError?.let { BingeCatErrorMobile(it) }
                            }
                        }

                        uiState.isConnected -> {
                            BingeCatPanelMobile(
                                title = stringResource(R.string.bingecat_choose_profile_title),
                                message = stringResource(R.string.bingecat_choose_profile_body)
                            )
                            BingeCatProfilePickerMobile(
                                state = uiState,
                                onPick = vm::pickProfile,
                                onReload = vm::loadProfiles
                            )
                            uiState.profilesError?.let { BingeCatErrorMobile(it) }
                            uiState.statusMessage?.let { BingeCatLineMobile(it) }
                            uiState.errorMessage?.let { BingeCatErrorMobile(it) }

                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                // Browse needs no mapping (reading public lists
                                // takes no profile); only importing does.
                                KBButton(
                                    label = stringResource(R.string.bingecat_browse_public_lists),
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = onBrowsePublicLists
                                )
                                KBButton(
                                    label = stringResource(R.string.action_not_now),
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = vm::skipMapping
                                )
                                KBButton(
                                    label = if (uiState.isDisconnecting) {
                                        stringResource(R.string.action_disconnecting)
                                    } else {
                                        stringResource(R.string.action_disconnect)
                                    },
                                    enabled = !uiState.isDisconnecting,
                                    danger = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        kidsGate.gate("trackers.disconnect") {
                                            showDisconnectConfirm = true
                                        }
                                    }
                                )
                            }
                        }

                        else -> {
                            // A mapped profile whose session was refused lands
                            // here (`isConnected` is false by then), and "Device
                            // link required" would read as first-time setup: the
                            // session existed and stopped working, which is the
                            // state that must not pass for "connected" (F2).
                            BingeCatPanelMobile(
                                title = if (uiState.needsReconnect) {
                                    stringResource(R.string.bingecat_reconnect_title)
                                } else {
                                    stringResource(R.string.bingecat_device_link_title)
                                },
                                message = if (uiState.needsReconnect) {
                                    stringResource(R.string.bingecat_reconnect_body)
                                } else {
                                    stringResource(R.string.bingecat_device_link_body_phone)
                                }
                            )
                            uiState.statusMessage?.let { BingeCatLineMobile(it) }
                            uiState.errorMessage?.let { BingeCatErrorMobile(it) }
                            KBButton(
                                label = if (uiState.isRequestingCode) {
                                    stringResource(R.string.action_requesting)
                                } else {
                                    stringResource(R.string.action_generate_code)
                                },
                                enabled = !uiState.isRequestingCode,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = vm::requestCode
                            )
                        }
                    }
                }
            }
        }

        SettingsKidsGateHost(kidsGate)
        if (showDisconnectConfirm) {
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { showDisconnectConfirm = false }
            ) {
                KBDialogPanel(title = stringResource(R.string.bingecat_disconnect_title)) {
                    Text(
                        text = stringResource(R.string.bingecat_disconnect_body_phone),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        // CANCEL first: on a destructive confirm the safe choice
                        // is the left-hand one, as everywhere else.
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

/**
 * The code, the address it goes to, and how long it lives - laid out for a
 * phone, with the QR kept as a secondary way in (it is still scannable with
 * another device's camera).
 */
@Composable
private fun BingeCatLinkingMobile(uiState: BingeCatUiState) {
    val code = uiState.userCode
    if (code == null) {
        BingeCatPanelMobile(
            title = stringResource(R.string.bingecat_requesting_code_title),
            message = stringResource(R.string.bingecat_requesting_code_body)
        )
        return
    }
    val url = uiState.verificationUrl ?: BingeCatConfig.ACTIVATE_URL
    // Keyed on the code as well as the URL, so a fresh code can never reuse the
    // old QR - or open the old approval page.
    val approvalUrl = remember(url, code) { bingecatActivationUrlForQr(url, code) }

    BingeCatPanelMobile(
        title = stringResource(R.string.bingecat_approve_device_title),
        message = stringResource(R.string.bingecat_approve_device_body)
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .kbPillPanel()
            .padding(horizontal = 18.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.bingecat_code_label),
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
        Text(
            text = stringResource(
                R.string.bingecat_waiting_approval,
                uiState.secondsLeft.coerceAtLeast(0)
            ),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 6.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        KBQrCode(url = approvalUrl, size = 180.dp)
    }

    val context = LocalContext.current
    KBButton(
        label = stringResource(R.string.bingecat_open_approval),
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(approvalUrl)))
            }
        }
    )
}

/** One tile per BingeCat profile, plus the reload that makes an empty list a state. */
@Composable
private fun BingeCatProfilePickerMobile(
    state: BingeCatUiState,
    onPick: (BingeCatProfile) -> Unit,
    onReload: (() -> Unit)? = null
) {
    val profiles = state.profiles.filter { (it.id ?: 0L) > 0L }
    if (state.isLoadingProfiles) {
        BingeCatPanelMobile(
            title = stringResource(R.string.bingecat_reading_profiles_title),
            message = stringResource(R.string.bingecat_reading_profiles_body)
        )
        return
    }
    if (profiles.isEmpty()) {
        BingeCatPanelMobile(
            title = stringResource(R.string.bingecat_no_profiles_title),
            message = stringResource(R.string.bingecat_no_profiles_body)
        )
        onReload?.let { reload ->
            KBButton(
                label = stringResource(R.string.bingecat_reload_profiles),
                modifier = Modifier.fillMaxWidth(),
                onClick = reload
            )
        }
        return
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        profiles.forEach { profile ->
            val name = profile.name?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.bingecat_profile_fallback, profile.id.toString())
            val label = if (profile.isMain) {
                stringResource(R.string.bingecat_profile_main, name)
            } else {
                name
            }
            val mapped = profile.id == state.mappedProfileId
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                KBButton(
                    label = label,
                    // The mapped row stays visible but inert: pressing it would
                    // re-select the same profile.
                    enabled = !mapped,
                    modifier = Modifier.weight(1f),
                    onClick = { onPick(profile) }
                )
                if (mapped) {
                    Spacer(modifier = Modifier.width(10.dp))
                    KBBadgePill(
                        text = stringResource(R.string.bingecat_mapped),
                        contentColor = KBAccentText
                    )
                }
            }
        }
    }
}

@Composable
private fun BingeCatPanelMobile(title: String, message: String) {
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
private fun BingeCatLineMobile(message: String) {
    Text(
        text = message,
        color = KBTextLo,
        style = MaterialTheme.typography.bodyMedium
    )
}

@Composable
private fun BingeCatErrorMobile(message: String) {
    Text(
        text = message,
        color = KBRust,
        style = MaterialTheme.typography.bodyMedium
    )
}
