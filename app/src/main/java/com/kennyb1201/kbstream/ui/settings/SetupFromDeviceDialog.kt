package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.backup.setup.SetupPairingRules
import com.kennyb1201.kbstream.data.backup.setup.SetupSession
import com.kennyb1201.kbstream.data.backup.setup.SetupTransfer
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBQrCode
import com.kennyb1201.kbstream.ui.components.KBReadoutPill
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.TouchDialogHost
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "Set up from another device" on the NEW device (spec 2026-12-08, QR setup;
 * receiver gate from spec 2026-12-11, F2).
 *
 * The QR is a pointer, not a payload: it carries a one-time code and this
 * device's id, so a photograph of the screen after the countdown is worthless
 * and nothing about the household's settings is ever on screen.
 *
 * The sheet is the whole state machine. The step that matters here is CONFIRM:
 * a photographed QR cannot restore anything, because the person holding THIS
 * device has to accept what the other device sends - and that screen names the
 * sender, the fingerprint, the backup's profile and the counts before the
 * import is allowed to run.
 */
@Composable
fun SetupFromDeviceDialog(
    onDismiss: () -> Unit,
    onImported: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    // The attempt starts when the sheet opens and, importantly, stops when it
    // closes: a listener left running is a port nobody is looking at.
    LaunchedEffect(Unit) { SetupTransfer.begin(context) }
    DisposableEffect(Unit) { onDispose { SetupTransfer.end(context) } }

    val session by SetupTransfer.session.collectAsState()
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            nowMs = System.currentTimeMillis()
        }
    }
    val phone = !FormFactor.isTv

    SetupDialogHost(phone = phone, onDismiss = onDismiss) {
        SettingsModalHold()
        SetupPanel(phone = phone, title = stringResource(R.string.setup_dialog_title)) {
            val current = session
            when {
                current == null -> Text(
                    text = stringResource(R.string.setup_preparing),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )

                current.phase == SetupSession.Phase.DONE -> {
                    val summary = current.summary.ifBlank {
                        SetupPairingRules.summary(SetupPairingRules.Counts())
                    }
                    Text(
                        text = summary,
                        color = KBAccentText,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(modifier = Modifier.padding(top = 12.dp)) {
                        SetupButton(
                            phone = phone,
                            label = stringResource(R.string.action_done),
                            onClick = {
                                onImported?.invoke(summary)
                                onDismiss()
                            }
                        )
                    }
                }

                current.phase == SetupSession.Phase.FAILED -> {
                    Text(
                        text = current.failure?.message
                            ?: SetupPairingRules.Failure.UNREADABLE.message,
                        color = KBDanger,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 12.dp)
                    ) {
                        SetupButton(phone = phone, label = stringResource(R.string.setup_show_new_code)) {
                            SetupTransfer.begin(context)
                            nowMs = System.currentTimeMillis()
                        }
                        SetupButton(phone = phone, label = stringResource(R.string.action_close), onClick = onDismiss)
                    }
                }

                current.phase == SetupSession.Phase.CONFIRM -> {
                    val confirm = current.confirm
                    if (confirm == null) {
                        Text(
                            text = stringResource(R.string.setup_waiting_other),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        val profileName = confirm.profileName
                            ?: stringResource(R.string.setup_unknown_profile)
                        val backupLine = stringResource(
                            if (confirm.profileKids) {
                                R.string.setup_backup_line_kids
                            } else {
                                R.string.setup_backup_line
                            },
                            profileName,
                            confirm.counts.addons,
                            confirm.counts.settings,
                            confirm.counts.titles,
                            confirm.counts.markers
                        )
                        Text(
                            text = stringResource(R.string.setup_sender_sending, confirm.senderName),
                            color = KBAccentText,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = stringResource(R.string.setup_compare_fingerprint),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 10.dp)
                        )
                        KBReadoutPill(
                            text = confirm.fingerprint,
                            color = KBAccentText,
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Text(
                            text = backupLine,
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 10.dp)
                        )
                        confirm.mismatch?.let { warning ->
                            Text(
                                text = warning,
                                color = KBDanger,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        Text(
                            text = stringResource(R.string.setup_accepting),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(top = 12.dp)
                        ) {
                            SetupButton(phone = phone, label = stringResource(R.string.setup_accept)) {
                                SetupTransfer.confirmImport()
                            }
                            SetupButton(phone = phone, label = stringResource(R.string.setup_deny)) {
                                SetupTransfer.denyImport()
                            }
                        }
                    }
                }

                current.phase == SetupSession.Phase.CLAIMED -> {
                    Text(
                        text = stringResource(R.string.setup_claimed),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                else -> {
                    val live = current.isLive(nowMs)
                    Text(
                        text = stringResource(R.string.setup_scan_hint),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    KBQrCode(
                        url = SetupPairingRules.uriFor(current.code, current.deviceId),
                        size = 220.dp
                    )
                    KBReadoutPill(
                        text = current.code,
                        color = KBAccentText,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    Text(
                        text = if (live) {
                            stringResource(
                                R.string.setup_expires_in,
                                countdown(
                                    SetupPairingRules.remainingMs(current.issuedAtMs, nowMs)
                                )
                            )
                        } else {
                            SetupPairingRules.Failure.EXPIRED.message
                        },
                        color = if (live) KBTextLo else KBDanger,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 12.dp)
                    ) {
                        SetupButton(phone = phone, label = stringResource(R.string.setup_new_code)) {
                            SetupTransfer.begin(context)
                            nowMs = System.currentTimeMillis()
                        }
                        SetupButton(phone = phone, label = stringResource(R.string.action_close), onClick = onDismiss)
                    }
                }
            }
        }
    }
}

/**
 * The approval screen on the SET-UP device, opened by scanning the new device's
 * QR (spec 2026-12-08; fingerprint gate from spec 2026-12-11, F1).
 *
 * This is the only place a transfer can begin, and it names the device it is
 * about to move a household's setup TO - by fingerprint, not by the name the
 * device gave itself. Approve stays disabled until the viewer affirms that the
 * six digits match the new device's screen; Deny sends nothing at all.
 */
@Composable
fun SetupApprovalDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val approval by SetupTransfer.approval.collectAsState()
    val scope = rememberCoroutineScope()
    var affirmed by remember { mutableStateOf(false) }
    val fingerprint = approval?.fingerprint.orEmpty()
    // A new handshake (or a retry) is a new fingerprint: the affirmation does
    // not carry over.
    LaunchedEffect(fingerprint) { affirmed = false }
    val phone = !FormFactor.isTv

    SetupDialogHost(phone = phone, onDismiss = onDismiss) {
        SettingsModalHold()
        SetupPanel(phone = phone, title = stringResource(R.string.setup_approval_title)) {
            val current = approval
            if (current == null) {
                Text(
                    text = stringResource(R.string.setup_nothing_to_approve),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(modifier = Modifier.padding(top = 12.dp)) {
                    SetupButton(phone = phone, label = stringResource(R.string.action_close), onClick = onDismiss)
                }
                return@SetupPanel
            }
            when (current.phase) {
                SetupTransfer.Approval.Phase.SEARCHING -> Text(
                    text = stringResource(R.string.setup_looking),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )

                SetupTransfer.Approval.Phase.SENDING -> Text(
                    text = stringResource(R.string.setup_sent_waiting),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )

                SetupTransfer.Approval.Phase.DONE -> {
                    Text(
                        text = current.summary,
                        color = KBAccentText,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(modifier = Modifier.padding(top = 12.dp)) {
                        SetupButton(phone = phone, label = stringResource(R.string.action_done), onClick = onDismiss)
                    }
                }

                SetupTransfer.Approval.Phase.FAILED -> {
                    Text(
                        text = current.failure?.message
                            ?: SetupPairingRules.Failure.UNREADABLE.message,
                        color = KBDanger,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 12.dp)
                    ) {
                        SetupButton(phone = phone, label = stringResource(R.string.action_close), onClick = onDismiss)
                    }
                }

                SetupTransfer.Approval.Phase.READY -> {
                    Text(
                        text = stringResource(R.string.setup_device_wants, current.deviceName),
                        color = KBAccentText,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = stringResource(R.string.setup_fingerprint_check),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    KBReadoutPill(
                        text = current.fingerprint,
                        color = KBAccentText,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Text(
                        text = stringResource(R.string.setup_approve_warning),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    Text(
                        text = stringResource(R.string.setup_deny_nothing),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 12.dp)
                    ) {
                        SetupButton(phone = phone, label = stringResource(R.string.setup_fingerprints_match)) {
                            affirmed = true
                        }
                        SetupButton(
                            phone = phone,
                            label = stringResource(R.string.setup_clear),
                            enabled = affirmed,
                            onClick = { affirmed = false }
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 10.dp)
                    ) {
                        SetupButton(
                            phone = phone,
                            label = stringResource(R.string.setup_approve),
                            enabled = affirmed,
                            onClick = {
                                scope.launch {
                                    runCatching { SetupTransfer.approve(context) }
                                }
                            }
                        )
                        SetupButton(
                            phone = phone,
                            label = stringResource(R.string.setup_deny),
                            onClick = {
                                SetupTransfer.deny()
                                onDismiss()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupDialogHost(
    phone: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    if (phone) {
        TouchDialogHost(onDismissRequest = onDismiss) { content() }
    } else {
        androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) { content() }
    }
}

/**
 * F3/F5: the setup sheet on the plate the surface can use. The TV panel is a
 * fixed 460dp card of focus surfaces; the phone gets the touch panel and touch
 * buttons, so every action on the QR and approval sheets is tappable.
 */
@Composable
private fun SetupPanel(
    phone: Boolean,
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    if (phone) {
        TouchKBDialogPanel(title = title, content = content)
    } else {
        KBDialogPanel(title = title, width = 460.dp, content = content)
    }
}

@Composable
private fun SetupButton(
    phone: Boolean,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    if (phone) {
        TouchKBButton(
            label = label,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            onClick = onClick
        )
    } else {
        KBButton(label = label, enabled = enabled, onClick = onClick)
    }
}

/** `4:37`, the same clock shape the player uses for a remaining time. */
internal fun countdown(remainingMs: Long): String {
    val totalSeconds = (remainingMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "$minutes:${if (seconds < 10L) "0$seconds" else "$seconds"}"
}
