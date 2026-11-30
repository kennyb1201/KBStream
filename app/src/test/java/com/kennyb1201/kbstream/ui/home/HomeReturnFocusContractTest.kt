package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A return from Detail lands on the card that opened it, on every row Home has.
 *
 * The reported failure (2026-11-05, TV): a title opened from "Top Picks for You"
 * came back to Continue Watching. The three lines below are what makes the
 * restore reach a row that is not the first one, and any of them going away
 * silently restores the bug:
 *
 *  - the card keys have ONE spelling, and the row is part of the key, so the
 *    remembered key names the row it lives on;
 *  - the restore is keyed on the rows, not on the composition, because a return
 *    rebuilds them and the remembered card was often composed after the first
 *    window had given up;
 *  - when the card is not composed yet, its ROW is scrolled into view - the
 *    seeded scroll is an index into a list whose contents arrive late, and a
 *    card that never composes can never be asked for focus.
 *
 * HomeViewModel's half (the remembered key and the entry signal) is pinned by
 * [HomeReturnRestoreContractTest]; this file is the screen's half.
 */
class HomeReturnFocusContractTest {

    private val screen: String by lazy { read(SCREEN) }
    private val focus: String by lazy { read(FOCUS) }
    private val slots: String by lazy { read(SLOTS) }

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw AssertionError("could not find $relative walking up from ${System.getProperty("user.dir")}")
    }

    private fun flat(src: String): String = src.replace(Regex("\\s+"), " ")

    @Test
    fun `the card keys have one spelling, and it lives with the row lookup`() {
        assertTrue(
            "the built-in card prefixes must be declared once, beside the lookup " +
                "that turns them into a row: two spellings drift, and the restore " +
                "is the only reader that would notice",
            focus.contains("internal const val CONTINUE_WATCHING_CARD_KEY_PREFIX = \"upnext:\"") &&
                focus.contains("internal const val UPCOMING_CARD_KEY_PREFIX = \"upcoming:\"") &&
                focus.contains("internal const val TOP_PICKS_CARD_KEY_PREFIX = \"top-picks|\"")
        )
        assertTrue(
            "and the screen must not declare its own copies",
            !screen.contains("private const val CONTINUE_WATCHING_CARD_KEY_PREFIX") &&
                !screen.contains("private const val UPCOMING_CARD_KEY_PREFIX") &&
                !screen.contains("private const val TOP_PICKS_CARD_KEY_PREFIX")
        )
        assertTrue(
            "a catalog card is keyed by its RAIL as well as its content - the same " +
                "title sits in several rails, and one key must never name two places " +
                "to put the D-pad back",
            flat(focus).contains(
                "internal fun railCardKeyPrefix(rail: Rail): String = " +
                    "CATALOG_CARD_KEY_PREFIX + rail.addonName + \"::\" + " +
                    "rail.catalogId + \"::\" + rail.type + \"|\""
            )
        )
        assertTrue(
            "and the screen builds its prefix through it, not by hand",
            flat(screen).contains("val catalogCardKeyPrefix = railCardKeyPrefix(rail)")
        )
        assertTrue(
            "the three card families that draw their own tiles - a Collection " +
                "folder, a Browse chip, a pinned Library list - are declared in the " +
                "same place, for the same reason (2026-11-30, audit H1)",
            focus.contains("internal const val COLLECTION_CARD_KEY_PREFIX = \"folder:\"") &&
                focus.contains("internal const val BROWSE_CARD_KEY_PREFIX = \"shortcut:\"") &&
                focus.contains("internal const val LIBRARY_RAIL_CARD_KEY_PREFIX = \"librail|\"")
        )
        assertTrue(
            "and neither the rail that draws them nor the screen declares a copy of " +
                "its own - two spellings drift, and the restore is the only reader " +
                "that would notice",
            !slots.contains("const val COLLECTION_CARD_KEY_PREFIX") &&
                !slots.contains("const val BROWSE_CARD_KEY_PREFIX") &&
                !screen.contains("const val LIBRARY_RAIL_CARD_KEY_PREFIX") &&
                !screen.contains("const val COLLECTION_CARD_KEY_PREFIX") &&
                !screen.contains("const val BROWSE_CARD_KEY_PREFIX")
        )
        assertTrue(
            "the tiles build their keys through the shared declarations",
            slots.contains("val cardKey = COLLECTION_CARD_KEY_PREFIX + folderId") &&
                slots.contains("val cardKey = BROWSE_CARD_KEY_PREFIX + chipKey") &&
                flat(screen).contains(
                    "val cardKey = LIBRARY_RAIL_CARD_KEY_PREFIX + rail.pin.key + \"|\" + " +
                        "meta.type + \":\" + meta.id"
                )
        )
    }

    @Test
    fun `the lookup names the row every built-in family and every catalog row lives on`() {
        assertTrue(
            "Continue Watching, Upcoming and Top Picks are the three rows that draw " +
                "cards without a catalog behind them",
            focus.contains("cardKey.startsWith(CONTINUE_WATCHING_CARD_KEY_PREFIX)") &&
                focus.contains("KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING") &&
                focus.contains("cardKey.startsWith(UPCOMING_CARD_KEY_PREFIX)") &&
                focus.contains("KBHomeOrderPrefs.BUILTIN_UPCOMING_SCHEDULE") &&
                focus.contains("cardKey.startsWith(TOP_PICKS_CARD_KEY_PREFIX)") &&
                focus.contains("KBHomeOrderPrefs.BUILTIN_TOP_PICKS_FOR_YOU")
        )
        assertTrue(
            "a built-in row is found by its key, whatever slot the arrangement put it in",
            flat(focus).contains(
                "entry is HomeEntry.BuiltinRail && entry.key == builtin"
            )
        )
        assertTrue(
            "the offset is read from the column's own layout, never guessed: with " +
                "nothing composed yet only the always-drawn hero spacer is known",
            flat(focus).contains(
                "return entryIndex + (itemIndex - index)"
            ) &&
                flat(focus).contains("return entryIndex + HOME_COLUMN_HERO_SPACER_ITEMS") &&
                focus.contains("internal const val HOME_COLUMN_HERO_SPACER_ITEMS = 1")
        )
        assertTrue(
            "a catalog row is found by the rail the card key names",
            flat(focus).contains("entry is HomeEntry.AddonRail && " +
                "entry.rail.addonName == spec[0] && " +
                "entry.rail.catalogId.orEmpty() == spec[1] && " +
                "entry.rail.type == spec[2]")
        )
        assertTrue(
            "and a key this lookup has no term for answers null rather than " +
                "guessing a row",
            flat(focus).contains("if (!cardKey.startsWith(CATALOG_CARD_KEY_PREFIX)) return null")
        )
        assertTrue(
            "the Collection, Browse and pinned-Library rows are named too, each " +
                "before the catalog fallthrough (2026-11-30: they remembered a key " +
                "this lookup had no term for, so their rows were never scrolled to)",
            flat(focus).contains("cardKey.startsWith(COLLECTION_CARD_KEY_PREFIX)") &&
                flat(focus).contains(
                    "entry is HomeEntry.Collection && entry.collection.folders.any " +
                        "{ folder -> folder.id == folderId }"
                ) &&
                flat(focus).contains("cardKey.startsWith(BROWSE_CARD_KEY_PREFIX)") &&
                flat(focus).contains(
                    "entry is HomeEntry.BrowseRail && entry.rail.shortcuts.any " +
                        "{ shortcut -> shortcut.chipKey() == chipKey }"
                ) &&
                flat(focus).contains("cardKey.startsWith(LIBRARY_RAIL_CARD_KEY_PREFIX)") &&
                flat(focus).contains(
                    "entry is HomeEntry.LibraryRail && entry.pin.key == pinKey"
                )
        )
        assertTrue(
            "all three branches sit before the catalog fallthrough, so an unknown " +
                "key still answers null exactly as before",
            indexOf(COLLECTION_BRANCH) in 0 until indexOf(CATALOG_FALLTHROUGH) &&
                indexOf(BROWSE_BRANCH) in 0 until indexOf(CATALOG_FALLTHROUGH) &&
                indexOf(LIBRARY_BRANCH) in 0 until indexOf(CATALOG_FALLTHROUGH)
        )
        assertTrue(
            "the browse match is on the full chip key, never the display name: two " +
                "chips in one category can share a name",
            flat(focus).contains("shortcut.chipKey() == chipKey") &&
                !flat(focus).contains("shortcut.name ==")
        )
        assertTrue(
            "and the Library key is split on its LAST bar: the pin key itself is " +
                "'list:<source>|<id>', so a first-bar split would never match",
            flat(focus)
                .substringAfter("cardKey.startsWith(LIBRARY_RAIL_CARD_KEY_PREFIX)")
                .substringBefore("entry is HomeEntry.LibraryRail")
                .contains("substringBeforeLast('|')")
        )
    }

    @Test
    fun `a glide lands on a collection's first tile and a browse rail's first chip`() {
        assertTrue(
            "the entry alone names a collection's head card, as a catalog row's does",
            flat(focus).contains(
                "is HomeEntry.Collection -> collectionRailTiles(entry.collection.folders)" +
                    ".firstOrNull()?.let { (folderId, _) -> COLLECTION_CARD_KEY_PREFIX + folderId }"
            )
        )
        assertTrue(
            "and a browse rail's, by the first chip's full key",
            flat(focus).contains(
                "is HomeEntry.BrowseRail -> entry.rail.shortcuts.firstOrNull()?.let " +
                    "{ shortcut -> BROWSE_CARD_KEY_PREFIX + shortcut.chipKey() }"
            )
        )
        assertTrue(
            "a pinned Library rail stays null, deliberately: its entry carries the " +
                "pin, not the loaded items, so the head card cannot be named - the " +
                "glide falls through to a neighbour instead",
            flat(focus).contains("is HomeEntry.LibraryRail -> null") &&
                flat(focus).contains("glide landing is best-effort")
        )
    }

    @Test
    fun `the restore is re-armed by the rows and brings the remembered row into view`() {
        assertTrue(
            "keyed on the rows: a return rebuilds them, and a one-shot window " +
                "expires before the remembered card is composed",
            screen.contains("LaunchedEffect(mergedEntries) {")
        )
        assertTrue(
            "a landing is final, so a later rebuild cannot drag the viewer back",
            screen.contains("var homeReturnLanded by remember {") &&
                flat(screen).contains("if (landed) { homeReturnLanded = true " +
                    "return@LaunchedEffect }")
        )
        assertTrue(
            "a deliberate press ends the restore, the same latch the Continue " +
                "Watching landing obeys",
            flat(screen).contains("repeat(HOME_RETURN_FOCUS_STEPS) { " +
                "if (viewerMovedFocusSinceEntry) return@LaunchedEffect")
        )
        assertTrue(
            "an uncomposed card is reached by scrolling its ROW into view - only " +
                "when it is not registered, so a landing never jumps the column",
            flat(screen).contains(
                "if (railFocusRequesters[wanted] == null) { " +
                    "homeEntryIndexForCardKey(mergedEntries, wanted)?.let { entryIndex ->"
            )
        )
        assertTrue(
            "and the entry index is converted into the COLUMN's own numbering " +
                "before it is scrolled to: the hero spacer and any status card sit " +
                "before the rails, so an entry index is not a column index",
            flat(screen).contains(
                "val columnIndex = homeColumnIndexForEntry( " +
                    "visibleItems = visible, mergedEntries = mergedEntries, " +
                    "entryIndex = entryIndex )"
            ) &&
                flat(screen).contains(
                    "val visible = railListState.layoutInfo.visibleItemsInfo " +
                        ".map { item -> item.index to item.key }"
                )
        )
        assertTrue(
            "the column and the restore agree on a row's key, or the restore " +
                "reaches the wrong row",
            flat(screen).contains("key = { _, entry -> homeEntryItemKey(entry) }")
        )
        assertTrue(
            "and the request's own answer is still what decides a landing",
            flat(screen).contains(
                "val landed = runCatching { requester.requestFocus() } .getOrDefault(false)"
            )
        )
    }

    private fun indexOf(marker: String): Int = focus.indexOf(marker)

    private companion object {
        const val SCREEN = "app/src/main/java/com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
        const val FOCUS = "app/src/main/java/com/kennyb1201/kbstream/ui/home/HomeReturnFocus.kt"
        const val SLOTS = "app/src/main/java/com/kennyb1201/kbstream/ui/kb/KBHomeSlots.kt"
        const val COLLECTION_BRANCH = "cardKey.startsWith(COLLECTION_CARD_KEY_PREFIX)"
        const val BROWSE_BRANCH = "cardKey.startsWith(BROWSE_CARD_KEY_PREFIX)"
        const val LIBRARY_BRANCH = "cardKey.startsWith(LIBRARY_RAIL_CARD_KEY_PREFIX)"
        const val CATALOG_FALLTHROUGH =
            "if (!cardKey.startsWith(CATALOG_CARD_KEY_PREFIX)) return null"
    }
}
