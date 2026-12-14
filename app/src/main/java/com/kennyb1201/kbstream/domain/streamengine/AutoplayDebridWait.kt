package com.kennyb1201.kbstream.domain.streamengine

/**
 * How long a press-of-Play keeps listening for a debrid-capable add-on (spec
 * 2026-12-11, F1).
 *
 * Round 1 gated only the 1.5 s fast-good window. The collection loop has TWO
 * clocks and closes on whichever expires first, so the closer one - the viewer's
 * own Auto-play Wait, opened by the first STRONG row of any class - still closed
 * on an HTTP row while AIOStreams was outstanding. At Auto-play Wait 4 s, or on
 * an evening when AIOStreams takes longer than 10 s, autoplay picked HTTP with
 * the debrid add-on still out - the same report, one clock further on.
 *
 * The rule here is the smallest one that closes that hole: while a
 * debrid-capable add-on is outstanding and no debrid-class row is in hand, the
 * wait clock may not close the collection; it runs to a hard deadline of the
 * press + the add-on timeout. Every outstanding add-on is guaranteed to answer,
 * fail or time out by then, so the extension always ends. The HTTP row is
 * already in hand, so the extension risks seconds, never the start.
 *
 * Pure: a clock in, a deadline out, so both the loop and the report read one
 * rule.
 */
internal object AutoplayDebridWait {

    /**
     * The extension's end, measured from the press: one add-on timeout
     * (StreamsViewModel.ADDON_TIMEOUT_MS). Read as a constant here so the loop
     * and this rule cannot disagree about when the extension stops being
     * bounded.
     */
    const val DEBRID_WAIT_MS = 15_000L

    /** Why the collection closed, in the report's own words. */
    const val CLOSE_FAST = "fast-good"
    const val CLOSE_WAIT = "wait-expired"
    const val CLOSE_DEBRID = "debrid-deadline"

    /** Which deadline the wait actually reached (spec 2026-12-11, F1). */
    const val CLOCK_FAST = "fast"
    const val CLOCK_WAIT = "wait"
    const val CLOCK_DEBRID = "debrid-deadline"

    /**
     * The clock that closed a collection, from the time ACTUALLY left on each.
     *
     * Read after the wait, never before it: the loop used to compute both
     * remainders before waiting and then ask whether the fast one was `<= 0`,
     * which named every close "wait-expired" - the press that commissioned this
     * spec read `reason=wait-expired waited=4147ms waitSetting=10`, a
     * combination no clock can produce. [fastLeftMs] and [graceLeftMs] are the
     * remainders as they stand at the close.
     */
    fun closeClock(fastLeftMs: Long?, graceLeftMs: Long?): String = when {
        fastLeftMs == null -> CLOCK_WAIT
        graceLeftMs == null -> CLOCK_FAST
        fastLeftMs <= graceLeftMs -> CLOCK_FAST
        else -> CLOCK_WAIT
    }

    /**
     * Whether the viewer's wait must be extended past its own setting.
     *
     * [debridOutstanding] is how many debrid-capable add-ons have not answered;
     * [hasDebridHead] is whether a debrid-class row good enough to start is
     * already in hand - which is the ONLY thing that makes a press stop early on
     * debrid. With none in hand, an outstanding debrid add-on is worth the
     * extension; otherwise the wait is unchanged.
     *
     * [headIsProbed] is F4 of spec 2026-12-14: a head that is a HASH without a
     * link yet (no URL, so no probe) has not been proven to open. The 15:03
     * paste closed `reason=fast-good waited=7100ms addons=2/4
     * debridOutstanding=1` on exactly such a head - an AIOSInstant hash at rank
     * 1 - and the first picks then died on open. So a debrid head only releases
     * the hold when there is a link to have probed; an unprobed hash head keeps
     * the collection open until the outstanding debrid add-on answers, inside
     * the same [DEBRID_WAIT_MS] deadline. No wait setting is raised.
     */
    fun holdOpen(
        debridOutstanding: Int,
        hasDebridHead: Boolean,
        headIsProbed: Boolean = true
    ): Boolean =
        debridOutstanding > 0 && (!hasDebridHead || !headIsProbed)

    /** The hard end of the extension: the press plus one add-on timeout. */
    fun deadlineMs(pressStartedAtMs: Long): Long = pressStartedAtMs + DEBRID_WAIT_MS

    /**
     * When the wait clock should close the collection.
     *
     * Without the extension this is exactly the viewer's setting: the first
     * strong row plus [waitMs]. With it, the clock may not close before
     * [pressStartedAtMs] + [DEBRID_WAIT_MS] - a later value than the setting
     * whenever the setting is short, and the same value (never earlier) when the
     * viewer already waits longer than that. A wait setting of 20 s therefore
     * still gets its 20 s.
     */
    fun graceCloseAtMs(
        graceOpenedAtMs: Long,
        waitMs: Long,
        pressStartedAtMs: Long,
        hold: Boolean
    ): Long {
        val settingClose = graceOpenedAtMs + waitMs
        if (!hold) return settingClose
        return maxOf(settingClose, deadlineMs(pressStartedAtMs))
    }

    /**
     * The reason word for a close that came from a spent clock.
     *
     * [fastExpired] is the 1.5 s good-enough window; [heldOpen] is whether the
     * extension was what kept the clock running. A close that the extension
     * reached is named for it, so a paste cannot read a debrid timeout as the
     * viewer's own limit.
     */
    fun closeReason(clock: String, heldOpen: Boolean): String = when {
        clock == CLOCK_FAST -> CLOSE_FAST
        heldOpen || clock == CLOCK_DEBRID -> CLOSE_DEBRID
        else -> CLOSE_WAIT
    }

    /** One add-on's answer, as the report's `debridAnswered` word. */
    const val ANSWER_ROWS = "rows"
    const val ANSWER_EMPTY = "empty"
    const val ANSWER_FAILED = "failed"
    const val ANSWER_TIMEOUT = "timeout"
    const val ANSWER_NONE = "none"
    const val ANSWER_MIXED = "mixed"

    /**
     * The single word a paste reads for the debrid-capable add-ons' answers.
     *
     * [kinds] is one word per debrid-capable add-on: `rows` for a success with
     * rows, `empty` for a success with none, `failed` for an error, `timeout` for
     * one that had not answered when the collection closed. One distinct word is
     * reported as itself - `rows` is the answer that should have produced a
     * debrid pick - and any mixture is `mixed`, so nobody has to add up six
     * values to know whether the debrid add-on answered at all.
     */
    fun answeredWord(kinds: List<String>): String {
        if (kinds.isEmpty()) return ANSWER_NONE
        val distinct = kinds.toSet()
        if (distinct.size == 1) return distinct.first()
        return ANSWER_MIXED
    }
}
