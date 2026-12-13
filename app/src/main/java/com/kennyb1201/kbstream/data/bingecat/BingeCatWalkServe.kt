package com.kennyb1201.kbstream.data.bingecat

/**
 * Whether one watched-history read may walk, or must answer with what it kept
 * (F3 of the 2026-12-13 tracker spec, "the burn and the walk").
 *
 * The read already had four separate reasons not to walk - the read leg's park,
 * the walk's own park, a walk that failed within the backoff, and the forced
 * door that skips the first two of those - and each was an `if` in a different
 * place in [BingeCatRepository.watchedHistorySnapshot]. Two more answers were
 * needed for the same paste (`pages=42 outcome=failed parked=1 cached=0`):
 *
 *  - a remove the unmark parked is DUE, and the drain delivers it on the write
 *    leg while the walk burns the account's read budget: the walk stands aside
 *    for one due remove rather than pinning the account on the same refusal;
 *  - the answer it served was the KEPT walk, not a fresh one, and `cached=0`
 *    beside it read as "nothing was served at all".
 *
 * Pure, so the ordering is a unit test rather than a reading of the repository:
 * the walk's park outranks everything (it is the account's own instruction),
 * a due remove outranks the forced door (a forced refresh buys nothing the
 * drain is about to buy), and the forced door still skips the read park and the
 * failure backoff, exactly as before.
 */
internal object BingeCatWalkServeRules {

    /** What one read may do. */
    enum class Decision {
        /** Walk the timeline. */
        WALK,

        /** Answer with the last good walk; the network is not asked. */
        KEPT,

        /** Answer with the last good walk, because a parked remove is due. */
        YIELD_REMOVES
    }

    /**
     * @param forced the explicit-refresh door; skips the read park and the
     *   failure backoff, never the walk's park and never a due remove
     * @param readParked the read leg's own park is armed (a 429 on any read)
     * @param failedRecently a walk failed within the backoff window
     * @param walkParked the walk's own park is armed (see [BingeCatWalkGate])
     * @param removesDue a parked tracker remove is due now (see
     *   `PendingTrackerRemovesDrain`)
     */
    fun decide(
        forced: Boolean,
        readParked: Boolean,
        failedRecently: Boolean,
        walkParked: Boolean,
        removesDue: Boolean
    ): Decision =
        when {
            walkParked -> Decision.KEPT
            removesDue -> Decision.YIELD_REMOVES
            !forced && readParked -> Decision.KEPT
            !forced && failedRecently -> Decision.KEPT
            else -> Decision.WALK
        }
}
