package com.kennyb1201.kbstream.ui.screensaver

import android.content.Context
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.tmdb.StudioSection
import com.kennyb1201.kbstream.ui.components.GlobalLandscapeArtCache
import com.kennyb1201.kbstream.ui.components.LandscapeArtRequest
import com.kennyb1201.kbstream.ui.home.ScreensaverWarmNegativeCache
import com.kennyb1201.kbstream.ui.home.screensaverWarmCandidates
import java.util.Locale

/*
 * The art pass the Browse-shaped TV screens share (spec 2026-11-29, F1/F3).
 *
 * The Library and the five drill-down pages (Tag, Studio, Decade, Collection,
 * Actor) hold TITLES, not rail items: a Library row carries a poster and no
 * backdrop, and a discover item's backdrop is the catalog's default promo art.
 * So their pool is resolved the way TV Detail's is - through the shared
 * landscape resolver, TMDB or nothing - rather than drawn from what the page
 * already holds.
 *
 * What is NOT Detail's is the cost. Detail's pool is capped by construction, so
 * it can afford to resolve every item during the wait; a Library list or a
 * studio page can hold hundreds. These two follow HOME's split instead: the wait
 * warms a sampled prefix of a shuffled pool, and arming reads only the memo,
 * dropping anything that never warmed. Arming therefore never waits on the
 * network. The sample is drawn from what is NOT already warm (spec 2026-11-30,
 * screensaver rotation F1), so the thirty-slot budget buys new titles every wait
 * instead of re-hitting the same warm thirty and never growing the set.
 *
 * The `tmdbOnly` flag is load-bearing: a title's own art on these pages is a
 * poster, and a poster framed as a backdrop is exactly the shape the overlay
 * exists to avoid - the same rule the landscape cards follow for pinned rails.
 */

/** The pool's own identity rule: one slide per title, in the page's order. */
internal fun browseScreensaverPool(items: List<MetaPreview>): List<MetaPreview> =
    items.distinctBy { "${it.id}:${it.type}" }

/**
 * The overlay's own title type for a page's media-type string: the same
 * "series" / "movie" spelling Home's pool and the landscape resolver use, so a
 * title is looked up under the id it already resolved art with.
 */
internal fun screensaverTitleType(mediaType: String?): String {
    val normalized = mediaType?.trim()?.lowercase(Locale.ROOT)
    return when (normalized) {
        "tv", "series", "show" -> "series"
        "movie" -> "movie"
        // Never default unknown to movie: the type label must have no guess to
        // read when the page did not say what the title is.
        else -> normalized?.takeIf { it.isNotBlank() } ?: "unknown"
    }
}

/**
 * The pool of a Tag / Studio / Decade page: every title on every rail, in
 * section order, deduped - the same title rides several rails on these pages.
 *
 * A title with no name cannot say what it is on a slide, so it is not a
 * candidate; that is the only filter these pages add, since their sections are
 * already the profile's own (hidden titles and the kids ceiling were applied by
 * the screen that loaded them).
 */
internal fun studioScreensaverPool(sections: List<StudioSection>): List<MetaPreview> =
    browseScreensaverPool(
        sections.flatMap { section -> section.items }.mapNotNull { railItem ->
            val title = railItem.item.title ?: railItem.item.name
            if (title.isNullOrBlank()) return@mapNotNull null
            MetaPreview(
                id = "tmdb:${railItem.item.id}",
                type = screensaverTitleType(railItem.mediaType),
                name = title
            )
        }
    )

/**
 * The wait's pass: warms the clean backdrop + clearlogo of a sampled prefix of
 * [items], shuffled, through the same memo the pages' cards read.
 */
private val screensaverBrowseNegativeCache = ScreensaverWarmNegativeCache()

internal suspend fun screensaverWarmBrowseTitles(
    context: Context,
    items: List<MetaPreview>
) {
    // "Warm" here is the same gate the arm-time read applies: a memo pair with
    // both a backdrop and a clearlogo. A title with half a pair is not drawable
    // and not finished either, so the budget may spend a slot finishing it.
    // A title that already failed is negative-cached until its TTL expires, so
    // it stops consuming a warm slot on every idle wait (Batch C2).
    val nowMs = System.currentTimeMillis()
    val batch = screensaverWarmCandidates(
        items = items.shuffled(),
        isWarm = { item ->
            val request = LandscapeArtRequest(id = item.id, type = item.type, tmdbOnly = true)
            val art = GlobalLandscapeArtCache.peek(request)
            val pair = art?.first?.isNotBlank() == true && art.second?.isNotBlank() == true
            pair || screensaverBrowseNegativeCache.isBlocked("${item.id}:${item.type}", nowMs)
        }
    )
    GlobalLandscapeArtCache.prefetch(
        context,
        batch.map { item ->
            LandscapeArtRequest(id = item.id, type = item.type, tmdbOnly = true)
        }
    )
    val afterMs = System.currentTimeMillis()
    batch.forEach { item ->
        val request = LandscapeArtRequest(id = item.id, type = item.type, tmdbOnly = true)
        val art = GlobalLandscapeArtCache.peek(request)
        val pair = art?.first?.isNotBlank() == true && art.second?.isNotBlank() == true
        if (!pair) {
            screensaverBrowseNegativeCache.markUnresolvable("${item.id}:${item.type}", afterMs)
        }
    }
}

/**
 * The arm-time pass: [items] whose clean backdrop AND clearlogo have already
 * resolved, in pool order, with that art in place - clean or nothing, exactly
 * as Home's and Detail's shows are built.
 *
 * The memo is read, never the network, so a title that never warmed is dropped
 * from this show instead of holding the overlay at a spinner. A pool whose
 * titles all fail the gate is no show at all.
 */
internal suspend fun screensaverBrowseSlides(
    items: List<MetaPreview>
): List<MetaPreview> =
    items.mapNotNull { item ->
        val request = LandscapeArtRequest(id = item.id, type = item.type, tmdbOnly = true)
        val art = GlobalLandscapeArtCache.peek(request)
            ?: return@mapNotNull null
        val cleanBackdrop = art.first?.takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        val clearlogo = art.second?.takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        item.copy(background = cleanBackdrop, logo = clearlogo)
    }
