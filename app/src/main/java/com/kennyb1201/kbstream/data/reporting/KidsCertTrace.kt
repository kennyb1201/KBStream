package com.kennyb1201.kbstream.data.reporting

/**
 * The kids gate's certification decisions, for the COPY DIAGNOSTICS paste
 * (spec 2026-11-30, F3).
 *
 * Nothing in the filter chain (`kidsFilter`, `kidsFilterMetas`, `kidsAllowed`,
 * `usCertification`) logged what rating it read, which is why the last poison -
 * South Park's `TV-Y` sailing under a strict PG ceiling - could only be
 * explained by opening its Detail screen and reading the certification by eye.
 * A paste now carries one line per title the gate decided, naming the rating
 * and whether it came from TMDB's US entry or (the case worth catching) a
 * foreign one the gate is no longer allowed to use.
 *
 * Same posture as the other session traces: ids and ratings only, no names.
 * A ring, not a log: the latest pass is what a capture needs, and a long page
 * would otherwise bury it.
 */
object KidsCertTrace {

    /** One rail's worth of titles; a longer rail keeps the newest. */
    const val MAX_ENTRIES = 24

    private val entries = ArrayDeque<String>(MAX_ENTRIES)

    /** Appends one decision, dropping the oldest past [MAX_ENTRIES]. */
    @Synchronized
    fun record(line: String) {
        if (entries.size >= MAX_ENTRIES) entries.removeFirst()
        entries.addLast(line)
    }

    /** Newest decisions in the order the gate made them. Empty until it runs. */
    @Synchronized
    fun lines(): List<String> = entries.toList()
}

/**
 * One `kids.cert:` line: what the gate read for a title, where it came from,
 * and - when the US entry is missing - the foreign rating the DISPLAY will show
 * in its place.
 *
 * `gate=-` is the unknown that [com.kennyb1201.kbstream.data.sync.KidsMode.allowed]
 * then decides on; `fallback=` is present only when the display has something
 * to show that the gate refused to use.
 */
internal fun kidsCertGateLine(
    id: String,
    mediaType: String,
    gate: String?,
    display: String?
): String = buildString {
    append("kids.cert: id=").append(id)
    append(" type=").append(mediaType)
    append(" gate=").append(gate?.takeIf { it.isNotBlank() } ?: "-")
    append(" source=").append(if (gate.isNullOrBlank()) "missing" else "us")
    val shown = display?.takeIf { it.isNotBlank() }
    if (gate.isNullOrBlank() && shown != null) append(" fallback=").append(shown)
}
