package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBSurface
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
 * Plain Compose Dialog + theme tokens rather than the TV or the touch panel
 * wrapper: the same dialogs are reachable from Settings on the TV and on a
 * phone, and each screen already supplies its own modal host.
 */
@Composable
fun BackupExportDialog(
    onDismiss: () -> Unit,
    onEncrypted: (passphrase: String) -> Unit,
    onPlaintext: () -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var warnPlaintext by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(440.dp)
                .padding(20.dp)
        ) {
            BackingPanel {
                if (warnPlaintext) {
                    Text(
                        text = "Export without a passphrase?",
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        // 2026-12-12: the file carries the profiles (with their
                        // PIN hashes) and the API keys now, so the warning names
                        // them as well as the add-on URLs.
                        text = "This file contains your profiles, your API keys and " +
                            "your add-on URLs, which may include passwords. Anyone " +
                            "with this file has your setup. Treat it like a password.",
                        color = KBDanger,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 14.dp)
                    ) {
                        KBButton(label = "EXPORT UNENCRYPTED", danger = true) {
                            onPlaintext()
                        }
                        KBButton(label = "BACK") { warnPlaintext = false }
                    }
                } else {
                    Text(
                        text = "Encrypt the backup",
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Choose a passphrase. You will need it to import this " +
                            "file on another device.",
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    KBTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        placeholder = "Passphrase (8+ characters)",
                        keyboardType = KeyboardType.Password,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    KBTextField(
                        value = confirm,
                        onValueChange = { confirm = it },
                        placeholder = "Passphrase again",
                        keyboardType = KeyboardType.Password,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    val valid = passphrase.length >= 8 && passphrase == confirm
                    if (passphrase.isNotEmpty() && confirm.isNotEmpty() && !valid) {
                        Text(
                            text = "Use at least 8 characters, and the same passphrase " +
                                "twice.",
                            color = KBDanger,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 14.dp)
                    ) {
                        KBButton(
                            label = "SAVE ENCRYPTED",
                            enabled = valid,
                            onClick = { onEncrypted(passphrase) }
                        )
                        KBButton(label = "CANCEL", onClick = onDismiss)
                    }
                    KBButton(
                        label = "EXPORT UNENCRYPTED…",
                        modifier = Modifier.padding(top = 10.dp),
                        onClick = { warnPlaintext = true }
                    )
                }
            }
        }
    }
}

/** The passphrase prompt for an encrypted file. */
@Composable
fun BackupImportPassphraseDialog(
    wrong: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (passphrase: String) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .padding(20.dp)
        ) {
            BackingPanel {
                Text(
                    text = "This backup is encrypted",
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Enter the passphrase you chose when it was exported.",
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp)
                )
                if (wrong) {
                    Text(
                        text = "That passphrase did not open this backup. Nothing was " +
                            "changed.",
                        color = KBDanger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                KBTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    placeholder = "Passphrase",
                    keyboardType = KeyboardType.Password,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.padding(top = 10.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 14.dp)
                ) {
                    KBButton(
                        label = "IMPORT",
                        enabled = passphrase.isNotEmpty(),
                        onClick = { onSubmit(passphrase) }
                    )
                    KBButton(label = "CANCEL", onClick = onDismiss)
                }
            }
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
    onConfirm: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(440.dp)
                .padding(20.dp)
        ) {
            BackingPanel {
                Text(
                    text = "This backup is for a different profile",
                    color = KBAccent,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = message,
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 10.dp)
                )
                Text(
                    text = "Importing replaces this profile's setup. Choose No to keep " +
                        "this device exactly as it is.",
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 14.dp)
                ) {
                    KBButton(label = "NO", onClick = onDismiss)
                    KBButton(label = "IMPORT ANYWAY", danger = true, onClick = onConfirm)
                }
            }
        }
    }
}

@Composable
private fun BackingPanel(content: @Composable () -> Unit) {
    androidx.compose.material3.Surface(
        shape = KBShapeCard,
        color = KBSurface
    ) {
        Column(modifier = Modifier.padding(18.dp)) { content() }
    }
}
