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
    val collapseSeenAtMs: Long = 0L,
    /**
     * The count of the read being confirmed, or 0 when none is (spec
     * 2026-12-11, F4). A confirmation has to be of the SAME-OR-WORSE count:
     * otherwise a source that answers 51, then 26, then 14 would "confirm" a
     * smaller number with evidence about a larger one and ratchet its way down
     * one read at a time - which is exactly the reported 100 -> 51 -> 26 -> 14
     * loss.
     */
    val pendingLowerCount: Int = 0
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

/** A partial drop below the pin-count baseline, waiting for its confirming read. */
const val PINNED_RAIL_GUARD_RATCHET_WAIT = "ratchet-wait"

/** A partial drop confirmed by a second agreeing read: the prune is allowed. */
const val PINNED_RAIL_GUARD_PRUNE = "prune"

/**
 * How long a collapsed answer must stand before a second one is believed.
 *
 * The BingeCat rows cache's TTL, because that is the app's own definition of
 * "this is a fresh read" for the same data; a shorter window would confirm a
 * collapse with two reads of the same cached mistake.
 */
const val PINNED_RAIL_COLLAPSE_REPEAT_MS = 30L * 60L * 1000L

/**
 * How long a PARTIAL drop must stand before a second read may accept it
 * (spec 2026-12-11, F4).
 *
 * Longer than the collapse window on purpose: a collapse to nothing is either a
 * failed read or a deleted account, while a partial drop is the shape a paged
 * or rate-limited read takes - and that is the one that used to ratchet a rail
 * list down a little on every refresh.
 */
const val PINNED_RAIL_RATCHET_CONFIRM_MS = 60L * 60L * 1000L

/**
 * Whether one source's [liveCount] answer may prune its [pinsForSource] pins.
 *
 * Two floors now stand under a prune (spec 2026-12-11, F4):
 *
 *  - **A baseline seeded from the pins themselves.** The effective last-good
 *    count is `max(lastGoodCount, pinsForSource)`: a first reconcile on a fresh
 *    install has no history, and "one of ten" used to look like an ordinary
 *    shrink because there was nothing to compare it to. A read that cannot
 *    account for the pinned lists never prunes them.
 *  - **A confirmation of the SAME-OR-WORSE count.** A drop below the baseline is
 *    held, and only a later read at the same-or-lower count, at least the
 *    window apart, may accept it. A 100 -> 51 -> 26 sequence therefore never
 *    confirms: 26 is not 51's confirmation, and 51 was not 100's.
 *
 * A source that answers with NOTHING while pins name it is still the special
 * case it was: [PINNED_RAIL_GUARD_COLLAPSE], believed one TTL later, because a
 * genuinely deleted-everything account has to converge.
 *
 * [state] carries the baseline and the pending confirmation, and the verdict
 * returns the state to store. A well-formed answer clears both and becomes the
 * new good count.
 */
fun guardPinnedRailPrune(
    pinsForSource: Int,
    liveCount: Int,
    state: PinnedRailGuardState,
    nowMs: Long,
    repeatMs: Long = PINNED_RAIL_COLLAPSE_REPEAT_MS,
    ratchetMs: Long = PINNED_RAIL_RATCHET_CONFIRM_MS
): PinnedRailGuardVerdict {
    val live = liveCount.coerceAtLeast(0)
    // The pins are EVIDENCE, not a memory: a read that cannot account for them
    // is below the floor no matter what the last accepted count was.
    val baseline = maxOf(state.lastGoodCount, pinsForSource.coerceAtLeast(0))
    val belowBaseline = baseline > 0 && live < baseline
    if (!belowBaseline) {
        return PinnedRailGuardVerdict(
            allow = true,
            guard = PINNED_RAIL_GUARD_NONE,
            state = state.copy(
                lastGoodCount = live,
                collapseSeenAtMs = 0L,
                pendingLowerCount = 0
            )
        )
    }
    // A collapse to NOTHING keeps its own, shorter window.
    val total = live <= 0
    val window = if (total) repeatMs else ratchetMs
    val seenAt = state.collapseSeenAtMs
    val pendingCount = state.pendingLowerCount
    // AGREEMENT is the whole rule: the confirming read must report the SAME
    // count this device is confirming, and the stamp says how long that
    // pending answer has stood. `seenAt > 0` is what marks a pending claim, so
    // a collapse to zero (pending count 0) confirms like any other count.
    //
    // A LOWER read is a different claim, not a confirmation - that is what
    // stops 100 -> 51 -> 26, where each read "confirms" the one before it and
    // the rails are gone in three refreshes.
    val agrees = live == pendingCount
    val confirmed = seenAt > 0L && agrees && nowMs - seenAt >= window
    if (confirmed) {
        return PinnedRailGuardVerdict(
            allow = true,
            guard = if (total) PINNED_RAIL_GUARD_SECOND_READ else PINNED_RAIL_GUARD_PRUNE,
            state = state.copy(
                lastGoodCount = live,
                collapseSeenAtMs = 0L,
                pendingLowerCount = 0
            )
        )
    }
    // Held: the pin set is not trusted to this answer. The FIRST stamp of a
    // confirmation is kept, not overwritten - a read every launch must still add
    // up to the window passing - but a read that is HIGHER than the one being
    // confirmed replaces it, because it is a different claim.
    val keepStamp = seenAt > 0L && agrees
    return PinnedRailGuardVerdict(
        allow = false,
        guard = if (total) PINNED_RAIL_GUARD_COLLAPSE else PINNED_RAIL_GUARD_RATCHET_WAIT,
        state = state.copy(
            collapseSeenAtMs = if (keepStamp) seenAt else nowMs,
            pendingLowerCount = if (keepStamp) pendingCount else live
        )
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
