package com.kennyb1201.kbstream.data.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch A hold identity: source-aware matching and mapping isolation. */
class PinnedRailHoldMatchesTest {

    private fun card() = PinnedRailHoldCard(id = "tt1", type = "movie", name = "Seed")

    private fun pin(source: LibrarySource, id: String = "ref-1") = LibraryHomeRailPin(
        source = source.name,
        id = id,
        name = "Pinned"
    )

    private fun hold(
        source: LibrarySource,
        id: String = "ref-1",
        mappedId: Long? = null
    ) = PinnedRailHold(
        source = source.name,
        id = id,
        name = "Pinned",
        mappedId = mappedId,
        cards = listOf(card())
    )

    @Test
    fun `bingecat hold matches only its own mapping`() {
        val p = pin(LibrarySource.BINGECAT_LIST)
        assertTrue(PinnedRailHoldStore.matches(p, hold(LibrarySource.BINGECAT_LIST, mappedId = 3957), 3957))
        assertFalse(
            "different mapping never inherits another account's rows",
            PinnedRailHoldStore.matches(p, hold(LibrarySource.BINGECAT_LIST, mappedId = 3957), 9999)
        )
        assertFalse(PinnedRailHoldStore.matches(p, hold(LibrarySource.BINGECAT_LIST, mappedId = null), 3957))
    }

    @Test
    fun `non-bingecat hold ignores bingecat mapping and legacy shapes`() {
        val p = pin(LibrarySource.TRAKT_LIST)
        assertTrue(PinnedRailHoldStore.matches(p, hold(LibrarySource.TRAKT_LIST, mappedId = null), 3957))
        assertTrue(PinnedRailHoldStore.matches(p, hold(LibrarySource.TRAKT_LIST, mappedId = 3957), null))
        assertTrue(PinnedRailHoldStore.matches(p, hold(LibrarySource.TRAKT_LIST, mappedId = 1), 2))
        assertFalse(PinnedRailHoldStore.matches(p, hold(LibrarySource.TRAKT_LIST, id = "other"), 3957))
        assertFalse(
            PinnedRailHoldStore.matches(p, hold(LibrarySource.MDBLIST_LIST), 3957)
        )
    }
}
