package com.kennyb1201.kbstream.ui.home

/**
 * What a local "next up" walk's answer depends on (spec 2026-12-08, F2).
 *
 * Field paste: builds 4, 5 and 6 each paid `localNextUp enrich=+3.2–4.3 s` and
 * `walk=+5.6–6.1 s` for an unchanged answer. The walk re-reads the seasons of
 * every finished show (101 candidates, 2,652 rows) to find each show's next
 * unwatched aired episode — and nothing about its answer can change until the
 * watched set does.
 *
 * So the walk is keyed by its INPUTS: the progress slice it was handed (each
 * row's identity, show, position and watched count) and the shows the pass had
 * already proved caught up. Two builds with the same key have to produce the
 * same cards, because the only things that move the answer - a new watch, a new
 * episode landed, a show added or removed - all show up in one of them.
 *
 * Deliberately NOT in the key: card art, ratings, remaining minutes and the
 * ordering clock. Those are enriched onto the cards by other passes, and folding
 * them in would make this cache miss on every build for no gain.
 */
internal object LocalNextUpWalkKey {

    fun of(localItems: List<UpNextItem>, caughtUpKeys: Collection<String>): String =
        buildString {
            localItems.forEach { card ->
                append(card.id).append(':')
                append(card.parentId.orEmpty()).append(':')
                append(card.season ?: -1).append(':')
                append(card.episode ?: -1).append(':')
                append(card.episodesWatched ?: -1).append('|')
            }
            append('#')
            // Sorted: the map's iteration order is not a property of its inputs,
            // and a key that changes with it would miss on a rebuild that read
            // the same verdicts in a different order.
            append(caughtUpKeys.sorted().joinToString(","))
        }
}
