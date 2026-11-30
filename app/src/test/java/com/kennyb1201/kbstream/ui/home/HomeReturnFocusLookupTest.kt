package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.kb.BrowseHomeRail
import com.kennyb1201.kbstream.data.kb.BrowseHomeShortcut
import com.kennyb1201.kbstream.data.kb.KBCollectionProfile
import com.kennyb1201.kbstream.data.kb.KBFolder
import com.kennyb1201.kbstream.data.kb.chipKey
import com.kennyb1201.kbstream.data.library.LibraryHomeRailPin
import com.kennyb1201.kbstream.data.library.key
import com.kennyb1201.kbstream.ui.kb.HomeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The return-from-Detail lookup has a term for every row that remembers a card
 * (spec 2026-11-30, audit H1).
 *
 * The bug these pin: `homeEntryIndexForCardKey` handled the three built-in
 * families and catalog rails, and answered null for a Collection folder tile, a
 * Browse chip and a pinned Library-rail card - though all three DO remember their
 * key. The restore scrolls an uncomposed card's row into view through this
 * lookup, so those three rows were never scrolled to, never composed, and focus
 * fell to the head of the first rail.
 *
 * Direct cases, against synthetic entries: the match is on the exact identity
 * (folder id, full chip key, pin key), the Library key is split on its LAST bar
 * because the pin key carries one, an unknown key still answers null, and the
 * glide landing names the same head cards where it can.
 */
class HomeReturnFocusLookupTest {

    private fun collection(id: String, vararg folderIds: String) =
        HomeEntry.Collection(
            KBCollectionProfile(
                id = id,
                title = id,
                folders = folderIds.map { folderId -> KBFolder(id = folderId, title = folderId) }
            )
        )

    private fun browse(key: String, vararg chips: BrowseHomeShortcut) =
        HomeEntry.BrowseRail(
            BrowseHomeRail(key = key, title = key, shortcuts = chips.toList())
        )

    private fun chip(categoryKey: String, id: Int, name: String) =
        BrowseHomeShortcut(categoryKey = categoryKey, id = id, name = name)

    private fun libraryRail(source: String, id: String) =
        HomeEntry.LibraryRail(LibraryHomeRailPin(source = source, id = id, name = "$source $id"))

    @Test
    fun `a folder key names the collection that holds it`() {
        val entries = listOf(collection("a", "f1"), collection("b", "f2"))

        assertEquals(
            "each folder resolves to its own collection row",
            listOf(0, 1),
            listOf(
                homeEntryIndexForCardKey(entries, "folder:f1"),
                homeEntryIndexForCardKey(entries, "folder:f2")
            )
        )
        assertNull(
            "a folder id no collection carries is not a row here",
            homeEntryIndexForCardKey(entries, "folder:absent")
        )
    }

    @Test
    fun `two collections carrying one folder id answer the first in arrangement order`() {
        // Accepted ambiguity, the same first-match rule the built-in and catalog
        // branches already have.
        val entries = listOf(collection("a", "shared"), collection("b", "shared"))

        assertEquals(0, homeEntryIndexForCardKey(entries, "folder:shared"))
    }

    @Test
    fun `a shortcut key names the rail holding that exact chip, not its display name`() {
        // Two chips of the same kind can share a display name and differ only by
        // id: a name-only match would land the viewer on the wrong rail.
        val first = chip("genres", 1, "Drama")
        val second = chip("genres", 2, "Drama")
        val entries = listOf(browse("browse|genres|a", first), browse("browse|genres|b", second))

        assertEquals(0, homeEntryIndexForCardKey(entries, "shortcut:" + first.chipKey()))
        assertEquals(1, homeEntryIndexForCardKey(entries, "shortcut:" + second.chipKey()))
        assertNull(
            "a chip that is not on any rail is not a row here",
            homeEntryIndexForCardKey(entries, "shortcut:" + chip("genres", 3, "Drama").chipKey())
        )
    }

    @Test
    fun `a library rail key splits on the last bar, because the pin key has one`() {
        val pin = LibraryHomeRailPin(source = "trakt", id = "123", name = "Watchlist")
        assertEquals("list:trakt|123", pin.key)

        assertEquals(
            "librail|list:trakt|123|movie:456 names the pin list:trakt|123 - splitting " +
                "on the FIRST bar would look for list:trakt and never match",
            0,
            homeEntryIndexForCardKey(
                listOf(libraryRail("trakt", "123")),
                "librail|list:trakt|123|movie:456"
            )
        )
        assertNull(
            "a different list on the same service is a different rail",
            homeEntryIndexForCardKey(
                listOf(libraryRail("trakt", "999")),
                "librail|list:trakt|123|movie:456"
            )
        )
    }

    @Test
    fun `an unknown key, or a row that is gone, still answers null`() {
        val entries =
            listOf(
                collection("a", "f1"),
                browse("browse|genres|a", chip("genres", 1, "Drama")),
                libraryRail("trakt", "123")
            )

        listOf(
            "mystery:1",
            "folder:absent",
            "shortcut:genres|9|Drama",
            "librail|list:trakt|999|movie:1",
            "catalog|addon::1::movie|movie:1",
            ""
        ).forEach { key ->
            assertNull("a key with no row must not guess one: $key", homeEntryIndexForCardKey(entries, key))
        }
    }

    @Test
    fun `a glide lands on the head card of a collection and of a browse rail`() {
        val firstChip = chip("genres", 1, "Drama")

        assertEquals(
            "a collection's landing is its first tile, as a catalog row's is",
            "folder:f1",
            glideLandingCardKey(collection("a", "f1", "f2")) { null }
        )
        assertEquals(
            "and a browse row's is its first chip, by its full key",
            "shortcut:" + firstChip.chipKey(),
            glideLandingCardKey(browse("browse|genres|a", firstChip)) { null }
        )
    }

    @Test
    fun `a glide cannot name a pinned Library rail's head card, and falls through`() {
        // Deliberately null: the entry carries the pin, not the rail's loaded
        // items, so there is no <type>:<id> to name - and the glide landing is
        // best-effort where the return restore must land exactly.
        assertNull(glideLandingCardKey(libraryRail("trakt", "123")) { null })
    }

    @Test
    fun `an empty collection or browse row has no head card to land on`() {
        assertNull(glideLandingCardKey(collection("empty")) { null })
        assertNull(glideLandingCardKey(browse("browse|empty")) { null })
    }
}
