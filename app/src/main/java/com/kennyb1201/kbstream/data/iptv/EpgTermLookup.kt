package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.iptv.db.EpgProgramRow
import com.kennyb1201.kbstream.data.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The sports hub's per-matchup guide lookup, in two stages.
 *
 * Stage one is the FTS index ([IptvRepository.searchProgramsByTitleTerms]),
 * which is what a scoreboard pass can afford to ask about every game: it is
 * indexed, so an empty answer costs nothing.
 *
 * Stage two is the `LIKE` scan ([IptvRepository.searchProgramsByTitleTermsLike]),
 * and it runs ONLY when the index answered nothing. That gate is the whole
 * design: a matchup the index served pays nothing at all, so this cannot widen
 * a match or add rows to a card that already found its feeds - it only covers
 * the branch where index coverage, not the guide, was the reason a row was
 * missing (Kenny, 2026-10-29: a STRONG guide row for Jets @ Lightning that the
 * hub never listed).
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

    private var fallbacksLeft = maxFallbacks

    /** Scans still allowed this pass; 0 means every further empty answer stays empty. */
    val fallbacksRemaining: Int get() = fallbacksLeft

    /** A new pass starts with a full scan budget. */
    fun resetBudget() {
        fallbacksLeft = maxFallbacks
    }

    suspend fun rows(terms: List<String>, limit: Int): Hit {
        // The FTS side needs two terms to be the AND-of-two-teams query it is;
        // one term would pull the guide's whole back catalogue in.
        if (terms.count { it.isNotBlank() } < 2) return Hit(emptyList(), fallback = false)
        val found = indexed(terms, limit)
        if (found.isNotEmpty()) return Hit(found, fallback = false)
        if (fallbacksLeft <= 0) return Hit(emptyList(), fallback = false)
        fallbacksLeft--
        return Hit(like(terms, limit), fallback = true)
    }

    /**
     * Runs a pre-decided batch of questions in three deterministic stages, at
     * most [maxParallel] SQL lookups at a time.
     *
     *   1. Nickname FTS for every asked question.
     *   2. Abbreviation FTS only where the nickname FTS was empty (games).
     *   3. LIKE fallbacks for the still-empty stages, allocated in question
     *      order with nickname before abbreviation, up to the pass's budget.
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
        fun twoTerms(terms: List<String>): Boolean = terms.count { it.isNotBlank() } >= 2
        fun usable(question: Question): Boolean =
            if (question.requireTwoTerms) twoTerms(question.terms) else question.terms.any { it.isNotBlank() }
        fun abbreviationAsked(index: Int, nicknameFts: Array<List<EpgProgramRow>>): Boolean {
            val question = questions[index]
            val abbr = question.abbreviationTerms ?: return false
            return usable(question) && nicknameFts[index].isEmpty() && twoTerms(abbr)
        }

        val lookups = AtomicInteger(0)
        suspend fun runIndexed(terms: List<String>): List<EpgProgramRow> {
            lookups.incrementAndGet()
            return runCatchingCancellable { indexed(terms, limit) }.getOrDefault(emptyList())
        }
        suspend fun runLike(terms: List<String>): List<EpgProgramRow> {
            lookups.incrementAndGet()
            return runCatchingCancellable { like(terms, limit) }.getOrDefault(emptyList())
        }

        val nicknameFts = arrayOfNulls<List<EpgProgramRow>>(size)
        val abbrFts = arrayOfNulls<List<EpgProgramRow>>(size)
        val nicknameLike = arrayOfNulls<List<EpgProgramRow>>(size)
        val abbrLike = arrayOfNulls<List<EpgProgramRow>>(size)
        val nicknameLikeRan = BooleanArray(size)
        val abbrLikeRan = BooleanArray(size)

        // Stage 1: every nickname FTS question, bounded parallel.
        val nicknameTargets = questions.indices.filter { usable(questions[it]) }
        parallelMap(nicknameTargets, maxParallel) { index ->
            runIndexed(questions[index].terms)
        }.forEachIndexed { at, rows -> nicknameFts[nicknameTargets[at]] = rows }
        for (i in 0 until size) if (nicknameFts[i] == null) nicknameFts[i] = emptyList()

        // Stage 2: abbreviation FTS where the nickname FTS answered nothing.
        val nicknameRows = nicknameFts.requireNoNulls()
        val abbrTargets = questions.indices.filter { abbreviationAsked(it, nicknameRows) }
        parallelMap(abbrTargets, maxParallel) { index ->
            runIndexed(questions[index].abbreviationTerms.orEmpty())
        }.forEachIndexed { at, rows -> abbrFts[abbrTargets[at]] = rows }
        for (i in 0 until size) if (abbrFts[i] == null) abbrFts[i] = emptyList()

        val abbreviationRows = abbrFts.requireNoNulls()

        // Stage 3: LIKE scans. When the whole potential set fits the pass
        // budget, nickname scans run parallel, then abbreviation scans only for
        // the cases the serial pass would reach (nickname scan empty, abbr FTS
        // empty). When the budget can cut the tail, run the exact serial order:
        // per matchup nickname before abbreviation, so a nickname scan that
        // answers cannot spend a scan the next matchup needs.
        val likeCandidates = questions.indices.filter { i ->
            val question = questions[i]
            question.likeFallback && usable(question) && nicknameRows[i].isEmpty()
        }
        val potentialLikes = likeCandidates.sumOf { i ->
            val abbr = questions[i].abbreviationTerms
            1 + if (abbr != null && twoTerms(abbr) && abbreviationRows[i].isEmpty()) 1 else 0
        }
        if (fallbacksLeft >= potentialLikes) {
            val nickTargets = likeCandidates
            fallbacksLeft -= nickTargets.size
            nickTargets.forEach { nicknameLikeRan[it] = true }
            parallelMap(nickTargets, maxParallel) { index ->
                runLike(questions[index].terms)
            }.forEachIndexed { at, rows ->
                nicknameLike[nickTargets[at]] = rows
            }
            val abbrTargets = likeCandidates.filter { i ->
                val abbr = questions[i].abbreviationTerms
                nicknameLike[i].orEmpty().isEmpty() &&
                    abbr != null && twoTerms(abbr) && abbreviationRows[i].isEmpty()
            }
            fallbacksLeft -= abbrTargets.size
            abbrTargets.forEach { abbrLikeRan[it] = true }
            parallelMap(abbrTargets, maxParallel) { index ->
                runLike(questions[index].abbreviationTerms.orEmpty())
            }.forEachIndexed { at, rows ->
                abbrLike[abbrTargets[at]] = rows
            }
        } else {
            for (i in likeCandidates) {
                if (fallbacksLeft <= 0) break
                fallbacksLeft--
                nicknameLikeRan[i] = true
                val rows = runLike(questions[i].terms)
                nicknameLike[i] = rows
                val abbr = questions[i].abbreviationTerms
                if (rows.isEmpty() && abbr != null && twoTerms(abbr) && abbreviationRows[i].isEmpty() && fallbacksLeft > 0) {
                    fallbacksLeft--
                    abbrLikeRan[i] = true
                    abbrLike[i] = runLike(abbr)
                }
            }
        }
        for (i in 0 until size) {
            if (nicknameLike[i] == null) nicknameLike[i] = emptyList()
            if (abbrLike[i] == null) abbrLike[i] = emptyList()
        }

        val totalLookups = lookups.get()
        val perQuestion = IntArray(size)
        nicknameTargets.forEach { perQuestion[it]++ }
        abbrTargets.forEach { perQuestion[it]++ }
        // The pass sums the list, so only the sum has to equal the real count.
        // Stage 1/2 counts are attributed to their questions; the LIKE calls
        // (which are per-question in the serial path and batched in the parallel
        // one) are split deterministically over the asked questions.
        if (size > 0) {
            var remaining = totalLookups - perQuestion.sum()
            var cursor = 0
            while (remaining > 0) {
                perQuestion[cursor % size]++
                remaining--
                cursor++
            }
        }
        return questions.indices.map { i ->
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
            StagedHit(hit = selected, lookups = perQuestion[i])
        }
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
    }
}
