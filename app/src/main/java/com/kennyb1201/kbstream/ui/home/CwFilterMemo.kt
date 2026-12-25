package com.kennyb1201.kbstream.ui.home

/**
 * The Continue Watching hidden/unaired decision, remembered per card (spec
 * 2026-12-11, F2).
 *
 * `cwFilterPass` ran `upNextContinueWatchingDecision` for EVERY card on every
 * change of the pass's inputs - and a publish from a late tracker arrival
 * changes the list, so a 134-card rail did 134 identity matches on the frame
 * that published it, plus 134 again for the diagnostics lines. That is not a
 * forty-second stall on its own, but it is main-thread work on the one frame the
 * rail was waiting for, and it grows with the card count the spec says must stay
 * uncapped.
 *
 * The decision is a pure function of the card and three inputs (the hidden keys,
 * the show names, the date). So it is cached on the card's own identity plus a
 * VERSION of those inputs: a new publish re-decides only the cards that arrived
 * or changed, and any change to the inputs clears the cache wholesale - a stale
 * verdict is exactly what a cache here must never produce.
 *
 * Bounded on purpose: a rail is at most a few hundred cards, and a device that
 * somehow publishes more must not grow this without a ceiling.
 */
internal class CwFilterMemo(private val max: Int = 512) {

    private var version: String? = null
    private val decisions = LinkedHashMap<String, UpNextHiddenDecision>()

    /**
     * [cards] with their decisions, computed for [version] - the cache is used
     * only for entries this version itself decided, so a change of the hidden
     * set, the show names or the date cannot serve an older answer.
     */
    fun pass(
        cards: List<UpNextItem>,
        version: String,
        decide: (UpNextItem) -> UpNextHiddenDecision
    ): List<Pair<UpNextItem, UpNextHiddenDecision>> {
        if (this.version != version) {
            this.version = version
            decisions.clear()
        }
        return cards.map { card ->
            val key = keyOf(card)
            val held = decisions[key]
            if (held != null) {
                card to held
            } else {
                val decision = decide(card)
                remember(key, decision)
                card to decision
            }
        }
    }

    /** Cards decided under the current version, for the tests. */
    fun size(): Int = decisions.size

    private fun remember(key: String, decision: UpNextHiddenDecision) {
        decisions[key] = decision
        while (decisions.size > max) {
            val eldest = decisions.keys.iterator()
            eldest.next()
            eldest.remove()
        }
    }

    private companion object {
        /**
         * What identifies a card's decision: the CARD's drawn content, not its
         * source id, because the same show can arrive under another leg's id and
         * the verdict must follow the show. Uses the rail's own grouping keys so
         * the two cannot disagree about which cards are the same title.
         */
        fun keyOf(card: UpNextItem): String {
            val keys = upNextGroupingKeys(card).sorted().joinToString("|")
            return "$keys#${card.season}:${card.episode}#${card.airDateKind?.name.orEmpty()}:${card.airDateIso.orEmpty()}#${card.title}"
        }
    }
}
