package com.kennyb1201.kbstream.ui.mobile

import com.kennyb1201.kbstream.data.kb.BrowseHomeRail
import com.kennyb1201.kbstream.data.kb.KBCollectionProfile
import com.kennyb1201.kbstream.data.kb.KBHomeOrderPrefs
import com.kennyb1201.kbstream.data.library.LibraryHomeRailPin
import com.kennyb1201.kbstream.data.library.key
import com.kennyb1201.kbstream.ui.home.Rail
import com.kennyb1201.kbstream.ui.kb.HomeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * "Open Continue Watching" lands on the rail, wherever the column put it (spec
 * 2026-11-30, audit H2).
 *
 * The bug these pin: the phone scrolled the column to item 0, assuming the rail
 * is the first section under the billboard. Item 0 is the top bar, the billboard
 * follows, the seasonal year-review card follows that, and the arranged entries
 * come after - so a hardcoded 0 was right only when the billboard was off, the
 * card was out of season and Continue Watching was arranged first.
 *
 * The matrix is the point: every case below is one of the ways that assumption
 * broke, plus the guards the walk has to mirror (a rail with no cards draws no
 * item, a pin whose list did not load draws no item).
 */
class MobileContinueWatchingIndexTest {

    private fun continueWatching() =
        HomeEntry.BuiltinRail(KBHomeOrderPrefs.BUILTIN_CONTINUE_WATCHING)

    private fun upcoming() = HomeEntry.BuiltinRail(KBHomeOrderPrefs.BUILTIN_UPCOMING_SCHEDULE)

    private fun topPicks() = HomeEntry.BuiltinRail(KBHomeOrderPrefs.BUILTIN_TOP_PICKS_FOR_YOU)

    private fun catalogRail(name: String) =
        HomeEntry.AddonRail(
            rail =
                Rail(
                    addonName = name,
                    catalogName = name,
                    type = "movie",
                    items = emptyList()
                ),
            sourceIndex = 0
        )

    private fun collection(id: String) =
        HomeEntry.Collection(KBCollectionProfile(id = id, title = id))

    private fun browseRail(key: String) =
        HomeEntry.BrowseRail(BrowseHomeRail(key = key, title = key, shortcuts = emptyList()))

    private fun pin(source: String, id: String) = LibraryHomeRailPin(source, id, "$source $id")

    private fun index(
        entries: List<HomeEntry>,
        billboard: Boolean = false,
        yearReview: Boolean = false,
        upNextEmpty: Boolean = false,
        upcomingVisible: Boolean = false,
        topPicksEmpty: Boolean = true,
        pinned: Set<String> = emptySet()
    ): Int? =
        mobileHomeContinueWatchingIndex(
            billboardVisible = billboard,
            yearReviewVisible = yearReview,
            homeEntries = entries,
            upNextEmpty = upNextEmpty,
            upcomingVisible = upcomingVisible,
            topPicksEmpty = topPicksEmpty,
            pinnedRailKeys = pinned
        )

    @Test
    fun `with nothing above the rail its index is the top bar`() {
        assertEquals(1, index(listOf(continueWatching())))
    }

    @Test
    fun `the billboard and the seasonal card each shift the rail by one`() {
        val entries = listOf(continueWatching())

        assertEquals("neither drawn", 1, index(entries))
        assertEquals("billboard only - the default layout", 2, index(entries, billboard = true))
        assertEquals("year card only", 2, index(entries, yearReview = true))
        assertEquals(
            "December/January with the billboard on",
            3,
            index(entries, billboard = true, yearReview = true)
        )
    }

    @Test
    fun `a rail arranged below catalog rows lands on its own index`() {
        val entries = listOf(catalogRail("a"), catalogRail("b"), continueWatching())

        assertEquals(3, index(entries))
        assertEquals("and the billboard still counts", 4, index(entries, billboard = true))
    }

    @Test
    fun `a loaded library rail counts, an unloaded one does not`() {
        val watchlist = pin("trakt", "1")
        val entries = listOf(HomeEntry.LibraryRail(watchlist), continueWatching())

        assertEquals(
            "a pin whose list loaded draws an item above the rail",
            2,
            index(entries, pinned = setOf(watchlist.key))
        )
        assertEquals(
            "a pin whose list answered nothing keeps its slot empty",
            1,
            index(entries, pinned = emptySet())
        )
    }

    @Test
    fun `an empty Upcoming or Top Picks row contributes no item`() {
        assertEquals(
            "an empty Upcoming row draws nothing",
            1,
            index(listOf(upcoming(), continueWatching()), upcomingVisible = false)
        )
        assertEquals(
            "and a filled one draws an item",
            2,
            index(listOf(upcoming(), continueWatching()), upcomingVisible = true)
        )
        assertEquals(
            "an empty Top Picks row draws nothing",
            1,
            index(listOf(topPicks(), continueWatching()), topPicksEmpty = true)
        )
        assertEquals(
            "and a filled one draws an item",
            2,
            index(listOf(topPicks(), continueWatching()), topPicksEmpty = false)
        )
    }

    @Test
    fun `a built-in key the column has no branch for draws nothing`() {
        val entries =
            listOf(HomeEntry.BuiltinRail("builtin:some_future_row"), continueWatching())

        assertEquals(1, index(entries))
    }

    @Test
    fun `collections and browse rows always draw`() {
        val entries = listOf(collection("c1"), browseRail("browse|genres"), continueWatching())

        assertEquals(3, index(entries))
    }

    @Test
    fun `no Continue Watching item means no target`() {
        assertNull("the rail is not in the arrangement", index(emptyList()))
        assertNull("and only catalog rows are", index(listOf(catalogRail("a"))))
    }

    @Test
    fun `a rail with no cards has no item, so no index`() {
        assertNull(
            "the column's own guard hides it, and the helper must not invent an index",
            index(listOf(continueWatching()), upNextEmpty = true)
        )
    }

    @Test
    fun `the whole column, walked once`() {
        val watchlist = pin("trakt", "1")
        val loaded = pin("mdblist", "2")
        val entries =
            listOf(
                upcoming(),
                topPicks(),
                collection("c1"),
                HomeEntry.LibraryRail(watchlist),
                HomeEntry.LibraryRail(loaded),
                catalogRail("a"),
                browseRail("browse|genres"),
                continueWatching()
            )

        assertEquals(
            "top bar + billboard + year card (3), Upcoming (1), Top Picks empty (0), " +
                "collection (1), loaded watchlist (1), unloaded mdblist (0), catalog (1), " +
                "browse (1) = 8",
            8,
            index(
                entries,
                billboard = true,
                yearReview = true,
                upcomingVisible = true,
                topPicksEmpty = true,
                pinned = setOf(watchlist.key)
            )
        )
    }
}
