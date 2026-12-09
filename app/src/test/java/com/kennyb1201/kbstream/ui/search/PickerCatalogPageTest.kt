package com.kennyb1201.kbstream.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picker's catalog depth (spec 2026-12-08: more results).
 *
 * One /discover page is twenty rows per namespace, so the picker used to offer at
 * most forty candidates and a Respin had nowhere to go but the same few titles.
 * [PickerCatalogRules] is the whole decision - when to ask for another page, and
 * how a page's rows join the grid without a duplicate card - so it is pinned here
 * with plain lists rather than through a ViewModel.
 */
class PickerCatalogPageTest {

    private fun row(id: String, type: String = "movie") = PickerCandidate(
        key = "$type:tmdb:$id",
        id = "tmdb:$id",
        name = "Title $id",
        type = type,
        rating = 7.0,
        inCatalog = true
    )

    /** A full TMDB page, as the read returns it. */
    private fun page(prefix: String, size: Int = PickerCatalogRules.PAGE_SIZE) =
        (1..size).map { row("$prefix$it") }

    // ── 3. pages append without duplicates, and a short page stops ─────────

    @Test
    fun `a later page only adds what the grid does not have`() {
        val loaded = mutableListOf<PickerCandidate>()
        assertEquals(20, PickerCatalogRules.append(loaded, page("movie")))
        // The TV namespace can serve the same title, and a shifted feed can repeat
        // one: a repeat is a duplicate grid key, not a second card.
        assertEquals(
            2,
            PickerCatalogRules.append(loaded, listOf(row("movie1"), row("movie2")) + page("tv", 2))
        )
        assertEquals(22, loaded.size)
        assertEquals(
            "one card per key",
            loaded.size,
            loaded.map { it.key }.toSet().size
        )
        assertEquals(
            "and the first occurrence keeps its place",
            "movie:tmdb:movie1",
            loaded.first().key
        )
    }

    @Test
    fun `a short page ends the read, a full one does not`() {
        assertTrue(
            "a full page means there is more to ask for",
            PickerCatalogRules.more(
                pageSize = PickerCatalogRules.PAGE_SIZE,
                loaded = 40,
                pagesRead = 1
            )
        )
        assertFalse(
            "a short page is the catalog saying it has nothing after it",
            PickerCatalogRules.more(
                pageSize = PickerCatalogRules.PAGE_SIZE - 1,
                loaded = 40,
                pagesRead = 2
            )
        )
        assertFalse(
            "an empty page stops too",
            PickerCatalogRules.more(pageSize = 0, loaded = 40, pagesRead = 1)
        )
        assertFalse(
            "and the hard stop holds however full the pages are",
            PickerCatalogRules.more(
                pageSize = PickerCatalogRules.PAGE_SIZE,
                loaded = 40,
                pagesRead = PickerCatalogRules.MAX_PAGES
            )
        )
        assertFalse(
            "the target ends the read without asking for a page it cannot use",
            PickerCatalogRules.more(
                pageSize = PickerCatalogRules.PAGE_SIZE,
                loaded = PickerCatalogRules.TARGET,
                pagesRead = 1
            )
        )
    }

    // ── 4. the shuffle pool is the whole grid, not page one ────────────────

    @Test
    fun `the pool covers beyond the first page, and a respin can land there`() {
        val loaded = mutableListOf<PickerCandidate>()
        (1..3).forEach { pageNumber ->
            PickerCatalogRules.append(loaded, page("p${pageNumber}_"))
        }
        assertEquals(60, loaded.size)

        // Every loaded row is a candidate the shuffle may land on; index 45 is
        // page three, which the single-page read could never have offered.
        val index = shuffleIndex(loaded.size, exclude = 0) { bound -> bound - 1 }
        assertEquals(59, index)
        assertEquals("Title p3_20", loaded[index].name)
        assertTrue(
            "and the last third of the pool is reachable",
            index >= 2 * PickerCatalogRules.PAGE_SIZE
        )
    }

    @Test
    fun `a respin never repeats the title on screen while another exists`() {
        val pool = (1..40).map { row("$it") }
        val onScreen = 7
        repeat(20) { draw ->
            val index = shuffleIndex(pool.size, exclude = onScreen) { draw }
            assertTrue("a respin lands on a different title", index != onScreen)
            assertTrue("and inside the pool", index in pool.indices)
        }
        assertEquals(
            "one match: the dialogue keeps what it shows",
            -1,
            shuffleIndex(1, exclude = 0) { 0 }
        )
    }
}
