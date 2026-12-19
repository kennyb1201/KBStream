package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.tmdb.DetailCompleteness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailGenreRepairTest {

    private fun qualifies(
        completeness: DetailCompleteness? = DetailCompleteness.FULL,
        source: String = "disk",
        detailGenres: Int = 0,
        metaGenres: Int = 0,
        hasKeywords: Boolean = true,
        hasOverview: Boolean = true,
        parked: Boolean = false
    ) = DetailGenreRepairRules.qualifies(
        completeness = completeness,
        source = source,
        detailGenres = detailGenres,
        metaGenres = metaGenres,
        hasKeywords = hasKeywords,
        hasOverview = hasOverview,
        parked = parked
    )

    @Test
    fun `cached full rows with keywords or overview and no genres qualify`() {
        assertTrue(qualifies())
        assertTrue(qualifies(source = "mem", hasKeywords = false))
        assertTrue(qualifies(hasOverview = false))
    }

    @Test
    fun `fresh, partial, genre-bearing, thin and parked rows do not qualify`() {
        assertFalse("fresh network answer", qualifies(source = "net"))
        assertFalse("shared network answer", qualifies(source = "shared"))
        assertFalse("non-full row", qualifies(completeness = DetailCompleteness.RAIL))
        assertFalse("genres already present", qualifies(detailGenres = 3))
        assertFalse("meta genres present", qualifies(metaGenres = 1))
        assertFalse(
            "neither keywords nor overview",
            qualifies(hasKeywords = false, hasOverview = false)
        )
        assertFalse("parked read", qualifies(parked = true))
    }

    @Test
    fun `attempt key uses tmdb id when known and route id otherwise`() {
        assertEquals("series:tmdb:123", DetailGenreRepairRules.key("series", 123, "tt1"))
        assertEquals("movie:route:tt1", DetailGenreRepairRules.key("movie", -1, "tt1"))
    }

    @Test
    fun `one repair attempt is allowed per title per session`() {
        DetailGenreRepairAttempts.resetForTest()
        val key = DetailGenreRepairRules.key("movie", 99, "99")
        assertTrue(DetailGenreRepairAttempts.claim(key))
        assertFalse(DetailGenreRepairAttempts.claim(key))
        DetailGenreRepairAttempts.resetForTest()
        assertTrue(DetailGenreRepairAttempts.claim(key))
    }
}
