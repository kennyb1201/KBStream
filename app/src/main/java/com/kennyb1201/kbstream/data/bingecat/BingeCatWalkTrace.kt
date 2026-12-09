package com.kennyb1201.kbstream.data.bingecat

/**
 * The last watched-history walk, as one line the paste can read (spec 2026-12-08, F2).
 *
 * The round-5 paste is `historyWalk=3 historyPages=106 historyCached=0`: three
 * walks, ~35 pages each, and no cached answer. Every number needed to explain
 * that already existed, but none of them said WHY the third walk was not the one
 * that finished - a resumed run, a park the walk could not cross, and a walk
 * that died at page 35 all produce the same leg counts.
 *
 * So one line is recorded per walk, with the four facts that separate those
 * cases:
 *
 *  - `pages` - what the logical walk has landed across its attempts. Two walks
 *    at pages=52 that ended `failed` are a walk dying in the same place; one at
 *    pages=90 after a resumed=1 run is progress.
 *  - `outcome` - `complete`, `failed` (a page did not answer) or `truncated`
 *    (ceiling or a cursor that stopped moving). Only `complete` can ever raise
 *    `historyCached`.
 *  - `resumed` - the run started from a held place instead of page 0.
 *  - `parked` - the walk's own park is armed now, so no further walk will run
 *    until it lapses.
 *
 * Per process, like [BingeCatLegMeter]: the question is what this session's walk
 * did. Nothing here decides anything - it is written from the walk's own answer.
 */
internal object BingeCatWalkTrace {

    /** How a logical walk ended. */
    enum class Result(val token: String) {
        COMPLETE("complete"),
        FAILED("failed"),
        TRUNCATED("truncated")
    }

    /** One walk's answer. */
    data class Outcome(
        val pages: Int,
        val result: Result,
        val resumed: Boolean,
        val parked: Boolean,
        val cached: Int
    )

    @Volatile
    private var last: Outcome? = null

    fun record(pages: Int, result: Result, resumed: Boolean, parked: Boolean, cached: Int) {
        last = Outcome(pages, result, resumed, parked, cached)
    }

    /**
     * The line, or null when no walk has run this process - an install with
     * nothing to walk must not print an outcome it never had.
     *
     * `cached` is the leg meter's own `historyCached`, read again here on
     * purpose: this line has to be read WITH that counter to be attributable
     * (`outcome=failed` beside `cached=0` says the cache never had a complete
     * walk to answer from), and printing both in one place makes that pairing
     * impossible to break.
     */
    fun line(outcome: Outcome? = last): String? = outcome?.let { walked ->
        "bingecat walk: pages=${walked.pages}" +
            " outcome=${walked.result.token}" +
            " resumed=${if (walked.resumed) 1 else 0}" +
            " parked=${if (walked.parked) 1 else 0}" +
            " cached=${walked.cached}"
    }

    /** Tests only: a fresh process. */
    fun resetForTest() {
        last = null
    }
}
