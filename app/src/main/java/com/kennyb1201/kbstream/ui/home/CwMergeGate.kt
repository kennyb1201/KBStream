package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.history.CompletedStamp
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity

/**
 * The Continue Watching merge's input fingerprint.
 *
 * Room re-emits the parents flow on every history write, including a progress
 * save that changes no card. The fingerprint keeps the merge from rebuilding
 * for an identical input while still including the completed-set stamp: the
 * locally-finished verdicts read completed rows outside the parents flow, so a
 * parents-only fingerprint would miss a completion (Myths).
 */
/**
 * F7.2 (smoothness round 2): the fingerprint excludes position-only writes.
 * A progress save updates positionMs and updatedAt; neither changes a card's
 * identity, episode, or completion, so it must not trigger a merge.
 */
internal data class CwMergeRow(
    val id: String,
    val parentId: String,
    val type: String,
    val name: String,
    val episodeTitle: String?,
    val season: Int?,
    val episode: Int?,
    val episodeStreamId: String?,
    val durationMs: Long,
    val isCompleted: Boolean,
    val completedAt: Long?
)

internal fun WatchHistoryEntity.toCwMergeRow(): CwMergeRow = CwMergeRow(
    id = id,
    parentId = parentId,
    type = type,
    name = name,
    episodeTitle = episodeTitle,
    season = season,
    episode = episode,
    episodeStreamId = episodeStreamId,
    durationMs = durationMs,
    isCompleted = isCompleted,
    completedAt = completedAt
)

internal data class CwMergeFingerprint(
    val profileId: String?,
    val refreshTrigger: Long,
    val rows: List<CwMergeRow>,
    val completedCount: Int,
    val completedMaxAt: Long?,
    /** True when this pass answers a player-exit/actor write whose player is gone. */
    val playerExit: Boolean = false
)

internal fun cwMergeFingerprint(
    profileId: String?,
    refreshTrigger: Long,
    rows: List<WatchHistoryEntity>,
    stamp: CompletedStamp
): CwMergeFingerprint = CwMergeFingerprint(
    profileId = profileId,
    refreshTrigger = refreshTrigger,
    rows = rows.map { it.toCwMergeRow() },
    completedCount = stamp.completedCount,
    completedMaxAt = stamp.maxCompletedAt
)

/**
 * Whether a new fingerprint must bypass the playback/walk hold.
 *
 * Completion and removal are the Kin shape: a finished episode's next card or
 * a removed card must land immediately, not wait for a film to end. A profile
 * switch or an explicit refresh is equally urgent. Progress-only writes stay
 * held.
 */
internal fun cwHoldBypass(
    previous: CwMergeFingerprint?,
    next: CwMergeFingerprint
): Boolean {
    if (previous == null) return true
    if (previous.profileId != next.profileId) return true
    if (previous.refreshTrigger != next.refreshTrigger) return true
    if (previous.completedCount != next.completedCount) return true
    if (previous.completedMaxAt != next.completedMaxAt) return true
    if (next.playerExit) return true
    val nextIds = next.rows.mapTo(HashSet()) { it.id }
    return previous.rows.any { it.id !in nextIds }
}

/**
 * The changed local cards for a delta publish into a populated rail.
 *
 * Exit/actor saves update an existing history row (new progress) or add a new
 * local row. Only cards that are new, or whose local facts (progress, target,
 * playhead) changed, are selected: an unchanged rail is not repainted, and an
 * enriched card is only replaced when the local row actually changed.
 */
internal fun localHistoryDelta(
    current: List<UpNextItem>,
    instantItems: List<UpNextItem>
): List<UpNextItem> {
    if (current.isEmpty() || instantItems.isEmpty()) return emptyList()
    val existingByRowId = current.mapNotNull { card ->
        card.historyRowId?.let { id -> id to card }
    }.toMap()
    val seen = HashSet<String>()
    return instantItems.filter { instant ->
        val rowId = instant.historyRowId ?: return@filter false
        if (!seen.add(rowId)) return@filter false
        val existing = existingByRowId[rowId] ?: return@filter true
        existing.progressPercent != instant.progressPercent ||
            existing.startPositionMs != instant.startPositionMs ||
            existing.season != instant.season ||
            existing.episode != instant.episode ||
            // A thin seed has no enriched episode text. That is enrichment the
            // rail already holds, not a local change, so do not repaint the
            // dressed card with the seed over it.
            (existing.episodeTitle != instant.episodeTitle &&
                !instant.episodeTitle.isNullOrBlank()) ||
            (existing.episodeDescription != instant.episodeDescription &&
                !instant.episodeDescription.isNullOrBlank()) ||
            existing.streamUrl != instant.streamUrl
    }
}
