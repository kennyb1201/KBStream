package com.kennyb1201.kbstream.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Seeding a cold pass with the last process's tracker cards (spec 2026-12-11,
 * F3).
 *
 * Build 6898's seed carried `simkl=0 mdblist=1 trakt=0 bingecat=0`, so the rail
 * was 49 cards until each feed answered - 108 at +72 s and 134 at +82 s. A warm
 * pass, whose cards are already on the rail, is stable at 49-52: the contents
 * were never the problem, the seed was. These rules decide only WHICH slots are
 * seeded; the store itself is [LocalNextUpSnapshot], with its own age and size
 * limits.
 */
class TrackerUpNextSeedTest {

    private fun card(source: ResumeSource, id: String) = UpNextItem(
        id = "$source:$id".lowercase(),
        title = "Show $id",
        poster = null,
        badge = UpNextBadge.CONTINUE_WATCHING,
        showTitle = "Show $id",
        parentId = id,
        resumeSource = source
    )

    @Test
    fun `each feed has its own store scope`() {
        val kinds = TrackerFeed.entries.map { feed -> TrackerUpNextSeed.kindOf(feed) }
        assertEquals("one scope per feed, not one shared blob", kinds.size, kinds.toSet().size)
        assertEquals("tracker:trakt", TrackerUpNextSeed.kindOf(TrackerFeed.TRAKT))
        assertTrue(
            "the local advance store keeps its own scope",
            TrackerUpNextSeed.kindOf(TrackerFeed.SIMKL) != SnapshotScope.NEXT_UP
        )
    }

    @Test
    fun `a slot the rail already carries is not seeded from disk`() {
        val carried = listOf(
            card(ResumeSource.TRAKT, "a"),
            card(ResumeSource.BINGECAT, "b")
        )

        val need = TrackerUpNextSeed.feedsNeedingSeed(carried)

        assertFalse("the rail's own Trakt cards win over the file", TrackerFeed.TRAKT in need)
        assertFalse(TrackerFeed.BINGECAT in need)
        assertTrue("a feed the rail has nothing for is seeded", TrackerFeed.SIMKL in need)
        assertTrue("all seven legs are seedable", need.size == TrackerFeed.entries.size - 2)
    }

    @Test
    fun `an empty rail seeds every feed`() {
        assertEquals(
            TrackerFeed.entries.toSet(),
            TrackerUpNextSeed.feedsNeedingSeed(emptyList()).toSet()
        )
    }

    @Test
    fun `a local card names no feed`() {
        val need = TrackerUpNextSeed.feedsNeedingSeed(
            listOf(card(ResumeSource.LOCAL, "c"), card(ResumeSource.LOCAL, "d"))
        )
        assertEquals(
            "the rail's own resume cards are not a tracker slot",
            TrackerFeed.entries.size,
            need.size
        )
    }
}
