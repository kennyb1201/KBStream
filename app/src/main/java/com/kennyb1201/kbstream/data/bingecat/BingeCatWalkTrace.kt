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
        TRUNCATED("truncated"),

        /** No walk ran this process, but a read served or stood aside. */
        NO_WALK("none")
    }

    /** One walk's answer. */
    data class Outcome(
        val pages: Int,
        val result: Result,
        val resumed: Boolean,
        val parked: Boolean,
        val cached: Int,
        /**
         * How long the attempt took, in ms (2026-12-13, F4). Zero when unknown.
         *
         * It is the only number that says whether the walk's own pause between
         * pages is the reason a run is slower - `pages=55 walk=83s` is a paced
         * run, `pages=55 walk=4s` is a burst, and a refusal after a burst is the
         * server's per-minute ceiling rather than an account out of budget.
         */
        val elapsedMs: Long = 0L,
        /**
         * The last 429's own `Retry-After`, in seconds; null when the server
         * named no wait (or no 429 was seen). A value of a few seconds is a
         * per-minute ceiling; hours is a spent daily allowance.
         */
        val retryAfterSeconds: Long? = null
    )

    @Volatile
    private var last: Outcome? = null

    // ── What the last read actually answered with ─────────────────────
    //
    // F3 of the 2026-12-13 tracker spec. `pages=42 outcome=failed parked=1
    // cached=0` was read as "the cache never engaged", but the read HAD
    // answered - with the walk it kept from before the failure - and nothing in
    // the line said so. The one word separates the three answers a paste has to
    // tell apart: a fresh walk, a kept walk of a known age, and nothing at all.

    /**
     * What the read served: `walk`, `cached`, `stale` or `none`, with the age
     * of anything that came from a cache (`served=stale age=412s`).
     *
     * Null until a read records one, so a paste from a build that does not
     * record it prints the line exactly as before.
     */
    @Volatile
    private var served: String? = null

    /** True when the last read stood aside for a due tracker remove. */
    @Volatile
    private var yieldedToRemoves: Boolean = false

    fun record(
        pages: Int,
        result: Result,
        resumed: Boolean,
        parked: Boolean,
        cached: Int,
        elapsedMs: Long = 0L,
        retryAfterSeconds: Long? = null
    ) {
        last = Outcome(pages, result, resumed, parked, cached, elapsedMs, retryAfterSeconds)
    }

    /** The read answered from the walk it had cached inside the TTL. */
    fun noteServeCached(ageMs: Long) {
        served = "cached age=${ageSeconds(ageMs)}s"
    }

    /** The read answered from the last good walk because it could not walk. */
    fun noteServeStale(ageMs: Long) {
        served = "stale age=${ageSeconds(ageMs)}s"
    }

    /** The read answered from the walk it just ran. */
    fun noteServeWalk() {
        served = "walk"
    }

    /** The read had nothing to answer with (fail-soft, unchanged). */
    fun noteServeNone() {
        served = "none"
    }

    /** The read stood aside because a parked remove is due (see [BingeCatWalkServeRules]). */
    fun noteYieldedToRemoves() {
        yieldedToRemoves = true
    }

    /**
     * The line, or null when no walk has run this process AND no read recorded
     * what it served - an install with nothing to walk must not print an outcome
     * it never had. A read that served a kept walk, or stood aside, does print:
     * `outcome=none` with its numbers at zero is that read's own truth.
     *
     * `cached` is the leg meter's own `historyCached`, read again here on
     * purpose: this line has to be read WITH that counter to be attributable
     * (`outcome=failed` beside `cached=0` says the cache never had a complete
     * walk to answer from), and printing both in one place makes that pairing
     * impossible to break.
     */
    fun line(outcome: Outcome? = last): String? {
        // A read that stood aside, or served a kept walk, is worth a line even
        // when this process never ran a walk: otherwise "the history is never
        // walked here" has nothing in the paste to point at. The walk's own
        // numbers stay zero rather than invented, and the suffix says why.
        val walked = outcome
            ?: serveOrYieldSuffix()?.let {
                Outcome(
                    pages = 0,
                    result = Result.NO_WALK,
                    resumed = false,
                    parked = false,
                    cached = 0
                )
            }
            ?: return null
        return "bingecat walk: pages=${walked.pages}" +
            " outcome=${walked.result.token}" +
            " resumed=${if (walked.resumed) 1 else 0}" +
            " parked=${if (walked.parked) 1 else 0}" +
            " cached=${walked.cached}" +
            // Only when the walk timed itself: a read that stood aside reports
            // zeros it never measured, and a `walk=0s` would be a claim.
            (if (walked.elapsedMs > 0L) " walk=${ageSeconds(walked.elapsedMs)}s" else "") +
            (walked.retryAfterSeconds?.let { " retryAfter=${it}s" } ?: "") +
            (serveOrYieldSuffix() ?: "")
    }

    /** ` served=stale age=412s yielded=removes`, or null when neither is known. */
    private fun serveOrYieldSuffix(): String? {
        val servedNow = served
        val yielded = yieldedToRemoves
        if (servedNow == null && !yielded) return null
        return (servedNow?.let { " served=$it" } ?: "") +
            (if (yielded) " yielded=removes" else "")
    }

    /** Milliseconds as whole seconds, rounded up, so "a moment ago" never reads 0. */
    private fun ageSeconds(ms: Long): Long = (ms.coerceAtLeast(0L) + 999L) / 1_000L

    /** Tests only: a fresh process. */
    fun resetForTest() {
        last = null
        served = null
        yieldedToRemoves = false
    }
}
