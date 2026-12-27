package com.kennyb1201.kbstream.data.iptv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch B1: a collapsed playlist refresh keeps the last good cached lineup. */
class PlaylistShrinkGuardTest {

    @Test
    fun `header only or empty body keeps a non-empty cache`() {
        assertTrue(PlaylistShrinkGuard.shouldKeepCached(cachedChannels = 500, parsedChannels = 0))
        assertTrue(PlaylistShrinkGuard.shouldKeepCached(cachedChannels = 500, parsedChannels = 1))
        assertTrue(PlaylistShrinkGuard.shouldKeepCached(cachedChannels = 2, parsedChannels = 1))
    }

    @Test
    fun `a body under a tenth of the cache is implausibly few`() {
        assertTrue(PlaylistShrinkGuard.shouldKeepCached(cachedChannels = 100, parsedChannels = 9))
        assertFalse(PlaylistShrinkGuard.shouldKeepCached(cachedChannels = 100, parsedChannels = 10))
        assertFalse(PlaylistShrinkGuard.shouldKeepCached(cachedChannels = 100, parsedChannels = 99))
    }

    @Test
    fun `a first load has no cache to protect`() {
        assertFalse(PlaylistShrinkGuard.shouldKeepCached(cachedChannels = 0, parsedChannels = 0))
        assertFalse(PlaylistShrinkGuard.shouldKeepCached(cachedChannels = 0, parsedChannels = 5))
    }
}
