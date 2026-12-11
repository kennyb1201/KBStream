package com.kennyb1201.kbstream.data.reporting

/**
 * Why a press-of-Play collection closed, kept for the diagnostics report (spec
 * F6).
 *
 * The complaint is "loading is slow with autoplay": the collection used to wait
 * the viewer's whole Auto-play Wait after the first STRONG answer, and nothing in
 * a paste said whether the press waited that out or closed on a good source. One
 * line per press - `autoplay.start reason=… waited=…ms addons=…/… cachedChecked=…
 * fastHead=… debridOutstanding=… pick=…` - answers it, and the reason is the
 * whole point: `fast-good` is the new short grace, `wait-expired` is the setting
 * being spent, `all-answered` is every add-on having said something.
 *
 * `fastHead=` names the class of row that opened the short window (spec F3):
 * `debrid`, `http`, `hash`, or `none`. `debridOutstanding=` is how many
 * debrid-capable add-ons were still unanswered at close. Together they separate
 * "closed fast on HTTP with AIOStreams still out" (the bug; must not appear
 * again) from "waited for debrid, then closed" and from "no debrid add-on to
 * wait for, so an HTTP fast start was allowed".
 *
 * A short ring rather than one value: a session may press Play several times
 * before the viewer reaches for the report, and the press that felt slow is
 * rarely the last one. Nothing but counts, a reason word and `res/lang/kind`
 * goes in here - never a URL, a hash or a title.
 */
internal object AutoplayGraceTrace {

    private const val MAX_LINES = 4

    private val lock = Any()

    @Volatile
    private var lines: List<String> = emptyList()

    /** Appends one line, dropping the oldest past [MAX_LINES]. */
    fun note(line: String) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return
        synchronized(lock) { lines = (lines + trimmed).takeLast(MAX_LINES) }
    }

    /** The recent lines, oldest first. Empty until a press has been made. */
    fun lines(): List<String> = lines

    /** Clears the ring (tests). */
    fun reset() {
        synchronized(lock) { lines = emptyList() }
    }
}
