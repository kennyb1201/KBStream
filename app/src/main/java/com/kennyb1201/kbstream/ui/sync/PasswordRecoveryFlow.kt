package com.kennyb1201.kbstream.ui.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBSecretField
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Pure parsing of the Supabase recovery deep link (spec 2026-12-16, F5). */
internal object PasswordRecoveryLinkRules {

    data class Parsed(
        val accessToken: String? = null,
        val refreshToken: String? = null,
        val error: String? = null
    )

    fun parse(link: String?): Parsed? {
        val raw = link?.trim().orEmpty()
        if (!raw.startsWith("kbstream://auth/recovery")) return null
        val fragment = raw.substringAfter('#', "")
        val query = raw.substringBefore('#').substringAfter('?', "")
        val params = HashMap<String, String>()
        listOf(query, fragment).forEach { part ->
            part.split('&').forEach { pair ->
                val key = pair.substringBefore('=', "")
                val value = pair.substringAfter('=', "")
                if (key.isNotEmpty()) params[key] = value
            }
        }
        val error = params["error_description"] ?: params["error"]
        val token = params["access_token"]?.takeIf { it.isNotBlank() }
        return Parsed(
            accessToken = token,
            refreshToken = params["refresh_token"]?.takeIf { it.isNotBlank() },
            error = error
        )
    }
}

/** Holds an incoming recovery link until the phone dialog finishes it. */
internal object PasswordRecovery {
    private val _link = MutableStateFlow<PasswordRecoveryLinkRules.Parsed?>(null)
    val link: StateFlow<PasswordRecoveryLinkRules.Parsed?> = _link.asStateFlow()

    fun offerLink(link: String?) {
        val parsed = PasswordRecoveryLinkRules.parse(link) ?: return
        _link.value = parsed
    }

    fun clear() {
        _link.value = null
    }
}

/** Phone recovery landing: new password, confirm, complete with the link token. */
@Composable
fun PasswordRecoveryHost() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val link by PasswordRecovery.link.collectAsStateWithLifecycle()
    val current = link ?: return
    var password by remember(current) { mutableStateOf("") }
    var confirm by remember(current) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember(current) { mutableStateOf<String?>(null) }
    var failed by remember(current) { mutableStateOf(false) }
    var done by remember(current) { mutableStateOf(false) }
    val expired = current.accessToken == null || current.error != null

    AlertDialog(
        onDismissRequest = { if (!busy) PasswordRecovery.clear() },
        title = {
            Text(
                text = if (expired) "Reset link expired" else "Set a new password",
                color = KBTextHi
            )
        },
        text = {
            Column {
                if (expired) {
                    Text(
                        text = "This reset link is expired or already used. Request a new one.",
                        color = KBTextLo
                    )
                } else if (!done) {
                    Text(
                        text = "Enter your new password twice. Your synced keys survive when " +
                            "this device holds them; other devices unlock with the new password.",
                        color = KBTextLo
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    KBSecretField(
                        value = password,
                        onValueChange = { password = it },
                        placeholder = "New password (6+)",
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    KBSecretField(
                        value = confirm,
                        onValueChange = { confirm = it },
                        placeholder = "Confirm new password",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                message?.let { line ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = line,
                        color = if (failed) KBDanger else KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            if (!done) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (expired) {
                        KBButton(
                            label = "CLOSE",
                            onClick = { PasswordRecovery.clear() }
                        )
                    } else {
                        KBButton(
                            label = if (busy) "SAVING…" else "SET PASSWORD",
                            enabled = !busy && password.length >= 6 && password == confirm,
                            onClick = {
                                if (password != confirm) {
                                    message = "The two passwords do not match."
                                    failed = true
                                } else {
                                    busy = true
                                    failed = false
                                    message = null
                                    scope.launch {
                                        val result = runCatching {
                                            SupabaseSync.completePasswordRecovery(
                                                current.accessToken.orEmpty(),
                                                current.refreshToken,
                                                password
                                            )
                                        }.getOrElse { error ->
                                            Result.failure(error)
                                        }
                                        busy = false
                                        if (result.isSuccess) {
                                            password = ""
                                            confirm = ""
                                            message = result.getOrNull()
                                            done = true
                                        } else {
                                            failed = true
                                            message = result.exceptionOrNull()?.message
                                                ?: SupabaseSync.EXPIRED_RESET_LINK_MESSAGE
                                        }
                                    }
                                }
                            }
                        )
                        KBButton(
                            label = "CANCEL",
                            enabled = !busy,
                            onClick = { PasswordRecovery.clear() }
                        )
                    }
                }
            } else {
                KBButton(label = "OK", onClick = { PasswordRecovery.clear() })
            }
        }
    )
}

/** Forgot-password row used on TV Settings, phone Settings and onboarding. */
@Composable
fun ForgotPasswordControl(email: String, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val remaining = SupabaseSync.resetCooldownRemainingMs(email, now)
    LaunchedEffect(remaining > 0L, email) {
        while (SupabaseSync.resetCooldownRemainingMs(email) > 0L) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
        now = System.currentTimeMillis()
    }
    Column(modifier = modifier) {
        val seconds = ((remaining + 999L) / 1000L).coerceAtLeast(0L)
        KBButton(
            label = if (seconds > 0L) "RESET IN ${seconds}s" else "FORGOT PASSWORD?",
            enabled = !busy && email.isNotBlank() && remaining == 0L,
            onClick = {
                busy = true
                failed = false
                message = null
                scope.launch {
                    val result = SupabaseSync.requestPasswordReset(email)
                    busy = false
                    now = System.currentTimeMillis()
                    if (result.isSuccess) {
                        message = result.getOrNull()
                        failed = false
                    } else {
                        message = result.exceptionOrNull()?.message
                        failed = true
                    }
                }
            }
        )
        message?.let { line ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = line,
                color = if (failed) KBDanger else KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (message == null) {
            Text(
                text = "We never say whether an email has an account. One request per minute.",
                color = KBTextLo.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Signed-in in-app password change (current password + new password). */
@Composable
fun ChangePasswordControl(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    Column(modifier = modifier) {
        KBSecretField(
            value = current,
            onValueChange = { current = it },
            placeholder = "Current password",
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        KBSecretField(
            value = next,
            onValueChange = { next = it },
            placeholder = "New password (6+)",
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        KBButton(
            label = if (busy) "CHANGING…" else "CHANGE PASSWORD",
            enabled = !busy && current.isNotBlank() && next.length >= 6,
            onClick = {
                busy = true
                failed = false
                message = null
                scope.launch {
                    val result = SupabaseSync.changePassword(context, current, next)
                    busy = false
                    if (result.isSuccess) {
                        current = ""
                        next = ""
                        message = result.getOrNull() ?: "Password changed."
                        failed = false
                    } else {
                        message = result.exceptionOrNull()?.message ?: "Could not change password."
                        failed = true
                    }
                }
            }
        )
        message?.let { line ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = line,
                color = if (failed) KBDanger else KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
