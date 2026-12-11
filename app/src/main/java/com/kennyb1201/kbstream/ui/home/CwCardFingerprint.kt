package com.kennyb1201.kbstream.ui.home

/**
 * What Continue Watching's rail actually DRAWS, for the identical-publish
 * suppression (spec 2026-12-08, F2).
 *
 * Field paste: builds 4, 5 and 6 each republished the same 135 cards several
 * times (`publish cards=135` at +1.5 s, +3.3 s, +10 s, +11.9 s, +40 s, +68 s),
 * and each of those publishes re-ran the marker pass and the art warm behind it
 * - for a rail whose cards were unchanged. The sink already refused an EXACTLY
 * equal list, but [UpNextItem] is a data class carrying [UpNextItem.recencyTimestamp],
 * the ordering clock: a rebuild that re-stamps the same cards in the same order
 * produces a list that is not `==` to the published one even though every card
 * on screen is identical. So the comparison is made on the drawn card instead.
 *
 * The projection drops the ordering clock and the internal provisional mark
 * (spec 2026-12-10, F1: the walk's answer clears that mark on cards the rail
 * draws identically, and a publish that changes nothing on screen is a publish
 * the rail does not need) and nothing else. Everything the app READS from a
 * card - its id, its title art, its progress, its episode, its stream - stays
 * in the comparison, because a publish that changes one of those is a publish
 * the rail needs: dropping it is how a card would keep a stale stream URL.
 */
internal object CwCardFingerprint {

    /** [items] with the clock and the provisional mark dropped: nothing draws them. */
    fun of(items: List<UpNextItem>): List<UpNextItem> =
        items.map { card ->
            card.copy(
                recencyTimestamp = 0L,
                advanceProvisional = false
            )
        }

    /** True when the two rails draw the same cards, in the same order. */
    fun same(previous: List<UpNextItem>, next: List<UpNextItem>): Boolean =
        of(previous) == of(next)

    /**
     * What a publish changes, for the `cwload:` line that reports it: `+2 -1
     * ~3` means two cards arrived, one left and three were updated in place.
     *
     * Order alone is not a change the line has to name: a reordered rail has the
     * same cards and the ids sequence differs, which the counts above still
     * show as nothing added or dropped - so an empty summary is printed as
     * `reordered` rather than as "nothing changed", which is the one thing that
     * would make the line lie about why it published.
     */
    fun change(previous: List<UpNextItem>, next: List<UpNextItem>): String {
        val before = of(previous).associateBy { card -> card.id }
        val after = of(next).associateBy { card -> card.id }
        val added = after.keys.count { id -> id !in before }
        val dropped = before.keys.count { id -> id !in after }
        val updated = after.keys.count { id -> before[id] != null && before[id] != after[id] }
        val summary = "+$added -$dropped ~$updated"
        return if (added == 0 && dropped == 0 && updated == 0) {
            "$summary reordered"
        } else {
            summary
        }
    }
}
