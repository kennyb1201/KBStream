package com.kennyb1201.kbstream.data.tmdb

import android.content.Context
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.crew.isWriterFamilyJob
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.library.isDisliked
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.sync.KidsMode
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * The one recommendation engine behind both recommendation surfaces.
 *
 * "More Like This" on Detail and "Because You Watched" at the end of a
 * playback used to be two different engines: Detail showed TMDB's own
 * `recommendations` list and nothing else, while the player blended four
 * signals of its own. Two engines meant two relevance rules, two places to fix
 * the same "why is this here?" report, and a player row that could suggest a
 * title Detail would never show.
 *
 * This file owns the blend. The tiers, the scoring, the ranking, the watched
 * handling, the kids ceiling and the reason labels all live here once; each
 * surface supplies only what is genuinely its own (the seed, how many picks it
 * paints, whether the franchise tier belongs, and whether a watched title is
 * dropped or pushed to the tail).
 *
 * The tiers, in weight order:
 *
 *  1. SAME FRANCHISE (100) - the seed's TMDB collection, release-date ordered,
 *     so the next entry of the saga leads. BYW only: on Detail the Collections
 *     rail sits directly above More Like This and already carries the saga, so
 *     repeating it there would double the same six posters.
 *  2. SAME KEY CREATIVES (60) - other works by the director(s), the writers and
 *     the top-billed cast, ranked by rating weight rather than popularity.
 *  3. TMDB RECOMMENDATIONS (30) - TMDB's own content engine.
 *  4. SAME KEYWORDS (25) - the seed's own TMDB keywords, five of them.
 *  5. `/similar` (15) - TMDB's similarity endpoint, fetched ONLY when tiers 1-4
 *     cannot fill the row: before gating when the raw assembly is short, or
 *     after gating when the ceiling emptied it (see [blendWalkWithBackfill] and
 *     the post-gate fill in [buildRecommendationBlend]).
 *
 * A candidate that several tiers agree on outscores one only a single tier
 * knows, which is what makes the row read like a recommendation rather than a
 * keyword dump, and each pick carries one short reason derived from the signal
 * that actually matched it.
 */

/**
 * How many picks the credits row fills in.
 *
 * The row is a wrap-content set of cards packed to the left inside a panel that
 * owns the whole screen's width in the end-credits arrangement, so a count one
 * short of the line shows up as a blank slot at the end rather than as slack.
 * Six left a visible gap, and so did seven (field 2026-10-30: "there's a blank
 * space at the end where another suggestion could fit"); eight fills the line at
 * the full 108 x 162dp poster. A panel narrower than that simply scrolls - the
 * cards are chained RIGHT/LEFT, so nothing in the row is out of reach.
 */
internal const val BYW_PICK_COUNT = 8

/**
 * How many gated survivors BYW retains behind its first row: enough for hide
 * replacement and the More picks pages without another blend.
 */
internal const val BYW_POOL_COUNT = BYW_PICK_COUNT * 3

/**
 * How many survivors the kids walk aims to hand the ceiling: twice the row, so
 * candidates the ceiling turns away still leave room for the row to fill.
 *
 * A pool that gates short even at this depth is walked past for another pool of
 * the same size rather than accepted as a short row - see
 * [blendWalkWithBackfill], which is what turned the field report's four-poster
 * documentary row into the eight it had been built for.
 */
internal const val BYW_KIDS_CERT_POOL = BYW_PICK_COUNT * 2

/** Animation (16) and Family (10751): the two genres a kids title's picks should
 * come from when the finished title is one of them. */
internal val BYW_KIDS_GENRES = setOf(16, 10751)

/** Ceiling on one candidate's certification fetch (see [blendKidsGate]). */
internal const val BYW_CERT_TIMEOUT_MS = 4_000L

/** One tier of the blend, and what agreeing with it is worth. */
internal enum class BlendTier(val weight: Int) {
    FRANCHISE(100),
    CREATIVES(60),
    RECOMMENDATIONS(30),
    KEYWORDS(25),
    SIMILAR(15)
}

/** Which slot of the seed's credits a matched person came from. */
internal enum class BlendCreditRole {
    DIRECTOR,
    WRITER,
    CAST,
    GUEST
}

/** What kind of match produced a pick's reason line. */
internal enum class BlendReasonKind {
    SAME_SERIES,
    DIRECTED_BY,
    WRITTEN_BY,
    STARRING,
    GUEST_STARRING,
    SIMILAR_THEME,
    SIMILAR_TO
}

/**
 * Only-show-language predicate: null filter passes everything; unknown language
 * passes; a known original language must match the filter (case-insensitive).
 */
internal fun blendLanguageAllowed(originalLanguage: String?, browseLanguage: String?): Boolean {
    val filter = browseLanguage?.trim()?.takeIf { it.isNotBlank() } ?: return true
    val original = originalLanguage?.trim()
    return original.isNullOrEmpty() || original.equals(filter, ignoreCase = true)
}

/**
 * Seed people order: episode director/writer, title director/writer/top cast,
 * then episode guests. Caps title 4 + episode 4, dedupe strongest role.
 */
internal fun assembleBlendSeedPeople(
    titlePeople: List<BlendPerson>,
    episodePeople: List<BlendPerson>
): List<BlendPerson> {
    val title = titlePeople.distinctBy { it.id }.take(4)
    val episodeCreatives = episodePeople
        .filter { it.role != BlendCreditRole.GUEST }
        .distinctBy { it.id }
    val episodeGuests = episodePeople
        .filter { it.role == BlendCreditRole.GUEST }
        .distinctBy { it.id }
    val episode = (episodeCreatives + episodeGuests).distinctBy { it.id }
        .take(4)
        .let { selected ->
            val guests = selected.filter { it.role == BlendCreditRole.GUEST }.take(2)
            selected.filter { it.role != BlendCreditRole.GUEST } + guests
        }
        .distinctBy { it.id }
        .take(4)
    return (
        episode.filter { it.role != BlendCreditRole.GUEST } +
            title +
            episode.filter { it.role == BlendCreditRole.GUEST }
        ).distinctBy { it.id }.take(8)
}

/**
 * One pick's reason, as data rather than an English sentence. Renderers resolve
 * [kind] and [argument] through localized string resources at paint time.
 */
internal data class BlendReason(
    val kind: BlendReasonKind,
    val argument: String? = null
)

/** Resolves a structured blend reason with the current context's resources. */
internal fun BlendReason.render(context: Context): String = when (kind) {
    BlendReasonKind.SAME_SERIES -> context.getString(R.string.byw_reason_same_series)
    BlendReasonKind.DIRECTED_BY ->
        context.getString(R.string.byw_reason_directed_by, argument.orEmpty())

    BlendReasonKind.WRITTEN_BY ->
        context.getString(R.string.byw_reason_written_by, argument.orEmpty())

    BlendReasonKind.STARRING ->
        context.getString(R.string.byw_reason_starring, argument.orEmpty())

    BlendReasonKind.GUEST_STARRING ->
        context.getString(R.string.byw_reason_guest_starring, argument.orEmpty())

    BlendReasonKind.SIMILAR_THEME ->
        context.getString(R.string.byw_reason_similar_theme, argument.orEmpty())

    BlendReasonKind.SIMILAR_TO ->
        context.getString(R.string.byw_reason_similar_to, argument.orEmpty())
}

/** One person of the seed's own credits, with the role they are credited in. */
internal data class BlendPerson(
    val id: Int,
    val name: String,
    val role: BlendCreditRole
)

/**
 * One blended pick: everything a card and the PLAY handoff need, plus the one
 * reason line the card shows.
 *
 * Paths, not URLs: More Like This feeds a `TmdbRecommendationItem`, which is
 * also the shape the detail payload's own recommendations come in, and the
 * player builds its poster/backdrop URLs from the paths the same way it always
 * has.
 */
internal data class BlendPick(
    val tmdbId: Int,
    val type: String,
    val name: String,
    val posterPath: String?,
    val backdropPath: String? = null,
    val overview: String? = null,
    val releaseDate: String? = null,
    val firstAirDate: String? = null,
    val voteAverage: Double? = null,
    val genreIds: List<Int>? = null,
    /** The title's original language, for the only-show-language gate. */
    val originalLanguage: String? = null,
    /** One structured reason for the card, never null in a rail. */
    val reason: BlendReason? = null,
    /** The resolved IMDB id, for the PLAY handoff. */
    var imdbId: String? = null
)

/**
 * One scored candidate.
 *
 * [tiers] is every tier that knows this title (a title can be both a franchise
 * entry and a director's credit), [people] the seed people whose credits
 * include it, and [keywordIds] the seed keywords that produced it - the three
 * quantities the score and the reason label are built from.
 *
 * [genreIds] is what the candidate's own list endpoint carried. Null means "not
 * known", never "neither": the franchise and keyword tiers ship no genres, and
 * an unknown genre set is scored as no overlap rather than a penalty.
 */
internal data class BlendCandidate(
    val pick: BlendPick,
    val score: Int,
    val order: Int,
    val genreIds: List<Int>? = null,
    val tiers: Set<BlendTier> = emptySet(),
    val people: List<BlendPerson> = emptyList(),
    val keywordIds: List<Int> = emptyList(),
    val keywordNames: List<String> = emptyList(),
    /** Company / network ids from a cache-first detail enrichment, if any. */
    val companyIds: Set<Int> = emptySet(),
    val networkIds: Set<Int> = emptySet()
)

/** What a watched title means on one surface. */
internal enum class BlendWatchedMode {
    /** Because You Watched: a watched title is gone from the row. */
    DROP,

    /** More Like This: a watched title stays, pushed to the tail of the rail. */
    DEMOTE,

    /**
     * Home's "Top Picks for You" row: a title the profile has COMPLETED is gone
     * from the row, while one it has merely started stays (badged), because a
     * row built from finished titles should not spend its slots re-offering a
     * show already in progress - and it must not hide one either, since the
     * viewer is still watching it.
     *
     * The distinction is exactly the two watched sets: the completed one drops,
     * the partial one does not (see the partial-set handling in
     * [buildRecommendationBlend]). Every other dropping surface treats both as
     * watched, which is what [DROP] keeps.
     */
    DROP_COMPLETED
}

/** Everything a surface has to say about its own rail. */
internal data class BlendParams(
    val context: Context,
    val repo: TmdbRepository,
    val detail: TmdbDetail,
    /** Normalized: "movie" or "series". */
    val mediaType: String,
    val seedName: String,
    val pickCount: Int,
    /** How many ranked survivors to return; defaults to the row's own size. */
    val poolCount: Int = pickCount,
    val includeFranchise: Boolean,
    val watchedMode: BlendWatchedMode,
    /** The active profile's kids ceiling, or null for an ordinary profile. */
    val kidsMaxAge: Int? = null,
    /** The profile's only-show-language code, or null when the rule is off. */
    val browseLanguage: String? = null,
    /** Finished-episode creatives and guests, in payload order; empty on a miss. */
    val episodePeople: List<BlendPerson> = emptyList(),
    /** True when the blend itself must drop hidden titles (BYW). */
    val dropHidden: Boolean = false,
    /**
     * The viewer's taste signals for this profile, when the surface has them.
     *
     * Default-empty, so a caller that knows nothing about taste blends exactly
     * as it did before the signals existed. On a SINGLE-seed blend its one
     * effect is the dislike drop (a title thumbed down is never recommended
     * back): a liked title is deliberately not boosted here, because the viewer
     * is already looking at one title and boosting its liked neighbours would
     * be a second, unasked ranking. The liked-side steering - the seed ordering
     * and the multi-seed overlap bonus - belongs to the multi-seed merge that
     * builds Home's Top Picks row ([mergeTopPicksSeeds]), which is where several
     * liked neighbourhoods are added up rather than one.
     */
    val taste: TasteSignals.Snapshot = TasteSignals.Snapshot(),
    /**
     * The profile's affinity snapshot, when the caller has one.
     *
     * Default-null, so a build that knows nothing about affinities ranks exactly
     * as it did before the profile existed - and a profile with no explicit
     * signal is [TasteProfile.EMPTY], which the bonus treats the same way
     * (byte-identical picks, order and reasons). Where it does have entries its
     * one effect is [affinityBonus]: a bounded bonus per candidate, applied to
     * the score that ranks and before the per-tier cap selects. The snapshot's
     * seed leave-out belongs to the BUILDER, not the caller, so no surface can
     * forget it (see the note in [buildRecommendationBlend]).
     */
    val profile: TasteProfile? = null,
    /**
     * The certification lookup the kids gate injects, so this file stays free
     * of Android and of the repository's caching policy.
     */
    val certify: (suspend (BlendCandidate) -> String?)? = null
)

/**
 * Weighted-rating rank (IMDB-style) for one credit of a person: the rating
 * blended toward a 6.5 prior worth 200 votes. Ranking by `popularity` is how
 * "Because you watched Ted Lasso" filled up with talk shows - a guest spot on a
 * nightly show is very popular but rates ~5-6, so it outranked the scripted
 * work the actor is actually known for.
 */
internal fun personCreditRank(credit: TmdbPersonCredit): Double {
    val votes = (credit.voteCount ?: 0).coerceAtLeast(0).toDouble()
    val average = credit.voteAverage ?: 0.0
    return (average * votes + 6.5 * 200.0) / (votes + 200.0)
}

/**
 * True when a credit is the person appearing as themselves rather than playing
 * a role: talk and award shows, documentaries, archive-footage cameos. TMDB
 * credits these as "Himself" / "Herself" / "Self - Guest" / "(1998) (archive
 * footage)". Without this a person's four slots go to guest appearances.
 */
internal fun isSelfAppearance(character: String?): Boolean {
    val role = character?.lowercase()?.trim().orEmpty()
    if (role.isEmpty()) return false
    if (role.contains("archive footage")) return true
    return role.startsWith("self") ||
        role.startsWith("himself") ||
        role.startsWith("herself") ||
        role.startsWith("themselves")
}

/**
 * Actor Batch H1 / Decision 4: the ONE talk/self definition consumed by BYW and
 * Actor. It is the BYW genre gate ([keepRecommendedGenre]) plus the
 * Self/Himself/Herself role check ([isSelfAppearance]): no second keyword list.
 * BYW drops these credits (unless its seed is itself unscripted); Actor demotes
 * them below acting/directing work while still painting them in the rail.
 */
internal fun isTalkOrSelfCredit(
    genreIds: List<Int>?,
    character: String?,
    parentIsUnscripted: Boolean = false
): Boolean = !keepRecommendedGenre(genreIds, parentIsUnscripted) || isSelfAppearance(character)

/**
 * The blend's score: the sum of the tiers that know the candidate, plus a
 * capped bonus per extra signal it shares with the seed.
 *
 * Two people on one title is worth 10, three or more is worth 20; the same for
 * keywords and for genres. A candidate's FIRST match of a kind is free, so a
 * single-signal title scores exactly its tier weight - which is what keeps the
 * tier order (franchise > creatives > recommendations > keywords > similar)
 * intact while letting a title several tiers agree on climb above a title only
 * one of them knows.
 */
internal fun blendScore(candidate: BlendCandidate, seedGenreIds: Set<Int>): Int {
    var score = candidate.tiers.sumOf { it.weight }
    val sharedPeople = candidate.people.map { it.id }.distinct().size
    val sharedKeywords = candidate.keywordIds.distinct().size
    val sharedGenres = candidate.genreIds.orEmpty().count { it in seedGenreIds }
    score += 10 * (sharedPeople - 1).coerceIn(0, 2)
    score += 5 * (sharedKeywords - 1).coerceIn(0, 2)
    score += 5 * (sharedGenres - 1).coerceIn(0, 2)
    return score
}

/**
 * Is this candidate already watched, as far as the app can tell?
 *
 * Pure, so the rule is tested directly instead of through two screens. Every
 * flavor the app stores a title under is asked, cheapest first:
 *
 *  1. the TMDB flavor - `tmdb:<n>` and the bare digits - needs no lookup at
 *     all, and it is the flavor a route files history under whenever the IMDB
 *     bridge did not resolve (`PlaybackHistoryIds.canonicalParentId` keeps the
 *     route's own id when resolution times out or answers nothing);
 *  2. the resolved IMDB id, forward;
 *  3. the reverse direction: a history row filed under `tt...` names this
 *     candidate's TMDB id;
 *  4. the merged tracker/menu state the rest of the app badges from, under
 *     either flavor.
 *
 * A lookup that never ran or failed contributes nothing, so it can never read
 * as "watched" - and it can never clear a hit either, which is the whole point
 * of testing the TMDB flavor first.
 */
internal fun blendWatched(
    candidateTmdbId: Int,
    mediaType: String,
    imdbId: String?,
    localHistory: Set<String>,
    reverseHistoryTmdbIds: Set<Int>,
    repoWatchedKeys: Set<String>,
    repoPartialKeys: Set<String>
): Boolean {
    if (localHistory.contains("tmdb:$candidateTmdbId")) return true
    if (localHistory.contains("$candidateTmdbId")) return true
    if (imdbId != null && localHistory.contains(imdbId)) return true
    if (candidateTmdbId in reverseHistoryTmdbIds) return true
    val tmdbKey = WatchedStatusKeys.key("tmdb:$candidateTmdbId", mediaType)
    if (tmdbKey in repoWatchedKeys || tmdbKey in repoPartialKeys) return true
    if (WatchedStatusKeys.key("$candidateTmdbId", mediaType) in repoWatchedKeys) return true
    if (imdbId != null) {
        val imdbKey = WatchedStatusKeys.key(imdbId, mediaType)
        if (imdbKey in repoWatchedKeys || imdbKey in repoPartialKeys) return true
    }
    return false
}

/** The highest-weight tier a candidate belongs to, or null when it has none. */
internal fun BlendCandidate.strongestTier(): BlendTier? =
    tiers.maxByOrNull { it.weight }

/**
 * The blend's score PLUS whatever the taste profile is worth to this candidate -
 * the number that actually ranks, and the number [BlendCandidate.score] carries
 * once a build has set it.
 *
 * A null [affinity] is the pre-profile build, unchanged. The floor at zero is
 * the profile's own rule: a negative affinity is a demotion, never a veto, so a
 * candidate the profile leans away from sinks in the row and is never dropped
 * by it (the only vetoes remain the watched drop, the disliked-title drop, the
 * hidden drop and the kids ceiling).
 */
internal fun blendTotalScore(
    candidate: BlendCandidate,
    seedGenreIds: Set<Int>,
    affinity: ((BlendCandidate) -> Int)? = null
): Int {
    val base = blendScore(candidate, seedGenreIds)
    if (affinity == null) return base
    return (base + affinity(candidate)).coerceAtLeast(0)
}

/**
 * Highest score first; ties go to the candidate whose strongest tier is
 * earlier, then to source order (first seen wins).
 *
 * Franchise candidates are added in release-date order, so saga entries at
 * equal scores keep the "next entry first" order without a special case - and
 * an additive bonus may legitimately move a later entry ahead when it really
 * does share more signals with the seed.
 *
 * [affinity] is the profile bonus (see [blendTotalScore]). It ranks, and that
 * is all it does here: the tier a candidate belongs to is untouched, so the
 * per-tier cap in [blendSelect] still cuts the row exactly as before - the
 * profile reorders candidates within the cap rather than breaking it. The
 * bonus is applied before that cut, because the cap walks the ranked list.
 */
internal fun blendRank(
    candidates: List<BlendCandidate>,
    seedGenreIds: Set<Int>,
    affinity: ((BlendCandidate) -> Int)? = null
): List<BlendCandidate> = candidates.sortedWith(
    compareByDescending<BlendCandidate> { blendTotalScore(it, seedGenreIds, affinity) }
        .thenByDescending { it.strongestTier()?.weight ?: 0 }
        .thenBy { it.order }
)

/**
 * Selects the picks: at most `ceil(pickCount / 2)` per strongest tier, then a
 * second pass that fills any remaining slots ignoring the caps.
 *
 * The cap is what stops a franchise-heavy seed from turning the whole row into
 * saga entries, and the second pass is what stops the cap from producing a
 * short row while candidates remain. Selection counts a multi-signal candidate
 * once, under its strongest tier.
 */
internal fun blendSelect(
    ranked: List<BlendCandidate>,
    pickCount: Int
): List<BlendCandidate> {
    if (pickCount <= 0) return emptyList()
    val cap = (pickCount + 1) / 2
    val firstPass = LinkedHashSet<Int>()
    val perTier = mutableMapOf<BlendTier, Int>()
    ranked.forEachIndexed { index, candidate ->
        if (firstPass.size >= pickCount) return@forEachIndexed
        val tier = candidate.strongestTier() ?: return@forEachIndexed
        if ((perTier[tier] ?: 0) < cap) {
            perTier[tier] = (perTier[tier] ?: 0) + 1
            firstPass += index
        }
    }
    val chosen = firstPass.toMutableSet()
    if (chosen.size < pickCount) {
        ranked.forEachIndexed { index, _ ->
            if (chosen.size >= pickCount) return@forEachIndexed
            chosen += index
        }
    }
    // Back into ranked order, whatever path each slot arrived by.
    return chosen.sorted().take(pickCount).map { ranked[it] }
}

/**
 * The kids ceiling's cheap pre-filter: when the seed itself is Animation (16) or
 * Family (10751), a candidate sharing NEITHER genre is obviously not the same
 * kind of thing the child was watching, so it is dropped before anything is
 * spent certifying it.
 *
 * A pre-filter, not the gate - the certification decides. Candidates whose
 * genres are unknown are kept: "unknown" is not "neither".
 */
internal fun blendKidsGenrePool(
    candidates: List<BlendCandidate>,
    parentGenreIds: List<Int>
): List<BlendCandidate> {
    if (parentGenreIds.none { it in BYW_KIDS_GENRES }) return candidates
    return candidates.filter { candidate ->
        val genres = candidate.genreIds
        genres.isNullOrEmpty() || genres.any { it in BYW_KIDS_GENRES }
    }
}

/**
 * The kids ceiling's gate over an already-scored, already-filtered list:
 * certify every candidate concurrently and keep the ones the profile's ceiling
 * allows, in the order they arrived.
 *
 * A GATE, not a selector: the row is cut by [blendSelect] afterwards, so the
 * per-tier cap still applies to a kids row. Fewer survivors than the row needs
 * is backfilled by walking further down the ranked list under this same gate
 * (see [blendWalkWithBackfill]) - never with content above the ceiling, because
 * the whole point of the ceiling is that the alternative is worse than a gap.
 * When the ranked list runs out the row is simply shorter.
 *
 * A null ceiling is not this profile's business: the list comes back exactly as
 * it went in and [certify] is never called, which is what keeps an ordinary
 * profile's row identical - and free of certification requests.
 */
internal suspend fun blendKidsGate(
    candidates: List<BlendCandidate>,
    kidsMaxAge: Int?,
    certify: suspend (BlendCandidate) -> String?
): List<BlendCandidate> {
    if (kidsMaxAge == null) return candidates
    return coroutineScope {
        val ratings = candidates
            .map { candidate ->
                async(Dispatchers.IO) {
                    // A lookup that fails or runs out of time reads as
                    // "unrated", which KidsMode.allowed resolves with its
                    // known-unknown rule: one unresolvable certification must
                    // not take the whole row down with it.
                    runCatchingCancellable { certify(candidate) }.getOrNull()
                }
            }
            .awaitAll()
        candidates
            .filterIndexed { index, _ -> KidsMode.allowed(kidsMaxAge, ratings[index]) }
    }
}

/**
 * The pool selection runs on: the first walk's survivors, plus - when the gates
 * leave fewer of them than the row needs - a resumed walk past the point the
 * first one stopped, under the very same rules.
 *
 * The wheel this fixes (field 2026-11-01, TV, kids profile): a documentary's
 * end-credits row stopped at four. Nothing was wrong with the panel or its
 * width - the blend had the answer and lost it to the ceiling. The walk hands
 * the ceiling twice the row and stops there; the cert gate then turns most of
 * those away (a documentary seed does not narrow the genre pool, and an unrated
 * title is dropped on any strict ceiling), and selection only ever saw those
 * sixteen. Ranked candidates past the sixteenth - already scored, already
 * sitting in memory - were never examined, so a pool that gated down to four
 * stayed four while the answer was one page further down the same list.
 *
 * [survive] is the surface's own per-candidate rule (the watched drop, its
 * resolve, the demote bookkeeping) and [gate] is its ceiling. Both are injected
 * rather than reimplemented here, which is what makes "the same gates in the
 * same order" structural instead of a promise: there is one implementation of
 * each, and both walks call it.
 *
 * The resumed walk examines at most `pickCount * 2` further candidates - the
 * same headroom the first walk takes, because gate rejections are exactly why
 * it is not one candidate per missing slot. It stops on the first of: the gated
 * pool reaching [pickCount], the ranked list running out, or that bound. No
 * gate is relaxed to fill a slot: when the list is exhausted the row is as long
 * as the profile's own rules allow, and that is the answer.
 */
internal suspend fun blendWalkWithBackfill(
    ranked: List<BlendCandidate>,
    walkTarget: Int,
    pickCount: Int,
    survive: suspend (BlendCandidate) -> Boolean,
    gate: suspend (List<BlendCandidate>) -> List<BlendCandidate>
): List<BlendCandidate> {
    if (pickCount <= 0 || walkTarget <= 0) return emptyList()

    val survivors = ArrayList<BlendCandidate>(walkTarget)
    var index = 0
    while (index < ranked.size && survivors.size < walkTarget) {
        val candidate = ranked[index]
        index++
        if (survive(candidate)) survivors += candidate
    }
    val pool = gate(survivors)
    if (pool.size >= pickCount) return pool

    // Still short after the gates. Resume from exactly where the first walk
    // stopped, so no candidate is examined twice - a candidate is where the
    // resolve calls in [survive] are spent.
    val batch = ArrayList<BlendCandidate>(pickCount * 2)
    val end = minOf(ranked.size, index + pickCount * 2)
    while (index < end) {
        val candidate = ranked[index]
        index++
        if (survive(candidate)) batch += candidate
    }
    if (batch.isEmpty()) return pool
    // Gated as its own batch: the ceiling's answer is per candidate and does
    // not depend on the rest of the list, so this is the same gate, not a
    // second one.
    return pool + gate(batch)
}

/**
 * The reason line one pick shows, from the signals that actually matched it.
 *
 * Precedence is franchise, then the first matched person in the seed's own
 * credits order (director, then writer, then cast), then the first matched
 * keyword, then the seed itself. A name is only ever a source the candidate
 * really matched through - never free text.
 */
internal fun blendReason(
    candidate: BlendCandidate,
    seedPeople: List<BlendPerson>,
    seedName: String
): BlendReason {
    if (BlendTier.FRANCHISE in candidate.tiers) {
        return BlendReason(BlendReasonKind.SAME_SERIES)
    }
    val matched = candidate.people.map { it.id }.toSet()
    seedPeople.firstOrNull { it.id in matched }?.let { person ->
        val kind = when (person.role) {
            BlendCreditRole.DIRECTOR -> BlendReasonKind.DIRECTED_BY
            BlendCreditRole.WRITER -> BlendReasonKind.WRITTEN_BY
            BlendCreditRole.CAST -> BlendReasonKind.STARRING
            BlendCreditRole.GUEST -> BlendReasonKind.GUEST_STARRING
        }
        return BlendReason(kind, person.name)
    }
    candidate.keywordNames.firstOrNull()?.let { keyword ->
        return BlendReason(BlendReasonKind.SIMILAR_THEME, keyword)
    }
    return BlendReason(BlendReasonKind.SIMILAR_TO, seedName)
}

/**
 * Builds one recommendation rail.
 *
 * The order of operations is the point, and every step is here once:
 * fetch the tiers, keep the seed's own kind, refuse unposter-ed entries, refuse
 * the seed, drop hidden titles where the surface says so, score and rank, apply
 * the watched rule, gate on the kids ceiling, resume the walk past the point it
 * stopped while the gated pool is still under the row, fall back to `/similar`
 * post-gate when that pre-gate fill never ran, cap per tier, take the pick
 * count.
 */
internal suspend fun buildRecommendationBlend(params: BlendParams): List<BlendPick> {
    val appContext = params.context.applicationContext
    val repo = params.repo
    val detail = params.detail
    val mediaType = params.mediaType
    val seedGenreIds = detail.genres.map { it.id }.toSet()
    val parentIsUnscripted = detail.genres.any { it.id in UNSCRIPTED_TV_GENRES }
    val seedName = params.seedName.takeIf { it.isNotBlank() }
        ?: detail.title
        ?: detail.name.orEmpty()
    val keepScripted: (List<Int>?) -> Boolean = { genreIds ->
        keepRecommendedGenre(genreIds, parentIsUnscripted)
    }

    // The seed's own people, in the order the reason label prefers them:
    // finished-episode creatives, then the title's people, then episode guests.
    val titlePeople: List<BlendPerson> = buildList {
        detail.credits?.crew.orEmpty()
            .filter { it.job.equals("Director", ignoreCase = true) }
            .forEach { add(BlendPerson(it.id, it.name, BlendCreditRole.DIRECTOR)) }
        detail.credits.writers()
            .forEach { add(BlendPerson(it.id, it.name, BlendCreditRole.WRITER)) }
        detail.credits?.cast.orEmpty()
            .sortedBy { it.order }
            .take(3)
            .forEach { add(BlendPerson(it.id, it.name, BlendCreditRole.CAST)) }
    }
    val seedPeople = assembleBlendSeedPeople(titlePeople, params.episodePeople)

    val candidates = LinkedHashMap<Int, BlendCandidate>()
    var order = 0

    fun add(
        tmdbId: Int,
        type: String,
        name: String,
        posterPath: String?,
        backdropPath: String? = null,
        overview: String? = null,
        releaseDate: String? = null,
        firstAirDate: String? = null,
        voteAverage: Double? = null,
        genreIds: List<Int>? = null,
        originalLanguage: String? = null,
        tier: BlendTier,
        people: List<BlendPerson> = emptyList(),
        keywordId: Int? = null,
        keywordName: String? = null
    ) {
        if (tmdbId <= 0) return
        if (tmdbId == detail.id) return
        if (posterPath.isNullOrBlank()) return
        if (!keepScripted(genreIds)) return
        val existing = candidates[tmdbId]
        if (existing != null) {
            // Keep the higher score but original position: a candidate several
            // tiers agree on is one candidate that accumulates signals, not
            // several copies.
            val merged = existing.copy(
                tiers = existing.tiers + tier,
                people = (existing.people + people).distinctBy { it.id },
                keywordIds = if (keywordId != null) {
                    (existing.keywordIds + keywordId).distinct()
                } else {
                    existing.keywordIds
                },
                keywordNames = if (keywordName != null) {
                    (existing.keywordNames + keywordName).distinct()
                } else {
                    existing.keywordNames
                },
                genreIds = existing.genreIds ?: genreIds,
                // The description fields live on the candidate's PICK, not on
                // the candidate itself: they are what the card and the PLAY
                // handoff render, and a tier that knows the title but not its
                // synopsis must not blank the one an earlier tier supplied.
                pick = existing.pick.copy(
                    backdropPath = existing.pick.backdropPath ?: backdropPath,
                    overview = existing.pick.overview ?: overview,
                    releaseDate = existing.pick.releaseDate ?: releaseDate,
                    firstAirDate = existing.pick.firstAirDate ?: firstAirDate,
                    voteAverage = existing.pick.voteAverage ?: voteAverage,
                    originalLanguage = existing.pick.originalLanguage ?: originalLanguage
                )
            )
            if (merged != existing) candidates[tmdbId] = merged
            return
        }
        candidates[tmdbId] = BlendCandidate(
            pick = BlendPick(
                tmdbId = tmdbId,
                type = type,
                name = name,
                posterPath = posterPath,
                backdropPath = backdropPath,
                overview = overview,
                releaseDate = releaseDate,
                firstAirDate = firstAirDate,
                voteAverage = voteAverage,
                genreIds = genreIds,
                originalLanguage = originalLanguage
            ),
            score = 0,
            order = order++,
            genreIds = genreIds,
            tiers = setOf(tier),
            people = people.distinctBy { it.id },
            keywordIds = listOfNotNull(keywordId),
            keywordNames = listOfNotNull(keywordName)
        )
    }

    // T1: franchise - the seed's collection, release-date ordered so the next
    // entry of the saga leads. BYW only (see the class comment).
    if (params.includeFranchise) {
        detail.belongsToCollection?.id?.let { collectionId ->
            runCatchingCancellable { repo.getKBCollectionItems(collectionId) }
                .getOrNull()
                .orEmpty()
                .sortedBy { it.releaseDate.orEmpty() }
                .forEach { part ->
                    add(
                        tmdbId = part.id,
                        type = "movie",
                        name = part.title ?: part.name.orEmpty(),
                        posterPath = part.posterPath,
                        releaseDate = part.releaseDate,
                        voteAverage = part.voteAverage,
                        originalLanguage = part.originalLanguage,
                        tier = BlendTier.FRANCHISE
                    )
                }
        }
    }

    // T2: key creatives - directors, then the writers, then the top-billed
    // cast, each contributing their best-rated few works.
    if (seedPeople.isNotEmpty()) {
        val fetched = coroutineScope {
            seedPeople.map { person ->
                async(Dispatchers.IO) {
                    person to runCatchingCancellable { repo.getPerson(person.id) }.getOrNull()
                }
            }.awaitAll()
        }
        fetched.forEach { (seedPerson, person) ->
            val credits = person?.combinedCredits ?: return@forEach
            val roleFiltered: (TmdbPersonCredit) -> Boolean = when (seedPerson.role) {
                BlendCreditRole.DIRECTOR ->
                    { credit -> credit.job.equals("Director", ignoreCase = true) }

                BlendCreditRole.WRITER -> { credit -> isWriterFamilyJob(credit.job) }

                // A performer is credited in the cast list; their crew rows are
                // other people's jobs. A guest is a cast credit too.
                BlendCreditRole.CAST, BlendCreditRole.GUEST -> { _ -> false }
            }
            val rows = buildList {
                addAll(credits.cast)
                addAll(credits.crew.filter(roleFiltered))
            }.distinctBy { it.personCreditIdentityKey() }
                .filter { credit ->
                    val type = canonicalPersonCreditMediaType(credit.mediaType)
                    type != null &&
                        !credit.posterPath.isNullOrBlank() &&
                        !isTalkOrSelfCredit(credit.genreIds, credit.character, parentIsUnscripted)
                }
                .sortedByDescending { personCreditRank(it) }
                .take(if (seedPerson.role == BlendCreditRole.GUEST) 3 else 4)
            rows.forEach { credit ->
                add(
                    tmdbId = credit.id,
                    type = if (canonicalPersonCreditMediaType(credit.mediaType) == "tv") "series" else "movie",
                    name = credit.title ?: credit.name.orEmpty(),
                    posterPath = credit.posterPath,
                    releaseDate = credit.releaseDate,
                    firstAirDate = credit.firstAirDate,
                    voteAverage = credit.voteAverage,
                    genreIds = credit.genreIds,
                    originalLanguage = credit.originalLanguage,
                    tier = BlendTier.CREATIVES,
                    people = listOf(seedPerson)
                )
            }
        }
    }

    // T3: TMDB's own recommendation engine.
    detail.recommendations?.results.orEmpty()
        .filter { !it.posterPath.isNullOrBlank() && keepScripted(it.genreIds) }
        .take(maxOf(10, params.pickCount))
        .forEach { rec ->
            add(
                tmdbId = rec.id,
                type = mediaType,
                name = (rec.title ?: rec.name).orEmpty(),
                posterPath = rec.posterPath,
                backdropPath = rec.backdropPath,
                overview = rec.overview,
                releaseDate = rec.releaseDate,
                firstAirDate = rec.firstAirDate,
                voteAverage = rec.voteAverage,
                genreIds = rec.genreIds,
                originalLanguage = rec.originalLanguage,
                tier = BlendTier.RECOMMENDATIONS
            )
        }

    // T4: the seed's keyword neighbours, fetched concurrently and merged in
    // seed-keyword order so ranking stays deterministic.
    val seedKeywords = detail.keywords.list().take(5)
    val keywordRows = coroutineScope {
        seedKeywords.map { keyword ->
            async(Dispatchers.IO) {
                keyword to runCatchingCancellable {
                    repo.getKeywordItems(keyword.id, mediaType)
                }.getOrNull()
            }
        }.awaitAll()
    }
    keywordRows.forEach { (keyword, items) ->
        items.orEmpty()
            .take(6)
            .forEach { item ->
                add(
                    tmdbId = item.id,
                    type = mediaType,
                    name = item.name ?: item.title.orEmpty(),
                    posterPath = item.posterPath,
                    backdropPath = item.backdropPath,
                    overview = item.overview,
                    originalLanguage = item.originalLanguage,
                    tier = BlendTier.KEYWORDS,
                    keywordId = keyword.id,
                    keywordName = keyword.name
                )
            }
    }

    // T5: TMDB's `/similar`, and only as fill. The row is short after the tiers
    // above have been filtered - not merely before scoring - and TMDB's
    // similarity endpoint is the last thing asked for, never a fourth opinion
    // when three tiers already agreed.
    //
    // Fetched at most ONCE per build: the post-gate fill below asks for the same
    // list, and only on a build where this branch did not run, so a row that is
    // short both before and after the gates still costs one request.
    var similarResults: List<TmdbRecommendationItem>? = null
    suspend fun fetchSimilar(): List<TmdbRecommendationItem> {
        similarResults?.let { return it }
        val fetched = runCatchingCancellable { repo.getSimilar(detail.id, mediaType) }
            .getOrNull()
            ?.results
            .orEmpty()
        similarResults = fetched
        return fetched
    }

    // Whether this pre-gate fill ran at all is what the post-gate fill keys off:
    // a fill that already ran - and found nothing - is not run a second time.
    val similarFilledBeforeGate = candidates.size < params.pickCount
    if (similarFilledBeforeGate) {
        fetchSimilar()
            .filter { !it.posterPath.isNullOrBlank() && keepScripted(it.genreIds) }
            .forEach { item ->
                add(
                    tmdbId = item.id,
                    type = mediaType,
                    name = (item.title ?: item.name).orEmpty(),
                    posterPath = item.posterPath,
                    backdropPath = item.backdropPath,
                    overview = item.overview,
                    releaseDate = item.releaseDate,
                    firstAirDate = item.firstAirDate,
                    voteAverage = item.voteAverage,
                    genreIds = item.genreIds,
                    originalLanguage = item.originalLanguage,
                    tier = BlendTier.SIMILAR
                )
            }
    }

    if (candidates.isEmpty()) return emptyList()

    // Hidden titles: BYW drops them (Detail's own rail already does).
    val hiddenKeys = if (params.dropHidden) {
        runCatchingCancellable { HiddenTitles.keys(appContext) }.getOrNull().orEmpty()
    } else {
        emptySet()
    }

    // The profile as THIS build sees it: the seed's own evidence is left out
    // before anything is scored, which is the builder's job rather than the
    // caller's so no surface can forget it. A seed is a TMDB detail, so the
    // leave-out is an equality check on the canonical evidence key.
    val profile = params.profile?.withoutEvidence(
        setOf(affinityEvidenceKey(mediaType, detail.id))
    )
    val affinity: ((BlendCandidate) -> Int)? = profile?.let { snapshot ->
        { candidate: BlendCandidate -> affinityBonus(candidate, snapshot) }
    }

    val taste = params.taste
    // Two drops that apply to every candidate whatever produced it - a tier, the
    // resumed walk, or the post-gate `/similar` fill - so they are predicates
    // rather than one pass over the first list.
    val isHidden: (BlendCandidate) -> Boolean = { candidate ->
        hiddenKeys.isNotEmpty() && HiddenTitles.hides(
            hiddenKeys,
            candidate.pick.type,
            candidate.pick.name,
            yearOf(candidate.pick),
            "tmdb:${candidate.pick.tmdbId}",
            candidate.pick.imdbId
        )
    }
    // Taste: a title the viewer thumbed down is never recommended back to
    // them, whatever the seed and on both surfaces - the whole of taste's
    // effect on a single-seed blend. Filtered here, with the hidden-title
    // drop and before ranking, so a disliked title cannot consume a pick
    // slot the way a merely watched one used to.
    val isDisliked: (BlendCandidate) -> Boolean = { candidate ->
        taste.isDisliked(
            mediaType = candidate.pick.type,
            title = candidate.pick.name,
            year = yearOf(candidate.pick),
            tmdbId = candidate.pick.tmdbId,
            imdbId = candidate.pick.imdbId
        )
    }
    // Only-show-language: a known foreign original language is dropped before
    // ranking; unknown language always passes (the Home rule).
    val browseLanguage = params.browseLanguage?.trim()?.takeIf { it.isNotBlank() }
    val isForeignLanguage: (BlendCandidate) -> Boolean = { candidate ->
        !blendLanguageAllowed(candidate.pick.originalLanguage, browseLanguage)
    }
    val scored = candidates.values
        .filterNot { isHidden(it) }
        .filterNot { isDisliked(it) }
        .filterNot { isForeignLanguage(it) }
        // The score that ranks: the tiers plus the profile's own bonus, floored
        // at zero. A candidate whose strongest tier is full stays cap-limited
        // exactly as before - the bonus is not tier membership.
        .map { it.copy(score = blendTotalScore(it, seedGenreIds, affinity)) }

    var ranked = blendRank(scored, seedGenreIds, affinity)
    // Company / network affinity (spec Batch F): cache-first only. The top 32
    // candidates' details are read from the repository's memory/disk cache with
    // zero network; a miss adds no ids and therefore no bonus. Empty profiles and
    // uncached details stay byte-identical.
    val companyNetworkAffinity = profile?.let { snapshot ->
        !snapshot.isEmpty &&
            (AFFINITY_COMPANY in snapshot.entries.keys || AFFINITY_NETWORK in snapshot.entries.keys)
    } == true
    if (companyNetworkAffinity) {
        val top = ranked.take(32)
        val details = HashMap<Int, TmdbDetail?>()
        top.chunked(8).forEach { chunk ->
            val rows = coroutineScope {
                chunk.map { candidate ->
                    async(Dispatchers.IO) {
                        candidate.pick.tmdbId to runCatchingCancellable {
                            repo.cachedDetailByTmdbId(
                                candidate.pick.tmdbId,
                                candidate.pick.type
                            )
                        }.getOrNull()
                    }
                }.awaitAll()
            }
            rows.forEach { (id, detail) -> details[id] = detail }
        }
        if (details.values.any { it != null }) {
            val enriched = scored.map { candidate ->
                val detail = details[candidate.pick.tmdbId] ?: return@map candidate
                candidate.copy(
                    companyIds = detail.productionCompanies.map { it.id }.toSet(),
                    networkIds = detail.networks.map { it.id }.toSet()
                )
            }.map { candidate ->
                candidate.copy(score = blendTotalScore(candidate, seedGenreIds, affinity))
            }
            ranked = blendRank(enriched, seedGenreIds, affinity)
        }
    }
    // What this profile has already watched, in the two shapes the app stores
    // it in: the local history rows (which name whatever flavor started
    // playback) and the merged tracker/menu state the rest of the app badges
    // from. The repository call resolves the reverse mapping itself and issues
    // no new sync - it reuses the sets Home's badges already pay for.
    val localHistory = runCatchingCancellable {
        val dao = WatchHistoryDatabase.getInstanceScoped(appContext).watchHistoryDao()
        val ids = HashSet<String>()
        var offset = 0
        while (true) {
            val page = dao.getAllPaged(com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE, offset)
            page.forEach { ids += it.parentId }
            if (page.size < com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE) break
            offset += com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
        }
        ids
    }.getOrNull().orEmpty()
    val reverseHistory = runCatchingCancellable {
        historyTmdbIds(localHistory, mediaType, repo)
    }.getOrNull().orEmpty()
    // Home's Top Picks row drops COMPLETIONS only (see
    // [BlendWatchedMode.DROP_COMPLETED]): the partial set is consulted under
    // every other mode and is emptied for that one, so a title the viewer has
    // merely started stays in the row.
    val completedOnlyDrop = params.watchedMode == BlendWatchedMode.DROP_COMPLETED
    val dropWatched = params.watchedMode != BlendWatchedMode.DEMOTE
    val watchedRepository = WatchedStatusRepository(appContext)
    val watchedPairs = ranked.map { rankedCandidate ->
        "tmdb:${rankedCandidate.pick.tmdbId}" to mediaType
    }
    // Vars, not vals: the post-gate `/similar` fill below brings ids this
    // preload never named, and asking the repository about them is what keeps
    // its tracker read a gate on those picks too.
    // F2 (spec 2026-12-01): one preload for both halves - the two calls used to
    // run two remote-set decisions and two activities polls for one blend.
    val (repoWatchedFromPreload, repoPartialFromPreload) = runCatchingCancellable {
        watchedRepository.preloadAndGetWatchedAndPartialKeys(watchedPairs)
    }.getOrNull() ?: (emptySet<String>() to emptySet<String>())
    var repoWatchedKeys = repoWatchedFromPreload
    var repoPartialKeys = repoPartialFromPreload

    fun watched(candidate: BlendCandidate, imdbId: String?): Boolean = blendWatched(
        candidateTmdbId = candidate.pick.tmdbId,
        mediaType = mediaType,
        imdbId = imdbId,
        localHistory = localHistory,
        reverseHistoryTmdbIds = reverseHistory,
        repoWatchedKeys = repoWatchedKeys,
        repoPartialKeys = if (completedOnlyDrop) emptySet() else repoPartialKeys
    )

    // Walk the ranked order and filter, resolving a candidate's IMDB id only
    // when the cheap checks did not already answer. Resolve calls are therefore
    // bounded by how many candidates have to be examined to fill the row
    // (picks + dropped + gate-rejected + the ones the per-tier cap defers),
    // never by the whole candidate list - and the row is taken AFTER the
    // filter, so a watched title can no longer consume a slot and shorten the
    // rail.
    val walkTarget = if (params.kidsMaxAge != null) {
        // The ceiling can turn a survivor away after this walk, so the walk
        // hands it a deeper pool than the row needs; scale with the retained pool.
        maxOf(BYW_KIDS_CERT_POOL, params.poolCount * 2)
    } else {
        // Twice the pool: enough headroom for the per-tier cap's second pass to
        // have something to reach for, without resolving the entire list.
        params.poolCount * 2
    }
    // The forward IMDB check is the third of the three flavors and the only one
    // that costs a lookup, so it is paid for where being wrong costs a pick -
    // the surface that DROPS watched titles. The demoting surface never runs
    // it: its own tracker read answers the same question under both flavors.
    val resolveInWalk = dropWatched
    val demoted = HashSet<Int>()

    suspend fun resolveWalkImdb(candidate: BlendCandidate): String? =
        runCatchingCancellable {
            repo.resolveImdbId(candidate.pick.tmdbId, candidate.pick.type)
        }.getOrNull()

    // Resolve the walk window concurrently (bounded fan-out 8); verdicts are
    // still applied in ranked order by the walk below.
    val resolvedImdb = HashMap<Int, String?>()
    suspend fun prefetchWalkImdb(list: List<BlendCandidate>, limit: Int) {
        if (!resolveInWalk || limit <= 0) return
        list.take(limit).distinctBy { it.pick.tmdbId }.chunked(8).forEach { chunk ->
            coroutineScope {
                chunk.map { candidate ->
                    async(Dispatchers.IO) {
                        candidate.pick.tmdbId to resolveWalkImdb(candidate)
                    }
                }.awaitAll()
            }.forEach { (id, imdb) -> resolvedImdb[id] = imdb }
        }
    }

    prefetchWalkImdb(ranked, walkTarget + params.poolCount * 2)

    /**
     * One candidate's trip through the watched rule - declared once, so the
     * resumed walk cannot apply a different one than the first walk did.
     */
    suspend fun survive(candidate: BlendCandidate): Boolean {
        // Cheap checks first; the resolve only runs when they say nothing.
        var imdbId: String? = null
        var isWatched = watched(candidate, imdbId = null)
        if (!isWatched && resolveInWalk) {
            imdbId = if (resolvedImdb.containsKey(candidate.pick.tmdbId)) {
                resolvedImdb[candidate.pick.tmdbId]
            } else {
                resolveWalkImdb(candidate)
            }
            isWatched = watched(candidate, imdbId)
        }
        if (isWatched) {
            if (dropWatched) return false
            demoted += candidate.pick.tmdbId
        }
        // The id lands on the picks that survive, and only those: PLAY resolves
        // streams from it, and a null one falls back to the TMDB flavor exactly
        // as it always has.
        candidate.pick.imdbId = imdbId
        return true
    }

    val kidsCeiling = params.kidsMaxAge
    val certify = params.certify

    /**
     * The ceiling's two gates over one batch, in the order this build has always
     * applied them: the genre pool's cheap pre-filter, then the certification.
     * Every path into selection goes through here - the first walk, the resumed
     * one, and the late `/similar` fill - because there is no laxer gate waiting
     * for a row that is short.
     */
    suspend fun gateKeep(batch: List<BlendCandidate>): List<BlendCandidate> =
        if (kidsCeiling != null && certify != null) {
            blendKidsGate(
                candidates = blendKidsGenrePool(
                    candidates = batch,
                    parentGenreIds = detail.genres.map { it.id }
                ),
                kidsMaxAge = kidsCeiling,
                certify = certify
            )
        } else {
            batch
        }

    // Walk the ranked order and filter, resolving a candidate's IMDB id only
    // when the cheap checks did not already answer - and when the gates leave
    // the pool under the row, resume the same walk past the point it stopped
    // ([blendWalkWithBackfill]). The resolve calls stay bounded by (walk target
    // + backfill cap), never by the whole candidate list, and the row is taken
    // AFTER the filter, so a watched title cannot consume a slot.
    val pool = blendWalkWithBackfill(
        ranked = ranked,
        walkTarget = walkTarget,
        pickCount = params.poolCount,
        survive = { candidate -> survive(candidate) },
        gate = { batch -> gateKeep(batch) }
    )
    var gated = pool

    // `/similar` as a LAST resort, and only when its pre-gate fill never ran.
    //
    // T5 measures shortness before any gating, which is not where a short row
    // comes from: a big raw assembly can still gate down to four. So when the
    // assembly was at or over the row (T5 skipped), the ceiling is what emptied
    // it, and TMDB's similarity endpoint gets one more chance - scored and
    // merged into ranked order, then walked and gated exactly like every other
    // candidate. If T5 already ran, its results are in the pool already and the
    // resumed walk was the backfill; it is not asked twice.
    if (gated.size < params.pickCount && !similarFilledBeforeGate) {
        val late = fetchSimilar()
            .filter { !it.posterPath.isNullOrBlank() && keepScripted(it.genreIds) }
            // Same shapes T5 refuses, plus the ids this build already knows: a
            // title a tier or the resumed walk already produced is one
            // candidate, never a second copy at a different score.
            .filter { item -> item.id != detail.id && item.id !in candidates.keys }
            .map { item ->
                BlendCandidate(
                    pick = BlendPick(
                        tmdbId = item.id,
                        type = mediaType,
                        name = (item.title ?: item.name).orEmpty(),
                        posterPath = item.posterPath,
                        backdropPath = item.backdropPath,
                        overview = item.overview,
                        releaseDate = item.releaseDate,
                        firstAirDate = item.firstAirDate,
                        voteAverage = item.voteAverage,
                        genreIds = item.genreIds,
                        originalLanguage = item.originalLanguage
                    ),
                    score = 0,
                    order = order++,
                    genreIds = item.genreIds,
                    tiers = setOf(BlendTier.SIMILAR)
                )
            }
            .filterNot { isHidden(it) }
            .filterNot { isDisliked(it) }
            .filterNot { isForeignLanguage(it) }
            .map { it.copy(score = blendTotalScore(it, seedGenreIds, affinity)) }
        if (late.isNotEmpty()) {
            // The repository read the first walk's candidates got, for the ids
            // this fill has just introduced: its tracker state is a gate on
            // these picks too, so it is asked rather than assumed absent.
            val latePairs = late.map { candidate ->
                "tmdb:${candidate.pick.tmdbId}" to mediaType
            }
            val (lateWatched, latePartial) = runCatchingCancellable {
                watchedRepository.preloadAndGetWatchedAndPartialKeys(latePairs)
            }.getOrNull() ?: (emptySet<String>() to emptySet<String>())
            repoWatchedKeys = repoWatchedKeys + lateWatched
            repoPartialKeys = repoPartialKeys + latePartial
            prefetchWalkImdb(late, late.size)
            gated = gated + blendWalkWithBackfill(
                ranked = blendRank(late, seedGenreIds, affinity),
                // One TMDB page, walked whole: the depth bound belongs to the
                // ranked list the tiers built, not to a fill this small.
                walkTarget = late.size,
                pickCount = params.poolCount,
                survive = { candidate -> survive(candidate) },
                gate = { batch -> gateKeep(batch) }
            )
        }
    }

    // A watched title is demoted, not dropped, on More Like This: the two bands
    // keep score order, and the rail still shows what the viewer has seen
    // (badged) rather than pretending it does not exist. Applied to the whole
    // pool AFTER the walk, so a backfilled title that is watched lands in the
    // seen band instead of opening the fresh one.
    val finalPool = if (params.watchedMode == BlendWatchedMode.DEMOTE) {
        val (fresh, seen) = gated.partition { it.pick.tmdbId !in demoted }
        fresh + seen
    } else {
        gated
    }

    val primary = blendSelect(finalPool, params.pickCount)
    val selected = if (params.poolCount > params.pickCount) {
        val wider = blendSelect(finalPool, params.poolCount)
        val primaryIds = primary.mapTo(HashSet()) { it.pick.tmdbId }
        (primary + wider.filterNot { it.pick.tmdbId in primaryIds }).take(params.poolCount)
    } else {
        primary
    }
    return selected.map { candidate ->
        candidate.pick.copy(
            reason = blendReason(candidate, seedPeople, seedName)
        )
    }
}

/**
 * Interleaves one blend per seed into Home's "Top Picks for You" row.
 *
 * A single-seed rail is one ranked list; a row built from several seeds is a
 * merge, and the merge is where a personal row goes wrong in three ways at
 * once - one seed eating it, the same title arriving twice, or a title the
 * viewer has finished being offered back to them. So the order is explicit:
 *
 *  1. **Round-robin by seed** - seed 1's #1, seed 2's #1, seed 3's #1, seed
 *     1's #2, ... - so the row opens with a reason to trust each seed and no
 *     single seed fills it. Seed order is the caller's (recency, with the
 *     viewer's liked titles first - see HomeViewModel's Top Picks build).
 *  2. **Dedupe across seeds by both flavors** - a candidate two seeds both rank
 *     appears once, under the FIRST seed that ranked it, and is skipped rather
 *     than counted against the later seed's own cap.
 *  3. **Caps** - at most [perSeedCap] cards from any one seed, and at most
 *     [rowCap] in the row. The candidate the blend already dropped for being
 *     watched or disliked is not this function's business: it never arrives.
 *
 * Pure, so the interleave and the caps are tested directly rather than through
 * a Home build.
 */
internal fun mergeTopPicksSeeds(
    perSeed: List<List<BlendPick>>,
    perSeedCap: Int,
    rowCap: Int,
    seedStrength: List<Int> = emptyList(),
    likeSeeds: List<Boolean> = emptyList()
): List<BlendPick> {
    if (rowCap <= 0 || perSeedCap <= 0 || perSeed.isEmpty()) return emptyList()

    // How many LIKE seeds rank each title. This is the taste-signals spec's
    // multi-seed overlap (§3.3): one title reached from two thumbs-up is a
    // stronger recommendation than the same title reached from one, and the row
    // used to have no way to say so - it interleaved by position only.
    val likeHits = HashMap<Int, Int>()
    perSeed.forEachIndexed { seedIndex, picks ->
        if (likeSeeds.getOrElse(seedIndex) { false } != true) return@forEachIndexed
        picks.mapTo(HashSet()) { it.tmdbId }.forEach { id ->
            likeHits[id] = (likeHits[id] ?: 0) + 1
        }
    }

    /** One seed's card, scored: its seed's pull plus the seeds that agree on it. */
    data class Entry(val seed: Int, val rank: Int, val pick: BlendPick, val score: Int)

    val entries = ArrayList<Entry>(perSeed.sumOf { it.size })
    perSeed.forEachIndexed { seedIndex, picks ->
        // A rating of 7, 8, 9 or 10 is a stronger pull the higher it is, and the
        // thumb-only like (8) sits where it always did. Before this, a 10-rated
        // seed and a 7-rated one scored exactly the same and the row could not
        // tell them apart (numeric-ratings spec §4.2).
        val strength = seedStrength.getOrElse(seedIndex) { NEUTRAL_SEED_STRENGTH }
        val strengthBonus = (strength - NEUTRAL_SEED_STRENGTH) * SEED_RATING_STEP
        picks.forEachIndexed { rank, pick ->
            val overlap = (likeHits[pick.tmdbId] ?: 0) - 1
            val overlapBonus = MULTI_SEED_LIKE_BONUS * overlap.coerceAtLeast(0)
            entries += Entry(seedIndex, rank, pick, strengthBonus + overlapBonus)
        }
    }

    // Highest score first. With every seed at the neutral strength and no title
    // reached twice, every score is 0 and the order falls to (rank, seed) -
    // which IS the round-robin this merge has always been: 1's #1, 2's #1, 3's
    // #1, 1's #2, ... So the interleave is not lost, it is what remains when
    // there is nothing to score. A per-seed cap still bounds any one seed and
    // the row cap still bounds the row.
    val ordered = entries.sortedWith(
        compareByDescending<Entry> { it.score }
            .thenBy { it.rank }
            .thenBy { it.seed }
    )

    val added = IntArray(perSeed.size)
    val seenTmdbIds = HashSet<Int>()
    val seenImdbIds = HashSet<String>()
    val merged = ArrayList<BlendPick>(rowCap)
    for (entry in ordered) {
        if (merged.size >= rowCap) break
        if (added[entry.seed] >= perSeedCap) continue
        if (!seenTmdbIds.add(entry.pick.tmdbId)) continue
        val imdbId = entry.pick.imdbId
        if (imdbId != null && !seenImdbIds.add(imdbId)) continue
        added[entry.seed] += 1
        merged += entry.pick
    }
    return merged
}

/**
 * What one additional LIKE seed's agreement is worth, in blend-score points.
 *
 * The taste-signals spec's §3.3 figure. It is a big step on purpose: the blend's
 * own tiers are worth 10-40 and its per-extra-signal bonus 5-10, so one title
 * two liked seeds both reach outranks the next card of a single seed's
 * neighbourhood, which is the behaviour the row was missing.
 */
internal const val MULTI_SEED_LIKE_BONUS = 15

/**
 * What one rating point above the liked band's middle is worth to a seed.
 *
 * Numeric ratings are 1-10 and 7 is the lowest thing that counts as a like, so
 * a 7 weighs -5 and a 10 weighs +10 against a thumb-only like. Small enough to
 * reorder neighbours of equal strength and never to jump a whole tier.
 */
internal const val SEED_RATING_STEP = 5

/** Where a seed with no rating at all sits: the middle of the liked band. */
internal const val NEUTRAL_SEED_STRENGTH = 8

/** The release year a pick carries, for the hidden-title name match. */
private fun yearOf(pick: BlendPick): Int? =
    (pick.releaseDate ?: pick.firstAirDate)?.take(4)?.toIntOrNull()

/**
 * The TMDB ids the local history's "tt..." rows resolve to.
 *
 * Only rows in the IMDB namespace need this: a row filed as `tmdb:<n>` or as
 * bare digits is compared directly. The resolution table already holds most of
 * these pairs (they were written when the title was played), so this is
 * normally a disk read, and a row that cannot be resolved contributes nothing.
 */
private suspend fun historyTmdbIds(
    history: Set<String>,
    type: String,
    repo: TmdbRepository
): Set<Int> {
    val rows = history.filter { it.startsWith("tt") }
    if (rows.isEmpty()) return emptySet()
    val ids = HashSet<Int>(rows.size)
    rows.forEach { row ->
        runCatchingCancellable { repo.resolveTmdbId(row, type) }
            .getOrNull()
            ?.let { ids += it }
    }
    return ids
}
