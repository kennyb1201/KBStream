package com.kennyb1201.kbstream.data.memory

/**
 * How much of the heap the decoded-bitmap cache may hold (2026-12-06, the
 * heap-sized budget audit).
 *
 * The cache is sized from the heap the process was actually given - the memory
 * class the ActivityManager reports, which is the large-heap class on a box
 * built with `android:largeHeap="true"` - and then bounded at both ends. Both
 * bounds are load-bearing:
 *
 *  - the CEILING keeps the app inside the Java heap growth limit. The field TV
 *    reports 512 MB as its memory class, and the earlier 30% of that was ~150 MB
 *    of decoded bitmaps against a 192 MB growth limit - the same heap the
 *    player's buffers have to fit inside. No fraction is safe without it, which
 *    is why this is a budget and not a percentage.
 *  - the FLOOR keeps a small box from re-decoding the rail it is looking at on
 *    every scroll.
 *
 * The 25% share is the spec's (2026-11-14, F2): 15% of a 256 MB class is 38 MB,
 * and a Home screen plus a Detail page is more than that, so the cache turned
 * over mid-scroll. On the boxes this ships to the ceiling is what applies
 * anyway; the share decides the mid-size ones.
 *
 * Pure so the arithmetic is testable without a Context or an image loader, the
 * same split [ImageCacheTrim] uses. The caller passes the heap class it read.
 */
object ImageCacheBudget {

    /** The share of the heap class the cache may use. */
    const val HEAP_SHARE_PERCENT = 25L

    /** The floor: a rail's worth of tiles on a small box. */
    const val MIN_BYTES = 24L * 1024 * 1024

    /** The ceiling: what a 192 MB growth limit can spare beside the player. */
    const val MAX_BYTES = 64L * 1024 * 1024

    /**
     * What a device with no ActivityManager answer gets. The mid-size figure the
     * old binding used, kept as one named fallback rather than a second rule.
     */
    const val DEFAULT_BYTES = 48L * 1024 * 1024

    /**
     * The cache budget for a heap class of [heapClassBytes].
     *
     * A non-positive reading is treated as the floor rather than as zero: the
     * value comes from the platform, and a cache of zero bytes would make every
     * tile a decode.
     */
    /**
     * The hero share of the cache (spec 2026-12-08, F5).
     *
     * A hero backdrop is 1280x720 of ARGB - ~3.5 MB decoded - and the field
     * paste read `hero 38 MB/22 entries` inside a 48 MB cache, with card tiles
     * (0.4 MB each) evicted behind them. Twenty-two hero bitmaps is not a working
     * set: Home draws one at a time. This is the share the hero art may hold
     * before it is the thing evicting the rail, reported beside the cache size so
     * the next paste can say which side of it the session sat on.
     *
     * A quarter of the budget, floored at two heroes and capped at half - the cap
     * matters on a small box where 25% would be below one decode's worth of room
     * beside the draw in flight, and the ceiling stops a large cache from handing
     * the hero most of itself.
     */
    const val HERO_SHARE_PERCENT = 25L

    /** One hero backdrop at the lookahead's decode size, in bytes (RGBA 8bpp). */
    const val HERO_BITMAP_BYTES = 1280L * 720L * 4L

    fun heroShareBytes(budgetBytes: Long): Long {
        if (budgetBytes <= 0L) return 0L
        val share = budgetBytes * HERO_SHARE_PERCENT / 100L
        return share
            .coerceAtLeast(HERO_BITMAP_BYTES * 2L)
            .coerceAtMost(budgetBytes / 2L)
    }

    fun forHeapClass(heapClassBytes: Long): Long {
        if (heapClassBytes <= 0L) return MIN_BYTES
        // Multiply before dividing: the class is a whole number of MiB, so this
        // keeps an exact share of it (192 MiB -> exactly 48 MiB) where dividing
        // first would round it down by a few bytes.
        val share = heapClassBytes * HEAP_SHARE_PERCENT / 100L
        return share.coerceIn(MIN_BYTES, MAX_BYTES)
    }
}
