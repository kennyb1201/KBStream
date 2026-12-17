package com.kennyb1201.kbstream.data.reporting

/**
 * One `cwload:` line per Continue Watching load, and what the rail did with it.
 *
 * The report (spec 2026-11-24) could not answer its own question. `homeload:`
 * joins `PerfTrace.latestByPrefix("home.")` - the LATEST value per label, not one
 * load's timeline - so a 59.7s `catalogPaint` can sit beside a 345ms `pinned`
 * from a different build, and nothing recorded when the rail's cards landed at
 * all. "Sometimes it loads fully, sometimes it takes 3 min, sometimes it never
 * loads" is three different failures - the upNext list never published, it
 * published without art, or the rail never composed - and the paste could not
 * tell them apart.
 *
 * So each record carries its OWN build id and offset: one Home entry's CW load is
 * a group of lines sharing `build=N`, and the gaps between them are the load's
 * timeline. A build with a `seed`/`publish` line and no `firstPaint` never
 * composed; a build whose `firstPaint` carries `art=0` painted cards without art;
 * a build with nothing at all never published.
 *
 * Text rather than [PerfTrace] samples:
 * these are facts about ONE load (counts, and which stage it reached), and
 * PerfTrace's latest-per-label view is exactly what mixed the builds.
 */
internal object CwLoadTrace {

    /** Lines kept. A few entries, not a session's worth: the last entry is the report. */
    private const val MAX_LINES = 24

    /**
     * A span between two lines of one build that is worth naming (audit
     * 2026-12-10).
     *
     * The 0.9.753 paste published at `t=+45s` and again at `t=+75s`, and the
     * question it could not answer was where the first 45 seconds went: every
     * line carried its own offset, so the answer was a subtraction across two
     * lines that a reader has to find and pair up - and on this device the
     * rail's paint and the ViewModel's publishes arrive on different threads, so
     * the pair is not always the adjacent pair.
     *
     * Five seconds is the threshold: the load's own deadline is 8s, and a gap
     * below a second is a normal hand-off, not a stall.
     */
    private const val GAP_MS = 5_000L

    private val lines = ArrayDeque<String>()

    private val seen = java.util.concurrent.atomic.AtomicLong(0L)
    private val changed = java.util.concurrent.atomic.AtomicLong(0L)
    private val held = java.util.concurrent.atomic.AtomicLong(0L)
    private val heldMs = java.util.concurrent.atomic.AtomicLong(0L)

    fun noteSeen() {
        seen.incrementAndGet()
    }

    fun noteChanged() {
        changed.incrementAndGet()
    }

    fun noteHeld(ms: Long) {
        held.incrementAndGet()
        heldMs.addAndGet(ms)
    }

    /** `skipped=<n> held=<n> heldMs=<n>` for the paste's merge-gate line. */
    fun countersLine(): String {
        val skipped = (seen.get() - changed.get()).coerceAtLeast(0L)
        return "skipped=$skipped held=${held.get()} heldMs=${heldMs.get()}"
    }

    internal fun resetCounters() {
        seen.set(0L)
        changed.set(0L)
        held.set(0L)
        heldMs.set(0L)
    }

    /** The build and offset of the line added last, for [GAP_MS]. */
    private var lastBuildId = 0L
    private var lastAtMs = 0L

    /**
     * Records [what] for the load [buildId], [atMs] after that load started.
     *
     * Safe from any thread: the rail reports its first paint from the composition
     * and the ViewModel reports the publishes from its own coroutine.
     *
     * A line more than [GAP_MS] after the previous line of the SAME build is
     * marked with that span, so the paste names the stall instead of leaving it
     * to be subtracted out. A first line, a new build, or a clock that went
     * backwards carries no mark: the span is then not this build's waiting.
     */
    fun note(buildId: Long, atMs: Long, what: String) {
        synchronized(lines) {
            val gap = if (buildId == lastBuildId) atMs - lastAtMs else 0L
            val mark = if (gap >= GAP_MS) " (gap +${gap}ms)" else ""
            lines.addLast("build=$buildId t=+${atMs}ms $what$mark")
            lastBuildId = buildId
            lastAtMs = atMs
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
    }

    /** The recorded loads, oldest first. */
    fun lines(): List<String> = synchronized(lines) { lines.toList() }

    //
    // `cw.skip` (spec 2026-12-11, CW unmark F5).
    //
    // The 22:43 paste from the unmark report carried NO line about the show that
    // was missing: no `cw.filter`, no `cwload` stage, nothing. Four mechanisms - a
    // local history row, a tracker leg still tallying the cleared episodes, a
    // suppression mark, or a wrong episode total - were indistinguishable from a
    // paste, and only logcat could have told them apart. One line per show kept
    // out of the rail names which one it was: ids and counts only.
    //
    // Kept beside the load lines but emitted with their own prefix, so a reader
    // scanning for "why is this show not here" does not have to know the load's
    // build ids.

    private val skips = ArrayDeque<String>()

    /**
     * `show=<id> furthest=<SxE> watched=<n> aired=<n> reason=<why>`, one per show
     * the admission pass kept out of the rail.
     *
     * Safe from any thread, and capped like the load lines: the newest reasons
     * are the ones a paste is read for.
     */
    fun noteSkip(what: String) {
        synchronized(skips) {
            // Deduped (2026-12-13, F4 of the unmark spec): the same show is
            // held by the same gate on every load, so a fresh card load
            // repeated one line until the 24-entry ring held nothing but that
            // line - and the ONE show a viewer reports missing had been pushed
            // out by its own repeats. A repeat now moves the existing line to
            // the end instead of adding a second copy, so the block keeps as
            // many DISTINCT reasons as the ring can hold and the newest is
            // still last.
            skips.remove(what)
            skips.addLast(what)
            while (skips.size > MAX_LINES) skips.removeFirst()
        }
    }

    /** The recorded skips, oldest first. */
    fun skipLines(): List<String> = synchronized(skips) { skips.toList() }

    /** Test hook: the buffer is process-wide. */
    @Synchronized
    internal fun resetSkips() {
        skips.clear()
    }
}
