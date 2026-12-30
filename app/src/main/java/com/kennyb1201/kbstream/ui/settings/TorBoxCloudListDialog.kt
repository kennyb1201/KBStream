package com.kennyb1201.kbstream.ui.settings

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.data.debrid.CloudMatch
import com.kennyb1201.kbstream.data.debrid.CloudMatchConfidence
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudCache
import com.kennyb1201.kbstream.data.debrid.TorBoxCopy
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudPicker
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudRules
import com.kennyb1201.kbstream.data.debrid.TorBoxItem
import com.kennyb1201.kbstream.data.debrid.TorBoxItemKind
import com.kennyb1201.kbstream.data.debrid.TorBoxManageRules
import com.kennyb1201.kbstream.data.debrid.TorBoxDeleteTracker
import com.kennyb1201.kbstream.data.debrid.TorBoxHiddenFiles
import com.kennyb1201.kbstream.data.debrid.TorBoxWriteIdentity
import com.kennyb1201.kbstream.data.debrid.TorBoxWriteResult
import com.kennyb1201.kbstream.data.download.formatDownloadBytes
import com.kennyb1201.kbstream.data.reporting.TorBoxDiagnostics
import com.kennyb1201.kbstream.ui.components.KBDialogPanel as TvKBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.maskCredentialText
import com.kennyb1201.kbstream.ui.components.KBTextField as TvKBTextField
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBModalSheet
import com.kennyb1201.kbstream.ui.components.touch.KBSheetContent
import com.kennyb1201.kbstream.ui.components.touch.KBSheetRow
import com.kennyb1201.kbstream.ui.components.touch.KBTextField as TouchKBTextField
import com.kennyb1201.kbstream.ui.components.touch.TouchDialogHost
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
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
    var failedLegs by remember { mutableStateOf("") }
    var torrents by remember { mutableStateOf<List<TorBoxClient.CloudTorrent>>(emptyList()) }
    var webDownloads by remember {
        mutableStateOf<List<TorBoxClient.CloudWebDownload>>(emptyList())
    }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var confirming by remember { mutableStateOf<TorBoxItem?>(null) }
    // D6: pending/in-flight/outcomes live in the process-scoped tracker, so a
    // dismissed dialog still resolves its delete and reports it on next open.
    val pendingDeletes by TorBoxDeleteTracker.pending.collectAsStateWithLifecycle()
    val inFlightDeletes by TorBoxDeleteTracker.inFlight.collectAsStateWithLifecycle()
    val deleteOutcomes by TorBoxDeleteTracker.outcomes.collectAsStateWithLifecycle()
    val busyDeleteKeys = pendingDeletes.map { it.key }.toSet() + inFlightDeletes
    var deleteErrors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var restoreRowKey by remember { mutableStateOf<String?>(null) }
    var restoreFallbackKey by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    var deleteDiag by remember { mutableStateOf("-") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // D5: local hidden file keys (emulated file-level delete; TorBox only
    // deletes whole items).
    var hiddenFileKeys by remember { mutableStateOf(TorBoxHiddenFiles.hidden(context)) }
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
        val torrentFailure = TorBoxCloudCache.lastTorrentFailure
        val webFailure = TorBoxCloudCache.lastWebFailure
        readFailed = TorBoxCloudCache.lastTorrentReadFailed ||
            TorBoxCloudCache.lastWebReadFailed
        partialLeg = TorBoxCloudCache.lastTorrentReadFailed ||
            TorBoxCloudCache.lastWebReadFailed ||
            TorBoxCloudCache.lastTorrentTruncated ||
            TorBoxCloudCache.lastWebTruncated ||
            torrentFailure != null || webFailure != null
        // A5/B1: name the leg(s) that failed or truncated, using the same
        // labels each account row already carries, plus the failure reason.
        failedLegs = buildList {
            if (TorBoxCloudCache.lastTorrentReadFailed ||
                TorBoxCloudCache.lastTorrentTruncated ||
                torrentFailure != null
            ) {
                add(TorBoxItemKind.TORRENT.chip)
                torrentFailure?.let { add(it.shortLabel()) }
            }
            if (TorBoxCloudCache.lastWebReadFailed ||
                TorBoxCloudCache.lastWebTruncated ||
                webFailure != null
            ) {
                add(TorBoxItemKind.WEB.chip)
                webFailure?.let { add(it.shortLabel()) }
            }
        }.joinToString(" · ")
        loading = false
        val items = TorBoxManageRules.items(freshTorrents, freshWeb)
        TorBoxDiagnostics.cloud(
            items = items.size,
            torrents = freshTorrents.size,
            webdlCount = freshWeb.size,
            bytes = TorBoxManageRules.listedBytes(items),
            delete = deleteDiag,
            torrentRead = TorBoxCloudCache.torrentReadOutcome(),
            webRead = TorBoxCloudCache.webReadOutcome()
        )
    }

    val items = remember(torrents, webDownloads) {
        TorBoxManageRules.items(torrents, webDownloads)
    }
    val selectedItem = items.firstOrNull { it.key == selectedKey }

    // F2: after a delete or refresh, focus lands on the nearest surviving row,
    // never item one.
    fun neighborRowKey(targetKey: String): String? {
        val current = torBoxAccountRows(items, accountQuery)
        val index = current.indexOfFirst { it.key == targetKey }
        if (index < 0) return null
        return current.getOrNull(index + 1)?.key ?: current.getOrNull(index - 1)?.key
    }

    // D6: report outcomes the previous dialog session (or this one) observed.
    LaunchedEffect(deleteOutcomes) {
        if (deleteOutcomes.isEmpty()) return@LaunchedEffect
        val fresh = deleteOutcomes
        TorBoxDeleteTracker.acknowledge(fresh.map { it.id }.toSet())
        fresh.forEach { outcome ->
            val item = outcome.item
            when (val result = outcome.result) {
                TorBoxWriteResult.Ok -> {
                    val nearest = neighborRowKey(item.key)
                    torrents = torrents.filterNot {
                        item.kind == TorBoxItemKind.TORRENT && it.id == item.id
                    }
                    webDownloads = webDownloads.filterNot {
                        item.kind == TorBoxItemKind.WEB && it.id == item.id
                    }
                    if (selectedKey == item.key) selectedKey = null
                    restoreRowKey = nearest.takeIf { selectedKey == null }
                    deleteDiag = "ok"
                    message = kbResources.getString(R.string.download_state_deleted)
                    refreshTick++
                }
                is TorBoxWriteResult.Refused -> {
                    val code = TorBoxManageRules.sanitizeCode(result.code)
                    deleteDiag = "fail:$code"
                    deleteErrors = deleteErrors + (
                        item.key to TorBoxManageRules.deleteErrorLine(result.code)
                    )
                    restoreRowKey = item.key
                    // E2: a stale/reused id refreshes the list instead of
                    // leaving the row pointing at another account item.
                    if (result.code == "STALE_ITEM") refreshTick++
                }
                TorBoxWriteResult.Unknown -> {
                    deleteDiag = "fail:UNKNOWN"
                    deleteErrors = deleteErrors + (
                        item.key to TorBoxManageRules.deleteErrorLine("UNKNOWN")
                    )
                    restoreRowKey = item.key
                    restoreFallbackKey = neighborRowKey(item.key)
                    // D3: drop held rows and re-read so a landed delete cannot
                    // paint as present; the fresh read is authoritative.
                    refreshTick++
                }
            }
        }
    }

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
                    maskCredentialText(row.torrentName)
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
                    isWeb = row.isWeb,
                    year = row.year,
                    torrentHash = row.torrentHash,
                    confidence = cloudRowConfidence(row)
                )
            )
        }
    }

    // G5: download-to-device door at item and file level (phone only; manager
    // gates TV, kids, space and enqueue identity, and resolves the cloud ref to
    // a real URL before anything is stored).
    val enqueueCloudRow: suspend (CloudFileRow) ->
        com.kennyb1201.kbstream.data.download.DownloadEnqueueResult = { row ->
        val stream = TorBoxCloudPicker.rowStream(
            CloudMatch(
                torrentId = row.torrentId,
                fileId = row.fileId,
                torrentName = row.torrentName,
                fileName = row.fileName,
                size = row.size,
                isWeb = row.isWeb,
                year = row.year,
                torrentHash = row.torrentHash,
                confidence = cloudRowConfidence(row)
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
        com.kennyb1201.kbstream.data.download.DownloadsManager
            .enqueue(context, stream, target)
    }
    val downloadFile: (CloudFileRow) -> Unit = { row ->
        scope.launch {
            message = when (val result = enqueueCloudRow(row)) {
                is com.kennyb1201.kbstream.data.download.DownloadEnqueueResult.Started -> null
                is com.kennyb1201.kbstream.data.download.DownloadEnqueueResult.Refused -> result.reason
            }
        }
    }
    val downloadItem: (TorBoxItem) -> Unit = { item ->
        scope.launch {
            val files = cloudFileRowsForItem(item)
            if (!item.complete || files.isEmpty()) {
                message = TorBoxCopy.text(
                    R.string.torbox_no_playable_download,
                    "No playable video files to download in this item."
                )
                return@launch
            }
            var refusal: String? = null
            for (file in files) {
                val result = enqueueCloudRow(file)
                if (result is com.kennyb1201.kbstream.data.download.DownloadEnqueueResult.Refused) {
                    refusal = result.reason
                    break
                }
            }
            message = refusal
        }
    }

    val performDelete: (TorBoxItem) -> Unit = performDelete@{ item ->
        // D6: a second press on a deleting row is a no-op with busy paint.
        if (TorBoxDeleteTracker.isBusy(item.key)) return@performDelete
        // A2: pin the profile and key at press time, before the write can run.
        val identity = TorBoxWriteIdentity.capture(context)
        confirming = null
        deleteErrors = deleteErrors - item.key
        message = null
        // D5/D6: the account write commits after the undo window, in a
        // process-scoped coroutine so dismissing this dialog cannot cancel it.
        TorBoxDeleteTracker.schedule(item) {
            TorBoxClient.deleteAccountItem(context, item, identity)
        }
    }

    val body: @Composable ColumnScope.() -> Unit = {
        if (selectedItem != null) {
            val allFiles = remember(selectedItem) { cloudFileRowsForItem(selectedItem) }
            val visibleFiles = remember(selectedItem, hiddenFileKeys) {
                cloudFileRowsForItem(selectedItem).filterNot { row ->
                    TorBoxHiddenFiles.key(selectedItem, row.fileName, row.fileId) in hiddenFileKeys
                }
            }
            val fileBackFocus = remember(selectedItem.key) { FocusRequester() }
            var fileRestoreKey by remember(selectedItem.key) { mutableStateOf<String?>(null) }
            Column(
                modifier = if (FormFactor.isTv) Modifier else Modifier.weight(1f, fill = false)
            ) {
                if (FormFactor.isTv) {
                    KBCard(
                        onClick = {
                            restoreRowKey = selectedItem.key
                            selectedKey = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .focusRequester(fileBackFocus)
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
                        onClick = {
                            restoreRowKey = selectedItem.key
                            selectedKey = null
                        }
                    )
                }
                CloudListBody(
                    touch = !FormFactor.isTv,
                    loading = false,
                    rows = visibleFiles,
                    busy = busy,
                    message = message,
                    onRowClick = open,
                    onDownload = downloadFile,
                    onDeleteFile = { row ->
                        // F2: focus moves to the nearest surviving file row,
                        // never back to row one.
                        val index = visibleFiles.indexOfFirst { candidate ->
                            candidate.fileId == row.fileId && candidate.torrentId == row.torrentId
                        }
                        fileRestoreKey = visibleFiles.getOrNull(index + 1)?.let(::cloudRowKey)
                            ?: visibleFiles.getOrNull(index - 1)?.let(::cloudRowKey)
                        // D5: a single file hides without removing the item or
                        // its sibling files (TorBox cannot delete one file).
                        hiddenFileKeys = TorBoxHiddenFiles.hide(
                            context,
                            selectedItem,
                            row.fileId,
                            row.fileName
                        )
                        message = kbResources.getString(R.string.download_state_deleted)
                    },
                    onDismiss = onDismiss,
                    entryFocus = if (FormFactor.isTv) fileBackFocus else null,
                    entryKey = selectedItem.key,
                    restoreRowKey = fileRestoreKey,
                    onRestored = { fileRestoreKey = null },
                    emptyText = if (selectedItem.complete && allFiles.isEmpty()) {
                        // Batch F5: a complete item with only non-video files
                        // says that, never the empty-cloud line.
                        TorBoxCopy.text(
                            R.string.torbox_no_playable_files,
                            "No playable video files in this item."
                        )
                    } else {
                        null
                    }
                )
            }
        } else {
            TorBoxAccountBody(
                touch = !FormFactor.isTv,
                loading = loading,
                rows = items,
                readFailed = readFailed,
                partialLeg = partialLeg,
                failedLegs = failedLegs,
                busyDeleteKeys = busyDeleteKeys,
                pendingDeletes = pendingDeletes,
                deleteErrors = deleteErrors,
                restoreRowKey = restoreRowKey,
                restoreFallbackKey = restoreFallbackKey,
                query = accountQuery,
                onQueryChange = { accountQuery = it },
                message = message,
                onRestored = {
                    restoreRowKey = null
                    restoreFallbackKey = null
                },
                onRefresh = { refreshTick++ },
                onUndo = { item ->
                    if (TorBoxDeleteTracker.undo(item.key)) {
                        restoreRowKey = item.key
                    }
                },
                onDownload = downloadItem,
                onSelect = { item -> if (item.complete) selectedKey = item.key },
                onDelete = { item -> confirming = item },
                onDismiss = onDismiss
            )
        }
    }

    val dismissRequest: () -> Unit = {
        if (selectedItem != null) {
            restoreRowKey = selectedItem.key
            selectedKey = null
        } else {
            onDismiss()
        }
    }
    val dialogContent: @Composable () -> Unit = {
        SettingsModalHold()
        if (FormFactor.isTv) {
            TvKBDialogPanel(
                title = stringResource(R.string.settings_torbox_cloud),
                subtitle = TorBoxCopy.text(
                    R.string.torbox_cloud_panel_subtitle,
                    PANEL_SUBTITLE
                )
            ) { body() }
        } else {
            val screenHeight = LocalConfiguration.current.screenHeightDp
            val panelCap = (screenHeight * CLOUD_PANEL_HEIGHT_FRACTION).dp
            TouchKBDialogPanel(
                title = stringResource(R.string.settings_torbox_cloud),
                subtitle = TorBoxCopy.text(
                    R.string.torbox_cloud_panel_subtitle,
                    PANEL_SUBTITLE
                ),
                modifier = Modifier.heightIn(max = panelCap),
                maxHeight = panelCap
            ) { body() }
        }
    }
    if (FormFactor.isTv) {
        Dialog(onDismissRequest = dismissRequest) { dialogContent() }
    } else {
        TouchDialogHost(onDismissRequest = dismissRequest) { dialogContent() }
    }

    confirming?.let { item ->
        TorBoxDeleteConfirmDialog(
            item = item,
            deleting = item.key in busyDeleteKeys,
            onCancel = {
                confirming = null
                restoreRowKey = item.key
            },
            onConfirm = { performDelete(item) }
        )
    }
}

private const val PANEL_SUBTITLE = "Tap a finished file to play it"

/**
 * Phone list dialogs can use nearly the whole safe viewport: the shared touch
 * panel's 500dp ceiling leaves more than half of a 917dp phone as blank screen
 * behind a long cloud list. Keep the same 92% fraction the panel already treats
 * as its safe cap, while TouchDialogHost keeps the 12dp gutter, safe areas and
 * IME padding around it (about 844dp on a 917dp phone).
 */
private const val CLOUD_PANEL_HEIGHT_FRACTION = 0.92f

private suspend fun requestFocusWhenReady(requester: FocusRequester) {
    // F1: the review dialog's proven discipline. Window focus is handed over by
    // the window manager, not by composition, so a slow TV can miss a short
    // frame budget while the dialog window is not focused yet. Retry until the
    // request succeeds; the 600-frame stop is only a safety bound.
    var attempts = 0
    while (attempts < FOCUS_LANDING_MAX_ATTEMPTS) {
        withFrameNanos { }
        attempts++
        if (runCatching { requester.requestFocus() }.getOrDefault(false)) {
            Log.i(FOCUS_TAG, "focus landed after $attempts frame(s)")
            return
        }
    }
    Log.w(FOCUS_TAG, "focus never landed in $attempts frames")
}

private const val FOCUS_TAG = "TORBOX_CLOUD"

/** F1: the review dialog's 600-frame landing bound, shared discipline. */
private const val FOCUS_LANDING_MAX_ATTEMPTS = 600

@Composable
private fun ColumnScope.TorBoxAccountBody(
    touch: Boolean,
    loading: Boolean,
    rows: List<TorBoxItem>,
    readFailed: Boolean,
    partialLeg: Boolean,
    failedLegs: String,
    busyDeleteKeys: Set<String>,
    pendingDeletes: List<TorBoxItem>,
    deleteErrors: Map<String, String>,
    restoreRowKey: String?,
    restoreFallbackKey: String? = null,
    query: String,
    onQueryChange: (String) -> Unit,
    message: String?,
    onRestored: () -> Unit,
    onRefresh: () -> Unit,
    onUndo: (TorBoxItem) -> Unit,
    onDownload: ((TorBoxItem) -> Unit)? = null,
    onSelect: (TorBoxItem) -> Unit,
    onDelete: (TorBoxItem) -> Unit,
    onDismiss: () -> Unit
) {
    val focusers = remember { mutableMapOf<String, FocusRequester>() }
    val searchFocuser = remember { FocusRequester() }
    val refreshFocuser = remember { FocusRequester() }
    val closeFocuser = remember { FocusRequester() }
    var focusedRowKey by remember { mutableStateOf<String?>(null) }
    var focusedControlKey by remember { mutableStateOf<String?>(null) }
    var searchFocused by remember { mutableStateOf(false) }
    val trimmedQuery = query.trim()
    val shown = remember(rows, query) { torBoxAccountRows(rows, query) }
    LaunchedEffect(rows, shown, restoreRowKey, restoreFallbackKey) {
        if (touch) {
            if (restoreRowKey != null || restoreFallbackKey != null) onRestored()
            return@LaunchedEffect
        }
        val restoreTarget = restoreRowKey?.takeIf { key -> shown.any { it.key == key } }
            ?: restoreFallbackKey?.takeIf { key -> shown.any { it.key == key } }
        if (restoreTarget != null) {
            val requester = focusers.getOrPut(restoreTarget) { FocusRequester() }
            requestFocusWhenReady(requester)
            focusedRowKey = restoreTarget
            focusedControlKey = null
        } else {
            val focusedShown = focusedRowKey != null && shown.any { it.key == focusedRowKey }
            // F2: a refresh that lands while Refresh/Close holds focus must not
            // pull focus to row one. Only an initial open (no control focus)
            // chooses the first row.
            val controlHoldsFocus = focusedControlKey != null && !searchFocused
            if (!focusedShown && !controlHoldsFocus) {
                val firstShown = shown.firstOrNull()?.key
                if (firstShown != null && (trimmedQuery.isBlank() || !searchFocused)) {
                    val requester = focusers.getOrPut(firstShown) { FocusRequester() }
                    requestFocusWhenReady(requester)
                } else if (trimmedQuery.isNotBlank() && !searchFocused) {
                    requestFocusWhenReady(searchFocuser)
                } else if (firstShown == null && !loading && !searchFocused) {
                    // F1: an empty cloud still lands on a named control.
                    requestFocusWhenReady(closeFocuser)
                }
            }
        }
        if (restoreRowKey != null || restoreFallbackKey != null) onRestored()
    }
    Column(
        modifier = if (touch) Modifier.weight(1f, fill = false) else Modifier
    ) {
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
                    onFocusChanged = { focused ->
                        searchFocused = focused
                        focusedControlKey = if (focused) "search" else {
                            if (focusedControlKey == "search") null else focusedControlKey
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (touch) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            ) {
                Text(
                    text = TorBoxManageRules.header(rows, shown.size),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                TouchKBButton(
                    label = stringResource(R.string.addons_refresh),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onRefresh
                )
            }
        } else {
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
                KBCard(
                    onClick = onRefresh,
                    modifier = Modifier
                        .focusRequester(refreshFocuser)
                        .onFocusChanged { focusState ->
                            focusedControlKey = if (focusState.isFocused) "refresh" else {
                                if (focusedControlKey == "refresh") null else focusedControlKey
                            }
                        }
                ) {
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
            val base = stringResource(R.string.settings_couldnt_read_your_torbox_cloud_check_your)
            Text(
                text = if (failedLegs.isBlank()) base else "$base ($failedLegs)",
                color = KBDangerHi,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        // D5: whole-item delete commits only after this undo window closes.
        pendingDeletes.forEach { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            ) {
                Text(
                    text = maskCredentialText(item.name),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (touch) {
                    TouchKBButton(
                        label = stringResource(R.string.app_undo),
                        onClick = { onUndo(item) }
                    )
                } else {
                    KBCard(onClick = { onUndo(item) }) {
                        Text(
                            text = stringResource(R.string.app_undo),
                            color = KBTextHi,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
        when {
            loading -> Text(
                text = stringResource(R.string.settings_reading_your_cloud),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            readFailed && rows.isEmpty() -> {
                val base = stringResource(
                    R.string.settings_couldnt_read_your_torbox_cloud_check_your
                )
                Text(
                    text = if (failedLegs.isBlank()) base else "$base ($failedLegs)",
                    color = KBDangerHi,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }
                )
            }
            rows.isEmpty() -> Text(
                text = stringResource(R.string.settings_nothing_in_your_torbox_cloud_yet),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            shown.isEmpty() -> Text(
                text = stringResource(R.string.settings_torbox_no_items_match, trimmedQuery),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .then(if (touch) Modifier else Modifier.heightIn(max = 400.dp)),
                verticalArrangement = Arrangement.spacedBy(if (touch) 4.dp else 6.dp)
            ) {
                items(shown, key = { item -> item.key }) { item ->
                    val focuser = remember(item.key) { focusers.getOrPut(item.key) { FocusRequester() } }
                    TorBoxItemRow(
                        item = item,
                        touch = touch,
                        deleting = item.key in busyDeleteKeys,
                        error = deleteErrors[item.key],
                        focuser = focuser,
                        onFocusChange = { focused ->
                            if (focused) {
                                focusedRowKey = item.key
                                focusedControlKey = null
                            } else if (focusedRowKey == item.key) {
                                focusedRowKey = null
                            }
                        },
                        onDownload = if (touch) onDownload?.let { action ->
                            { action(item) }
                        } else null,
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
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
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
                TvCloseButton(
                    onClick = onDismiss,
                    focusRequester = closeFocuser,
                    onFocusChanged = { focused ->
                        focusedControlKey = if (focused) "close" else {
                            if (focusedControlKey == "close") null else focusedControlKey
                        }
                    }
                )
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
    onDownload: (() -> Unit)? = null,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by remember(item.key) { mutableStateOf(false) }
    var actionsOpen by remember(item.key) { mutableStateOf(false) }
    val shownName = if (expanded) item.name else maskCredentialText(item.name)
    val rawState = TorBoxManageRules.stateLabel(item)
    val state = if (!item.complete && item.progress > 0.0 && !rawState.contains("%")) {
        "$rawState ${(item.progress.coerceIn(0.0, 1.0) * 100).toInt()}%"
    } else {
        rawState
    }
    // F5: a size TorBox did not send (0) is unknown, never painted as 0 B.
    val sizeText = if (item.size > 0L) {
        formatDownloadBytes(item.size)
    } else {
        stringResource(R.string.torbox_size_unknown)
    }
    val meta = "$sizeText · " +
        TorBoxManageRules.fileCountLabel(item.fileCount) +
        if (item.complete) "" else " · " + stringResource(R.string.torbox_not_playable_yet)
    val deleteLabel = stringResource(R.string.settings_delete)
    val deletingLabel = stringResource(R.string.settings_deleting)
    val downloadLabel = stringResource(R.string.download_action_download)
    val deleteDescription = "$deleteLabel ${item.name}"
    val actionsDescription = "$downloadLabel / $deleteLabel ${item.name}"
    val rowDescription = "${item.name} · ${item.kind.chip} · $state · $meta"
    Column {
        if (touch) {
            val inert = !item.complete || deleting
            Box(
                modifier = Modifier
                    .fillMaxWidth()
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
                    .combinedClickable(
                        enabled = !inert,
                        onClick = onSelect,
                        onLongClick = { expanded = !expanded }
                    )
                    .semantics {
                        if (inert) disabled()
                        contentDescription = rowDescription
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 56.dp, top = 8.dp, bottom = 8.dp)
                ) {
                    Text(
                        text = shownName,
                        color = if (inert) KBTextLo else KBTextHi,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (expanded) Int.MAX_VALUE else 2,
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
                IconButton(
                    onClick = { actionsOpen = true },
                    enabled = !deleting,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = actionsDescription,
                        tint = if (deleting) KBTextLo else KBTextHi
                    )
                }
            }
            if (actionsOpen) {
                KBModalSheet(onDismissRequest = { actionsOpen = false }) {
                    KBSheetContent {
                        onDownload?.let { action ->
                            KBSheetRow(
                                label = downloadLabel,
                                icon = Icons.Filled.Download,
                                isEnabled = item.complete && !deleting,
                                onClick = {
                                    actionsOpen = false
                                    action()
                                }
                            )
                        }
                        KBSheetRow(
                            label = if (deleting) deletingLabel else deleteLabel,
                            icon = Icons.Filled.Delete,
                            isDestructive = true,
                            isEnabled = !deleting,
                            onClick = {
                                actionsOpen = false
                                onDelete()
                            }
                        )
                    }
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                KBCard(
                    onClick = { if (item.complete && !deleting) onSelect() },
                    onLongClick = { expanded = !expanded },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focuser)
                        .onFocusChanged { onFocusChange(it.isFocused) }
                        .semantics {
                            if (!item.complete || deleting) disabled()
                            contentDescription = rowDescription
                        }
                ) {
                    Column {
                        if (expanded) {
                            Text(
                                text = shownName,
                                color = KBTextHi,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else {
                            Text(
                                text = shownName,
                                color = KBTextHi,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = item.kind.chip,
                                color = KBAccentText,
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
                    modifier = Modifier
                        .width(112.dp)
                        .semantics {
                            if (deleting) disabled()
                            contentDescription = deleteDescription
                        }
                ) {
                    Text(
                        text = if (deleting) deletingLabel else deleteLabel,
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
                modifier = Modifier
                    .padding(start = 4.dp, top = 2.dp)
                    .semantics { liveRegion = LiveRegionMode.Assertive }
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
    LaunchedEffect(Unit) {
        if (FormFactor.isTv) requestFocusWhenReady(cancelFocus)
    }
    var expandedName by remember(item.key) { mutableStateOf(false) }
    val fullBody = TorBoxManageRules.deleteConfirmBody(item)
    val maskedBody = if (item.name.isBlank()) {
        fullBody
    } else {
        fullBody.replace(item.name, maskCredentialText(item.name))
    }
    val shownBody = if (expandedName) fullBody else maskedBody
    val deleteLabel = stringResource(R.string.settings_delete)
    val deletingLabel = stringResource(R.string.settings_deleting)
    val deleteDescription = "$deleteLabel ${item.name}"
    Dialog(onDismissRequest = onCancel) {
        SettingsModalHold()
        val content: @Composable () -> Unit = {
            Column {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 540.dp)
                        .pointerInput(item.key) {
                            detectTapGestures(onLongPress = { expandedName = !expandedName })
                        }
                        .semantics { contentDescription = fullBody }
                ) {
                    item {
                        Text(
                            text = shownBody,
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (expandedName) Int.MAX_VALUE else 6,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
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
                            modifier = Modifier
                                .weight(1f)
                                .semantics {
                                    if (deleting) disabled()
                                    contentDescription = deleteDescription
                                }
                        ) {
                            Text(
                                text = if (deleting) deletingLabel else deleteLabel,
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
                            label = if (deleting) deletingLabel else deleteLabel,
                            enabled = !deleting,
                            modifier = Modifier
                                .weight(1f)
                                .semantics { contentDescription = deleteDescription },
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
internal fun ColumnScope.CloudListBody(
    touch: Boolean,
    loading: Boolean,
    rows: List<CloudFileRow>,
    busy: Boolean,
    message: String?,
    onRowClick: (CloudFileRow) -> Unit,
    onDownload: ((CloudFileRow) -> Unit)? = null,
    onDeleteFile: ((CloudFileRow) -> Unit)? = null,
    onDismiss: () -> Unit,
    entryFocus: FocusRequester? = null,
    entryKey: String? = null,
    restoreRowKey: String? = null,
    onRestored: (() -> Unit)? = null,
    emptyText: String? = null
) {
    // Dialog-local, both of them: they reset when the dialog closes, and neither
    // touches the fetch - search and sort are over rows already in memory (F2,
    // F3, §3).
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(CloudFileSort.NEWEST) }
    // What the list actually draws. Keyed on all three so a new answer from
    // TorBox re-filters with the query that is on screen.
    val shown = remember(query, rows, sort) { cloudFileListRows(rows, query, sort) }
    // F1/F2: file-level focus lands on the first file row (painted order), or
    // Back when there is no playable row. A drill, a back and a file delete each
    // name their target instead of letting focus fall to row one.
    val fileFocusers = remember { mutableMapOf<String, FocusRequester>() }
    var focusedRowKey by remember { mutableStateOf<String?>(null) }
    val firstEnabledRowKey = shown.firstOrNull { row -> row.title != null && !busy }
        ?.let(::cloudRowKey)
    LaunchedEffect(shown, rows, restoreRowKey, entryKey, busy) {
        if (!touch) {
            val restoreTarget = restoreRowKey?.takeIf { key ->
                shown.any { cloudRowKey(it) == key }
            }
            if (restoreTarget != null) {
                val requester = fileFocusers.getOrPut(restoreTarget) { FocusRequester() }
                requestFocusWhenReady(requester)
                focusedRowKey = restoreTarget
            } else {
                val focusedShown = focusedRowKey != null && shown.any {
                    cloudRowKey(it) == focusedRowKey
                }
                if (!focusedShown) {
                    val wanted = firstEnabledRowKey
                    val requester = if (wanted != null) {
                        fileFocusers.getOrPut(wanted) { FocusRequester() }
                    } else {
                        entryFocus
                    }
                    if (requester != null) requestFocusWhenReady(requester)
                }
            }
        }
        if (restoreRowKey != null) onRestored?.invoke()
    }

    Column(
        modifier = if (touch) Modifier.weight(1f, fill = false) else Modifier
    ) {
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

        if (busy) {
            // F5: resolving a file to play shows busy, never a silent dead press.
            Text(
                text = stringResource(R.string.settings_reading_your_cloud),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        when {
            loading -> Text(
                text = stringResource(R.string.settings_reading_your_cloud),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )

            rows.isEmpty() -> Text(
                text = emptyText ?: stringResource(R.string.settings_nothing_in_your_torbox_cloud_yet_or),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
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
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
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
                verticalArrangement = Arrangement.spacedBy(if (touch) 4.dp else 6.dp)
            ) {
                items(shown, key = { row -> cloudRowKey(row) }) { row ->
                    val rowKey = cloudRowKey(row)
                    val focuser = remember(rowKey) {
                        fileFocusers.getOrPut(rowKey) { FocusRequester() }
                    }
                    CloudFileTile(
                        row = row,
                        touch = touch,
                        onDownload = if (touch) onDownload?.let { { it(row) } } else null,
                        onDelete = onDeleteFile?.let { { it(row) } },
                        enabled = row.title != null && !busy,
                        onClick = { onRowClick(row) },
                        focuser = if (touch) null else focuser,
                        onFocusChange = { focused ->
                            if (focused) {
                                focusedRowKey = rowKey
                            } else if (focusedRowKey == rowKey) {
                                focusedRowKey = null
                            }
                        }
                    )
                }
            }
        }

        message?.let { line ->
            Text(
                text = line,
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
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

/** Stable identity for one cloud file row, shared by the list key and focus. */
private fun cloudRowKey(row: CloudFileRow): String =
    "${if (row.isWeb) "web" else "torrent"}:${row.torrentId}:${row.fileId}"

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
private fun TvCloseButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null
) {
    KBCard(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier
            )
            .then(
                if (onFocusChanged != null) {
                    Modifier.onFocusChanged { onFocusChanged(it.isFocused) }
                } else {
                    Modifier
                }
            )
    ) {
        Text(
            text = stringResource(R.string.action_close),
            color = KBTextHi,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
        )
    }
}

/** E6: a tapped cloud row is exact only when the file itself names the identity. */
internal fun cloudRowConfidence(row: CloudFileRow): CloudMatchConfidence {
    val explicit = if (row.season != null && row.episode != null) {
        val span = TorBoxCloudRules.episodeSpan(row.fileName)
        span?.season == row.season && row.episode in span.start..span.end
    } else {
        val parsed = TorBoxCloudRules.parseName(row.fileName)
        val title = row.title
        parsed != null && title != null &&
            TorBoxCloudRules.normalizedTitle(parsed.title) ==
            TorBoxCloudRules.normalizedTitle(title) &&
            parsed.year != null && row.year != null &&
            TorBoxCloudRules.yearsAgree(parsed.year, row.year)
    }
    return TorBoxCloudRules.matchConfidence(row.year, row.year, explicit)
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
    val isWeb: Boolean = false,
    /** E2: paint-time hash fingerprint for torrent items. */
    val torrentHash: String = "",
    /** E4/E6: parsed release year, carried into the match identity. */
    val year: Int? = null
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
            val name = title ?: return TorBoxCopy.text(
                R.string.torbox_not_recognised,
                "Not recognised — no action"
            )
            // F5: an episode play and a title-only open say different things,
            // never the same bare "Ready".
            val action = if (episodeText != null) {
                TorBoxCopy.text(R.string.torbox_play_episode, "Play episode")
            } else {
                TorBoxCopy.text(R.string.torbox_open_title, "Open title")
            }
            val episodePhrase = episodeText ?: TorBoxCopy.text(
                R.string.torbox_title_only,
                "title only"
            )
            return TorBoxCopy.text(
                R.string.torbox_file_subtitle,
                "$name · $episodePhrase · $action",
                name,
                episodePhrase,
                action
            )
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
internal enum class CloudFileSort(private val fallbackLabel: String) {
    // F6: the API order is not a date; name what it actually is.
    NEWEST("TorBox order"),
    NAME("Name"),
    EPISODE("Episode"),
    LARGEST("Largest");

    val label: String
        get() = when (this) {
            NEWEST -> TorBoxCopy.text(R.string.torbox_sort_torbox, fallbackLabel)
            NAME -> TorBoxCopy.text(R.string.torbox_sort_name, fallbackLabel)
            EPISODE -> TorBoxCopy.text(R.string.torbox_sort_episode, fallbackLabel)
            LARGEST -> TorBoxCopy.text(R.string.torbox_sort_largest, fallbackLabel)
        }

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
            .filterNot { TorBoxCloudRules.isSampleOrExtra(it.name) }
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
                    size = file.size,
                    torrentHash = torrent.hash,
                    year = parsed?.year
                )
            }
    }

/** The playable files of one ready account item (torrent or web download). */
internal fun cloudFileRowsForItem(item: TorBoxItem): List<CloudFileRow> {
    if (!item.complete) return emptyList()
    val parsed = TorBoxCloudRules.parseName(item.name)
    return item.files
        .filter { TorBoxCloudRules.isVideo(it.name) }
        .filterNot { TorBoxCloudRules.isSampleOrExtra(it.name) }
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
                isWeb = item.kind == TorBoxItemKind.WEB,
                torrentHash = if (item.kind == TorBoxItemKind.TORRENT) item.hash else "",
                year = parsed?.year
            )
        }
}

@Composable
private fun CloudFileTile(
    row: CloudFileRow,
    touch: Boolean,
    enabled: Boolean,
    onDownload: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onClick: () -> Unit,
    focuser: FocusRequester? = null,
    onFocusChange: ((Boolean) -> Unit)? = null
) {
    var expanded by remember(row.fileName) { mutableStateOf(false) }
    var actionsOpen by remember(row.fileName) { mutableStateOf(false) }
    val shownName = if (expanded) row.fileName else maskCredentialText(row.fileName)
    val deleteText = stringResource(R.string.settings_delete)
    val downloadText = stringResource(R.string.download_action_download)
    val rowDescription = "${row.fileName} · ${row.subtitle}"
    val deleteDescription = "$deleteText ${row.fileName}"
    val actionsDescription = "$downloadText / $deleteText ${row.fileName}"
    if (!enabled) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(KBShapeRow)
                .background(KBSurfaceRaised.copy(alpha = 0.5f), KBShapeRow)
                .border(1.dp, KBTextLo.copy(alpha = 0.16f), KBShapeRow)
                .pointerInput(row.fileName) {
                    detectTapGestures(onLongPress = { expanded = !expanded })
                }
                .semantics {
                    disabled()
                    contentDescription = rowDescription
                }
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = shownName,
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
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
        val hasActions = onDownload != null || onDelete != null
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(KBShapeRow)
                .background(KBSurfaceRaised, KBShapeRow)
                .border(1.dp, KBTextLo.copy(alpha = 0.22f), KBShapeRow)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { expanded = !expanded }
                )
                .semantics {
                    contentDescription = rowDescription
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 14.dp,
                        end = if (hasActions) 56.dp else 14.dp,
                        top = 10.dp,
                        bottom = 10.dp
                    )
            ) {
                Text(
                    text = shownName,
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = row.subtitle,
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            if (hasActions) {
                IconButton(
                    onClick = { actionsOpen = true },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = actionsDescription,
                        tint = KBTextHi
                    )
                }
            }
        }
        if (actionsOpen) {
            KBModalSheet(onDismissRequest = { actionsOpen = false }) {
                KBSheetContent {
                    onDownload?.let { action ->
                        KBSheetRow(
                            label = downloadText,
                            icon = Icons.Filled.Download,
                            onClick = {
                                actionsOpen = false
                                action()
                            }
                        )
                    }
                    onDelete?.let { action ->
                        KBSheetRow(
                            label = deleteText,
                            icon = Icons.Filled.Delete,
                            isDestructive = true,
                            onClick = {
                                actionsOpen = false
                                action()
                            }
                        )
                    }
                }
            }
        }
        return
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        KBCard(
            onClick = onClick,
            onLongClick = { expanded = !expanded },
            modifier = Modifier
                .weight(1f)
                .then(if (focuser != null) Modifier.focusRequester(focuser) else Modifier)
                .then(
                    if (onFocusChange != null) {
                        Modifier.onFocusChanged { onFocusChange(it.isFocused) }
                    } else {
                        Modifier
                    }
                )
                .semantics {
                    contentDescription = rowDescription
                }
        ) {
            Column {
                Text(
                    text = shownName,
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = row.subtitle,
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        onDelete?.let { action ->
            KBCard(
                onClick = action,
                modifier = Modifier.semantics {
                    contentDescription = deleteDescription
                }
            ) {
                Text(
                    text = deleteText,
                    color = KBDangerHi,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                )
            }
        }
    }
}
