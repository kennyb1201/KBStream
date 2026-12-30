package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.components.KBButton as TvKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBTextField as TouchKBTextField
import com.kennyb1201.kbstream.ui.components.touch.TouchDialogHost
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * The three backup dialogs both surfaces share (release blocker spec
 * 2026-12-11, F3/F4).
 *
 * Export is encrypted by default; plaintext is a second, explicit choice whose
 * confirmation names the risk ("add-on URLs may include passwords"). Import
 * asks for the passphrase only when the file is encrypted, and asks about a
 * different profile only when the file names one.
 *
 * The dialogs draw on the app's one dialog plate: the TV panel on a TV and the
 * touch twin on a phone. The plate, the button and the field all split by
 * [phone] the same way AnimeDialogPanel does, so the phone path never draws a
 * TV focus card or D-pad field and the TV path keeps its focusers untouched.
 * Passphrase flow, copy and button order are unchanged.
 */
@Composable
fun BackupExportDialog(
    onDismiss: () -> Unit,
    onEncrypted: (passphrase: String) -> Unit,
    onPlaintext: () -> Unit,
    phone: Boolean = !FormFactor.isTv
) {
    var passphrase by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }
    var warnPlaintext by remember { mutableStateOf(false) }
    val transformation = if (reveal) {
        VisualTransformation.None
    } else {
        PasswordVisualTransformation()
    }

    BackupDialogPlate(
        phone = phone,
        title = if (warnPlaintext) {
            stringResource(R.string.backup_export_plaintext_title)
        } else {
            stringResource(R.string.backup_export_title)
        },
        width = 440.dp,
        onDismiss = onDismiss
    ) {
        if (warnPlaintext) {
            Text(
                // 2026-12-12: the file carries the profiles (with their
                // PIN hashes) and the API keys now, so the warning names
                // them as well as the add-on URLs.
                text = stringResource(R.string.backup_plaintext_warning),
                color = KBDanger,
                style = MaterialTheme.typography.bodyMedium
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 14.dp)
            ) {
                // A6: BACK is first so the default focus is the safe action.
                BackupDialogButton(
                    phone = phone,
                    label = stringResource(R.string.action_back),
                    onClick = { warnPlaintext = false }
                )
                BackupDialogButton(
                    phone = phone,
                    label = stringResource(R.string.backup_export_unencrypted),
                    danger = true,
                    onClick = {
                        passphrase = ""
                        confirm = ""
                        reveal = false
                        onPlaintext()
                    }
                )
            }
        } else {
            Text(
                text = stringResource(R.string.backup_choose_passphrase),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            BackupDialogField(
                phone = phone,
                value = passphrase,
                onValueChange = { passphrase = it },
                placeholder = stringResource(R.string.backup_passphrase_new_placeholder),
                modifier = Modifier.padding(top = 10.dp),
                keyboardType = KeyboardType.Password,
                visualTransformation = transformation
            )
            BackupDialogField(
                phone = phone,
                value = confirm,
                onValueChange = { confirm = it },
                placeholder = stringResource(R.string.backup_passphrase_confirm_placeholder),
                modifier = Modifier.padding(top = 8.dp),
                keyboardType = KeyboardType.Password,
                visualTransformation = transformation
            )
            BackupDialogButton(
                phone = phone,
                label = stringResource(if (reveal) R.string.guide_hide else R.string.settings_show),
                modifier = Modifier.padding(top = 6.dp),
                onClick = { reveal = !reveal }
            )
            val valid = passphrase.length >= 8 && passphrase == confirm
            if (passphrase.isNotEmpty() && confirm.isNotEmpty() && !valid) {
                Text(
                    text = stringResource(R.string.backup_passphrase_error),
                    color = KBDanger,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 14.dp)
            ) {
                BackupDialogButton(
                    phone = phone,
                    label = stringResource(R.string.backup_save_encrypted),
                    enabled = valid,
                    onClick = {
                        val secret = passphrase
                        passphrase = ""
                        confirm = ""
                        reveal = false
                        onEncrypted(secret)
                    }
                )
                BackupDialogButton(
                    phone = phone,
                    label = stringResource(R.string.action_cancel),
                    onClick = {
                        passphrase = ""
                        confirm = ""
                        reveal = false
                        onDismiss()
                    }
                )
            }
            BackupDialogButton(
                phone = phone,
                label = stringResource(R.string.backup_export_unencrypted_more),
                modifier = Modifier.padding(top = 10.dp),
                onClick = { warnPlaintext = true }
            )
        }
    }
}

/** The passphrase prompt for an encrypted file. */
@Composable
fun BackupImportPassphraseDialog(
    wrong: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (passphrase: String) -> Unit,
    phone: Boolean = !FormFactor.isTv,
    busy: Boolean = false
) {
    var passphrase by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }
    BackupDialogPlate(
        phone = phone,
        title = stringResource(R.string.backup_import_title),
        width = 420.dp,
        onDismiss = onDismiss
    ) {
        Text(
            text = stringResource(R.string.backup_import_hint),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall
        )
        if (wrong) {
            Text(
                text = stringResource(R.string.backup_import_wrong),
                color = KBDanger,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        BackupDialogField(
            phone = phone,
            value = passphrase,
            onValueChange = { passphrase = it },
            placeholder = stringResource(R.string.backup_passphrase_placeholder),
            modifier = Modifier.padding(top = 10.dp),
            keyboardType = KeyboardType.Password,
            visualTransformation = if (reveal) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            }
        )
        BackupDialogButton(
            phone = phone,
            label = stringResource(if (reveal) R.string.guide_hide else R.string.settings_show),
            modifier = Modifier.padding(top = 6.dp),
            onClick = { reveal = !reveal }
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(top = 14.dp)
        ) {
            // A6: cancel first, so the default focus is the safe action.
            BackupDialogButton(
                phone = phone,
                label = stringResource(R.string.action_cancel),
                enabled = !busy,
                onClick = {
                    passphrase = ""
                    reveal = false
                    onDismiss()
                }
            )
            BackupDialogButton(
                phone = phone,
                label = stringResource(R.string.action_import),
                enabled = passphrase.isNotEmpty() && !busy,
                onClick = {
                    if (!busy) {
                        val secret = passphrase
                        passphrase = ""
                        reveal = false
                        onSubmit(secret)
                    }
                }
            )
        }
    }
}

/**
 * The profile-scope confirmation: a kids backup landing on an adult profile (or
 * the reverse) is named before anything is replaced, and "no" is the default.
 */
@Composable
fun BackupProfileConflictDialog(
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    phone: Boolean = !FormFactor.isTv,
    busy: Boolean = false
) {
    BackupDialogPlate(
        phone = phone,
        title = stringResource(R.string.backup_profile_conflict_title),
        width = 440.dp,
        onDismiss = onDismiss
    ) {
        Text(
            text = message,
            color = KBTextHi,
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = stringResource(R.string.backup_profile_conflict_body),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(top = 14.dp)
        ) {
            BackupDialogButton(
                phone = phone,
                label = stringResource(R.string.backup_choice_no),
                enabled = !busy,
                onClick = onDismiss
            )
            BackupDialogButton(
                phone = phone,
                label = stringResource(R.string.backup_import_anyway),
                danger = true,
                enabled = !busy,
                onClick = { if (!busy) onConfirm() }
            )
        }
    }
}

@Composable
private fun BackupDialogPlate(
    phone: Boolean,
    title: String,
    width: androidx.compose.ui.unit.Dp,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    // A6: an open backup dialog holds the screensaver gate.
    SettingsModalHold()
    if (phone) {
        TouchDialogHost(onDismissRequest = onDismiss) {
            TouchKBDialogPanel(title = title, content = content)
        }
    } else {
        Dialog(onDismissRequest = onDismiss) {
            KBDialogPanel(title = title, width = width, content = content)
        }
    }
}

@Composable
private fun BackupDialogButton(
    phone: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    if (phone) {
        TouchKBButton(
            label = label,
            modifier = modifier,
            enabled = enabled,
            danger = danger,
            onClick = onClick
        )
    } else {
        TvKBButton(
            label = label,
            modifier = modifier,
            enabled = enabled,
            danger = danger,
            onClick = onClick
        )
    }
}

@Composable
private fun BackupDialogField(
    phone: Boolean,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None
) {
    if (phone) {
        TouchKBTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            modifier = modifier,
            keyboardType = keyboardType,
            visualTransformation = visualTransformation
        )
    } else {
        KBTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            modifier = modifier,
            keyboardType = keyboardType,
            visualTransformation = visualTransformation
        )
    }
}
