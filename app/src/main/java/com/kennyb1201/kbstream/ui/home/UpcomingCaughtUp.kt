package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.bingecat.BingeCatWatchedSnapshot
import com.kennyb1201.kbstream.data.history.CompletedSeriesRow
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.trakt.TraktShowWatch
import com.kennyb1201.kbstream.data.trakt.TraktWatchedSnapshot
import com.kennyb1201.kbstream.data.namedEpisodeNumber
import java.time.LocalDate

/**
 * The Upcoming rail's caught-up candidates, from the two sources that do not
 * need Simkl: this profile's own watch history, and MDBList's account-wide
 * record of what has been watched.
 *
 * The rail only advertises a next unaired episode for a show the viewer is
 * caught up on (see [isCaughtUpForUpcoming]), and the only source of caught-up
 * shows used to be Simkl's followed-shows library. A caught-up show has nothing
 * to resume, so it is on no rail at all - which left a local-only or
 * MDBList-only viewer with an empty Upcoming rail the moment the gate landed.
 * These candidates close that: shows this account has watched every aired
 * episode of, which is exactly the set whose next episode is news.
 *
 * The pieces here are pure (rows / key sets in, candidates out) so the
 * selection - one candidate per show, newest first, capped - can be pinned by a
 * test. The work behind a candidate (a cached TMDB detail, the caught-up rule)
 * stays in HomeViewModel.
 */

/**
 * Ceiling on how many locally-watched shows one Upcoming refresh looks up on
 * TMDB, mirroring [MAX_CAUGHT_UP_UPCOMING_ITEMS] for the Simkl half. Candidates
 * are ordered newest completion first, so the cap trims the tail of a long
 * history rather than an arbitrary slice of it.
 */
internal const val MAX_LOCAL_CAUGHT_UP_UPCOMING_ITEMS =
    25

/**
 * Ceiling on the MDBList half. The tracker's watched snapshot carries no
 * ordering of its own - it is a set of ids - so this only bounds the work one
 * refresh can cost.
 *
 * It counts SHOWS, not the snapshot's key forms: the two id forms of one show
 * are collapsed before the cap (spec 2026-11-29), so a dual-form show can no
 * longer spend two of these slots and push a show nobody else covers past the
 * cut.
 */
internal const val MAX_MDBLIST_CAUGHT_UP_UPCOMING_ITEMS =
    25

/**
 * Ceiling on the Trakt half, mirroring [MAX_MDBLIST_CAUGHT_UP_UPCOMING_ITEMS].
 *
 * Trakt's snapshot IS ordered (most recently watched first), so unlike MDBList
 * this cap also trims the least recently active shows rather than an arbitrary
 * slice - but it is still only a work bound, and the schedule builder collapses
 * the per-show duplicates that survive it.
 */
internal const val MAX_TRAKT_CAUGHT_UP_UPCOMING_ITEMS =
    25

/**
 * Ceiling on the BingeCat half, mirroring the other tracker halves.
 *
 * BingeCat's feed is newest first, so this trims the shows this account has not
 * touched in the longest time rather than an arbitrary slice.
 */
internal const val MAX_BINGECAT_CAUGHT_UP_UPCOMING_ITEMS =
    25

/**
 * Ceiling on each anime half (spec 2026-11-13, F2), mirroring the others.
 *
 * AniList and Kitsu cap at the same 25: every candidate is one TMDB search plus
 * one cached detail, and a viewer with a 300-show anime list should not make a
 * Home load walk all of it. The schedule builder still collapses duplicates.
 */
internal const val MAX_ANIME_CAUGHT_UP_CANDIDATES =
    25

/**
 * Ceiling on each anime half's IN-PROGRESS candidates (spec 2026-11-29, F1),
 * mirroring the caught-up half: same one-title-search-plus-one-cached-detail cost
 * per candidate.
 *
 * Deliberately its own cap, not shared with [MAX_ANIME_CAUGHT_UP_CANDIDATES]: the
 * two lists hold disjoint statuses, and one cap over both would let a long
 * completed list starve the in-progress one.
 */
internal const val MAX_ANIME_IN_PROGRESS_CANDIDATES =
    25

/** Parallel TMDB resolutions while building the caught-up Upcoming cards. */
internal const val CAUGHT_UP_UPCOMING_CONCURRENCY =
    4

/**
 * One show that may be caught up, and the episodes counted as watched for it.
 *
 * [watchedEpisodes] is the evidence the caught-up rule reads
 * (LocalSeriesProgress.isCaughtUp): every episode of every season up to the
 * last AIRED one has to be in here. The display fields are what the local half
 * already knows (the watch-history row's own name and artwork); the MDBList half
 * leaves them null and the card falls back to what TMDB resolves.
 */
internal data class CaughtUpShowCandidate(
    val parentId: String,
    val watchedEpisodes: Set<Pair<Int, Int>>,
    val title: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val clearLogo: String? = null,
    /**
     * Which source proved this candidate: `local`, `mdblist`, `trakt`,
     * `bingecat`, `anilist`, `kitsu` or `mal`.
     *
     * The winner's own source: the card's identity, display fields and
     * tracker-or-not verdict come from this candidate. Carried for the rail's
     * own trace line (F2c), so a future miss reads as "this show was known by
     * nobody" or "only this tracker knew it" instead of a bare count.
     */
    val source: String = "local",
    /**
     * Every source that contributed evidence to this candidate, this one first
     * (spec 2026-11-29, G2).
     *
     * [watchedEpisodes] is the UNION of every source's pairs for the show, so a
     * single `source` iter no longer says who knew it - the F2c line would
     * report `@local` for a show whose finale only Trakt held. Diagnostics only;
     * nothing branches on it. Empty on a candidate that has not been through
     * [mergeCaughtUpCandidates], and a single-source candidate carries just its
     * own `source`.
     */
    val evidenceSources: Set<String> = emptySet(),
    /**
     * True when the candidate came from a tracker ACCOUNT rather than this
     * profile's own history. The card is then built as a tracker card, which
     * decides its badge and chip. No sibling-ownership filter applies to it
     * (spec 2026-12-01): Simkl, Trakt, MDBList and BingeCat all resolve per
     * ACTIVE profile, so a tracker candidate can only come from the account
     * signed in here.
     */
    val fromTracker: Boolean = false,
    /**
     * True when this candidate is an in-progress anime entry (spec 2026-11-29,
     * F1): its next unaired episode is advertised although the viewer has a
     * backlog. False for every other source, including COMPLETED anime.
     *
     * The card builder's only use is to skip the caught-up gate; nothing else
     * branches on it, and every existing constructor leaves it at the default.
     */
    val inProgress: Boolean = false,
    /** Batch H: AniList's exact next-airing instant (epoch seconds). */
    val nextAiringAtSeconds: Long? = null,
    /** Batch H: AniList's absolute next-airing episode number. */
    val nextAiringEpisodeNumber: Int? = null
)

/**
 * Whether the episode TMDB names as `next_episode_to_air` is genuinely still
 * ahead of this viewer - the guard that keeps a stale cached detail from
 * building a phantom "Next up" card.
 *
 * Reported: after finishing the last aired episode of a show, the Upcoming rail
 * showed "Next up" for the episode that had just been watched, with no episode
 * title. The cached series detail had been fetched before that episode aired,
 * so TMDB's `next_episode_to_air` still named it; the viewer was caught up on
 * everything aired, so the card was built and shown - and on the next launch,
 * once the detail cache had rolled over, it vanished on its own. A "next"
 * episode that has already been watched, or whose air date is already behind
 * us, is not next, and the builder must not emit it.
 *
 * Two checks, deliberately different in strength:
 *  - the watched-set check is airtight and comes from the parser's own
 *    [CaughtUpShowCandidate.watchedEpisodes] (no extra fetch), because it does
 *    not depend on TMDB's data being fresh; and
 *  - the air-date check covers the case the watched set cannot see - an
 *    episode that has aired but was never recorded watched here.
 *
 * Only a date in the PAST condemns the episode. TMDB's episode dates are a
 * calendar day with no time of day, so a date that merely equals today can be
 * fifteen hours away - the schedule builder counts today as still to come, and
 * an air-day card is the one the viewer most wants. This mirrors
 * [isAiredOrUnknown], which also only treats a past date as aired.
 *
 * A missing or unparseable air date fails OPEN (the episode is kept), matching
 * the rail's existing authority for "is this upcoming": the schedule builder's
 * second-source air-date correction drops a date it cannot place, and an
 * unknown date is never on its own a reason to hide a card.
 *
 * [today] is injectable so the boundary can be tested without a clock; every
 * caller in the app takes the default.
 */
internal fun nextAirStillUpcoming(
    seasonNumber: Int?,
    episodeNumber: Int?,
    airDate: String?,
    watchedEpisodes: Set<Pair<Int, Int>>,
    today: LocalDate = LocalDate.now()
): Boolean {

    if (
        seasonNumber != null &&
        episodeNumber != null &&
        watchedEpisodes.contains(seasonNumber to episodeNumber)
    ) {
        return false
    }

    if (airDateIsPast(airDate, today)) return false

    return true
}

/**
 * Whether an episode's air date is already behind [today].
 *
 * A missing or unparseable date is NOT past: the rail's rule is that an
 * unknown date is never on its own a reason to hide an episode (see
 * [nextAirStillUpcoming] and the schedule builder's second-source correction).
 * Shared with [firstUnairedEpisode] so the two cannot disagree about what
 * "past" means.
 */
private fun airDateIsPast(airDate: String?, today: LocalDate): Boolean {
    val date =
        airDate?.let { raw ->
            runCatching { LocalDate.parse(raw) }.getOrNull()
        }

    return date != null && date.isBefore(today)
}

/**
 * The first episode in a season list that is still worth advertising: not
 * already watched, and not already aired.
 *
 * This is the derivation the Upcoming rail needs when TMDB's
 * `next_episode_to_air` is stale. That field is read out of a series detail
 * cached for up to 30 days on disk, and it rolls every week for a show
 * mid-season - so a cached detail can still name the episode the viewer just
 * watched, or one that aired days ago, and both Upcoming legs would drop the
 * card instead of showing the real next episode. The season episode list is a
 * different, fresher fetch (the one Detail already shows), so the card can be
 * re-derived from it.
 *
 * The three filters, in the order the rail's own rules apply them:
 *  - a row with no real episode number is not an episode (unnamed/`E00` rows
 *    survive in some season lists - see `namedEpisodesOnly`);
 *  - [startEpisode] walks past everything before it, for the tracker leg whose
 *    target is Simkl's own next episode (an unwatched episode BEFORE that
 *    target is not what the rail should advertise);
 *  - the watched set comes from the candidate's own evidence, and a past air
 *    date is the evidence the watched set cannot see.
 *
 * [episodes] is sorted by episode number first, so the answer does not depend
 * on the order a cache happened to store the list in. [today] is injectable so
 * the boundary can be tested without a clock.
 */
internal fun firstUnairedEpisode(
    episodes: List<ResolvedEpisode>,
    watchedEpisodes: Set<Pair<Int, Int>>,
    seasonNumber: Int,
    startEpisode: Int? = null,
    today: LocalDate = LocalDate.now()
): ResolvedEpisode? =
    episodes
        .asSequence()
        .filter { episode -> namedEpisodeNumber(episode.episodeNumber) != null }
        .filter { episode -> startEpisode == null || episode.episodeNumber >= startEpisode }
        .sortedBy { episode -> episode.episodeNumber }
        .filter { episode -> (seasonNumber to episode.episodeNumber) !in watchedEpisodes }
        .firstOrNull { episode -> !airDateIsPast(episode.airDate, today) }

/**
 * One candidate per show with completed episodes, most recently completed
 * first, capped at [max].
 *
 * The rows are the ones [com.kennyb1201.kbstream.data.history.WatchHistoryDao
 * .getCompletedSeriesRows] returns: completed, non-movie, ordered by completion
 * time. A show's newest row is therefore its first appearance, and the map's
 * insertion order is the completion order of the shows.
 *
 * Movies are dropped (there is no "next episode" to wait for) along with any
 * row that names no real episode: a completed row without a season/episode pair
 * proves nothing about progress, and counting it as watched would let a show
 * read as caught up on evidence that does not exist.
 */
internal fun localCaughtUpCandidates(
    rows: List<CompletedSeriesRow>,
    max: Int
): List<CaughtUpShowCandidate> {
    if (max <= 0) return emptyList()

    val byParent = LinkedHashMap<String, MutableList<CompletedSeriesRow>>()

    rows.forEach { row ->
        val parentId = row.parentId.trim().takeIf { it.isNotBlank() } ?: return@forEach
        if (upNextMediaType(row.type) == "movie") return@forEach
        byParent.getOrPut(parentId) { mutableListOf() }.add(row)
    }

    return byParent.entries
        .asSequence()
        .mapNotNull { (parentId, showRows) ->
            val watched = completedEpisodePairs(showRows)
            if (watched.isEmpty()) return@mapNotNull null

            val newest = showRows.first()

            CaughtUpShowCandidate(
                parentId = parentId,
                watchedEpisodes = watched,
                title = newest.name?.takeIf { it.isNotBlank() },
                // F7.4: completed rows project hasArt only, not art URLs.
                poster = null,
                backdrop = null,
                clearLogo = null,
                source = "local"
            )
        }
        .take(max)
        .toList()
}

/**
 * The (season, episode) pairs a set of completed rows proves watched. An
 * episode numbered 0 is no episode at all (see namedEpisodeNumber), and a row
 * with no season cannot be placed in the run the rule walks.
 */
internal fun completedEpisodePairs(
    rows: List<CompletedSeriesRow>
): Set<Pair<Int, Int>> =
    rows.mapNotNull { row ->
        val season = row.season
        val episode = namedEpisodeNumber(row.episode)
        if (season != null && season > 0 && episode != null) {
            season to episode
        } else {
            null
        }
    }.toSet()

/**
 * MDBList's caught-up candidates: the shows its watched snapshot knows progress
 * for, with the episodes that snapshot lists watched.
 *
 * The snapshot carries two id forms per show - `"tt1234567"` and `"tmdb:456"`
 * (see MdbListClient.addKey) - and the same doubling on every episode key
 * (`"tt1234567:2:5"`). Both forms are kept: dropping either would lose shows
 * the tracker knows by only one id. What the leg must NOT do is count them
 * twice: [max] is a ceiling on SHOWS looked up, and a show's two forms are one
 * show (spec 2026-11-29).
 *
 * Pairing comes from [aliases], the snapshot's own `tmdb:`-to-`tt` map, filled
 * where the download still had both ids in one `ids` object. The two key sets
 * alone cannot pair them ([upNextIdentifier] turns `"tmdb:456"` into `"456"`
 * and leaves `"tt1234567"` alone), and the downstream collapse in
 * `selectUpcomingPerShow` runs after this cap - so a show counted twice here
 * spends a slot a different show needed. A show with no pairing (never seen with
 * both ids) still yields both forms: one card either way, through the
 * downstream collapse. A show with no episode keys is skipped rather than
 * guessed at: "started" is not "watched the aired run".
 *
 * [known] is the set of identities earlier legs already admitted
 * ([upNextIdentities]), so a show local history proved is skipped before it can
 * spend one of [max]'s slots - it would be merged away later anyway, having
 * already cost the rail a different show's place.
 */
internal fun mdbListCaughtUpCandidates(
    startedShowKeys: Set<String>,
    episodeKeys: Set<String>,
    max: Int,
    aliases: Map<String, String> = emptyMap(),
    known: Set<String> = emptySet()
): List<CaughtUpShowCandidate> {
    if (max <= 0) return emptyList()

    val covered = mdbListCoveredIdentities(known, aliases)

    // Canonical show identity: the "tt…" form when the key is one or maps to
    // one, else the same normaliser mergeCaughtUpCandidates uses. Sorted, so
    // the slice the cap takes is deterministic (the snapshot has no order).
    val byShow = LinkedHashMap<String, MutableList<String>>()
    for (key in startedShowKeys.map { it.trim() }.filter { it.isNotBlank() }.sorted()) {
        val canonical = mdbListCanonicalShowKey(key, aliases)
        if (canonical in covered) continue
        byShow.getOrPut(canonical) { mutableListOf() } += key
    }

    val out = ArrayList<CaughtUpShowCandidate>()

    for (forms in byShow.values) {
        // The UNION of the episode pairs under every form of the show: strictly
        // more evidence than either form alone, and equal to either one in the
        // normal case where both forms list the same episodes.
        val watched = forms
            .flatMapTo(mutableSetOf()) { form -> mdbListEpisodePairs(form, episodeKeys) }
        if (watched.isEmpty()) continue

        out += CaughtUpShowCandidate(
            // The "tt…" form is the identity the rest of the app speaks (local
            // parents, Trakt's preference), so the merge can dedupe the string.
            parentId = forms.firstOrNull { it.startsWith("tt") } ?: forms.first(),
            watchedEpisodes = watched,
            source = "mdblist",
            fromTracker = true
        )

        // Counts distinct SHOWS now, which is what [max] was always meant to
        // bound.
        if (out.size >= max) break
    }

    return out
}

/**
 * The episodes MDBList knows for shows an earlier leg already proved (spec
 * 2026-11-29, G2).
 *
 * [mdbListCaughtUpCandidates] skips a covered show BEFORE it builds a
 * candidate, which is right for the cap - the slot goes to a show only the
 * tracker knows - and wrong for the evidence: the tracker's episode pairs for
 * that show, up to and including a finale only it recorded, never reached the
 * merge, so the local winner's smaller set was the only evidence its card's
 * caught-up re-check ever saw. This is the other half of that skip: identical
 * pairing and per-form union, restricted to the COVERED shows, shipped into the
 * merge input where the union folds it into the local winner.
 *
 * No cap of its own: [known] is bounded by the earlier legs' caps, so this list
 * is bounded by construction, and a known show still spends no MDBList slot.
 */
internal fun mdbListKnownShowEvidence(
    startedShowKeys: Set<String>,
    episodeKeys: Set<String>,
    aliases: Map<String, String> = emptyMap(),
    known: Set<String> = emptySet()
): List<CaughtUpShowCandidate> {
    if (known.isEmpty()) return emptyList()

    val covered = mdbListCoveredIdentities(known, aliases)
    if (covered.isEmpty()) return emptyList()

    val byShow = LinkedHashMap<String, MutableList<String>>()
    for (key in startedShowKeys.map { it.trim() }.filter { it.isNotBlank() }.sorted()) {
        val canonical = mdbListCanonicalShowKey(key, aliases)
        if (canonical !in covered) continue
        byShow.getOrPut(canonical) { mutableListOf() } += key
    }

    val out = ArrayList<CaughtUpShowCandidate>()
    for (forms in byShow.values) {
        val watched =
            forms.flatMapTo(mutableSetOf()) { form -> mdbListEpisodePairs(form, episodeKeys) }
        if (watched.isEmpty()) continue

        out += CaughtUpShowCandidate(
            parentId = forms.firstOrNull { it.startsWith("tt") } ?: forms.first(),
            watchedEpisodes = watched,
            source = "mdblist",
            fromTracker = true
        )
    }

    return out
}

/**
 * The canonical identity of one snapshot show key: its `tt` twin through
 * [aliases] when it has one, else [upNextIdentifier]'s normal form.
 */
internal fun mdbListCanonicalShowKey(
    key: String,
    aliases: Map<String, String>
): String {
    val paired = aliases[key] ?: key
    return upNextIdentifier(paired) ?: paired
}

/**
 * [known] with every identity the alias map ties to it, in BOTH directions.
 *
 * A local row keyed `"tt1234567"` must cover the leg's `"tmdb:456"` form of the
 * same show, and a local `"tmdb:456"` row must cover the leg's `"tt1234567"`.
 * Without this the skip would only ever fire on the exact spelling a source
 * happened to use, which is the same one-form-only assumption that made the cap
 * count keys instead of shows.
 */
internal fun mdbListCoveredIdentities(
    known: Set<String>,
    aliases: Map<String, String>
): Set<String> {
    if (known.isEmpty()) return emptySet()

    val normalised = known.mapTo(mutableSetOf()) { id -> upNextIdentifier(id) ?: id }
    val covered = normalised.toMutableSet()

    for ((tmdbKey, imdb) in aliases) {
        val tmdbIdentity = upNextIdentifier(tmdbKey) ?: tmdbKey
        val imdbIdentity = upNextIdentifier(imdb) ?: imdb
        if (tmdbIdentity in normalised || imdbIdentity in normalised) {
            covered += tmdbIdentity
            covered += imdbIdentity
        }
    }

    return covered
}

/**
 * The normalised identities of [candidates], for a leg's `known` set.
 *
 * The same normalisation [mergeCaughtUpCandidates] dedupes by, so a candidate
 * skipped as "already known" is exactly one the merge would have dropped.
 */
internal fun upNextIdentities(candidates: List<CaughtUpShowCandidate>): Set<String> =
    candidates.mapTo(mutableSetOf()) { candidate ->
        upNextIdentifier(candidate.parentId) ?: candidate.parentId
    }

/**
 * Trakt's caught-up candidates: the shows its watched snapshot holds a play
 * for, with the episodes that snapshot lists watched.
 *
 * Trakt was evidence rather than a source: its watched episodes were already
 * unioned into the per-show watched set, so a show tracked on Trakt alone was
 * provably caught up and still had nowhere to announce its next episode. This
 * is that half, built the way the MDBList one is - from the snapshot the app
 * already fetches and caches (`TraktRepository.watchedSnapshot()`), so
 * contributing it costs a lookup, never a request.
 *
 * Order is the snapshot's own: `/sync/watched/shows` answers most recently
 * watched first, so [max] trims the shows this account has not touched in the
 * longest time. That is the only ordering Trakt gives us and the one the rail
 * wants, so it is kept rather than re-sorted.
 *
 * Identity: every row carries all of its id forms, and the IMDb flavour is
 * preferred because that is how the other halves key (local history parents are
 * IMDb ids, and MDBList prefers its `tt…` key) - so the same show arriving from
 * two sources collapses in the schedule builder instead of becoming two cards.
 * A `tmdb:<n>` key is the fallback, and any other canonical form after it. A
 * row with no watched episode is skipped for the MDBList half's reason:
 * "started" is not "watched the aired run".
 *
 * [known] is the set of identities earlier legs already admitted
 * ([upNextIdentities]). Because [max] trims the least recently watched shows,
 * and "most recent" is also exactly the set local history most likely proves, a
 * covered show used to spend a slot a Trakt-only show needed - the merge then
 * dropped it, after the slot was gone. So a covered show is skipped BEFORE the
 * cap, counting neither the slot nor (in the common one-row case) a second look.
 *
 * The covered test reads EVERY id form the row carries (`TraktIdKeys.from` gives
 * `tt…`, `tmdb:<n>`, `trakt:<n>` at once), through the same normaliser the merge
 * dedupes by - so a local `"ttX"` meets the row's `tt` form and a local
 * `"tmdb:456"` meets its `tmdb` form. What it cannot do is pair a local `"ttX"`
 * with a row that carries only `"tmdb:456"`: that needs a lookup, and the
 * downstream `selectUpcomingPerShow` collapse stays the backstop there - never a
 * duplicate card, just an unrecovered slot.
 *
 * One row per show, in first-seen order: `/sync/watched/shows` answers one row
 * per show in practice, so the grouping is defensive - but the slot accounting
 * has to be right either way, and duplicate rows for one show union their
 * episode sets rather than spending two slots (the MDBList leg's shape).
 */
internal fun traktCaughtUpCandidates(
    snapshot: TraktWatchedSnapshot,
    max: Int,
    known: Set<String> = emptySet()
): List<CaughtUpShowCandidate> {
    if (max <= 0) return emptyList()

    // Groups by canonical show identity, preserving the snapshot's own
    // most-recently-watched-first order.
    val byShow = LinkedHashMap<String, MutableList<TraktShowWatch>>()
    for (row in snapshot.shows) {
        if (row.episodes.isEmpty()) continue

        val canonical = row.idKeys
            .firstOrNull { it.startsWith("tt") }
            ?.let { upNextIdentifier(it) }
            ?: row.idKeys.firstNotNullOfOrNull { upNextIdentifier(it) }
            ?: continue

        byShow.getOrPut(canonical) { mutableListOf() } += row
    }

    val out = ArrayList<CaughtUpShowCandidate>(max)

    for ((_, rows) in byShow) {
        val covered = rows.any { row ->
            row.idKeys.any { key -> (upNextIdentifier(key) ?: key) in known }
        }
        if (covered) continue

        val watched = rows.flatMapTo(mutableSetOf()) { it.episodes }
        if (watched.isEmpty()) continue

        val parentId = rows.firstNotNullOfOrNull { row ->
            row.idKeys.firstOrNull { it.startsWith("tt") }
        } ?: rows.firstNotNullOfOrNull { row ->
            row.idKeys.firstOrNull { it.startsWith("tmdb:") }
        } ?: rows.first().idKeys.firstOrNull() ?: continue

        out += CaughtUpShowCandidate(
            parentId = parentId,
            watchedEpisodes = watched,
            source = "trakt",
            fromTracker = true
        )

        // Counts shows admitted, not rows read - the same slot discipline the
        // MDBList leg gained (spec 2026-11-29).
        if (out.size >= max) break
    }

    return out
}

/**
 * The episodes Trakt knows for shows an earlier leg already proved (spec
 * 2026-11-29, G2).
 *
 * Same shape as [mdbListKnownShowEvidence]: [traktCaughtUpCandidates] drops a
 * covered show before the cap (a slot a Trakt-only show needed), and the row's
 * episode set - the finale watched on another device, say - went with it. This
 * walks the same grouping and keeps only the covered shows, so the evidence
 * reaches the merge without spending the cap it never needed.
 *
 * No cap: the covered set is bounded by the earlier legs' caps. One candidate
 * per show, rows of one show unioned exactly as the admitted path unions them.
 */
internal fun traktKnownShowEvidence(
    snapshot: TraktWatchedSnapshot,
    known: Set<String> = emptySet()
): List<CaughtUpShowCandidate> {
    if (known.isEmpty()) return emptyList()

    val byShow = LinkedHashMap<String, MutableList<TraktShowWatch>>()
    for (row in snapshot.shows) {
        if (row.episodes.isEmpty()) continue

        val canonical = row.idKeys
            .firstOrNull { it.startsWith("tt") }
            ?.let { upNextIdentifier(it) }
            ?: row.idKeys.firstNotNullOfOrNull { upNextIdentifier(it) }
            ?: continue

        byShow.getOrPut(canonical) { mutableListOf() } += row
    }

    val out = ArrayList<CaughtUpShowCandidate>()
    for ((_, rows) in byShow) {
        // The same id-form test the admitted path skips on, so the two halves
        // partition one show the same way: a local `"ttX"` is met by the row's
        // `tt` form, a local `"tmdb:456"` by its tmdb form.
        val covered = rows.any { row ->
            row.idKeys.any { key -> (upNextIdentifier(key) ?: key) in known }
        }
        if (!covered) continue

        val watched = rows.flatMapTo(mutableSetOf()) { it.episodes }
        if (watched.isEmpty()) continue

        val parentId = rows.firstNotNullOfOrNull { row ->
            row.idKeys.firstOrNull { it.startsWith("tt") }
        } ?: rows.firstNotNullOfOrNull { row ->
            row.idKeys.firstOrNull { it.startsWith("tmdb:") }
        } ?: rows.first().idKeys.firstOrNull() ?: continue

        out += CaughtUpShowCandidate(
            parentId = parentId,
            watchedEpisodes = watched,
            source = "trakt",
            fromTracker = true
        )
    }

    return out
}

/**
 * The episodes BingeCat knows for shows an earlier leg already proved (spec
 * 2026-11-29, G2).
 *
 * [bingeCatCaughtUpCandidates]' `known` filter is one line over the feed's own
 * rows, so its evidence half is the same filter inverted: the covered shows,
 * with the episode sets the feed already carries. No cap and no new read - the
 * snapshot was downloaded for the admitted path either way.
 */
internal fun bingeCatKnownShowEvidence(
    snapshot: BingeCatWatchedSnapshot,
    known: Set<String> = emptySet()
): List<CaughtUpShowCandidate> {
    if (known.isEmpty()) return emptyList()

    return snapshot.shows
        .asSequence()
        .filter { show -> show.episodes.isNotEmpty() }
        .filter { show -> (upNextIdentifier(show.parentId) ?: show.parentId) in known }
        .map { show ->
            CaughtUpShowCandidate(
                parentId = show.parentId,
                watchedEpisodes = show.episodes,
                source = "bingecat",
                fromTracker = true
            )
        }
        .toList()
}

/**
 * The rail's candidate set: this profile's own history, plus every tracker's,
 * one entry per show (F2b/F3a).
 *
 * The union is the whole rule. A show is a candidate when ANY source lists it,
 * so no tracker can veto another and none is required: with Simkl unconfigured
 * the rail is still built from the local rows and the other trackers' snapshots.
 *
 * And the union is over EVIDENCE, not just identity (spec 2026-11-29, G2): a
 * group's [CaughtUpShowCandidate.watchedEpisodes] is every source's pairs for
 * that show, while the FIRST candidate still supplies the identity, the title,
 * the artwork and [CaughtUpShowCandidate.source]. The local candidate therefore
 * wins a collision (it carries this profile's own name and artwork) and a
 * tracker duplicate loses to the earlier tracker, exactly as before - but the
 * loser's episodes are no longer dropped with it. That was the bug: local
 * history knew a show through S2E7 and Trakt knew the finale S2E8, the local
 * candidate won, the Trakt pair went with the dropped duplicate, and the
 * card's caught-up re-check refused evidence the rail had already collected.
 *
 * Keeping only the winner's DISPLAY fields and unioning the evidence also
 * settles a second case for free: when the union adds the episode TMDB names as
 * next, the card no longer advertises an episode another device already watched
 * ([nextAirStillUpcoming] and the season derivation read the same set).
 *
 * No new trust is created: every source here can already earn a card on its own
 * evidence, and the caught-up gate still runs on the merged candidate (see
 * `buildCaughtUpUpcomingCard`). The union only decides WHOSE pairs count.
 *
 * Sized and ordered exactly as before: one entry per show, the local candidates
 * in their order then each tracker's first-seen order. The schedule builder
 * still collapses any id twins this cannot pair by resolved TMDB id (see
 * `selectUpcomingPerShow`).
 */
internal fun mergeCaughtUpCandidates(
    local: List<CaughtUpShowCandidate>,
    trackers: List<CaughtUpShowCandidate>
): List<CaughtUpShowCandidate> {
    if (trackers.isEmpty()) return local

    // One group per normalised identity, in the order the sources named it: the
    // local candidates first, then the trackers in the order they arrived
    // (mdbList, trakt, bingecat, anime - plus each leg's evidence half).
    val groups = LinkedHashMap<String, MutableList<CaughtUpShowCandidate>>()
    fun group(candidate: CaughtUpShowCandidate) {
        val identity = upNextIdentifier(candidate.parentId) ?: candidate.parentId
        groups.getOrPut(identity) { mutableListOf() } += candidate
    }
    local.forEach(::group)
    trackers.forEach(::group)

    return groups.values.map { members ->
        val winner = members.first()
        if (members.size == 1) {
            return@map winner.copy(evidenceSources = setOf(winner.source))
        }

        winner.copy(
            // Set union over (season, episode) pairs: a pair every source holds
            // is one pair, and both consumers are membership tests
            // (isCaughtUpOnLastAired, nextAirStillUpcoming), so nothing can be
            // inflated by counting the same episode twice.
            watchedEpisodes =
                members.flatMapTo(LinkedHashSet()) { member -> member.watchedEpisodes },
            // Whoever knew the show, the winner first - the line's `@source` is
            // still the winner's, and this is the added evidence beside it.
            evidenceSources = members.mapTo(LinkedHashSet()) { member -> member.source }
        )
    }
}

/**
 * BingeCat's caught-up candidates (F2a): the shows its watched feed holds
 * episode plays for, with those episodes as the evidence.
 *
 * The fourth source, and the one R2 is about: a viewer who runs no Simkl, or
 * whose Simkl library is stale, still has a tracker's own record of what was
 * watched - provided the grant carries `history:read`, which the repository
 * gates before it reads. Nothing about the SHOW changes here: its identity is
 * the same IMDb-first key the other halves use (see
 * `bingeCatWatchedSnapshot`), and its evidence is a set of (season, episode)
 * pairs, so the rail's gate reads it exactly as it reads Trakt's.
 *
 * A snapshot that never arrived (no token, no scope, a failed page) is not
 * passed here at all: the caller's `orEmpty()` makes this half empty, and the
 * rail is what the other sources proved.
 *
 * [known] is the set of identities earlier legs already admitted
 * ([upNextIdentities]), filtered before the `.take(max)` - the feed is
 * newest-first, so a show local history also proved would otherwise spend one of
 * the first slots on a card the merge then drops. No grouping is needed here:
 * the fold already yields one entry per parent id
 * (`BingeCatWatchedSnapshot`, one entry per parent). The residual is Trakt's: a
 * `"tmdb:<n>"` parent cannot meet a local `"tt…"` twin without a lookup, and the
 * downstream collapse is the backstop.
 */
internal fun bingeCatCaughtUpCandidates(
    snapshot: BingeCatWatchedSnapshot,
    max: Int,
    known: Set<String> = emptySet()
): List<CaughtUpShowCandidate> {
    if (max <= 0) return emptyList()

    return snapshot.shows
        .asSequence()
        .filter { show -> show.episodes.isNotEmpty() }
        .filter { show -> (upNextIdentifier(show.parentId) ?: show.parentId) !in known }
        .take(max)
        .map { show ->
            CaughtUpShowCandidate(
                parentId = show.parentId,
                watchedEpisodes = show.episodes,
                source = "bingecat",
                fromTracker = true
            )
        }
        .toList()
}

/**
 * The (season, episode) pairs the snapshot lists for one show key. Keys are
 * `"<showId>:<season>:<episode>"`, and the id is matched with its `:` appended
 * so `"tt123"` cannot swallow `"tt1234"`'s episodes.
 */
internal fun mdbListEpisodePairs(
    showKey: String,
    episodeKeys: Set<String>
): Set<Pair<Int, Int>> {
    val prefix = "$showKey:"

    return episodeKeys
        .asSequence()
        .filter { it.startsWith(prefix) }
        .mapNotNull { key ->
            val parts = key.removePrefix(prefix).split(':')
            val season = parts.getOrNull(0)?.toIntOrNull()
            val episode = parts.getOrNull(1)?.toIntOrNull()
            if (season != null && season > 0 && episode != null && episode > 0) {
                season to episode
            } else {
                null
            }
        }
        .toSet()
}

/**
 * The same pairs as [mdbListEpisodePairs], for every show at once.
 *
 * The calendar asks about ~100 shows per month and passes each one's id
 * spellings, and the old per-show call scanned the whole account-wide key set
 * for every spelling. One pass over the keys here builds the by-show index
 * those lookups then answer from in O(1). Keys are `"<showId>:<season>:<episode>"`
 * with the id itself free to contain `:`, so the split is anchored at the LAST
 * two separators, which is the same suffix the prefix match selected.
 */
internal fun mdbListEpisodePairsByShow(
    episodeKeys: Set<String>
): Map<String, Set<Pair<Int, Int>>> {
    if (episodeKeys.isEmpty()) return emptyMap()
    val out = HashMap<String, MutableSet<Pair<Int, Int>>>()
    for (raw in episodeKeys) {
        val episodeAt = raw.lastIndexOf(':')
        if (episodeAt <= 0) continue
        val seasonAt = raw.lastIndexOf(':', episodeAt - 1)
        if (seasonAt <= 0 || seasonAt >= episodeAt - 1) continue
        val episode = raw.substring(episodeAt + 1).toIntOrNull() ?: continue
        val season = raw.substring(seasonAt + 1, episodeAt).toIntOrNull() ?: continue
        if (season <= 0 || episode <= 0) continue
        val showKey = raw.substring(0, seasonAt)
        if (showKey.isEmpty()) continue
        out.getOrPut(showKey) { LinkedHashSet() }.add(season to episode)
    }
    return out
}
