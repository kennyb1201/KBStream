package com.kennyb1201.kbstream.data.iptv

/**
 * Batch B1: a playlist refresh that collapses to nothing (a login page, a
 * truncated body, a header-only M3U) must never replace the cached lineup or
 * its guide matches. The cached rows are the last good listing, and one bad
 * provider publish cannot empty Free TV.
 *
 * Same shape as the guide importer's shrink guard: zero channels is always a
 * refusal when a cache exists, and so is a body that kept less than a tenth of
 * the cached lineup (or a single channel over a larger cache). A first load
 * has no cache to protect and is accepted as-is.
 */
internal object PlaylistShrinkGuard {

    const val SHRINK_DENOMINATOR = 10

    fun shouldKeepCached(cachedChannels: Int, parsedChannels: Int): Boolean {
        if (cachedChannels <= 0) return false
        if (parsedChannels <= 0) return true
        if (cachedChannels <= 1) return false
        return parsedChannels <= 1 ||
            parsedChannels.toLong() * SHRINK_DENOMINATOR < cachedChannels.toLong()
    }
}
