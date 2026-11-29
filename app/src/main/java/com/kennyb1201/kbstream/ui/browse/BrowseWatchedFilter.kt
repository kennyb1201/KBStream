package com.kennyb1201.kbstream.ui.browse

import com.kennyb1201.kbstream.data.tmdb.StudioItem
import com.kennyb1201.kbstream.data.tmdb.StudioSection
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys

/*
 * The UNWATCHED filter the four browse drill-downs share (spec 2026-11-29).
 *
 * Library has had this chip since it was written: the toggle hides every row
 * already marked watched, and it does it as a PRESENTATION pass over rows the
 * screen already holds, in one place (`LibraryViewModel.pushDisplay` /
 * `applyUnwatched`). Tag, Studio, Decade and Collection had no such control -
 * long-pressing one poster at a time was the only way to get a watched title
 * off the page.
 *
 * These two functions are that same pass, so the four pages cannot disagree
 * about what "watched" means or about which tiles survive:
 *
 *  1. [browseTitleIsWatched] is the predicate, and it is the badge's own: the
 *     two id flavors the tiles already test (the resolved IMDb id when one
 *     landed, then the raw `tmdb:<n>` one that needs no resolution). A title is
 *     judged under the TMDB flavor even when its IMDb id has not resolved, so
 *     the filter works on a cold page - and, crucially, never waits on the
 *     resolution pass, which is capped at 300 ids per load while a six-rail
 *     page can carry several times that. Waiting on it would hide titles the
 *     page already badges.
 *  2. [withoutWatched] applies it to rails: watched tiles drop, order is kept,
 *     and a rail that filters down to nothing drops with them.
 *
 * Three rules, inherited rather than invented:
 *
 *  - only FULLY watched drops. [watchedKeys] is the completed set; a started
 *    title (the eye badge, `partialWatchedKeys`) stays, exactly as Library's
 *    `applyUnwatched` drops only `watchedKeys` membership and as the tile
 *    already gives the checkmark the win over the eye.
 *  - a title another profile owns stays. Each view model's `watchedKeys`
 *    pipeline already drops keys a sibling positively owns unless this profile
 *    explicitly marked them, so a sibling's title has no key here and survives -
 *    matching the badge it does not draw.
 *  - a title with no usable id stays. It produces no key under either flavor,
 *    so it is never in [watchedKeys] - Library's "rows without a key always
 *    stay".
 *
 * The canonical sections are never touched: [withoutWatched] takes a list and
 * returns a list, so switching the chip back off restores every title in its
 * original position with no re-fetch.
 */

/**
 * Is the title [tmdbId] already marked watched under [mediaType] (normalized:
 * `"movie"` / `"series"`) - the resolved [imdbId] first, the raw `tmdb:<n>` id
 * second, exactly as the tiles compute their own badges.
 */
internal fun browseTitleIsWatched(
    tmdbId: Int,
    mediaType: String,
    imdbId: String?,
    watchedKeys: Set<String>
): Boolean =
    (imdbId != null && WatchedStatusKeys.key(imdbId, mediaType) in watchedKeys) ||
        WatchedStatusKeys.key(WatchedStatusKeys.tmdbKeyId(tmdbId), mediaType) in watchedKeys

/**
 * [isWatched] against the rails a browse page draws: with [hideWatched] off the
 * same list comes back untouched, and with it on the watched tiles drop, the
 * surviving order is the order they were in, and a rail left with nothing drops
 * whole (what the hidden-titles pass above it already does for its own filter).
 */
internal fun List<StudioSection>.withoutWatched(
    hideWatched: Boolean,
    isWatched: (StudioItem) -> Boolean
): List<StudioSection> {
    if (!hideWatched) return this
    return mapNotNull { section ->
        val kept = section.items.filterNot(isWatched)
        section.takeIf { kept.isNotEmpty() }?.copy(items = kept)
    }
}
