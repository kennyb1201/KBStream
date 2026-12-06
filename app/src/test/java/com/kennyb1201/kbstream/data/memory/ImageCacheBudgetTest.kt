package com.kennyb1201.kbstream.data.memory

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The decoded-bitmap cache's budget, pinned (2026-12-06).
 *
 * The point of the extraction is that "heap-sized" is a testable claim rather
 * than a comment: a large-heap box is capped, a small one is floored, and the
 * share applies only between the two.
 */
class ImageCacheBudgetTest {

    private fun mb(value: Long) = value * 1024 * 1024

    @Test
    fun `a large-heap box is capped, not given its share`() {
        // The field TV reports a 512 MB class; 25% of it would be 128 MB of
        // bitmaps against a 192 MB Java growth limit the player also needs.
        assertEquals(mb(64), ImageCacheBudget.forHeapClass(mb(512)))
    }

    @Test
    fun `the common 192 MB heap class gets half of it`() {
        // 25% of 192 = 48, inside both bounds: this is the mid-size case the
        // share exists for.
        assertEquals(mb(48), ImageCacheBudget.forHeapClass(mb(192)))
    }

    @Test
    fun `a small box keeps the floor rather than a tiny share`() {
        assertEquals(mb(24), ImageCacheBudget.forHeapClass(mb(96)))
        assertEquals(mb(24), ImageCacheBudget.forHeapClass(mb(64)))
    }

    @Test
    fun `an unusable reading is the floor, never zero`() {
        // A zero-byte cache would turn every tile into a decode; the value comes
        // from the platform, so it cannot be trusted to be positive.
        assertEquals(mb(24), ImageCacheBudget.forHeapClass(0))
        assertEquals(mb(24), ImageCacheBudget.forHeapClass(-1))
    }

    @Test
    fun `the fallback is the mid-size figure`() {
        assertEquals(mb(48), ImageCacheBudget.DEFAULT_BYTES)
        assertEquals(ImageCacheBudget.DEFAULT_BYTES, ImageCacheBudget.forHeapClass(mb(192)))
    }
}
