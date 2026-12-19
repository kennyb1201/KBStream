package com.kennyb1201.kbstream.data.tmdb

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * How many TMDB requests each READ leg spent this process (F0 of the request-cut
 * spec, 2026-11-30).
 *
 * [com.kennyb1201.kbstream.data.reporting.ApiCallMeter] answers "how many calls
 * did TMDB get" - one number per service, counted at the HTTP client. It cannot
 * answer the question this spec is about: WHICH leg spent them. The 19:56 paste
 * reads `tmdb=2765` of `total=3591`, and nothing in it says whether that is
 * first-touch detail (left alone by the spec), a kids rail deepening 12 pages
 * (the one path F2 caps), or hero `/images` traffic (untouched). Without per-leg
 * counts a saving is a claim rather than a measurement.
 *
 * Counted from the REQUEST's own path, at the one gate every TMDB request passes
 * through ([tmdbCallFactory] in TmdbReadGate.kt). That covers the Retrofit
 * service and the hero's raw OkHttp path alike - the hero path bypasses Retrofit,
 * which is why counting at a Retrofit-only point would miss it - and it counts
 * exactly the requests that were actually made: a read answered from a cache, or
 * refused while parked, records nothing.
 *
 * Per process, like ApiCallMeter: the question is "what did this session spend".
 */
internal object TmdbLegMeter {

    /** One `/{movie,tv}/{id}` read, and the details it resolves. */
    const val DETAIL = "detail"

    /** One `/{tv}/{id}/season/{n}` read. */
    const val SEASON = "season"

    /** One `/discover/...` page - the kids rails' leg (F2). */
    const val DISCOVER = "discover"

    /** One `/{movie,tv}/{id}/images` read (the hero's raw path). */
    const val HERO_IMAGES = "heroImages"

    /** One `/trending/...` page. */
    const val TRENDING = "trending"

    /** One `/search/...` wave. */
    const val SEARCH = "search"

    /** One `/find/...` (external-id) lookup, and an `external_ids` read. */
    const val FIND = "find"

    /** Everything else: person, collection, company, providers, genres, reviews, … */
    const val OTHER = "other"

    /** Printed in this order, so two pastes line up column for column. */
    private val LEGS = listOf(
        DETAIL,
        SEASON,
        DISCOVER,
        HERO_IMAGES,
        TRENDING,
        SEARCH,
        FIND,
        OTHER
    )

    private val counts = ConcurrentHashMap<String, AtomicInteger>()
    private val joins = ConcurrentHashMap<String, AtomicInteger>()
    private val joinTimeouts = ConcurrentHashMap<String, AtomicInteger>()
    private val findsByCaller = ConcurrentHashMap<String, AtomicInteger>()
    private val negativeHits = AtomicInteger()

    fun record(leg: String) {
        counts.getOrPut(leg) { AtomicInteger() }.incrementAndGet()
    }

    /** B8: one duplicate in-flight join by caller kind. */
    fun recordJoin(kind: String) {
        joins.getOrPut(kind) { AtomicInteger() }.incrementAndGet()
    }

    /** Batch B: one canonical join that hit CANONICAL_JOIN_TIMEOUT_MS. */
    fun recordJoinTimeout(kind: String) {
        joinTimeouts.getOrPut(kind) { AtomicInteger() }.incrementAndGet()
    }

    /** B8: one `/find` call by caller leg. */
    fun recordFindCaller(caller: String) {
        findsByCaller.getOrPut(caller) { AtomicInteger() }.incrementAndGet()
    }

    /** B8: one resolution negative-cache hit. */
    fun recordNegativeHit() {
        negativeHits.incrementAndGet()
    }

    internal fun joinCountForTest() = joins.values.sumOf { it.get() }
    internal fun joinTimeoutCountForTest(kind: String? = null): Int =
        if (kind == null) joinTimeouts.values.sumOf { it.get() } else joinTimeouts[kind]?.get() ?: 0
    fun negativeHitCount(): Int = negativeHits.get()

    /** Records the leg one request belongs to, from its URL path. */
    fun recordRequest(path: String) {
        record(legForPath(path))
    }

    fun countOf(leg: String): Int = counts[leg]?.get() ?: 0

    /**
     * The diagnostics line, printed beside `calls:`. Every leg named, zero
     * included, so a paste diffs against the baseline column for column.
     */
    fun line(): String =
        "calls-tmdb-legs: " + LEGS.joinToString(" ") { leg -> "$leg=${countOf(leg)}" } +
            " joins=" + (joins.entries.sortedBy { it.key }.joinToString(",") { (k, v) -> "$k:${v.get()}" }.ifEmpty { "0" }) +
            " joinTimeouts=" + (joinTimeouts.entries.sortedBy { it.key }.joinToString(",") { (k, v) -> "$k:${v.get()}" }.ifEmpty { "0" }) +
            " findByCaller=" + (findsByCaller.entries.sortedBy { it.key }.joinToString(",") { (k, v) -> "$k:${v.get()}" }.ifEmpty { "0" }) +
            " negHits=${negativeHits.get()}"

    /** Tests only: a fresh process. */
    fun resetForTest() {
        counts.clear()
        joins.clear()
        joinTimeouts.clear()
        findsByCaller.clear()
        negativeHits.set(0)
    }

    /**
     * The leg a TMDB request path belongs to.
     *
     * The API lives under `/3/`, so a leading numeric segment is the version and
     * is dropped. Everything is matched on the path alone - a `?append_to_response`
     * or a discover filter can never change which leg a request is.
     *
     * Pure and top level so the attribution is a unit test rather than something
     * only a diagnostics paste can check.
     */
    fun legForPath(path: String): String {
        val segments = path.substringAfter("://", path)
            .substringAfter('/', "")
            .split('/')
            .filter { it.isNotBlank() }
        val parts = if (segments.firstOrNull()?.toIntOrNull() != null) segments.drop(1) else segments
        val head = parts.firstOrNull() ?: return OTHER
        return when (head) {
            "discover" -> DISCOVER
            "trending" -> TRENDING
            "search" -> SEARCH
            "find" -> FIND
            "movie", "tv" -> when {
                // /movie/550/images is the hero's own path, NOT a detail read:
                // detail's `images` arrives appended to the detail response.
                parts.size == 3 && parts[2] == "images" -> HERO_IMAGES
                parts.size >= 3 && parts[2] == "season" -> SEASON
                parts.size == 2 -> DETAIL
                // /movie/550/external_ids is the id lookup the audit filed
                // under `find`.
                parts.size == 3 && parts[2] == "external_ids" -> FIND
                else -> OTHER
            }

            else -> OTHER
        }
    }
}
