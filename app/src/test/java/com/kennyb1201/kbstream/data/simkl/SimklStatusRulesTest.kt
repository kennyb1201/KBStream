package com.kennyb1201.kbstream.data.simkl

import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.library.libraryListEmptyText
import com.kennyb1201.kbstream.data.library.libraryListsWithSimklShelves
import com.kennyb1201.kbstream.data.library.simklListShelfId
import com.kennyb1201.kbstream.data.library.simklShelfId
import com.kennyb1201.kbstream.data.library.simklShelfLibraryList
import com.kennyb1201.kbstream.data.library.traktShelfId
import com.kennyb1201.kbstream.data.library.watchlistShelfId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Simkl On Hold / Dropped + custom lists pure rules (spec 2026-12-16).
 *
 * These pin the parts a device without a live Simkl account can still verify:
 * movie hold is never offered or sent, completed stays on the history path,
 * latest status wins in the queue, suppression keys match Home's card keys,
 * the new shelf ordinals do not shift the watchlist band, and the honest
 * PRO/VIP copy.
 */
class SimklStatusRulesTest {

    @Test
    fun `movies never get hold and completed is never a status write`() {
        assertFalse(SimklStatusRules.allowsStatus("movie", SimklStatusRules.HOLD))
        assertFalse(SimklStatusRules.allowsStatus("movie", SimklStatusRules.WATCHING))
        assertTrue(SimklStatusRules.allowsStatus("movie", SimklStatusRules.DROPPED))
        assertTrue(SimklStatusRules.allowsStatus("series", SimklStatusRules.HOLD))
        assertTrue(SimklStatusRules.allowsStatus("anime", SimklStatusRules.HOLD))
        assertFalse(SimklStatusRules.allowsStatus("series", SimklStatusRules.COMPLETED))
        assertFalse(SimklStatusRules.isWritableStatus(SimklStatusRules.COMPLETED))
        assertTrue(SimklStatusRules.rejectedMovieHold("movie", SimklStatusRules.HOLD))
        assertFalse(SimklStatusRules.rejectedMovieHold("series", SimklStatusRules.HOLD))
    }

    @Test
    fun `status options omit hold for movies and keep all five for shows`() {
        val movie = SimklStatusRules.statusOptions("movie")
        assertFalse(movie.contains(SimklStatusRules.HOLD))
        assertFalse(movie.contains(SimklStatusRules.WATCHING))
        assertTrue(movie.contains(SimklStatusRules.DROPPED))
        assertTrue(movie.contains(SimklStatusRules.COMPLETED))
        assertEquals(
            listOf("watching", "plantowatch", "hold", "dropped", "completed"),
            SimklStatusRules.statusOptions("series")
        )
    }

    @Test
    fun `landed detects a silent downgrade and not_found`() {
        val downgraded = SimklAddToListResponse(
            added = SimklAddToListBuckets(
                movies = emptyList(),
                shows = listOf(SimklAddToListAddedItem(to = "watching"))
            )
        )
        assertFalse(SimklStatusRules.statusLanded(downgraded, SimklStatusRules.COMPLETED))
        val notFound = SimklAddToListResponse(
            added = SimklAddToListBuckets(emptyList(), emptyList()),
            notFound = SimklAddToListBuckets(
                movies = emptyList(),
                shows = listOf(SimklAddToListAddedItem(to = "hold"))
            )
        )
        assertFalse(SimklStatusRules.statusLanded(notFound, SimklStatusRules.HOLD))
        assertTrue(SimklStatusRules.statusLanded(null, SimklStatusRules.HOLD))
        val landed = SimklAddToListResponse(
            added = SimklAddToListBuckets(
                movies = emptyList(),
                shows = listOf(SimklAddToListAddedItem(to = "hold"))
            )
        )
        assertTrue(SimklStatusRules.statusLanded(landed, SimklStatusRules.HOLD))
    }

    @Test
    fun `status writes coalesce latest-wins and reset attempts`() {
        val hold = SimklCompletionEntry(
            kind = SimklCompletionKind.SET_STATUS.name,
            imdbId = "tt123",
            to = SimklStatusRules.HOLD,
            mediaType = "series",
            attempts = 4
        )
        val drop = hold.copy(to = SimklStatusRules.DROPPED)
        val pending = SimklCompletionQueueRules.coalesce(listOf(hold), drop)
        assertEquals(1, pending.size)
        assertEquals(SimklStatusRules.DROPPED, pending.single().to)
        assertEquals(0, pending.single().attempts)
        assertNotEquals(
            "a status write and a list write for the same title are distinct",
            hold.targetKey,
            hold.copy(
                kind = SimklCompletionKind.SIMKL_LIST_ADD.name,
                listId = "42"
            ).targetKey
        )
    }

    @Test
    fun `suppression keys match Home card identity forms`() {
        val keys = SimklStatusRules.suppressionKeys(
            mediaType = "series",
            imdbId = "tt123",
            tmdbId = 456,
            simklId = 789
        )
        assertTrue(keys.contains("parent:series:tt123"))
        assertTrue(keys.contains("parent:series:tmdb:456"))
        assertTrue(keys.contains("parent:series:simkl:789"))
        assertEquals("hold", SimklStatusRules.reasonWord("hold"))
        assertEquals("dropped", SimklStatusRules.reasonWord("DROPPED"))
        assertNull(SimklStatusRules.reasonWord("watching"))
    }

    @Test
    fun `simkl shelves are appended and do not shift watchlist shelf ids`() {
        assertTrue(LibrarySource.SIMKL_ON_HOLD.isSimklShelf)
        assertTrue(LibrarySource.SIMKL_DROPPED.isSimklShelf)
        assertFalse(LibrarySource.SIMKL_ON_HOLD.isWatchlistSource)
        assertFalse(LibrarySource.SIMKL_ON_HOLD.canManageList)
        assertTrue(LibrarySource.SIMKL_ON_HOLD.ordinal > LibrarySource.LOCAL_LIST.ordinal)
        assertNotEquals(
            watchlistShelfId(LibrarySource.SIMKL_ON_HOLD),
            traktShelfId(LibrarySource.TRAKT_COLLECTION)
        )
        assertNotEquals(
            simklShelfId(LibrarySource.SIMKL_ON_HOLD),
            simklShelfId(LibrarySource.SIMKL_DROPPED)
        )
        assertNotEquals(simklListShelfId("7"), simklShelfId(LibrarySource.SIMKL_DROPPED))
    }

    @Test
    fun `shelf rows pin on top and carry honest empty copy`() {
        val hold = simklShelfLibraryList(LibrarySource.SIMKL_ON_HOLD, 2)
        val dropped = simklShelfLibraryList(LibrarySource.SIMKL_DROPPED, 0)
        assertEquals("On Hold", hold.name)
        assertEquals("hold", hold.remoteId)
        assertEquals("Dropped", dropped.name)
        assertEquals("dropped", dropped.remoteId)
        assertEquals("Nothing on hold on Simkl.", libraryListEmptyText(hold))
        assertEquals("Nothing dropped on Simkl.", libraryListEmptyText(dropped))

        val premium = com.kennyb1201.kbstream.data.library.LibraryList(
            id = simklListShelfId(SimklShelfReadRules.PREMIUM_REMOTE_ID),
            name = SimklShelfReadRules.PREMIUM_ROW_TITLE,
            itemCount = 0,
            source = LibrarySource.SIMKL_LIST,
            remoteId = SimklShelfReadRules.PREMIUM_REMOTE_ID
        )
        assertEquals(SimklShelfReadRules.PREMIUM_EMPTY_COPY, libraryListEmptyText(premium))
        val other = com.kennyb1201.kbstream.data.library.LibraryList(
            id = -9,
            name = "Local",
            itemCount = 0,
            source = LibrarySource.LOCAL_LIST
        )
        val rows = libraryListsWithSimklShelves(listOf(hold, dropped), listOf(other))
        assertEquals(
            listOf(LibrarySource.SIMKL_ON_HOLD, LibrarySource.SIMKL_DROPPED, LibrarySource.LOCAL_LIST),
            rows.map { it.source }
        )
        assertTrue(
            LibraryItem(
                source = LibrarySource.SIMKL_ON_HOLD,
                mediaType = "series",
                title = "T"
            ).source.isSimklShelf
        )
    }
}
