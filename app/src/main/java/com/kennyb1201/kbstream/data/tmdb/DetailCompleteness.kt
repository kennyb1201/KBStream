package com.kennyb1201.kbstream.data.tmdb

/**
 * What a cached TMDB detail object is complete enough to answer.
 *
 * FULL came from a full detail response; RAIL is a rail/slim projection that
 * has no keywords, cast, videos, recommendations or reviews; HERO is the
 * bounded hero projection. A full Detail read must never be silently answered
 * by RAIL or HERO (spec 2026-12-18, Detail tags Batch A).
 */
enum class DetailCompleteness(val label: String) {
    FULL("full"),
    RAIL("rail"),
    HERO("hero")
}

/**
 * One in-memory enriched-detail cache entry: the use stamp, the object and the
 * completeness that belongs to that object. [first] and [second] keep the old
 * pair shape so existing stamp/entry readers stay readable.
 */
internal data class CachedDetail(
    val first: Long,
    val second: TmdbDetail?,
    val completeness: DetailCompleteness
)

/**
 * Whether a memory entry may answer this caller.
 *
 * A full caller bypasses RAIL/HERO entries unless TMDB reads are parked; a
 * parked caller may paint the projection it has, but keeps the entry's own tag
 * so nobody can mistake it for full. Slim callers still accept anything.
 */
internal fun cachedDetailUsableFor(
    full: Boolean,
    completeness: DetailCompleteness,
    parked: Boolean
): Boolean = !full || completeness == DetailCompleteness.FULL || parked

/**
 * The disk row prefix is the provenance of the row; field presence is never
 * the test (keywords may genuinely be null on a FULL row).
 */
internal fun diskKeyCompleteness(diskKey: String): DetailCompleteness? = when {
    diskKey.startsWith("detail_en:") -> DetailCompleteness.FULL
    diskKey.startsWith("railenrich_en:") -> DetailCompleteness.RAIL
    diskKey.startsWith("heroproj_en:") -> DetailCompleteness.HERO
    else -> null
}
