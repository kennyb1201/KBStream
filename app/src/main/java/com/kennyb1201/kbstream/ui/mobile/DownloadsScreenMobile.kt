package com.kennyb1201.kbstream.ui.mobile

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.download.DownloadRecord
import com.kennyb1201.kbstream.data.download.DownloadState
import com.kennyb1201.kbstream.data.download.DownloadsManager
import com.kennyb1201.kbstream.data.download.DownloadsStore
import com.kennyb1201.kbstream.data.download.formatDownloadBytes
import com.kennyb1201.kbstream.ui.components.KBBadgePill
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.KBCard
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.MobileFilterChip
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme
import com.kennyb1201.kbstream.ui.theme.InterFamily
import kotlinx.coroutines.launch

/**
 * Downloads, for a finger: one row per download on this phone for the profile on
 * screen, and the header's storage figure (spec §4.3).
 *
 * Reached from Settings' own Downloads section - the phone's one section that is
 * not one of the television's panes - and rendered over the list, the way a pane
 * is - one screen pushed at a time, Back returns to what opened it. Everything
 * it shows comes from [DownloadsManager]: records for the active profile, merged
 * with what the downloader itself is doing, so a transfer that is running right
 * now shows its own percentage without this screen holding a copy of anything.
 *
 * It carries the two switches that govern it, under the queue (spec §4.5): a
 * section that owns the downloads owns the rules they run under. They used to be
 * the last block of the Playback pane, which is where the feature was buried.
 *
 * The empty state is the spec's own sentence, plus the storage consequence it
 * asks to be stated here rather than discovered later: downloads are app-private
 * files, so no gallery or Files app will ever list them, and uninstalling the app
 * takes them with it.
 */
@Composable
fun DownloadsScreenMobile(onBack: () -> Unit) {
    MobileTheme {
        val context = LocalContext.current
        val records = rememberDownloadRecords()
        val scope = rememberCoroutineScope()
        var pendingDelete by remember { mutableStateOf<DownloadRecord?>(null) }
        var deleteBusy by remember { mutableStateOf(false) }
        var failedActions by remember { mutableStateOf<DownloadRecord?>(null) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            DownloadsHeader(
                totalBytes = DownloadsManager.totalBytes(context),
                count = records.count { it.state.isComplete },
                onBack = onBack
            )

            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .mobileScrollbar(listState),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (records.isEmpty()) {
                    item(key = "empty") { DownloadsEmptyState() }
                } else {
                    items(items = records, key = { it.id }) { record ->
                        DownloadRow(
                            record = record,
                            onPlay = { playDownloaded(context, record) },
                            onPause = { DownloadsManager.pause(context, record.id) },
                            onResume = { DownloadsManager.resume(context, record.id) },
                            onDelete = {
                                deleteBusy = false
                                pendingDelete = record
                            },
                            onOpenActions = { failedActions = record },
                            onRetry = {
                                // Retry re-resolves the row rather than replaying
                                // a dead URL (spec §7), so it is a suspend call -
                                // and a refused one has to say WHY. This pressed
                                // the manager directly and dropped the result, so
                                // a retry on a plane (offline), on an
                                // unresolvable row, or on a record that had gone
                                // did nothing at all while the same press in the
                                // streams menu spoke (audit C3, 2026-10-27).
                                // [retryDownload] is that shared answer.
                                scope.launch { retryDownload(context, record) }
                            }
                        )
                    }
                }
                // The switches are here even with an empty queue: a viewer who
                // has downloaded nothing yet is exactly who wants to decide
                // whether downloads may use cellular data.
                item(key = "download-settings") {
                    Column(modifier = Modifier.padding(top = 14.dp)) {
                        SettingsSectionMobile(
                            stringResource(R.string.download_settings_title)
                        )
                        DownloadSwitchesMobile()
                    }
                }
            }
        }
        pendingDelete?.let { record ->
            Dialog(onDismissRequest = { pendingDelete = null }) {
                KBDialogPanel(
                    title = stringResource(R.string.downloads_delete_confirm_title),
                    subtitle = record.title
                ) {
                    Text(
                        text = stringResource(R.string.downloads_delete_confirm_body),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        KBButton(
                            label = stringResource(R.string.action_cancel),
                            modifier = Modifier.weight(1f)
                        ) {
                            pendingDelete = null
                        }
                        KBButton(
                            label = stringResource(R.string.action_delete),
                            modifier = Modifier.weight(1f),
                            enabled = !deleteBusy,
                            danger = true
                        ) {
                            if (!deleteBusy) {
                                deleteBusy = true
                                DownloadsManager.delete(context, record.id)
                                deleteBusy = false
                                pendingDelete = null
                            }
                        }
                    }
                }
            }
        }
        // Batch C4: tapping a failed card opens these actions instead of
        // retrying destructively. Retry is A1's non-destructive retry; Delete
        // goes through the same confirm dialog as every other row.
        failedActions?.let { record ->
            Dialog(onDismissRequest = { failedActions = null }) {
                KBDialogPanel(
                    title = record.title,
                    subtitle = downloadStatusLine(record)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        KBButton(
                            label = stringResource(R.string.action_retry),
                            modifier = Modifier.weight(1f)
                        ) {
                            failedActions = null
                            scope.launch { retryDownload(context, record) }
                        }
                        KBButton(
                            label = stringResource(R.string.action_delete),
                            modifier = Modifier.weight(1f),
                            danger = true
                        ) {
                            failedActions = null
                            deleteBusy = false
                            pendingDelete = record
                        }
                    }
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        failedActions = null
                    }
                }
            }
        }
    }
}

/**
 * The two switches that govern downloads on this phone (spec §4.5), read
 * straight from the downloads' own store and NOT keyed on the sync revision:
 * they are device-local, so a pull from another device must not re-read them
 * here (see [DownloadsStore] for why they are not AppPreferences keys at all).
 *
 * Both default OFF: cellular data is not spent on a download unless the viewer
 * says so, and a finished title is not deleted unless they ask for it.
 */
@Composable
private fun DownloadSwitchesMobile() {
    val context = LocalContext.current
    var overCellular by remember {
        mutableStateOf(DownloadsStore.getDownloadOverCellular(context))
    }
    var deleteAfterFinish by remember {
        mutableStateOf(DownloadsStore.getDeleteAfterFinish(context))
    }

    SettingsToggleMobile(
        label = stringResource(R.string.download_over_cellular),
        description = stringResource(R.string.download_over_cellular_desc),
        checked = overCellular,
        onChange = { enabled ->
            overCellular = enabled
            DownloadsStore.setDownloadOverCellular(context, enabled)
            // Applied to the downloader immediately, so a download already
            // queued starts the moment the switch is flipped rather than at the
            // next one.
            DownloadsManager.onTogglesChanged(context)
        }
    )
    SettingsToggleMobile(
        label = stringResource(R.string.download_delete_after_finish),
        description = stringResource(R.string.download_delete_after_finish_desc),
        checked = deleteAfterFinish,
        onChange = { enabled ->
            deleteAfterFinish = enabled
            DownloadsStore.setDeleteAfterFinish(context, enabled)
        }
    )
}

/** The screen's own head: back, the title, and the storage this feature is using. */
@Composable
private fun DownloadsHeader(totalBytes: Long, count: Int, onBack: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MobileBackButton(onBack = onBack)
                Text(
                    text = stringResource(R.string.downloads_title),
                    color = KBAccentText,
                    fontFamily = InterFamily,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            KBBadgePill(
                // Completed downloads only: a partial's bytes are on the disk
                // for now, but counting them would make this figure disagree
                // with what deleting a row gives back (spec §7).
                text = if (count == 0) {
                    stringResource(R.string.downloads_empty_badge)
                } else {
                    stringResource(
                        R.string.downloads_count_on_phone,
                        count,
                        formatDownloadBytes(totalBytes)
                    )
                }
            )
        }
    }
}

@Composable
private fun DownloadsEmptyState() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .kbDialogPlate()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.downloads_local_only),
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = stringResource(R.string.downloads_app_private),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/**
 * One download.
 *
 * The row is a title, the quality the viewer picked for it, its state and its
 * size, with the actions that state allows. A FAILED row offers Retry and not
 * Play, which is the whole difference between a row whose bytes are here and one
 * whose are not.
 */
@Composable
private fun DownloadRow(
    record: DownloadRecord,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
    onOpenActions: () -> Unit
) {
    val progress = record.progressFraction()
    val showProgress = progress != null ||
        record.state == DownloadState.DOWNLOADING ||
        (record.bytesDownloaded > 0L &&
            record.state != DownloadState.DOWNLOADED &&
            record.state != DownloadState.DELETED)
    KBCard(
        onClick = {
            // The card's own tap is the row's primary action, so it is whatever
            // the state makes primary: play what is here, resume what is not,
            // or open the explicit actions on a failed row - never a destructive
            // retry (Batch C4).
            when (record.state) {
                DownloadState.DOWNLOADED -> onPlay()
                DownloadState.PAUSED -> onResume()
                DownloadState.FAILED -> onOpenActions()
                else -> Unit
            }
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(KBSurfaceRaised.copy(alpha = 0.72f))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = record.title,
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = listOfNotNull(
                    record.episodeLabel,
                    record.qualityLabel.takeIf { it.isNotBlank() },
                    record.sizeLabel()
                ).joinToString(" · "),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showProgress) {
                DownloadProgressBar(progress)
            }
            KBBadgePill(
                text = downloadStatusLine(record),
                dotColor = downloadStateColor(record)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (record.state) {
                    DownloadState.DOWNLOADED -> {
                        DownloadRowChip(
                            label = stringResource(R.string.action_play),
                            selected = true,
                            onClick = onPlay
                        )
                        DownloadRowChip(
                            label = stringResource(R.string.action_delete),
                            onClick = onDelete
                        )
                    }

                    DownloadState.DOWNLOADING, DownloadState.QUEUED -> {
                        // Batch C3: a queued row can be paused too, not only one
                        // already transferring.
                        DownloadRowChip(
                            label = stringResource(R.string.action_pause),
                            onClick = onPause
                        )
                        DownloadRowChip(
                            label = stringResource(R.string.action_cancel),
                            onClick = onDelete
                        )
                    }

                    DownloadState.PAUSED -> {
                        DownloadRowChip(
                            label = stringResource(R.string.action_resume),
                            onClick = onResume
                        )
                        DownloadRowChip(
                            label = stringResource(R.string.action_cancel),
                            onClick = onDelete
                        )
                    }

                    DownloadState.FAILED -> {
                        // Explicit Retry/Delete buttons: retry is A1's
                        // non-destructive re-resolve, delete goes through the
                        // confirm dialog.
                        DownloadRowChip(
                            label = stringResource(R.string.action_retry),
                            onClick = onRetry
                        )
                        DownloadRowChip(
                            label = stringResource(R.string.action_delete),
                            onClick = onDelete
                        )
                    }

                    DownloadState.DELETED -> DownloadRowChip(
                        label = stringResource(R.string.action_remove),
                        onClick = onDelete
                    )
                }
            }
        }
    }
}

/** A row action chip, kept at the 48dp touch target the phone requires. */
@Composable
private fun DownloadRowChip(
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    MobileFilterChip(
        label = label,
        selected = selected,
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp)
    )
}

/**
 * A transfer's progress, drawn by hand.
 *
 * Two plates rather than a Material progress indicator, deliberately: this app's
 * phone surface is hand-drawn throughout (see the player's own chrome), and a
 * bar whose only job is "how much of this file is here" does not need a
 * component with a theme of its own. A known fraction draws a fill; an unknown
 * length draws a moving indeterminate segment, never a flat 0% track while bytes
 * are arriving (Batch C3).
 */
@Composable
private fun DownloadProgressBar(fraction: Float?) {
    val clamped = fraction?.coerceIn(0f, 1f)
    if (clamped == null) {
        IndeterminateDownloadProgressBar()
        return
    }
    val percent = kotlin.math.round(clamped * 100f).toInt()
    val description = stringResource(R.string.downloads_progress_percent, percent)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .background(KBSurface, KBShapeSmall)
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(clamped, 0f..1f)
            }
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .height(3.dp)
                    .background(KBAccent, KBShapePanel)
            )
        }
    }
}

private const val DOWNLOAD_PROGRESS_LABEL = "downloadProgressIndeterminate"
private const val DOWNLOAD_PROGRESS_VALUE_LABEL = "downloadProgressIndeterminateValue"

@Composable
private fun IndeterminateDownloadProgressBar() {
    val description = stringResource(R.string.downloads_progress_unknown)
    val transition = rememberInfiniteTransition(label = DOWNLOAD_PROGRESS_LABEL)
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = DOWNLOAD_PROGRESS_VALUE_LABEL
    )
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .background(KBSurface, KBShapeSmall)
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            }
    ) {
        val segment = maxWidth * 0.35f
        Box(
            modifier = Modifier
                .offset(x = (maxWidth - segment) * progress)
                .width(segment)
                .height(3.dp)
                .background(KBAccent, KBShapePanel)
        )
    }
}
