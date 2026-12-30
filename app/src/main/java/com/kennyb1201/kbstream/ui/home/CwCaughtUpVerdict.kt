package com.kennyb1201.kbstream.ui.home

/**
 * One caught-up verdict shared by every Continue Watching leg (spec 2026-12-29,
 * Batch A1/A3).
 *
 * Each leg used to decide "finished" with its own private rule: Simkl tally,
 * Trakt `completed`, BingeCat/MDBList episode sets, or a local all-aired check.
 * A complete-looking union built from an incomplete read then fell through to a
 * known pair and printed the last watched episode as "Next Up".
 *
 * Evidence is recorded under strong show keys (`tt...` and `tmdb:<n>` are the
 * same show), and every verdict is computed once for all legs. Missing
 * evidence is never proof that something is unwatched: it is UNKNOWN.
 */
internal enum class CaughtUpVerdictState {
    CAUGHT_UP,
    NOT_CAUGHT_UP,
    UNKNOWN
}

internal data class CaughtUpEvidence(
    val source: String,
    val idKeys: Set<String>,
    val watchedEpisodes: Set<Pair<Int, Int>> = emptySet(),
    val watchedCount: Int? = null,
    val totalCount: Int? = null,
    val notAiredCount: Int? = null,
    val lastAired: Pair<Int, Int>? = null,
    val traktCompleted: Boolean = false,
    val localAllAired: Boolean = false,
    val finaleWatched: Boolean = false,
    val incompleteLegs: Set<String> = emptySet()
)

internal data class CaughtUpVerdict(
    val state: CaughtUpVerdictState,
    val source: String,
    val watched: Int? = null,
    val total: Int? = null,
    val incompleteLegs: Set<String> = emptySet(),
    val reason: String = "insufficient-evidence",
    val unairedComing: Boolean = false
) {
    val caughtUp: Boolean get() = state == CaughtUpVerdictState.CAUGHT_UP
    val unknown: Boolean get() = state == CaughtUpVerdictState.UNKNOWN
    val label: String
        get() = when (state) {
            CaughtUpVerdictState.CAUGHT_UP -> "caught-up:$source"
            CaughtUpVerdictState.NOT_CAUGHT_UP -> "not-caught-up"
            CaughtUpVerdictState.UNKNOWN -> "unknown:$reason"
        }
}

/** Strong series show key: `parent:series:<imdb|tmdb form>`. */
internal fun cwStrongKey(rawId: String?): String? =
    upNextIdentifier(rawId)?.let { id -> "parent:series:$id" }

/** Strong show key for one raw id, or an empty set. */
internal fun cwStrongKeys(rawId: String?): Set<String> =
    setOfNotNull(cwStrongKey(rawId))

/** All strong show keys named by raw ids and/or a numeric TMDB id. */
internal fun cwStrongKeys(rawIds: Collection<String>): Set<String> =
    buildSet {
        rawIds.forEach { raw -> cwStrongKey(raw)?.let(::add) }
    }

internal fun cwStrongKeys(parentId: String?, tmdbId: Int): Set<String> =
    cwStrongKeys(
        listOfNotNull(
            parentId?.takeIf { it.isNotBlank() },
            tmdbId.takeIf { it > 0 }?.let { "tmdb:$it" }
        )
    )

internal fun cwStrongKeysForShow(imdbId: String?, tmdbId: Int?): Set<String> =
    cwStrongKeys(
        listOfNotNull(
            imdbId?.takeIf { it.isNotBlank() },
            tmdbId?.takeIf { it > 0 }?.let { "tmdb:$it" }
        )
    )

/**
 * In-memory evidence ledger for one Continue Watching build.
 *
 * Records are keyed by strong show id, replace the previous record from the
 * same source, and clear at each build so evidence cannot leak across shows or
 * profiles.
 */
internal class CwCaughtUpLedger {
    private val byKey = LinkedHashMap<String, MutableList<CaughtUpEvidence>>()

    @Synchronized
    fun record(evidence: CaughtUpEvidence) {
        if (evidence.idKeys.isEmpty()) return
        evidence.idKeys.forEach { key ->
            val records = byKey.getOrPut(key) { ArrayList() }
            val existing = records.indexOfFirst { it.source == evidence.source }
            if (existing >= 0) {
                records[existing] = evidence
            } else if (records.size < MAX_RECORDS_PER_SHOW) {
                records += evidence
            }
        }
    }

    @Synchronized
    fun removeSource(keys: Set<String>, source: String) {
        keys.forEach { key ->
            byKey[key]?.removeAll { it.source == source }
        }
    }

    @Synchronized
    fun clear() {
        byKey.clear()
    }

    @Synchronized
    fun evidenceFor(keys: Set<String>): List<CaughtUpEvidence> {
        if (keys.isEmpty()) return emptyList()
        val merged = LinkedHashMap<String, CaughtUpEvidence>()
        keys.forEach { key ->
            byKey[key].orEmpty().forEach { record ->
                merged["${record.source}|${record.idKeys.sorted().joinToString(",")}"] = record
            }
        }
        return merged.values.toList()
    }

    fun incompleteLegs(keys: Set<String>): Set<String> =
        evidenceFor(keys).flatMapTo(LinkedHashSet()) { it.incompleteLegs }

    fun furthestWatched(keys: Set<String>): Pair<Int, Int>? =
        evidenceFor(keys)
            .flatMap { it.watchedEpisodes }
            .maxWithOrNull(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })

    fun verdict(
        identityKeys: Set<String>,
        target: Pair<Int, Int>? = null,
        lastAired: Pair<Int, Int>? = null,
        totalAired: Int? = null,
        watchedAired: Int? = null,
        nextEpisodeIsUnaired: Boolean = false
    ): CaughtUpVerdict =
        sharedCaughtUpVerdict(
            identityKeys = identityKeys,
            evidence = evidenceFor(identityKeys),
            target = target,
            lastAired = lastAired,
            totalAired = totalAired,
            watchedAired = watchedAired,
            nextEpisodeIsUnaired = nextEpisodeIsUnaired
        )

    private companion object {
        const val MAX_RECORDS_PER_SHOW = 12
    }
}

/**
 * The one caught-up rule. Positive proof wins:
 *  - Simkl blob tally says every AIRED episode is watched (unaired exempt);
 *  - Trakt marks the show completed;
 *  - any leg's episode evidence includes the last aired episode (or the show's
 *    local history covers every aired episode);
 *  - the requested pair is at or behind the furthest watched pair;
 *  - totals say watched >= aired.
 *
 * When no proof exists, incomplete legs or null totals answer UNKNOWN, never
 * "not caught up" (null totals are not proof of an unwatched episode).
 */
internal fun sharedCaughtUpVerdict(
    identityKeys: Set<String>,
    evidence: List<CaughtUpEvidence>,
    target: Pair<Int, Int>? = null,
    lastAired: Pair<Int, Int>? = null,
    totalAired: Int? = null,
    watchedAired: Int? = null,
    nextEpisodeIsUnaired: Boolean = false
): CaughtUpVerdict {
    val relevant =
        if (identityKeys.isEmpty()) {
            evidence
        } else {
            evidence.filter { record ->
                record.idKeys.isEmpty() || record.idKeys.any { it in identityKeys }
            }
        }

    val watchedPairs = LinkedHashSet<Pair<Int, Int>>()
    var furthest: Pair<Int, Int>? = null
    var furthestSource: String? = null
    var lastAiredPair = lastAired
    var tallyWatched: Int? = null
    var tallyTotal: Int? = null
    var tallyNotAired: Int? = null
    var totalledWatched: Int? = watchedAired
    var totalledTotal: Int? = totalAired
    var proofSource: String? = null
    var proofReason = ""
    val incomplete = LinkedHashSet<String>()

    fun bump(pair: Pair<Int, Int>, source: String) {
        watchedPairs += pair
        if (furthest == null || pairAfter(pair, furthest!!)) {
            furthest = pair
            furthestSource = source
        }
    }

    relevant.forEach { record ->
        incomplete += record.incompleteLegs
        record.watchedEpisodes.forEach { pair -> bump(pair, record.source) }
        record.lastAired?.let { aired ->
            if (lastAiredPair == null || pairAfter(aired, lastAiredPair!!)) {
                lastAiredPair = aired
            }
        }
        if (record.source.startsWith("simkl") && record.totalCount != null) {
            tallyWatched = record.watchedCount ?: tallyWatched
            tallyTotal = record.totalCount
            tallyNotAired = record.notAiredCount ?: 0
        }
        if (record.watchedCount != null) totalledWatched = totalledWatched ?: record.watchedCount
        if (record.totalCount != null) totalledTotal = totalledTotal ?: record.totalCount
        if (record.traktCompleted && proofSource == null) {
            proofSource = "trakt-completed"
            proofReason = "trakt-completed"
        }
        if (record.localAllAired && proofSource == null) {
            proofSource = "local-all-aired"
            proofReason = "local-all-aired"
        }
        if (record.finaleWatched && proofSource == null) {
            proofSource = "${record.source}-finale"
            proofReason = "finale"
        }
    }

    val effectiveWatched = totalledWatched ?: tallyWatched ?: watchedPairs.size.takeIf { it > 0 }
    val effectiveTotal = totalledTotal ?: tallyTotal

    if (proofSource == null) {
        val airedTotal =
            tallyTotal?.let { total ->
                (total - (tallyNotAired ?: 0)).coerceAtLeast(0)
            }
        if (
            airedTotal != null &&
            airedTotal > 0 &&
            tallyWatched != null &&
            tallyWatched!! >= airedTotal
        ) {
            proofSource = "simkl-tally"
            proofReason = "watched>=aired"
        }
    }

    val finale = lastAiredPair
    if (proofSource == null && finale != null) {
        val finalePair = namedPair(finale)
        if (finalePair != null) {
            val source = relevant.firstOrNull { record ->
                record.finaleWatched || record.watchedEpisodes.any { it == finalePair }
            }?.source
            if (source != null || watchedPairs.any { it == finalePair }) {
                proofSource = "${source ?: "episodes"}-finale"
                proofReason = "finale"
            }
        }
    }

    if (proofSource == null && target != null && furthest != null) {
        val watchedHint = furthest!!
        if (!pairAfter(target, watchedHint)) {
            proofSource = furthestSource ?: "furthest-pair"
            proofReason = "target<=furthest-watched"
        }
    }

    if (proofSource == null && effectiveTotal != null && effectiveTotal > 0) {
        val watchedCount =
            totalledWatched ?: tallyWatched ?: watchedPairs.count { pair ->
                lastAiredPair == null || !pairAfter(pair, lastAiredPair!!)
            }
        if (watchedCount != null && watchedCount >= effectiveTotal) {
            proofSource = "totals"
            proofReason = "watched>=total"
        }
    }

    val proof = proofSource
    if (proof != null) {
        return CaughtUpVerdict(
            state = CaughtUpVerdictState.CAUGHT_UP,
            source = proof,
            watched = effectiveWatched,
            total = effectiveTotal,
            incompleteLegs = incomplete,
            reason = proofReason,
            unairedComing = nextEpisodeIsUnaired
        )
    }

    if (incomplete.isNotEmpty()) {
        return CaughtUpVerdict(
            state = CaughtUpVerdictState.UNKNOWN,
            source = "incomplete",
            watched = effectiveWatched,
            total = effectiveTotal,
            incompleteLegs = incomplete,
            reason = "incomplete-legs:${incomplete.sorted().joinToString("+")}"
        )
    }

    if (lastAiredPair == null && effectiveTotal == null) {
        return CaughtUpVerdict(
            state = CaughtUpVerdictState.UNKNOWN,
            source = "no-totals",
            watched = effectiveWatched,
            total = null,
            reason = "null-totals"
        )
    }

    return CaughtUpVerdict(
        state = CaughtUpVerdictState.NOT_CAUGHT_UP,
        source = "episodes",
        watched = effectiveWatched,
        total = effectiveTotal,
        reason = "unwatched-aired"
    )
}

/**
 * A4: whether a card from [sourceLeg] must run with counts-unknown.
 *
 * The incomplete-state guard degrades ONLY the failing leg's evidence, never
 * the whole fleet: a Trakt-answered card keeps Trakt counts while Simkl and
 * MDBList are parked. A local card is also affected by an unresolved id twin,
 * because that is the local read being incomplete. An unnamed source keeps the
 * old fail-closed behavior for any incomplete show.
 */
internal fun cwCountsUnknownForLeg(
    sourceLeg: String?,
    incompleteLegs: Set<String>
): Boolean {
    if (incompleteLegs.isEmpty()) return true
    val leg = sourceLeg?.trim()?.lowercase().orEmpty()
    if (leg.isEmpty()) return true
    if (leg in incompleteLegs) return true
    return leg == "local" && "twin" in incompleteLegs
}

private fun pairAfter(a: Pair<Int, Int>, b: Pair<Int, Int>): Boolean =
    a.first > b.first || (a.first == b.first && a.second > b.second)

private fun namedPair(pair: Pair<Int, Int>): Pair<Int, Int>? {
    val season = com.kennyb1201.kbstream.data.namedEpisodeNumber(pair.first) ?: return null
    val episode = com.kennyb1201.kbstream.data.namedEpisodeNumber(pair.second) ?: return null
    return season to episode
}
