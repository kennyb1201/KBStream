package com.kennyb1201.kbstream.ui.sync

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.R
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

/** Pending TV pairing code delivered by `kbstream://pair?code=XXXX-XXXX`. */
object TvPairingApproval {
    private val _code = MutableStateFlow<String?>(null)
    val code: StateFlow<String?> = _code.asStateFlow()
    private val _offeredAtMs = MutableStateFlow(0L)
    val offeredAtMs: StateFlow<Long> = _offeredAtMs.asStateFlow()

    fun offerLink(link: String?) {
        val parsed = SyncAuthRules.parsePairingLink(link) ?: return
        _offeredAtMs.value = System.currentTimeMillis()
        _code.value = parsed
    }

    fun isPendingWithinTtl(nowMs: Long = System.currentTimeMillis()): Boolean =
        _code.value != null &&
            !SyncAuthRules.pairingExpired(_offeredAtMs.value, nowMs)

    fun dismiss() {
        _code.value = null
        _offeredAtMs.value = 0L
    }
}

/** TV-side button: pairing only after the function/table flag is enabled. */
@Composable
fun TvPairingSignInControl(modifier: Modifier = Modifier) {
    if (!SupabaseSync.isTvPairingConfigured()) return
    var show by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth()) {
        KBButton(
            label = stringResource(R.string.tv_pairing_google_button),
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
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    var code by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var canRetry by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var startedAt by remember { mutableStateOf(0L) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(generation) {
        // Never paint a QR for a code the server has not accepted yet.
        code = null
        ready = false
        error = null
        canRetry = false
        val pairingCode = SyncAuthRules.newPairingCode()
        val secret = SyncAuthRules.newPairingSecret()
        startedAt = System.currentTimeMillis()
        now = startedAt
        val created = TvPairingClient.create(
            code = pairingCode,
            secretHash = SyncAuthRules.pairingSecretHash(secret),
            deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        )
        if (created.isFailure) {
            error = created.exceptionOrNull()?.message
                ?: kbResources.getString(R.string.tv_pairing_unavailable)
            canRetry = true
            return@LaunchedEffect
        }
        code = pairingCode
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
                    error = kbResources.getString(R.string.tv_pairing_denied)
                    ready = false
                    canRetry = true
                    return@LaunchedEffect
                }
                TvPairingClient.PollResult.Expired -> {
                    error = kbResources.getString(R.string.tv_pairing_expired)
                    ready = false
                    canRetry = true
                    return@LaunchedEffect
                }
                is TvPairingClient.PollResult.Failed -> {
                    // Keep polling until the TTL: a TV network often drops one
                    // request, and the approval is still valid on the phone.
                    error = null
                }
            }
        }
        if (error == null) {
            error = kbResources.getString(R.string.tv_pairing_expired)
            ready = false
            canRetry = true
        }
    }

    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }

    SyncDialog(
        title = stringResource(R.string.tv_pairing_google_title),
        onDismissRequest = onDismiss
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(text = stringResource(R.string.tv_pairing_body), color = KBTextLo)
            val pairingCode = code
            if (pairingCode != null && ready && error == null) {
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
                        stringResource(R.string.tv_pairing_waiting, seconds)
                    } else {
                        stringResource(R.string.tv_pairing_starting)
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
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 10.dp)
            ) {
                if (canRetry) {
                    KBButton(
                        label = stringResource(R.string.setup_new_code),
                        onClick = { generation += 1 }
                    )
                }
                KBButton(label = stringResource(R.string.action_close), onClick = onDismiss)
            }
        }
    }
}

/** Phone approval landing for a scanned `kbstream://pair?code=...` QR. */
@Composable
fun TvPairingApprovalHost() {
    val code by TvPairingApproval.code.collectAsStateWithLifecycle()
    val current = code ?: return
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val signedIn = authState as? SupabaseSync.AuthState.SignedIn
    var deviceLabel by remember(current) { mutableStateOf<String?>(null) }
    var busy by remember(current) { mutableStateOf(false) }
    var error by remember(current) { mutableStateOf<String?>(null) }
    var inspected by remember(current, signedIn?.email) { mutableStateOf(false) }
    var inspectFailed by remember(current, signedIn?.email) { mutableStateOf(false) }
    var hiddenForSignIn by remember(current) { mutableStateOf(false) }
    val offeredAt by TvPairingApproval.offeredAtMs.collectAsStateWithLifecycle()

    LaunchedEffect(signedIn?.email) {
        if (signedIn != null) hiddenForSignIn = false
    }
    LaunchedEffect(offeredAt) {
        if (offeredAt > 0L && SyncAuthRules.pairingExpired(offeredAt, System.currentTimeMillis())) {
            TvPairingApproval.dismiss()
        }
    }
    if (hiddenForSignIn && signedIn == null) return

    LaunchedEffect(current, signedIn?.email) {
        val token = SupabaseSync.currentAccessToken()
        if (token == null) {
            inspected = true
            inspectFailed = true
            error = kbResources.getString(R.string.tv_pairing_sign_in_again)
            return@LaunchedEffect
        }
        val result = TvPairingClient.inspect(token, current)
        if (result.isSuccess) {
            deviceLabel = result.getOrNull()
            inspected = true
            inspectFailed = false
        } else {
            inspected = true
            inspectFailed = true
            error = result.exceptionOrNull()?.message
                ?: kbResources.getString(R.string.tv_pairing_approve_failed)
        }
    }

    SyncDialog(
        title = if (signedIn == null) {
            stringResource(R.string.tv_pairing_sign_in_phone_first)
        } else {
            stringResource(R.string.tv_pairing_approve_title, signedIn.email)
        },
        onDismissRequest = {
            if (!busy) {
                if (signedIn == null) hiddenForSignIn = true else TvPairingApproval.dismiss()
            }
        }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (signedIn == null) {
                Text(
                    text = stringResource(R.string.tv_pairing_sign_in_phone_body),
                    color = KBTextLo
                )
            } else {
                Text(
                    text = stringResource(R.string.tv_pairing_only_approve),
                    color = KBTextLo
                )
                deviceLabel?.let { label ->
                    Text(
                        text = stringResource(R.string.tv_pairing_tv_label, label),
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
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 10.dp)
            ) {
                if (signedIn == null) {
                    KBButton(
                        label = stringResource(R.string.action_close),
                        onClick = { hiddenForSignIn = true }
                    )
                } else {
                    KBButton(
                        label = if (busy) {
                            stringResource(R.string.action_approving)
                        } else {
                            stringResource(R.string.setup_approve)
                        },
                        enabled = !busy && inspected && !inspectFailed,
                        onClick = {
                            val token = SupabaseSync.currentAccessToken()
                            if (token == null) {
                                error = kbResources.getString(R.string.tv_pairing_sign_in_again)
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
                                        ?: kbResources.getString(R.string.tv_pairing_approve_failed)
                                }
                            }
                        }
                    )
                    KBButton(
                        label = stringResource(R.string.setup_deny),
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
    }
}

/** Phone Settings → Sync manual code entry for a TV that cannot be scanned. */
@Composable
fun TvPairCodeEntryControl(modifier: Modifier = Modifier) {
    if (!SupabaseSync.isTvPairingConfigured()) return
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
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
            placeholder = stringResource(R.string.tv_pairing_code_placeholder),
            keepFocusOnDone = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = stringResource(R.string.tv_pairing_approve_title, signedIn.email),
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 6.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 6.dp)
        ) {
            KBButton(
                label = if (busy) {
                    stringResource(R.string.action_approving)
                } else {
                    stringResource(R.string.setup_approve)
                },
                enabled = !busy && normalised != null,
                onClick = {
                    val token = SupabaseSync.currentAccessToken()
                    val entered = normalised ?: return@KBButton
                    if (token == null) {
                        failed = true
                        message = kbResources.getString(R.string.tv_pairing_sign_in_again)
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
                            message = kbResources.getString(R.string.tv_pairing_approved)
                        } else {
                            failed = true
                            message = result.exceptionOrNull()?.message
                                ?: kbResources.getString(R.string.tv_pairing_approve_failed)
                        }
                    }
                }
            )
            KBButton(
                label = stringResource(R.string.setup_deny),
                enabled = !busy && normalised != null,
                onClick = {
                    val token = SupabaseSync.currentAccessToken()
                    val entered = normalised ?: return@KBButton
                    if (token == null) return@KBButton
                    scope.launch {
                        TvPairingClient.approve(token, entered, false)
                        code = ""
                        failed = false
                        message = kbResources.getString(R.string.tv_pairing_sign_in_denied)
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
