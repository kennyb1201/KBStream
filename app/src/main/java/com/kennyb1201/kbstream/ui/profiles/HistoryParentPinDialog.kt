package com.kennyb1201.kbstream.ui.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.kennyb1201.kbstream.data.sync.KidsTimeGuard
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.components.KBButton as TvKBButton
import com.kennyb1201.kbstream.ui.components.KBDialogPanel as TvKBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBTextField as TvKBTextField
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBTextField as TouchKBTextField
import com.kennyb1201.kbstream.ui.theme.KBDanger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Batch F4: the shared Profiles B parent-PIN prompt for destructive history
 * actions on a kids profile (remove, hold/drop, mark watched/unwatched and
 * scoped clear). Viewing history/CW is never sent through this prompt; Guest
 * and adult profiles bypass it in the ViewModel/Settings gate.
 *
 * The prompt rules ([parentPinPromptSpec] / [submitParentPin]) are consumed,
 * never forked. Zero new strings: existing localized parent-PIN vocabulary is
 * reused until Batch G carries the history-specific notice copy.
 */
@Composable
internal fun HistoryParentPinDialog(
    request: String,
    onDismiss: () -> Unit,
    onVerify: (String) -> Boolean
) {
    val profile by ProfileManager.activeProfile.collectAsStateWithLifecycle()
    val phone = !FormFactor.isTv
    val credentialExists = KidsGate.hasCredential(profile)
    val spec = parentPinPromptSpec(gated = true, credentialExists = credentialExists)
    var current by remember(request) { mutableStateOf("") }
    var newPin by remember(request) { mutableStateOf("") }
    var confirmPin by remember(request) { mutableStateOf("") }
    var error by remember(request) { mutableStateOf<String?>(null) }
    var busy by remember(request) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val transformation = PasswordVisualTransformation()
    val wrongMessage = stringResource(R.string.profile_pin_incorrect)
    val saveFailedMessage = stringResource(R.string.profile_pin_save_failed)

    fun submit() {
        if (busy) return
        if (spec.mode != ParentPinPromptMode.VERIFY) {
            busy = true
            val snapshotNew = newPin
            val snapshotConfirm = confirmPin
            scope.launch {
                val result = withContext(Dispatchers.Default) {
                    submitParentPin(
                        spec = spec,
                        gateTarget = profile,
                        currentPin = current,
                        newPin = snapshotNew,
                        confirmPin = snapshotConfirm,
                        writePin = { pin -> KidsTimeGuard.setParentPin(pin) }
                    )
                }
                newPin = ""
                confirmPin = ""
                busy = false
                when (result) {
                    is ParentPinSubmit.Accepted -> {
                        if (onVerify(snapshotNew)) {
                            error = null
                        } else {
                            error = saveFailedMessage
                        }
                    }
                    is ParentPinSubmit.Rejected -> error = result.message
                }
            }
            return
        }
        val pin = current
        if (onVerify(pin)) {
            current = ""
            error = null
        } else {
            error = wrongMessage
        }
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        val content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
            Text(
                text = if (spec.mode == ParentPinPromptMode.VERIFY) {
                    stringResource(R.string.profile_edit_parent_prompt_enter_body)
                } else if (phone) {
                    stringResource(R.string.profile_picker_parent_pin_create_body_phone)
                } else {
                    stringResource(R.string.profile_picker_parent_pin_create_body_tv)
                },
                color = com.kennyb1201.kbstream.ui.theme.KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = stringResource(R.string.history_pin_shared_account_notice),
                color = com.kennyb1201.kbstream.ui.theme.KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp)
            )
            error?.let { message ->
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
                HistoryPinField(
                    phone = phone,
                    value = current,
                    onValueChange = {
                        current = it.take(4).filter(Char::isDigit)
                        error = null
                    },
                    placeholder = stringResource(R.string.trakt_pin_placeholder),
                    modifier = fieldModifier,
                    transformation = transformation
                )
            }
            if (spec.askNewPin) {
                HistoryPinField(
                    phone = phone,
                    value = newPin,
                    onValueChange = {
                        newPin = it.take(4).filter(Char::isDigit)
                        error = null
                    },
                    placeholder = stringResource(R.string.trakt_new_pin_placeholder),
                    modifier = fieldModifier,
                    transformation = transformation
                )
                HistoryPinField(
                    phone = phone,
                    value = confirmPin,
                    onValueChange = {
                        confirmPin = it.take(4).filter(Char::isDigit)
                        error = null
                    },
                    placeholder = stringResource(R.string.trakt_confirm_pin_placeholder),
                    modifier = fieldModifier,
                    transformation = transformation
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 14.dp)
            ) {
                if (phone) {
                    TouchKBButton(
                        label = stringResource(R.string.action_cancel),
                        enabled = !busy,
                        onClick = { if (!busy) onDismiss() }
                    )
                    TouchKBButton(
                        label = stringResource(
                            if (spec.mode == ParentPinPromptMode.VERIFY) {
                                R.string.trakt_unlock
                            } else {
                                R.string.action_save
                            }
                        ),
                        enabled = !busy,
                        onClick = { submit() }
                    )
                } else {
                    TvKBButton(
                        label = stringResource(R.string.action_cancel),
                        enabled = !busy,
                        onClick = { if (!busy) onDismiss() }
                    )
                    TvKBButton(
                        label = stringResource(
                            if (spec.mode == ParentPinPromptMode.VERIFY) {
                                R.string.trakt_unlock
                            } else {
                                R.string.action_save
                            }
                        ),
                        enabled = !busy,
                        onClick = { submit() }
                    )
                }
            }
        }
        if (phone) {
            TouchKBDialogPanel(
                title = stringResource(R.string.profile_picker_parent_pin_title),
                content = content
            )
        } else {
            TvKBDialogPanel(
                title = stringResource(R.string.profile_picker_parent_pin_title),
                width = 420.dp,
                content = content
            )
        }
    }
}

@Composable
private fun HistoryPinField(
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
