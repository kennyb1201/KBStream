package com.kennyb1201.kbstream.ui.library

import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.library.LocalLibraryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Batch D pure resolver checks beside the production-host walk: the target
 * rules are pinned without a device so the walk's republishing, empty and
 * scrolled cases are not the only place they are exercised.
 */
class LibraryFocusLandingResolverTest {

    @Test
    fun `top visible row chooses its leftmost card`() {
        val cells = listOf(
            VisibleGridCell(index = 20, offsetX = 0, offsetY = 100),
            VisibleGridCell(index = 21, offsetX = 200, offsetY = 100),
            VisibleGridCell(index = 29, offsetX = 0, offsetY = 300),
            VisibleGridCell(index = 30, offsetX = 200, offsetY = 300),
            // A partially cut row above the first fully visible one: the
            // topmost row still wins by layout offset, not by index order.
            VisibleGridCell(index = 11, offsetX = 0, offsetY = -80),
            VisibleGridCell(index = 12, offsetX = 200, offsetY = -80)
        )
        assertEquals(11, libraryFirstVisibleGridIndex(cells, itemCount = 60, firstVisibleItemIndex = 11))
    }

    @Test
    fun `leftmost of the top row wins even when items are listed out of order`() {
        val cells = listOf(
            VisibleGridCell(index = 16, offsetX = 412, offsetY = 0),
            VisibleGridCell(index = 14, offsetX = 0, offsetY = 0),
            VisibleGridCell(index = 15, offsetX = 206, offsetY = 0),
            VisibleGridCell(index = 23, offsetX = 0, offsetY = 220)
        )
        assertEquals(14, libraryFirstVisibleGridIndex(cells, itemCount = 40, firstVisibleItemIndex = 14))
    }

    @Test
    fun `empty visible info falls back to first visible item index clamped to list`() {
        assertEquals(7, libraryFirstVisibleGridIndex(emptyList(), itemCount = 10, firstVisibleItemIndex = 7))
        assertEquals(9, libraryFirstVisibleGridIndex(emptyList(), itemCount = 10, firstVisibleItemIndex = 99))
        assertNull(libraryFirstVisibleGridIndex(emptyList(), itemCount = 0, firstVisibleItemIndex = 0))
    }

    @Test
    fun `return resolves the recorded key after reorder, then the recorded position`() {
        val items = seedItems(6)
        val moved = items.reversed()
        val movedId = LocalLibraryStore.dedupeKey(items.first())
        assertEquals(5, libraryResolvedReturnIndex(moved, movedId, fallbackPosition = 0))

        val removedId = LocalLibraryStore.dedupeKey(items[2])
        val afterRemoval = items - items[2]
        assertEquals(2, libraryResolvedReturnIndex(afterRemoval, removedId, fallbackPosition = 2))
        assertNull(libraryResolvedReturnIndex(items.take(2), removedId, fallbackPosition = 4))
        assertNull(libraryResolvedReturnIndex(emptyList(), movedId, fallbackPosition = 0))
    }

    @Test
    fun `grid target key re-reads the current list at the resolved index`() {
        val items = seedItems(4)
        assertEquals(
            LocalLibraryStore.dedupeKey(items[1]),
            libraryGridTargetKey(items, 1)
        )
        assertNull(libraryGridTargetKey(items, -1))
        assertNull(libraryGridTargetKey(items, 4))
        assertNull(libraryGridTargetKey(emptyList(), 0))
    }

    private fun seedItems(count: Int): List<LibraryItem> =
        List(count) { index ->
            LibraryItem(
                source = LibrarySource.LOCAL,
                mediaType = "movie",
                title = "Title ${index + 1}",
                year = 2000 + index,
                imdbId = "tt${1000 + index}",
                tmdbId = 100 + index
            )
        }
}
