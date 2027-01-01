package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.KidsGate
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.components.KBButton as TvKBButton
import com.kennyb1201.kbstream.ui.components.KBDialogPanel as TvKBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBTextField as TvKBTextField
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBTextField as TouchKBTextField
import com.kennyb1201.kbstream.ui.profiles.ParentPinPromptMode
import com.kennyb1201.kbstream.ui.profiles.ParentPinSubmit
import com.kennyb1201.kbstream.ui.profiles.parentPinPromptSpec
import com.kennyb1201.kbstream.ui.profiles.submitParentPin
import com.kennyb1201.kbstream.ui.theme.KBDanger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings Batch B: one parent-PIN gate for every Settings surface.
 *
 * The rule and the prompt are the Profiles B helper ([KidsGate],
 * [parentPinPromptSpec], [submitParentPin], PinAttemptThrottle). Settings does
 * not carry a second verification implementation; it only decides which rows
 * are gated, keeps a session unlock for the active profile, and re-locks on a
 * profile switch. Guest and adult profiles pass through untouched.
 */
internal object SettingsKidsLock {
    /**
     * Batch C2: audio/display rows whose custom row widgets do not go through
     * the shared ToggleRow/NavigationRow primitives. They are named here so the
     * B1 denominator is explicit and a batch-C contract test can walk them.
     *
     * Batch C4 scope truth (pre-F): these rows are per-profile on device, not
     * device-level. Current row copy avoids a device-level claim; remaining copy
     * debt is carried to Batch E: `sync_scope_note` ("Decoder settings stay
     * per-device") and `settings_applies_to_the_apps_pcm_audio_path` ("Night
     * Mode is global").
     */
    internal val AUDIO_DISPLAY_ROW_KEYS: Set<String> = setOf(
        "video.audio-decoder",
        "video.audio-output",
        "video.audio-downmix",
        "video.dialogue-boost",
        "video.night-mode",
        "video.volume-boost",
        "video.network-buffer",
        "video.tunneling",
        "video.pip",
        "video.aspect-ratio",
        "playback.autoplay-next",
        "playback.mpv-video-output",
        "playback.dv-compat"
    )

    fun isLockedProfile(profile: ProfileManager.Profile?): Boolean =
        profile != null && !profile.guest && KidsGate.isKids(profile)

    /**
     * Batch G4: appearance rows on a kids profile re-theme only that kid's own
     * profile, so they stay reachable without the parent PIN. The screensaver
     * row keeps its own Settings B1 gate.
     */
    private val OWN_PROFILE_APPEARANCE_KEYS: Set<String> = setOf(
        "interface.accent-color",
        "interface.accent-custom",
        "interface.dynamic-color",
        "interface.amoled",
        "interface.pure-black",
        "interface.24h-clock",
        "interface.poster-size",
        "interface.poster-border",
        "interface.poster-edges",
        "interface.landscape-home",
        "interface.landscape-everywhere"
    )

    /**
     * F4: the skipping controls (split auto-skip toggles and hidden segments)
     * are explicitly in the kids PIN lock list; Guest and adult profiles pass
     * through untouched.
     */
    internal val SKIPPING_ROW_KEYS: Set<String> = setOf(
        "playback.skip-intros",
        "playback.skip-recaps",
        "playback.skip-credits",
        "playback.skip-outros",
        "playback.hidden-skip-segments",
        "playback.skip-segments"
    )

    fun requiresPin(profile: ProfileManager.Profile?, key: String?): Boolean {
        if (!isLockedProfile(profile)) return false
        if (key in SKIPPING_ROW_KEYS) return true
        return key != "integrations.profiles" && key !in OWN_PROFILE_APPEARANCE_KEYS
    }

    fun lockAffordance(profile: ProfileManager.Profile?): Boolean = isLockedProfile(profile)
}

/** Session state for the shared gate; remembered per active profile id. */
@Stable
internal class SettingsKidsGate(
    val profile: ProfileManager.Profile?
) {
    var verified by mutableStateOf(false)
        private set
    var promptOpen by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var pendingAction: (() -> Unit)? = null

    fun requiresPin(key: String?): Boolean =
        SettingsKidsLock.requiresPin(profile, key)

    fun gate(key: String?, action: () -> Unit) {
        if (!requiresPin(key) || verified) {
            action()
            return
        }
        pendingAction = action
        error = null
        promptOpen = true
    }

    fun dismiss() {
        pendingAction = null
        promptOpen = false
        error = null
    }

    fun showError(message: String) {
        error = message
    }

    fun accept() {
        verified = true
        promptOpen = false
        error = null
        val action = pendingAction
        pendingAction = null
        action?.invoke()
    }
}

internal val LocalSettingsKidsGate = compositionLocalOf<SettingsKidsGate?> { null }

/**
 * Batch A4: any TorBox cloud surface reached while a kids profile is active
 * demands the parent PIN before painting content. Reuses the Settings B2 gate
 * (session unlock, same prompt/throttle) rather than forking verification.
 */
@Composable
internal fun TorBoxKidsDoorGate(content: @Composable () -> Unit) {
    val provided = LocalSettingsKidsGate.current
    val fallback = if (provided == null) rememberSettingsKidsGate() else null
    val gate = provided ?: fallback ?: return
    if (gate.requiresPin("integrations.torbox") && !gate.verified) {
        LaunchedEffect(gate) { gate.gate("integrations.torbox") { } }
        if (fallback != null) SettingsKidsGateHost(fallback)
        return
    }
    content()
}

@Composable
internal fun rememberSettingsKidsGate(): SettingsKidsGate {
    val profile by ProfileManager.activeProfile.collectAsStateWithLifecycle()
    // A different profile is a different scene: the unlock dies on switch.
    return remember(profile?.id) { SettingsKidsGate(profile) }
}

/**
 * The visible parent-PIN dialog. Shared by TV and phone; the prompt rules come
 * from Profiles B, so VERIFY/CREATE and the attempt throttle behave identically.
 */
@Composable
internal fun SettingsKidsGateHost(gate: SettingsKidsGate) {
    if (!gate.promptOpen) return
    val phone = !FormFactor.isTv
    val profile = gate.profile
    val credentialExists = KidsGate.hasCredential(profile)
    val spec = parentPinPromptSpec(gated = true, credentialExists = credentialExists)
    var current by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val transformation = PasswordVisualTransformation()

    fun submit() {
        if (busy) return
        busy = true
        val snapshotCurrent = current
        val snapshotNew = newPin
        val snapshotConfirm = confirmPin
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                submitParentPin(
                    spec = spec,
                    gateTarget = profile,
                    currentPin = snapshotCurrent,
                    newPin = snapshotNew,
                    confirmPin = snapshotConfirm,
                    writePin = { pin ->
                        com.kennyb1201.kbstream.data.sync.KidsTimeGuard.setParentPin(pin)
                    }
                )
            }
            current = ""
            newPin = ""
            confirmPin = ""
            busy = false
            when (result) {
                is ParentPinSubmit.Accepted -> gate.accept()
                is ParentPinSubmit.Rejected -> gate.showError(result.message)
            }
        }
    }

    Dialog(onDismissRequest = { if (!busy) gate.dismiss() }) {
        val content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
            Text(
                text = stringResource(R.string.profile_picker_parent_pin_title),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = if (spec.mode == ParentPinPromptMode.VERIFY) {
                    stringResource(R.string.app_parent_pin_to_unlock)
                } else {
                    stringResource(R.string.trakt_parent_pin_create_body)
                },
                color = com.kennyb1201.kbstream.ui.theme.KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp)
            )
            gate.error?.let { message ->
                Text(
                    text = message,
                    color = KBDanger,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            val fieldModifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
            if (spec.askCurrentPin) {
                PinField(
                    phone = phone,
                    value = current,
                    onValueChange = { current = it.take(4).filter(Char::isDigit) },
                    placeholder = stringResource(R.string.trakt_pin_placeholder),
                    modifier = fieldModifier,
                    transformation = transformation
                )
            }
            if (spec.askNewPin) {
                PinField(
                    phone = phone,
                    value = newPin,
                    onValueChange = { newPin = it.take(4).filter(Char::isDigit) },
                    placeholder = stringResource(R.string.trakt_new_pin_placeholder),
                    modifier = fieldModifier,
                    transformation = transformation
                )
                PinField(
                    phone = phone,
                    value = confirmPin,
                    onValueChange = { confirmPin = it.take(4).filter(Char::isDigit) },
                    placeholder = stringResource(R.string.trakt_confirm_pin_placeholder),
                    modifier = fieldModifier,
                    transformation = transformation
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 14.dp)
            ) {
                // Safe action first: Cancel is the default landing.
                if (phone) {
                    TouchKBButton(
                        label = stringResource(R.string.action_cancel),
                        enabled = !busy,
                        onClick = { if (!busy) gate.dismiss() }
                    )
                    TouchKBButton(
                        label = stringResource(R.string.action_save),
                        enabled = !busy,
                        onClick = { submit() }
                    )
                } else {
                    TvKBButton(
                        label = stringResource(R.string.action_cancel),
                        enabled = !busy,
                        onClick = { if (!busy) gate.dismiss() }
                    )
                    TvKBButton(
                        label = stringResource(R.string.action_save),
                        enabled = !busy,
                        onClick = { submit() }
                    )
                }
            }
        }
        if (phone) {
            TouchKBDialogPanel(title = stringResource(R.string.trakt_parent_pin_title), content = content)
        } else {
            TvKBDialogPanel(
                title = stringResource(R.string.trakt_parent_pin_title),
                width = 420.dp,
                content = content
            )
        }
    }
}

@Composable
private fun PinField(
    phone: Boolean,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier,
    transformation: PasswordVisualTransformation
) {
    if (phone) {
        TouchKBTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            modifier = modifier,
            keyboardType = KeyboardType.NumberPassword,
            visualTransformation = transformation
        )
    } else {
        TvKBTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            modifier = modifier,
            keyboardType = KeyboardType.NumberPassword,
            visualTransformation = transformation
        )
    }
}
