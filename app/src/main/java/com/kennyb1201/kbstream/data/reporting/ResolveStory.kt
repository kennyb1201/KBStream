package com.kennyb1201.kbstream.data.reporting

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * One resolve, stage by stage, as the diagnostics report prints it (spec F7).
 *
 * The complaint behind this line is "loading is slow" and the report could not
 * say WHERE: a cold play was five serial calls (cached check, the whole account,
 * the file list, a create, the link) and a repeat play was two, and both read as
 * "resolve took 4 s". Here every stage names its own answer - the cached check
 * from the memo or the network, the account from the memo/snapshot/list/create,
 * the file list from the memo or the network, and how many `requestdl` attempts
 * it took - so the next paste says which one to shorten.
 *
 * [slowStage] names the stage that owns a resolve over [SLOW_MS]: the spec's
 * ~3 s budget, after which a play is felt rather than served. Nothing here ever
 * carries a hash, a link, a torrent id or the key - the stages and the outcome
 * are the whole payload.
 *
 * Mutable because it is filled as the resolve goes: a stage that throws still
 * contributes everything it got through, which is exactly the resolve worth
 * reporting.
 */
internal data class ResolveStory(
    /** `memo` or `net`: where the cached answer came from. */
    var cached: String = "-",
    /** `memo`, `snapshot`, `mylist`, `create`, or `-` when never reached. */
    var account: String = "-",
    /** `memo` or `net`: whether the file list cost a request. */
    var files: String = "-",
    /** How many `requestdl` attempts were spent (0 = never reached). */
    var dlAttempts: Int = 0,
    var cachedMs: Long = 0L,
    var accountMs: Long = 0L,
    /** The file-list half of the account stage (spec 2026-12-11, F4). */
    var filesMs: Long = 0L,
    var dlMs: Long = 0L,
    /** The whole resolve, as the viewer waited it. */
    var totalMs: Long = 0L,
    /**
     * `played`, `not-cached`, `uncached-unknown`, `not-in-account`, `no-file`,
     * or `failed:<reason>` with the reason the resolver itself composed.
     */
    var outcome: String = "failed:unknown",
    /**
     * Whether this resolve reused a pre-mint (spec round 2, F1/F4): `hit` when
     * the walk joined one (or its minted link), `miss` when the pre-mint ran and
     * produced no link, `none` when no pre-mint was involved.
     */
    var premint: String = "none",
    /**
     * Whether this resolve was one leg of a two-row race (spec round 2, F2/F4):
     * `won`, `lost`, or `none` for a resolve that was not raced.
     */
    var race: String = "none",
    /**
     * The persisted resolve memo, named for the paste (spec round 3, F1): `hit`
     * when the account answer came from it, `miss` when it had nothing usable
     * for this hash, `-` when this resolve never looked (a cloud file).
     *
     * `account=memo` already said a hit had happened; what it could not say is
     * how old the remembered answer was, and that is the number that decides
     * whether the seven-day window is the right length.
     */
    var memo: String = "-",
    /** The age of the memo entry a [memo] hit used, in hours. */
    var memoAgeHours: Long = 0L,
    /**
     * Which file the pick chose (spec F4): `match`, `equivalent`, `hint`,
     * `index`, `single`, `movie`, or `none` on a pack that has no matching
     * file. Null for paths that never pick (cloud files), so their line stays
     * exactly as it was.
     */
    var pick: String? = null,
    /** How many hash-only `mylist` pages the account lookup read. */
    var mylistPages: Int = 0,
    /** Total time spent in the hash-only account lookup. */
    var mylistMs: Long = 0L,
    /** Time spent per `mylist` page, in read order (counts only, no ids). */
    var mylistPageMs: List<Long> = emptyList()
) {

    /**
     * The stage to blame for a slow resolve, or null when it was fast.
     *
     * Measured against the stages' own time, not the wall clock around them: a
     * call that waited in a queue is not a call that spent the time.
     */
    fun slowStage(): String? {
        if (totalMs <= SLOW_MS) return null
        return listOf(
            "cached" to cachedMs,
            "account" to accountMs,
            "dl" to dlMs
        ).maxByOrNull { it.second }?.first
    }

    /**
     * `resolve cached=… account=… files=… dl=… total=…ms outcome=…` and, past
     * the budget, ` slow=<stage>`.
     *
     * The report prefixes its own `torbox: `, so the line stays prefix-free and
     * a paste reads as `torbox: resolve cached=memo account=memo …`.
     */
    fun line(): String {
        recordOutcome(outcome)
        val text = "resolve cached=$cached account=$account files=$files " +
            "dl=$dlAttempts total=${totalMs}ms outcome=$outcome premint=$premint" +
            // Only a raced resolve carries the word, so every line that existed
            // before this round reads exactly as it did.
            (if (race == "none") "" else " race=$race") +
            // Counts and ages only, never a hash or an id. A resolve that never
            // consulted the memo says nothing, so the cloud path's line is
            // unchanged.
            when (memo) {
                "hit" -> " memo=hit age=${memoAgeHours}h"
                "miss" -> " memo=miss"
                else -> ""
            } +
            (pick?.let { " pick=$it" } ?: "") +
            // Press-hang diagnostics: a slow account lookup names how many
            // hash-only pages it read and how long each page took, so the next
            // paste does not have to guess where a minute went.
            (if (mylistPages > 0) {
                " mylist_pages=$mylistPages mylist_ms=$mylistMs " +
                    "mylist_page_ms=${mylistPageMs.joinToString(",")}"
            } else {
                ""
            })
        val slow = slowStage() ?: return text
        // The stage times only when the resolve was felt (spec 2026-12-11, F4):
        // a fast line stays exactly the line it always was, and a slow one says
        // which stage to shorten without a second paste.
        return "$text slow=$slow cachedMs=$cachedMs accountMs=$accountMs " +
            "filesMs=$filesMs dlMs=$dlMs"
    }

    internal companion object {
        /** The budget the spec names: a resolve past this is felt. */
        const val SLOW_MS = 3_000L

        /** Batch E (2027-01-01): process-wide outcome counts for COPY DIAGNOSTICS. */
        private val countsByOutcome = ConcurrentHashMap<String, AtomicLong>()

        fun recordOutcome(outcome: String) {
            val key = outcome.trim().ifBlank { "failed:unknown" }
            countsByOutcome.getOrPut(key) { AtomicLong() }.incrementAndGet()
        }

        fun outcomeCounts(): Map<String, Long> =
            countsByOutcome.entries
                .sortedBy { it.key }
                .associate { it.key to it.value.get() }

        /** `played=2 not-cached=1 failed:...=1`, for the diagnostics paste. */
        fun outcomeCountsLine(): String =
            outcomeCounts().entries.joinToString(" ") { "${it.key}=${it.value}" }
                .ifBlank { "none" }

        fun resetOutcomeCounts() {
            countsByOutcome.clear()
        }
    }
}
