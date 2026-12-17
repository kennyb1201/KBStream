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
internal data class CwMergeFingerprint(
    val profileId: String?,
    val refreshTrigger: Long,
    val rows: List<WatchHistoryEntity>,
    val completedCount: Int,
    val completedMaxAt: Long?
)

internal fun cwMergeFingerprint(
    profileId: String?,
    refreshTrigger: Long,
    rows: List<WatchHistoryEntity>,
    stamp: CompletedStamp
): CwMergeFingerprint = CwMergeFingerprint(
    profileId = profileId,
    refreshTrigger = refreshTrigger,
    rows = rows,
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
    val nextIds = next.rows.mapTo(HashSet()) { it.id }
    return previous.rows.any { it.id !in nextIds }
}
