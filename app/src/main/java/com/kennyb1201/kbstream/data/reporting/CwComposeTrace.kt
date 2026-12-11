package com.kennyb1201.kbstream.data.reporting

/**
 * The Continue Watching rail's position and churn lines (spec 2026-12-11, F1 and
 * F3): when a publish landed, where the rail sat when it composed and painted,
 * what each tracker feed brought, and the build's season/net verdict.
 *
 * Kept apart from [CwLoadTrace] on purpose. That trace is the load's TIMELINE
 * (seed, publishes, the local walk's summary) and is printed as `cwload:` lines;
 * these are the facts the 6898 paste was missing, and they print under their own
 * `cwCompose:` / `cwFeed:` / `cwSeason:` names so a reader can grep one kind
 * without reading the other. Both carry the build id and the offset, so the two
 * still line up in one paste.
 *
 * Bounded like every other trace here: the last build's lines are the report.
 */
internal object CwComposeTrace {

    /** Enough for one build's publishes, arrivals and two paints. */
    private const val MAX_LINES = 40

    private val lines = ArrayDeque<String>()

    /** Records [what] for the load [buildId], [atMs] after that load started. */
    fun note(buildId: Long, atMs: Long, what: String) {
        synchronized(lines) {
            lines.addLast("build=$buildId t=+${atMs}ms $what")
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
    }

    /** The recorded lines, oldest first. */
    fun lines(): List<String> = synchronized(lines) { lines.toList() }

    /** Tests only: a fresh process. */
    fun reset() {
        synchronized(lines) { lines.clear() }
    }
}
