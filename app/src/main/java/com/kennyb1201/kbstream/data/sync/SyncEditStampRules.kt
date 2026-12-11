package com.kennyb1201.kbstream.data.sync

/**
 * The bulk-push stamp rules (release blocker spec 2026-12-11, F2).
 *
 * Three blobs - My List, continue-watching dismissals and the badge pack - used
 * to be built with `updatedAt = System.currentTimeMillis()` and pushed on every
 * bulk push with no gate. A fresh device therefore overwrote the account's list
 * with an empty one, resurrected dismissals a sibling had made, and adopted any
 * badge pack that differed.
 *
 * Two pure rules replace that:
 *
 *  1. the stamp is the last LOCAL edit, never build time;
 *  2. a device that never edited the blob publishes nothing for it - and a
 *     device that only ADOPTED the account's copy is not an editor either.
 *
 * Kept free of Android types so the cases are JVM tests rather than a promise
 * ([SyncEditStamps] is the storage half).
 */
internal data class StampState(
    /** When this device last EDITED the blob, or 0 when it never did. */
    val editMs: Long = 0L,
    /** The newest account stamp this device adopted, or 0. */
    val adoptedMs: Long = 0L
) {
    /** The newest statement this device knows about, local edit or adopted. */
    val floorMs: Long get() = maxOf(editMs, adoptedMs)
}

internal object SyncEditStampRules {

    /** True when this device has an edit of its own to publish. */
    fun shouldPublish(state: StampState): Boolean = state.editMs > 0L

    /** The `updatedAt` a published blob carries: the edit, never `now`. */
    fun stampFor(state: StampState): Long = state.editMs

    /**
     * Whether an incoming account blob may replace the local one.
     *
     * Strictly newer than everything this device already knows (its own edit and
     * anything it adopted) wins; equal or older keeps local. A stamp-less
     * payload from an older build is the OLDEST claim there is, so it only wins
     * on a device that has never edited or adopted.
     */
    fun shouldAdopt(state: StampState, incomingMs: Long?): Boolean =
        incomingMs != null && incomingMs > state.floorMs

    /** The state after a local edit at [nowMs]. */
    fun afterEdit(state: StampState, nowMs: Long): StampState =
        state.copy(editMs = maxOf(state.editMs, nowMs))

    /** The state after adopting a blob stamped [incomingMs]. */
    fun afterAdopt(state: StampState, incomingMs: Long?): StampState {
        if (incomingMs == null || incomingMs <= 0L) return state
        return state.copy(adoptedMs = maxOf(state.adoptedMs, incomingMs))
    }
}
