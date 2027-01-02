package com.kennyb1201.kbstream.ui.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.debrid.TorBoxCopy
import com.kennyb1201.kbstream.data.debrid.TorBoxResolve
import com.kennyb1201.kbstream.data.debrid.TorBoxWebRules
import com.kennyb1201.kbstream.data.debrid.TorBoxWriteIdentity
import com.kennyb1201.kbstream.data.debrid.TorBoxWriteResult
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBDialogPanel as TvKBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBTextField as TvKBTextField
import com.kennyb1201.kbstream.ui.components.showPillToast
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBTextField as TouchKBTextField
import com.kennyb1201.kbstream.ui.components.touch.TouchDialogHost
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBDangerHi
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * G4: magnet and torrent-file add door beside add-web. Hash validates before
 * any request; duplicate/quota/Unknown discipline matches
 * [TorBoxAddWebDownloadDialog].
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
    val cleanMagnet = magnet.trim()
    val magnetOverlong = cleanMagnet.length > TorBoxWebRules.MAX_MAGNET_LENGTH ||
        TorBoxWebRules.isMagnetOverlong(magnet)
    val hash = if (magnetOverlong) null else TorBoxResolve.normalizedMagnetHash(cleanMagnet)
    val valid = !magnetOverlong && hash != null
    val addedText = stringResource(R.string.settings_add_a_web_download)
    val cancelFocus = remember { FocusRequester() }

    val updateMagnet: (String) -> Unit = { raw ->
        magnet = raw
        val clean = raw.trim()
        message = when {
            clean.isEmpty() -> null
            TorBoxWebRules.isMagnetOverlong(raw) ->
                TorBoxWebRules.refusalMessage("MAGNET_TOO_LONG")
            clean.startsWith("magnet:", ignoreCase = true) &&
                TorBoxResolve.normalizedMagnetHash(clean) == null ->
                TorBoxWebRules.refusalMessage("INVALID_HASH")
            else -> null
        }
    }

    val add: () -> Unit = {
        if (!adding) {
            val clean = magnet.trim()
            when {
                clean.isEmpty() -> Unit
                TorBoxWebRules.isMagnetOverlong(clean) -> {
                    message = TorBoxWebRules.refusalMessage("MAGNET_TOO_LONG")
                }
                hash == null -> {
                    message = TorBoxWebRules.refusalMessage("INVALID_HASH")
                }
                else -> {
                    adding = true
                    message = null
                    val identity = TorBoxWriteIdentity.capture(context)
                    scope.launch {
                        when (
                            val result = TorBoxClient.createTorrentFromMagnet(
                                context,
                                clean,
                                identity
                            )
                        ) {
                            is TorBoxWriteResult.Ok -> {
                                showPillToast(context, addedText, long = true)
                                adding = false
                                onAdded()
                            }
                            is TorBoxWriteResult.Refused -> {
                                message = TorBoxWebRules.refusalMessage(
                                    result.code,
                                    result.existingName
                                )
                                adding = false
                            }
                            TorBoxWriteResult.Unknown -> {
                                // G4/G3: after an uncertain accept, re-check the
                                // account so the landed item can be named.
                                val landed = TorBoxClient.recheckTorrentPresence(
                                    context,
                                    hash,
                                    identity
                                )
                                message = TorBoxWebRules.unconfirmedMessage(landed?.name)
                                adding = false
                            }
                        }
                    }
                }
            }
        }
    }

    val importTorrent: (Uri) -> Unit = { uri ->
        if (!adding) {
            adding = true
            message = null
            val identity = TorBoxWriteIdentity.capture(context)
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    readTorrentFile(context, uri)
                }
                if (loaded == null) {
                    message = TorBoxWebRules.refusalMessage("INVALID_TORRENT_FILE")
                    adding = false
                    return@launch
                }
                val (fileName, bytes) = loaded
                val fileHash = TorBoxWebRules.torrentFileHash(bytes).orEmpty()
                when (
                    val result = TorBoxClient.createTorrentFromFile(
                        context,
                        fileName,
                        bytes,
                        identity
                    )
                ) {
                    is TorBoxWriteResult.Ok -> {
                        showPillToast(context, addedText, long = true)
                        adding = false
                        onAdded()
                    }
                    is TorBoxWriteResult.Refused -> {
                        message = TorBoxWebRules.refusalMessage(
                            result.code,
                            result.existingName
                        )
                        adding = false
                    }
                    TorBoxWriteResult.Unknown -> {
                        val landed = if (fileHash.isNotBlank()) {
                            TorBoxClient.recheckTorrentPresence(context, fileHash, identity)
                        } else {
                            null
                        }
                        message = TorBoxWebRules.unconfirmedMessage(landed?.name)
                        adding = false
                    }
                }
            }
        }
    }

    val openTorrentDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importTorrent(uri)
    }
    val openTorrentContent = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) importTorrent(uri)
    }
    val launchTorrentPicker: () -> Unit = {
        if (!adding) {
            runCatching {
                openTorrentDoc.launch(
                    arrayOf("application/x-bittorrent", "application/octet-stream")
                )
            }.onFailure {
                runCatching { openTorrentContent.launch("application/x-bittorrent") }
                    .onFailure {
                        message = TorBoxCopy.text(
                            R.string.torbox_no_file_picker,
                            "No file picker on this device."
                        )
                    }
            }
        }
    }

    TorBoxAddMagnetDialogHost(onDismissRequest = { if (!adding) onDismiss() }) {
        SettingsModalHold()
        if (FormFactor.isTv) {
            LaunchedEffect(cancelFocus) {
                var attempts = 0
                while (attempts < MAGNET_FOCUS_MAX_ATTEMPTS) {
                    withFrameNanos { }
                    attempts++
                    if (runCatching { cancelFocus.requestFocus() }.getOrDefault(false)) {
                        return@LaunchedEffect
                    }
                }
            }
        }
        val panelBody: @Composable () -> Unit = {
            Column {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 540.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = stringResource(R.string.torbox_magnet_hint),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (FormFactor.isTv) {
                        TvKBTextField(
                            value = magnet,
                            onValueChange = updateMagnet,
                            placeholder = stringResource(R.string.torbox_web_link_placeholder),
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        )
                    } else {
                        TouchKBTextField(
                            value = magnet,
                            onValueChange = updateMagnet,
                            placeholder = stringResource(R.string.torbox_web_link_placeholder),
                            onClear = { updateMagnet("") },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        )
                    }
                    val pickLabel = stringResource(R.string.torbox_magnet_choose)
                    if (FormFactor.isTv) {
                        KBCard(
                            onClick = launchTorrentPicker,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .semantics {
                                    if (adding) disabled()
                                }
                        ) {
                            Text(
                                text = pickLabel,
                                color = if (adding) KBTextLo else KBAccentText,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                    } else {
                        TouchKBButton(
                            label = pickLabel,
                            enabled = !adding,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            onClick = launchTorrentPicker
                        )
                    }
                    message?.let { line ->
                        Text(
                            text = line,
                            color = KBDangerHi,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .semantics { liveRegion = LiveRegionMode.Assertive }
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 10.dp)
                ) {
                    if (FormFactor.isTv) {
                        KBCard(
                            onClick = { if (!adding) onDismiss() },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(cancelFocus)
                        ) {
                            Text(
                                text = stringResource(R.string.torbox_web_cancel),
                                color = KBTextHi,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                        KBCard(
                            onClick = add,
                            modifier = Modifier
                                .weight(1f)
                                .semantics { liveRegion = LiveRegionMode.Polite }
                        ) {
                            Text(
                                text = if (adding) {
                                    stringResource(R.string.torbox_web_adding)
                                } else {
                                    stringResource(R.string.torbox_web_add)
                                },
                                color = if (valid && !adding) KBAccentText else KBTextLo,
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
                            modifier = Modifier
                                .weight(1f)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                            onClick = add
                        )
                    }
                }
            }
        }
        if (FormFactor.isTv) {
            TvKBDialogPanel(title = stringResource(R.string.torbox_web_add)) { panelBody() }
        } else {
            TouchKBDialogPanel(title = stringResource(R.string.torbox_web_add)) { panelBody() }
        }
    }
}

@Composable
private fun TorBoxAddMagnetDialogHost(
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit
) {
    if (FormFactor.isTv) {
        Dialog(onDismissRequest = onDismissRequest) { content() }
    } else {
        TouchDialogHost(onDismissRequest = onDismissRequest) { content() }
    }
}

private fun readTorrentFile(context: Context, uri: Uri): Pair<String, ByteArray>? {
    val resolver = context.contentResolver
    val fileName = runCatching {
        resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) cursor.getString(index) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: TorBoxCopy.text(R.string.torbox_magnet_upload_name, "upload.torrent")
    val bytes: ByteArray? = runCatching {
        resolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > TorBoxWebRules.MAX_TORRENT_FILE_BYTES) return@use null
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }.getOrNull()
    if (bytes == null || bytes.isEmpty()) return null
    return fileName to bytes
}

private const val MAGNET_FOCUS_MAX_ATTEMPTS = 600
