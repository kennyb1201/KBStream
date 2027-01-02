package com.kennyb1201.kbstream.data.sync

/**
 * How a pulled profiles blob merges ONE profile record (release blocker spec
 * 2026-12-11, F3).
 *
 * The old merge was "remote wins per id", with one exception: an absent
 * `pinHash` kept the local one. Two field failures came out of that:
 *
 *  - a stale blob (an old device coming online) reverted a ceiling, a name or a
 *    PIN the household had just changed on another device;
 *  - clearing a PIN never propagated, because "absent" meant "keep local" - so a
 *    removed PIN stayed on every sibling.
 *
 * The record now carries its own `updatedAtMs`, and the merge is last-write-wins
 * per id: the newer record wins WHOLE (including an absent PIN meaning "this
 * profile has no PIN"), a tie keeps local, and a blob from a build without the
 * stamp is the oldest claim there is.
 *
 * Pure, so the conservative cases (a legacy blob, a tie, a PIN clear) are JVM
 * tests rather than a promise.
 */
internal object ProfileMergeRules {

    const val KEEP_LOCAL = "local"
    const val TAKE_REMOTE = "remote"

    /**
     * Which copy of one profile the merge keeps.
     *
     * Strictly newer wins, so equal stamps keep this device's copy: a tie means
     * two devices wrote at the same millisecond and neither is more right, and
     * flipping between them on every pull is the ping-pong a tie-break exists
     * to stop. A legacy remote record has no stamp, i.e. 0, so it can only win
     * over a local record that has no stamp either.
     */
    fun winner(localEditMs: Long, remoteEditMs: Long): String =
        if (remoteEditMs > localEditMs) TAKE_REMOTE else KEEP_LOCAL

    /**
     * Deterministic winner (Batch C2): a tie picks the lexicographically larger
     * canonical record, so two devices with equal stamps converge on the same
     * copy instead of each keeping its own. Both sides must pass the same pair
     * of keys; only the local/remote roles differ. Future stamps are clamped by
     * [ProfileStampRules.sanitize] before this call.
     */
    fun winnerForRecords(
        localEditMs: Long,
        localTieKey: String,
        remoteEditMs: Long,
        remoteTieKey: String
    ): String = when {
        remoteEditMs > localEditMs -> TAKE_REMOTE
        localEditMs > remoteEditMs -> KEEP_LOCAL
        else -> if (remoteTieKey > localTieKey) TAKE_REMOTE else KEEP_LOCAL
    }

    /**
     * The merged profile's PIN hash, given the winner.
     *
     * When the REMOTE record wins, its own statement decides: an explicit
     * `pinClearedAtMs` means the PIN was removed there (and the clear must
     * propagate), and otherwise the record's `pinHash` is authoritative - which
     * may be absent because the profile has no PIN, which is a statement too.
     * When the LOCAL record wins, its hash stands unchanged.
     */
    fun pinFor(
        chosen: String,
        localPinHash: String?,
        remotePinHash: String?,
        remotePinClearedAtMs: Long
    ): String? = when (chosen) {
        TAKE_REMOTE -> if (remotePinClearedAtMs > 0L) null else remotePinHash
        else -> localPinHash
    }

    /**
     * Batch E: the merged avatar fields, with the same explicit-clear rule as
     * the PIN.
     *
     * When the remote record wins, an absent `customAvatarUrl` or `avatarData`
     * from an older sibling blob is NOT a statement that the avatar was
     * cleared: it is just a field that build did not carry. Keep the local
     * non-null value unless the sender attached its explicit `avatarClearedAtMs`
     * / `avatarDataClearedAtMs` stamp. A newer remote avatar value always wins.
     */
    fun avatarFor(
        chosen: String,
        localCustomAvatarUrl: String?,
        localAvatarData: String?,
        remoteCustomAvatarUrl: String?,
        remoteAvatarData: String?,
        remoteAvatarClearedAtMs: Long = 0L,
        remoteAvatarDataClearedAtMs: Long = 0L,
        localEditMs: Long = 0L,
        remoteEditMs: Long = 0L,
        localAvatarClearedAtMs: Long = 0L,
        localAvatarDataClearedAtMs: Long = 0L,
        localAvatarSetAtMs: Long = 0L,
        remoteAvatarSetAtMs: Long = 0L,
        localAvatarDataSetAtMs: Long = 0L,
        remoteAvatarDataSetAtMs: Long = 0L
    ): Pair<String?, String?> {
        val perField = localEditMs > 0L || remoteEditMs > 0L ||
            localAvatarClearedAtMs > 0L || localAvatarDataClearedAtMs > 0L ||
            localAvatarSetAtMs > 0L || remoteAvatarSetAtMs > 0L ||
            localAvatarDataSetAtMs > 0L || remoteAvatarDataSetAtMs > 0L
        if (!perField) {
            if (chosen != TAKE_REMOTE) return localCustomAvatarUrl to localAvatarData
            val url = remoteCustomAvatarUrl ?: if (remoteAvatarClearedAtMs > 0L) {
                null
            } else {
                localCustomAvatarUrl
            }
            val data = remoteAvatarData ?: if (
                remoteAvatarClearedAtMs > 0L || remoteAvatarDataClearedAtMs > 0L
            ) {
                null
            } else {
                localAvatarData
            }
            return url to data
        }
        // Per-field LWW: each avatar field compares its own clear stamp, so a
        // newer clear on one field clears that field without erasing the other.
        val url = fieldFor(
            chosen = chosen,
            localValue = localCustomAvatarUrl,
            remoteValue = remoteCustomAvatarUrl,
            localEditMs = localEditMs,
            remoteEditMs = remoteEditMs,
            localSetMs = localAvatarSetAtMs,
            remoteSetMs = remoteAvatarSetAtMs,
            localClearedMs = localAvatarClearedAtMs,
            remoteClearedMs = remoteAvatarClearedAtMs
        )
        val data = fieldFor(
            chosen = chosen,
            localValue = localAvatarData,
            remoteValue = remoteAvatarData,
            localEditMs = localEditMs,
            remoteEditMs = remoteEditMs,
            localSetMs = localAvatarDataSetAtMs,
            remoteSetMs = remoteAvatarDataSetAtMs,
            localClearedMs = localAvatarDataClearedAtMs,
            remoteClearedMs = remoteAvatarDataClearedAtMs
        )
        return url to data
    }

    private fun fieldFor(
        chosen: String,
        localValue: String?,
        remoteValue: String?,
        localEditMs: Long,
        remoteEditMs: Long,
        localSetMs: Long,
        remoteSetMs: Long,
        localClearedMs: Long,
        remoteClearedMs: Long
    ): String? {
        // Per-field set/clear stamps (D2): each field orders its own newest
        // event, so a clear on one field can never erase the other field.
        val localOrder = maxOf(localSetMs, localClearedMs)
        val remoteOrder = maxOf(remoteSetMs, remoteClearedMs)
        if (localOrder > 0L || remoteOrder > 0L) {
            if (remoteOrder > localOrder) {
                return if (remoteClearedMs >= remoteSetMs && remoteClearedMs > 0L) null
                else remoteValue
            }
            if (localOrder > remoteOrder) {
                return if (localClearedMs >= localSetMs && localClearedMs > 0L) null
                else localValue
            }
            // Equal nonzero field stamps: keep the chosen record's statement;
            // a clear wins an exact tie so a removal cannot be undone by a
            // simultaneous set.
            return when (chosen) {
                TAKE_REMOTE -> if (remoteClearedMs >= remoteOrder && remoteClearedMs > 0L) null
                else remoteValue ?: localValue
                else -> if (localClearedMs >= localOrder && localClearedMs > 0L) null
                else localValue
            }
        }
        // Legacy path: no per-field stamps exist. Preserve the old chosen-record
        // semantics so blobs from older builds still merge conservatively.
        if (remoteClearedMs > 0L && remoteClearedMs > localClearedMs) return null
        if (localClearedMs > 0L && localClearedMs >= remoteClearedMs) return localValue
        return when {
            chosen == TAKE_REMOTE -> remoteValue ?: localValue
            localValue == null -> remoteValue
            remoteValue != null && remoteEditMs > localEditMs && remoteEditMs > localClearedMs ->
                remoteValue
            else -> localValue
        }
    }

    /**
     * Whether a payload record may be treated as a statement at all.
     *
     * A record with no `updatedAtMs` came from a build that predates the stamp
     * (or a device that never wrote one): it is merged as the oldest claim, so
     * it never replaces a stamped local record.
     */
    fun isLegacy(remoteEditMs: Long): Boolean = remoteEditMs <= 0L
}
