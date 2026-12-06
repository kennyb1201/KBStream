package com.kennyb1201.kbstream.data.mdblist

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The last-known ratings cache's rules (spec 2026-12-06).
 *
 * Detail paints from this before its own fetch has answered, so the two things
 * that must hold are that a title reached by any of its id spellings finds the
 * same entry, and that the map cannot grow with the profile's whole history.
 */
class MdbListRatingsCacheTest {

    private val ratings = MdbListRatings(imdb = "8.4", rottenTomatoes = "87%")

    @After
    fun clearCache() {
        MdbListRatingsCache.clear()
    }

    @Test
    fun `a remembered title is returned on the next visit`() {
        MdbListRatingsCache.remember("tt0133093", "movie", ratings)
        assertEquals(ratings, MdbListRatingsCache.lookup("tt0133093", "movie"))
    }

    @Test
    fun `the route's prefixed id and the fetch's bare id share one entry`() {
        // The user opens `tmdb:603`; the fetch resolves and reports `603`. The
        // seed reads the route id, so both spellings must reach the same entry
        // or the first frame misses on the common path.
        MdbListRatingsCache.remember("603", "movie", ratings)
        assertEquals(ratings, MdbListRatingsCache.lookup("tmdb:603", "movie"))
        assertEquals(ratings, MdbListRatingsCache.lookup(" TMDB:603 ", "movie"))
    }

    @Test
    fun `movie and tv ratings are separate titles`() {
        MdbListRatingsCache.remember("603", "movie", ratings)
        assertNull(MdbListRatingsCache.lookup("603", "tv"))
    }

    @Test
    fun `an empty answer is never cached`() {
        // "nobody rated this" must not stand in for a real answer after a
        // transient parse miss.
        MdbListRatingsCache.remember("tt0133093", "movie", MdbListRatings())
        assertNull(MdbListRatingsCache.lookup("tt0133093", "movie"))
        MdbListRatingsCache.remember("tt0133093", "movie", null)
        assertNull(MdbListRatingsCache.lookup("tt0133093", "movie"))
    }

    @Test
    fun `an unknown or blank id is a miss, not an empty-string entry`() {
        assertNull(MdbListRatingsCache.lookup("", "movie"))
        assertNull(MdbListRatingsCache.lookup("tt0133093", ""))
        assertNull(MdbListRatingsCache.lookup("tmdb:", "movie"))
        MdbListRatingsCache.remember("", "movie", ratings)
        assertNull(MdbListRatingsCache.lookup("", "movie"))
    }

    @Test
    fun `the least recently used title is the one evicted`() {
        repeat(MdbListRatingsCache.MAX_ENTRIES) { index ->
            MdbListRatingsCache.remember("tt$index", "movie", ratings)
        }
        // A hit is a use: title 0 is now the most recent, title 1 the eldest.
        assertNotNull(MdbListRatingsCache.lookup("tt0", "movie"))
        MdbListRatingsCache.remember("tt-new", "movie", ratings)
        assertEquals(ratings, MdbListRatingsCache.lookup("tt0", "movie"))
        assertNull(MdbListRatingsCache.lookup("tt1", "movie"))
        assertEquals(ratings, MdbListRatingsCache.lookup("tt-new", "movie"))
    }

    @Test
    fun `a stale answer is replaced by the newer one`() {
        MdbListRatingsCache.remember("tt0133093", "movie", MdbListRatings(imdb = "7.1"))
        val fresh = MdbListRatings(imdb = "8.4")
        MdbListRatingsCache.remember("tt0133093", "movie", fresh)
        assertEquals(fresh, MdbListRatingsCache.lookup("tt0133093", "movie"))
    }
}
