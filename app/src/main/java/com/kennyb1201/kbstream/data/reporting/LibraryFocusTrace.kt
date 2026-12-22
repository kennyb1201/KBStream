package com.kennyb1201.kbstream.data.reporting

/**
 * Library focus landing outcomes, for the in-app Diagnostics report.
 *
 * The Dec 19 strip fix made every strip press explicit, but a press below the
 * strip could still fail silently: the landing asked a stale requester, got a
 * single false, and left focus on the sort chip with no line saying why. This
 * keeps the last [MAX_LINES] outcomes, one per press, written when the landing
 * settles (never per retry).
 *
 * Shape:
 * `library-focus: event=<e> filter=<F> sort=<S> items=<n> target=<t>
 * index=<i> attempts=<n> via=<explicit|geometry|stay> observed=<o>
 * result=<landed|failed|stay>[ reason=<r>]`
 *
 * Keys and ids only - no titles. Bounded on purpose: Diagnostics is a paste,
 * not a log file.
 */
object LibraryFocusTrace {

    /** Outcomes kept; enough for a full walk across every filter plus returns. */
    const val MAX_LINES = 8

    private val outcomes = ArrayDeque<String>(MAX_LINES)

    /** Files one settled landing outcome, dropping the oldest past the bound. */
    @Synchronized
    fun record(line: String) {
        outcomes.addLast(line)
        while (outcomes.size > MAX_LINES) {
            outcomes.removeFirst()
        }
    }

    /** The kept outcomes, oldest first. Empty until the first press settles. */
    @Synchronized
    fun lines(): List<String> = outcomes.toList()

    /** Clears the block (tests and a profile switch). */
    @Synchronized
    fun reset() {
        outcomes.clear()
    }
}

/**
 * One `library-focus:` line. [reason] is required for a stay or a failure and
 * omitted for a landed outcome.
 */
internal fun libraryFocusLine(
    event: String,
    filter: String,
    sort: String,
    items: Int,
    target: String,
    index: Int?,
    attempts: Int,
    via: String,
    observed: String,
    result: String,
    reason: String? = null
): String {
    val line = buildString {
        append("library-focus: event=")
        append(event)
        append(" filter=")
        append(filter)
        append(" sort=")
        append(sort)
        append(" items=")
        append(items)
        append(" target=")
        append(target)
        append(" index=")
        append(index?.toString() ?: "none")
        append(" attempts=")
        append(attempts)
        append(" via=")
        append(via)
        append(" observed=")
        append(observed)
        append(" result=")
        append(result)
    }
    return if (reason == null) line else "$line reason=$reason"
}
