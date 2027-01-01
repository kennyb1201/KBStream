package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.iptv.db.EpgProgramRow
import com.kennyb1201.kbstream.data.runCatchingCancellable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One guide question's remembered answer for one guide stamp (spec 2026-12-31,
 * Batch A3).
 *
 * The hub asks the same matchup question in a subset pass, again in the full
 * pass, and again on every refresh. Remembering the outcome - hit or miss -
 * keyed by the guide's import stamp means the same question never spends a
 * budgeted scan or an indexed query twice against the same guide. A new guide
 * import moves the stamp, so stale answers expire with the guide.
 */
internal class EpgOutcomeMemo(private val maxEntries: Int = MAX_MEMO_ENTRIES) {

    private data class Key(val question: String, val guide: String)
    private data class Entry(val rows: List<EpgProgramRow>, val fallback: Boolean)

    private val entries = object : LinkedHashMap<Key, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Entry>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(question: String, guide: String): EpgTermLookup.Hit? {
        val entry = entries[Key(question, guide)] ?: return null
        return EpgTermLookup.Hit(entry.rows, entry.fallback)
    }

    @Synchronized
    fun put(question: String, guide: String, hit: EpgTermLookup.Hit) {
        entries[Key(question, guide)] = Entry(hit.rows, hit.fallback)
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    companion object {
        const val MAX_MEMO_ENTRIES = 1024
    }
}

/**
 * The sports hub's per-matchup guide lookup, in two stages.
 *
 * Stage one is the FTS index ([IptvRepository.searchProgramsByTitleTerms]),
 * which is what a scoreboard pass can afford to ask about every game: it is
 * indexed, so an empty answer costs nothing.
 *
 * Stage two is the `LIKE` scan ([IptvRepository.searchProgramsByTitleTermsLike]),
 * and it runs ONLY when the index and the abbreviation retry answered nothing.
 * That gate is the whole design: a matchup the index served pays nothing at all,
 * so this cannot widen a match or add rows to a card that already found its
 * feeds - it only covers the branch where index coverage, not the guide, was the
 * reason a row was missing (Kenny, 2026-10-29: a STRONG guide row for Jets @
 * Lightning that the hub never listed).
 *
 * [maxFallbacks] bounds the scans per pass. A scan reads every program that has
 * not finished yet - that is the cost `searchProgramsByTitleTerms` was written
 * to avoid paying per game - so a pass may fall back only so many times, and the
 * rest of the slate keeps its empty answer. Twenty is generous for a real
 * matchup (a game the guide carries usually answers on the first stage) and
 * small enough that a completely unindexed guide cannot turn a pass into a
 * minute of scanning.
 *
 * Pure: it takes the two lookups as functions, so the gate and the bound are
 * testable without a database, and the ViewModel keeps the I/O.
 */
internal class EpgTermLookup(
    private val indexed: suspend (terms: List<String>, limit: Int) -> List<EpgProgramRow>,
    private val like: suspend (terms: List<String>, limit: Int) -> List<EpgProgramRow>,
    private val maxFallbacks: Int = MAX_LIKE_FALLBACKS,
    /** Remembered outcomes across passes, keyed by question and guide stamp. */
    private val memo: EpgOutcomeMemo? = null,
    /** The guide stamp the memo answers are valid for. */
    private val guideKey: () -> String = { "" },
    /** Optional wall deadline for the whole staged batch (Batch A4). */
    private val deadlineMs: Long? = null,
    private val clockNanos: () -> Long = { System.nanoTime() },
) {

    /** What one question answered, and which stage answered it. */
    data class Hit(
        val rows: List<EpgProgramRow>,
        /** True when the index was empty and the scan ran. */
        val fallback: Boolean,
    )

    /**
     * One lookup question, decided before any query runs.
     *
     * Games ask the nickname terms and, only when those answer nothing, the
     * abbreviation pair. Tournaments have no abbreviation retry and no LIKE
     * scan: [abbreviationTerms] is null and [likeFallback] false.
     */
    data class Question(
        val terms: List<String>,
        val abbreviationTerms: List<String>? = null,
        /** False for a direct tournament lookup, which asks one FTS query. */
        val requireTwoTerms: Boolean = true,
        val likeFallback: Boolean = true,
    )

    /** One question's answer plus how many SQL lookups it actually issued. */
    data class StagedHit(
        val hit: Hit,
        val lookups: Int,
    )

    /** Per-pass lookup split for the diagnostics line (Batch A6). */
    data class Stats(
        val ftsCalls: Int,
        val ftsMs: Long,
        val ftsHits: Int,
        val ftsEmpty: Int,
        val likeCalls: Int,
        val likeMs: Long,
        val likeHits: Int,
        val likeEmpty: Int,
        val memoHits: Int,
        val slowestMs: Long,
        val slowestStage: String,
        val budgetExhausted: Boolean,
        val deadlineHit: Boolean,
    )

    private var fallbacksLeft = maxFallbacks
    private val ftsCalls = AtomicLong(0L)
    private val ftsMs = AtomicLong(0L)
    private val ftsHits = AtomicLong(0L)
    private val ftsEmpty = AtomicLong(0L)
    private val likeCalls = AtomicLong(0L)
    private val likeMs = AtomicLong(0L)
    private val likeHits = AtomicLong(0L)
    private val likeEmpty = AtomicLong(0L)
    private val memoHits = AtomicLong(0L)
    private val slowestMs = AtomicLong(0L)
    private val slowestStage = AtomicReference("")
    @Volatile
    private var budgetExhausted = false
    @Volatile
    private var deadlineHit = false

    /** Scans still allowed this pass; 0 means every further empty answer stays empty. */
    val fallbacksRemaining: Int get() = fallbacksLeft

    /** A new pass starts with a full scan budget and fresh diagnostics counters. */
    fun resetBudget() {
        fallbacksLeft = maxFallbacks
        ftsCalls.set(0L)
        ftsMs.set(0L)
        ftsHits.set(0L)
        ftsEmpty.set(0L)
        likeCalls.set(0L)
        likeMs.set(0L)
        likeHits.set(0L)
        likeEmpty.set(0L)
        memoHits.set(0L)
        slowestMs.set(0L)
        slowestStage.set("")
        budgetExhausted = false
        deadlineHit = false
    }

    fun stats(): Stats = Stats(
        ftsCalls = ftsCalls.get().toInt(),
        ftsMs = ftsMs.get(),
        ftsHits = ftsHits.get().toInt(),
        ftsEmpty = ftsEmpty.get().toInt(),
        likeCalls = likeCalls.get().toInt(),
        likeMs = likeMs.get(),
        likeHits = likeHits.get().toInt(),
        likeEmpty = likeEmpty.get().toInt(),
        memoHits = memoHits.get().toInt(),
        slowestMs = slowestMs.get(),
        slowestStage = slowestStage.get(),
        budgetExhausted = budgetExhausted,
        deadlineHit = deadlineHit,
    )

    suspend fun rows(terms: List<String>, limit: Int): Hit {
        // The FTS side needs two terms to be the AND-of-two-teams query it is;
        // one term would pull the guide's whole back catalogue in.
        if (terms.count { it.isNotBlank() } < 2) return Hit(emptyList(), fallback = false)
        val qKey = "rows|" + terms.joinToString("\u0001")
        val gKey = guideKey()
        memo?.get(qKey, gKey)?.let { hit ->
            memoHits.incrementAndGet()
            return hit
        }
        val found = runIndexed(terms, limit)
        if (found.isNotEmpty()) {
            val hit = Hit(found, fallback = false)
            memo?.put(qKey, gKey, hit)
            return hit
        }
        if (fallbacksLeft <= 0) {
            budgetExhausted = true
            return Hit(emptyList(), fallback = false)
        }
        fallbacksLeft--
        val scanned = runLike(terms, limit)
        val hit = Hit(scanned, fallback = true)
        memo?.put(qKey, gKey, hit)
        return hit
    }

    /**
     * Runs a pre-decided batch of questions in deterministic stages, at most
     * [maxParallel] SQL lookups at a time.
     *
     *   1. Nickname FTS for every asked question.
     *   2. Abbreviation FTS only where the nickname FTS was empty (games).
     *   3. LIKE fallbacks for questions where BOTH index stages were empty,
     *      allocated in question order with nickname before abbreviation, up to
     *      the pass's budget, and run bounded-parallel within each wave.
     *
     * Questions already remembered in [memo] for this guide stamp are answered
     * without a lookup, so a subset pass and the full pass that follows never
     * spend the same question's budget twice.
     *
     * If [deadlineMs] expires, the batch returns with the answers already in
     * hand (plus what fits in the current parallel wave) instead of holding the
     * matching pass for minutes; the next pass reconciles from the memo.
     *
     * Allocation and assembly are fixed by the input order; completion order
     * never reaches the caller. The returned list is aligned with [questions].
     */
    suspend fun rowsStaged(
        questions: List<Question>,
        limit: Int,
        maxParallel: Int = MAX_PARALLEL_LOOKUPS,
    ): List<StagedHit> {
        if (questions.isEmpty()) return emptyList()
        val size = questions.size
        val gKey = guideKey()
        fun memoKey(question: Question): String = buildString {
            append(question.terms.joinToString("\u0001"))
            append('|')
            append(question.abbreviationTerms?.joinToString("\u0001").orEmpty())
            append('|')
            append(question.requireTwoTerms)
            append('|')
            append(question.likeFallback)
        }
        val memoKeys = questions.map { memoKey(it) }
        val memoHitsByQuestion = arrayOfNulls<Hit>(size)
        if (memo != null) {
            for (i in 0 until size) {
                memo.get(memoKeys[i], gKey)?.let { hit ->
                    memoHitsByQuestion[i] = hit
                    memoHits.incrementAndGet()
                }
            }
        }
        fun pending(index: Int): Boolean = memoHitsByQuestion[index] == null
        fun twoTerms(terms: List<String>): Boolean = terms.count { it.isNotBlank() } >= 2
        fun usable(index: Int): Boolean {
            if (!pending(index)) return false
            val question = questions[index]
            return if (question.requireTwoTerms) {
                twoTerms(question.terms)
            } else {
                question.terms.any { it.isNotBlank() }
            }
        }

        val deadlineAtNanos = deadlineMs?.let { clockNanos() + it * 1_000_000L }
        fun remainingMs(): Long? {
            val at = deadlineAtNanos ?: return null
            return ((at - clockNanos()) / 1_000_000L).coerceAtLeast(0L)
        }
        fun canStart(): Boolean {
            if (deadlineHit) return false
            val remaining = remainingMs()
            if (remaining != null && remaining <= 0L) {
                deadlineHit = true
                return false
            }
            return true
        }

        val nicknameFts = arrayOfNulls<List<EpgProgramRow>>(size)
        val abbrFts = arrayOfNulls<List<EpgProgramRow>>(size)
        val nicknameLike = arrayOfNulls<List<EpgProgramRow>>(size)
        val abbrLike = arrayOfNulls<List<EpgProgramRow>>(size)
        val nicknameLikeRan = BooleanArray(size)
        val abbrLikeRan = BooleanArray(size)

        // Stage 1: every nickname FTS question, bounded parallel.
        val nicknameTargets = questions.indices.filter { usable(it) }
        val nicknameWave = parallelWave(nicknameTargets, maxParallel, remainingMs()) { index ->
            runIndexed(questions[index].terms, limit)
        }
        if (nicknameWave.second) deadlineHit = true
        nicknameWave.first.forEach { (index, rows) -> nicknameFts[index] = rows }
        for (i in 0 until size) if (nicknameFts[i] == null) nicknameFts[i] = emptyList()

        // Stage 2: abbreviation FTS where the nickname FTS answered nothing.
        val nicknameRows = nicknameFts.requireNoNulls()
        fun abbreviationWanted(index: Int): Boolean {
            val question = questions[index]
            val abbr = question.abbreviationTerms ?: return false
            return usable(index) &&
                nicknameRows[index].isEmpty() &&
                twoTerms(abbr)
        }
        val abbrTargets = if (canStart()) {
            questions.indices.filter { abbreviationWanted(it) }
        } else {
            emptyList()
        }
        val abbrWave = parallelWave(abbrTargets, maxParallel, remainingMs()) { index ->
            runIndexed(questions[index].abbreviationTerms.orEmpty(), limit)
        }
        if (abbrWave.second) deadlineHit = true
        abbrWave.first.forEach { (index, rows) -> abbrFts[index] = rows }
        for (i in 0 until size) if (abbrFts[i] == null) abbrFts[i] = emptyList()
        val abbreviationRows = abbrFts.requireNoNulls()

        // Stage 3: LIKE scans only where the nickname FTS AND the abbreviation
        // FTS both answered nothing (Batch A2). Allocation is deterministic:
        // nickname scans for the first questions the budget reaches, then
        // abbreviation scans only for those whose nickname scan came back empty.
        val likeCandidates = if (canStart()) {
            questions.indices.filter { i ->
                val question = questions[i]
                question.likeFallback &&
                    usable(i) &&
                    nicknameRows[i].isEmpty() &&
                    abbreviationRows[i].isEmpty()
            }
        } else {
            emptyList()
        }
        var budget = fallbacksLeft
        fun abbrScanWanted(index: Int): Boolean {
            val abbr = questions[index].abbreviationTerms ?: return false
            return twoTerms(abbr) && abbreviationRows[index].isEmpty()
        }
        val nickAllocated = ArrayList<Int>()
        for (index in likeCandidates) {
            if (budget <= 0) {
                budgetExhausted = true
                break
            }
            budget--
            nicknameLikeRan[index] = true
            nickAllocated.add(index)
        }
        val nickLikeWave = parallelWave(nickAllocated, maxParallel, remainingMs()) { index ->
            runLike(questions[index].terms, limit)
        }
        if (nickLikeWave.second) deadlineHit = true
        nickLikeWave.first.forEach { (index, rows) -> nicknameLike[index] = rows }
        val abbrAllocated = ArrayList<Int>()
        if (canStart()) {
            for (index in nickAllocated) {
                if (!abbrScanWanted(index)) continue
                if (nicknameLike[index].orEmpty().isNotEmpty()) continue
                if (budget <= 0) {
                    budgetExhausted = true
                    break
                }
                budget--
                abbrLikeRan[index] = true
                abbrAllocated.add(index)
            }
        }
        val abbrLikeWave = parallelWave(abbrAllocated, maxParallel, remainingMs()) { index ->
            runLike(questions[index].abbreviationTerms.orEmpty(), limit)
        }
        if (abbrLikeWave.second) deadlineHit = true
        abbrLikeWave.first.forEach { (index, rows) -> abbrLike[index] = rows }
        fallbacksLeft = budget

        for (i in 0 until size) {
            if (nicknameLike[i] == null) nicknameLike[i] = emptyList()
            if (abbrLike[i] == null) abbrLike[i] = emptyList()
        }

        val totalLookups = (ftsCalls.get() + likeCalls.get()).toInt()
        val perQuestion = IntArray(size)
        nicknameTargets.forEach { perQuestion[it]++ }
        abbrTargets.forEach { perQuestion[it]++ }
        // The pass sums the list, so only the sum has to equal the real count.
        // Stage 1/2 counts are attributed to their questions; the LIKE calls
        // (which are per-question in the serial path and batched in the parallel
        // one) are split deterministically over the asked questions.
        val pendingIndices = questions.indices.filter { pending(it) }
        if (pendingIndices.isNotEmpty()) {
            var remaining = totalLookups - perQuestion.sum()
            var cursor = 0
            while (remaining > 0) {
                perQuestion[pendingIndices[cursor % pendingIndices.size]]++
                remaining--
                cursor++
            }
        }

        return questions.indices.map { i ->
            memoHitsByQuestion[i]?.let { remembered ->
                return@map StagedHit(hit = remembered, lookups = 0)
            }
            val nicknameResult = when {
                nicknameRows[i].isNotEmpty() -> Hit(nicknameRows[i], fallback = false)
                nicknameLikeRan[i] -> Hit(nicknameLike[i].orEmpty(), fallback = true)
                else -> Hit(emptyList(), fallback = false)
            }
            val abbreviationResult = when {
                abbreviationRows[i].isNotEmpty() -> Hit(abbreviationRows[i], fallback = false)
                abbrLikeRan[i] -> Hit(abbrLike[i].orEmpty(), fallback = true)
                else -> Hit(emptyList(), fallback = false)
            }
            // Serial rule: a nickname answer (index or scan) stops before the
            // abbreviation retry; otherwise the abbreviation stage's answer is
            // used, its preferred rows and fallback flag unchanged.
            val selected = if (nicknameResult.rows.isNotEmpty()) nicknameResult else abbreviationResult
            // Remember only answers that finished every stage that could answer
            // them. On a deadline-truncated batch a positive hit is still final;
            // a negative is not, because its LIKE scan may never have run.
            val complete = !deadlineHit || selected.rows.isNotEmpty()
            if (memo != null && complete) {
                memo.put(memoKeys[i], gKey, selected)
            }
            StagedHit(hit = selected, lookups = perQuestion[i])
        }
    }

    /**
     * One bounded-parallel lookup wave. Results that finish before a deadline
     * are kept in [done] even when the wait times out, so the caller can publish
     * with the answers already in hand. Returns (completed results, timedOut).
     */
    private suspend fun parallelWave(
        targets: List<Int>,
        maxParallel: Int,
        timeoutMs: Long?,
        block: suspend (Int) -> List<EpgProgramRow>,
    ): Pair<Map<Int, List<EpgProgramRow>>, Boolean> {
        if (targets.isEmpty()) return emptyMap<Int, List<EpgProgramRow>>() to false
        val done = ConcurrentHashMap<Int, List<EpgProgramRow>>()
        val work: suspend () -> Unit = {
            parallelMap(targets, maxParallel) { index ->
                val rows = block(index)
                done[index] = rows
                rows
            }
            Unit
        }
        val timedOut = if (timeoutMs == null) {
            work()
            false
        } else {
            withTimeoutOrNull(timeoutMs.coerceAtLeast(1L)) { work() } == null
        }
        return done.toMap() to timedOut
    }

    private fun recordQuery(stage: String, ms: Long, rows: Int) {
        val calls = if (stage == STAGE_FTS) ftsCalls else likeCalls
        val totalMs = if (stage == STAGE_FTS) ftsMs else likeMs
        val hits = if (stage == STAGE_FTS) ftsHits else likeHits
        val empty = if (stage == STAGE_FTS) ftsEmpty else likeEmpty
        calls.incrementAndGet()
        totalMs.addAndGet(ms)
        if (rows > 0) hits.incrementAndGet() else empty.incrementAndGet()
        while (true) {
            val previous = slowestMs.get()
            if (ms <= previous) break
            if (slowestMs.compareAndSet(previous, ms)) {
                slowestStage.set(stage)
                break
            }
        }
    }

    private suspend fun runIndexed(terms: List<String>, limit: Int): List<EpgProgramRow> {
        val started = clockNanos()
        val rows = runCatchingCancellable { indexed(terms, limit) }.getOrDefault(emptyList())
        recordQuery(STAGE_FTS, (clockNanos() - started) / 1_000_000L, rows.size)
        return rows
    }

    private suspend fun runLike(terms: List<String>, limit: Int): List<EpgProgramRow> {
        val started = clockNanos()
        val rows = runCatchingCancellable { like(terms, limit) }.getOrDefault(emptyList())
        recordQuery(STAGE_LIKE, (clockNanos() - started) / 1_000_000L, rows.size)
        return rows
    }

    /** A bounded parallel map whose result order is the input order. */
    private suspend fun <T, R> parallelMap(
        items: List<T>,
        maxParallel: Int,
        block: suspend (T) -> R,
    ): List<R> = coroutineScope {
        val gate = Semaphore(maxParallel.coerceAtLeast(1))
        items.map { item ->
            async { gate.withPermit { block(item) } }
        }.awaitAll()
    }

    companion object {
        /** Scans one matching pass may spend on empty index answers. */
        const val MAX_LIKE_FALLBACKS = 20

        /**
         * SQLite read contention and low-end CPU set this bound. Four is the
         * deliberate middle: enough to hide per-query latency across a slate,
         * small enough not to starve the match thread or the database on a
         * 1.7 GB TV box. Not unbounded, not eight.
         */
        const val MAX_PARALLEL_LOOKUPS = 4

        private const val STAGE_FTS = "fts"
        private const val STAGE_LIKE = "like"
    }
}
