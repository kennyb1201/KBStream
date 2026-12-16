package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.data.debrid.TorBoxAccountRules
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * The single TorBox account status line under the key row (spec F3).
 *
 * Paints the last good cached answer instantly, then asks `/user/me` when
 * Settings opens with a key present (and again when VERIFY or a key save changes
 * [refreshToken]). A blank key draws nothing. A transient failure keeps the last
 * good line instead of blanking it.
 */
@Composable
internal fun TorBoxAccountStatusLine(
    key: String,
    refreshToken: Any? = null
) {
    val context = LocalContext.current
    val trimmedKey = key.trim()
    var line by remember(trimmedKey) {
        mutableStateOf(
            if (trimmedKey.isBlank()) {
                ""
            } else {
                AppPreferences.getCachedTorboxAccountStatus(context)?.let { cached ->
                    TorBoxAccountRules.line(cached.account, cached.fetchedAtMs)
                }.orEmpty()
            }
        )
    }
    LaunchedEffect(trimmedKey, refreshToken) {
        if (trimmedKey.isBlank()) {
            line = ""
            return@LaunchedEffect
        }
        line = TorBoxClient.accountStatusLine(context)
    }
    if (trimmedKey.isNotBlank() && line.isNotBlank()) {
        Text(
            text = line,
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}
