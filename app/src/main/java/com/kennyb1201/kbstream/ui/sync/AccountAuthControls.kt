package com.kennyb1201.kbstream.ui.sync

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.GoogleSignIn
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.sync.SyncAuthRules
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val GOOGLE_SIGN_IN_BUTTON_LABEL = "CONTINUE WITH GOOGLE"

const val GOOGLE_SIGN_IN_NOTE =
    "Use the same email as your existing KBStream account to keep your data. " +
        "You'll set a sync password to protect your keys — Google can't unlock them."

/**
 * Phone Google sign-in / linking button (spec 2026-12-16, F1).
 *
 * Renders nothing when GOOGLE_WEB_CLIENT_ID is blank, so an unconfigured build
 * has no dead end. A cancelled system sheet returns silently.
 */
@Composable
fun PhoneGoogleSignInControl(
    modifier: Modifier = Modifier,
    label: String = GOOGLE_SIGN_IN_BUTTON_LABEL,
    showNote: Boolean = true,
    onLinked: (() -> Unit)? = null
) {
    if (!SupabaseSync.isGoogleConfigured()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val isLink = onLinked != null
    Column(modifier = modifier.fillMaxWidth()) {
        KBButton(
            label = if (busy) "CONNECTING…" else label,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                busy = true
                message = null
                scope.launch {
                    when (val result = GoogleSignIn.requestIdToken(context)) {
                        is GoogleSignIn.Result.Success -> {
                            if (isLink) {
                                val linked = SupabaseSync.linkGoogleWithIdToken(
                                    context,
                                    result.idToken,
                                    result.rawNonce
                                )
                                busy = false
                                if (linked.isSuccess) {
                                    message = linked.getOrNull()
                                    onLinked?.invoke()
                                } else {
                                    message = linked.exceptionOrNull()?.message
                                }
                            } else {
                                SupabaseSync.signInWithGoogleIdToken(
                                    context,
                                    result.idToken,
                                    result.rawNonce
                                )
                                busy = false
                            }
                        }
                        GoogleSignIn.Result.Cancelled -> busy = false
                        is GoogleSignIn.Result.Failed -> {
                            busy = false
                            message = result.message
                        }
                    }
                }
            }
        )
        if (showNote) {
            Text(
                text = GOOGLE_SIGN_IN_NOTE,
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        message?.let { line ->
            Text(
                text = line,
                color = KBDanger,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

/**
 * Email 6-digit OTP fallback. No magic link: the same email template supplies
 * the code, and the code is typed on whichever device is signing in.
 */
@Composable
fun EmailOtpControl(
    email: String,
    modifier: Modifier = Modifier
) {
    if (!SupabaseSync.isEmailOtpConfigured()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var codeSent by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var requestedAt by remember { mutableStateOf<Long?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(requestedAt) {
        while (SyncAuthRules.otpCooldownRemainingMs(requestedAt, System.currentTimeMillis()) > 0L) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
        now = System.currentTimeMillis()
    }

    val remaining = SyncAuthRules.otpCooldownRemainingMs(requestedAt, now)
    val seconds = ((remaining + 999L) / 1000L).coerceAtLeast(0L)
    Column(modifier = modifier.fillMaxWidth()) {
        KBButton(
            label = when {
                seconds > 0L -> "RESEND IN ${seconds}s"
                codeSent -> "RESEND CODE"
                else -> "EMAIL ME A CODE"
            },
            enabled = !busy && email.isNotBlank() && remaining == 0L,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                busy = true
                failed = false
                message = null
                scope.launch {
                    val result = SupabaseSync.sendEmailOtp(email)
                    busy = false
                    requestedAt = System.currentTimeMillis()
                    now = System.currentTimeMillis()
                    if (result.isSuccess) {
                        codeSent = true
                        message = result.getOrNull()
                    } else {
                        message = result.exceptionOrNull()?.message
                        failed = true
                    }
                }
            }
        )
        if (codeSent) {
            KBTextField(
                value = code,
                onValueChange = { value ->
                    code = value.filter { it.isDigit() }.take(6)
                    failed = false
                },
                placeholder = stringResource(R.string.sync_6_digit_code),
                keyboardType = KeyboardType.Number,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
            )
            KBButton(
                label = stringResource(R.string.sync_verify_code),
                enabled = !busy && SyncAuthRules.normalizeOtpCode(code) != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                onClick = {
                    SupabaseSync.verifyEmailOtp(context, email, code)
                }
            )
        }
        message?.let { line ->
            Text(
                text = line,
                color = if (failed) KBDanger else KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}
