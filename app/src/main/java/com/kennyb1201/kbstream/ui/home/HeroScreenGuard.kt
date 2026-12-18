package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.addon.Meta
import com.kennyb1201.kbstream.data.reporting.HeroSwitchTrace
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import java.util.concurrent.atomic.AtomicLong

/**
 * Hero row-lag fix (spec 2026-12-18, Batch B): while the resolved meta belongs
 * to a different card than the focused preview, the hero paints the preview's
 * own title and suppresses the previous title's meta, logo, overview and
 * trailer. The backdrop is the only held element.
 */
internal data class HeroPaint(
    val matched: Boolean,
    val title: String,
    val meta: Meta?,
    val tmdbDetail: TmdbDetail?,
    val logoUrl: String?,
    val trailerKey: String?,
    val backdropUrl: String?
)

internal fun heroPaintForPreview(
    matched: Boolean,
    previewName: String,
    previewBackground: String?,
    resolvedMeta: Meta?,
    resolvedDetail: TmdbDetail?,
    resolvedBackdropUrl: String?,
    resolvedLogoUrl: String?,
    resolvedTrailerKey: String?
): HeroPaint = if (matched) {
    HeroPaint(
        matched = true,
        title = resolvedMeta?.name ?: previewName,
        meta = resolvedMeta,
        tmdbDetail = resolvedDetail,
        logoUrl = resolvedLogoUrl,
        trailerKey = resolvedTrailerKey,
        backdropUrl = resolvedBackdropUrl ?: resolvedMeta?.background ?: previewBackground
    )
} else {
    HeroPaint(
        matched = false,
        title = previewName,
        meta = null,
        tmdbDetail = null,
        logoUrl = null,
        trailerKey = null,
        // Backdrop holds: it reads as ambience, not identity.
        backdropUrl = resolvedBackdropUrl ?: previewBackground
    )
}

/**
 * Hero row-lag fix (spec 2026-12-18, Batch C): a monotonic generation and the
 * requested key, checked immediately before every publish stage. A publish
 * whose key is no longer focused is dropped, counted, and never painted.
 */
internal class HeroRequestGuard {
    private val generation = AtomicLong(0L)

    @Volatile
    private var requestedKey: String? = null

    fun begin(key: String?): Long {
        requestedKey = key
        return generation.incrementAndGet()
    }

    fun clear(): Long {
        requestedKey = null
        return generation.incrementAndGet()
    }

    fun isCurrent(request: Long, key: String): Boolean =
        request == generation.get() && requestedKey == key

    fun publish(request: Long, key: String, block: () -> Unit): Boolean {
        if (!isCurrent(request, key)) {
            HeroSwitchTrace.noteStaleSuppressed()
            return false
        }
        HeroSwitchTrace.keyVerdict(key, requestedKey)
        block()
        return true
    }
}
