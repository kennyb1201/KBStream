package com.kennyb1201.kbstream.data.library

/**
 * How a STAMPED pins blob from the account is adopted (spec 2026-12-10, F5).
 *
 * A stamped blob is the sibling's state after this device's, so its omissions
 * are the only trace a deliberate unpin leaves - and adopting it whole is what
 * makes an unpin reach the other TV. But the same whole-replace is how ONE bad
 * read cascades: a device that pruned its rails by mistake publishes the smaller
 * set, every sibling adopts it, and the rails are gone everywhere with no way
 * back except re-pinning.
 *
 * So a removal from a stamped blob is held once. The pin stays on this device
 * for one pull, the removal is remembered, and the NEXT pull that still omits it
 * applies it. A deliberate unpin therefore propagates on the sibling's second
 * pull - a few seconds after the first - while a single stale or mistaken blob
 * removes nothing.
 *
 * A pin also never vanishes because its source is unreadable HERE: this rule
 * looks only at the blob, so an outage on this device cannot be turned into a
 * deletion by a sibling that had nothing to say about that list either.
 */
data class PinnedRailAdoption(
    val pins: List<LibraryHomeRailPin>,
    /** Pins the remote omitted and this device accepted the removal of. */
    val removed: List<LibraryHomeRailPin> = emptyList(),
    /** Pins the remote omitted and this device is holding for one more pull. */
    val held: List<LibraryHomeRailPin> = emptyList(),
    /** Removal keys to remember for the next pull. */
    val pending: Set<String> = emptySet()
)

/**
 * [local] pins after adopting a stamped [remote], with [pending] the removals a
 * previous pull already held.
 *
 * A remote pin replaces the local one with the same key (its name may be newer)
 * and a remote-only pin arrives, exactly as a stamped adoption always did. What
 * changes is an omitted local pin: removed only when it is ALSO in [pending].
 */
fun adoptStampedPins(
    local: List<LibraryHomeRailPin>,
    remote: List<LibraryHomeRailPin>,
    pending: Set<String>
): PinnedRailAdoption {
    val remoteByKey = remote.associateBy { it.key }
    val removed = mutableListOf<LibraryHomeRailPin>()
    val held = mutableListOf<LibraryHomeRailPin>()
    val pendingNext = mutableSetOf<String>()
    // LOCAL order survives, exactly as this device's Home arranged it: taking a
    // sibling's pin set must not reshuffle the rails the viewer ordered here. A
    // pin the remote still carries takes the remote's copy of itself (its title
    // may be newer) but keeps the slot it already had.
    val kept = local.mapNotNull { pin ->
        val carried = remoteByKey[pin.key]
        when {
            carried != null -> carried
            pin.key in pending -> {
                removed += pin
                null
            }
            else -> {
                held += pin
                pendingNext += pin.key
                pin
            }
        }
    }
    val localKeys = local.mapTo(mutableSetOf()) { it.key }
    return PinnedRailAdoption(
        pins = kept + remote.filterNot { it.key in localKeys },
        removed = removed,
        held = held,
        pending = pendingNext
    )
}
