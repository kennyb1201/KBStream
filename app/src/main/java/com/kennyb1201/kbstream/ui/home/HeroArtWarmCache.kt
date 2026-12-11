package com.kennyb1201.kbstream.ui.home

import java.util.concurrent.ConcurrentHashMap

/**
 * The last hero artwork this process KNOWS for a card, keyed by the card's own
 * request id - what a switch can paint before any leg answers (spec
 * 2026-12-11, F1).
 *
 * The 6898 paste: `hero.switch n=9 cached=9 p50=465ms resolveP50=596ms
 * drawP50=29ms`. The resolve is the switch, and the resolve is the artwork URL
 * lookup - a `/images` read or a cache hit that still has to travel through the
 * resolve chain (`tt` ids wait for the enriched detail first). The lookahead
 * had already resolved the URL for most of those cards (`hits=19`), and the
 * hero still could not use it, because a resolved URL lived only in the
 * artwork repository's internal cache, not where a focus arrival could read it
 * synchronously.
 *
 * So this is the arrival-time read: the lookahead files its answer here, the
 * hero's own published art files here, and the resolve publishes the known
 * backdrop/logo on the settle frame. The bitmap still has to be ready before
 * the hero SWAPS, and the fresh legs still refine the answer - this only makes
 * the URL a fact the switch can start from.
 *
 * Bounded and process-wide: an evening of browsing resolves hundreds of
 * heroes, and a card that falls off the end simply resolves the ordinary way.
 */
internal object HeroArtWarmCache {

    private const val MAX_ENTRIES = 96

    /** One card's known art: URLs, and the TMDB id they were resolved with. */
    data class Known(
        val backdropUrl: String? = null,
        val logoUrl: String? = null,
        /**
         * The TMDB id the answer came from, when it is known. It is what lets a
         * second visit resolve art WITHOUT waiting for the enriched detail
         * (`tt` ids otherwise await it, and that await is most of the 465 ms).
         */
        val tmdbId: Int? = null
    ) {
        val isEmpty: Boolean get() = backdropUrl.isNullOrBlank() && logoUrl.isNullOrBlank()
    }

    private val entries = ConcurrentHashMap<String, Known>()

    /** The card's own key: type and id, never a title or a position. */
    fun keyOf(id: String, type: String): String = "$type:$id"

    fun put(id: String, type: String, known: Known) {
        if (known.isEmpty) return
        if (entries.size >= MAX_ENTRIES && !entries.containsKey(keyOf(id, type))) {
            // One old entry goes rather than the new answer: the card being
            // looked at now is the one that will be drawn.
            entries.keys.firstOrNull()?.let { entries.remove(it) }
        }
        entries[keyOf(id, type)] = known
    }

    fun peek(id: String, type: String): Known? = entries[keyOf(id, type)]

    /** Test hook. */
    fun reset() {
        entries.clear()
    }
}

/**
 * The first backdrop a settle may publish, in the order the paste's fix names
 * (spec 2026-12-11, F1).
 *
 * Pure and blank-tolerant: an empty string from any leg is not an answer, so a
 * rung only wins when it actually carries a URL. The order is deliberate -
 * what the lookahead warmed is this exact card's art, the artwork cache is a
 * resolved answer for the same title, the detail's backdrop is TMDB's own
 * choice, and the card's own background is the last thing that cannot be
 * wrong.
 */
internal fun heroFirstBackdrop(
    warm: String?,
    artworkCache: String?,
    detailBackdrop: String?,
    cardBackground: String?
): String? = sequenceOf(warm, artworkCache, detailBackdrop, cardBackground)
    .firstOrNull { !it.isNullOrBlank() }

/**
 * The same question for the logo, with no card fallback: a title has no
 * background-logo rung, so only a resolved artwork may fill it.
 */
internal fun heroFirstLogo(warm: String?, artworkCache: String?): String? =
    sequenceOf(warm, artworkCache).firstOrNull { !it.isNullOrBlank() }
