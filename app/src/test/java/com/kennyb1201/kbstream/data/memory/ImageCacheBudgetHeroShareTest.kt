package com.kennyb1201.kbstream.data.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The hero's share of the bitmap cache (spec 2026-12-08, F5).
 *
 * The paste read `cache 46/48 MB, hero 38 MB/22 entries, other 8 MB/36`, with
 * card tiles (0.4 MB each) being evicted during a walk behind 3.5 MB backdrops.
 * Twenty-two hero bitmaps is not a working set - Home draws one at a time - so
 * the hero gets a share of the cache instead of the cache.
 */
class ImageCacheBudgetHeroShareTest {

    @Test
    fun `the hero share is a quarter of the cache`() {
        assertEquals(
            "48 MB cache: 12 MB of hero, three backdrops and not twenty-two",
            12L * 1024 * 1024,
            ImageCacheBudget.heroShareBytes(48L * 1024 * 1024)
        )
        assertEquals(
            "the default budget and a measured one agree on the share",
            ImageCacheBudget.heroShareBytes(ImageCacheBudget.DEFAULT_BYTES),
            ImageCacheBudget.heroShareBytes(48L * 1024 * 1024)
        )
    }

    @Test
    fun `the floor keeps two backdrops and the ceiling keeps half the cache`() {
        val floor = ImageCacheBudget.HERO_BITMAP_BYTES * 2L
        assertTrue(
            "a tiny cache still has room for the hero being drawn",
            ImageCacheBudget.heroShareBytes(ImageCacheBudget.MIN_BYTES) >= floor
        )
        val huge = 512L * 1024 * 1024
        assertTrue(
            "a big cache never hands the hero most of itself",
            ImageCacheBudget.heroShareBytes(huge) <= huge / 2L
        )
        assertEquals(
            "no cache, no share",
            0L,
            ImageCacheBudget.heroShareBytes(0L)
        )
    }
}
