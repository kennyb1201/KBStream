package com.kennyb1201.kbstream.ui.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.components.InfiniteScrollEffect
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.player.formatDurationMillis
import com.kennyb1201.kbstream.ui.player.formatMillis
import com.kennyb1201.kbstream.ui.settings.SettingsKidsGateHost
import com.kennyb1201.kbstream.ui.settings.rememberSettingsKidsGate
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBShapeChip
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToLong

/**
 * Batch H1: remembers which door opened History so the returning Library/
 * Settings surface can put D-pad focus back on that door.
 */
object HistoryNavigation {
    var pendingReturnFocus: String? by mutableStateOf(null)
}

/**
 * Batch H1–H3: chronological, per-profile History with per-entry management,
 * resume editing, spoiler masking, pagination and the shared kids destructive
 * PIN gate. TV and phone share the same paged list (focusable rows in painted
 * order + touch).
 */
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    onOpenDetail: (type: String, id: String) -> Unit,
    viewModel: HistoryViewModel = hiltViewModel()
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activeProfileId = ProfileManager.activeProfile
        .collectAsStateWithLifecycle().value?.id
    val gate = rememberSettingsKidsGate()
    SettingsKidsGateHost(gate)
    val spoilerFree = AppPreferences.getSpoilerFree(context)
    val tv = FormFactor.isTv
    var editingEntryId by remember { mutableStateOf<String?>(null) }
    val firstFocusRequester = remember { FocusRequester() }
    var screenHasFocus by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(activeProfileId) { viewModel.load() }
    // A painted page can be empty while the raw source still has pages (kids
    // ceiling): pull the next page until a row is visible, or the source ends.
    LaunchedEffect(state.loading, state.entries.size, state.hasMore, state.loadingMore, state.loadMoreFailed) {
        if (!state.loading && state.entries.isEmpty() && state.hasMore && !state.loadingMore && !state.loadMoreFailed) {
            viewModel.loadMore()
        }
    }
    InfiniteScrollEffect(
        listState = listState,
        itemCount = state.entries.size,
        hasMore = state.hasMore && !state.loadMoreFailed,
        isLoadingMore = state.loadingMore,
        pagingKey = state.rawOffset,
        onLoadMore = { viewModel.loadMore() }
    )

    // TV entry landing, driven by observation: a one-shot request fired when the
    // rows arrive runs before the LazyColumn has composed its first row and is
    // lost, and from "nothing holds focus" no directional press can bootstrap
    // one - the list only scrolled and every option stayed dead (field report
    // 2026-12-29). Retry frame by frame until a control on the screen holds
    // focus, and re-run when the first row changes under the list.
    LaunchedEffect(tv, state.loading, state.entries.size, state.entries.firstOrNull()?.id) {
        if (!tv || state.loading || state.entries.isEmpty()) return@LaunchedEffect
        var attempts = 0
        while (attempts < HISTORY_FOCUS_LAND_FRAMES) {
            // Let the list compose and settle first: if a control still holds
            // focus after that frame, this was not a lost landing.
            withFrameNanos { }
            if (screenHasFocus) return@LaunchedEffect
            runCatching { firstFocusRequester.requestFocus() }
            attempts++
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            .onFocusChanged { screenHasFocus = it.hasFocus }
            .padding(horizontal = 24.dp, vertical = 18.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (tv) {
                KBButton(label = stringResource(R.string.action_back), onClick = onBack)
            } else {
                Text(
                    text = stringResource(R.string.action_back),
                    color = KBTextHi,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable(onClick = onBack)
                        .padding(8.dp)
                )
            }
            Text(
                text = stringResource(R.string.settings_section_history),
                style = MaterialTheme.typography.titleLarge,
                color = KBTextHi
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.history_tracker_scope_caption),
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        HistoryFeedback(
            state = state,
            onUndo = {
                gate.gate("history.destructive") { viewModel.undo() }
            },
            onDismiss = viewModel::dismissMessage
        )
        when {
            state.loading -> Text(
                text = stringResource(R.string.stats_reading_history),
                color = KBTextLo,
                modifier = Modifier.padding(16.dp)
            )
            state.error != null -> Text(
                text = historyNoticeText(state.error!!),
                color = KBDanger,
                modifier = Modifier.padding(16.dp)
            )
            state.entries.isEmpty() -> Text(
                text = stringResource(R.string.history_empty),
                color = KBTextLo,
                modifier = Modifier.padding(16.dp)
            )
            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(state.entries, key = { _, entry -> entry.id }) { index, entry ->
                    HistoryRow(
                        entry = entry,
                        spoilerFree = spoilerFree,
                        editing = editingEntryId == entry.id,
                        isFirst = index == 0,
                        firstFocusRequester = firstFocusRequester,
                        onOpenDetail = { onOpenDetail(entry.type, entry.parentId) },
                        onToggleEditor = {
                            editingEntryId = if (editingEntryId == entry.id) null else entry.id
                        },
                        onMarkWatched = {
                            gate.gate("history.destructive") {
                                viewModel.markWatched(entry)
                            }
                        },
                        onMarkUnwatched = {
                            gate.gate("history.destructive") {
                                viewModel.markUnwatched(entry)
                            }
                        },
                        onClearEntry = {
                            gate.gate("history.destructive") { viewModel.clearEntry(entry) }
                        },
                        onClearResume = {
                            gate.gate("history.destructive") { viewModel.clearResume(entry) }
                        },
                        onRestart = {
                            gate.gate("history.destructive") {
                                viewModel.restartKeepingCompletions(entry)
                            }
                        },
                        onSetResume = { positionMs ->
                            gate.gate("history.destructive") {
                                viewModel.setResumePoint(entry, positionMs)
                            }
                        }
                    )
                }
                if (state.loadMoreFailed) {
                    item(key = "history-retry") {
                        val retryLabel = stringResource(R.string.action_retry)
                        if (tv) {
                            KBButton(
                                label = retryLabel,
                                enabled = !state.loadingMore,
                                onClick = viewModel::retryLoadMore
                            )
                        } else {
                            Text(
                                text = retryLabel,
                                color = KBTextHi,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !state.loadingMore) { viewModel.retryLoadMore() }
                                    .padding(12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryFeedback(
    state: HistoryViewModel.UiState,
    onUndo: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val notice = state.actionNotice
    val outcomes = state.trackerOutcomes
    if (notice == null && state.undoOffer == null) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .background(KBSurfaceRaised, KBShapeSmall)
            .border(1.dp, KBHairline, KBShapeSmall)
            .padding(10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        notice?.let { value ->
            val isFailure = value == HistoryViewModel.Notice.ACTION_FAILED ||
                value == HistoryViewModel.Notice.PROFILE_CHANGED ||
                value == HistoryViewModel.Notice.MARK_TRACKER_FAILED
            Text(
                text = historyNoticeText(value),
                color = if (isFailure) KBDanger else KBTextHi,
                style = MaterialTheme.typography.bodySmall
            )
            if (outcomes.isNotEmpty()) {
                HistoryClearCopy.markOutcomesText(context, outcomes)?.let { trackerText ->
                    Text(
                        text = trackerText,
                        color = if (isFailure) KBDanger else KBTextLo,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
        if (state.undoOffer != null) {
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (notice == null) {
                    Text(
                        text = stringResource(R.string.history_undo_available),
                        color = KBTextHi,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                HistoryAction(
                    label = stringResource(R.string.history_undo_button),
                    onClick = onUndo,
                    emphasized = true
                )
                HistoryAction(
                    label = stringResource(R.string.action_close),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
private fun historyNoticeText(notice: HistoryViewModel.Notice): String = stringResource(
    when (notice) {
        HistoryViewModel.Notice.READ_FAILED -> R.string.history_read_failed
        HistoryViewModel.Notice.ACTION_FAILED -> R.string.history_action_failed
        HistoryViewModel.Notice.PROFILE_CHANGED -> R.string.history_profile_changed
        HistoryViewModel.Notice.UNDO_RESTORED -> R.string.history_undo_restored
        HistoryViewModel.Notice.SAVED -> R.string.history_action_saved
        HistoryViewModel.Notice.MARK_TRACKER_PENDING -> R.string.history_mark_tracker_pending
        HistoryViewModel.Notice.MARK_TRACKER_FAILED -> R.string.history_mark_tracker_failed
    }
)

@Composable
private fun HistoryRow(
    entry: WatchHistoryEntity,
    spoilerFree: Boolean,
    editing: Boolean,
    isFirst: Boolean,
    firstFocusRequester: FocusRequester,
    onOpenDetail: () -> Unit,
    onToggleEditor: () -> Unit,
    onMarkWatched: () -> Unit,
    onMarkUnwatched: () -> Unit,
    onClearEntry: () -> Unit,
    onClearResume: () -> Unit,
    onRestart: () -> Unit,
    onSetResume: (Long) -> Unit
) {
    val started = entry.positionMs > 0L || entry.isCompleted
    val hiddenEpisode = entry.type == "series" && SpoilerFree.hidesIdentity(
        enabled = spoilerFree,
        watched = entry.isCompleted,
        started = started
    )
    val episodeLabel = if (entry.type == "series" && entry.season != null && entry.episode != null) {
        SpoilerFree.episodeLabel(
            hidden = hiddenEpisode,
            episodeNumber = entry.episode,
            realTitle = entry.episodeTitle
        )
    } else {
        entry.episodeTitle
    }
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM)
        .format(Date(entry.completedAt ?: entry.updatedAt))
    val positionText = if (entry.positionMs > 0L) {
        "${formatMillis(entry.positionMs)} / ${formatDurationMillis(entry.durationMs)}"
    } else {
        formatDurationMillis(entry.durationMs)
    }
    val stateLabel = stringResource(
        if (entry.isCompleted) R.string.history_completed else R.string.history_in_progress
    )
    val talkBackDescription = HistoryTalkBack.historyEntryDescription(
        title = entry.name,
        episodeLabel = if (
            entry.type == "series" && entry.season != null && entry.episode != null && entry.episode > 0
        ) {
            "S${entry.season}E${entry.episode}"
        } else {
            null
        },
        episodeTitle = entry.episodeTitle,
        positionLabel = positionText,
        timeLeftLabel = null,
        dateLabel = date,
        stateLabel = stateLabel,
        spoilerFree = hiddenEpisode
    )
    if (FormFactor.isTv) {
        // TV: real focus surfaces. A plain clickable row has no focus chrome,
        // and the card/button plates carry the focus ring and the Select key.
        Column(modifier = Modifier.fillMaxWidth()) {
            KBCard(
                onClick = onOpenDetail,
                shape = KBShapeChip,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isFirst) Modifier.focusRequester(firstFocusRequester) else Modifier
                    )
                    .semantics { contentDescription = talkBackDescription }
            ) {
                HistoryRowSummary(
                    name = entry.name,
                    episodeLabel = episodeLabel,
                    positionText = positionText,
                    date = date,
                    stateLabel = stateLabel,
                    completed = entry.isCompleted,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            HistoryRowActions(
                entry = entry,
                editing = editing,
                onOpenDetail = onOpenDetail,
                onToggleEditor = onToggleEditor,
                onMarkWatched = onMarkWatched,
                onMarkUnwatched = onMarkUnwatched,
                onClearEntry = onClearEntry,
                onClearResume = onClearResume,
                onRestart = onRestart
            )
            if (editing) {
                Spacer(Modifier.height(8.dp))
                ResumeEditor(
                    entry = entry,
                    onSetResume = onSetResume,
                    onClearResume = onClearResume
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(KBSurfaceRaised, KBShapeChip)
                .padding(12.dp)
        ) {
            HistoryRowSummary(
                name = entry.name,
                episodeLabel = episodeLabel,
                positionText = positionText,
                date = date,
                stateLabel = stateLabel,
                completed = entry.isCompleted,
                modifier = Modifier
                    .clickable(onClick = onOpenDetail)
                    .semantics { contentDescription = talkBackDescription }
                    .padding(vertical = 2.dp)
            )
            Spacer(Modifier.height(6.dp))
            HistoryRowActions(
                entry = entry,
                editing = editing,
                onOpenDetail = onOpenDetail,
                onToggleEditor = onToggleEditor,
                onMarkWatched = onMarkWatched,
                onMarkUnwatched = onMarkUnwatched,
                onClearEntry = onClearEntry,
                onClearResume = onClearResume,
                onRestart = onRestart
            )
            if (editing) {
                Spacer(Modifier.height(8.dp))
                ResumeEditor(
                    entry = entry,
                    onSetResume = onSetResume,
                    onClearResume = onClearResume
                )
            }
        }
    }
}

@Composable
private fun HistoryRowSummary(
    name: String,
    episodeLabel: String?,
    positionText: String,
    date: String,
    stateLabel: String,
    completed: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clearAndSetSemantics {}
        ) {
            Text(
                text = name,
                color = KBTextHi,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!episodeLabel.isNullOrBlank()) {
                Text(
                    text = episodeLabel,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = listOf(positionText, date, stateLabel).joinToString(" • "),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (completed) "✓" else "▶",
            color = KBTextHi,
            modifier = Modifier.clearAndSetSemantics {}
        )
    }
}

@Composable
private fun HistoryRowActions(
    entry: WatchHistoryEntity,
    editing: Boolean,
    onOpenDetail: () -> Unit,
    onToggleEditor: () -> Unit,
    onMarkWatched: () -> Unit,
    onMarkUnwatched: () -> Unit,
    onClearEntry: () -> Unit,
    onClearResume: () -> Unit,
    onRestart: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HistoryAction(stringResource(R.string.action_go_to_details), onOpenDetail)
        if (entry.isCompleted && entry.positionMs <= 0L) {
            HistoryAction(
                com.kennyb1201.kbstream.ui.components.watchedMenuLabel(true, entry.type),
                onMarkUnwatched
            )
        } else {
            HistoryAction(
                com.kennyb1201.kbstream.ui.components.watchedMenuLabel(false, entry.type),
                onMarkWatched
            )
        }
        HistoryAction(stringResource(R.string.history_edit_resume), onToggleEditor, emphasized = editing)
        HistoryAction(stringResource(R.string.library_remove_from_continue_watching), onClearResume)
    }
    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HistoryAction(stringResource(R.string.addons_clear), onClearEntry)
        HistoryAction(stringResource(R.string.history_restart_keeping), onRestart)
    }
}

@Composable
private fun ResumeEditor(
    entry: WatchHistoryEntity,
    onSetResume: (Long) -> Unit,
    onClearResume: () -> Unit
) {
    val effectiveDuration = entry.durationMs.takeIf { it > 0L } ?: DEFAULT_EDIT_DURATION_MS
    var positionMs by remember(entry.id, entry.positionMs, entry.durationMs) {
        mutableStateOf(entry.positionMs.coerceIn(0L, effectiveDuration))
    }
    var percentText by remember(entry.id, entry.positionMs, entry.durationMs) {
        val fraction = com.kennyb1201.kbstream.data.history.ProgressUnits
            .fractionFromPosition(positionMs, effectiveDuration)
            ?: com.kennyb1201.kbstream.data.history.ProgressFraction(0f)
        val percent = com.kennyb1201.kbstream.data.history.ProgressUnits
            .percentFromFraction(fraction).value
        mutableStateOf(
            percent.let {
                if (it % 1f == 0f) it.toInt().toString() else "%.1f".format(it)
            }
        )
    }
    var invalidPercent by remember(entry.id) { mutableStateOf(false) }

    fun updateFromSlider(value: Float) {
        positionMs = value.roundToLong().coerceIn(0L, effectiveDuration)
        val fraction = com.kennyb1201.kbstream.data.history.ProgressUnits
            .fractionFromPosition(positionMs, effectiveDuration)
            ?: com.kennyb1201.kbstream.data.history.ProgressFraction(0f)
        percentText = com.kennyb1201.kbstream.data.history.ProgressUnits
            .percentFromFraction(fraction)
            .value
            .roundToLong()
            .toString()
        invalidPercent = false
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(KBVoid.copy(alpha = 0.5f), KBShapeSmall)
            .padding(10.dp)
    ) {
        Text(
            text = stringResource(
                R.string.history_resume_point_value,
                "${formatMillis(positionMs)} / ${formatDurationMillis(effectiveDuration)}"
            ),
            color = KBTextHi,
            style = MaterialTheme.typography.labelSmall
        )
        Slider(
            value = positionMs.toFloat(),
            onValueChange = { updateFromSlider(it) },
            valueRange = 0f..effectiveDuration.toFloat(),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            HistoryAction(
                label = stringResource(R.string.history_resume_earlier),
                onClick = {
                    updateFromSlider((positionMs - STEP_MS).coerceAtLeast(0L).toFloat())
                }
            )
            HistoryAction(
                label = stringResource(R.string.history_resume_later),
                onClick = {
                    updateFromSlider((positionMs + STEP_MS).coerceAtMost(effectiveDuration).toFloat())
                }
            )
            OutlinedTextField(
                value = percentText,
                onValueChange = { raw ->
                    val filtered = raw.filter { ch -> ch.isDigit() || ch == '.' }
                    percentText = filtered
                    val parsed = filtered.toDoubleOrNull()
                    if (parsed == null || parsed < 0.0 || parsed > 100.0) {
                        invalidPercent = filtered.isNotEmpty()
                    } else {
                        invalidPercent = false
                        val fraction = com.kennyb1201.kbstream.data.history.ProgressUnits
                            .fractionFromPercent(
                                com.kennyb1201.kbstream.data.history.ProgressPercent(
                                    parsed.toFloat()
                                )
                            ).value
                        positionMs = (fraction * effectiveDuration.toFloat())
                            .roundToLong()
                            .coerceIn(0L, effectiveDuration)
                    }
                },
                label = { Text(stringResource(R.string.history_resume_percent_label)) },
                singleLine = true,
                isError = invalidPercent,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(130.dp)
            )
            HistoryAction(
                label = stringResource(R.string.history_resume_set),
                onClick = {
                    if (!invalidPercent) onSetResume(positionMs)
                },
                emphasized = true
            )
        }
        if (invalidPercent) {
            Text(
                text = stringResource(R.string.history_percent_invalid),
                color = KBDanger,
                style = MaterialTheme.typography.labelSmall
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HistoryAction(
                label = stringResource(R.string.history_resume_clear),
                onClick = onClearResume
            )
        }
    }
}

@Composable
private fun HistoryAction(
    label: String,
    onClick: () -> Unit,
    emphasized: Boolean = false
) {
    if (FormFactor.isTv) {
        KBButton(
            label = label,
            onClick = onClick,
            labelColor = if (emphasized) KBAccentText else null
        )
        return
    }
    Text(
        text = label,
        color = if (emphasized) KBTextHi else KBTextLo,
        fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Normal,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier
            .clickable(onClick = onClick)
            .semantics { role = Role.Button }
            .padding(vertical = 6.dp, horizontal = 4.dp)
    )
}

/** Frames the TV entry landing keeps asking before it gives up. */
private const val HISTORY_FOCUS_LAND_FRAMES = 45
private const val STEP_MS = 5L * 60_000L
private const val DEFAULT_EDIT_DURATION_MS = 90L * 60_000L
