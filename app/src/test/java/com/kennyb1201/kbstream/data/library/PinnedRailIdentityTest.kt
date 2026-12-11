package com.kennyb1201.kbstream.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The identity a BingeCat pin carries (spec 2026-12-10, F2).
 *
 * A BingeCat rail is addressed by its list REF. An older build could write
 * `id:<shelfId(index)>` instead, and that number names whatever list now sits at
 * that index - which is how a rail starts showing a neighbour's rows and how
 * deleting one list renumbers every pin under it.
 */
class PinnedRailIdentityTest {

    private fun pin(id: String, name: String = "My list") = LibraryHomeRailPin(
        source = LibrarySource.BINGECAT_LIST.name,
        id = id,
        name = name
    )

    private fun liveList(id: Int, ref: String?, name: String = "My list") = LibraryList(
        id = id,
        name = name,
        itemCount = 4,
        source = LibrarySource.BINGECAT_LIST,
        remoteId = ref
    )

    @Test
    fun `a bingecat row without a ref is not pinnable`() {
        assertNull(
            "a positional pin names next week's list, not this one",
            libraryHomeRailPinFor(liveList(3, ref = null))
        )
        assertNull(libraryHomeRailPinFor(liveList(3, ref = "   ")))
        assertEquals(
            "ref-1",
            libraryHomeRailPinFor(liveList(3, ref = "ref-1"))!!.id
        )
    }

    @Test
    fun `a bingecat live row spells its ref and nothing else`() {
        val row = libraryHomeRailLiveList(liveList(3, ref = "ref-1"))
        assertEquals(setOf("ref-1"), row.spellings)
        assertEquals("ref-1", row.id)
        assertEquals("My list", row.name)
    }

    @Test
    fun `a positional pin is never re-pointed by index`() {
        // The list now at the pin's old slot has a different name: the index
        // says nothing about which list the viewer pinned.
        val decision = reconciledRailPins(
            pins = listOf(pin("id:-1073741821")),
            live = mapOf(
                LibrarySource.BINGECAT_LIST.name to listOf(
                    libraryHomeRailLiveList(liveList(3, ref = "someone-else", name = "Another list"))
                )
            )
        )
        assertEquals(
            "kept, not re-pointed: the positional id is not evidence",
            listOf(pin("id:-1073741821")),
            decision.pins
        )
        assertEquals("and named as unresolved", 1, decision.unreadable.size)
        assertTrue("nothing was removed", decision.removed.isEmpty())
    }

    @Test
    fun `a legacy positional pin is re-pointed once by a unique name match`() {
        val decision = reconciledRailPins(
            pins = listOf(pin("id:-1073741821", name = "Top 10 Starz")),
            live = mapOf(
                LibrarySource.BINGECAT_LIST.name to listOf(
                    libraryHomeRailLiveList(liveList(3, ref = "ref-9", name = "Top 10 Starz")),
                    libraryHomeRailLiveList(liveList(4, ref = "ref-10", name = "Neo-noir"))
                )
            )
        )
        assertEquals(listOf(pin("ref-9").copy(name = "Top 10 Starz")), decision.pins)
        assertEquals("the re-point is reported", 1, decision.repointed.size)
        assertTrue(decision.removed.isEmpty())
    }

    @Test
    fun `an ambiguous name match keeps the pin instead of guessing`() {
        val decision = reconciledRailPins(
            pins = listOf(pin("id:-1073741821", name = "Watchlist")),
            live = mapOf(
                LibrarySource.BINGECAT_LIST.name to listOf(
                    libraryHomeRailLiveList(liveList(3, ref = "ref-9", name = "Watchlist")),
                    libraryHomeRailLiveList(liveList(4, ref = "ref-10", name = "Watchlist"))
                )
            )
        )
        assertEquals(listOf(pin("id:-1073741821", name = "Watchlist")), decision.pins)
        assertEquals(1, decision.unreadable.size)
    }

    @Test
    fun `a ref pin whose list is gone is still pruned`() {
        val decision = reconciledRailPins(
            pins = listOf(pin("ref-gone")),
            live = mapOf(
                LibrarySource.BINGECAT_LIST.name to listOf(
                    libraryHomeRailLiveList(liveList(3, ref = "ref-9"))
                )
            )
        )
        assertTrue("a ref names a list the service really does not answer", decision.pins.isEmpty())
        assertEquals(1, decision.removed.size)
    }

    @Test
    fun `a source that did not answer keeps its pins`() {
        val pins = listOf(pin("ref-1"))
        assertEquals(
            pins,
            reconciledRailPins(pins, mapOf(LibrarySource.TRAKT_LIST.name to emptyList())).pins
        )
    }

    @Test
    fun `the positional marker is source-aware`() {
        assertTrue(isPositionalBingeCatPin(pin("id:5")))
        assertFalse(
            "another source's id: spelling is its normal identity",
            isPositionalBingeCatPin(
                LibraryHomeRailPin(LibrarySource.LOCAL_LIST.name, "id:5", "Local")
            )
        )
    }
}
