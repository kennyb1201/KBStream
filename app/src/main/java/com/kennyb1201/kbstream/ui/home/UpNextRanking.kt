package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.settings.ResumeAuthority

/**
 * How the up-next rail picks and ranks its cards.
 *
 * Extracted from HomeViewModel so the rules that decide what the
 * viewer sees on the rail - which duplicates collapse, which card
 * wins a group, and how the survivors are ordered - can be read (and
 * tested) without the seven-thousand-line class around them. The
 * vocabulary they build on lives in HomeUpNext.kt and
 * UpNextRailOrder.kt.
 */

internal fun dedupeAndSortUpNext(
    items: List<UpNextItem>,
    authority: ResumeAuthority = ResumeAuthority.DEFAULT,
    /**
     * Cards from the previous rail or a persisted snapshot. They never add a
     * card to the output; they are donors only, so an enriched card replaced
     * by a bare twin keeps the fields the viewer already had (A2).
     */
    carriedCards: List<UpNextItem> = emptyList()
): List<UpNextItem> {

    // The counts index is built from the WHOLE input, before the redundancy
    // collapse. That collapse drops a twin wholesale - typically the `nextup:`
    // advance card for a show whose in-progress episode is already on the rail -
    // so the survivor can be left holding no counts while the card it replaced
    // had the show's own answer. Indexed by the identity keys the cluster itself
    // is built from, so a namesake can never donate counts.
    val donorPool = items + carriedCards

    // Display metadata follows the same rule: read from the whole input so a
    // twin dropped by the redundancy collapse can still dress the survivor.
    val twinsByShowKey =
        upNextTwinsByShowKey(donorPool)

    return mergeTitleTwinClusters(
        clusterByIdentityKeys(
            collapseDuplicateUpNextCards(
                items,
                authority
            )
        ) { item ->
            upNextGroupingKeys(item)
        }
    )
        .mapNotNull { candidates ->

            // The viewer's resume authority picks which source's position or
            // episode this title shows; see [resumeAuthorityWinner]. Everything
            // else still merges, so a title the authority does not know keeps
            // whichever card the ordinary order would have picked.
            val winner =
                resumeAuthorityWinner(
                    candidates,
                    authority
                )
                    ?: return@mapNotNull null

            // The rail orders by the viewer's most recent touch of the title,
            // but each twin carries its OWN view of that time: a local resume
            // row has the moment the app saved the position, while a paused
            // tracker session can leave it unset. MDBList's session updated_at
            // is optional, and a missing one reads as 0 - which sinks the card
            // to the very end of the rail. The winner is picked for what it
            // will DISPLAY (badge and precision) and can therefore be the twin
            // with no time at all, so the cluster's newest time is carried
            // onto it: the title the viewer just stopped can then never sort
            // behind every card that merely has a timestamp.
            val counted =
                carryClusterEpisodeCounts(
                    winner = winner,
                    candidates = candidates,
                    otherTwins =
                        upNextGroupingKeys(winner)
                            .flatMap { key -> twinsByShowKey[key].orEmpty() }
                            .filter { twin -> twin.id != winner.id }
                )

            val displayed =
                carryUpNextDisplayFields(
                    winner = counted,
                    donors =
                        candidates +
                            upNextGroupingKeys(winner)
                                .flatMap { key -> twinsByShowKey[key].orEmpty() }
                )

            displayed.copy(
                recencyTimestamp =
                    maxOf(
                        displayed.recencyTimestamp,
                        candidates.maxOf { it.recencyTimestamp }
                    )
            )
        }
        // Fresh arrivals first, then the shows being watched, most
        // recently watched first within each - see UpNextRailOrder.kt
        // for why that order is the rail's whole point, and
        // UpNextRailOrderTest for the rule.
        .sortedWith(upNextRailComparator)
}

/** Which of two complete answers is the fresher reading of the same show. */
private val freshestEpisodeCounts =
    compareBy<UpNextItem> { it.episodesWatched ?: 0 }
        .thenBy { it.episodesTotal ?: 0 }

/**
 * A complete watched/total pair (A1): both halves proven and a positive total.
 * A total alone is not an answer and must not block a twin that has both.
 */
internal fun hasCompleteEpisodeCounts(item: UpNextItem): Boolean =
    item.episodesWatched != null && (item.episodesTotal ?: 0) > 0

/**
 * The remaining count derived from a proven show-scoped pair (A1/A3). Never
 * derived from a single season's total and never from a missing half.
 */
internal fun provenEpisodeRemaining(watched: Int?, total: Int?): Int? =
    if (watched != null && total != null && total > 0) {
        (total - watched).coerceAtLeast(0)
    } else {
        null
    }

/**
 * The freshest complete count a show has on the rail, keyed by the identity
 * keys [upNextGroupingKeys] clusters on.
 *
 * Read before [collapseDuplicateUpNextCards] removes the redundant twins, so a
 * card that is about to be dropped can still answer for the show it belongs to
 * (see [carryClusterEpisodeCounts]'s `otherTwins`). Only a card with BOTH
 * halves is indexed, and the largest watched count wins - the count only grows,
 * so it is the freshest reading.
 */
private fun upNextTwinsByShowKey(
    items: List<UpNextItem>
): Map<String, List<UpNextItem>> {
    val twins = HashMap<String, MutableList<UpNextItem>>()

    items.forEach { item ->
        upNextGroupingKeys(item).forEach { key ->
            twins.getOrPut(key) { ArrayList() } += item
        }
    }

    return twins
}

/**
 * Carries the title's episode counts onto the winning card when the winner
 * resolved none (spec 2026-12-02, CW counts).
 *
 * Counts describe the SHOW, not the source: "9 of 16 aired episodes watched" is
 * a fact about the title, so any twin that answered it in this build can answer
 * for a winner that did not. The cluster keeps exactly one card, picked for what
 * it will RESUME (badge, playhead, stream - see [winnerScore]), and each leg
 * resolves its counts on its own path: the local resume row asks only for the
 * continue point, the `nextup:` advance card walks the show, a tracker card
 * reads its own leg, and the cold-state guard withholds the counts of every
 * target whose watched state could not be read completely (spec 2026-12-01).
 * So one twin can hold a real answer while the twin that wins displays nothing,
 * and which twin wins can change between builds as enrichment and tracker reads
 * land - the same item printed "9 of 16" on one build and no counts on the
 * next, and sometimes never got them at all.
 *
 * Only a twin holding BOTH halves answers: one card's watched count is never
 * paired with another's total, because the two may describe different season
 * lists - the mismatched pairing this rail already refuses to print ("22 of
 * 22" from a whole-show watched count over one season's stored total). When
 * several twins answered, the most-watched reading wins: the count only grows,
 * so the largest one is the freshest, and ties break on the larger total and
 * then on cluster order, so a merge is deterministic.
 *
 * [otherTwins] are the show's other answers that this cluster no longer holds:
 * the twins the redundancy collapse dropped before it was formed (`nextup:`
 * advance cards, duplicate sessions for the same episode). A cluster member can
 * repeat there; only the freshest answer is used. They are matched to the
 * winner by its own identity keys, so they can only ever be the same title.
 */
internal fun carryClusterEpisodeCounts(
    winner: UpNextItem,
    candidates: List<UpNextItem>,
    otherTwins: List<UpNextItem> = emptyList()
): UpNextItem {

    val pool = candidates + otherTwins
    val winnerHasCounts = hasCompleteEpisodeCounts(winner)

    // A1: only a COMPLETE pair answers; a winner holding a total-only half no
    // longer blocks a twin that has both halves.
    val answered =
        if (winnerHasCounts) {
            null
        } else {
            pool.filter(::hasCompleteEpisodeCounts)
                .maxWithOrNull(freshestEpisodeCounts)
        }

    val watched = answered?.episodesWatched ?: winner.episodesWatched
    val total = answered?.episodesTotal ?: winner.episodesTotal

    // A1: remaining is backfilled independently of the pair. A genuine zero
    // stays zero (non-null); an unproven remaining stays null.
    val remaining =
        winner.episodesRemaining
            ?: answered?.episodesRemaining
            ?: provenEpisodeRemaining(watched, total)
            ?: pool.firstNotNullOfOrNull { item -> item.episodesRemaining }

    if (
        watched == winner.episodesWatched &&
        total == winner.episodesTotal &&
        remaining == winner.episodesRemaining
    ) {
        return winner
    }

    return winner.copy(
        episodesWatched = watched,
        episodesTotal = total,
        episodesRemaining = remaining
    )
}

/**
 * Carries display metadata from enriched twins onto a bare winning card.
 *
 * Show-level fields come from any twin in the same title cluster. Episode-level
 * fields (title, description, still, episode rating, finale flags) only come
 * from a twin that names the SAME season and episode, so a resume card never
 * borrows the next-up card's episode text. Playback facts (progress, stream,
 * recency, badge) always stay with the winner.
 */
internal fun carryUpNextDisplayFields(
    winner: UpNextItem,
    donors: List<UpNextItem>
): UpNextItem {
    fun firstText(
        current: String?,
        pool: List<UpNextItem>,
        value: (UpNextItem) -> String?
    ): String? =
        current?.takeIf { it.isNotBlank() }
            ?: pool.firstNotNullOfOrNull { donor ->
                value(donor)?.takeIf { it.isNotBlank() }
            }
            ?: current

    fun positiveInt(
        current: Int?,
        pool: List<UpNextItem>,
        value: (UpNextItem) -> Int?
    ): Int? =
        current?.takeIf { it > 0 }
            ?: pool.firstNotNullOfOrNull { donor ->
                value(donor)?.takeIf { it > 0 }
            }
            ?: current

    fun positiveDouble(
        current: Double?,
        pool: List<UpNextItem>,
        value: (UpNextItem) -> Double?
    ): Double? =
        current?.takeIf { it > 0.0 }
            ?: pool.firstNotNullOfOrNull { donor ->
                value(donor)?.takeIf { it > 0.0 }
            }
            ?: current

    val episodeDonors =
        if (winner.season == null || winner.episode == null) {
            emptyList()
        } else {
            donors.filter { donor ->
                donor.season == winner.season &&
                    donor.episode == winner.episode
            }
        }

    // Counts describe the SHOW, not one episode (A2): a donor on another
    // episode still answers the title's watched/total pair. A donor holding
    // only one half is not an answer; a winner with its own complete pair
    // keeps it.
    val winnerHasCounts = hasCompleteEpisodeCounts(winner)
    val countDonor = if (winnerHasCounts) {
        null
    } else {
        donors.filter(::hasCompleteEpisodeCounts)
            .maxWithOrNull(freshestEpisodeCounts)
    }
    val carriedWatched =
        if (winnerHasCounts) winner.episodesWatched else countDonor?.episodesWatched ?: winner.episodesWatched
    val carriedTotal =
        if (winnerHasCounts) winner.episodesTotal else countDonor?.episodesTotal ?: winner.episodesTotal
    val carriedRemaining =
        winner.episodesRemaining
            ?: if (winnerHasCounts) {
                provenEpisodeRemaining(carriedWatched, carriedTotal)
            } else {
                countDonor?.episodesRemaining
                    ?: provenEpisodeRemaining(carriedWatched, carriedTotal)
                    ?: donors.firstNotNullOfOrNull { donor -> donor.episodesRemaining }
            }

    val title =
        if (
            winner.title.isBlank() ||
            upNextNameIsPlaceholder(winner.title)
        ) {
            donors.firstNotNullOfOrNull { donor ->
                donor.title.takeIf { title ->
                    title.isNotBlank() && !upNextNameIsPlaceholder(title)
                }
            } ?: winner.title
        } else {
            winner.title
        }

    return winner.copy(
        title = title,
        showTitle = firstText(winner.showTitle, donors) { it.showTitle },
        poster = firstText(winner.poster, donors) { it.poster },
        backdrop = firstText(winner.backdrop, donors) { it.backdrop },
        clearLogo = firstText(winner.clearLogo, donors) { it.clearLogo },
        tmdbRating =
            positiveDouble(winner.tmdbRating, donors) { it.tmdbRating },
        runtimeMinutes =
            positiveInt(
                winner.runtimeMinutes,
                episodeDonors + donors
            ) { it.runtimeMinutes },
        remainingMinutes =
            positiveInt(
                winner.remainingMinutes,
                episodeDonors + donors
            ) { it.remainingMinutes },
        episodeTitle =
            firstText(winner.episodeTitle, episodeDonors) { it.episodeTitle },
        episodeDescription =
            firstText(winner.episodeDescription, episodeDonors) {
                it.episodeDescription
            },
        episodeThumbnail =
            firstText(winner.episodeThumbnail, episodeDonors) {
                it.episodeThumbnail
            },
        imdbRating =
            positiveDouble(winner.imdbRating, episodeDonors) { it.imdbRating },
        episodesWatched = carriedWatched,
        episodesTotal = carriedTotal,
        episodesRemaining = carriedRemaining,
        tmdbId = positiveInt(winner.tmdbId, donors) { it.tmdbId },
        nextEpisodeAir =
            winner.nextEpisodeAir
                ?: donors.firstNotNullOfOrNull { it.nextEpisodeAir },
        isSeasonFinale =
            winner.isSeasonFinale || episodeDonors.any { it.isSeasonFinale },
        isSeriesFinale =
            winner.isSeriesFinale || episodeDonors.any { it.isSeriesFinale }
    )
}

internal fun winnerScore(
    item: UpNextItem
): Int {

    var score =
        0

    if (
        item.badge ==
            UpNextBadge.CONTINUE_WATCHING
    ) {
        score += 5_000
    }

    // Prefer entries that actually have calculated
    // remaining playback time.
    if (
        item.remainingMinutes != null &&
        item.remainingMinutes > 0
    ) {
        score += 1_000
    }

    if (
        item.startPositionMs > 0L ||
        (item.progressPercent ?: 0f) > 0f
    ) {
        score += 2_500
    }

    if (
        !item.episodeStreamId
            .isNullOrBlank()
    ) {
        score += 500
    }

    if (
        item.season != null &&
        item.episode != null
    ) {
        score += 250
    }

    return score
}

internal fun targetPrecisionScore(
    item: UpNextItem
): Int {

    var score =
        0

    if (
        !item.episodeStreamId
            .isNullOrBlank()
    ) {
        score += 3
    }

    if (
        valueOrDefault(
            item.season,
            0
        ) != 0
    ) {
        score += 2
    }

    if (
        item.episode != null
    ) {
        score += 2
    }

    if (
        !item.streamUrl
            .isNullOrBlank()
    ) {
        score += 1
    }

    if (
        !item.poster
            .isNullOrBlank()
    ) {
        score += 1
    }

    return score
}

internal fun valueOrDefault(
    value: Int?,
    default: Int
): Int =
    value ?: default
