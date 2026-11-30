package com.kennyb1201.kbstream.ui.mobile

import com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
import com.kennyb1201.kbstream.data.library.key
import com.kennyb1201.kbstream.ui.kb.HomeEntry

/**
 * The column index the phone's "Open Continue Watching" request scrolls to
 * (spec 2026-11-30, audit H2).
 *
 * The bug this closes: the request scrolled the column to item 0, on the belief
 * that the Continue Watching rail is the first section under the billboard. Item
 * 0 is the top bar, the billboard follows it, the seasonal year-review card
 * follows that in December and January, and only then do the arranged entries
 * begin - so with the billboard drawn (the default) the request landed the viewer
 * on the hero, not on the rail they asked for.
 *
 * The index is therefore WALKED from the same data the column draws, in the
 * column's order, with each entry's own guard mirrored (a rail with no cards
 * contributes no item): the count of items before the Continue Watching item.
 * It cannot be read from `listState.layoutInfo.visibleItemsInfo` - the rail is
 * usually off-screen when the request arrives, which is the point of the
 * scroll - and it cannot be derived from the prefs or the clock, because a
 * billboard with no settled page renders nothing and would shift every index by
 * one on exactly the cold-start frames this request is most likely to arrive.
 *
 * Returns null when the column draws no Continue Watching item at all (no cards,
 * or the rail is not in the arrangement): "nothing to scroll to", never a guess.
 * Null is not expected on the request path - the caller waits for the cards - but
 * the helper must not invent an index for a rail that is not drawn.
 */
internal fun mobileHomeContinueWatchingIndex(
    billboardVisible: Boolean,
    yearReviewVisible: Boolean,
    homeEntries: List<HomeEntry>,
    upNextEmpty: Boolean,
    upcomingVisible: Boolean,
    topPicksEmpty: Boolean,
    pinnedRailKeys: Set<String>
): Int? {
    // Item 0 is the top bar; the optional items below it follow in this order
    // (see MobileHomeScreen's column).
    var index = 1
    if (billboardVisible) index += 1
    if (yearReviewVisible) index += 1

    // One LazyColumn item per drawn entry, so entry count and item count are the
    // same walk - each branch below is that entry's guard in the column.
    for (entry in homeEntries) {
        when (entry) {
            is HomeEntry.BuiltinRail ->
                when (entry.key) {
                    KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING -> {
                        // Drawn only with cards (the column's own guard): no
                        // cards, no item, no target.
                        if (upNextEmpty) return null
                        return index
                    }

                    KBHomeOrderPrefs.BUILTIN_UPCOMING_SCHEDULE -> {
                        if (upcomingVisible) index += 1
                    }

                    KBHomeOrderPrefs.BUILTIN_TOP_PICKS_FOR_YOU -> {
                        if (!topPicksEmpty) index += 1
                    }

                    // Any other built-in key is supplied as a catalog rail and
                    // arrives as an AddonRail: the column's `when` has no branch
                    // for it, so it draws nothing here.
                    else -> Unit
                }

            is HomeEntry.LibraryRail -> {
                // The column draws the item only for a pin whose list loaded.
                if (entry.pin.key in pinnedRailKeys) index += 1
            }

            is HomeEntry.Collection -> index += 1
            is HomeEntry.BrowseRail -> index += 1
            is HomeEntry.AddonRail -> index += 1
        }
    }

    return null
}
