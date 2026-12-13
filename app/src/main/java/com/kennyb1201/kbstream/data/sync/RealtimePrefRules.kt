package com.kennyb1201.kbstream.data.sync

/**
 * What a realtime prefs row is allowed to do to this device (release blocker
 * spec 2026-12-11, F5).
 *
 * Three holes made a replayed or out-of-order event destructive:
 *
 *  - the row's OWNER was never validated, so a row naming a deleted profile
 *    recreated that profile's namespace - token stores included;
 *  - applies ran in parallel, so two events for the same key landed in whichever
 *    order the scheduler chose, not the order the cloud wrote them;
 *  - a hard DELETE was dropped entirely, and a replayed UPSERT could then put
 *    the row back.
 *
 * The decisions here are pure: an owner check, a stamp gate, and the word the
 * diagnostics print. The queue and the tombstone stamps are the storage half
 * ([PrefsApplyStamps]).
 */
internal object RealtimePrefRules {

    /** Apply the row. */
    const val APPLY = "apply"

    /** The row names a profile this device does not have. */
    const val DROP_UNKNOWN_OWNER = "drop-owner"

    /** The row names a profile this device knows is DELETED. */
    const val DROP_DELETED_OWNER = "drop-deleted"

    /** The row's stamp is not newer than what this device already applied. */
    const val DROP_STALE = "drop-stale"

    /** The row's key was DELETED after the row was written. */
    const val DROP_AFTER_DELETE = "drop-delete"

    /**
     * Whether a prefs row may be applied to [owner].
     *
     * A null owner is a legacy, account-wide row: it has no profile to validate
     * and keeps the old rule. A named owner must be one of this device's
     * profiles AND must not be in the deletion tombstones - the same guard the
     * history path already applied, now shared by every table.
     */
    fun ownerAllowed(owner: String?, profileIds: Set<String>, deletedIds: Set<String>): Boolean =
        owner == null || (owner in profileIds && owner !in deletedIds)

    /**
     * Whether [incomingMs] is too old to apply.
     *
     * Only a KNOWN stamp is gated: a legacy payload without one is applied as it
     * always was, because refusing it would drop every blob from an older build.
     * `<=` rather than `<`: a replayed event carries the same stamp as the one
     * already applied, and applying it twice is the duplicate this exists to
     * stop.
     */
    fun isStale(incomingMs: Long?, appliedMs: Long): Boolean =
        incomingMs != null && appliedMs > 0L && incomingMs <= appliedMs

    /**
     * Whether [incomingMs] is the very stamp this device already applied.
     *
     * [isStale] answers "do not apply" for both an OLDER row and the same row
     * again, and that is right - re-applying the same stamp is the duplicate the
     * gate exists to stop. It is NOT right as a diagnostic: the next pull always
     * re-reads the rows this device applied last, so every `secret rows:` entry
     * read `=stale` while nothing was wrong, and a genuinely older row from a
     * sibling looked exactly the same. This splits the two for the verdict word
     * only; the gate keeps [isStale]'s `<=`.
     */
    fun sameStamp(incomingMs: Long?, appliedMs: Long): Boolean =
        incomingMs != null && appliedMs > 0L && incomingMs == appliedMs

    /** Whether a stamp is older than the key's deletion tombstone. */
    fun isDeletedBy(incomingMs: Long?, deletedMs: Long): Boolean =
        incomingMs != null && deletedMs > 0L && incomingMs <= deletedMs

    /**
     * The one word a paste needs for a row: why it did not land, or that it
     * landed. Never a key, an id or a payload.
     */
    fun outcome(
        owner: String?,
        profileIds: Set<String>,
        deletedIds: Set<String>,
        incomingMs: Long?,
        appliedMs: Long,
        deletedMs: Long
    ): String = when {
        !ownerAllowed(owner, profileIds, deletedIds) ->
            if (owner in deletedIds) DROP_DELETED_OWNER else DROP_UNKNOWN_OWNER
        isDeletedBy(incomingMs, deletedMs) -> DROP_AFTER_DELETE
        isStale(incomingMs, appliedMs) -> DROP_STALE
        else -> APPLY
    }
}
