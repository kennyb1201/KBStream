package com.kennyb1201.kbstream.data.tmdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailCompletenessTest {

    @Test
    fun `a full caller bypasses rail and hero entries unless parked`() {
        assertTrue(cachedDetailUsableFor(full = true, completeness = DetailCompleteness.FULL, parked = false))
        assertFalse(cachedDetailUsableFor(full = true, completeness = DetailCompleteness.RAIL, parked = false))
        assertFalse(cachedDetailUsableFor(full = true, completeness = DetailCompleteness.HERO, parked = false))
        assertTrue(cachedDetailUsableFor(full = true, completeness = DetailCompleteness.RAIL, parked = true))
        assertTrue(cachedDetailUsableFor(full = true, completeness = DetailCompleteness.HERO, parked = true))
    }

    @Test
    fun `a slim caller accepts full rail and hero entries`() {
        DetailCompleteness.entries.forEach { completeness ->
            assertTrue(cachedDetailUsableFor(full = false, completeness, parked = false))
            assertTrue(cachedDetailUsableFor(full = false, completeness, parked = true))
        }
    }

    @Test
    fun `disk provenance comes from the key prefix, never from field presence`() {
        assertEquals(DetailCompleteness.FULL, diskKeyCompleteness("detail_en:series:tt1"))
        assertEquals(DetailCompleteness.RAIL, diskKeyCompleteness("railenrich_en:series:tt1"))
        assertEquals(DetailCompleteness.HERO, diskKeyCompleteness("heroproj_en:series:tt1"))
        assertNull(diskKeyCompleteness("something_else:series:tt1"))
    }

    @Test
    fun `Found defaults to full and can carry a projection tag`() {
        assertEquals(DetailCompleteness.FULL, TmdbDetailLookup.Found(TmdbDetail(id = 1)).completeness)
        assertEquals(
            DetailCompleteness.RAIL,
            TmdbDetailLookup.Found(
                TmdbDetail(id = 1),
                DetailCompleteness.RAIL
            ).completeness
        )
    }

    @Test
    fun `cached entry restamp keeps the tag and the old pair readers`() {
        val entry = CachedDetail(
            100L,
            TmdbDetail(id = 7, keywords = null),
            DetailCompleteness.FULL
        )
        val restamped = CachedDetail(200L, entry.second, entry.completeness)
        assertEquals(200L, restamped.first)
        assertEquals(7, restamped.second?.id)
        assertEquals(DetailCompleteness.FULL, restamped.completeness)
    }
}
