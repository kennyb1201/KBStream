package com.kennyb1201.kbstream.domain.streamengine

/**
 * Batch F2: the adaptive rendition ceiling that backs the auto-play quality
 * cap (and the cellular data saver's narrower 1080p ceiling).
 *
 * The picker still lists every source and the ranker still ranks them; this
 * only bounds the tracks ExoPlayer's adaptive selector may climb to inside an
 * HLS/DASH manifest, so a 720p cap never silently renders a 1080p/4K rendition
 * just because the manifest offers one. Limits are pure data so the matrix is
 * unit-tested without Android.
 */
internal object RenditionCapRules {

    data class Limits(
        val maxWidth: Int,
        val maxHeight: Int,
        val maxBitrate: Int
    ) {
        val bounded: Boolean get() = maxHeight != Int.MAX_VALUE
    }

    /** Generous but finite bitrate ceilings per resolution tier, in bits/s. */
    const val BITRATE_720P = 4_000_000
    const val BITRATE_1080P = 8_000_000
    const val BITRATE_2160P = 20_000_000

    fun limits(effectiveCap: Int): Limits = when (effectiveCap) {
        AutoPlayQuality.CAP_720 -> Limits(1280, 720, BITRATE_720P)
        AutoPlayQuality.CAP_1080 -> Limits(1920, 1080, BITRATE_1080P)
        AutoPlayQuality.CAP_2160 -> Limits(3840, 2160, BITRATE_2160P)
        else -> Limits(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)
    }

    /** True when a rendition at (width, height, bitrate) stays inside [cap]. */
    fun admits(width: Int, height: Int, bitrate: Int, cap: Int): Boolean {
        val limit = limits(cap)
        if (!limit.bounded) return true
        if (width > limit.maxWidth || height > limit.maxHeight) return false
        return bitrate <= 0 || bitrate <= limit.maxBitrate
    }

    /** Human-readable ceiling for logs and copy; no titles or URLs. */
    fun label(effectiveCap: Int): String = when (effectiveCap) {
        AutoPlayQuality.CAP_720 -> "720p"
        AutoPlayQuality.CAP_1080 -> "1080p"
        AutoPlayQuality.CAP_2160 -> "2160p"
        else -> "off"
    }
}
