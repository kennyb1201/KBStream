package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.data.backup.setup.SetupPairingRules
import com.kennyb1201.kbstream.data.backup.setup.SetupSession
import com.kennyb1201.kbstream.data.backup.setup.SetupTransfer
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBQrCode
import com.kennyb1201.kbstream.ui.components.KBReadoutPill
import com.kennyb1201.kbstream.ui.theme.KBAccent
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
fun SetupFromDeviceDialog(onDismiss: () -> Unit) {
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

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        KBDialogPanel(title = "Set up this device", width = 460.dp) {
            val current = session
            when {
                current == null -> Text(
                    text = "Preparing a setup code…",
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )

                current.phase == SetupSession.Phase.DONE -> {
                    Text(
                        text = current.summary.ifBlank {
                            SetupPairingRules.summary(SetupPairingRules.Counts())
                        },
                        color = KBAccent,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(modifier = Modifier.padding(top = 12.dp)) {
                        KBButton(label = "DONE", onClick = onDismiss)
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
                        KBButton(label = "SHOW A NEW CODE") {
                            SetupTransfer.begin(context)
                            nowMs = System.currentTimeMillis()
                        }
                        KBButton(label = "CLOSE", onClick = onDismiss)
                    }
                }

                current.phase == SetupSession.Phase.CONFIRM -> {
                    val confirm = current.confirm
                    if (confirm == null) {
                        Text(
                            text = "Waiting for the other device…",
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Text(
                            text = "${confirm.senderName} is sending this profile's setup " +
                                "here.",
                            color = KBAccent,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "Compare this fingerprint with the one on the other " +
                                "device. If they are not the same, deny.",
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 10.dp)
                        )
                        KBReadoutPill(
                            text = confirm.fingerprint,
                            color = KBAccent,
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Text(
                            text = buildString {
                                append("Backup: ")
                                append(confirm.profileName ?: "unknown profile")
                                if (confirm.profileKids) append(" (kids)")
                                append(". ")
                                append(confirm.counts.addons).append(" add-ons, ")
                                append(confirm.counts.settings).append(" settings, ")
                                append(confirm.counts.titles).append(" titles, ")
                                append(confirm.counts.markers).append(" markers.")
                            },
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
                            text = "Accepting replaces this profile's setup with the " +
                                "backup. Denying imports nothing and ends this code.",
                            color = KBTextLo.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(top = 12.dp)
                        ) {
                            KBButton(label = "ACCEPT") { SetupTransfer.confirmImport() }
                            KBButton(label = "DENY") {
                                SetupTransfer.denyImport()
                            }
                        }
                    }
                }

                current.phase == SetupSession.Phase.CLAIMED -> {
                    Text(
                        text = "The other device is sending your setup. Accept or deny " +
                            "here when it asks.",
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                else -> {
                    val live = current.isLive(nowMs)
                    Text(
                        text = "On the device that already has your KBStream setup, " +
                            "scan this code and approve. Nothing moves until that " +
                            "device says yes - and nothing imports until you accept " +
                            "it here.",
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
                        color = KBAccent,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    Text(
                        text = if (live) {
                            "Expires in " +
                                countdown(
                                    SetupPairingRules.remainingMs(current.issuedAtMs, nowMs)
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
                        KBButton(label = "NEW CODE") {
                            SetupTransfer.begin(context)
                            nowMs = System.currentTimeMillis()
                        }
                        KBButton(label = "CLOSE", onClick = onDismiss)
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

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        KBDialogPanel(title = "Allow setup?", width = 460.dp) {
            val current = approval
            if (current == null) {
                Text(
                    text = "Nothing to approve.",
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(modifier = Modifier.padding(top = 12.dp)) {
                    KBButton(label = "CLOSE", onClick = onDismiss)
                }
                return@KBDialogPanel
            }
            when (current.phase) {
                SetupTransfer.Approval.Phase.SEARCHING -> Text(
                    text = "Looking for the new device on this network…",
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )

                SetupTransfer.Approval.Phase.SENDING -> Text(
                    text = "Sent. Waiting for the new device to accept — accept or deny " +
                        "on its screen.",
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )

                SetupTransfer.Approval.Phase.DONE -> {
                    Text(
                        text = current.summary,
                        color = KBAccent,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(modifier = Modifier.padding(top = 12.dp)) {
                        KBButton(label = "DONE", onClick = onDismiss)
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
                        KBButton(label = "CLOSE", onClick = onDismiss)
                    }
                }

                SetupTransfer.Approval.Phase.READY -> {
                    Text(
                        text = "A device calling itself ${current.deviceName} wants your " +
                            "KBStream setup.",
                        color = KBAccent,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = "Check that this fingerprint matches the one on that " +
                            "device's screen. A name proves nothing; the fingerprint is " +
                            "the connection.",
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    KBReadoutPill(
                        text = current.fingerprint,
                        color = KBAccent,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Text(
                        text = "Approving sends this profile's settings, add-ons and " +
                            "watched state. Tracker logins and API keys stay here: " +
                            "they have to be connected again over there.",
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    Text(
                        text = "Denying sends nothing at all.",
                        color = KBTextLo.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 12.dp)
                    ) {
                        KBButton(label = "FINGERPRINTS MATCH") { affirmed = true }
                        KBButton(
                            label = "CLEAR",
                            enabled = affirmed,
                            onClick = { affirmed = false }
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 10.dp)
                    ) {
                        KBButton(
                            label = "APPROVE",
                            enabled = affirmed,
                            onClick = {
                                scope.launch {
                                    runCatching { SetupTransfer.approve(context) }
                                }
                            }
                        )
                        KBButton(
                            label = "DENY",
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

/** `4:37`, the same clock shape the player uses for a remaining time. */
internal fun countdown(remainingMs: Long): String {
    val totalSeconds = (remainingMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "$minutes:${if (seconds < 10L) "0$seconds" else "$seconds"}"
}
