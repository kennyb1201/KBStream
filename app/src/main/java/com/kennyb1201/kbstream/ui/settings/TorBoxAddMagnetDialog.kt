package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.debrid.TorBoxResolve
import com.kennyb1201.kbstream.data.debrid.TorBoxWriteResult
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBDialogPanel as TvKBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBTextField as TvKBTextField
import com.kennyb1201.kbstream.ui.components.showPillToast
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBTextField as TouchKBTextField
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBDangerHi
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.launch

/**
 * G4: magnet add door beside add-web. Hash validates before any request;
 * duplicate/quota/Unknown discipline matches [TorBoxAddWebDownloadDialog].
 */
@Composable
internal fun TorBoxAddMagnetDialog(
    onDismiss: () -> Unit,
    onAdded: () -> Unit
) {
    TorBoxKidsDoorGate {
        TorBoxAddMagnetDialogContent(onDismiss, onAdded)
    }
}

@Composable
private fun TorBoxAddMagnetDialogContent(
    onDismiss: () -> Unit,
    onAdded: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var magnet by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val hash = TorBoxResolve.normalizedMagnetHash(magnet)
    val valid = hash != null
    val addedText = stringResource(R.string.settings_add_a_web_download)
    val invalidText = stringResource(R.string.torbox_web_add)
    val hintText = stringResource(R.string.torbox_web_link_placeholder)

    val add: () -> Unit = {
        if (valid && !adding) {
            adding = true
            message = null
            val clean = magnet.trim()
            scope.launch {
                when (val result = TorBoxClient.createTorrentFromMagnet(context, clean)) {
                    is TorBoxWriteResult.Ok -> {
                        showPillToast(context, addedText, long = true)
                        adding = false
                        onAdded()
                    }
                    is TorBoxWriteResult.Refused -> {
                        message = if (result.code == "INVALID_HASH") invalidText else hintText
                        adding = false
                    }
                    TorBoxWriteResult.Unknown -> {
                        message = addedText
                        adding = false
                    }
                }
            }
        }
    }

    Dialog(onDismissRequest = { if (!adding) onDismiss() }) {
        SettingsModalHold()
        val content: @Composable () -> Unit = {
            Column {
                Text(
                    text = stringResource(R.string.torbox_web_link_placeholder),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (FormFactor.isTv) {
                    TvKBTextField(
                        value = magnet,
                        onValueChange = {
                            magnet = it.take(4096)
                            message = null
                        },
                        placeholder = stringResource(R.string.torbox_web_link_placeholder),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                } else {
                    TouchKBTextField(
                        value = magnet,
                        onValueChange = {
                            magnet = it.take(4096)
                            message = null
                        },
                        placeholder = stringResource(R.string.torbox_web_link_placeholder),
                        onClear = { magnet = "" },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                }
                message?.let { line ->
                    Text(
                        text = line,
                        color = KBDangerHi,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 10.dp)
                ) {
                    if (FormFactor.isTv) {
                        KBCard(
                            onClick = { if (!adding) onDismiss() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.torbox_web_cancel),
                                color = KBTextHi,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                        KBCard(onClick = add, modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (adding) {
                                    stringResource(R.string.torbox_web_adding)
                                } else {
                                    stringResource(R.string.torbox_web_add)
                                },
                                color = if (valid && !adding) KBAccent else KBTextLo,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                    } else {
                        TouchKBButton(
                            label = stringResource(R.string.torbox_web_cancel),
                            enabled = !adding,
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                        TouchKBButton(
                            label = if (adding) {
                                stringResource(R.string.torbox_web_adding)
                            } else {
                                stringResource(R.string.torbox_web_add)
                            },
                            enabled = valid && !adding,
                            modifier = Modifier.weight(1f),
                            onClick = add
                        )
                    }
                }
            }
        }
        if (FormFactor.isTv) {
            TvKBDialogPanel(title = stringResource(R.string.torbox_web_add), content = content)
        } else {
            TouchKBDialogPanel(title = stringResource(R.string.torbox_web_add), content = content)
        }
    }
}
