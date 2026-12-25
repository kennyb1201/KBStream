package com.kennyb1201.kbstream.ui.home

import android.util.Log
import com.kennyb1201.kbstream.data.anime.AnimeTrackerEntry
import com.kennyb1201.kbstream.data.anime.AnimeTrackerStatus
import com.kennyb1201.kbstream.data.anime.animeTmdbTitleMatch
import com.kennyb1201.kbstream.data.anime.animeWatchedEpisodes
import com.kennyb1201.kbstream.data.anime.normalizeAnimeTitle
import com.kennyb1201.kbstream.data.tmdb.TmdbDetailLookup
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository

/**
 * The TMDB side of the anime legs (spec 2026-11-13, F2).
 *
 * Neither AniList nor Kitsu carries a TMDB id, so every anime entry has to be
 * joined to the catalogue this app is built on before it can become a card. That
 * join is one title match - exact after normalization, never fuzzy - and one
 * walk over TMDB's seasons to turn the service's ABSOLUTE episode progress into
 * the (season, episode) pairs the rest of the app speaks.
 *
 * Shared by Home's Continue Watching/Upcoming legs and the Library calendar, so
 * the two do not each pay for the same search, and so they cannot disagree about
 * which TMDB show an anime is.
 */
internal object AnimeTrackerRail {

    /**
     * Remembered title -> parent id, for the process.
     *
     * A null value means "no exact TMDB match", which is an answer worth
     * remembering: a rail rebuild and a profile switch ask about the same anime,
     * and a search costs a request.
     */
    private val parentIdCache = HashMap<String, String?>()

    /** The `tmdb:<id>` parent id an anime entry describes, or null. */
    suspend fun parentIdFor(
        tmdb: TmdbRepository,
        titles: List<String>
    ): String? {
        for (title in titles) {
            val key = normalizeAnimeTitle(title)
            if (key.isEmpty()) continue

            if (parentIdCache.containsKey(key)) {
                parentIdCache[key]?.let { remembered -> return remembered }
                continue
            }

            val results =
                runCatching { tmdb.searchTvOrNull(title) }.getOrNull().orEmpty()

            val match =
                results.firstOrNull { result ->
                    animeTmdbTitleMatch(titles, result.name ?: result.title)
                }

            val parentId = match?.let { "tmdb:${it.id}" }
            parentIdCache[key] = parentId
            if (parentId != null) return parentId
        }
        return null
    }

    /**
     * The (season, episode) pairs [progress] covers.
     *
     * AniList and Kitsu count an anime's episodes absolutely; TMDB files them in
     * seasons. Season 0 (specials) is not part of that count, so the walk skips
     * it - [animeWatchedEpisodes] does the arithmetic.
     */
    suspend fun watchedPairs(
        tmdb: TmdbRepository,
        parentId: String,
        progress: Int
    ): Set<Pair<Int, Int>> {
        val lookup =
            runCatching { tmdb.lookupDetailForRawId(parentId, "series") }.getOrNull()
                as? TmdbDetailLookup.Found ?: return emptySet()

        val counts =
            lookup.detail.seasons.map { season ->
                season.seasonNumber to (season.episodeCount ?: 0)
            }

        return animeWatchedEpisodes(progress, counts)
    }

    /**
     * The Upcoming candidates an anime leg's COMPLETED entries prove.
     *
     * A COMPLETED entry is a caught-up show: nothing left to resume, and its next
     * aired-or-upcoming episode is what the rail should advertise - the same rule
     * the Simkl caught-up leg applies.
     *
     * An IN_PROGRESS entry is NOT this list's: these candidates are let past the
     * caught-up gate by virtue of the status they were filtered on, so an entry
     * with a backlog would be advertised as caught up. Since spec 2026-11-29 it
     * reaches Upcoming too, but through [inProgressCandidates], which carries the
     * flag that gate reads.
     *
     * [max] bounds ADMITTED shows, not entries read (spec 2026-11-29). Taking the
     * first `max` entries before resolving spent the cap - and a TMDB search each
     * - on entries that then failed the title join or the season walk, so
     * resolvable anime behind them never got a candidate. So the resolve runs
     * first and the cap counts what came out of it. The per-service cap is
     * unchanged; only the work that can consume it is.
     *
     * The scan is bounded because the cap is a work bound first: at most `2 * max`
     * entries reach the join, so an all-unresolvable list of 300 costs 50 searches
     * instead of walking it, and the common case (everything resolves) still costs
     * exactly `max` - what it cost before.
     *
     * [known] is the set of identities earlier legs already admitted
     * ([upNextIdentities]), and it grows with this call's own admissions so one
     * show cannot be admitted twice. The skip necessarily comes AFTER the title
     * join: an anime entry carries no TMDB id until then, so a known show still
     * pays the (usually cached) search - what it does not pay is a slot.
     *
     * Since spec 2026-11-29 (G2) a covered show need not be dropped silently
     * either: when [knownEvidence] is supplied, its [watchedPairs] are collected
     * there beside the admitted cards. An anime leg's progress count is the only
     * record of what was watched on another device, and a local winner whose set
     * stopped at the previous episode must not shadow the finale this service
     * knows. The pairs cost one (cached) detail read each and stay inside the
     * same attempt budget above, and they never touch [out], so the cap still
     * counts admitted shows only.
     *
     * [knownEvidence] is opt-in because the Library calendar shares this walk
     * and does not merge candidates: it wants exactly the admit-or-drop list
     * this function returned before that spec.
     */
    suspend fun caughtUpCandidates(
        tmdb: TmdbRepository,
        entries: List<AnimeTrackerEntry>,
        source: String,
        max: Int,
        known: Set<String> = emptySet(),
        knownEvidence: MutableCollection<CaughtUpShowCandidate>? = null
    ): List<CaughtUpShowCandidate> {
        if (max <= 0) return emptyList()

        // The cheap gate, unchanged and still before any I/O: these entries
        // cannot prove anything, so they cost no search and no slot.
        val finished =
            entries.filter { entry ->
                entry.status == AnimeTrackerStatus.COMPLETED && entry.progress > 0
            }

        val out = ArrayList<CaughtUpShowCandidate>(max)
        val admitted = HashSet<String>()
        var attempts = 0
        val attemptBudget = max * 2

        for (entry in finished) {
            if (out.size >= max || attempts >= attemptBudget) break

            attempts += 1
            val parentId =
                parentIdFor(tmdb, entry.titles) ?: continue

            val identity = upNextIdentifier(parentId) ?: parentId
            if (identity in known || identity in admitted) {
                if (knownEvidence != null && identity in known && admitted.add(identity)) {
                    val watched = watchedPairs(tmdb, parentId, entry.progress)
                    if (watched.isNotEmpty()) {
                        knownEvidence +=
                            CaughtUpShowCandidate(
                                parentId = parentId,
                                watchedEpisodes = watched,
                                title = entry.titles.firstOrNull(),
                                source = source,
                                fromTracker = true,
                                nextAiringAtSeconds = entry.nextAiringAtSeconds,
                                nextAiringEpisodeNumber = entry.nextAiringEpisode
                            )
                    }
                }
                continue
            }

            val watched = watchedPairs(tmdb, parentId, entry.progress)
            if (watched.isEmpty()) {
                Log.d(
                    "HOME_UPNEXT",
                    "$source caught-up: no watched pair for '${entry.titles.firstOrNull()}'"
                )
                continue
            }

            admitted += identity
            out +=
                CaughtUpShowCandidate(
                    parentId = parentId,
                    watchedEpisodes = watched,
                    title = entry.titles.firstOrNull(),
                    source = source,
                    fromTracker = true,
                    nextAiringAtSeconds = entry.nextAiringAtSeconds,
                    nextAiringEpisodeNumber = entry.nextAiringEpisode
                )
        }

        return out
    }

    /**
     * The Upcoming candidates an anime leg's IN-PROGRESS entries prove (spec
     * 2026-11-29, F1).
     *
     * A CURRENT AniList / Kitsu / MAL entry means "actively following a show
     * that is still airing" (MAL maps watching/current/rewatching to
     * IN_PROGRESS, and joined this fold on 2026-11-30), and the 2026-11-13 spec
     * promised such a show's next unaired episode to Upcoming and the calendar.
     * The Continue Watching card keeps offering the next unwatched AIRED
     * episode; this is the complementary
     * unaired one - a different episode, not a duplicate card, and
     * `selectUpcomingPerShow` collapses a show that arrives through both legs.
     *
     * Same shape and the same per-candidate cost as [caughtUpCandidates] - one
     * cached title search via [parentIdFor], one cached detail via [watchedPairs]
     * - and only the status filter differs. Every candidate carries
     * `inProgress = true`, the one thing `buildCaughtUpUpcomingCard` reads to skip
     * the caught-up gate: the viewer has a backlog here by definition.
     *
     * The cap counts ADMISSIONS, after the title join, exactly as
     * [caughtUpCandidates] does - not the first `max` entries read. Taking before
     * the join spent every slot - and a TMDB search each - on entries that then
     * failed the join or the watched-pair walk, so 25 unresolvable CURRENT titles
     * produced no candidates at all while resolvable ones behind them were never
     * looked at. A CURRENT list is the LONG list on a heavy account, which makes
     * that the common case here rather than a corner, and the two halves would be
     * the only pair in the file capping on opposite sides of the same join. The
     * scan stays bounded at twice the cap, so an all-unresolvable list costs 50
     * searches instead of 25 and the common case still costs `max`.
     *
     * No [known] skip: the two halves are disjoint statuses, so this list cannot
     * duplicate the caught-up one, and a show an earlier leg already admitted is
     * merged into that candidate downstream. Skipping it here would be a silent
     * reordering of which leg wins the flag, for no saved slot.
     */
    suspend fun inProgressCandidates(
        tmdb: TmdbRepository,
        entries: List<AnimeTrackerEntry>,
        source: String,
        max: Int
    ): List<CaughtUpShowCandidate> {
        if (max <= 0) return emptyList()

        // The cheap gate, before any I/O: a non-CURRENT entry can prove nothing.
        val watching =
            entries.filter { entry ->
                entry.status == AnimeTrackerStatus.IN_PROGRESS && entry.progress > 0
            }

        val out = ArrayList<CaughtUpShowCandidate>(max)
        var attempts = 0
        val attemptBudget = max * 2

        for (entry in watching) {
            if (out.size >= max || attempts >= attemptBudget) break

            attempts += 1
            val parentId =
                parentIdFor(tmdb, entry.titles) ?: continue

            val watched = watchedPairs(tmdb, parentId, entry.progress)
            if (watched.isEmpty()) {
                Log.d(
                    "HOME_UPNEXT",
                    "$source in-progress: no watched pair for '${entry.titles.firstOrNull()}'"
                )
                continue
            }

            out +=
                CaughtUpShowCandidate(
                    parentId = parentId,
                    watchedEpisodes = watched,
                    title = entry.titles.firstOrNull(),
                    source = source,
                    fromTracker = true,
                    inProgress = true,
                    nextAiringAtSeconds = entry.nextAiringAtSeconds,
                    nextAiringEpisodeNumber = entry.nextAiringEpisode
                )
        }

        return out
    }

    /** Test hook: forgets the remembered search answers. */
    internal fun clearCacheForTest() {
        parentIdCache.clear()
    }
}
