package com.kennyb1201.kbstream.data.cache

/**
 * The silent caps every store is held to, as one line (spec 2026-12-08, F6).
 *
 * The 18:36 paste lists what the app currently holds - `media_cache=105MB`,
 * `jsonCache=64MB/9338row`, `image_cache=63MB`, EPG `202MB` - and not one of
 * the numbers beside a limit. Without the limit a report cannot tell a store
 * that is bounded and full (the cache is doing its job) from one that has no
 * ceiling at all (the bug this round fixes). This is the missing half: each
 * store's own constant, printed from where it is defined.
 *
 * The image cache's two bounds live here rather than in the application class
 * because this line reads them: one constant, one meaning.
 */
internal object StorageCaps {

    /** Coil disk-cache floor: what a relaunch pays to warm the rails again. */
    const val IMAGE_DISK_FLOOR_BYTES = 64L * 1024 * 1024

    /** Coil disk-cache ceiling, so a huge stick does not hand Coil a big share. */
    const val IMAGE_DISK_CEILING_BYTES = 256L * 1024 * 1024

    /** Share of free space either bound is applied to. */
    const val IMAGE_DISK_PERCENT = 2L

    /** The line. Durations in whole hours; the EPG window is the guide's own. */
    fun line(
        mediaCacheMaxBytes: Long,
        jsonCacheMaxBytes: Long,
        jsonCacheMaxRows: Int,
        epgPastMs: Long,
        epgFutureMs: Long
    ): String = buildString {
        append("storage caps: media_cache=").append(mb(mediaCacheMaxBytes))
        append(" jsonCache=").append(mb(jsonCacheMaxBytes)).append("/").append(jsonCacheMaxRows).append("row")
        append(" image_cache=").append(mb(IMAGE_DISK_FLOOR_BYTES))
            .append("-").append(mb(IMAGE_DISK_CEILING_BYTES))
        append(" (").append(IMAGE_DISK_PERCENT).append("% of free, clamped)")
        append(" epg=-").append(hours(epgPastMs)).append("..+").append(hours(epgFutureMs))
    }

    private fun mb(bytes: Long): String = "${bytes / (1024 * 1024)}MB"

    private fun hours(ms: Long): String = "${ms / (60 * 60 * 1000)}h"
}
