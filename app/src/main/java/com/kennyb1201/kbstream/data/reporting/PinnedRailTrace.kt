package com.kennyb1201.kbstream.data.reporting

import java.util.concurrent.ConcurrentHashMap

/**
 * What every pinned Library rail did on the last Home load (spec 2026-12-10,
 * F6), plus the two events that can take a pin away.
 *
 * The 6880 paste could not answer the one question the report was taken for:
 * the pins, the rails and the arrangement are three different things, and the
 * paste named none of them. `bingecat: connected=yes mapped=…` says the account
 * is healthy while Home draws no rail; `listRows=0` was ambiguous because the
 * leg meter only counted a network walk. A reader had to guess between "the pin
 * is gone", "the row answer was empty", "the arrangement hides it" and "it
 * loaded and was never published".
 *
 * So this keeps one line per pin with its OUTCOME, and a summary line. Words and
 * numbers only: no token, no signed URL. A list's name and ref are already
 * visible in the Library, so they stay - they are what tells two rails apart.
 *
 * The reconcile and sync lines are persisted by the store that owns them (see
 * [com.kennyb1201.kbstream.data.library.PinnedRailStateStore]) because the
 * damage they describe survives the process. The loader lines here are the last
 * Home load of THIS process, and a paste is taken from Settings right after a
 * Home visit, which is exactly when those are the right ones.
 */
object PinnedRailTrace {

    /** The loader's words, so the paste and the code cannot drift. */
    const val OUTCOME_LOADING = "loading"
    const val OUTCOME_LOADED = "loaded"
    const val OUTCOME_HELD = "held"
    const val OUTCOME_EMPTY = "empty"
    const val OUTCOME_FILTERED_EMPTY = "filteredEmpty"
    const val OUTCOME_UNREADABLE = "unreadable"
    const val OUTCOME_HIDDEN = "hidden"

    /** Why a rail could not be drawn, when that has its own word. */
    const val REASON_NULL_ROWS = "nullRows"
    const val REASON_EMPTY = "empty"
    const val REASON_NO_IDS = "noIds"
    const val REASON_KIDS = "kids"
    const val REASON_DIGITAL = "digital"
    const val REASON_NOT_READY = "notReady"

    /**
     * One pin's outcome, as one diagnostic line.
     *
     * [rows] is what the rail draws (held cards count), [heldAgeMs] how old the
     * held rows are, and [listRows] the outcome of the row read this load -
     * `cache`, `network`, `backoff`, `notReady`, `truncated` or `none` when the
     * loader never asked.
     */
    data class PinOutcome(
        val source: String,
        val name: String,
        val id: String,
        val outcome: String,
        val rows: Int = 0,
        val heldAgeMs: Long = 0L,
        val listRows: String = "none",
        val hidden: Boolean = false,
        val arrangement: String = "placed",
        val reason: String? = null,
        val storedRows: Int = 0
    ) {
        fun line(): String {
            val text = name.replace('"', '\'').replace('\n', ' ')
            val base = "pinned-rail: source=$source name=\"$text\" id=$id " +
                "outcome=$outcome rows=$rows heldAgeMs=$heldAgeMs " +
                "listRows=$listRows hidden=$hidden arrangement=$arrangement"
            val extra = mutableListOf<String>()
            if (reason != null) extra += "reason=$reason"
            if (storedRows > 0) extra += "storedRows=$storedRows"
            return if (extra.isEmpty()) base else base + " " + extra.joinToString(" ")
        }
    }

    private const val MAX_PINS = 16

    private val lock = Any()

    @Volatile
    private var summaryLine: String? = null

    @Volatile
    private var pinLines: List<String> = emptyList()

    /**
     * Per-ref outcome of the last BingeCat row read this process.
     *
     * Bounded: a device with many pinned lists asks for a handful of refs per
     * process, and a stale entry only ever mislabels a diagnostic line.
     */
    private val rowOutcomes = ConcurrentHashMap<String, String>()

    /** Keeps what one Home load produced. */
    fun record(profile: String?, pins: List<PinOutcome>, prunedLast: Int) {
        val list = pins.take(MAX_PINS)
        summaryLine = "pinned-rails: profile=${profile ?: "none"} pins=${pins.size} " +
            "bingecat=${pins.count { it.source == "BINGECAT_LIST" }} " +
            "loaded=${pins.count { it.outcome == OUTCOME_LOADED }} " +
            "held=${pins.count { it.outcome == OUTCOME_HELD }} " +
            "hidden=${pins.count { it.outcome == OUTCOME_HIDDEN }} " +
            "unreadable=${pins.count { it.outcome == OUTCOME_UNREADABLE }} " +
            "empty=${pins.count { it.outcome == OUTCOME_EMPTY || it.outcome == OUTCOME_FILTERED_EMPTY }} " +
            "prunedLast=$prunedLast"
        synchronized(lock) { pinLines = list.map { it.line() } }
    }

    /** The summary first, then one line per pin. Empty until a load recorded one. */
    fun lines(): List<String> {
        val summary = summaryLine ?: return emptyList()
        return listOf(summary) + pinLines
    }

    /** The outcome of the last row read for [ref], or `none` when it was never asked. */
    fun rowsOutcome(ref: String): String = rowOutcomes[ref] ?: "none"

    /** Records one row read's outcome for the pinned rail's line. */
    fun noteRows(ref: String, outcome: String) {
        if (ref.isBlank()) return
        if (rowOutcomes.size > 64) rowOutcomes.clear()
        rowOutcomes[ref] = outcome
    }

    /** Test hook: forget the last load and the row outcomes. */
    fun reset() {
        summaryLine = null
        synchronized(lock) { pinLines = emptyList() }
        rowOutcomes.clear()
    }
}
