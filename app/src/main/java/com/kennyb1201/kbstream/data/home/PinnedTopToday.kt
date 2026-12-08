package com.kennyb1201.kbstream.data.home

import com.kennyb1201.kbstream.data.addon.MetaPreview

/**
 * The two built-in "Top ... Today" rails publish the feed as sent (spec
 * 2026-12-08).
 *
 * Field report: "the built in top 10 rails keep showing less than 10 items". The
 * rows are a RANKING - the feed ranks the day's ten, and the add-on states the
 * order it took that ranking in - so a filter that removes one of them does not
 * tighten the ranking, it misreports it: "Top Movies Today" showed seven titles
 * and nothing said why. The three cuts that were doing it (hide-upcoming, the
 * digital-availability verdict, the kids ceiling) all belong to every OTHER
 * surface; here they are gone.
 *
 * What is left is the one cut that is not a content decision: an id the feed
 * repeats. Two cards with one key in a LazyRow is a crash, so the first
 * occurrence wins - and the repeat is REPORTED by the caller rather than
 * dropped in silence, because a duplicate is then the only way a rail can still
 * publish fewer than ten, and that has to be attributable from a log paste.
 */
internal object PinnedTopToday {

    /**
     * [items] in feed order, and the ids the feed repeated (each listed once
     * per extra occurrence).
     */
    class Published(val items: List<MetaPreview>, val repeated: List<String>)

    fun publish(feed: List<MetaPreview>): Published {
        val firstById = LinkedHashMap<String, MetaPreview>()
        val repeated = mutableListOf<String>()
        feed.forEach { meta ->
            if (firstById.putIfAbsent(meta.id, meta) != null) repeated += meta.id
        }
        return Published(firstById.values.toList(), repeated)
    }
}
