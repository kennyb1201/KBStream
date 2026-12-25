package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
import com.kennyb1201.kbstream.data.kb.chipKey
import com.kennyb1201.kbstream.data.library.key
import com.kennyb1201.kbstream.ui.kb.HomeEntry
import com.kennyb1201.kbstream.ui.kb.collectionRailTiles

/*
 * The one spelling of Home's card keys, and the lookup the return-from-Detail
 * restore needs to find the ROW a remembered card lives on.
 *
 * A card key is "<row prefix><content>": a built-in row names its own family
 * (`upnext:`, `upcoming:`, `top-picks|`), a catalog row names its rail
 * (`catalog|<addon>::<catalogId>::<type>|`), and the rows that draw their own
 * tiles name theirs (`folder:`, `shortcut:`, `librail|`). The same title can be
 * a Continue Watching card, an Upcoming card and a catalog card at once, and one
 * key must never mean two places to put the D-pad back - which is why the row is
 * part of the key rather than the content alone.
 *
 * The lookup exists because a card that was never composed cannot be asked for
 * focus: the rails are a LazyColumn, its seeded position is an index into a list
 * whose contents arrive late, and a remembered row that the seed missed is never
 * composed at all. Home then handed focus to the framework's default placement -
 * the head of the first rail (field 2026-11-05: "I opened a Top Picks title, came
 * back, and I was on Continue Watching").
 */

/** Continue Watching cards: `upnext:<item id>`. */
internal const val CONTINUE_WATCHING_CARD_KEY_PREFIX = "upnext:"

/** Upcoming Schedule cards: `upcoming:<episode id>`. */
internal const val UPCOMING_CARD_KEY_PREFIX = "upcoming:"

/** Top Picks for You cards: `top-picks|<type>:<tmdb id>`. */
internal const val TOP_PICKS_CARD_KEY_PREFIX = "top-picks|"

/** Collection folder tiles: `folder:<folder id>` (see `collectionRailTiles`). */
internal const val COLLECTION_CARD_KEY_PREFIX = "folder:"

/** Browse chips: `shortcut:<chip key>` - the full key, never the display name. */
internal const val BROWSE_CARD_KEY_PREFIX = "shortcut:"

/**
 * Pinned Library-rail cards: `librail|<pin key>|<type>:<id>`.
 *
 * Only the literal is shared with [homeEntryItemKey]'s Library rail item key
 * (`librail|<pin key>`): a card's key names the content too, so the two are
 * different keys that happen to start the same way.
 */
internal const val LIBRARY_RAIL_CARD_KEY_PREFIX = "librail|"

/** Every catalog rail's prefix begins here (see [railCardKeyPrefix]). */
internal const val CATALOG_CARD_KEY_PREFIX = "catalog|"

/**
 * The prefix a catalog rail's cards register under.
 *
 * The rail is part of the key because the same title can sit in two catalog
 * rails (routine), and the requester map is one map for the whole screen: keyed
 * on `type:id` alone, the second rail's copy overwrote the first rail's
 * requester, so a return from Detail could land on the wrong rail's copy - or
 * find nothing at all.
 */
internal fun railCardKeyPrefix(rail: Rail): String =
    CATALOG_CARD_KEY_PREFIX + rail.addonName + "::" + rail.catalogId + "::" + rail.type + "|"

/**
 * The card a rail should land on when a behind-row verdict removed the focused
 * card (2026-12-25, Batch B).
 *
 * The surviving list is in painted (chain) order. If the focused card is still
 * there, it is the answer. Otherwise the card now at the old slot is the next
 * surviving neighbour; when the removed card was at the tail, the new last card
 * is the previous neighbour. Null when the rail has no cards left.
 */
internal fun nearestSurvivingCardKey(
    previousKeys: List<String>,
    survivingKeys: List<String>,
    focusedKey: String
): String? {
    if (focusedKey in survivingKeys) return focusedKey
    if (survivingKeys.isEmpty()) return null
    val oldIndex = previousKeys.indexOf(focusedKey)
    if (oldIndex < 0) return null
    return survivingKeys.getOrNull(oldIndex) ?: survivingKeys.last()
}

/**
 * The rails column's item key for one merged entry.
 *
 * One spelling, used by the column AND by the return restore's index
 * arithmetic: the restore reaches an uncomposed row BY KEY, so a key that
 * drifted from the column's would send it to the wrong row.
 */
internal fun homeEntryItemKey(entry: HomeEntry): String = when (entry) {
    is HomeEntry.AddonRail ->
        "rail|" + entry.sourceIndex + "|" + entry.rail.addonName + ":" +
            entry.rail.catalogName + ":" + entry.rail.type
    is HomeEntry.Collection -> "kb|" + (entry.collection.id ?: entry.collection.title)
    is HomeEntry.BrowseRail -> "browse|" + entry.key
    is HomeEntry.BuiltinRail -> "builtin|" + entry.key.removePrefix("builtin:")
    // The same spelling the pinned Library rails' column used when they were
    // appended after the arrangement, so a remembered card still finds its row
    // now that they are placed inside it.
    is HomeEntry.LibraryRail -> "librail|" + entry.pin.key
}

/** The rails column's hero spacer is always its first item. */
internal const val HOME_COLUMN_HERO_SPACER_ITEMS = 1

/**
 * The rails column's item index for the merged entry at [entryIndex].
 *
 * The column is not only the merged entries: the hero spacer is always drawn
 * first, and a loading / empty / all-hidden / error / failed-add-ons status
 * card can sit before them. Rather than duplicate that ladder here - and have
 * it drift from the composition - the distance is READ from the column's own
 * layout: [visibleItems] is (item index, item key) for the items the column has
 * composed, so any one of them that is an entry gives `item index - entry
 * index`. With nothing composed yet, the hero spacer is the only known offset.
 */
internal fun homeColumnIndexForEntry(
    visibleItems: List<Pair<Int, Any?>>,
    mergedEntries: List<HomeEntry>,
    entryIndex: Int
): Int {
    val entryIndexByKey = mergedEntries.withIndex().associate { (index, entry) ->
        homeEntryItemKey(entry) to index
    }
    for ((itemIndex, key) in visibleItems) {
        val index = entryIndexByKey[key as? String ?: continue] ?: continue
        return entryIndex + (itemIndex - index)
    }
    return entryIndex + HOME_COLUMN_HERO_SPACER_ITEMS
}

/**
 * The column index of the row whose cards register under [cardKey], or null when
 * the key names a row this Home does not draw.
 *
 * Every family that can remember a card has a term here: the three built-ins,
 * a catalog rail, a Collection folder tile, a Browse chip and a pinned Library
 * list. Only a key naming no row this Home still draws answers null - a rail
 * since hidden, a list since unpinned, a key from an older arrangement - and the
 * restore treats "no row" as "nothing to scroll to" rather than a failure.
 */
internal fun homeEntryIndexForCardKey(entries: List<HomeEntry>, cardKey: String): Int? {
    val builtin = when {
        cardKey.startsWith(CONTINUE_WATCHING_CARD_KEY_PREFIX) ->
            KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING
        cardKey.startsWith(UPCOMING_CARD_KEY_PREFIX) ->
            KBHomeOrderPrefs.BUILTIN_UPCOMING_SCHEDULE
        cardKey.startsWith(TOP_PICKS_CARD_KEY_PREFIX) ->
            KBHomeOrderPrefs.BUILTIN_TOP_PICKS_FOR_YOU
        else -> null
    }
    if (builtin != null) {
        return entries.indexOfFirst { entry ->
            entry is HomeEntry.BuiltinRail && entry.key == builtin
        }.takeIf { it >= 0 }
    }
    if (cardKey.startsWith(COLLECTION_CARD_KEY_PREFIX)) {
        val folderId = cardKey.removePrefix(COLLECTION_CARD_KEY_PREFIX)
        // A folder with no id never registers a tile (collectionRailTiles drops
        // it before the row is drawn), so a key naming one cannot be remembered.
        return entries.indexOfFirst { entry ->
            entry is HomeEntry.Collection &&
                entry.collection.folders.any { folder -> folder.id == folderId }
        }.takeIf { it >= 0 }
    }
    if (cardKey.startsWith(BROWSE_CARD_KEY_PREFIX)) {
        // The full chip key, not the chip's display name: two chips in one
        // category can share a name, and a name-only match would land the
        // viewer on the wrong chip's rail.
        val chipKey = cardKey.removePrefix(BROWSE_CARD_KEY_PREFIX)
        return entries.indexOfFirst { entry ->
            entry is HomeEntry.BrowseRail &&
                entry.rail.shortcuts.any { shortcut -> shortcut.chipKey() == chipKey }
        }.takeIf { it >= 0 }
    }
    if (cardKey.startsWith(LIBRARY_RAIL_CARD_KEY_PREFIX)) {
        // librail|<pin key>|<type>:<id>. The pin key itself carries a '|'
        // (`list:<source>|<id>`), so the split MUST be on the last one: on the
        // first, the pin key would truncate to `list:<source>` and never match.
        val pinKey =
            cardKey
                .removePrefix(LIBRARY_RAIL_CARD_KEY_PREFIX)
                .substringBeforeLast('|')
        return entries.indexOfFirst { entry ->
            entry is HomeEntry.LibraryRail && entry.pin.key == pinKey
        }.takeIf { it >= 0 }
    }
    if (!cardKey.startsWith(CATALOG_CARD_KEY_PREFIX)) return null
    // catalog|<addon>::<catalogId>::<type>|<content>
    val spec = cardKey
        .removePrefix(CATALOG_CARD_KEY_PREFIX)
        .substringBeforeLast('|')
        .split("::")
    if (spec.size != 3) return null
    return entries.indexOfFirst { entry ->
        entry is HomeEntry.AddonRail &&
            entry.rail.addonName == spec[0] &&
            entry.rail.catalogId.orEmpty() == spec[1] &&
            entry.rail.type == spec[2]
    }.takeIf { it >= 0 }
}

/**
 * The card a glide should LAND on in the row [entry] draws, or null when the
 * row's head card cannot be named from the entry alone.
 *
 * A glide scrolls focus off the card it started on (see `rememberHoldToGlide`),
 * so on release focus has to be put back on something the viewer can actually
 * see - the card the row came to rest on, not the one it left behind: asking for
 * the old card would scroll the list back to it and undo the glide. The first
 * card of the row is that landing, and every catalog row names it exactly the way
 * its own cards register (see [railCardKeyPrefix]).
 *
 * The built-in rows are the exception: their first card belongs to whichever
 * built-in list the row draws, and the pending-item lists a glide may not have
 * seen compose yet - so the caller answers with any key that registered under
 * that row's prefix (the rail's own first card is composed whenever the row is
 * on screen at all).
 *
 * A Collection and a Browse rail name their head card from the entry alone, as
 * a catalog row does. A pinned Library rail cannot: the entry carries the pin,
 * not the rail's loaded items, so `librail|<pin>|<type>:<id>` has no content
 * here - and threading the loaded rail through this path is a separate change.
 * The glide landing is best-effort (the caller falls through to a neighbour),
 * where the return restore must land exactly, so null is the honest answer.
 */
internal fun glideLandingCardKey(
    entry: HomeEntry,
    registeredKeyWithPrefix: (String) -> String?
): String? = when (entry) {
    is HomeEntry.AddonRail -> entry.rail.items.firstOrNull()?.let { meta ->
        railCardKeyPrefix(entry.rail) + "${meta.type}:${meta.id}"
    }

    is HomeEntry.Collection ->
        collectionRailTiles(entry.collection.folders).firstOrNull()?.let { (folderId, _) ->
            COLLECTION_CARD_KEY_PREFIX + folderId
        }

    is HomeEntry.BrowseRail ->
        entry.rail.shortcuts.firstOrNull()?.let { shortcut ->
            BROWSE_CARD_KEY_PREFIX + shortcut.chipKey()
        }

    is HomeEntry.BuiltinRail -> when (entry.key) {
        KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING ->
            registeredKeyWithPrefix(CONTINUE_WATCHING_CARD_KEY_PREFIX)

        KBHomeOrderPrefs.BUILTIN_UPCOMING_SCHEDULE ->
            registeredKeyWithPrefix(UPCOMING_CARD_KEY_PREFIX)

        KBHomeOrderPrefs.BUILTIN_TOP_PICKS_FOR_YOU ->
            registeredKeyWithPrefix(TOP_PICKS_CARD_KEY_PREFIX)

        else -> null
    }

    // Deliberately null: see the KDoc - the entry has no card key to name.
    is HomeEntry.LibraryRail -> null
}
