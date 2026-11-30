package com.kennyb1201.kbstream.ui.screensaver

import com.kennyb1201.kbstream.data.addon.MetaPreview

/**
 * How many related titles Detail offers the show. The "More Like This" rail
 * itself draws at most thirty (see DetailScreen), and the pool must not be
 * wider than the rail it mirrors.
 */
internal const val DETAIL_SCREENSAVER_RELATED_LIMIT = 30

/**
 * How many titles the SIMILAR rung may add on top of the rail (spec 2026-11-30,
 * screensaver rotation F5).
 *
 * The page's own pool - the current title plus at most thirty recommendations -
 * was fixed at 31 by construction, and recommendations for a page are stable,
 * so every show on that page was the same <=31 titles in a different order.
 * Rotation cannot help a pool that size: after one show there is nothing left to
 * draw. TMDB's `/similar` list is the second rung - a different list from
 * `recommendations`, deliberately uncached there, up to 20 a page - and two
 * pages of it widen a typical page to ~1 + 30 + 40 before de-duplication.
 */
internal const val DETAIL_SCREENSAVER_SIMILAR_LIMIT = 40

/**
 * How many TMDB `/similar` pages the fallback rung reads: two, or up to forty
 * titles, which doubled the fixed pool without turning a page open into a paged
 * crawl. A title with a thin similarity list simply stops early.
 */
internal const val DETAIL_SCREENSAVER_SIMILAR_PAGES = 2

/**
 * One related title, as the pool needs it: TMDB's number, the name the rail
 * shows, and which medium it is. A plain triple rather than the wire model so
 * the pool's rule stays a pure function its test can pin.
 */
internal data class ScreensaverRelated(
    val tmdbId: Int,
    val name: String?,
    val series: Boolean
)

/**
 * TV Detail's screensaver pool: the title the viewer is on, then the same
 * related titles the page's own rail shows.
 *
 * Candidates only - each one still needs the clean backdrop + clearlogo the
 * caller's resolve pass looks up, because that pair is the art gate and the
 * whole picture (see hasScreensaverArt). The current title comes first because
 * it is what the viewer was looking at; the rest keep the rail's order.
 *
 * No filtering happens here. Detail's recommendations are already through the
 * screen's own ceiling, digital-release and hidden-title rules, and a second
 * filter would make the show draw titles the rail does not. [type] is the
 * screen's normalized media type ("movie" / "series").
 */
internal fun detailScreensaverCandidates(
    tmdbId: Int?,
    title: String?,
    type: String,
    related: List<ScreensaverRelated>,
    // The fallback (/similar) rung (spec 2026-11-30, screensaver rotation F5):
    // appended AFTER the rail's titles, never before them, so the viewer's
    // "More Like This" stays the pool's second act and the page's own title
    // stays first.
    moreRelated: List<ScreensaverRelated> = emptyList()
): List<MetaPreview> {
    val pool = ArrayList<MetaPreview>(1 + DETAIL_SCREENSAVER_RELATED_LIMIT + DETAIL_SCREENSAVER_SIMILAR_LIMIT)

    if (tmdbId != null && tmdbId > 0 && !title.isNullOrBlank()) {
        pool += MetaPreview(id = "tmdb:$tmdbId", type = type, name = title)
    }

    related.asSequence()
        // TMDB numbers films and shows separately, so the pair - not the number
        // alone - is what makes two entries the same title.
        .distinctBy { it.tmdbId to it.series }
        .filter {
            it.tmdbId > 0 && !(it.tmdbId == tmdbId && it.series == (type == "series"))
        }
        .mapNotNull { rec ->
            val name = rec.name
            if (name.isNullOrBlank()) return@mapNotNull null
            MetaPreview(
                id = "tmdb:${rec.tmdbId}",
                // TMDB numbers films and shows separately, so the same number
                // in both lists is two titles, not a repeat.
                type = if (rec.series) "series" else "movie",
                name = name
            )
        }
        .take(DETAIL_SCREENSAVER_RELATED_LIMIT)
        .toCollection(pool)

    // The second rung, deduped against what the rail already contributed: the
    // same title on both lists is one slide, and the pool's order stays
    // current title, rail, fallback.
    val known = pool.mapTo(HashSet()) { meta -> meta.id to meta.type }
    moreRelated.asSequence()
        .distinctBy { it.tmdbId to it.series }
        .filter {
            it.tmdbId > 0 && !(it.tmdbId == tmdbId && it.series == (type == "series"))
        }
        .mapNotNull { rec ->
            val name = rec.name
            if (name.isNullOrBlank()) return@mapNotNull null
            MetaPreview(
                id = "tmdb:${rec.tmdbId}",
                type = if (rec.series) "series" else "movie",
                name = name
            )
        }
        .filterNot { meta -> (meta.id to meta.type) in known }
        .take(DETAIL_SCREENSAVER_SIMILAR_LIMIT)
        .toCollection(pool)

    return pool
}
