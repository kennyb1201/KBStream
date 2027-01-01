package com.kennyb1201.kbstream.data.iptv

import android.os.SystemClock
import com.kennyb1201.kbstream.data.reporting.GuideTrace
import com.kennyb1201.kbstream.data.reporting.PerfTrace

/**
 * How long the guide takes to put its first programs on screen (spec 2026-11-15,
 * guide grid entry F1).
 *
 * There was no such measurement anywhere in the tree - not a `guide.*` label,
 * not a count - so "the guide is slow to open" could not be answered at all. The
 * grid sits on a 102-120 MB EPG database with 15,000+ channels and tens of
 * thousands of programs in the window, and the spec is right that the size
 * decides nothing: a database that answers in milliseconds is not a cost. This
 * times the thing the viewer waits for, and prints what the entry actually did.
 *
 * What it records, and why each part is there:
 *
 *  - `guide.entry` = screen composed → the first window answer that carries
 *    programs. Not the first ANSWER: a channel with no EPG in this window
 *    answers empty, and counting that would report a fast entry for a grid that
 *    is still blank.
 *  - the counts it built (channels asked for, programs returned) - a fast entry
 *    over two rows and a slow one over thirty are different facts.
 *  - `scope=window` - the entry query is scoped to the six-hour span it draws
 *    (`getProgramsForChannelsInWindow`), not the whole database. Recorded so the
 *    next paste cannot be read as "it loads everything" by assumption.
 *  - `match=entry-cached` - the guide match DOES run on entry, over the batch,
 *    but from the cached match table first (see IptvRepository's
 *    loadGuideGridWindow: loadCachedMatches, then resolveMatchesMulti for the
 *    rest). Which of the two a slow entry spent its time in is the difference
 *    between moving the match to import time and leaving it alone.
 *
 * The figure also goes into [PerfTrace] under the same label, and into
 * [GuideTrace] as a line, so it travels in the guide section of COPY
 * DIAGNOSTICS even though [GuideTrace] is a sixteen-line ring and [PerfTrace] a
 * four-hundred-sample one.
 *
 * One entry is measured once. An entry that never draws a program (no EPG in
 * this window) records nothing rather than a made-up zero, which is why the
 * report stays silent on a guide with no data at all.
 */
internal object GuideEntryTrace {

    private val lock = Any()

    /** When the guide screen was composed, or 0 when no entry is open. */
    private var entryAtMs = 0L

    /** Guards the one-shot record: later window answers belong to a scroll. */
    private var reported = false

    /**
     * The names this entry has already stamped, so each of them writes once.
     * Cleared with everything else in [markEntry].
     */
    private val marks = HashSet<String>()

    /**
     * Elapsed-from-entry boundary stamps (spec 2026-12-17, F4). One currency
     * for the closed line: every stage boundary stamps when it was reached,
     * and [onFirstRows] computes `unaccounted = leg - lastBoundary`.
     */
    private val boundaries = LinkedHashMap<String, Long>()

    /**
     * The request identity of the current entry (head + the fill serving its
     * head channels). Reads carrying this id may write the entry line; scroll
     * and tail reads carry none and write nothing.
     */
    private var activeRequestId: String? = null

    /** True while an entry is open and its first rows/focus line has not closed. */
    fun isEntryInFlight(): Boolean = synchronized(lock) {
        entryAtMs > 0L && !reported
    }

    /** Attaches the entry's request identity (head -> fill survives on it). */
    fun attachRequest(id: String) {
        synchronized(lock) {
            if (entryAtMs <= 0L || reported) return
            activeRequestId = id
        }
    }

    private fun acceptsLocked(chunk: String, entryRequestId: String?): Boolean {
        if (entryAtMs <= 0L || reported) return false
        return if (entryRequestId != null) {
            entryRequestId == activeRequestId
        } else {
            chunk == CHUNK_HEAD
        }
    }

    private fun stampBoundaryLocked(name: String, atMs: Long = clockMs()) {
        if (entryAtMs <= 0L || reported) return
        if (!boundaries.containsKey(name)) {
            boundaries[name] = (atMs - entryAtMs).coerceAtLeast(0L)
        }
    }

    /**
     * D4 (2026-12-18): the boundary where resolve starts. Together with the
     * `fillResolve` completion mark and the sub-stage stamps inside resolve,
     * a leg can no longer absorb a solve silently into `unaccounted`.
     */
    fun markResolveStart(chunk: String, entryRequestId: String?) {
        synchronized(lock) {
            if (!acceptsLocked(chunk, entryRequestId)) return
            val name = if (chunk == "fill") "fillResolveStart" else "resolveStart"
            stampBoundaryLocked(name)
        }
    }

    /**
     * What the first window read spent its time in, in the order it spent it
     * (2026-12-07, the 0.9.692 paste).
     *
     * `guide.entry=20222ms` on a guide whose own numbers all look healthy -
     * query bound to 80 channels, index-backed plan, `explainMs=4` - is a number
     * with no next move: the read is four stages (load the source's channel
     * snapshot, consult the cached matches, resolve the ones that have no row,
     * then read the programs), and which of them owns twenty seconds decides
     * everything about the fix. Moving the match to import time is right for one
     * of them and useless for the other three.
     *
     * Recorded only while an entry is open and not yet reported, so a scroll's
     * window read costs two clock reads and writes nothing.
     */
    fun markStage(name: String, ms: Long, chunk: String = CHUNK_HEAD) =
        markStage(name, ms, chunk, entryRequestId = null)

    fun markStage(
        name: String,
        ms: Long,
        chunk: String,
        entryRequestId: String?
    ) {
        synchronized(lock) {
            if (!acceptsLocked(chunk, entryRequestId)) return
            val displayName = when {
                chunk == "fill" && name == "snapshot" -> "fillSnapshot"
                chunk == "fill" && name == "matchCache" -> "fillMatchCache"
                chunk == "fill" && name == "resolve" -> "fillResolve"
                chunk == "fill" && name == "query" -> "fillQuery"
                chunk == "fill" && name == "publish" -> "fillPublish"
                else -> name
            }
            if (!marks.add(displayName)) return
            val span = ms.coerceAtLeast(0L)
            stages.append(displayName).append('=').append(span).append("ms ")
            lastMark = displayName
            stampBoundaryLocked(displayName)
            if (displayName == "publish" || displayName == "fillPublish") {
                publishAtMs = clockMs()
            }
            noteSpanLocked(displayName, span)
            noteInteractivePendingLocked()
            noteStalledEntryLocked()
        }
    }

    /** F7: the one word that names which read this entry's stages came from. */
    const val CHUNK_HEAD = "head"

    /**
     * The longest finished span of this entry, so the closed line NAMES it
     * instead of leaving the reader to subtract (spec 2026-12-09, F1: "name the
     * top cost in diagnostics").
     *
     * The 11:34 paste listed `snapshot=2982ms query=2447ms` among eleven items and
     * no line said which one the entry actually waited on. The spans are the
     * stage and elapsed marks; flags carry no duration and never win.
     */
    private var topName = ""
    private var topMs = -1L

    private fun noteSpanLocked(name: String, ms: Long) {
        if (ms > topMs) {
            topMs = ms
            topName = name
        }
    }

    /**
     * A named FACT about this entry, with no duration: `warm=hit` (spec
     * 2026-12-09, F1).
     *
     * Some of what decides a slow entry is not a span of time. Whether the
     * channel snapshot was found cached after the warm built it is one: the
     * 0.9.737 paste reported `warm=399ms` (a warm that left its snapshot behind)
     * beside a 30 s entry, and a duration cannot say which of the warm's two
     * halves the entry then paid. The flag rides in the same `stages[...]` list,
     * so the line it lands on already exists.
     */
    fun markFlag(name: String, chunk: String = CHUNK_HEAD) =
        markFlag(name, chunk, entryRequestId = null)

    fun markFlag(name: String, chunk: String, entryRequestId: String?) {
        synchronized(lock) {
            if (!acceptsLocked(chunk, entryRequestId)) return
            if (!marks.add(name)) return
            stages.append(name).append(' ')
            lastMark = name
            noteInteractivePendingLocked()
            noteStalledEntryLocked()
        }
    }

    /**
     * F4: how many of the head channels the cache-only head answered. Printed
     * on the entry line so a paste separates "cold match table" (0/8) from a
     * partial match (7/8).
     */
    fun markHeadAnswered(answered: Int, total: Int) {
        synchronized(lock) {
            if (entryAtMs <= 0L || reported) return
            if (!marks.add("headAnswered")) return
            stages.append("headAnswered=").append(answered).append('/').append(total).append(' ')
            stampBoundaryLocked("headAnswered")
            lastMark = "headAnswered"
            noteInteractivePendingLocked()
            noteStalledEntryLocked()
        }
    }

    /**
     * Batch E (guide instant-load spec 2026-12-19): the persisted paint-cache
     * window was published on entry before the live reads. Rows count as
     * painted for the interactive budget, but the entry stays open so the
     * revalidation stages and headAnswered land on the same line.
     */
    fun markCachedPaint(
        channels: Int,
        programs: Int,
        entryRequestId: String? = null,
        atMs: Long = clockMs()
    ) {
        synchronized(lock) {
            if (!acceptsLocked(CHUNK_HEAD, entryRequestId)) return
            if (!marks.add("paintCache")) return
            stages.append("paintCache=cached ").append("channels=").append(channels)
                .append(" programs=").append(programs).append(' ')
            lastMark = "paintCache"
            stampBoundaryLocked("paintCache", atMs)
            if (programs > 0 && rowsPaintedAtMs <= 0L) rowsPaintedAtMs = atMs
            noteInteractiveLocked()
            noteInteractivePendingLocked()
            noteStalledEntryLocked()
        }
    }

    /**
     * F7: the first frame the viewer can actually use - head rows drawn AND
     * focus landed in the grid - once per entry.
     *
     * `first-row` alone was not the budget: a grid whose first row painted at
     * 900 ms and took focus at 4 s was still an entry the viewer waited on, and
     * the line could not say so. The two halves arrive from two places (the
     * window read and the grid's focus grab), so each records its own and the
     * second one closes the line.
     */
    fun markFocusLanded(landing: String, atMs: Long = SystemClock.elapsedRealtime()) {
        synchronized(lock) {
            if (entryAtMs <= 0L || focusLandedAtMs > 0L) return
            focusLandedAtMs = atMs
            focusLanding = landing
            focusSpanMs = (atMs - entryAtMs).coerceAtLeast(0L)
            stampBoundaryLocked("focusGrab", atMs)
            noteInteractiveLocked()
        }
        // F1.2 (spec 2026-12-17): focus is a span of its own when it lands
        // before the entry line closes (the sidebar-first path usually does).
        if (focusSpanForStage() >= 0L) {
            markStage("focus", focusSpanForStage())
        }
    }

    private fun focusSpanForStage(): Long {
        synchronized(lock) {
            if (entryAtMs <= 0L || reported) return -1L
            return focusSpanMs
        }
    }

    /** The last stage that finished, for the interactive-pending line (F7). */
    private var lastMark = ""

    private var rowsPaintedAtMs = 0L
    private var focusLandedAtMs = 0L
    private var focusLanding = "none"
    private var focusSpanMs = -1L

    /** When the head request was issued from guide intent, for the intent span. */
    private var intentAtMs = 0L

    /** When the head answer was published, for the composeRows span. */
    private var publishAtMs = 0L
    private var interactiveNoted = false
    private var interactivePendingNoted = false

    /** H5: used-heap reading when the entry opened, paired with paint-time heap. */
    private var heapAtEntryKb = 0L

    private fun usedHeapKb(): Long {
        val runtime = Runtime.getRuntime()
        return ((runtime.totalMemory() - runtime.freeMemory()) / 1024L).coerceAtLeast(0L)
    }

    /**
     * Writes `guide.entry interactive=` once, when BOTH halves are in (F7).
     *
     * Not gated on [reported]: first-row usually lands before focus does, and
     * an interactive line that had to come first would never be written at all.
     */
    private fun noteInteractiveLocked() {
        if (interactiveNoted) return
        if (rowsPaintedAtMs <= 0L || focusLandedAtMs <= 0L) return
        interactiveNoted = true
        val atMs = maxOf(rowsPaintedAtMs, focusLandedAtMs)
        val leg = (atMs - entryAtMs).coerceAtLeast(0L)
        PerfTrace.record("guide.entry.interactive", leg)
        val focusPart = if (focusSpanMs >= 0L) " focusMs=$focusSpanMs" else ""
        val heapAfterKb = usedHeapKb()
        val heapDeltaKb = heapAfterKb - heapAtEntryKb
        PerfTrace.record("guide.entry.heap_delta_kb", heapDeltaKb.coerceAtLeast(0L))
        GuideTrace.note(
            "guide.entry interactive=${leg}ms focus=$focusLanding rows=painted" +
                focusPart +
                " heapBeforeKb=$heapAtEntryKb heapAfterKb=${heapAfterKb} " +
                "heapDeltaKb=$heapDeltaKb"
        )
    }

    /**
     * F7: the interactive budget is missed well before the 8 s stall line - say
     * so at 2 s, naming the last stage that finished, so a paste taken during a
     * slow entry still has an owner.
     */
    private fun noteInteractivePendingLocked() {
        if (interactivePendingNoted || interactiveNoted) return
        val elapsed = clockMs() - entryAtMs
        if (elapsed < INTERACTIVE_ALERT_MS) return
        interactivePendingNoted = true
        GuideTrace.note(
            "guide.entry interactive-pending=${elapsed}ms " +
                "last=${lastMark.ifBlank { "none" }} " +
                "stages[${stages.toString().trim()}]"
        )
    }

    /**
     * A stage is done and the entry is still open well past the budget: say so
     * now, with the stages recorded so far (spec 2026-12-09, F1).
     *
     * [onFirstRows] is the only writer of a `guide.entry` line, and it never
     * runs for an entry that does not draw a program. The 0.9.737 paste reported
     * `guide.entry=30359ms` after a 30 s wait, but a paste taken DURING that wait
     * - or one where the viewer turned the guide off before it filled - carried
     * no guide entry evidence at all, so the stage that owns the stall could not
     * be named. This closes that: once an entry passes [STALL_AFTER_MS] with a
     * stage finished, one line records where it has reached. The stage list ends
     * at the last stage that FINISHED, which is exactly the boundary the next
     * reader needs: the stall is the stage that never got a mark after it.
     */
    private fun noteStalledEntryLocked() {
        if (stalledNoted) return
        val elapsed = clockMs() - entryAtMs
        if (elapsed < STALL_AFTER_MS) return
        stalledNoted = true
        GuideTrace.note(
            "guide.entry pending=${elapsed}ms " +
                "stages[${stages.toString().trim()}]"
        )
    }

    private val stages = StringBuilder()

    /** Guards the one stalled-entry line per entry. */
    private var stalledNoted = false

    /**
     * The clock the pended line is measured with - overridable so that branch is
     * reachable on the JVM: `markEntry(atMs)` already takes its stamp as a
     * parameter, and this is the same seam for the reading side.
     */
    internal var clockMs: () -> Long = { SystemClock.elapsedRealtime() }

    /**
     * When a still-open entry writes its pended line. The product budget is a
     * second to interactive; eight is short enough that a paste taken during a
     * bad entry still catches it, and long enough that a healthy entry never
     * writes one.
     */
    private const val STALL_AFTER_MS = 8_000L

    /**
     * The interactive budget is a second (spec 2026-12-10); its pending line is
     * written at twice that, early enough that a paste during a bad entry
     * catches it and late enough that a healthy entry never does.
     */
    private const val INTERACTIVE_ALERT_MS = 2_000L

    /**
     * "How long from the entry stamp to now", under [name], once per entry.
     *
     * Added 2026-12-07, with `compose`, `grid` and `request` in that order. The
     * 0.9.696 paste read `first-row=11175ms ... stages[request=5135ms
     * snapshot=2729ms matchCache=11ms resolve=304ms query=2914ms]` - the stages
     * now sum to the leg (11,093 of 11,175), so nothing is leaking - but the
     * 5,135 ms in `request` was a single unknown, because the entry was stamped
     * from a `LaunchedEffect`: that runs AFTER the screen has composed, so
     * everything the screen does between the end of composition and the request
     * - its effects - landed in one number, while the composition itself, where
     * the grid builds its rows, happened BEFORE the stamp and was in no stage at
     * all. That is exactly the half the lazy row build changed, so the paste
     * could not say whether the fix worked.
     *
     * The three marks bracket it, all measured from the entry stamp:
     *
     *  - `grid` - the frame the grid's own body is reached. Well under `compose`
     *    means the screen's derived lists above it own the wait.
     *  - `compose` - the end of composition, stamped by the screen's first
     *    effect. Equal to `grid` means the grid's composition owns it.
     *  - `request` - the request going out. Far past `compose` means the screen's
     *    effects own it, not its composition.
     *
     * Read by subtraction; [markStage] is a span of its own instead (the four
     * repository stages, and the guide screen's `zap`).
     */
    fun markElapsed(name: String) {
        synchronized(lock) {
            if (entryAtMs <= 0L || reported) return
            if (!marks.add(name)) return
            val now = clockMs()
            val span = (now - entryAtMs).coerceAtLeast(0L)
            stages.append(name).append('=').append(span).append("ms ")
            lastMark = name
            stampBoundaryLocked(name, now)
            noteSpanLocked(name, span)
            noteInteractivePendingLocked()
            noteStalledEntryLocked()
        }
    }

    /** Entry → the grid's body being reached (see [markElapsed]). */
    fun markGridElapsed() = markElapsed("grid")

    /**
     * Entry → the end of composition, stamped by the guide screen's first effect
     * (see [markElapsed]).
     */
    fun markComposeElapsed() = markElapsed("compose")

    /**
     * Entry → the first window request going out.
     *
     * Added with the stage split itself, because the split alone could not close
     * the entry. The 0.9.694 paste read `first-row=10986ms stages[snapshot=2960ms
     * matchCache=27ms resolve=268ms query=2458ms]` - the four stages summed to
     * 5,713 ms of 10,986, so two and a half seconds of the wait happened on
     * either side of them and nothing said which. `compose` and `grid` split
     * what is left of that gap (above).
     */
    fun markRequestElapsed() = markElapsed("request")

    /** Stamps guide intent (navigation/entry) for the F1.2 intent span. */
    fun markIntent(atMs: Long = SystemClock.elapsedRealtime()) {
        synchronized(lock) {
            if (entryAtMs <= 0L || reported) return
            if (intentAtMs <= 0L) intentAtMs = atMs
        }
    }

    /**
     * F1.2 (spec 2026-12-17): intent -> the head request going out. A span,
     * unlike the elapsed marks above; recorded once per entry on the head path.
     */
    fun markIntentElapsed() {
        synchronized(lock) {
            if (entryAtMs <= 0L || reported) return
            if (intentAtMs <= 0L) intentAtMs = entryAtMs
            if (!marks.add("intent")) return
            val now = clockMs()
            val span = (now - intentAtMs).coerceAtLeast(0L)
            stages.append("intent").append('=').append(span).append("ms ")
            lastMark = "intent"
            stampBoundaryLocked("intent", now)
            noteSpanLocked("intent", span)
            noteInteractivePendingLocked()
            noteStalledEntryLocked()
        }
    }

    /**
     * F1.2 (spec 2026-12-17): publish -> the grid's first row composed. The
     * ViewModel's `publish` stage stamps [publishAtMs]; the grid calls this
     * when its rows are first built.
     */
    fun markComposeRows(atMs: Long = clockMs()) {
        val span = synchronized(lock) {
            if (entryAtMs <= 0L || reported) return
            val start = if (publishAtMs > 0L) publishAtMs else entryAtMs
            (atMs - start).coerceAtLeast(0L)
        }
        markStage("composeRows", span)
    }

    /** Stamps the entry, once per guide open. */
    fun markEntry(atMs: Long = SystemClock.elapsedRealtime()) {
        synchronized(lock) {
            entryAtMs = atMs
            heapAtEntryKb = usedHeapKb()
            reported = false
            stalledNoted = false
            rowsPaintedAtMs = 0L
            focusLandedAtMs = 0L
            focusLanding = "none"
            interactiveNoted = false
            interactivePendingNoted = false
            lastMark = ""
            intentAtMs = atMs
            publishAtMs = 0L
            focusSpanMs = -1L
            activeRequestId = null
            boundaries.clear()
            marks.clear()
            stages.setLength(0)
            // A new entry's top cost is its own: an 18k-lineup entry must not
            // inherit the previous open's number.
            topName = ""
            topMs = -1L
        }
    }

    /**
     * Called with the first window answer that carries programs, closing the
     * entry leg. A no-op when no entry is open or it has already been measured.
     */
    fun onFirstRows(
        channels: Int,
        programs: Int,
        atMs: Long = SystemClock.elapsedRealtime(),
        chunk: String? = null,
        entryRequestId: String? = null
    ) {
        if (programs <= 0) return
        synchronized(lock) {
            if (entryAtMs <= 0L || reported) return
            // D4: an explicit foreign entry identity cannot close this entry.
            if (
                entryRequestId != null &&
                activeRequestId != null &&
                entryRequestId != activeRequestId
            ) {
                return
            }
            if (rowsPaintedAtMs <= 0L) rowsPaintedAtMs = atMs
            noteInteractiveLocked()
        }
        val leg = synchronized(lock) {
            val startedAt = entryAtMs
            if (startedAt <= 0L || reported) return
            if (
                entryRequestId != null &&
                activeRequestId != null &&
                entryRequestId != activeRequestId
            ) {
                return
            }
            reported = true
            (atMs - startedAt).coerceAtLeast(0L)
        }
        val closedBy = when {
            entryRequestId != null && activeRequestId != entryRequestId -> "grid"
            entryRequestId == null && chunk == null -> "head"
            entryRequestId == null -> "grid"
            chunk == "head" || chunk == "fill" -> chunk
            else -> "grid"
        }
        val (stageText, topText, boundaryText, unaccounted) = synchronized(lock) {
            val text = stages.toString().trim().also { stages.setLength(0) }
            val top = if (topMs < 0L) "" else " top=$topName=${topMs}ms"
            val bounds = boundaries.entries.joinToString(" ") { (name, elapsed) ->
                "$name@t=${elapsed}ms"
            }
            val lastBoundary = boundaries.values.maxOrNull() ?: 0L
            val gap = (leg - lastBoundary).coerceAtLeast(0L)
            Quad(text, top, bounds, gap)
        }
        PerfTrace.record("guide.entry", leg)
        GuideTrace.note(
            "guide.entry first-row=${leg}ms channels=$channels programs=$programs " +
                "scope=window match=entry-cached closedBy=$closedBy" +
                (if (stageText.isEmpty()) "" else " stages[$stageText]") +
                (if (boundaryText.isEmpty()) "" else " accounts[$boundaryText]") +
                " unaccounted=${unaccounted}ms" +
                topText
        )
    }

    private data class Quad(
        val stageText: String,
        val topText: String,
        val boundaryText: String,
        val unaccounted: Long
    )
}
