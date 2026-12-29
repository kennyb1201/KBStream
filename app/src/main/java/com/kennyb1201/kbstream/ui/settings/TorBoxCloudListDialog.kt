package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.data.debrid.CloudMatch
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudCache
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudPicker
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudRules
import com.kennyb1201.kbstream.data.debrid.TorBoxItem
import com.kennyb1201.kbstream.data.debrid.TorBoxItemKind
import com.kennyb1201.kbstream.data.debrid.TorBoxManageRules
import com.kennyb1201.kbstream.data.debrid.TorBoxWriteResult
import com.kennyb1201.kbstream.data.download.formatDownloadBytes
import com.kennyb1201.kbstream.data.reporting.TorBoxDiagnostics
import com.kennyb1201.kbstream.ui.components.KBDialogPanel as TvKBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBTextField as TvKBTextField
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBTextField as TouchKBTextField
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBDangerHi
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.launch

/**
 * What is actually in the viewer's TorBox cloud, file by file.
 *
 * The picker can only offer a cloud file on a title it can place the file under
 * (see [TorBoxCloudPicker]); this is the surface for everything else - what the
 * account holds, which title and episode each file says it is, and a way from
 * that file to the title it belongs to (spec F2).
 *
 * Deliberately one list rather than a screen with tabs: the account is the
 * viewer's own library, and the only question this answers is "is my file
 * here, and where does it play". A file that names nothing is shown with its
 * raw name and no action - visible, never guessed at (T5).
 *
 * The same dialog is opened from both settings panes, so the interactive
 * surfaces are chosen by form factor: the TV card is the focus surface a remote
 * drives with Select and takes no tap at all on a phone (see
 * TorBoxReviewDialogMobile), while the touch button is what a finger uses. The
 * body, the rows and the tap's own answer are shared, so the two cannot drift.
 */
@Composable
fun TorBoxCloudListDialog(
    onDismiss: () -> Unit,
    onOpen: (
        type: String,
        id: String,
        title: String,
        season: Int?,
        episode: Int?,
        file: CloudMatch
    ) -> Unit
) {
    TorBoxKidsDoorGate {
        TorBoxCloudListDialogContent(onDismiss = onDismiss, onOpen = onOpen)
    }
}

@Composable
private fun TorBoxCloudListDialogContent(
    onDismiss: () -> Unit,
    /**
     * Plays the tapped file, or opens the title it belongs to. `id` is the app's
     * own route id ("tmdb:123"); `season`/`episode` are null when the file named
     * a title but no episode, which opens the title rather than a player.
     */
    onOpen: (
        type: String,
        id: String,
        title: String,
        season: Int?,
        episode: Int?,
        file: CloudMatch
    ) -> Unit
) {
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var readFailed by remember { mutableStateOf(false) }
    // Batch A5: one leg failing or truncating paints a partial state even
    // when the other leg has rows; counts cover only what actually loaded.
    var partialLeg by remember { mutableStateOf(false) }
    var torrents by remember { mutableStateOf<List<TorBoxClient.CloudTorrent>>(emptyList()) }
    var webDownloads by remember {
        mutableStateOf<List<TorBoxClient.CloudWebDownload>>(emptyList())
    }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var confirming by remember { mutableStateOf<TorBoxItem?>(null) }
    var deletingKey by remember { mutableStateOf<String?>(null) }
    var deleteErrors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var restoreRowKey by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    var deleteDiag by remember { mutableStateOf("-") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // Hoisted so opening an item and going BACK keeps the account search and
    // scroll position; reset when the dialog closes with its state.
    var accountQuery by remember { mutableStateOf("") }

    // force = the viewer opened the list to see it as it stands, so TorBox's own
    // short-lived answer is not reused past its point (bypass_cache is on the
    // client's request already). One fresh re-read is authoritative after a
    // delete because TorBox clears its own list cache on delete.
    LaunchedEffect(refreshTick) {
        loading = true
        val freshTorrents = TorBoxCloudCache.fresh(context, force = true)
        val freshWeb = TorBoxCloudCache.freshWebDownloads(context, force = true)
        torrents = freshTorrents
        webDownloads = freshWeb
        readFailed = TorBoxCloudCache.lastTorrentReadFailed ||
            TorBoxCloudCache.lastWebReadFailed
        partialLeg = TorBoxCloudCache.lastTorrentReadFailed ||
            TorBoxCloudCache.lastWebReadFailed ||
            TorBoxCloudCache.lastTorrentTruncated ||
            TorBoxCloudCache.lastWebTruncated
        loading = false
        val items = TorBoxManageRules.items(freshTorrents, freshWeb)
        TorBoxDiagnostics.cloud(
            items = items.size,
            torrents = freshTorrents.size,
            webdlCount = freshWeb.size,
            bytes = items.sumOf { it.size },
            delete = deleteDiag
        )
    }

    val items = remember(torrents, webDownloads) {
        TorBoxManageRules.items(torrents, webDownloads)
    }
    val selectedItem = items.firstOrNull { it.key == selectedKey }

    val open: (CloudFileRow) -> Unit = { row ->
        val title = row.title ?: row.torrentName
        busy = true
        message = null
        scope.launch {
            val resolved = TorBoxCloudPicker.resolveTitle(
                context = context,
                torrentName = row.torrentName
            )
            busy = false
            if (resolved == null) {
                message = kbResources.getString(
                    R.string.settings_torbox_tmdb_no_match,
                    row.torrentName
                )
                return@launch
            }
            val episode = row.season?.let { season -> row.episode?.let { season to it } }
            onOpen(
                resolved.mediaType,
                "tmdb:${resolved.tmdbId}",
                title,
                episode?.first,
                episode?.second,
                CloudMatch(
                    torrentId = row.torrentId,
                    fileId = row.fileId,
                    torrentName = row.torrentName,
                    fileName = row.fileName,
                    size = row.size,
                    isWeb = row.isWeb
                )
            )
        }
    }

    // G5: download-to-device door at file level (phone only; manager gates TV,
    // kids, space and enqueue identity, and resolves the cloud ref to a real URL).
    val downloadFile: (CloudFileRow) -> Unit = { row ->
        scope.launch {
            val stream = TorBoxCloudPicker.rowStream(
                CloudMatch(
                    torrentId = row.torrentId,
                    fileId = row.fileId,
                    torrentName = row.torrentName,
                    fileName = row.fileName,
                    size = row.size,
                    isWeb = row.isWeb
                )
            )
            val target = com.kennyb1201.kbstream.data.download.DownloadTarget(
                parentType = if (row.season != null) "series" else "movie",
                parentId = row.title ?: row.torrentName,
                title = row.title ?: row.torrentName,
                episodeLabel = row.episodeText,
                season = row.season,
                episode = row.episode,
                qualityLabel = row.fileName,
                declaredSizeBytes = row.size.takeIf { it > 0L }
            )
            message = when (
                val result = com.kennyb1201.kbstream.data.download.DownloadsManager
                    .enqueue(context, stream, target)
            ) {
                is com.kennyb1201.kbstream.data.download.DownloadEnqueueResult.Started -> null
                is com.kennyb1201.kbstream.data.download.DownloadEnqueueResult.Refused -> result.reason
            }
        }
    }

    val performDelete: (TorBoxItem) -> Unit = performDelete@{ item ->
        // D6: a second press on a deleting row is a no-op with busy paint.
        if (deletingKey != null) return@performDelete
        confirming = null
        deletingKey = item.key
        deleteErrors = deleteErrors - item.key
        scope.launch {
            val result = TorBoxClient.deleteAccountItem(context, item)
            deletingKey = null
            when (result) {
                is TorBoxWriteResult.Ok -> {
                    torrents = torrents.filterNot {
                        item.kind == TorBoxItemKind.TORRENT && it.id == item.id
                    }
                    webDownloads = webDownloads.filterNot {
                        item.kind == TorBoxItemKind.WEB && it.id == item.id
                    }
                    selectedKey = null
                    deleteDiag = "ok"
                    refreshTick++
                }
                is TorBoxWriteResult.Refused -> {
                    val code = TorBoxManageRules.sanitizeCode(result.code)
                    deleteDiag = "fail:$code"
                    deleteErrors = deleteErrors + (
                        item.key to TorBoxManageRules.deleteErrorLine(result.code)
                    )
                    restoreRowKey = item.key
                    val current = TorBoxManageRules.items(torrents, webDownloads)
                    TorBoxDiagnostics.cloud(
                        items = current.size,
                        torrents = torrents.size,
                        webdlCount = webDownloads.size,
                        bytes = current.sumOf { it.size },
                        delete = deleteDiag
                    )
                }
                TorBoxWriteResult.Unknown -> {
                    deleteDiag = "fail:UNKNOWN"
                    deleteErrors = deleteErrors + (
                        item.key to TorBoxManageRules.deleteErrorLine("UNKNOWN")
                    )
                    restoreRowKey = item.key
                    // D3: drop held rows and re-read so a landed delete cannot
                    // paint as present; the fresh read is authoritative.
                    refreshTick++
                }
            }
        }
    }

    val body: @Composable () -> Unit = {
        if (selectedItem != null) {
            Column {
                if (FormFactor.isTv) {
                    KBCard(
                        onClick = { selectedKey = null },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_back_to_items),
                            color = KBTextHi,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                } else {
                    TouchKBButton(
                        label = stringResource(R.string.settings_back_to_items),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        onClick = { selectedKey = null }
                    )
                }
                CloudListBody(
                    touch = !FormFactor.isTv,
                    loading = false,
                    rows = cloudFileRowsForItem(selectedItem),
                    busy = busy,
                    message = message,
                    onRowClick = open,
                    onDownload = downloadFile,
                    onDismiss = onDismiss
                )
            }
        } else {
            TorBoxAccountBody(
                touch = !FormFactor.isTv,
                loading = loading,
                rows = items,
                readFailed = readFailed,
                partialLeg = partialLeg,
                deletingKey = deletingKey,
                deleteErrors = deleteErrors,
                restoreRowKey = restoreRowKey,
                query = accountQuery,
                onQueryChange = { accountQuery = it },
                message = message,
                onRestored = { restoreRowKey = null },
                onRefresh = { refreshTick++ },
                onSelect = { item -> if (item.complete) selectedKey = item.key },
                onDelete = { item -> confirming = item },
                onDismiss = onDismiss
            )
        }
    }

    Dialog(onDismissRequest = {
        if (selectedItem != null) {
            restoreRowKey = selectedItem.key
            selectedKey = null
        } else {
            onDismiss()
        }
    }) {
        SettingsModalHold()
        if (FormFactor.isTv) {
            TvKBDialogPanel(
                title = stringResource(R.string.settings_torbox_cloud),
                subtitle = PANEL_SUBTITLE
            ) { body() }
        } else {
            val screenHeight = LocalConfiguration.current.screenHeightDp
            TouchKBDialogPanel(
                title = stringResource(R.string.settings_torbox_cloud),
                subtitle = PANEL_SUBTITLE,
                modifier = Modifier.heightIn(max = (screenHeight * 0.85f).dp)
            ) { body() }
        }
    }

    confirming?.let { item ->
        TorBoxDeleteConfirmDialog(
            item = item,
            deleting = deletingKey == item.key,
            onCancel = {
                confirming = null
                restoreRowKey = item.key
            },
            onConfirm = { performDelete(item) }
        )
    }
}

private const val PANEL_SUBTITLE = "Tap a finished file to play it"

private suspend fun requestFocusWhenReady(requester: FocusRequester) {
    repeat(12) {
        withFrameNanos { }
        if (runCatching { requester.requestFocus() }.getOrDefault(false)) return
    }
}

@Composable
private fun TorBoxAccountBody(
    touch: Boolean,
    loading: Boolean,
    rows: List<TorBoxItem>,
    readFailed: Boolean,
    partialLeg: Boolean,
    deletingKey: String?,
    deleteErrors: Map<String, String>,
    restoreRowKey: String?,
    query: String,
    onQueryChange: (String) -> Unit,
    message: String?,
    onRestored: () -> Unit,
    onRefresh: () -> Unit,
    onSelect: (TorBoxItem) -> Unit,
    onDelete: (TorBoxItem) -> Unit,
    onDismiss: () -> Unit
) {
    val focusers = remember { mutableMapOf<String, FocusRequester>() }
    val searchFocuser = remember { FocusRequester() }
    var focusedRowKey by remember { mutableStateOf<String?>(null) }
    var searchFocused by remember { mutableStateOf(false) }
    val trimmedQuery = query.trim()
    val shown = remember(rows, query) { torBoxAccountRows(rows, query) }
    LaunchedEffect(rows, shown, restoreRowKey) {
        val restoreTarget = restoreRowKey?.takeIf { key -> shown.any { it.key == key } }
        if (restoreTarget != null) {
            val requester = focusers.getOrPut(restoreTarget) { FocusRequester() }
            requestFocusWhenReady(requester)
        } else {
            val focusedShown = focusedRowKey != null && shown.any { it.key == focusedRowKey }
            if (!focusedShown) {
                val firstShown = shown.firstOrNull()?.key
                if (firstShown != null && (trimmedQuery.isBlank() || !searchFocused)) {
                    val requester = focusers.getOrPut(firstShown) { FocusRequester() }
                    requestFocusWhenReady(requester)
                } else if (trimmedQuery.isNotBlank() && !searchFocused) {
                    requestFocusWhenReady(searchFocuser)
                }
            }
        }
        if (restoreRowKey != null) onRestored()
    }
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        ) {
            if (touch) {
                TouchKBTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = stringResource(R.string.settings_search_your_cloud),
                    onClear = { onQueryChange("") },
                    modifier = Modifier.weight(1f)
                )
            } else {
                TvKBTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = stringResource(R.string.settings_search_your_cloud),
                    keepFocusOnDone = true,
                    openKeyboardOnFocus = false,
                    closeKeyboardOnBlur = true,
                    focusRequester = searchFocuser,
                    onFocusChanged = { searchFocused = it },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
        ) {
            Text(
                text = TorBoxManageRules.header(rows, shown.size),
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (touch) {
                TouchKBButton(label = stringResource(R.string.addons_refresh), onClick = onRefresh)
            } else {
                KBCard(onClick = onRefresh) {
                    Text(
                        text = stringResource(R.string.addons_refresh),
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
            }
        }
        if (partialLeg && rows.isNotEmpty() && !loading) {
            Text(
                text = stringResource(R.string.settings_couldnt_read_your_torbox_cloud_check_your),
                color = KBDangerHi,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        when {
            loading -> Text(
                text = stringResource(R.string.settings_reading_your_cloud),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            readFailed && rows.isEmpty() -> Text(
                text = stringResource(R.string.settings_couldnt_read_your_torbox_cloud_check_your),
                color = KBDangerHi,
                style = MaterialTheme.typography.bodyMedium
            )
            rows.isEmpty() -> Text(
                text = stringResource(R.string.settings_nothing_in_your_torbox_cloud_yet),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            shown.isEmpty() -> Text(
                text = stringResource(R.string.settings_torbox_no_items_match, trimmedQuery),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .then(if (touch) Modifier else Modifier.heightIn(max = 400.dp)),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(shown, key = { item -> item.key }) { item ->
                    val focuser = remember(item.key) { focusers.getOrPut(item.key) { FocusRequester() } }
                    TorBoxItemRow(
                        item = item,
                        touch = touch,
                        deleting = deletingKey == item.key,
                        error = deleteErrors[item.key],
                        focuser = focuser,
                        onFocusChange = { focused ->
                            if (focused) {
                                focusedRowKey = item.key
                            } else if (focusedRowKey == item.key) {
                                focusedRowKey = null
                            }
                        },
                        onSelect = { onSelect(item) },
                        onDelete = { onDelete(item) }
                    )
                }
            }
        }
        message?.let { line ->
            Text(
                text = line,
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        Row(
            modifier = Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (touch) {
                TouchKBButton(
                    label = stringResource(R.string.action_close),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDismiss
                )
            } else {
                TvCloseButton(onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun TorBoxItemRow(
    item: TorBoxItem,
    touch: Boolean,
    deleting: Boolean,
    error: String?,
    focuser: FocusRequester,
    onFocusChange: (Boolean) -> Unit = {},
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    val state = TorBoxManageRules.stateLabel(item)
    val meta = "${formatDownloadBytes(item.size)} · " +
        TorBoxManageRules.fileCountLabel(item.fileCount) +
        if (item.complete) "" else " · Not playable yet"
    Column {
        if (touch) {
            val inert = !item.complete || deleting
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(KBShapeRow)
                        .background(
                            if (inert) KBSurfaceRaised.copy(alpha = 0.5f) else KBSurfaceRaised,
                            KBShapeRow
                        )
                        .border(
                            1.dp,
                            if (inert) KBTextLo.copy(alpha = 0.16f) else KBTextLo.copy(alpha = 0.22f),
                            KBShapeRow
                        )
                        .clickable(enabled = !inert, onClick = onSelect)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = item.name,
                        color = if (inert) KBTextLo else KBTextHi,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_torbox_file_line,
                            item.kind.chip,
                            state,
                            meta
                        ),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                TouchKBButton(
                    label = if (deleting) stringResource(R.string.settings_deleting) else stringResource(R.string.settings_delete),
                    danger = true,
                    enabled = !deleting,
                    onClick = onDelete
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                KBCard(
                    onClick = { if (item.complete && !deleting) onSelect() },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focuser)
                        .onFocusChanged { onFocusChange(it.isFocused) }
                ) {
                    Column {
                        Text(
                            text = item.name,
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = item.kind.chip,
                                color = KBAccent,
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = state,
                                color = KBTextLo,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Text(
                            text = meta,
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                KBCard(
                    onClick = { if (!deleting) onDelete() },
                    modifier = Modifier.width(112.dp)
                ) {
                    Text(
                        text = if (deleting) stringResource(R.string.settings_deleting) else stringResource(R.string.settings_delete),
                        color = if (deleting) KBTextLo else KBDangerHi,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                    )
                }
            }
        }
        error?.let { line ->
            Text(
                text = line,
                color = KBDangerHi,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
        }
    }
}

@Composable
private fun TorBoxDeleteConfirmDialog(
    item: TorBoxItem,
    deleting: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { requestFocusWhenReady(cancelFocus) }
    Dialog(onDismissRequest = onCancel) {
        SettingsModalHold()
        val content: @Composable () -> Unit = {
            Column {
                Text(
                    text = TorBoxManageRules.deleteConfirmBody(item),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 10.dp)
                ) {
                    if (FormFactor.isTv) {
                        KBCard(
                            onClick = onCancel,
                            modifier = Modifier.weight(1f).focusRequester(cancelFocus)
                        ) {
                            Text(
                                text = stringResource(R.string.rating_cancel),
                                color = KBTextHi,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                        KBCard(
                            onClick = { if (!deleting) onConfirm() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = if (deleting) stringResource(R.string.settings_deleting) else stringResource(R.string.settings_delete),
                                color = if (deleting) KBTextLo else KBDangerHi,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                    } else {
                        TouchKBButton(
                            label = stringResource(R.string.rating_cancel),
                            modifier = Modifier.weight(1f),
                            onClick = onCancel
                        )
                        TouchKBButton(
                            label = if (deleting) stringResource(R.string.settings_deleting) else stringResource(R.string.settings_delete),
                            enabled = !deleting,
                            modifier = Modifier.weight(1f),
                            onClick = onConfirm
                        )
                    }
                }
            }
        }
        if (FormFactor.isTv) {
            TvKBDialogPanel(title = stringResource(R.string.settings_delete_from_torbox)) { content() }
        } else {
            TouchKBDialogPanel(title = stringResource(R.string.settings_delete_from_torbox)) { content() }
        }
    }
}

/** The list itself, shared by both form factors. */
@Composable
internal fun CloudListBody(
    touch: Boolean,
    loading: Boolean,
    rows: List<CloudFileRow>,
    busy: Boolean,
    message: String?,
    onRowClick: (CloudFileRow) -> Unit,
    onDownload: ((CloudFileRow) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    // Dialog-local, both of them: they reset when the dialog closes, and neither
    // touches the fetch - search and sort are over rows already in memory (F2,
    // F3, §3).
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(CloudFileSort.NEWEST) }
    // What the list actually draws. Keyed on all three so a new answer from
    // TorBox re-filters with the query that is on screen.
    val shown = remember(query, rows, sort) { cloudFileListRows(rows, query, sort) }

    Column {
        // F1: ONE compact controls row above the list, in the shared body so
        // both form factors get it. Unweighted, and above the list the weight
        // fix makes flexible: the panel's 560dp still goes to rows, not chrome.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        ) {
            if (touch) {
                TouchKBTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.settings_search_files),
                    onClear = { query = "" },
                    modifier = Modifier.weight(1f)
                )
            } else {
                TvKBTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.settings_search_files),
                    // Manual IME, like the guide's overlay: a modal dialog must
                    // keep the list reachable, so focus alone never opens the
                    // full-screen leanback keyboard - OK starts editing, a
                    // D-pad move ends it (see KBTextField).
                    keepFocusOnDone = true,
                    openKeyboardOnFocus = false,
                    closeKeyboardOnBlur = true,
                    modifier = Modifier.weight(1f)
                )
            }
            if (touch) {
                TouchKBButton(
                    label = stringResource(R.string.settings_sort_label, sort.label)
                ) { sort = sort.next() }
            } else {
                SortCard(
                    label = stringResource(R.string.settings_sort_label, sort.label)
                ) { sort = sort.next() }
            }
        }

        when {
            loading -> Text(
                text = stringResource(R.string.settings_reading_your_cloud),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )

            rows.isEmpty() -> Text(
                text = stringResource(R.string.settings_nothing_in_your_torbox_cloud_yet_or),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )

            // F4: the query matched nothing. Distinct from an empty cloud, and
            // the controls and CLOSE stay where they are - a search that comes
            // back empty must not look like a broken dialog.
            shown.isEmpty() -> Text(
                text = stringResource(
                    R.string.settings_torbox_no_files_match,
                    query.trim()
                ),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )

            // The list is what flexes, so a full list (or a message line, or a
            // wrapped subtitle) shrinks it rather than pushing CLOSE out of the
            // panel - the field photo had the button cut in half at the bottom
            // edge. `fill = false` keeps a short list short; the 400dp cap is
            // unchanged.
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .then(if (touch) Modifier else Modifier.heightIn(max = 400.dp)),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(shown, key = { row ->
                    "${if (row.isWeb) "web" else "torrent"}:${row.torrentId}:${row.fileId}"
                }) { row ->
                    CloudFileTile(
                        row = row,
                        touch = touch,
                        onDownload = if (touch) onDownload?.let { { it(row) } } else null,
                        enabled = row.title != null && !busy,
                        onClick = { onRowClick(row) }
                    )
                }
            }
        }

        message?.let { line ->
            Text(
                text = line,
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Row(
            modifier = Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (touch) {
                TouchKBButton(
                    label = stringResource(R.string.action_close),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDismiss
                )
            } else {
                TvCloseButton(onClick = onDismiss)
            }
        }
    }
}

/**
 * The sort cycle, on the TV's focus surface: the label IS the current mode, so
 * the control says what it is showing without a menu.
 */
@Composable
private fun SortCard(label: String, onClick: () -> Unit) {
    KBCard(onClick = onClick) {
        Text(
            text = label,
            color = KBTextHi,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}

/** The TV panel's CLOSE: the same press surface its rows use. */
@Composable
private fun TvCloseButton(onClick: () -> Unit) {
    KBCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.action_close),
            color = KBTextHi,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
        )
    }
}

/** One file the dialog can list, with what its name says about it. */
internal data class CloudFileRow(
    val torrentId: Long,
    val fileId: Int,
    val torrentName: String,
    val fileName: String,
    val title: String?,
    val season: Int?,
    val episode: Int?,
    val episodeEnd: Int?,
    /** The file's size in bytes, or 0 when TorBox's answer omitted it. */
    val size: Long = 0L,
    /** True when this file belongs to a web download, not a torrent. */
    val isWeb: Boolean = false
) {
    /**
     * The episode the file states, in the subtitle's own format, or null when it
     * states none.
     *
     * One spelling shared by the row's second line and the search: a viewer who
     * types "s01e08" is typing what they can see.
     */
    val episodeText: String?
        get() = when {
            season != null && episode != null && episodeEnd != null && episodeEnd > episode ->
                "S%02dE%02d-%02d".format(season, episode, episodeEnd)
            season != null && episode != null -> "S%02dE%02d".format(season, episode)
            episode != null && episodeEnd != null && episodeEnd > episode ->
                "E%02d-%02d".format(episode, episodeEnd)
            episode != null -> "E%02d".format(episode)
            else -> null
        }

    /** The second line: the title and the episode the file states, or its raw state. */
    val subtitle: String
        get() {
            val name = title ?: return "Not recognised — no action"
            // F5: an episode play and a title-only open say different things,
            // never the same bare "Ready".
            val action = if (episodeText != null) "Play episode" else "Open title"
            return "$name · ${episodeText ?: "title only"} · $action"
        }
}

/**
 * The order the cloud list can be shown in, cycled by the one sort control
 * (spec F3).
 *
 * [NEWEST] is the order TorBox returns - newest torrent first - so the default
 * view is exactly what it was before sorting existed. Date-added ordering is
 * not here: [TorBoxClient.CloudTorrent] carries no date, so that needs the
 * client (spec F5), not a comparator.
 */
internal enum class CloudFileSort(val label: String) {
    // F6: the API order is not a date; name what it actually is.
    NEWEST("TorBox order"),
    NAME("Name"),
    EPISODE("Episode"),
    LARGEST("Largest");

    /** The next mode in the cycle: NEWEST → NAME → EPISODE → LARGEST → NEWEST. */
    fun next(): CloudFileSort = entries[(ordinal + 1) % entries.size]
}

/**
 * Account-level search over fetched rows: trimmed, case-insensitive substring
 * of the item name. Empty query returns the original order unchanged.
 */
internal fun torBoxAccountRows(rows: List<TorBoxItem>, query: String): List<TorBoxItem> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return rows
    // F6: account search covers files INSIDE packs, not the item name only.
    return rows.filter { item ->
        item.name.lowercase().contains(needle) ||
            item.files.any { file -> file.name.lowercase().contains(needle) }
    }
}

/**
 * The rows the list SHOWS: [rows] narrowed by [query], in [sort] order.
 *
 * Pure, in memory, and over rows the dialog already holds (F2, F3): a search
 * never re-fetches, and the default `("", NEWEST)` is the list exactly as it
 * arrived. A query matches when it is a substring - case-insensitive and
 * trimmed - of the title, the file name, the torrent name, or the episode span
 * the subtitle prints.
 */
internal fun cloudFileListRows(
    rows: List<CloudFileRow>,
    query: String,
    sort: CloudFileSort
): List<CloudFileRow> {
    val needle = query.trim().lowercase()
    val matched = if (needle.isEmpty()) {
        rows
    } else {
        rows.filter { row ->
            row.title?.lowercase()?.contains(needle) == true ||
                row.fileName.lowercase().contains(needle) ||
                row.torrentName.lowercase().contains(needle) ||
                row.episodeText?.lowercase()?.contains(needle) == true
        }
    }
    return when (sort) {
        // The order they arrived in: today's default, untouched.
        CloudFileSort.NEWEST -> matched
        // A-Z on what the row calls itself, the same fallback its subtitle uses.
        CloudFileSort.NAME -> matched.sortedBy { (it.title ?: it.torrentName).lowercase() }
        // One episode's files together: title, then season, then episode. An
        // untitled row - and, within a title, a file that names no episode -
        // sorts last, because there is nothing to order it by.
        CloudFileSort.EPISODE -> matched.sortedWith(
            compareBy<CloudFileRow> { it.title == null }
                .thenBy { it.title?.lowercase() ?: "" }
                .thenBy { it.season == null }
                .thenBy { it.season ?: Int.MAX_VALUE }
                .thenBy { it.episode == null }
                .thenBy { it.episode ?: Int.MAX_VALUE }
                .thenBy { it.fileName.lowercase() }
        )
        // Biggest first; a size TorBox did not send (0) has no place in a size
        // order, so it goes last rather than first.
        CloudFileSort.LARGEST -> matched.sortedWith(
            compareBy<CloudFileRow> { it.size == 0L }.thenByDescending { it.size }
        )
    }
}

/**
 * The account's finished, PLAYABLE files, newest torrent first as the API
 * returns them (F2a), with a file that names nothing kept visible and raw (T5).
 *
 * Only containers the picker would offer are listed (the shared
 * [TorBoxCloudRules.isVideo] rule): a screenshot, an .nfo or a .txt can never
 * play, and a tap on one only opens the title its .mkv sibling already opens -
 * so it is noise in a list whose job is "is my file here, and where does it
 * play". Unlike the picker there is no `ifEmpty` fallback here: a torrent with
 * nothing playable contributes no rows rather than a row that cannot play.
 *
 * Pure, so the parse and the "which files are even listed" rule are pinned by a
 * JVM test rather than by a device.
 */
internal fun cloudFileRows(
    torrents: List<TorBoxClient.CloudTorrent>
): List<CloudFileRow> = torrents
    // A file still downloading is hidden here exactly as it is in the picker
    // (spec F0e/T4): this list exists to find what can be played.
    .filter { it.complete }
    .flatMap { torrent ->
        val parsed = TorBoxCloudRules.parseName(torrent.name)
        torrent.files
            .filter { TorBoxCloudRules.isVideo(it.name) }
            .map { file ->
                val span = TorBoxCloudRules.fileSpan(torrent.name, file.name)
                CloudFileRow(
                    torrentId = torrent.id,
                    fileId = file.id,
                    torrentName = torrent.name,
                    fileName = file.name,
                    title = parsed?.title,
                    season = span?.season,
                    episode = span?.start,
                    episodeEnd = span?.end,
                    size = file.size
                )
            }
    }

/** The playable files of one ready account item (torrent or web download). */
internal fun cloudFileRowsForItem(item: TorBoxItem): List<CloudFileRow> {
    if (!item.complete) return emptyList()
    val parsed = TorBoxCloudRules.parseName(item.name)
    return item.files
        .filter { TorBoxCloudRules.isVideo(it.name) }
        .map { file ->
            val span = TorBoxCloudRules.fileSpan(item.name, file.name)
            CloudFileRow(
                torrentId = item.id,
                fileId = file.id,
                torrentName = item.name,
                fileName = file.name,
                title = parsed?.title,
                season = span?.season,
                episode = span?.start,
                episodeEnd = span?.end,
                size = file.size,
                isWeb = item.kind == TorBoxItemKind.WEB
            )
        }
}

@Composable
private fun CloudFileTile(
    row: CloudFileRow,
    touch: Boolean,
    enabled: Boolean,
    onDownload: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    if (!enabled) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(KBShapeRow)
                .background(KBSurfaceRaised.copy(alpha = 0.5f), KBShapeRow)
                .border(1.dp, KBTextLo.copy(alpha = 0.16f), KBShapeRow)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = row.fileName,
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = row.subtitle,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        return
    }
    if (touch) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(KBShapeRow)
                .background(KBSurfaceRaised, KBShapeRow)
                .border(1.dp, KBTextLo.copy(alpha = 0.22f), KBShapeRow)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = row.fileName,
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = row.subtitle,
                color = KBAccent,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
            onDownload?.let { action ->
                Text(
                    text = stringResource(R.string.download_action_download),
                    color = KBAccent,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .clickable(onClick = action)
                )
            }
        }
        return
    }
    KBCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column {
            Text(
                text = row.fileName,
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = row.subtitle,
                color = KBAccent,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}
