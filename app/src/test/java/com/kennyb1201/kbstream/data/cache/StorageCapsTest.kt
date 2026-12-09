package com.kennyb1201.kbstream.data.cache

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The caps line (spec 2026-12-08, F6).
 *
 * The storage block reports what the app HOLDS. This line reports what each
 * store may hold, from the same constants that enforce it, so a full cache can
 * be read as working rather than unbounded.
 */
class StorageCapsTest {

    private fun line(mediaCacheMaxBytes: Long = 128L * 1024 * 1024) = StorageCaps.line(
        mediaCacheMaxBytes = mediaCacheMaxBytes,
        jsonCacheMaxBytes = 64L * 1024 * 1024,
        jsonCacheMaxRows = 10_000,
        epgPastMs = 2L * 60 * 60 * 1000,
        epgFutureMs = 8L * 60 * 60 * 1000
    )

    @Test
    fun `every capped store is named with its limit`() {
        val line = line()
        assertTrue("the player's read-ahead ceiling: $line", line.contains("media_cache=128MB"))
        assertTrue("the JSON cache's bytes and rows: $line", line.contains("jsonCache=64MB/10000row"))
        assertTrue("the image cache's two bounds: $line", line.contains("image_cache=64MB-256MB"))
        assertTrue("the window the guide is pruned to: $line", line.contains("epg=-2h..+8h"))
        assertTrue("and the share the image bounds apply to: $line", line.contains("2% of free, clamped"))
        assertTrue("one stable prefix the paste can find: $line", line.startsWith("storage caps: "))
    }

    @Test
    fun `the numbers are whole megabytes and whole hours, not bytes`() {
        val built = line()
        assertTrue("no raw byte count: $built", !built.contains("134217728"))
        assertTrue(
            "a 128 MB ceiling reads as megabytes",
            line(mediaCacheMaxBytes = 134_217_728L).contains("media_cache=128MB")
        )
    }
}
