package com.kennyb1201.kbstream.data.bingecat

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * How many BingeCat requests each READ/WRITE leg of this app spent this process
 * (F0 of the request-cut spec, 2026-11-30).
 *
 * [com.kennyb1201.kbstream.data.reporting.ApiCallMeter] answers "how many calls
 * did BingeCat get" - one number per service, counted at the HTTP client. It
 * cannot answer the question this cut is actually about: WHICH leg spent them.
 * The 19:56 paste that commissioned the spec reads `bingecat=567` with
 * `last_error=429`, and nothing in it says whether those calls were the
 * history walk (the leg this spec caches), the snapshot's four-leg fan-out
 * (left alone), or the writes a viewer drove. Without per-leg counts a saving
 * is a claim rather than a measurement, and a fall in `bingecat=` could just as
 * easily be a leg nobody touched.
 *
 * Counted at the CALL SITE, not at the interceptor: the whole point is the
 * distinction between a walk and the pages inside it, which leave through the
 * same client as everything else.
 *
 * Per process, like ApiCallMeter: the question is "what did this session
 * spend", and a persisted counter would answer a different one.
 *
 * [HISTORY_WALK] and [HISTORY_CACHED] are disjoint: the first counts walks that
 * actually went to the network, the second counts calls the F1 cache answered.
 * A baseline paste (F0.3) therefore reads `historyWalk` = every call, because
 * nothing was cached yet, while an after paste (F3.1) shows the split - and
 * `historyPages / historyWalk` answers the one question code cannot: how many
 * pages a walk costs this account.
 */
internal object BingeCatLegMeter {

    /** One watched-history walk that went to the network. */
    const val HISTORY_WALK = "historyWalk"

    /** One history page inside a walk. */
    const val HISTORY_PAGES = "historyPages"

    /** One `watchedHistorySnapshot()` call the F1 cache answered. */
    const val HISTORY_CACHED = "historyCached"

    /** One cold `snapshot()` refresh (a cache answer does not count). */
    const val SNAPSHOT = "snapshot"

    /** One request inside a snapshot refresh (the four legs' pages). */
    const val SNAPSHOT_LEGS = "snapshotLegs"

    /** One cold list-rows walk. */
    const val LIST_ROWS = "listRows"

    /** One page inside a list-rows walk. */
    const val LIST_ROWS_PAGES = "listRowsPages"

    /**
     * A list-rows call the stored walk answered inside the TTL (spec 2026-12-10,
     * F6). Split from [LIST_ROWS] so `listRows=0` can mean "nobody asked" - the
     * ambiguity the 6880 paste was read through.
     */
    const val LIST_ROWS_CACHE = "listRowsCache"

    /** A list-rows call a park or a recent failure answered with stored rows. */
    const val LIST_ROWS_BACKOFF = "listRowsBackoff"

    /** A list-rows call refused because BingeCat is not ready for this profile. */
    const val LIST_ROWS_NOT_READY = "listRowsNotReady"

    /** One public-category tree read. */
    const val PUBLIC_CATEGORY = "publicCategory"

    /** One public-list search. */
    const val PUBLIC_SEARCH = "publicSearch"

    /** One public-list title probe. */
    const val PUBLIC_PROBE = "publicProbe"

    /** One import job poll. */
    const val IMPORT_POLL = "importPoll"

    /** One write request: history, saved, list or import. */
    const val WRITES = "writes"

    /** One token refresh POST. */
    const val REFRESH = "refresh"

    /**
     * The public read legs, rendered as one `public=` column.
     *
     * The three are counted apart because they are three different call sites
     * with three different triggers, but a paste reads them as one number: they
     * are all user-driven (a screen visit, a typed query, a probe) and none of
     * them is what this spec cuts. Summed here so the rendered line says
     * `public=N`, exactly as the spec's example does.
     */
    private val PUBLIC_LEGS = listOf(PUBLIC_CATEGORY, PUBLIC_SEARCH, PUBLIC_PROBE)

    /**
     * Printed in this order, so two pastes line up column for column.
     *
     * The spec's example line is the prefix of this one: `public` is the sum
     * above, and `listRowsPages`/`importPoll` are two legs the audit names whose
     * per-page counts are what prove a walk's cost.
     */
    private val LEGS = listOf(
        HISTORY_WALK,
        HISTORY_PAGES,
        HISTORY_CACHED,
        SNAPSHOT,
        SNAPSHOT_LEGS,
        LIST_ROWS,
        LIST_ROWS_PAGES,
        LIST_ROWS_CACHE,
        LIST_ROWS_BACKOFF,
        LIST_ROWS_NOT_READY,
        "public",
        IMPORT_POLL,
        WRITES,
        REFRESH
    )

    private val counts = ConcurrentHashMap<String, AtomicInteger>()

    fun record(leg: String) {
        counts.getOrPut(leg) { AtomicInteger() }.incrementAndGet()
    }

    fun countOf(leg: String): Int =
        if (leg == "public") PUBLIC_LEGS.sumOf(::countOf) else counts[leg]?.get() ?: 0

    /**
     * The diagnostics line, printed beside `calls:`. Same shape: every leg named,
     * zero included, so a paste can be diffed against the baseline column for
     * column.
     */
    fun line(): String =
        "calls-bingecat-legs: " + LEGS.joinToString(" ") { leg -> "$leg=${countOf(leg)}" }

    /** Tests only: a fresh process. */
    fun resetForTest() {
        counts.clear()
    }
}
