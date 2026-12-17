package com.kennyb1201.kbstream.ui.sync

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.sync.SyncAuthRules
import com.kennyb1201.kbstream.data.sync.TvPairingClient
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBQrCode
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

const val TV_GOOGLE_BUTTON_LABEL = "SIGN IN WITH GOOGLE"
const val TV_PAIRING_TITLE = "SIGN IN WITH GOOGLE"
const val TV_PAIRING_BODY =
    "Scan with your phone, or open KBStream on your phone and enter this code in " +
        "Settings → Sync."
const val TV_PAIRING_APPROVE_TITLE_PREFIX = "Sign in the TV as "

/** Pending TV pairing code delivered by `kbstream://pair?code=XXXX-XXXX`. */
object TvPairingApproval {
    private val _code = MutableStateFlow<String?>(null)
    val code: StateFlow<String?> = _code.asStateFlow()

    fun offerLink(link: String?) {
        val parsed = SyncAuthRules.parsePairingLink(link) ?: return
        _code.value = parsed
    }

    fun dismiss() {
        _code.value = null
    }
}

/** TV-side button: pairing only after the function/table flag is enabled. */
@Composable
fun TvPairingSignInControl(modifier: Modifier = Modifier) {
    if (!SupabaseSync.isTvPairingConfigured()) return
    var show by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth()) {
        KBButton(
            label = TV_GOOGLE_BUTTON_LABEL,
            modifier = Modifier.fillMaxWidth(),
            onClick = { show = true }
        )
    }
    if (show) {
        TvPairingSignInDialog(onDismiss = { show = false })
    }
}

@Composable
private fun TvPairingSignInDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var code by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var startedAt by remember { mutableStateOf(0L) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        val pairingCode = SyncAuthRules.newPairingCode()
        val secret = SyncAuthRules.newPairingSecret()
        code = pairingCode
        startedAt = System.currentTimeMillis()
        now = startedAt
        val created = TvPairingClient.create(
            code = pairingCode,
            secretHash = SyncAuthRules.pairingSecretHash(secret),
            deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        )
        if (created.isFailure) {
            error = created.exceptionOrNull()?.message
                ?: "TV sign-in isn't available right now. Use email and password."
            return@LaunchedEffect
        }
        ready = true
        while (!SyncAuthRules.pairingExpired(startedAt, System.currentTimeMillis())) {
            delay(SyncAuthRules.PAIR_POLL_INTERVAL_MS)
            when (val poll = TvPairingClient.poll(pairingCode, secret)) {
                TvPairingClient.PollResult.Pending -> Unit
                is TvPairingClient.PollResult.Approved -> {
                    SupabaseSync.completeTvPairingSignIn(context, poll.tokenHash)
                    onDismiss()
                    return@LaunchedEffect
                }
                TvPairingClient.PollResult.Denied -> {
                    error = "The sign-in was denied on the phone."
                    return@LaunchedEffect
                }
                TvPairingClient.PollResult.Expired -> {
                    error = "This code expired. Close and try again."
                    return@LaunchedEffect
                }
                is TvPairingClient.PollResult.Failed -> {
                    // Keep polling until the TTL: a TV network often drops one
                    // request, and the approval is still valid on the phone.
                    error = null
                }
            }
        }
        if (error == null) error = "This code expired. Close and try again."
    }

    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = TV_PAIRING_TITLE, color = KBTextHi) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(text = TV_PAIRING_BODY, color = KBTextLo)
                val pairingCode = code
                if (pairingCode != null && error == null) {
                    KBQrCode(
                        url = SyncAuthRules.pairingUri(pairingCode),
                        size = 170.dp,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    Text(
                        text = pairingCode,
                        color = KBTextHi,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    val seconds = (
                        SyncAuthRules.pairingRemainingMs(startedAt, now) + 999L
                        ) / 1000L
                    Text(
                        text = if (ready) {
                            "Waiting for your phone… expires in ${seconds}s"
                        } else {
                            "Starting…"
                        },
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                error?.let { line ->
                    Text(
                        text = line,
                        color = KBDanger,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            KBButton(label = "CLOSE", onClick = onDismiss)
        }
    )
}

/** Phone approval landing for a scanned `kbstream://pair?code=...` QR. */
@Composable
fun TvPairingApprovalHost() {
    val code by TvPairingApproval.code.collectAsStateWithLifecycle()
    val current = code ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val signedIn = authState as? SupabaseSync.AuthState.SignedIn
    var deviceLabel by remember(current) { mutableStateOf<String?>(null) }
    var busy by remember(current) { mutableStateOf(false) }
    var error by remember(current) { mutableStateOf<String?>(null) }

    LaunchedEffect(current, signedIn?.email) {
        val token = SupabaseSync.currentAccessToken() ?: return@LaunchedEffect
        val inspected = TvPairingClient.inspect(token, current)
        if (inspected.isSuccess) deviceLabel = inspected.getOrNull()
    }

    AlertDialog(
        onDismissRequest = { if (!busy) TvPairingApproval.dismiss() },
        title = {
            Text(
                text = if (signedIn == null) {
                    "Sign in on your phone first"
                } else {
                    "$TV_PAIRING_APPROVE_TITLE_PREFIX${signedIn.email}?"
                },
                color = KBTextHi,
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (signedIn == null) {
                    Text(
                        text = "Open KBStream on your phone and sign in, then scan the TV's " +
                            "code again or enter it in Settings → Sync.",
                        color = KBTextLo
                    )
                } else {
                    Text(
                        text = "Only approve a TV you are setting up. The TV will then ask " +
                            "for your sync password.",
                        color = KBTextLo
                    )
                    deviceLabel?.let { label ->
                        Text(
                            text = "TV: $label",
                            color = KBTextHi,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
                error?.let { line ->
                    Text(
                        text = line,
                        color = KBDanger,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            if (signedIn == null) {
                KBButton(
                    label = "CLOSE",
                    onClick = { TvPairingApproval.dismiss() }
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KBButton(
                        label = if (busy) "APPROVING…" else "APPROVE",
                        enabled = !busy,
                        onClick = {
                            val token = SupabaseSync.currentAccessToken()
                            if (token == null) {
                                error = "Sign in again, then retry."
                                return@KBButton
                            }
                            busy = true
                            error = null
                            scope.launch {
                                val result = TvPairingClient.approve(token, current, true)
                                busy = false
                                if (result.isSuccess) {
                                    TvPairingApproval.dismiss()
                                } else {
                                    error = result.exceptionOrNull()?.message
                                        ?: "Could not approve the TV."
                                }
                            }
                        }
                    )
                    KBButton(
                        label = "DENY",
                        enabled = !busy,
                        onClick = {
                            val token = SupabaseSync.currentAccessToken()
                            if (token != null) {
                                scope.launch {
                                    TvPairingClient.approve(token, current, false)
                                }
                            }
                            TvPairingApproval.dismiss()
                        }
                    )
                }
            }
        }
    )
}

/** Phone Settings → Sync manual code entry for a TV that cannot be scanned. */
@Composable
fun TvPairCodeEntryControl(modifier: Modifier = Modifier) {
    if (!SupabaseSync.isTvPairingConfigured()) return
    val state = SupabaseSync.authState.collectAsStateWithLifecycle().value
    val signedIn = state as? SupabaseSync.AuthState.SignedIn ?: return
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val normalised = SyncAuthRules.normalizePairingCode(code)
    Column(modifier = modifier.fillMaxWidth()) {
        KBTextField(
            value = code,
            onValueChange = { code = it },
            placeholder = "TV code (XXXX-XXXX)",
            keepFocusOnDone = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = "$TV_PAIRING_APPROVE_TITLE_PREFIX${signedIn.email}?",
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 6.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 6.dp)
        ) {
            KBButton(
                label = if (busy) "APPROVING…" else "APPROVE",
                enabled = !busy && normalised != null,
                onClick = {
                    val token = SupabaseSync.currentAccessToken()
                    val entered = normalised ?: return@KBButton
                    if (token == null) {
                        failed = true
                        message = "Sign in again, then retry."
                        return@KBButton
                    }
                    busy = true
                    failed = false
                    message = null
                    scope.launch {
                        val result = TvPairingClient.approve(token, entered, true)
                        busy = false
                        if (result.isSuccess) {
                            code = ""
                            message = "TV approved."
                        } else {
                            failed = true
                            message = result.exceptionOrNull()?.message
                                ?: "Could not approve the TV."
                        }
                    }
                }
            )
            KBButton(
                label = "DENY",
                enabled = !busy && normalised != null,
                onClick = {
                    val token = SupabaseSync.currentAccessToken()
                    val entered = normalised ?: return@KBButton
                    if (token == null) return@KBButton
                    scope.launch {
                        TvPairingClient.approve(token, entered, false)
                        code = ""
                        failed = false
                        message = "TV sign-in denied."
                    }
                }
            )
        }
        message?.let { line ->
            Text(
                text = line,
                color = if (failed) KBDanger else KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}
