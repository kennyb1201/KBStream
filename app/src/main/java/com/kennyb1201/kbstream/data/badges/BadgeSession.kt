package com.kennyb1201.kbstream.data.badges

import com.kennyb1201.kbstream.data.addon.Stream
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** One compiled filter: the parsed regex plus its badge display payload. */
internal class BadgeFilter(
    val regex: Regex,
    val badge: StreamBadge,
    /**
     * A lowercase literal every match must contain, or null (spec 2026-12-11,
     * F3 - see [BadgePrefilter]). The cheapest possible no-match test.
     */
    val required: String? = null
)

/**
 * Caps on the matching work itself (spec F4).
 *
 * The pack may be user/imported data, so a pattern can backtrack
 * catastrophically over long text. The candidate cap keeps the examined text
 * bounded (the beginning is kept, where release and host facts live), and the
 * budget caps one filter-row even when the regex never returns.
 */
internal object BadgeMatchLimits {
    /** Characters examined per candidate field; longer text is truncated. */
    const val MAX_CANDIDATE_CHARS = 2_000

    /**
     * `charAt` calls one filter may spend on one row across all its
     * candidates. A normal pattern over the caps above uses a few thousand;
     * a nested-quantifier backtrack blows through this instead of the ANR
     * window.
     */
    const val MATCH_BUDGET_PER_FILTER = 120_000
}

/** A matcher that spent its budget: treated as a no-match for that row. */
internal class BadgeBudgetExceeded : RuntimeException() {
    override fun fillInStackTrace(): Throwable = this
}

/** A shared count of `charAt` reads, so a bounded view cannot escape it. */
private class BadgeWorkBudget(private var remaining: Int) {
    fun spend() {
        if (--remaining < 0) throw BadgeBudgetExceeded()
    }
}

/**
 * A candidate text that routes every read through the work budget.
 *
 * Java's `Matcher` uses `charAt` for a non-`String` `CharSequence`, so the
 * budget is enforced during matching rather than promised by a comment.
 * [toString] is safe because the wrapped text is already truncated to
 * [BadgeMatchLimits.MAX_CANDIDATE_CHARS] by the caller.
 */
private class BoundedText(
    private val text: CharSequence,
    private val budget: BadgeWorkBudget
) : CharSequence {
    override val length: Int get() = text.length
    override fun get(index: Int): Char {
        budget.spend()
        return text[index]
    }

    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
        BoundedText(text.subSequence(startIndex, endIndex), budget)

    override fun toString(): String = text.toString()
}

/**
 * One fetch's badge work: the compiled pack plus a per-row resolution cache.
 *
 * Spec F3: the same stream object is passed here from the merged list and from
 * its add-on's tab, so its own badge list is resolved once and reused. Group
 * unions are still built per CALLED list, because a tab must not see a badge
 * from another add-on's row and the merged list must not lose one (the cache
 * holds only each row's own result).
 *
 * Pure: no `Context`, no prefs, no I/O. [StreamBadgeEngine.session] compiles
 * the pack off Main and hands it in, so the arithmetic here is covered by the
 * JVM suite.
 */
internal class BadgeSession(
    private val filters: List<BadgeFilter>,
    private val oversizedPack: Boolean,
    private val loadMs: Long,
    private val cacheHit: Boolean,
    /**
     * The profile + pack fingerprint (spec 2026-12-11, F3). Part of the result
     * memo's key, so a different pack - or another profile's pack - never
     * reads this one's badges.
     */
    private val packKey: String = ""
) {
    private val lock = Any()
    private val ownByStream = IdentityHashMap<Stream, List<StreamBadge>>()
    // The first list applied is the merged list (tabs are applied after it),
    // so this is the size the field check compares `resolves` against.
    private val firstListSize = AtomicInteger(-1)
    private val groupedSeen = AtomicInteger()
    private val resolves = AtomicInteger()
    private val budgetSkips = AtomicInteger()
    private val truncated = AtomicInteger()
    private val matchNanos = AtomicLong()

    /** Counters the report adds for the resolve path (spec F3). */
    private val memoHits = AtomicInteger()
    private val prefilterSkips = AtomicInteger()
    private val awaitedNanos = AtomicLong()
    private val asyncNanos = AtomicLong()

    fun filterCount(): Int = filters.size

    /** How long a caller WAITED for this session's badges (0 for autoplay). */
    fun noteAwaited(ms: Long) {
        if (ms > 0L) awaitedNanos.addAndGet(ms * 1_000_000L)
    }

    /** What the caller actually waited for badges (0 for autoplay). */
    fun awaitedMs(): Long = awaitedNanos.get() / 1_000_000L

    /** How long the async fold-in took, when the caller did not wait for it. */
    fun noteAsync(ms: Long) {
        if (ms > 0L) asyncNanos.addAndGet(ms * 1_000_000L)
    }

    /**
     * Attach badges to a list from this session's one resolution per row.
     *
     * Semantics are unchanged from the pre-fix pass: a grouped row takes its
     * group's union when that union is non-empty (falling back to its own list
     * otherwise - explicit even though the union is built from own lists and an
     * empty union implies an empty own list), an ungrouped or blank-group row
     * takes its own list, and a row with no badges is returned as the same
     * object. Badged rows are copies with only `badges` changed.
     */
    fun apply(streams: List<Stream>): List<Stream> {
        if (streams.isEmpty()) return streams
        if (firstListSize.get() < 0) firstListSize.set(streams.size)
        if (filters.isEmpty()) return streams

        val started = System.nanoTime()
        val own = IdentityHashMap<Stream, List<StreamBadge>>()
        for (stream in streams) {
            if (StreamBadgeGrouping.groupKey(stream) != null) groupedSeen.incrementAndGet()
            own[stream] = ownFor(stream)
        }
        // Unions are computed from the already-resolved lists: no row is
        // matched a second time just because it carries a bingeGroup.
        val byGroup = StreamBadgeGrouping.badgesByBingeGroup(streams) { stream ->
            own[stream].orEmpty()
        }
        val badged = streams.map { stream ->
            val group = StreamBadgeGrouping.groupKey(stream)
            val union = group?.let { byGroup[it] }?.takeIf { it.isNotEmpty() }
            val badges = union ?: own[stream].orEmpty()
            if (badges.isEmpty()) stream else stream.copy(badges = badges)
        }
        matchNanos.addAndGet(System.nanoTime() - started)
        return badged
    }

    /** One compact line for COPY DIAGNOSTICS (spec F5): counts, never text. */
    fun reportLine(): String =
        "badges: filters=${filters.size} streams=${firstListSize.get().coerceAtLeast(0)} " +
            "grouped=${groupedSeen.get()} resolves=${resolves.get()} " +
            "cache=${if (cacheHit) "hit" else "miss"} loadMs=$loadMs " +
            "matchMs=${matchNanos.get() / 1_000_000L} " +
            "budgetSkips=${budgetSkips.get()} truncated=${truncated.get()} " +
            "memoHits=${memoHits.get()} prefilterSkips=${prefilterSkips.get()} " +
            "awaitedMs=${awaitedNanos.get() / 1_000_000L} " +
            "asyncMs=${asyncNanos.get() / 1_000_000L} " +
            "oversizedPack=${if (oversizedPack) 1 else 0}"

    /**
     * This row's own badges, resolved once per session.
     *
     * Held under the lock while it resolves so two passes cannot both pay for
     * the same row: the passes are sequential in the picker, and the counters
     * then read as one resolution per distinct row.
     */
    private fun ownFor(stream: Stream): List<StreamBadge> = synchronized(lock) {
        if (ownByStream.containsKey(stream)) return ownByStream[stream].orEmpty()
        val badges = resolve(stream)
        ownByStream[stream] = badges
        resolves.incrementAndGet()
        badges
    }

    private fun resolve(stream: Stream): List<StreamBadge> {
        // The SAME evidence the ranker reads (spec 2026-12-14, F3), from one
        // rule: a hash row has no link and names its release in
        // `behaviorHints.filename`, so a four-field list left every Instant row
        // with nothing the pack could match.
        val candidates = BadgeCandidateText.of(stream)
            .map { text ->
                if (text.length > BadgeMatchLimits.MAX_CANDIDATE_CHARS) {
                    truncated.incrementAndGet()
                    text.substring(0, BadgeMatchLimits.MAX_CANDIDATE_CHARS)
                } else {
                    text
                }
            }
        if (candidates.isEmpty()) return emptyList()
        // One lowercase copy of the row's text for every prefilter (spec F3):
        // the regexes read the original fields, the prefilters read this.
        val rowText = BadgeResultMemo.rowKey(candidates)
        BadgeResultMemo.get(packKey, rowText)?.let { remembered ->
            memoHits.incrementAndGet()
            return remembered
        }
        val lowered = candidates.joinToString("\n") { it.lowercase() }

        val matched = LinkedHashMap<String, StreamBadge>()
        for (filter in filters) {
            // The cheap test first (spec F3): a filter whose required literal is
            // absent from this row cannot match, and skipping it is proved safe
            // by [BadgePrefilter].
            val required = filter.required
            if (required != null && !lowered.contains(required)) {
                prefilterSkips.incrementAndGet()
                continue
            }
            val budget = BadgeWorkBudget(BadgeMatchLimits.MATCH_BUDGET_PER_FILTER)
            val hit = try {
                candidates.any { candidate ->
                    filter.regex.containsMatchIn(BoundedText(candidate, budget))
                }
            } catch (_: BadgeBudgetExceeded) {
                // This filter is a no-match for this row; the rest still run.
                budgetSkips.incrementAndGet()
                false
            }
            if (hit) matched.putIfAbsent(StreamBadgeGrouping.badgeKey(filter.badge), filter.badge)
        }
        val result = matched.values.toList()
        BadgeResultMemo.put(packKey, rowText, result)
        return result
    }
}
