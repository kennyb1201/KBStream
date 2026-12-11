package com.kennyb1201.kbstream.data.library

/**
 * The rules that keep a Home rail from being deleted by a bad read, and the
 * identity that keeps a BingeCat rail pointing at its own list (spec 2026-12-10,
 * F1 and F2).
 *
 * The field report is "my BingeCat lists are gone from Home again" (build 6880),
 * and the paste proves the connection was healthy while no rail drew. A prune is
 * the one path that makes that permanent: it WRITES the smaller pin set and
 * publishes it to the account, so every device loses the rail and no later read
 * puts it back. So the decision needs a floor under it.
 *
 * Everything here is pure - a clock in, a verdict out - so the floor is a unit
 * test rather than a promise.
 */

/** What the last ACCEPTED answer for one source said, and when a collapse was first seen. */
data class PinnedRailGuardState(
    val source: String,
    val lastGoodCount: Int = 0,
    /** When this source first answered with a collapse, or 0 when it did not. */
    val collapseSeenAtMs: Long = 0L
)

/** What the guard says about one source's answer this pass. */
data class PinnedRailGuardVerdict(
    /** Whether the answer may prune this source's pins. */
    val allow: Boolean,
    /** `none`, `collapse` or `secondRead`, for the diagnostics line. */
    val guard: String,
    val state: PinnedRailGuardState
)

const val PINNED_RAIL_GUARD_NONE = "none"
const val PINNED_RAIL_GUARD_COLLAPSE = "collapse"
const val PINNED_RAIL_GUARD_SECOND_READ = "secondRead"

/**
 * How long a collapsed answer must stand before a second one is believed.
 *
 * The BingeCat rows cache's TTL, because that is the app's own definition of
 * "this is a fresh read" for the same data; a shorter window would confirm a
 * collapse with two reads of the same cached mistake.
 */
const val PINNED_RAIL_COLLAPSE_REPEAT_MS = 30L * 60L * 1000L

/**
 * Whether one source's [liveCount] answer may prune its [pinsForSource] pins.
 *
 * A source that answers with NOTHING while pins name it, or with less than half
 * of its last accepted count, is a COLLAPSE: it is not believed on the first
 * read. It is recorded, and the same answer is believed only when it repeats at
 * least [repeatMs] after it was first seen - which is what lets a genuinely
 * deleted-everything account converge while a one-off bad read never deletes a
 * rail.
 *
 * [state] carries the last good count and the first collapse stamp, and the
 * verdict returns the state to store. A well-formed answer clears the collapse
 * stamp and becomes the new good count.
 */
fun guardPinnedRailPrune(
    pinsForSource: Int,
    liveCount: Int,
    state: PinnedRailGuardState,
    nowMs: Long,
    repeatMs: Long = PINNED_RAIL_COLLAPSE_REPEAT_MS
): PinnedRailGuardVerdict {
    val collapsed = pinsForSource > 0 && (
        liveCount <= 0 ||
            (state.lastGoodCount > 0 && liveCount * 2 < state.lastGoodCount)
        )
    if (!collapsed) {
        return PinnedRailGuardVerdict(
            allow = true,
            guard = PINNED_RAIL_GUARD_NONE,
            state = state.copy(lastGoodCount = liveCount.coerceAtLeast(0), collapseSeenAtMs = 0L)
        )
    }
    val seenAt = state.collapseSeenAtMs
    val confirmed = seenAt > 0L && nowMs - seenAt >= repeatMs
    if (confirmed) {
        return PinnedRailGuardVerdict(
            allow = true,
            guard = PINNED_RAIL_GUARD_SECOND_READ,
            state = state.copy(lastGoodCount = liveCount.coerceAtLeast(0), collapseSeenAtMs = 0L)
        )
    }
    return PinnedRailGuardVerdict(
        // Held: the pin set is not trusted to this answer. The FIRST stamp is
        // kept, not overwritten - a read every launch must still add up to the
        // window passing, or a source that is broken every morning would never
        // confirm and never converge either.
        allow = false,
        guard = PINNED_RAIL_GUARD_COLLAPSE,
        state = state.copy(collapseSeenAtMs = if (seenAt > 0L) seenAt else nowMs)
    )
}

/** The prefix an older build used for a BingeCat pin keyed on its shelf slot. */
const val PINNED_RAIL_POSITIONAL_PREFIX = "id:"

/**
 * Whether [pin] is a BingeCat pin written under a POSITIONAL id.
 *
 * BingeCat pins carry the list's ref. An older build could write
 * `id:<shelfId(index)>` instead, and that number names whatever list now sits at
 * that index - which is how a rail can start showing a neighbour's rows, and how
 * deleting a list renumbers every pin under it.
 */
fun isPositionalBingeCatPin(pin: LibraryHomeRailPin): Boolean =
    pin.source == LibrarySource.BINGECAT_LIST.name &&
        pin.id.startsWith(PINNED_RAIL_POSITIONAL_PREFIX)

/**
 * What one reconcile decided: the pin set to store, what it removed, which pins
 * were re-pointed, and which it could not resolve.
 *
 * Every field is here so the caller can DIAGNOSE the decision (spec F6) as well
 * as apply it - a paste after the fact has to say which rail went and why.
 */
data class PinnedRailReconcile(
    val pins: List<LibraryHomeRailPin> = emptyList(),
    val removed: List<LibraryHomeRailPin> = emptyList(),
    /** Pins whose id moved to the spelling the service answers under today. */
    val repointed: List<LibraryHomeRailPin> = emptyList(),
    /**
     * Pins kept but not resolvable: a positional BingeCat pin no live list's
     * name matches. Kept, never pruned on positional evidence.
     */
    val unreadable: List<LibraryHomeRailPin> = emptyList()
)

/**
 * The reconcile's identity decision, with BingeCat's ref rule applied.
 *
 * [live] is each answering source's rows; a source missing from the map did not
 * answer and prunes nothing (the rule [withoutVanishedPins] already keeps).
 *
 * BingeCat is the one source with a second identity form: a pin whose id is
 * `id:<n>` was written before the ref rule. Such a pin is NEVER resolved by
 * index - the index names whatever list is there now - and is re-pointed only
 * when its pin NAME matches exactly one live list's name. No match, or an
 * ambiguous one, keeps the pin as it is and reports it as unreadable.
 */
internal fun reconciledRailPins(
    pins: List<LibraryHomeRailPin>,
    live: Map<String, List<LibraryHomeRailLiveList>>
): PinnedRailReconcile {
    if (live.isEmpty()) return PinnedRailReconcile(pins = pins)
    val removed = mutableListOf<LibraryHomeRailPin>()
    val kept = mutableListOf<LibraryHomeRailPin>()
    val unresolved = mutableListOf<LibraryHomeRailPin>()
    pins.forEach { pin ->
        val rows = live[pin.source]
        if (rows == null) {
            kept += pin
        } else if (isPositionalBingeCatPin(pin)) {
            val named = rows.filter { row ->
                row.id.isNotBlank() && row.name.trim().equals(pin.name.trim(), ignoreCase = true)
            }
            when {
                named.size == 1 -> kept += pin.copy(id = named.single().id)
                else -> {
                    kept += pin
                    unresolved += pin
                }
            }
        } else if (rows.any { row -> pin.id in row.spellings }) {
            kept += pin
        } else {
            removed += pin
        }
    }
    // The caller's own set, so the reported re-point is a comparison with what
    // was stored - not with the already re-pointed copies.
    val before = pins
    val resolved = repointedToLiveIds(kept, live)
    // A re-point changes the pin's KEY (the key carries the id), so the
    // comparison has to be the pair the viewer sees: source and name.
    return PinnedRailReconcile(
        pins = resolved,
        removed = removed,
        repointed = resolved.filter { pin ->
            before.any { old -> old.source == pin.source && old.name == pin.name && old.id != pin.id }
        },
        unreadable = resolved.filter { pin ->
            before.any { old -> old.source == pin.source && old.name == pin.name && old.id == pin.id } &&
                unresolved.any { it.source == pin.source && it.name == pin.name && it.id == pin.id }
        }
    )
}
