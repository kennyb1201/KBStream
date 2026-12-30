package com.kennyb1201.kbstream.ui.history

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.data.db.HISTORY_READ_PAGE_SIZE
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.history.WatchHistoryRepository
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.trackers.PendingTrackerMarksDrain
import com.kennyb1201.kbstream.data.trackers.TrackerRemoveOutcome
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Batch H1–H3: the chronological, per-profile History screen.
 *
 * Reads are paged (no full-table paint). Kids ceiling filtering is view-only:
 * the history rows stay in the profile DB, only the painted page is filtered,
 * and paging advances by the RAW page size so filtered rows never shift the
 * next page's offset. Every destructive action captures the active profile at
 * press time, writes against that pinned profile id, and offers undo; kids
 * destructive presses are parent-PIN gated by the shared gate in the screen.
 */
@HiltViewModel
class HistoryViewModel @Inject constructor(
    application: Application
) : AndroidViewModel(application) {

    enum class Notice {
        READ_FAILED,
        ACTION_FAILED,
        PROFILE_CHANGED,
        UNDO_RESTORED,
        SAVED,
        MARK_TRACKER_PENDING,
        MARK_TRACKER_FAILED
    }

    enum class UndoKind {
        CLEAR_ENTRY,
        CLEAR_RESUME,
        RESTART,
        SET_RESUME,
        MARK_WATCHED,
        MARK_UNWATCHED
    }

    data class UndoOffer(
        val kind: UndoKind,
        val entry: WatchHistoryEntity,
        val rows: List<WatchHistoryEntity>,
        val profileId: String
    )

    data class UiState(
        val loading: Boolean = true,
        val loadingMore: Boolean = false,
        val loadMoreFailed: Boolean = false,
        val error: Notice? = null,
        val entries: List<WatchHistoryEntity> = emptyList(),
        val hasMore: Boolean = true,
        /** Raw rows consumed from the profile DB; drives the next page offset. */
        val rawOffset: Int = 0,
        val actionNotice: Notice? = null,
        val trackerOutcomes: List<PendingTrackerMarksDrain.MarkLegOutcome> = emptyList(),
        val undoOffer: UndoOffer? = null
    )

    private data class ActionOutcome(
        val notice: Notice? = Notice.SAVED,
        val outcomes: List<PendingTrackerMarksDrain.MarkLegOutcome> = emptyList()
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val repository = WatchHistoryRepository(application)
    private val watched = WatchedStatusRepository(application)
    private var generation = 0L
    private var profileId: String = ""

    fun load() {
        val app = getApplication<Application>()
        val pid = activeProfileId(app)
        profileId = pid
        val myGeneration = ++generation
        _state.value = UiState(loading = true)
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) {
                runCatching { repository.getHistoryPage(PAGE_SIZE, 0, pid) }
                    .also {
                        com.kennyb1201.kbstream.data.reporting.CwHistoryDiagnostics
                            .refreshHistoryRowCount(app)
                    }
            }
            if (myGeneration != generation) return@launch
            if (activeProfileId(app) != pid) return@launch
            next.fold(
                onSuccess = { rows ->
                    val filtered = paintRows(rows)
                    _state.value = UiState(
                        loading = false,
                        entries = filtered,
                        rawOffset = rows.size,
                        hasMore = rows.size == PAGE_SIZE
                    )
                },
                onFailure = { failure ->
                    Log.w(TAG, "history page read failed", failure)
                    _state.value = UiState(loading = false, error = Notice.READ_FAILED, hasMore = false)
                }
            )
        }
    }

    fun loadMore() {
        val current = _state.value
        if (current.loading || current.loadingMore || !current.hasMore) return
        val app = getApplication<Application>()
        val pid = profileId
        val myGeneration = generation
        _state.value = current.copy(loadingMore = true, loadMoreFailed = false)
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) {
                runCatching { repository.getHistoryPage(PAGE_SIZE, current.rawOffset, pid) }
            }
            if (myGeneration != generation) return@launch
            if (activeProfileId(app) != pid) return@launch
            next.fold(
                onSuccess = { rows ->
                    val filtered = withContext(Dispatchers.IO) { paintRows(rows) }
                    if (myGeneration != generation) return@launch
                    if (activeProfileId(app) != pid) return@launch
                    _state.update { state ->
                        state.copy(
                            loadingMore = false,
                            loadMoreFailed = false,
                            entries = (state.entries + filtered).distinctBy { it.id },
                            rawOffset = state.rawOffset + rows.size,
                            hasMore = rows.size == PAGE_SIZE
                        )
                    }
                },
                onFailure = { failure ->
                    Log.w(TAG, "history next page read failed", failure)
                    _state.update {
                        it.copy(
                            loadingMore = false,
                            loadMoreFailed = true,
                            actionNotice = Notice.READ_FAILED
                        )
                    }
                }
            )
        }
    }

    fun retryLoadMore() {
        if (_state.value.loadingMore) return
        _state.update { it.copy(loadMoreFailed = false) }
        loadMore()
    }

    /** Reloads the rows currently loaded, preserving notice/undo feedback. */
    private suspend fun refreshEntries() {
        val app = getApplication<Application>()
        val pid = profileId
        val limit = _state.value.rawOffset.coerceAtLeast(PAGE_SIZE)
        val next = runCatching { repository.getHistoryPage(limit, 0, pid) }
        if (activeProfileId(app) != pid) return
        next.fold(
            onSuccess = { rows ->
                val filtered = paintRows(rows)
                if (activeProfileId(app) != pid) return
                _state.update { state ->
                    state.copy(
                        loading = false,
                        loadMoreFailed = false,
                        error = null,
                        entries = filtered,
                        rawOffset = rows.size,
                        hasMore = rows.size >= limit
                    )
                }
            },
            onFailure = { failure ->
                Log.w(TAG, "history refresh failed", failure)
                _state.update { it.noticeOrAction(Notice.READ_FAILED) }
            }
        )
    }

    private fun UiState.noticeOrAction(notice: Notice): UiState =
        if (error != null) copy(actionNotice = notice) else copy(error = notice)

    private fun performAction(
        kind: UndoKind,
        label: String,
        entry: WatchHistoryEntity,
        snapshot: suspend (String) -> List<WatchHistoryEntity>,
        write: suspend (String) -> ActionOutcome
    ) {
        val app = getApplication<Application>()
        val pid = profileId
        if (pid.isBlank() || activeProfileId(app) != pid) {
            _state.update { it.copy(actionNotice = Notice.PROFILE_CHANGED) }
            return
        }
        viewModelScope.launch {
            val result: Result<Pair<List<WatchHistoryEntity>, ActionOutcome>> =
                withContext(Dispatchers.IO) {
                    if (activeProfileId(app) != pid) {
                        Result.failure(ProfileChangedException())
                    } else {
                        runCatching {
                            val rows = snapshot(pid)
                            val outcome = write(pid)
                            rows to outcome
                        }
                    }
                }
            if (activeProfileId(app) != pid) {
                load()
                return@launch
            }
            com.kennyb1201.kbstream.data.reporting.CwHistoryDiagnostics
                .recordHistoryEdit(label, result.isSuccess)
            result.fold(
                onSuccess = { (rows, outcome) ->
                    _state.update { state ->
                        state.copy(
                            error = null,
                            actionNotice = outcome.notice,
                            trackerOutcomes = outcome.outcomes,
                            undoOffer = UndoOffer(kind, entry, rows, pid)
                        )
                    }
                    withContext(Dispatchers.IO) { refreshEntries() }
                },
                onFailure = { failure ->
                    val notice = if (failure is ProfileChangedException) {
                        Notice.PROFILE_CHANGED
                    } else {
                        Log.w(TAG, "history action failed: $label", failure)
                        Notice.ACTION_FAILED
                    }
                    _state.update { it.copy(actionNotice = notice) }
                }
            )
        }
    }

    fun clearEntry(entry: WatchHistoryEntity) = performAction(
        kind = UndoKind.CLEAR_ENTRY,
        label = "clear-entry",
        entry = entry,
        snapshot = { pid -> listOfNotNull(repository.getById(entry.id, pid)) },
        write = { pid ->
            repository.deleteAnyEntry(entry.id, pid)
            ActionOutcome(notice = Notice.SAVED)
        }
    )

    fun clearResume(entry: WatchHistoryEntity) = performAction(
        kind = UndoKind.CLEAR_RESUME,
        label = "clear-resume",
        entry = entry,
        snapshot = { pid -> listOfNotNull(repository.getById(entry.id, pid)) },
        write = { pid ->
            repository.clearResumePoint(entry.id, pid)
            ActionOutcome(notice = Notice.SAVED)
        }
    )

    fun restartKeepingCompletions(entry: WatchHistoryEntity) = performAction(
        kind = UndoKind.RESTART,
        label = "restart",
        entry = entry,
        snapshot = { pid -> repository.getRowsForParentFlavors(entry.parentId, pid) },
        write = { pid ->
            repository.restartKeepingCompletions(entry.parentId, pid)
            ActionOutcome(notice = Notice.SAVED)
        }
    )

    fun setResumePoint(entry: WatchHistoryEntity, positionMs: Long) = performAction(
        kind = UndoKind.SET_RESUME,
        label = "set-resume",
        entry = entry,
        snapshot = { pid -> listOfNotNull(repository.getById(entry.id, pid)) },
        write = { pid ->
            repository.setResumePoint(
                id = entry.id,
                positionMs = positionMs.coerceAtLeast(0L),
                profileId = pid
            )
            ActionOutcome(notice = Notice.SAVED)
        }
    )

    fun markWatched(entry: WatchHistoryEntity) = performAction(
        kind = UndoKind.MARK_WATCHED,
        label = "mark-watched",
        entry = entry,
        snapshot = { pid -> repository.getRowsForParentFlavors(entry.parentId, pid) },
        write = { pid ->
            val outcomes = watched.markWatchedLocal(
                id = entry.parentId,
                type = entry.type,
                title = entry.name,
                posterUrl = entry.poster,
                profileId = pid
            )
            ActionOutcome(
                notice = markNotice(outcomes),
                outcomes = outcomes
            )
        }
    )

    fun markUnwatched(entry: WatchHistoryEntity) = performAction(
        kind = UndoKind.MARK_UNWATCHED,
        label = "mark-unwatched",
        entry = entry,
        snapshot = { pid -> repository.getRowsForParentFlavors(entry.parentId, pid) },
        write = { pid ->
            watched.markUnwatchedLocal(entry.parentId, entry.type, profileId = pid)
            ActionOutcome(notice = Notice.SAVED)
        }
    )

    /**
     * Batch H2/B4: restore the pre-press snapshot. The write uses the profile
     * captured when the action was pressed; if the viewer switched since, the
     * undo refuses and reloads the incoming profile instead of touching it.
     */
    fun undo() {
        val offer = _state.value.undoOffer ?: return
        val app = getApplication<Application>()
        if (activeProfileId(app) != offer.profileId) {
            _state.update { it.copy(actionNotice = Notice.PROFILE_CHANGED) }
            return
        }
        val pid = offer.profileId
        viewModelScope.launch {
            val result: Result<Unit> = withContext(Dispatchers.IO) {
                if (activeProfileId(app) != pid) {
                    Result.failure(ProfileChangedException())
                } else {
                    runCatching { restoreUndo(offer) }
                }
            }
            if (activeProfileId(app) != pid) {
                load()
                return@launch
            }
            result.fold(
                onSuccess = {
                    _state.update { state ->
                        state.copy(
                            error = null,
                            actionNotice = Notice.UNDO_RESTORED,
                            trackerOutcomes = emptyList(),
                            undoOffer = null
                        )
                    }
                    withContext(Dispatchers.IO) { refreshEntries() }
                },
                onFailure = { failure ->
                    if (failure is ProfileChangedException) {
                        _state.update { it.copy(actionNotice = Notice.PROFILE_CHANGED) }
                    } else {
                        Log.w(TAG, "history undo failed: ${offer.kind}", failure)
                        _state.update { it.copy(actionNotice = Notice.ACTION_FAILED) }
                    }
                }
            )
        }
    }

    fun dismissMessage() {
        _state.update {
            it.copy(actionNotice = null, trackerOutcomes = emptyList(), undoOffer = null)
        }
    }

    private suspend fun restoreUndo(offer: UndoOffer) {
        val pid = offer.profileId
        when (offer.kind) {
            UndoKind.CLEAR_ENTRY,
            UndoKind.CLEAR_RESUME,
            UndoKind.RESTART,
            UndoKind.SET_RESUME -> {
                repository.restoreRows(offer.rows, pid, republish = true)
            }
            UndoKind.MARK_WATCHED -> {
                val markerId = "mark:${offer.entry.type}:${offer.entry.parentId}"
                if (offer.rows.none { it.id == markerId }) {
                    runCatching { repository.deleteAnyEntry(markerId, pid) }
                }
                runCatching {
                    watched.clearWatchedOverride(offer.entry.parentId, offer.entry.type)
                }
                repository.restoreRows(offer.rows, pid, republish = true)
            }
            UndoKind.MARK_UNWATCHED -> {
                runCatching {
                    watched.markWatchedLocal(
                        id = offer.entry.parentId,
                        type = offer.entry.type,
                        title = offer.entry.name,
                        posterUrl = offer.entry.poster,
                        profileId = pid
                    )
                }
                val markerId = "mark:${offer.entry.type}:${offer.entry.parentId}"
                if (offer.rows.none { it.id == markerId }) {
                    runCatching { repository.deleteAnyEntry(markerId, pid) }
                }
                repository.restoreRows(offer.rows, pid, republish = true)
            }
        }
    }

    private fun markNotice(outcomes: List<PendingTrackerMarksDrain.MarkLegOutcome>): Notice {
        val failed = outcomes.any {
            it.outcome == TrackerRemoveOutcome.FAILED ||
                it.outcome == TrackerRemoveOutcome.UNRESOLVED
        }
        if (failed) return Notice.MARK_TRACKER_FAILED
        val pending = outcomes.any {
            it.outcome == TrackerRemoveOutcome.NOT_CONFIGURED ||
                it.outcome == TrackerRemoveOutcome.REFUSED
        }
        return if (pending) Notice.MARK_TRACKER_PENDING else Notice.SAVED
    }

    /** Kids ceiling filters paint only; the history rows remain in the DB. */
    private suspend fun paintRows(rows: List<WatchHistoryEntity>): List<WatchHistoryEntity> {
        if (rows.isEmpty()) return rows
        val app = getApplication<Application>()
        val hiddenKeys = runCatching {
            com.kennyb1201.kbstream.data.library.HiddenTitles.keys(app)
        }.getOrDefault(emptySet())
        val visible = if (hiddenKeys.isEmpty()) rows else rows.filter { row ->
            val imdb = row.parentId.takeIf { it.startsWith("tt") }
            val tmdb = row.parentId.removePrefix("tmdb:")
                .takeIf { row.parentId.startsWith("tmdb:") }
            !com.kennyb1201.kbstream.data.library.HiddenTitles.hides(
                hiddenKeys,
                row.type,
                row.name,
                null,
                imdb,
                tmdb
            )
        }
        val profile = ProfileManager.activeProfile.value ?: return visible
        if (profile.kidsMaxAge == null) return visible
        val tmdb = runCatching { TmdbRepository.getInstance(app) }.getOrNull()
            ?: return visible
        return visible.filter { row ->
            runCatching { tmdb.kidsAllowedById(row.parentId, row.type) }
                .getOrDefault(false)
        }
    }

    private fun activeProfileId(app: Application): String =
        ProfileStorage.activeProfileId(app) ?: "default"

    private class ProfileChangedException : IllegalStateException("profile changed")

    companion object {
        private const val TAG = "HistoryViewModel"
        const val PAGE_SIZE = HISTORY_READ_PAGE_SIZE
    }
}
