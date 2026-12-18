package com.kennyb1201.kbstream.ui.home

import java.util.Collections
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * How many landings between incremental publishes (spec 2026-11-26, CW load F5).
 *
 * The FIRST landing publishes on its own: the rail's enriched half is worth
 * showing the moment one row has answered, and the seed cards of the rows still
 * to come are already on screen through [CwLocalProgress]. After that the
 * publishes come in waves, so a 108-row pass is ~19 publishes rather than 108 -
 * each one re-merges, re-sorts and re-prefetches, and a publish per card would
 * cost more than the enrichment it is publishing.
 */
internal const val CW_LOCAL_PUBLISH_BATCH = 6

/**
 * Whether the [landed]th row to answer publishes the running local slice.
 *
 * Pure, so the shape is testable without a ViewModel: first card, then every
 * [batch]. Against the old behaviour - one publish for the whole pass, after
 * `awaitAll` - nothing publishes until every row has answered.
 */
internal fun cwLocalPublishDue(landed: Int, batch: Int = CW_LOCAL_PUBLISH_BATCH): Boolean =
    landed > 0 && (landed == 1 || batch <= 0 || landed % batch == 0)

/** Where one row of the local pass ended up (spec 2026-11-26, CW load F5b). */
internal enum class CwRowOutcome {
    IN_FLIGHT,
    ANSWERED,
    TIMED_OUT,
    DROPPED
}

/**
 * The stages one row walks through inside `enrich` (spec 2026-11-26, CW load F5c).
 *
 * F5b's summary could say the rows were slow but not WHERE, because a row cut
 * off before landing recorded no lookup time at all. These are the stages the
 * enrich lambda already runs through, named so the summary can point at one:
 * the row's TMDB detail lookup, the season/episode resolution, the watched-state
 * reads and the next-up card computation.
 *
 * The labels are the summary's `slowStep=<label>` spelling.
 */
internal enum class CwRowStep(val label: String) {
    DETAIL("detail"),
    SEASONS("seasons"),
    WATCHED("watched"),
    NEXTUP("nextup")
}

/**
 * The three calls inside one row's SEASONS step (spec 2026-11-27, CW load F5e).
 *
 * F5c could say the rows were slow in `seasons` but not WHICH call inside the
 * step held them there: the watched-state preload, the next-episode resolution
 * (whose season walk is the step's only network work) or the one episode-list
 * fetch for the card's rating and still. The labels are the summary's
 * `slowCall=<label>` spelling.
 */
internal enum class CwSeasonCall(val label: String) {
    PRELOAD("preload"),
    RESOLVE("resolve"),
    EPISODES("episodes")
}

/**
 * The calls inside one row's DETAIL step (spec 2026-11-27, CW load F5h).
 *
 * F5c could say the rows were slow in `detail` but not WHICH call inside the
 * step held them: the movie backdrop restore, the TMDB detail lookup (the step's
 * only network call) or the local history read (which also resolves the show's
 * id twins). The labels are the summary's `slowDetail=<label>` spelling - a
 * field of its own, because `slowCall` already names the SEASONS step's calls.
 */
internal enum class CwDetailCall(val label: String) {
    BACKDROP("backdrop"),
    LOOKUP("lookup"),
    HISTORY("history")
}

/**
 * One season TMDB's show detail declares (spec 2026-11-27, CW load F5e).
 *
 * A single field pair so the season set is a pure function of the detail the
 * row already holds, testable without a repository.
 */
internal data class CwSeasonDecl(val number: Int, val episodeCount: Int?)

/**
 * The seasons a row's walk should fetch, from the show detail already in hand
 * (spec 2026-11-27, CW load F5e). Null means "TMDB did not declare any", and
 * the walk falls back to probing past the end.
 *
 * Why it exists: the walk used to probe season 1..50 in batches of four and
 * stop only when a WHOLE batch came back empty, so a one-season show paid
 * eight requests - four real seasons and four 404s past the end - and an
 * eight-row pass paid ~64 such requests through a five-permit repository. The
 * detail names the seasons that exist, so the walk asks for those and nothing
 * else.
 *
 * [nextEpisodeSeason] is added when it is beyond the declared list: TMDB's
 * `next_episode_to_air` can name a season the seasonal summary has not caught
 * up with yet, and it costs no request to include one season we were told
 * about. Season 0 (specials) is never walked, and a season TMDB has declared
 * with ZERO episodes is announced-but-unreleased (the detail screen dims its
 * chip) - it has nothing to count.
 */
internal fun cwSeasonsToWalk(
    seasons: List<CwSeasonDecl>?,
    nextEpisodeSeason: Int? = null
): List<Int>? {
    if (seasons.isNullOrEmpty()) return null

    val numbers = seasons.asSequence()
        .filter { it.number >= 1 }
        .filter { (it.episodeCount ?: 1) > 0 }
        .map { it.number }
        .toMutableSet()

    nextEpisodeSeason?.takeIf { it >= 1 }?.let { numbers.add(it) }

    return numbers.sorted()
}

/**
 * C2 (spec 2026-12-18): why a season was skipped by the walk.
 */
internal enum class CwSeasonSkipReason(val label: String) {
    FULLY_WATCHED("fully-watched"),
    UNAIRED("unaired"),
    ENDED_COMPLETE("ended-complete")
}

internal data class CwSeasonSkipPlan(
    val fetch: List<Int>,
    val skipped: Map<Int, CwSeasonSkipReason>,
    val fullyWatchedCounts: Map<Int, Int>
)

/**
 * C2: a season is skipped only on POSITIVE evidence that every episode in it
 * is already watched, using the detail's declared count and the current watched
 * sets. Unknown state, unknown/zero counts, and partial seasons are fetched.
 * An unmark changes the watched sets, so the season becomes fetch-eligible on
 * the next walk with no cached "season done" flag.
 */
internal fun cwSeasonSkipPlan(
    seasons: List<Int>,
    episodeCountBySeason: Map<Int, Int?>,
    watchedEpisodesBySeason: Map<Int, Set<Int>>,
    watchedStateUnknown: Boolean,
    seriesEnded: Boolean = false
): CwSeasonSkipPlan {
    if (seasons.isEmpty() || watchedStateUnknown) {
        return CwSeasonSkipPlan(fetch = seasons, skipped = emptyMap(), fullyWatchedCounts = emptyMap())
    }
    val skipped = LinkedHashMap<Int, CwSeasonSkipReason>()
    val counts = LinkedHashMap<Int, Int>()
    for (season in seasons) {
        val count = episodeCountBySeason[season]?.takeIf { it > 0 } ?: continue
        val watched = watchedEpisodesBySeason[season].orEmpty()
        if ((1..count).all { episode -> episode in watched }) {
            skipped[season] = CwSeasonSkipReason.FULLY_WATCHED
            counts[season] = count
        }
    }
    val allSkipped = seasons.isNotEmpty() && skipped.size == seasons.size
    val finalSkipped = if (seriesEnded && allSkipped) {
        skipped.mapValues { CwSeasonSkipReason.ENDED_COMPLETE }
    } else {
        skipped
    }
    return CwSeasonSkipPlan(
        fetch = seasons.filterNot { it in finalSkipped },
        skipped = finalSkipped,
        fullyWatchedCounts = counts
    )
}

/**
 * How many seasons past the viewer's position the near-position resolve walks
 * (spec 2026-11-27, CW load F5f).
 *
 * The next episode is the next unwatched aired one FROM where the viewer is, so
 * it is in the season they are in or the one after it; a window of two spans the
 * gap a lagging season listing leaves without turning the resolve back into a
 * walk of the whole show.
 */
internal const val CW_NEAR_SEASON_LOOKAHEAD = 2

/**
 * The seasons the near-position resolution walks (spec 2026-11-27, CW load F5f).
 *
 * [declaredSeasons] is the list the show's detail named (see [cwSeasonsToWalk]).
 * The window starts at the viewer's position - the row's own season, or the
 * furthest episode watched - and holds only the seasons near it, so the rows no
 * longer pay for the whole show's seasons before their card can land. A
 * position past the declared end (a stale tracker record) still probes itself:
 * that is a stale detail, not a finished show. Null means the detail named no
 * seasons, and the window stands as the seasons to ask for.
 */
internal fun cwNearSeasons(from: Int, declaredSeasons: List<Int>?): List<Int> {
    val start = from.coerceAtLeast(1)
    val window = (start..start + CW_NEAR_SEASON_LOOKAHEAD).toList()
    if (declaredSeasons == null) return window

    val declared = declaredSeasons.toSet()
    return window.filter { season -> season in declared }
        .ifEmpty { listOf(start) }
}

/**
 * The furthest episode the profile has watched, from the watched state alone
 * (spec 2026-11-27, CW load F5f).
 *
 * The resolution used to learn this by walking every season and matching the
 * watched set against each listing. That is the walk F5f takes off the row's
 * clock, and it is not needed for the position: the watched state carries the
 * episodes directly - Simkl as (season, episode) pairs, local history as the
 * same `parentId:season:episode` keys [WatchedEpisodeState] builds - so the
 * furthest point is a fold over the state, with no season fetch at all.
 *
 * Local keys are anchored to THIS [parentId], the same rule the per-season
 * reader applies (see [WatchedEpisodeState.localWatchedEpisodesForSeason]), so
 * a show opened under its other id flavor does not report a position it never
 * reached.
 */
internal fun cwFurthestWatchedEpisode(
    parentId: String,
    simklWatchedEpisodes: Set<Pair<Int, Int>>,
    watchedEpisodeKeys: Set<String>
): Pair<Int, Int>? {
    val localEpisodes =
        watchedEpisodeKeys.mapNotNull { key ->
            val parts = key.split(":")
            if (parts.size < 3) return@mapNotNull null

            val keyId = parts.dropLast(2).joinToString(":")
            val season = parts[parts.size - 2].toIntOrNull()
            val episode = parts[parts.size - 1].toIntOrNull()

            if (keyId == parentId && season != null && season >= 1 && episode != null) {
                season to episode
            } else {
                null
            }
        }

    return (simklWatchedEpisodes + localEpisodes).maxWithOrNull(
        compareBy<Pair<Int, Int>> { (season, _) -> season }
            .thenBy { (_, episode) -> episode }
    )
}

/**
 * What one walk fetched (spec 2026-11-27, CW load F5e).
 *
 * [requests] is the number of season lookups the walk issued - the number that
 * separates the old probe (indistinguishable from the show's length) from the
 * declared walk (exactly the seasons that exist). [failed] means at least one
 * season did not answer, which makes the map a map with a hole in it rather
 * than evidence about the show.
 */
internal class CwSeasonWalk<E>(
    val episodesBySeason: Map<Int, List<E>>,
    val failed: Boolean,
    val requests: Int
)

/**
 * Fetches a show's seasons (spec 2026-11-27, CW load F5e) - [batchSize] at a
 * time, because a long show's seasons are independent lookups.
 *
 * With [declaredSeasons] the walk asks for exactly those, in batches, and does
 * NOT stop on an empty answer: TMDB's listing can lag a season it has already
 * declared, and the seasons after it are still real. Without them it keeps the
 * old probe - 1..[probeThrough], stopping once a whole batch is empty, which is
 * how the end of a show was discovered before the detail was handed in.
 *
 * A null fetch answer is "did not answer" and stops the walk: nothing past a
 * hole can be judged, and the caller must not cache a map with one in it.
 */
internal suspend fun <E> cwWalkSeasons(
    declaredSeasons: List<Int>?,
    batchSize: Int,
    probeThrough: Int,
    fetch: suspend (Int) -> List<E>?
): CwSeasonWalk<E> {
    val size = batchSize.coerceAtLeast(1)
    val episodesBySeason = LinkedHashMap<Int, List<E>>()
    var failed = false
    var requests = 0

    suspend fun fetchBatch(seasons: List<Int>): List<Pair<Int, List<E>?>> {
        requests += seasons.size
        return coroutineScope {
            seasons.map { season -> async { season to fetch(season) } }.awaitAll()
        }
    }

    if (!declaredSeasons.isNullOrEmpty()) {
        for (batch in declaredSeasons.distinct().sorted().chunked(size)) {
            for ((season, episodes) in fetchBatch(batch)) {
                if (episodes == null) {
                    failed = true
                    break
                }
                episodesBySeason[season] = episodes
            }
            if (failed) break
        }
        return CwSeasonWalk(episodesBySeason, failed, requests)
    }

    var season = 1
    while (season <= probeThrough) {
        val batchEnd = minOf(season + size - 1, probeThrough)
        var anySeasonInBatch = false
        for ((number, episodes) in fetchBatch((season..batchEnd).toList())) {
            if (episodes == null) {
                failed = true
                break
            }
            episodesBySeason[number] = episodes
            if (episodes.isNotEmpty()) anySeasonInBatch = true
        }
        if (failed || !anySeasonInBatch) break
        season = batchEnd + 1
    }

    return CwSeasonWalk(episodesBySeason, failed, requests)
}

/**
 * One row's timeline inside one pass (spec 2026-11-26, CW load F5b).
 *
 * Every field is an offset from the build's start - the clock every `cwload:`
 * line already uses - so `firstLand` can be compared with the `publish` lines
 * directly. The point of the record is the F5b question: the first enriched
 * publish is still slow, and the paste could not say whether the first ROW was
 * slow, the row waited for a permit, or the publish gating fired late.
 */
internal class CwRowTiming(
    /** The history row id this row answers for. */
    val key: String,
    /** When the row's coroutine began, in ms since the build started. */
    val startedAtMs: Long
) {

    /** When the row got its six-permit semaphore permit, or -1 if it never did. */
    var permitAcquiredAtMs: Long = -1L

    /** `"mem"`, `"disk"`, `"shared"` or `"net"` - the detail lookup's own answer. */
    var lookupSource: String? = null

    var outcome: CwRowOutcome = CwRowOutcome.IN_FLIGHT

    /** When the row's card landed in the slice, or -1. */
    var landedAtMs: Long = -1L

    /** When the row ended, landed or not. */
    var closedAtMs: Long = -1L

    /** How long the row stood in the permit queue, or -1 if it never got one. */
    val permitWaitMs: Long
        get() =
            if (permitAcquiredAtMs < 0L) -1L
            else (permitAcquiredAtMs - startedAtMs).coerceAtLeast(0L)

    /**
     * How long the row held its permit before its card landed, or -1.
     *
     * This is the number that separates "the lookups are slow" from "the rows
     * are queued": a row that spent its time waiting has a long [permitWaitMs]
     * and no lookup time at all.
     */
    val lookupMs: Long
        get() =
            if (permitAcquiredAtMs < 0L || landedAtMs < 0L) -1L
            else (landedAtMs - permitAcquiredAtMs).coerceAtLeast(0L)

    /** The row's whole life, ended or cut off by the pass deadline, or -1. */
    val totalMs: Long
        get() = if (closedAtMs < 0L) -1L else (closedAtMs - startedAtMs).coerceAtLeast(0L)

    /**
     * The stage the row is inside right now (F5c), or null before the first
     * one. [stepStartedAtMs] is when it entered it, in ms since the build
     * started.
     */
    var step: CwRowStep? = null
        internal set

    private var stepStartedAtMs: Long = -1L

    /**
     * How long the row spent in each stage, summed per stage (F5c).
     *
     * A stage is closed by the next one starting, or by the row ending - which
     * is what makes a cut-off row's time visible: the F3 timeout or the pass
     * deadline closes the stage the row was standing in, so the summary can say
     * "the rows were in `seasons`", not just "the rows were slow".
     */
    val stepDurationsMs: MutableMap<CwRowStep, Long> = LinkedHashMap()

    /** The stage the row was in when its own timeout or the pass deadline ended it. */
    var cutOffStep: CwRowStep? = null
        internal set

    /**
     * How long each SEASONS call took (F5e), keyed by call. Separate from
     * [stepDurationsMs] because the step is one stage with three calls inside
     * it: a row cut off mid-step records no duration for the step, while the
     * calls that did finish are exactly what names the slow one.
     */
    val callDurationsMs: MutableMap<CwSeasonCall, Long> = LinkedHashMap()

    /**
     * How long each DETAIL call took (F5h), keyed by call. Same reason as
     * [callDurationsMs]: the step is one stage with three calls inside it, and a
     * row the F3 timeout cut off inside the step records no step duration - the
     * calls that finished are what name it.
     */
    val detailCallDurationsMs: MutableMap<CwDetailCall, Long> = LinkedHashMap()

    /** Enters [next], closing the stage the row was in at [atMs]. */
    internal fun enterStep(next: CwRowStep, atMs: Long) {
        closeStepAt(atMs)
        step = next
        stepStartedAtMs = atMs
    }

    /** Adds the stage the row is standing in, up to [atMs], to [stepDurationsMs]. */
    internal fun closeStepAt(atMs: Long) {
        val open = step ?: return
        if (stepStartedAtMs < 0L) return
        stepDurationsMs[open] =
            (stepDurationsMs[open] ?: 0L) + (atMs - stepStartedAtMs).coerceAtLeast(0L)
        stepStartedAtMs = -1L
    }
}

/**
 * The local half of Continue Watching as the pass is building it.
 *
 * Seeded with the instant cards of every history row (the F2 seed's own cards,
 * in the history's order), then upgraded IN PLACE as each row's enrichment
 * lands. That is what keeps the rail from collapsing to the first answered card
 * and growing back: the seed card is replaced by its enriched twin, at the
 * position the seed already had. A row the pass drops (the zombie card) is
 * removed so it does not sit there un-upgraded.
 *
 * It also holds this PASS's per-row timeline (F5b). The timings live and die
 * with the progress object, exactly like the trace: nothing survives the build,
 * and no line is emitted per row.
 *
 * Thread-safe: the rows of one pass run six at a time and each lands on its own
 * coroutine.
 */
internal class CwLocalProgress(
    seed: List<Pair<String, UpNextItem>>
) {

    /** Insertion-ordered so the rail keeps the seed's order as upgrades land. */
    private val placed = LinkedHashMap<String, UpNextItem>()

    private var landed = 0

    private val timings = ArrayList<CwRowTiming>()

    private var deadlineFired = false

    private var landedWhenDeadlineFired = 0

    private val lock = Any()

    init {
        seed.forEach { (key, card) -> placed[key] = card }
    }

    /**
     * Starts timing a row at [atMs] (ms since the build started).
     *
     * The caller gets the record back because only it knows when the row got a
     * permit and where its detail lookup was answered from.
     */
    fun beginRow(key: String, atMs: Long): CwRowTiming = synchronized(lock) {
        val timing = CwRowTiming(key = key, startedAtMs = atMs)
        timings.add(timing)
        timing
    }

    /** The row got its semaphore permit at [atMs]. */
    fun notePermit(timing: CwRowTiming, atMs: Long) {
        synchronized(lock) { timing.permitAcquiredAtMs = atMs }
    }

    /** The row's detail lookup answered from [source] ("mem", "disk", "shared", "net"). */
    fun noteLookupSource(timing: CwRowTiming, source: String) {
        synchronized(lock) { timing.lookupSource = source }
    }

    /**
     * The row's enrichment did not answer in the F3 window at [atMs], so it
     * keeps its seed card: it still lands, and the summary counts it as a
     * timeout. The stage it timed out in is closed here (F5c) - the row's own
     * timeout is the only boundary the row has.
     */
    fun noteTimedOut(timing: CwRowTiming, atMs: Long) {
        synchronized(lock) {
            if (timing.outcome == CwRowOutcome.IN_FLIGHT) {
                timing.outcome = CwRowOutcome.TIMED_OUT
                timing.cutOffStep = timing.step
                timing.closeStepAt(atMs)
            }
        }
    }

    /**
     * The row entered [step] at [atMs] (F5c). The stage it left is closed, so
     * the summary's `slowStep` is the stage's own time rather than the row's.
     */
    fun noteStep(timing: CwRowTiming, step: CwRowStep, atMs: Long) {
        synchronized(lock) { timing.enterStep(step, atMs) }
    }

    /**
     * The row's [call] inside its SEASONS step took [durationMs] (F5e). Only a
     * call that finished is recorded: a row cut off inside the walk has no
     * duration for it, and an invented zero would let the step hide the call.
     */
    fun noteSeasonCall(timing: CwRowTiming, call: CwSeasonCall, durationMs: Long) {
        synchronized(lock) {
            timing.callDurationsMs[call] =
                (timing.callDurationsMs[call] ?: 0L) + durationMs.coerceAtLeast(0L)
        }
    }

    /**
     * The row's [call] inside its DETAIL step took [durationMs] (F5h). Same rule
     * as [noteSeasonCall]: only a call that finished is recorded, so a row cut
     * off inside a lookup cannot hide it behind an invented zero.
     */
    fun noteDetailCall(timing: CwRowTiming, call: CwDetailCall, durationMs: Long) {
        synchronized(lock) {
            timing.detailCallDurationsMs[call] =
                (timing.detailCallDurationsMs[call] ?: 0L) + durationMs.coerceAtLeast(0L)
        }
    }

    /**
     * The row [key] answered with [card] at [atMs]. Answers whether this
     * landing is a publish point ([cwLocalPublishDue]).
     */
    fun place(key: String, card: UpNextItem, atMs: Long): Boolean = synchronized(lock) {
        placed[key] = card
        timingFor(key)?.let { timing ->
            // A row that kept its seed card after the F3 timeout still lands -
            // its card is real - so it keeps the outcome the timeout gave it.
            if (timing.outcome == CwRowOutcome.IN_FLIGHT) {
                timing.outcome = CwRowOutcome.ANSWERED
            }
            timing.landedAtMs = atMs
            timing.closedAtMs = atMs
            timing.closeStepAt(atMs)
        }
        landed += 1
        cwLocalPublishDue(landed)
    }

    /** The row [key] was dropped by this pass (the zombie card) at [atMs]. */
    fun remove(key: String, atMs: Long) {
        synchronized(lock) {
            placed.remove(key)
            timingFor(key)?.let { timing ->
                timing.outcome = CwRowOutcome.DROPPED
                timing.closedAtMs = atMs
                timing.closeStepAt(atMs)
            }
        }
    }

    /**
     * The pass ended at its deadline with rows still out (F5's pass deadline,
     * now row timeout + margin from the enrichment start - F5c). They are timed
     * out - cut off by the pass, which is what the summary reports - and
     * [landedAtDeadline] is how much of the rail had answered when it did.
     *
     * With the deadline ordered after the row timeout this should only cut rows
     * that never reached their own timeout (a row whose tail does not return).
     * A row that the pass cut off is never silent about the stage it stood in:
     * [CwRowTiming.cutOffStep] names it for `slowStep`.
     */
    fun noteDeadlineFired(atMs: Long) {
        synchronized(lock) {
            deadlineFired = true
            landedWhenDeadlineFired = landed
            timings.forEach { timing ->
                if (timing.outcome == CwRowOutcome.IN_FLIGHT) {
                    timing.outcome = CwRowOutcome.TIMED_OUT
                    timing.closedAtMs = atMs
                    timing.cutOffStep = timing.step
                    timing.closeStepAt(atMs)
                }
            }
        }
    }

    /** What to publish: every seed card, with the rows that answered upgraded. */
    fun cards(): List<UpNextItem> = synchronized(lock) { placed.values.toList() }

    /** Rows that have answered so far (drops not counted). */
    fun landedCount(): Int = synchronized(lock) { landed }

    /**
     * The row lookups that went to the NETWORK this build (spec 2026-12-11, F4).
     *
     * The 6880 season budget is stated as a per-build net ceiling
     * ([CW_SEASON_NET_BUDGET]), and the number was already in this class's
     * summary - but only inside a free-text line, so "is this build over budget"
     * needed a reader to pick it out. Exposed so the pass can report the verdict
     * as its own line.
     */
    fun netLookups(): Int = synchronized(lock) {
        timings.count { timing -> timing.lookupSource == "net" }
    }

    /**
     * The ONE `cwload:` line this pass adds (spec 2026-11-26, CW load F5b).
     *
     * Its whole job is to say why the first enriched publish is late, from
     * `firstLand` (when the first row actually landed - the time the first
     * publish should have followed) and the latency distribution around it:
     *
     *  - `firstLand` ~ the publish's own offset, `net` high: the lookups are
     *    round trips and the cache is cold;
     *  - `permitWaitP95` high with low `p50`: the rows are queued behind the
     *    repository's other callers, not slow themselves;
     *  - `p50` low with `p95`/`max` high and the same `slowest` titles:
     *    a few titles, not the pass;
     *  - `firstLand` early but the publish late: the gating, not the lookups;
     *  - `deadlineFired=yes landedAtDeadline=0`: the pass ended with nothing
     *    answered.
     *
     * F5c adds `slowStep`: the stage ([CwRowStep]) with the highest p50 across
     * the rows, and `cutOff` - how many rows were still inside that stage when
     * their own timeout or the pass deadline ended them. F5b could only say
     * "the rows were slow"; this says which stage they were slow in, including
     * for rows that never landed.
     *
     * `p50`/`p95`/`max` are row totals (start to landed, or to the deadline for
     * a row the deadline cut off), `slowest` is by lookup time per the spec, and
     * the percentiles are nearest-rank over what the pass actually recorded -
     * no sample, no invented zero.
     */
    fun summaryLine(rows: Int): String {
        val snapshot = synchronized(lock) { timings.toList() }
        val landedNow = synchronized(lock) { landed }
        val fired = synchronized(lock) { deadlineFired }
        val landedThen = synchronized(lock) { landedWhenDeadlineFired }

        val firstLand = snapshot
            .map { it.landedAtMs }
            .filter { it >= 0L }
            .minOrNull()
        val totals = snapshot.mapNotNull { it.totalMs.takeIf { ms -> ms >= 0L } }
        val waits = snapshot.mapNotNull { it.permitWaitMs.takeIf { ms -> ms >= 0L } }
        val slowest = snapshot
            .filter { it.lookupMs >= 0L }
            .sortedByDescending { it.lookupMs }
            .take(3)
            .joinToString(",") { timing -> "${timing.key}:${timing.lookupMs}ms" }
        val cacheHits = snapshot.count { timing ->
            timing.lookupSource == "mem" ||
                timing.lookupSource == "disk" ||
                timing.lookupSource == "shared"
        }
        val net = snapshot.count { it.lookupSource == "net" }
        val timeouts = snapshot.count { it.outcome == CwRowOutcome.TIMED_OUT }
        val slowStep = slowestStep(snapshot)

        return "rows landed=$landedNow/$rows" +
            " firstLand=" + (firstLand?.let { "+${it}ms" } ?: "-") +
            " p50=${percentile(totals, 50)}ms" +
            " p95=${percentile(totals, 95)}ms" +
            " max=${totals.maxOrNull() ?: 0L}ms" +
            " timeouts=$timeouts" +
            " cacheHits=$cacheHits net=$net" +
            " permitWaitP95=${percentile(waits, 95)}ms" +
            " slowest=" + slowest.ifEmpty { "-" } +
            " slowStep=" + slowStep +
            " slowCall=" + slowestCall(snapshot) +
            " slowDetail=" + slowestDetailCall(snapshot) +
            " deadlineFired=" + (if (fired) "yes" else "no") +
            " landedAtDeadline=$landedThen"
    }

    /**
     * The SEASONS call with the highest p50 across the rows (F5e):
     * `resolve:7021ms`, or `-` when no row finished one. One level deeper than
     * `slowStep`, so a paste that still shows `slowStep=seasons` names the call
     * inside it instead of leaving the next fix to guess.
     */
    private fun slowestCall(snapshot: List<CwRowTiming>): String {
        val perCall =
            CwSeasonCall.entries.mapNotNull { call ->
                val durations =
                    snapshot.mapNotNull { timing ->
                        timing.callDurationsMs[call]?.takeIf { ms -> ms > 0L }
                    }
                if (durations.isEmpty()) null else call to percentile(durations, 50)
            }
        val worst = perCall.maxByOrNull { (_, p50) -> p50 } ?: return "-"
        return "${worst.first.label}:${worst.second}ms"
    }

    /**
     * The DETAIL call with the highest p50 across the rows (F5h):
     * `lookup:5670ms`, or `-` when no row finished one. One level deeper than
     * `slowStep=detail`, so a paste that still shows the detail step names the
     * call inside it - and whether the lookup's own budget fired.
     */
    private fun slowestDetailCall(snapshot: List<CwRowTiming>): String {
        val perCall =
            CwDetailCall.entries.mapNotNull { call ->
                val durations =
                    snapshot.mapNotNull { timing ->
                        timing.detailCallDurationsMs[call]?.takeIf { ms -> ms > 0L }
                    }
                if (durations.isEmpty()) null else call to percentile(durations, 50)
            }
        val worst = perCall.maxByOrNull { (_, p50) -> p50 } ?: return "-"
        return "${worst.first.label}:${worst.second}ms"
    }

    /**
     * The stage with the highest p50 across the rows, and how many rows were
     * still inside it when they were cut off (F5c): `detail:6675ms cutOff=0`,
     * or `- cutOff=0` when no row recorded a stage.
     */
    private fun slowestStep(snapshot: List<CwRowTiming>): String {
        val perStep =
            CwRowStep.entries.mapNotNull { step ->
                val durations =
                    snapshot.mapNotNull { timing ->
                        timing.stepDurationsMs[step]?.takeIf { ms -> ms >= 0L }
                    }
                if (durations.isEmpty()) null else step to percentile(durations, 50)
            }
        val worst = perStep.maxByOrNull { (_, p50) -> p50 }
            ?: return "- cutOff=0"
        val cutOff = snapshot.count { timing -> timing.cutOffStep == worst.first }
        return "${worst.first.label}:${worst.second}ms cutOff=$cutOff"
    }

    private fun timingFor(key: String): CwRowTiming? =
        timings.lastOrNull { timing -> timing.key == key }

    private companion object {

        /** Nearest-rank over what was recorded; 0 only when nothing was. */
        fun percentile(values: List<Long>, percent: Int): Long {
            if (values.isEmpty()) return 0L
            val sorted = values.sorted()
            val index = ((sorted.size - 1) * percent / 100).coerceIn(0, sorted.size - 1)
            return sorted[index]
        }
    }
}

/**
 * Builds one pass's local cards INCREMENTALLY (spec 2026-11-26, CW load F5).
 *
 * The old shape awaited every row before the rail's first enriched publish
 * (`history.map { async { ... } }.awaitAll()`), which is why the 6390 paste's
 * enriched build published at +153s: each row is capped at 8s, but the pass is
 * not, so a slow repository made the pass's total the per-row timeout times the
 * number of waves (18 waves x 8s). Two bounds replace it:
 *
 *  - a landing publishes the running slice through [publish] as it happens
 *    (throttled by [CwLocalProgress]'s batch rule), so the first answer is on
 *    the rail in the first row's latency;
 *  - the whole pass is capped at [deadlineAtMs] - a deadline the caller takes
 *    from the ENRICHMENT start (spec 2026-11-26, CW load F5c), after the
 *    history read and the seed, at the row timeout plus a margin. Measured
 *    from `beginCwBuild` instead, as F5 did, the pass deadline at 8s arrived
 *    before a row's own 8s timeout (rows start ~1.3s in), cancelled the whole
 *    scope, and the F3 fallback never ran: the 6400 paste's `landed=0/7
 *    deadlineFired=yes landedAtDeadline=0`. Ordered after the row timeout, the
 *    row's timeout fires first, its seed card lands through the F3 fallback
 *    and publishes the running slice, and this deadline is the hard stop for
 *    the tail (a row whose fallback never returns) - with [progress]'s
 *    `landedAtDeadline` saying what had landed when it did.
 *
 *    Honest limit: a row that times out lands as the seed card it already was
 *    on the rail, so that landing does not make an enriched card appear - it
 *    makes the row count, runs the F3 fallback, and lets the first publish
 *    follow the first row's timeout instead of a later pass. The enriched
 *    cards stay as slow as their stage until `slowStep` names it.
 *
 * [enrich] answers null for a row the pass DROPS, which removes it from the
 * slice rather than leaving its seed card behind. Every row still carries its
 * own 8s timeout (F3) inside [enrich]; this bound is the pass's.
 *
 * [enrich] also receives the row's [CwRowTiming] (F5b): the row is the only
 * place that knows when its permit arrived and which cache answered its lookup.
 * The helper itself records the start, the landing and the deadline, and the
 * row's stages reach the summary through [CwLocalProgress.noteStep] (F5c).
 *
 * [nowMs] is the ONE clock the whole pass is timed on (spec 2026-11-26, CW load
 * F5d): the helper stamps [deadlineAtMs], every row's start/landing/removal and
 * the deadline with it, so the caller's step, permit and timeout stamps have to
 * come from the same function. F5c did not: the helper got raw
 * `elapsedRealtime()` while the call site passed build-relative offsets, so
 * `firstLand` read as device uptime, `permitWaitMs` went negative and coerced
 * to 0, and NEXTUP - the stage the helper closes - always won `slowest` at
 * ~1.13e9 ms. The pass now defines that clock once and hands it in.
 *
 * Every row runs concurrently and the semaphore inside [enrich] is what limits
 * the repository load - unchanged, because it is what protects TMDB.
 */
internal suspend fun <R> cwLocalItemsIncrementally(
    rows: List<R>,
    progress: CwLocalProgress,
    deadlineAtMs: Long,
    nowMs: () -> Long,
    keyOf: (R) -> String,
    publish: suspend (List<UpNextItem>) -> Unit,
    enrich: suspend (R, CwRowTiming) -> UpNextItem?
): List<UpNextItem> {
    if (rows.isEmpty()) return emptyList()

    // What actually LANDED, as opposed to what progress holds: an unlanded
    // row's seed card must not be reported as enriched, or the series
    // extension below would run on cards the pass never answered for.
    val landed = Collections.synchronizedList(ArrayList<UpNextItem>())

    val remainingMs = (deadlineAtMs - nowMs()).coerceAtLeast(1L)
    val completed = withTimeoutOrNull(remainingMs) {
        coroutineScope {
            rows.map { row ->
                async {
                    val key = keyOf(row)
                    val timing = progress.beginRow(key, nowMs())
                    val card = enrich(row, timing)
                    if (card == null) {
                        progress.remove(key, nowMs())
                        null
                    } else {
                        landed.add(card)
                        if (progress.place(key, card, nowMs())) {
                            publish(progress.cards())
                        }
                        card
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }
    if (completed == null) {
        progress.noteDeadlineFired(nowMs())
        return landed.toList()
    }
    return completed
}
