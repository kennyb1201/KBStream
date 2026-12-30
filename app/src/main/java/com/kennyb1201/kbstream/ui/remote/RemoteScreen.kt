package com.kennyb1201.kbstream.ui.remote

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.remote.RemoteClientProvider
import com.kennyb1201.kbstream.data.remote.RemoteClientState
import com.kennyb1201.kbstream.data.remote.RemoteDevice
import com.kennyb1201.kbstream.data.remote.RemotePhase
import com.kennyb1201.kbstream.data.remote.RemoteRules
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid

/**
 * The phone's remote control (spec 2026-11-13, F2).
 *
 * Reached from the phone's Settings row - deliberately not Home and not the
 * bottom bar - and drawn in three states: finding a TV, asking for the TV's PIN,
 * and the keys. Nothing here knows what the TV is showing: a press sends a key
 * over the channel and the TV behaves exactly as it does for its own remote.
 *
 * A disconnected remote is never a dead screen: discovery says "no TV found on
 * this Wi-Fi" with a retry, and a dropped socket says "reconnecting" while it
 * retries by itself.
 */
@Composable
internal fun RemoteScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val client = remember(context) { RemoteClientProvider.get(context) }
    val state by client.stateFlow.collectAsStateWithLifecycle()

    // Discovery starts on entry and stops on exit - still on-demand, still no
    // scanning behind the viewer's back. The SOCKET is different since spec
    // 2026-11-16: a paired TV's connection outlives this screen, because the
    // Detail page's PLAY ON TV button is only honest while it is live (an unpaired
    // client is torn down exactly as before).
    LaunchedEffect(client) { client.start() }
    DisposableEffect(client) {
        onDispose { client.leaveScreen() }
    }
    BackHandler(onBack = onBack)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(KBVoid)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.remote_title),
                color = KBTextHi,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            KBButton(label = stringResource(R.string.action_done), onClick = onBack)
        }

        Spacer(Modifier.height(10.dp))

        Text(
            text = statusLine(state),
            color = if (state.phase == RemotePhase.CONNECTED) KBAccentText else KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        state.message?.takeIf { it.isNotBlank() }?.let { line ->
            Spacer(Modifier.height(4.dp))
            Text(
                text = line,
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Spacer(Modifier.height(16.dp))

        when (state.phase) {
            RemotePhase.IDLE,
            RemotePhase.SEARCHING -> SearchingPanel(
                state = state,
                onPick = client::connect
            )

            RemotePhase.NO_DEVICE -> NoDevicePanel(
                state = state,
                onRetry = client::retry,
                onPick = client::connect
            )

            RemotePhase.CONNECTING -> MobileStatus(
                stringResource(
                    R.string.remote_connecting_to,
                    state.device?.name ?: stringResource(R.string.remote_your_tv)
                )
            )

            RemotePhase.RECONNECTING -> MobileStatus(
                stringResource(
                    R.string.remote_reconnecting_to,
                    state.device?.name ?: stringResource(R.string.remote_your_tv)
                )
            )

            RemotePhase.NEEDS_PIN -> PinPanel(
                tvName = state.device?.name ?: stringResource(R.string.remote_your_tv),
                rejected = state.pinRejected,
                onForget = client::forgetTv,
                onSubmit = client::pair
            )

            RemotePhase.CONNECTED -> KeysPanel(
                onKey = client::press
            )
        }

        if (state.devices.size > 1 && state.phase != RemotePhase.CONNECTED) {
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.remote_other_tvs),
                color = KBTextLo,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            state.devices.forEach { device ->
                DeviceRow(device = device) { client.connect(device) }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

// ── Panels ────────────────────────────────────────────────────────────────

@Composable
private fun SearchingPanel(state: RemoteClientState, onPick: (RemoteDevice) -> Unit) {
    MobileStatus(stringResource(R.string.remote_searching))
    state.devices.forEach { device ->
        DeviceRow(device = device) { onPick(device) }
    }
}

@Composable
private fun NoDevicePanel(
    state: RemoteClientState,
    onRetry: () -> Unit,
    onPick: (RemoteDevice) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.remote_no_tv_found),
            color = KBTextHi,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(R.string.remote_no_tv_hint),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center
        )
        KBButton(label = stringResource(R.string.remote_try_again), modifier = Modifier.fillMaxWidth()) {
            onRetry()
        }
    }
    state.devices.forEach { device ->
        DeviceRow(device = device) { onPick(device) }
    }
}

/**
 * The pairing prompt.
 *
 * The PIN is the TV's, shown on its screen under Settings → Remote. Four digits,
 * numeric keyboard, and the only state that ever needs the viewer: after this
 * the phone presents its token and the TV never asks again.
 */
@Composable
private fun PinPanel(
    tvName: String,
    rejected: Boolean,
    onForget: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var pin by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.remote_enter_pin, tvName),
            color = KBTextHi,
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = stringResource(R.string.remote_pin_hint),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        KBTextField(
            value = pin,
            onValueChange = { typed ->
                pin = typed.filter { it.isDigit() }.take(RemoteRules.PIN_DIGITS)
            },
            placeholder = stringResource(R.string.remote_pin_placeholder),
            visualTransformation = PasswordVisualTransformation(),
            keyboardType = KeyboardType.NumberPassword,
            modifier = Modifier.fillMaxWidth()
        )
        if (rejected) {
            Text(
                text = stringResource(R.string.remote_pin_rejected),
                color = KBAccentText,
                style = MaterialTheme.typography.bodySmall
            )
        }
        KBButton(
            label = stringResource(R.string.remote_pair),
            modifier = Modifier.fillMaxWidth()
        ) { onSubmit(pin) }
        KBButton(
            label = stringResource(R.string.remote_forget_tv),
            danger = true,
            modifier = Modifier.fillMaxWidth(),
            onClick = onForget
        )
    }
}

/**
 * The keys.
 *
 * The D-pad, OK, Back and Home first (what a viewer navigates with), then the
 * transport and volume rows. Every press is haptic: this is a remote, and the
 * phone is usually held away from the eyes.
 */
@Composable
private fun KeysPanel(onKey: (String) -> Unit) {
    val view = LocalView.current

    fun press(code: String) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        onKey(code)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.size(KEY_SIZE))
            RemoteKey(
                "",
                stringResource(R.string.remote_desc_up),
                icon = Icons.Filled.KeyboardArrowUp
            ) { press("UP") }
            Spacer(Modifier.size(KEY_SIZE))
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RemoteKey(
                "",
                stringResource(R.string.remote_desc_left),
                icon = Icons.Filled.KeyboardArrowLeft
            ) { press("LEFT") }
            RemoteKey(
                stringResource(R.string.remote_key_ok),
                stringResource(R.string.remote_key_ok),
                accent = true
            ) { press("OK") }
            RemoteKey(
                "",
                stringResource(R.string.remote_desc_right),
                icon = Icons.Filled.KeyboardArrowRight
            ) { press("RIGHT") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.size(KEY_SIZE))
            RemoteKey(
                "",
                stringResource(R.string.remote_desc_down),
                icon = Icons.Filled.KeyboardArrowDown
            ) { press("DOWN") }
            Spacer(Modifier.size(KEY_SIZE))
        }

        Spacer(Modifier.height(4.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RemoteKey(
                stringResource(R.string.remote_key_back),
                stringResource(R.string.remote_desc_back),
                wide = true
            ) { press("BACK") }
            RemoteKey(
                stringResource(R.string.remote_key_home),
                stringResource(R.string.remote_desc_home),
                wide = true
            ) { press("HOME") }
        }

        Spacer(Modifier.height(4.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RemoteKey(
                stringResource(R.string.remote_key_10s),
                stringResource(R.string.remote_desc_back_10s),
                icon = Icons.Filled.FastRewind,
                wide = true
            ) { press("SEEK_BACK") }
            RemoteKey(
                "",
                stringResource(R.string.remote_desc_play_pause),
                icon = Icons.Filled.PlayArrow,
                wide = true
            ) { press("PLAY_PAUSE") }
            RemoteKey(
                stringResource(R.string.remote_key_10s),
                stringResource(R.string.remote_desc_forward_10s),
                icon = Icons.Filled.FastForward,
                wide = true
            ) { press("SEEK_FORWARD") }
        }

        Spacer(Modifier.height(4.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RemoteKey(
                stringResource(R.string.remote_key_vol_minus),
                stringResource(R.string.remote_desc_volume_down),
                wide = true
            ) { press("VOLUME_DOWN") }
            RemoteKey(
                stringResource(R.string.remote_key_mute),
                stringResource(R.string.remote_desc_mute),
                wide = true
            ) { press("MUTE") }
            RemoteKey(
                stringResource(R.string.remote_key_vol_plus),
                stringResource(R.string.remote_desc_volume_up),
                wide = true
            ) { press("VOLUME_UP") }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.remote_keys_hint),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun RemoteKey(
    label: String,
    description: String,
    icon: ImageVector? = null,
    accent: Boolean = false,
    wide: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            // The label is the visible key; the description is what a screen
            // reader announces ("Up", not "▲").
            .semantics { contentDescription = description }
            .then(if (wide) Modifier.width(KEY_WIDE) else Modifier.size(KEY_SIZE))
            .height(KEY_SIZE)
            .background(
                if (accent) KBAccent.copy(alpha = 0.22f) else KBSurfaceRaised,
                KBShapeCard
            )
            .border(
                1.dp,
                if (accent) KBAccentText else KBTextLo.copy(alpha = 0.28f),
                KBShapeCard
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = if (accent) KBAccentText else KBTextHi
            )
            if (label.isNotEmpty()) {
                Text(
                    text = label,
                    color = if (accent) KBAccentText else KBTextHi,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        } else {
            Text(
                text = label,
                color = if (accent) KBAccentText else KBTextHi,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun DeviceRow(device: RemoteDevice, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .background(KBSurface, KBShapeCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = device.name,
            color = KBTextHi,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = device.host,
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun MobileStatus(text: String) {
    KBStatusMessage(message = text, modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
private fun statusLine(state: RemoteClientState): String = when (state.phase) {
    RemotePhase.CONNECTED -> stringResource(
        R.string.remote_status_connected,
        state.tvName ?: state.device?.name ?: stringResource(R.string.remote_your_tv)
    )
    RemotePhase.CONNECTING -> stringResource(R.string.remote_status_connecting)
    RemotePhase.RECONNECTING -> stringResource(R.string.remote_status_reconnecting)
    RemotePhase.NEEDS_PIN -> stringResource(R.string.remote_status_not_paired)
    RemotePhase.NO_DEVICE -> stringResource(R.string.remote_status_not_connected)
    RemotePhase.SEARCHING -> stringResource(R.string.remote_status_searching)
    RemotePhase.IDLE -> ""
}

private val KEY_SIZE = 64.dp
private val KEY_WIDE = 96.dp
