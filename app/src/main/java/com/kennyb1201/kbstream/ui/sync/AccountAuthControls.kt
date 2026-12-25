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
import androidx.compose.runtime.saveable.rememberSaveable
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

/**
 * Phone Google sign-in / linking button (spec 2026-12-16, F1).
 *
 * Renders nothing when GOOGLE_WEB_CLIENT_ID is blank, so an unconfigured build
 * has no dead end. A cancelled system sheet returns silently.
 */
@Composable
fun PhoneGoogleSignInControl(
    modifier: Modifier = Modifier,
    label: String? = null,
    showNote: Boolean = true,
    onLinked: (() -> Unit)? = null
) {
    if (!SupabaseSync.isGoogleConfigured()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val isLink = onLinked != null
    val buttonLabel = label ?: stringResource(R.string.sync_continue_with_google)
    val genericError = stringResource(R.string.auth_error_generic)
    Column(modifier = modifier.fillMaxWidth()) {
        KBButton(
            label = if (busy) stringResource(R.string.sync_connecting) else buttonLabel,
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
                            message = genericError
                        }
                    }
                }
            }
        )
        if (showNote) {
            Text(
                text = stringResource(R.string.sync_google_note),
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
    modifier: Modifier = Modifier,
    intent: SupabaseSync.OtpIntent = SupabaseSync.OtpIntent.SIGN_IN
) {
    if (!SupabaseSync.isEmailOtpConfigured()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val normalisedEmail = email.trim().lowercase()
    // OTP state survives hand-off and configuration changes.
    var code by rememberSaveable { mutableStateOf("") }
    var codeSent by rememberSaveable { mutableStateOf(false) }
    var boundEmail by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var requestedAt by rememberSaveable { mutableStateOf<Long?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(normalisedEmail) {
        // Changing the email invalidates any code requested for the old one.
        if (codeSent && boundEmail != normalisedEmail) {
            code = ""
            codeSent = false
            message = null
            failed = false
            requestedAt = null
        }
    }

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
                seconds > 0L -> stringResource(R.string.sync_resend_in, seconds)
                codeSent -> stringResource(R.string.sync_resend_code)
                else -> stringResource(R.string.sync_email_me_a_code)
            },
            enabled = !busy && email.isNotBlank() && remaining == 0L,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                busy = true
                failed = false
                message = null
                scope.launch {
                    val result = SupabaseSync.sendEmailOtp(email, intent)
                    busy = false
                    if (result.isSuccess) {
                        // Only a successful send starts the resend cooldown and
                        // binds the code to this exact email address.
                        requestedAt = System.currentTimeMillis()
                        now = System.currentTimeMillis()
                        codeSent = true
                        boundEmail = normalisedEmail
                        code = ""
                        message = result.getOrNull()
                    } else {
                        message = result.exceptionOrNull()?.message
                        failed = true
                    }
                }
            }
        )
        if (codeSent && boundEmail == normalisedEmail) {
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
                    SupabaseSync.verifyEmailOtp(context, boundEmail, code)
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
