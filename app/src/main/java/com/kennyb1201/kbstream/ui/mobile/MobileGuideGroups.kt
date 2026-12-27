package com.kennyb1201.kbstream.ui.mobile

import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import com.kennyb1201.kbstream.data.iptv.IptvGroupIdentity
import com.kennyb1201.kbstream.ui.iptv.GRID_GROUP_UNGROUPED
import com.kennyb1201.kbstream.ui.iptv.GuideViewMode
import com.kennyb1201.kbstream.ui.iptv.applyGroupOrder

/*
 * The phone guide's group rules, kept out of the composable so they can be
 * tested: which chips exist, which channels each chip shows, and how the
 * recently-played queue moves.
 *
 * These are the TV guide's rules, spelled once for the phone: "All", then
 * "Recent" when anything has been played, then "Favorites" when the playlist
 * holds any, then one chip per playlist group title in lineup order. A channel
 * is in a category group by its own `groupTitle`, and Favorites/Recent are
 * membership lists keyed by channel identity - so the same playlist yields the
 * same chips on either screen.
 *
 * No Compose import: nothing here needs one.
 */

/** The reserved group labels. A playlist group literally named one of these
 *  cannot shadow it - the label wins, exactly as on TV. */
internal const val GUIDE_GROUP_ALL = "All"
internal const val GUIDE_GROUP_RECENT = "Recent"
internal const val GUIDE_GROUP_FAVORITES = "Favorites"

/** How many channels the Recent group keeps. */
internal const val GUIDE_RECENT_CAP = 8

/** A channel's stable identity for membership sets (favorites, recents). */
internal fun guideChannelKey(item: IptvChannelWithEpg): String =
    item.channel.id.ifBlank { item.channel.streamUrl }

/**
 * The chip row: "All", then "Recent" when [recentKeys] is non-empty, then
 * "Favorites" when at least one channel in [channels] is a favorite, then every
 * distinct non-blank playlist group title in lineup order.
 *
 * A label is never repeated: a playlist group called "All" is already covered
 * by the reserved chip, and two groups that trim to the same title are one.
 * A group named like one of the reserved labels is never emitted at all - the
 * three reserved chips own those labels, and a group named "Recent" would
 * otherwise become a second chip with the same label (a hard crash in the
 * guide's LazyRow) or a chip whose membership disagrees with the reserved one.
 */
internal fun guideGroupLabels(
    channels: List<IptvChannelWithEpg>,
    favorites: Set<String>,
    recentKeys: List<String>,
    /**
     * The saved group order (F2k-g). Applied through the SAME rule the TV grid
     * and the list read, so a reorder made on either form shows up on both - and
     * All / Recent / Favorites never move.
     */
    savedOrder: List<String> = emptyList()
): List<String> = applyGroupOrder(buildList {
    add(GUIDE_GROUP_ALL)
    if (recentKeys.isNotEmpty()) add(GUIDE_GROUP_RECENT)
    if (channels.any { guideChannelKey(it) in favorites }) add(GUIDE_GROUP_FAVORITES)
    // Seeded with the labels ALREADY emitted above, not empty: a playlist group
    // literally named "All" (or "Recent"/"Favorites") otherwise produced a
    // second chip with the same label, and the guide renders them with
    // `key = "group:" + label` - so the duplicate was a hard crash
    // (`IllegalArgumentException: Key "group:All" was already used`) on a
    // playlist the provider had simply grouped that way.
    val seen = LinkedHashSet(this)
    val seenIdentities = this.mapTo(HashSet()) { IptvGroupIdentity.identity(it) }
    val displayByIdentity = LinkedHashMap<String, String>()
    channels.forEach { item ->
        val raw = item.channel.groupTitle
        val display = IptvGroupIdentity.display(raw).ifEmpty { GRID_GROUP_UNGROUPED }
        val id = IptvGroupIdentity.identity(raw)
        if (IptvGroupIdentity.isPinned(display)) return@forEach
        val canonical = displayByIdentity.getOrPut(id) { display }
        if (seenIdentities.add(id)) seen.add(canonical)
    }
    addAll(seen - this.toSet())
}, savedOrder)

/**
 * The channels of [label], in the order the list should render them.
 *
 * A label the current playlist no longer has (the group was removed, or the
 * saved one came from another profile) resolves to an empty list - the caller
 * decides whether that is "back to All" or an empty state.
 */
internal fun guideGroupChannels(
    channels: List<IptvChannelWithEpg>,
    label: String,
    favorites: Set<String>,
    recentKeys: List<String>,
    /** F1: manual favorite order; favorites missing from it follow lineup order. */
    favoriteOrder: List<String> = emptyList()
) : List<IptvChannelWithEpg> {
    return when (IptvGroupIdentity.identity(label)) {
        IptvGroupIdentity.ALL_IDENTITY -> channels
        IptvGroupIdentity.FAVORITES_IDENTITY -> {
            val preferred = channels.filter { guideChannelKey(it) in favorites }
            if (favoriteOrder.isEmpty() || preferred.size < 2) {
                preferred
            } else {
                val orderIndex = HashMap<String, Int>(favoriteOrder.size * 2)
                favoriteOrder.forEachIndexed { index, key -> orderIndex.putIfAbsent(key, index) }
                preferred.sortedWith(
                    compareBy<IptvChannelWithEpg> { item ->
                        orderIndex[guideChannelKey(item)] ?: Int.MAX_VALUE
                    }
                )
            }
        }
        // Newest-first over the persisted play order; keys that no longer resolve
        // (channel removed or hidden) drop out.
        IptvGroupIdentity.RECENT_IDENTITY -> {
            val byKey = channels.associateBy(::guideChannelKey)
            recentKeys.mapNotNull(byKey::get)
        }
        else -> channels.filter {
            IptvGroupIdentity.identity(it.channel.groupTitle) == IptvGroupIdentity.identity(label)
        }
    }
}

/**
 * Whether the grid is the surface on screen: grid view with nothing searched
 * for. A search yields the grid to the list - the search overlay promises the
 * rows it names, and a program hit is a row (F1b).
 */
internal fun guideShowsGrid(view: GuideViewMode, query: String): Boolean =
    view == GuideViewMode.GRID && query.isBlank()

/**
 * Whether the group chip row is shown.
 *
 * The chips are the group filter for the rows on screen, so they are as
 * list-only as the list is - in grid view the groups drawer is the switcher,
 * exactly as the TV sidebar is (F1a). Defined as the negation of
 * [guideShowsGrid] rather than as its own expression, so the chips and the
 * grid can never both be on screen: one predicate, two readings.
 */
internal fun guideShowsGroupChips(view: GuideViewMode, query: String): Boolean =
    !guideShowsGrid(view, query)

/**
 * The Recent queue after [playedKey] is tuned: that channel first, no
 * duplicate, capped at [cap]. Playing the same channel twice moves it to the
 * front rather than adding a second entry.
 */
internal fun nextRecentKeys(
    current: List<String>,
    playedKey: String,
    cap: Int = GUIDE_RECENT_CAP
): List<String> {
    if (playedKey.isBlank()) return current
    return (listOf(playedKey) + current.filterNot { it == playedKey }).take(cap)
}
