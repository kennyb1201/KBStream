package com.kennyb1201.kbstream.data.reporting

/**
 * How much of a `homeRailReconcile` figure was WAITING and how much was work.
 *
 * The 2026-12-10 paste put `homeRailReconcile=7885ms` in the launch breakdown,
 * and that number is built out of three very different things: a 2.5 s settle
 * that exists so the first frame, the Home rails and the catalog warm have the
 * connection to themselves; a stand-aside that keeps the pass off the disk and
 * the CPU while a metered walk is on screen; and the handful of reads it makes.
 * Read as one figure it says the app spent eight seconds reconciling pins,
 * which is not true and - worse - points a fix at the wrong half.
 *
 * Both waits are deliberate (see [com.kennyb1201.kbstream.data.library.LibraryHomeRailReconcile]),
 * so removing them would buy a background chore its own latency with the
 * viewer's frames. What the report could not say is which of the three the
 * seconds were in, and that is the question the next paste has to answer before
 * anything is changed. This keeps that split.
 *
 * The arithmetic is pure: every figure arrives from the caller and [Pass.of]
 * only floors it, so what the line prints can be pinned without Android or a
 * clock.
 */
object RailReconcileTrace {

    /** One finished pass: what it waited for, over what, and what it did. */
    data class Pass(
        val settleMs: Long,
        val stoodAsideMs: Long,
        val totalMs: Long,
        val sources: Int,
        val pruned: Boolean,
        /** The pass never read anything: the pins were unchanged and clean. */
        val skipped: Boolean = false
    ) {
        /**
         * The pass's own reading: [totalMs] less the two waits it chose.
         *
         * Floored at zero rather than allowed to go negative. The three
         * figures are read from different points in one pass, so a total
         * measured before the last wait finished would otherwise print a pass
         * that did negative work - a number nobody should have to interpret.
         */
        val workMs: Long
            get() = (totalMs - settleMs - stoodAsideMs).coerceAtLeast(0L)
    }

    /** [Pass] with every figure floored, so a line can never read backwards. */
    fun of(
        settleMs: Long,
        stoodAsideMs: Long,
        totalMs: Long,
        sources: Int,
        pruned: Boolean,
        skipped: Boolean = false
    ): Pass = Pass(
        settleMs = settleMs.coerceAtLeast(0L),
        stoodAsideMs = stoodAsideMs.coerceAtLeast(0L),
        totalMs = totalMs.coerceAtLeast(0L),
        sources = sources.coerceAtLeast(0),
        pruned = pruned,
        skipped = skipped
    )

    /**
     * One source's read, as one line (2026-12-11, F5).
     *
     * [mode] is `hit` (an in-process answer inside the TTL), `net` (this pass
     * asked the service) or `skip` (the source did not answer, so it prunes
     * nothing). The per-source figures are what make the pass's own work budget
     * checkable instead of a single 4.8 s number nobody can act on.
     */
    fun sourceLine(source: String, ms: Long, mode: String): String =
        "reconcile src=$source ms=${ms.coerceAtLeast(0L)} cache=$mode"

    /** The last pass this process finished, which is the one a paste describes. */
    @Volatile
    private var last: Pass? = null

    /** One line per source from the last pass, in the order they were read. */
    @Volatile
    private var sourceLines: List<String> = emptyList()

    /** Keeps [pass] as the pass the report prints. */
    fun record(pass: Pass) {
        last = pass
    }

    /** Keeps one source's line; the pass replaces the set when it finishes. */
    fun recordSource(source: String, ms: Long, mode: String) {
        sourceLines = (sourceLines + sourceLine(source, ms, mode)).takeLast(MAX_SOURCES)
    }

    /** Starts a fresh pass's per-source set: the last pass is what a paste means. */
    fun beginSources() {
        sourceLines = emptyList()
    }

    /** The per-source lines, after [line] in the report. */
    fun sourceLines(): List<String> = sourceLines

    /**
     * The `railReconcile:` line, or null before any pass has finished.
     *
     * Null rather than a zeroed line: a profile with no remote list pinned does
     * no pass at all, and "total=0ms" would read as a pass that found nothing
     * to do instead of one that never ran.
     */
    fun line(): String? {
        val pass = last ?: return null
        return "railReconcile: total=${pass.totalMs}ms settle=${pass.settleMs}ms " +
            "stoodAside=${pass.stoodAsideMs}ms work=${pass.workMs}ms " +
            "sources=${pass.sources} pruned=${if (pass.pruned) "yes" else "no"}" +
            (if (pass.skipped) " skipped=clean" else "")
    }

    /** Test hook: forget the last pass. */
    fun reset() {
        last = null
        sourceLines = emptyList()
    }

    /** How many per-source lines one pass may print (the sources are named). */
    private const val MAX_SOURCES = 8
}
