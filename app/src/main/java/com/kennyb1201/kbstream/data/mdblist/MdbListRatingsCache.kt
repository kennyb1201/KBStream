package com.kennyb1201.kbstream.data.mdblist

/**
 * The last MDBList ratings this process fetched, per title (spec 2026-12-06,
 * the first-frame ratings audit).
 *
 * A Detail page reopens with its ratings strip empty every time the freshness
 * window has expired - the fetch is a separate request that cannot land before
 * the first frame - even though the answers change on a scale of weeks. The
 * cost was visible in the field paste as a page that painted with a TMDB score
 * and then grew a row of chips a second later, and on a title the viewer had
 * just been on it was a second wait for numbers the app already had in hand.
 *
 * So the last answer is kept and seeded from: a revisit (in this process) paints
 * the strip on its first frame, and the live fetch replaces it when it lands.
 * The fetch is never skipped - this is a paint cache, not a request cache, so a
 * stale rating is on screen for one network round trip at worst and never
 * permanently.
 *
 * Bounded by [MAX_ENTRIES] and least-recently-used, keyed by media type and the
 * canonical form of the id so the same title found by different spellings
 * (`tt…`, `tmdb:<n>`, a bare TMDB id) shares one entry - the fetch resolves the
 * id one way and the route may hold it another, and a cache that misses on that
 * difference would almost never hit.
 *
 * Process-scoped and main-thread-only on purpose: every read and write happens
 * on the ViewModel's dispatcher, so it needs no locking and no Context, and
 * nothing here can hold a page open or survive a launch it does not belong to.
 */
internal object MdbListRatingsCache {

    /**
     * How many titles are kept. A Detail visit costs one entry, and the walk
     * this exists for is back-and-forth over a handful of titles; sixty-four
     * covers a browsing session without becoming an unbounded map of the
     * profile's whole history.
     */
    const val MAX_ENTRIES = 64

    /** Access-ordered, so the eviction is the title least recently looked at. */
    private val entries = object : LinkedHashMap<String, MdbListRatings>(
        MAX_ENTRIES,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, MdbListRatings>?
        ): Boolean = size > MAX_ENTRIES
    }

    /**
     * The ratings last seen for [id] of [type], or null when this process has
     * not fetched them. A hit counts as a use, so a title the viewer keeps
     * coming back to is the last to be evicted.
     */
    fun lookup(id: String, type: String): MdbListRatings? {
        val key = key(id, type) ?: return null
        return entries[key]
    }

    /**
     * Records a landed fetch. An all-empty answer is not stored: "no ratings"
     * is a fact about a title nobody rated, and caching it would let one empty
     * answer standing in for a title's real ratings after a transient parse
     * miss.
     */
    fun remember(id: String, type: String, ratings: MdbListRatings?) {
        if (ratings == null || !ratings.hasAny) return
        val key = key(id, type) ?: return
        entries[key] = ratings
    }

    /**
     * Drops everything. For tests: ratings are public data, not profile data,
     * so a profile switch has no reason to clear them.
     */
    fun clear() {
        entries.clear()
    }

    /**
     * The one key a title's spellings share, or null when the id or type says
     * nothing.
     *
     * `tmdb:` is folded away because the fetch reports numeric TMDB ids while
     * the route and the addon meta often carry the prefixed form; an IMDb id is
     * already canonical and is only lowercased.
     */
    private fun key(id: String, type: String): String? {
        val mediaType = type.trim().lowercase().takeIf { it.isNotEmpty() } ?: return null
        val raw = id.trim().lowercase()
        if (raw.isEmpty()) return null
        val canonical = raw.removePrefix("tmdb:").trim()
        if (canonical.isEmpty()) return null
        return "$mediaType|$canonical"
    }
}

/** G4/A5: whole days since a cached figure was fetched, or null when fresh/unknown. */
internal fun ratingsCacheAgeDays(
    fetchedAtMs: Long?,
    now: Long = System.currentTimeMillis()
): Int? {
    if (fetchedAtMs == null || fetchedAtMs <= 0L) return null
    val age = now - fetchedAtMs
    if (age < 24L * 60L * 60L * 1000L) return null
    return (age / (24L * 60L * 60L * 1000L)).toInt().coerceAtLeast(1)
}
