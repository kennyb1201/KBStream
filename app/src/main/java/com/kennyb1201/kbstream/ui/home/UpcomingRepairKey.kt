package com.kennyb1201.kbstream.ui.home

/**
 * What the Upcoming repair's answer depends on (spec 2026-12-08, F6).
 *
 * Field paste: `upcoming build total=3657ms repair=3190ms (n=8, seasonFetches=15,
 * maxShow=2452ms 'Comedy Central Presents')`. The repair dates the next upcoming
 * episode of each card from TMDB's season lists - and a show it dated once was
 * dated again on the next Home build, for the same answer.
 *
 * So the pass is keyed by the cards it was given: which show, which target
 * episode, and what the card already says about its air date. Everything the
 * repair can change shows up in one of those; art, ratings and the ordering
 * clock are deliberately left out, because other passes own them and folding
 * them in would make the cache miss on every build.
 */
internal object UpcomingRepairKey {

    fun of(items: List<UpNextItem>): String = buildString {
        items.forEach { item ->
            append(item.id).append(':')
            append(item.parentId.orEmpty()).append(':')
            append(item.season ?: -1).append(':')
            append(item.episode ?: -1).append(':')
            // Batch D: keyed by the enum + date, not a localized display text.
            append(item.airDateKind?.name.orEmpty()).append(':')
            append(item.airDateIso.orEmpty()).append(':')
            append(item.airDateFull.orEmpty()).append('|')
        }
    }
}
