package com.kennyb1201.kbstream.data.sports

import android.util.Log

/**
 * The tier-1 ledger: what the sports hub's guide lookup actually saw, for the
 * LAST matching pass only.
 *
 * Why it exists (Kenny, 2026-10-29): Lightning vs Jets, and the hub listed
 * three ESPN+ feeds while the working TSN feed - a guide row titled "NHL Hockey
 * - Winnipeg Jets at Tampa Bay Lightning", which grades STRONG - was not in the
 * list at all. Every gate between the search and the card drops such a row
 * SILENTLY: a row whose channel is not in the guide index vanishes, a row whose
 * channel is not in the playlist map vanishes, and a row that names only one
 * side is filtered by the grade. Nothing recorded which gate fired, so the
 * field case could not be narrowed from code - only guessed at, and the first
 * guess (a weak-name theory) was refuted by the guide row itself.
 *
 * So this is a TRACE, not a rule: it is built during a pass, holds the last
 * pass only, and never changes a match. A capture during the next miss names
 * the gate (search-empty, GUIDE_INDEX, CHANNEL_BY_ID, or NONE_GRADE) instead of
 * costing another round of theories.
 *
 * Bounded on purpose: a pass over a sixteen-league slate asks hundreds of
 * questions and matches a hundred cards, and a diagnostics block has to stay
 * something a person can read. The counters are exact; the per-line detail is
 * capped ([MAX_LINES] matchups, games, events and unasked entries, newest first,
 * [MAX_DROPS] drops each).
 */
internal class SportsTier1Ledger {

    private val matchups = ArrayList<Tier1Matchup>(MAX_LINES * 2)
    // A provider, not the finished entry: traceTier1 walks every guide row for
    // one game, and the hub used to run it for every card on every pass just to
    // build a diagnostics block most passes never read. The lambda runs once,
    // only when render() is asked for the block.
    private val games = ArrayList<() -> Tier1Game>(MAX_LINES * 2)
    // Tournament cards, in their OWN list (audit finding 18, 2026-12-01). A golf
    // or F1 card used to leave no line at all, so a card reading "not in your
    // playlist" while Golf Channel carried it had nothing to explain it - the
    // exact capture the ledger exists for. Separate from [games] so `games=`
    // stays a game count: a capture's totals must not move because tournaments
    // started being traced.
    private val events = ArrayList<() -> Tier1Game>(MAX_LINES * 2)
    // Matchups the pass never asked the guide about, and why. Recorded on the
    // early returns (too few terms, the lookup ceiling) which used to be silent -
    // a pass that hit MAX_EPG_LOOKUPS read exactly like a slate the guide had no
    // rows for. Their own list, so they cannot evict the asked matchups from the
    // capped window: the ceiling is reached at the tail of the pass, so the
    // unasked ARE the tail.
    private val unasked = ArrayList<Tier1NotAsked>(MAX_LINES * 2)

    /** One matchup was asked. [rows] is what the search answered, [kept] what survived the guide gate. */
    fun matchup(
        label: String,
        terms: List<String>,
        rows: Int,
        kept: Int,
        fallback: Boolean,
        drops: List<Tier1Drop>,
    ) {
        val entry = Tier1Matchup(label, terms, rows, kept, fallback, drops)
        matchups += entry
        drops.forEach(::logDrop)
    }

    /** One card was matched. [trace] is the matcher's own read - see [SportsChannelMatcher.traceTier1]. */
    fun game(label: String, trace: Tier1GameTrace) = game(label) { trace }

    /**
     * One card was matched, read lazily. The hub passes the matcher's trace as
     * a provider so a normal pass does not pay for diagnostics it will not show.
     */
    fun game(label: String, trace: () -> Tier1GameTrace) {
        games += {
            val read = trace()
            Tier1Game(
                label = label,
                strong = read.strong,
                weak = read.weak,
                near = read.near,
                listed = read.listed,
                drops = read.drops,
                broadcasts = read.broadcasts,
                lost = read.lost,
            )
        }
    }

    /**
     * One tournament card was matched. The [Tier1GameTrace] shape is the mine as
     * a game's - it grades rows, names listed feeds and displaced ones - so the
     * line reads the same way with a different kind prefix.
     */
    fun event(label: String, trace: Tier1GameTrace) = event(label) { trace }

    /** The lazy form of [event], for the reason [game]'s is lazy. */
    fun event(label: String, trace: () -> Tier1GameTrace) {
        events += {
            val read = trace()
            Tier1Game(
                label = label,
                strong = read.strong,
                weak = read.weak,
                near = read.near,
                listed = read.listed,
                drops = read.drops,
                broadcasts = read.broadcasts,
                lost = read.lost,
            )
        }
    }

    /**
     * A matchup the pass never asked the guide about, and why: [TIER1_UNASKED_TERMS]
     * (fewer than two team terms, or no event words) or [TIER1_UNASKED_CEILING]
     * (`MAX_EPG_LOOKUPS` reached). Recorded before any search, so it carries no
     * rows and costs nothing.
     */
    fun notAsked(label: String, reason: String) {
        unasked += Tier1NotAsked(label, reason)
    }

    /**
     * The `sports tier1:` block for COPY DIAGNOSTICS.
     *
     * The header line is exact totals for the whole pass; the detail lines are
     * the LAST [MAX_LINES] entries of each kind, newest first, so the tail of a
     * big pass - where the game the viewer reported usually sits - is what
     * survives the cap.
     */
    fun render(): String {
        // Materialize once: the header totals and the detail tail must read the
        // same lazy answers, and a provider is allowed to be expensive.
        val resolvedGames = games.map { it() }
        val resolvedEvents = events.map { it() }
        return buildString {
        append("sports tier1: matchups=").append(matchups.size)
        append(" games=").append(resolvedGames.size)
        append(" events=").append(resolvedEvents.size)
        append(" unasked=").append(unasked.size)
        append(" rows=").append(matchups.sumOf { it.rows })
        append(" kept=").append(matchups.sumOf { it.kept })
        append(" dropped=").append(
            matchups.sumOf { it.drops.size } +
                resolvedGames.sumOf { it.drops.size } +
                resolvedEvents.sumOf { it.drops.size }
        )
        append(" fallback=").append(matchups.count { it.fallback })
        matchups.takeLast(MAX_LINES).reversed().forEach { matchup ->
            appendLine()
            append("  · matchup ").append(matchup.label)
            append(" terms=").append(matchup.terms.joinToString("|"))
            append(" rows=").append(matchup.rows)
            append(" kept=").append(matchup.kept)
            append(" fallback=").append(if (matchup.fallback) "yes" else "no")
            matchup.drops.take(MAX_DROPS).forEach { drop ->
                appendLine()
                append("    drop ").append(drop.gate)
                append(" ch=").append(drop.channelId)
                append(" \"").append(drop.title).append("\"")
            }
        }
        resolvedGames.takeLast(MAX_LINES).reversed().forEach { appendCardLine("game", it) }
        resolvedEvents.takeLast(MAX_LINES).reversed().forEach { appendCardLine("event", it) }
        // The unasked tail, newest first under the same cap. A capture reads
        // "these were never asked, and here is why" instead of seeing the slate
        // the guide did not answer for.
        unasked.takeLast(MAX_LINES).reversed().forEach { entry ->
            appendLine()
            append("  · unasked ").append(entry.label)
            append(" reason=").append(entry.reason)
        }
        }
    }

    /**
     * One card's detail line and its drops. Shared by games and events so the two
     * kinds cannot drift apart in what they print - only the `game`/`event` word
     * differs, and that is the word a capture is read for.
     */
    private fun StringBuilder.appendCardLine(kind: String, card: Tier1Game) {
        appendLine()
        append("  · ").append(kind).append(' ').append(card.label)
        append(" strong=").append(card.strong)
        append(" weak=").append(card.weak)
        append(" near=").append(card.near)
        if (card.listed.isEmpty()) append(" listed=none")
        card.listed.forEach { (name, tier) ->
            append(" ").append(name).append("=").append(tier)
        }
        // What the card says it is carried on, and what the guide graded that the
        // list does not carry. Printed on every card line: the capture that needs
        // it is the one where the sheet listed weaker feeds than the guide held,
        // and that capture has no way to ask for more.
        append(" broadcasts=")
        if (card.broadcasts.isEmpty()) append("none") else append(card.broadcasts.joinToString("|"))
        append(" lost=")
        if (card.lost.isEmpty()) {
            append("none")
        } else {
            card.lost.take(MAX_LOST_CHANNELS).forEachIndexed { index, (name, grade) ->
                if (index > 0) append(" ")
                append(name).append(":").append(grade)
            }
        }
        card.drops.take(MAX_DROPS).forEach { drop ->
            appendLine()
            append("    drop ").append(drop.gate)
            append(" ch=").append(drop.channelId)
            append(" \"").append(drop.title).append("\"")
        }
    }

    /**
     * One logcat line per dropped row, naming the gate. The report above only
     * carries the capped tail; when Copy Diagnostics builds the block, logcat
     * gets every one, which is what a live `adb logcat` during that capture reads.
     */
    private fun logDrop(drop: Tier1Drop) {
        Log.d(TAG, "sports tier1 ${drop.gate}: channel=${drop.channelId} title=\"${drop.title}\"")
    }

    companion object {
        const val TAG = "SPORTS_TIER1"

        /** Detail lines kept per list, newest first. */
        const val MAX_LINES = 10

        /** Drops named under one line, before the rest is left to logcat. */
        const val MAX_DROPS = 3
    }
}

/**
 * One guide row tier 1 could not use, and the gate that dropped it.
 *
 * [gate] is one of [TIER1_GATE_GUIDE_INDEX], [TIER1_GATE_CHANNEL_BY_ID] or
 * [TIER1_GATE_NONE_GRADE]; [channelId] is the row's channel as the GUIDE named
 * it (not the playlist's id), because "the guide has it and we cannot resolve
 * it" and "we resolved it elsewhere" are different answers.
 */
internal data class Tier1Drop(
    val gate: String,
    val channelId: String,
    val title: String,
)

/** One matchup the pass never asked the guide about, and the reason it was skipped. */
internal data class Tier1NotAsked(
    val label: String,
    /** One of [TIER1_UNASKED_TERMS] or [TIER1_UNASKED_CEILING]. */
    val reason: String,
)

/** Fewer than two team terms, or no event words: not a matchup question. */
internal const val TIER1_UNASKED_TERMS = "terms"

/** The pass's lookup ceiling was reached before this matchup was asked. */
internal const val TIER1_UNASKED_CEILING = "ceiling"

/** One matchup the pass asked the guide about. */
internal data class Tier1Matchup(
    val label: String,
    val terms: List<String>,
    val rows: Int,
    val kept: Int,
    val fallback: Boolean,
    val drops: List<Tier1Drop>,
)

/** One card's tier attribution, as recorded in the ledger. */
internal data class Tier1Game(
    val label: String,
    val strong: Int,
    val weak: Int,
    /** Rows that named ONE side: the near misses, not every unrelated row. */
    val near: Int,
    /** Each listed feed's name and the tier that produced it, strongest first. */
    val listed: List<Pair<String, String>>,
    val drops: List<Tier1Drop>,
    /** The game's own broadcast names, as the feed named them. */
    val broadcasts: List<String> = emptyList(),
    /** Guide-graded feeds this card did NOT list: name + grade, best grade first. */
    val lost: List<Pair<String, String>> = emptyList(),
)

/**
 * The matcher's own read of one game, returned by
 * [SportsChannelMatcher.traceTier1]. Diagnostics-only.
 *
 * [strong] / [weak] count the in-window rows that named both sides; [near]
 * counts the ones that named exactly one (the near misses). [drops] are the
 * in-window rows that could not be used,
 * each with its own gate ([TIER1_GATE_CHANNEL_BY_ID] when the playlist map has
 * no channel for it, [TIER1_GATE_NONE_GRADE] when it names only one side);
 * [listed] is each feed the card actually shows, with the tier it came from.
 */
internal data class Tier1GameTrace(
    val strong: Int,
    val weak: Int,
    val near: Int,
    val drops: List<Tier1Drop>,
    val listed: List<Pair<String, String>>,
    /**
     * The game's own broadcast names, verbatim.
     *
     * Printed because the field case of 2026-11-03 could not be narrowed without
     * them: the sheet listed four kids channels, all of them fill, and which
     * broadcast name resolved those channels was the one fact no capture held.
     */
    val broadcasts: List<String> = emptyList(),
    /**
     * The channels this game's guide rows graded that the card did NOT list, each
     * with its grade, best grade first and nearest kick-off first inside a grade.
     *
     * The displaced evidence: a sheet that lists weaker feeds than the guide held
     * is exactly the failure this names.
     */
    val lost: List<Pair<String, String>> = emptyList(),
)

/** How many displaced channels a game line names (see [Tier1GameTrace.lost]). */
internal const val MAX_LOST_CHANNELS = 4

/** The row's channel is not in the hub's guide index (see `guideChannelIndex`). */
internal const val TIER1_GATE_GUIDE_INDEX = "GUIDE_INDEX"

/** The row's channel is not in the playlist map the matcher resolves against. */
internal const val TIER1_GATE_CHANNEL_BY_ID = "CHANNEL_BY_ID"

/** The row named one side or none, so the grade filtered it out. */
internal const val TIER1_GATE_NONE_GRADE = "NONE_GRADE"

/**
 * The last pass's block, held for [com.kennyb1201.kbstream.data.reporting.Diagnostics].
 *
 * A process-wide holder rather than a UI state: the report is assembled from
 * static sources already (PerfTrace and the other traces), the hub screen has
 * no reason to recompose when a pass ends, and one slot is exactly the "last
 * pass only" the ledger promises.
 */
internal object SportsTier1Trace {

    @Volatile
    private var lastBlock: String? = null

    /** Deferred form of [record]: evaluated by the first [block] read. */
    @Volatile
    private var lastProvider: (() -> String)? = null

    fun record(block: String) {
        lastProvider = null
        lastBlock = block
    }

    /**
     * Files this pass's block without building it. A pass records every pass,
     * but the block is diagnostics-only; [block] materializes it on demand.
     */
    fun record(provider: () -> String) {
        lastBlock = null
        lastProvider = provider
    }

    fun block(): String? {
        lastBlock?.let { return it }
        val provider = lastProvider ?: return null
        val block = provider()
        lastBlock = block
        lastProvider = null
        return block
    }

    /** Test hook: a fresh process has no block, and a test needs the same. */
    fun clear() {
        lastBlock = null
        lastProvider = null
    }
}
