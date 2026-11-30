package com.kennyb1201.kbstream.data.simkl

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * How many Simkl requests each READ/WRITE leg of this app spent this process
 * (F0 of the request-cut spec, 2026-11-30).
 *
 * [com.kennyb1201.kbstream.data.reporting.ApiCallMeter] answers "how many calls
 * did Simkl get" - one number per service, counted at the HTTP client. It cannot
 * answer the question the volume cut is actually about: WHICH leg spent them. A
 * Continue Watching fetch is 2-12 reads plus a handful of deletes, a screen
 * visit is 2, a scrobble is 1; without per-leg counts a saving is a claim rather
 * than a measurement, and a fall in `simkl=` could just as easily be a leg
 * nobody touched.
 *
 * Counted at the CALL SITE, not at the interceptor: the whole point is the
 * distinction between `getContinueWatching`'s fetch and the pages and deletes
 * inside it, which all leave through the same HTTP client.
 *
 * Per process, like ApiCallMeter: the question is "what did this session
 * spend", and a persisted counter would answer a different one. [CW_DELETES] is
 * a BREAKDOWN of [DELETES]: a session DELETE issued while mapping the feed is
 * counted in both, so the two lines sum over the same requests at two
 * granularities.
 */
internal object SimklLegMeter {

    /** One fetch of the Continue Watching feed (cache/park answers do not count). */
    const val CW_FETCH = "cwFetch"

    /** One page of the completed-shows walk inside a CW fetch. */
    const val CW_PAGES = "cwPages"

    /** One playback-session DELETE issued while mapping the CW feed. */
    const val CW_DELETES = "cwDeletes"

    /** One fetch of the shared all-shows library blob. */
    const val LIBRARY = "library"

    /** One connect-screen counts read that got past the park gate. */
    const val COUNTS = "counts"

    /** One completed-movies key refresh (its two requests). */
    const val MOVIES = "movies"

    /** One live playback read from Detail's resume fallback. */
    const val DETAIL_PLAYBACK = "detailPlayback"

    /** One scrobble POST (start / pause / stop). */
    const val SCROBBLE = "scrobble"

    /** One ratings POST (add or remove). */
    const val RATINGS = "ratings"

    /** One history write POST (mark watched / unwatched), direct or queued. */
    const val COMPLETIONS = "completions"

    /** One playback-session DELETE, wherever it came from. */
    const val DELETES = "deletes"

    /** Printed in this order, so two pastes line up column for column. */
    private val LEGS = listOf(
        CW_FETCH,
        CW_PAGES,
        CW_DELETES,
        LIBRARY,
        COUNTS,
        MOVIES,
        DETAIL_PLAYBACK,
        SCROBBLE,
        RATINGS,
        COMPLETIONS,
        DELETES
    )

    private val counts = ConcurrentHashMap<String, AtomicInteger>()

    fun record(leg: String) {
        counts.getOrPut(leg) { AtomicInteger() }.incrementAndGet()
    }

    fun countOf(leg: String): Int = counts[leg]?.get() ?: 0

    /**
     * The diagnostics line, printed beside `calls:`. Same shape: every leg named,
     * zero included, so a paste can be diffed against the baseline column for
     * column.
     */
    fun line(): String =
        "calls-simkl-legs: " + LEGS.joinToString(" ") { leg -> "$leg=${countOf(leg)}" }

    /** Tests only: a fresh process. */
    fun resetForTest() {
        counts.clear()
    }
}
