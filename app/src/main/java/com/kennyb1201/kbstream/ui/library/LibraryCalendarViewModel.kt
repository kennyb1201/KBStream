package com.kennyb1201.kbstream.ui.library

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.data.airdates.TvmazeAirDateRepository
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.bingecat.BingeCatSnapshot
import com.kennyb1201.kbstream.data.bingecat.BingeCatWatchedSnapshot
import com.kennyb1201.kbstream.data.bingecat.bingeCatCalendarShowIds
import com.kennyb1201.kbstream.data.bingecat.bingeCatWatchlistShowIds
import com.kennyb1201.kbstream.data.history.CompletedSeriesRow
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.memory.MemoryPressure
import com.kennyb1201.kbstream.data.memory.ReleaseTier
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.mdblist.MdbListWatchedSnapshot
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.sync.KidsMode
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbEpisodeAirInfo
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.settings.AppRegion
import com.kennyb1201.kbstream.data.tmdb.certificationUsOnly
import com.kennyb1201.kbstream.data.tmdb.episodeCountForSeason
import com.kennyb1201.kbstream.data.tmdb.nextDigitalReleaseDate
import com.kennyb1201.kbstream.data.trakt.TraktIdKeys
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import com.kennyb1201.kbstream.data.trakt.TraktWatchedSnapshot
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.anime.AnimeTintRules
import com.kennyb1201.kbstream.data.anime.AnimeTrackerEntry
import com.kennyb1201.kbstream.data.anime.AnimeAccountResolver
import com.kennyb1201.kbstream.data.anime.AnimeTrackerLegs
import com.kennyb1201.kbstream.data.anime.AnimeTrackerRead
import com.kennyb1201.kbstream.data.anime.KitsuSlice
import com.kennyb1201.kbstream.data.anime.KitsuSliceRules
import com.kennyb1201.kbstream.ui.home.AnimeTrackerRail
import com.kennyb1201.kbstream.ui.home.CaughtUpShowCandidate
import com.kennyb1201.kbstream.ui.home.MAX_ANIME_CAUGHT_UP_CANDIDATES
import com.kennyb1201.kbstream.ui.home.MAX_ANIME_IN_PROGRESS_CANDIDATES
import com.kennyb1201.kbstream.ui.home.MAX_BINGECAT_CAUGHT_UP_UPCOMING_ITEMS
import com.kennyb1201.kbstream.ui.home.MAX_LOCAL_CAUGHT_UP_UPCOMING_ITEMS
import com.kennyb1201.kbstream.ui.home.MAX_MDBLIST_CAUGHT_UP_UPCOMING_ITEMS
import com.kennyb1201.kbstream.ui.home.MAX_TRAKT_CAUGHT_UP_UPCOMING_ITEMS
import com.kennyb1201.kbstream.ui.home.bingeCatCaughtUpCandidates
import com.kennyb1201.kbstream.ui.home.localCaughtUpCandidates
import com.kennyb1201.kbstream.ui.home.mdbListCaughtUpCandidates
import com.kennyb1201.kbstream.ui.home.mdbListEpisodePairsByShow
import com.kennyb1201.kbstream.ui.home.traktCaughtUpCandidates
import com.kennyb1201.kbstream.ui.home.upNextIdentities
import com.kennyb1201.kbstream.ui.home.untilNextLocalMidnightMs
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * Everything the Library calendar renders for one month.
 *
 * [watched] is a flat set of `calendarWatchedKey` strings rather than a
 * per-episode flag on [CalendarEpisode], because watched state changes for
 * reasons the SCHEDULE does not: a mark from Detail, a tracker sync, a
 * profile's own history catching up. Keeping it beside the month is what lets
 * a return to the pane re-tint the rows without rebuilding (or re-requesting)
 * a single air date (see [LibraryCalendarViewModel.refreshWatched]).
 */
data class LibraryCalendarUiState(
    val month: YearMonth = YearMonth.now(),
    val selected: LocalDate = LocalDate.now(),
    /** Batch B4: the device-local day the pane is painting; rolls at midnight. */
    val today: LocalDate = LocalDate.now(),
    val days: Map<LocalDate, List<CalendarEpisode>> = emptyMap(),
    val watched: Set<String> = emptySet(),
    /**
     * True while nothing has landed for [month] yet.
     *
     * A month is no longer all-or-nothing: rows appear as each show resolves
     * (see [LibraryCalendarViewModel.loadMonth]), so this turns false with the
     * FIRST row rather than with the last.
     */
    val loading: Boolean = true,
    /** True when at least one source named a show; false draws the explanation. */
    val hasShows: Boolean = true,
    /**
     * True when the set is empty because every leg that was ASKED failed -
     * "could not ask", not "nothing to ask about" (spec 2026-11-30, audit L5).
     *
     * Unattempted legs never set it: a profile with no tracker connected must
     * keep being told to connect one, which is the copy this flag exists to stop
     * showing to a connected profile whose reads all failed.
     */
    val showSetFailed: Boolean = false,
    /**
     * Batch B1/B2: true only after the month resolution COMPLETED (never on an
     * early 180ms tick while shows are still resolving), so "Nothing scheduled
     * this month" cannot paint as final while the answer is still arriving.
     */
    val resolved: Boolean = false,
    /** At least one show/season leg failed; the month is partial and retryable. */
    val partial: Boolean = false,
    /** Some show-set legs failed while others answered. */
    val showSetPartial: Boolean = false,
    /** Batch B5: retry in flight; busy state for the retry control. */
    val retrying: Boolean = false
) {
    fun episodesOn(day: LocalDate): List<CalendarEpisode> = days[day].orEmpty()

    val monthIsEmpty: Boolean
        get() = days.isEmpty()

    fun isWatched(episode: CalendarEpisode): Boolean =
        calendarWatchedKey(episode.showId, episode.season, episode.episode) in watched
}

/**
 * The Library calendar: a full-year, month-by-month view of every episode of
 * every tracked show that has a date.
 *
 * Deliberately its own ViewModel rather than more state on [LibraryViewModel]:
 * this one fans out over TMDB season payloads for a hundred shows and holds
 * month slices for the session, while the Library's own model is about saved
 * titles. They share the screen, not a lifecycle concern.
 *
 * Nothing here runs on the Home or startup path. The pane calls [open] when it
 * is composed, which is the first and only trigger.
 */
@HiltViewModel
class LibraryCalendarViewModel @Inject constructor(
    application: Application,
    private val tmdbRepository: TmdbRepository,
    private val simklRepository: SimklRepository,
    private val traktRepository: TraktRepository,
    private val bingeCatRepository: BingeCatRepository,
    private val airDateRepository: TvmazeAirDateRepository
) : AndroidViewModel(application), MemoryPressure.Releasable {

    private val appContext = application.applicationContext

    /**
     * The read-only anime legs' caught-up candidates (spec 2026-11-13, F2).
     *
     * The same bridge Home's Upcoming rail uses, with the same cached TMDB title
     * join, so the calendar and the rail cannot disagree about which TMDB show an
     * anime is. Both reads fail soft: no username, a private list or a transport
     * error contributes no shows, never an empty calendar.
     *
     * [known] is the identities the earlier legs (and each earlier service read
     * here) already admitted, so a show completed on two services is admitted
     * once - by the first, in AniList/Kitsu/MAL order (spec 2026-11-29).
     */
    private suspend fun animeCaughtUpCandidates(
        known: Set<String> = emptySet(),
        ledger: CalendarLegLedger? = null,
        reads: CalendarAnimeReads? = null
    ): List<CaughtUpShowCandidate> {
        val answers = reads ?: loadCalendarAnimeReads(ledger)
        val out = ArrayList<CaughtUpShowCandidate>()
        val admitted = known.toMutableSet()

        for (source in ANIME_SOURCE_ORDER) {
            val entries =
                (answers.bySource[source] as? AnimeTrackerRead.Ok)?.entries.orEmpty()
            val caughtUp =
                AnimeTrackerRail.caughtUpCandidates(
                    tmdb = tmdbRepository,
                    entries = entries,
                    source = source,
                    max = MAX_ANIME_CAUGHT_UP_CANDIDATES,
                    known = admitted
                )
            out += caughtUp
            admitted += upNextIdentities(caughtUp)
        }

        return out
    }

    /**
     * The read-only anime legs' IN-PROGRESS candidates (spec 2026-11-29, F3).
     *
     * A CURRENT AniList / Kitsu / MAL show is still airing, so the calendar must
     * carry the month of its next episode even though the viewer has a backlog
     * there - the same exception Home's Upcoming rail makes. MAL's `watching`
     * entries read as IN_PROGRESS and joined this list on 2026-11-30, the same
     * lift Home's fold got. Every read fails soft, exactly as
     * [animeCaughtUpCandidates] does.
     *
     * Cost, stated plainly: this function and [animeCaughtUpCandidates] read
     * independently, so the calendar now makes one MAL list read per load for
     * this half (the caught-up half already made one). Home pays nothing extra -
     * it derives both lists from one set of reads.
     */
    private suspend fun animeInProgressCandidates(
        ledger: CalendarLegLedger? = null,
        reads: CalendarAnimeReads? = null
    ): List<CaughtUpShowCandidate> {
        val answers = reads ?: loadCalendarAnimeReads(ledger)
        val out = ArrayList<CaughtUpShowCandidate>()

        for (source in ANIME_SOURCE_ORDER) {
            val entries =
                (answers.bySource[source] as? AnimeTrackerRead.Ok)?.entries.orEmpty()
            out +=
                AnimeTrackerRail.inProgressCandidates(
                    tmdb = tmdbRepository,
                    entries = entries,
                    source = source,
                    max = MAX_ANIME_IN_PROGRESS_CANDIDATES
                )
        }

        return out
    }

    /**
     * Batch G2: the anime legs' ONE read per build, bounded by the caller's
     * [calendarLeg] timeout when called from [loadShowIds]. Each source is read
     * once and its answer kept for both the caught-up and in-progress folds -
     * and for the watched tint of the same generation.
     */
    private suspend fun loadCalendarAnimeReads(
        ledger: CalendarLegLedger? = null
    ): CalendarAnimeReads {
        val reads =
            listOf(
                "anilist" to suspend {
                    AnimeTrackerLegs.readAniList(
                        AnimeAccountResolver.ensureAniListUsername(getApplication()),
                        getApplication()
                    )
                },
                // The COMPLETED slice, paged to exhaustion within the leg's
                // completion budget (spec 2026-11-29, audit G14): a 40-row mixed
                // cut used to decide which anime the calendar carried, while an
                // AniList-only viewer's whole collection did.
                "kitsu" to suspend {
                    AnimeTrackerLegs.readKitsu(
                        AnimeAccountResolver.ensureKitsuUsername(getApplication()),
                        KitsuSlice.ALL,
                        KitsuSliceRules.COMPLETE_MAX_PAGES,
                        getApplication()
                    )
                },
                // The MAL leg beside the other two (spec 2026-11-13, F2): the
                // calendar sees the same shows Home's Upcoming rail does, or
                // neither would agree about an anime's next airdate.
                "mal" to suspend {
                    com.kennyb1201.kbstream.data.mal.MalLegs.readMyList(getApplication())
                }
            )

        val answers = java.util.concurrent.ConcurrentHashMap<String, AnimeTrackerRead>()
        coroutineScope {
            reads.map { (source, read) ->
                async {
                    val answer =
                        try {
                            read()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            android.util.Log.w("CALENDAR", "$source read failed: ${e.message}", e)
                            ledger?.attempted()
                            ledger?.failed()
                            answers[source] = AnimeTrackerRead.Failed(e)
                            return@async
                        }
                    when (answer) {
                        is AnimeTrackerRead.Ok -> ledger?.attempted()
                        is AnimeTrackerRead.Failed -> {
                            ledger?.attempted()
                            ledger?.failed()
                        }
                        else -> Unit
                    }
                    answers[source] = answer
                }
            }.awaitAll()
        }
        return CalendarAnimeReads(answers.toMap())
    }

    /**
     * The anime legs' watched pairs, per show, for the calendar's tint (spec
     * 2026-11-29, audit G12 F1/F2).
     *
     * Why it exists: [mergeWatched]'s other five sources are all account or feed
     * snapshots, so an AniList-, Kitsu- or MAL-only viewer's calendar carried the
     * anime shows - [animeCaughtUpCandidates] and [animeInProgressCandidates] put
     * them in the priority set - with no watched state on any of their episodes.
     * The show was on screen and its watched state was not.
     *
     * Read ONCE per [mergeWatched] pass, outside its per-show loop: the three
     * reads are exactly the ones [animeCaughtUpCandidates] makes. NOT held across
     * passes the way [bingeCatSnapshot] is - that snapshot is a ten-page feed,
     * while these are one request per leg, and a held copy would make a mark made
     * on AniList during a session wait for the next show-set refresh before it
     * tinted.
     *
     * Every entry with progress contributes (F2, via [AnimeTintRules.watchedEntries]):
     * an IN_PROGRESS anime tints what it has watched, a COMPLETED one tints all
     * of it. The title joins run
     * concurrently under the same permit bound [keysFor] resolves ids under, and
     * each is process-cached by [AnimeTrackerRail.parentIdFor]: a cold process
     * pays one TMDB search per entry the show-set pass had not already
     * resolved, and every later pass reads the cache (never one search per pass,
     * and the detail [AnimeTrackerRail.watchedPairs] reads is the cached one). Every leg fails soft: no username, a private list or a transport
     * error is the same statement as a Trakt snapshot that never arrived, and an
     * entry with no exact TMDB title match contributes nothing.
     */
    /** Last answered entries per anime leg; a failed pass holds them (F1.3). */
    private val animeHeldEntries = mutableMapOf<String, List<AnimeTrackerEntry>>()

    private suspend fun animeWatchedPairs(): Map<String, Set<Pair<Int, Int>>> {
        val heldGeneration = calendarGeneration
        // Batch G2: reuse the show-set build's one anime read for this
        // generation (all statuses are in that read, so tinting keeps every
        // in-progress entry); only a tint without a current show-set build
        // falls back to reading here.
        val answers =
            calendarAnimeReads
                ?.takeIf { calendarAnimeGeneration == calendarGeneration }
                ?.bySource
                ?: loadCalendarAnimeReads().bySource

        val entries = ArrayList<AnimeTrackerEntry>()

        for (source in ANIME_SOURCE_ORDER) {
            val answer = answers[source]
            val ok = answer as? AnimeTrackerRead.Ok
            val legEntries =
                if (ok != null) {
                    // Batch A1/A3: a read that started under the outgoing
                    // profile must not seed the incoming profile's held entries.
                    if (heldGeneration == calendarGeneration) {
                        animeHeldEntries[source] = ok.entries
                    }
                    ok.entries
                } else {
                    if (heldGeneration == calendarGeneration) {
                        if (answer is AnimeTrackerRead.NotConfigured) animeHeldEntries.remove(source)
                        animeHeldEntries[source].orEmpty()
                    } else {
                        emptyList()
                    }
                }

            entries += AnimeTintRules.watchedEntries(legEntries)
        }

        if (entries.isEmpty()) return emptyMap()

        val resolved =
            coroutineScope {
                val permits = Semaphore(KEYS_RESOLVE_CONCURRENCY)
                entries
                    .map { entry ->
                        async {
                            permits.withPermit {
                                val parentId =
                                    AnimeTrackerRail.parentIdFor(tmdbRepository, entry.titles)
                                        ?: return@withPermit null
                                val pairs =
                                    AnimeTrackerRail.watchedPairs(
                                        tmdbRepository,
                                        parentId,
                                        entry.progress
                                    )
                                if (pairs.isEmpty()) null else parentId.lowercase() to pairs
                            }
                        }
                    }
                    .awaitAll()
                    .filterNotNull()
            }

        val out = HashMap<String, MutableSet<Pair<Int, Int>>>()
        for ((parentId, pairs) in resolved) {
            out.getOrPut(parentId) { LinkedHashSet() }.addAll(pairs)
        }
        return out
    }

    private val _uiState = MutableStateFlow(LibraryCalendarUiState())
    val uiState: StateFlow<LibraryCalendarUiState> = _uiState.asStateFlow()

    /** The in-flight month build; paging cancels the one it replaces. */
    private var buildJob: Job? = null

    /**
     * The one in-flight watched pass, local or full. A newer pass cancels and
     * replaces the previous one, the same discipline [buildJob] uses: the passes
     * write the same `watched` set, and two of them racing would let the older
     * answer land last.
     */
    private var watchedJob: Job? = null

    /**
     * Bumped on every show-set read (and when the set is thrown away). A
     * background re-read that is no longer the latest drops its result instead
     * of adopting it - see [refreshShowIdsInBackground].
     */
    private var showSetGeneration = 0

    /**
     * Batch A1: bumped whenever the profile or hidden-title set changes, and
     * checked at every publish/cache write. A month build that started before
     * the change must not paint a row, a tint, or a count onto the new state -
     * the generation check lives at the publish site, not only at the call site.
     */
    private var calendarGeneration = 0

    /** Profile and kids ceiling the current show set / details belong to. */
    private var calendarProfileId: String? = null
    private var calendarCeiling: Int? = null

    /**
     * The session's tracked shows, as the ids the sources name them by.
     *
     * Reloaded on [SHOW_SET_TTL_MS] and on a profile switch - the set is five
     * source reads, four of them over cached blobs, so it is cheap, but it is
     * not free enough to redo for every month the viewer pages through.
     */
    private var showIds: List<String> = emptyList()
    private var showsLoadedAt = 0L

    /**
     * Whether the last show-set read was answered by nothing: every leg it asked
     * failed (see [CalendarLegLedger]). Set by [loadShowIds], carried by every
     * publish, and false whenever the read produced a show.
     */
    private var showSetFailed = false

    /** Batch B2: at least one show-set leg failed while another answered. */
    private var showSetPartial = false

    /**
     * The BingeCat feed read for [showIds], held so the watched tinting does not
     * page it a second time.
     *
     * `watchedHistorySnapshot()` was the one uncached tracker read this model
     * made - up to ten pages of 100 rows - and it is needed twice: once for the
     * show set, once for [mergeWatched]. It has its own 30-minute window since
     * F1 (2026-11-30), so a second call costs no request; holding it here still
     * matters, because the two halves of a single build must describe the same
     * timeline even if the window expires between them. Null means "the feed did not answer"
     * (not connected, no `history:read`, no mapped profile, or a failed page);
     * BingeCat then contributes neither shows nor tinting, and the other four
     * sources are unaffected.
     *
     * Sharing [showIds]' lifetime is the accepted consequence: a BingeCat mark
     * made in Detail tints through local rows at once but through BingeCat only
     * after the next show-set refresh, the same staleness the set itself has.
     */
    private var bingeCatSnapshot: BingeCatWatchedSnapshot? = null

    /** Counts from the last BingeCat show-set leg, for the diagnostics line only. */
    private var bingecatWatchedCount = 0
    private var bingecatWatchlistCount = 0
    private var bingecatAdmittedCount = 0

    /** Batch G5: candidate totals for the diagnostics line only. */
    private var calendarCandidatesCount = 0
    private var calendarResolvedCount = 0
    private var calendarCappedCount = 0

    /** Batch G2: the anime legs' one read per show-set build (and its tint). */
    private data class CalendarAnimeReads(
        val bySource: Map<String, AnimeTrackerRead>
    )
    private var calendarAnimeReads: CalendarAnimeReads? = null
    private var calendarAnimeGeneration = -1

    /**
     * The shows Upcoming can advertise, which [showIds] always carries - see
     * [calendarPriorityIds]. Kept beside [showIds] for the diagnostics line,
     * which reports the set's real ceiling instead of an obsolete constant.
     */
    private var priorityIds: List<String> = emptyList()

    /**
     * TMDB details, by candidate id, for the session. The repository caches too.
     *
     * Batch G1: access-ordered and explicitly bounded, so a long session over
     * many months cannot grow this map without end. Eviction only drops the
     * session copy; the repository cache still serves the next lookup.
     */
    private val details = LinkedHashMap<String, TmdbDetail?>(64, 0.75f, true)

    /** Built months, so paging back to a month the viewer already saw is instant. */
    private val monthCache = LinkedHashMap<YearMonth, CalendarMonth>()

    /**
     * Months assembled show-by-show, including the ones still building.
     *
     * The point of keeping this beside [monthCache] is that a build the viewer
     * INTERRUPTED (paging away cancels [buildJob]) keeps what it had already
     * fetched: the month opens on those rows next time and only the shows not
     * yet resolved are asked about again. Without it, a slow month could never
     * accumulate anything, and every visit restarted from nothing - which is
     * what made the first look at a future month feel like it would never load.
     */
    private class MonthProgress {
        val days = HashMap<LocalDate, MutableList<CalendarEpisode>>()
        val resolved = HashSet<String>()

        /** Days whose mutable episode list changed since [sortedDays] was built. */
        val dirtyDays = HashSet<LocalDate>()

        /** The sorted view handed to the UI; untouched days keep their list. */
        val sortedDays = HashMap<LocalDate, List<CalendarEpisode>>()

        /** This attempt's one read of the profile's completed rows, for Pass A. */
        var localWatched: Map<String, Set<Pair<Int, Int>>>? = null

        /**
         * The shows already folded into [days], by their resolved TMDB id.
         *
         * A candidate id is not a show: the sources name the same show by an
         * IMDb id and by a `tmdb:` key (Simkl hands over both, and the local
         * history may use the other spelling again), so two candidates can
         * resolve to one show. Folding both would draw every one of its
         * episodes twice on its day, and the day list keys its rows by
         * show/season/episode - a duplicate is a Compose crash ("Key was
         * already used"), which is exactly what was reported from the TV.
         */
        val shows = HashSet<String>()
        var lastPublishedAt = 0L

        /**
         * Candidates this build could not answer for - a failed TMDB read, not
         * a show with nothing to say.
         *
         * Reset at the start of every [resolveMonth], and read when the build
         * finishes: a month that lost shows to failures is not CACHED as
         * complete (see [resolveMonth]), so opening it again retries exactly
         * the ones that failed. Before this, the only rebuild trigger was a
         * changed show set, so one TMDB blip during a cold build dropped those
         * shows from every month until a profile switch or force-stop.
         */
        var failed = 0

        /**
         * Re-sorts only the days a landed show touched, then hands back the
         * accumulated sorted view. A cold month used to redo every day on every
         * 180 ms publish; the touched set is usually one day, not the month.
         */
        fun sortedDaysForPublish(): Map<LocalDate, List<CalendarEpisode>> {
            for (day in dirtyDays) {
                sortedDays[day] = calendarSortedDay(days[day].orEmpty())
            }
            dirtyDays.clear()
            // A snapshot, not the live map: the next publish mutates this one,
            // and a UI state that kept the same map instance would not see the
            // changed day list.
            return HashMap(sortedDays)
        }
    }

    private val progress = LinkedHashMap<YearMonth, MonthProgress>()

    init {
        observeProfileSwitches()
        observeHiddenTitles()
        observeAirDateUpdates()
        observeLocalMidnight()
        // The calendar is the one pane that walks a viewer through month after
        // month of a library, and each month it keeps is a month of resolved
        // shows. Registered like every other browsing cache, so a tight heap (or
        // the player opening) can take it back instead of it sitting on the
        // memory the next screen needs; the sizes are what a field report reads
        // in Diagnostics (see MemoryPressure).
        MemoryPressure.register(this)
    }

    /**
     * The pane was composed (or the viewer came back to it): build the month on
     * screen, or republish the cached one, and re-read watched state.
     *
     * The show set is re-read only when it is stale, and a cached month is
     * never rebuilt just because the pane reopened - the spec's TTL discipline,
     * the same shape the Upcoming rail uses.
     */
    fun open() {
        val state = _uiState.value
        val stale = System.currentTimeMillis() - showsLoadedAt >= SHOW_SET_TTL_MS

        // The cached month paints FIRST, stale set or not.
        //
        // It used to sit behind the staleness check, so past the TTL a month
        // that was already built waited on five source reads (plus Simkl's
        // uncapped caught-up list) before a single row could appear - the
        // reported "the calendar does not seem to cache" (field 2026-10-28).
        // The rows cannot be wrong: they are this session's own build, and the
        // watched set is re-read right here. What may be stale is the SET, and
        // that correction now arrives behind the paint, not in front of it.
        val cached = monthCache[state.month]
        if (cached != null) {
            publish(cached, landingDay = state.selected)
            launchFullWatched()
            if (stale) refreshShowIdsInBackground()
            return
        }

        // Nothing built for this month and no show set at all: the first-ever
        // open (or the one after a profile switch, which empties the set). There
        // is nothing to paint from, so the set still lands first, exactly as
        // today - nothing publishes an empty month.
        if (showIds.isEmpty()) {
            viewModelScope.launch {
                loadShowIds()
                loadMonth(state.month, landingDay = state.selected)
            }
            return
        }

        // An uncached month with a set in hand: build it now and correct the set
        // behind the build when it is stale.
        loadMonth(state.month, landingDay = state.selected)
        if (stale) refreshShowIdsInBackground()
    }

    /**
     * Re-reads the tracked-show set BEHIND whatever is on screen.
     *
     * The cached month has already painted, so this can take as long as its
     * tracker reads take. What it must not do is repaint for nothing: an
     * unchanged set is left alone (no flicker, no rebuild), and a changed one
     * rebuilds ONLY the month current at completion time - never the month the
     * viewer has since paged away from, and never a month built for a profile
     * that has been switched away from (see [showSetGeneration]).
     */
    private fun refreshShowIdsInBackground() {
        viewModelScope.launch {
            val previousIds = showIds
            val previousPriority = priorityIds
            val previousFailed = showSetFailed
            val generation = loadShowIds()
            if (generation != showSetGeneration) return@launch
            if (showIds == previousIds && priorityIds == previousPriority) {
                // Same set, different reason it is empty: the pane's copy is the
                // one thing that changed, so publish it and keep the month
                // (spec 2026-11-30, audit L5). Batch B5: the retry busy state
                // ends here when the set did not change.
                _uiState.value = _uiState.value.copy(showSetFailed = showSetFailed)
                _uiState.value = _uiState.value.copy(
                    showSetPartial = showSetPartial,
                    retrying = false
                )
                return@launch
            }
            _uiState.value = _uiState.value.copy(showSetPartial = showSetPartial)

            val month = _uiState.value.month
            // The month's own build is dropped so the new set is actually
            // consulted; its [MonthProgress], if any, is kept, so the rebuild
            // resumes past the candidates it already resolved.
            monthCache.remove(month)
            loadMonth(month, landingDay = _uiState.value.selected)
        }
    }

    /**
     * The pane's failure notice asked again (spec 2026-11-30, audit L5).
     *
     * The re-entry path - `open()` re-reading the set when it is empty - made
     * into a button: re-read the set, rebuild the month if the set changed, and
     * leave the notice where it is if it did not. No new loading machinery, and
     * nothing to dismiss first.
     */
    fun retryShowSet() {
        if (_uiState.value.retrying) return
        _uiState.value = _uiState.value.copy(retrying = true)
        refreshShowIdsInBackground()
    }

    /** Batch B5: retry a partial month's failed shows in place. */
    fun retryMonth() {
        if (_uiState.value.retrying) return
        _uiState.value = _uiState.value.copy(retrying = true)
        loadMonth(_uiState.value.month, landingDay = _uiState.value.selected)
    }

    /** Batch B4: TVmaze corrections invalidate the cached month so the fix paints. */
    private fun observeAirDateUpdates() {
        viewModelScope.launch {
            airDateRepository.updates.collect {
                invalidateMonthsForExternalChange(clearDetails = false)
                loadMonth(_uiState.value.month, landingDay = _uiState.value.selected)
            }
        }
    }

    /** Batch B4: local midnight rolls the cached months and `today`. */
    private fun observeLocalMidnight() {
        viewModelScope.launch {
            while (true) {
                delay(untilNextLocalMidnightMs())
                val today = LocalDate.now()
                invalidateMonthsForExternalChange(clearDetails = true)
                _uiState.value = _uiState.value.copy(
                    today = today,
                    selected = today,
                    resolved = false,
                    partial = false,
                    loading = _uiState.value.days.isEmpty()
                )
                loadMonth(_uiState.value.month, landingDay = today)
            }
        }
    }

    private fun invalidateMonthsForExternalChange(clearDetails: Boolean) {
        calendarGeneration += 1
        buildJob?.cancel()
        buildJob = null
        watchedJob?.cancel()
        watchedJob = null
        monthCache.clear()
        progress.clear()
        if (clearDetails) details.clear()
    }

    /** A day was focused or tapped: select it, so the list below follows. */
    fun select(day: LocalDate) {
        if (_uiState.value.selected == day) return
        _uiState.value = _uiState.value.copy(selected = day)
    }

    /** Prev/next month, carrying the December/January edge through [YearMonth]. */
    fun pageMonth(delta: Int) {
        val target = pageMonth(_uiState.value.month, delta)
        loadMonth(target, landingDay = null)
    }

    /** The Today control: back to the current month, on today. */
    fun goToToday() {
        loadMonth(YearMonth.now(), landingDay = LocalDate.now())
    }

    /**
     * Re-reads ONLY the watched union, for the shows on screen.
     *
     * Called on resume, so an episode marked watched from Detail is tinted by
     * the time the viewer gets back without the schedule being rebuilt: dates
     * did not change, watched state did.
     */
    suspend fun refreshWatched() {
        val generation = calendarGeneration
        val state = _uiState.value
        val showIds = state.days.values.flatten().map { it.showId }.toSet()
        if (showIds.isEmpty()) return
        val watched = mergeWatched(showIds)
        if (generation != calendarGeneration) return
        publishWatched(
            watched.flatMapTo(HashSet()) { (showId, pairs) ->
                pairs.map { (season, episode) ->
                    calendarWatchedKey(showId, season, episode)
                }
            },
            generation = generation
        )
    }

    /**
     * Pass A of the watched state: this profile's own completed rows, for the
     * shows that have ALREADY LANDED in the month on screen.
     *
     * One Room read, no tracker call and no id resolution - which is the point:
     * the full union ([refreshWatched]) never runs until the last show has
     * resolved, so before this pass existed the grid drew its rows unbudged
     * until the slowest tracker answered (field 2026-10-28: "the watched badges
     * are there, they just take a while"). Local history is the source that
     * needs no network, so it is the one that can tint the first rows.
     *
     * Matching uses only spellings that exist without a lookup: the show's own
     * `tmdb:<n>` id, canonicalized the same way [localWatchedRows] canonicalizes
     * row ids. A show whose local rows are filed under the IMDb twin tints when
     * the full pass resolves that twin - late, exactly as today, never wrong.
     *
     * Publishes by UNION: a tracker-only badge already on screen is never
     * removed by a local pass, and this pass removes nothing at all. Un-marking
     * is the terminal pass's job (see [publishWatched]).
     */
    private suspend fun refreshWatchedLocal(
        month: YearMonth,
        build: MonthProgress,
        generation: Int
    ) {
        if (generation != calendarGeneration) return
        val state = _uiState.value
        if (state.month != month) return
        val showIds = state.days.values
            .flatten()
            .map { it.showId }
            .toSet()
        if (showIds.isEmpty()) return

        // One Room read per build attempt, not one per publish tick. The rows
        // cannot change while this month is filling, and a cold 300-show month
        // used to re-read them after every 180ms publish.
        val local = build.localWatched
            ?: localWatchedRows().also { build.localWatched = it }
        // The viewer may have paged away during the read (or a profile/hidden
        // change bumped the generation); a stale pass must not tint the pane.
        if (generation != calendarGeneration || _uiState.value.month != month) return

        val keys = HashSet<String>()
        for (showId in showIds) {
            val pairs = local[TraktIdKeys.canonical(showId)] ?: continue
            pairs.forEach { (season, episode) ->
                keys += calendarWatchedKey(showId, season, episode)
            }
        }
        if (keys.isEmpty()) return

        val current = _uiState.value
        if (generation != calendarGeneration || current.month != month) return
        _uiState.value = current.copy(watched = current.watched + keys)
    }

    /**
     * Publishes a watched set, replacing the old one or adding to it.
     *
     * The two modes are what keep badges correct at rest AND early during a
     * fill: [refreshWatchedLocal] unions (it only ever knows about local rows,
     * so it may not speak for tracker-only badges), while every TERMINAL pass -
     * the end of a build, a cached-month publish, a resume - replaces the set
     * with the full union. The replace is what picks up an un-mark made in
     * Detail; a union there would mask it forever.
     */
    private fun publishWatched(keys: Set<String>) {
        publishWatched(keys, calendarGeneration)
    }

    private fun publishWatched(keys: Set<String>, generation: Int) {
        // Batch A1: the generation gate is HERE, at the write site.
        if (generation != calendarGeneration) return
        _uiState.value = _uiState.value.copy(watched = keys)
    }

    /** Launches the terminal, replacing watched pass, superseding any in flight. */
    private fun launchFullWatched() {
        watchedJob?.cancel()
        watchedJob = viewModelScope.launch { refreshWatched() }
    }

    /**
     * Launches Pass A for [month], superseding any watched pass in flight.
     *
     * A child of [viewModelScope] rather than a call inside [noteResolved]: that
     * function runs under the month build's per-show semaphore permit, and a
     * Room read must not hold one.
     */
    private fun launchLocalWatched(month: YearMonth, build: MonthProgress, generation: Int) {
        watchedJob?.cancel()
        watchedJob = viewModelScope.launch { refreshWatchedLocal(month, build, generation) }
    }

    /**
     * A profile switch invalidates everything: the show set, the details, every
     * built month and the watched union all belong to the profile that built
     * them. The calendar is activity-scoped, so without this a switch showed the
     * previous profile's episodes on the incoming one's calendar.
     */
    private fun observeProfileSwitches() {
        viewModelScope.launch {
            var first = true
            ProfileManager.activeProfile.collect {
                if (first) {
                    first = false
                    return@collect
                }
                forgetEverything()
                loadShowIds()
                loadMonth(_uiState.value.month, landingDay = null)
            }
        }
    }

    /**
     * Batch A5: hidden titles filter the calendar live. A hide from Detail (or
     * another device) drops the title's rows from the current month and throws
     * away every cached month, so the next open cannot resurrect it. Unhiding
     * bumps the same version and rebuilds, restoring the title without a
     * process restart.
     */
    private fun observeHiddenTitles() {
        viewModelScope.launch {
            var first = true
            HiddenTitles.version.collect {
                if (first) {
                    first = false
                    return@collect
                }
                onHiddenTitlesChanged()
            }
        }
    }

    private fun onHiddenTitlesChanged() {
        calendarGeneration += 1
        buildJob?.cancel()
        buildJob = null
        watchedJob?.cancel()
        watchedJob = null
        monthCache.clear()
        progress.clear()
        val hidden = HiddenTitles.keys(appContext)
        val state = _uiState.value
        val filtered = state.days
            .mapValues { (_, episodes) ->
                episodes.filterNot { episode ->
                    HiddenTitles.hides(
                        hidden,
                        "series",
                        episode.showTitle,
                        null,
                        episode.showId,
                        episode.openId
                    )
                }
            }
            .filterValues { episodes -> episodes.isNotEmpty() }
        if (filtered.size != state.days.size || filtered.values.any { it.isEmpty() }) {
            _uiState.value = state.copy(days = filtered)
        }
        loadMonth(state.month, landingDay = state.selected)
    }

    /**
     * Holds the session's built months to [MAX_CACHED_MONTHS].
     *
     * Paging through a year used to keep every month it had built, and a month
     * is a whole library's episodes. The cap is small on purpose: the month on
     * screen is in the UI state either way, and a month dropped here only costs
     * the TMDB/tracker re-read that a first visit to it costs - which the
     * per-show [MonthProgress] then makes incremental again.
     */
    private fun trimMonthCache(keep: YearMonth) {
        while (monthCache.size > MAX_CACHED_MONTHS) {
            val oldest = monthCache.keys.firstOrNull { it != keep } ?: return
            monthCache.remove(oldest)
        }
    }

    /**
     * Holds the session's INTERRUPTED builds to [MAX_CACHED_MONTHS] as well.
     *
     * These exist so a build the viewer paged away from resumes where it left
     * off, which is what made a future month's first look open on rows instead
     * of a blank grid. Keeping a year of half-built months made that the same
     * unbounded store as the month cache.
     */
    private fun trimProgress(keep: YearMonth) {
        while (progress.size > MAX_CACHED_MONTHS) {
            val oldest = progress.keys.firstOrNull { it != keep } ?: return
            progress.remove(oldest)
        }
    }

    /**
     * Gives the session's caches back: the month build behind the pane keeps its
     * published rows (they are in the UI state), so nothing on screen changes.
     */
    override fun releaseCaches() {
        releaseCaches(ReleaseTier.LOW_MEMORY)
    }

    /**
     * CRITICAL keeps the built months (the expensive rebuild) and drops only
     * per-show details and interrupted progress; LOW_MEMORY clears all three
     * (spec 2026-12-16, F6).
     */
    override fun releaseCaches(tier: ReleaseTier) {
        when (tier) {
            ReleaseTier.CRITICAL -> {
                details.clear()
                progress.clear()
            }
            ReleaseTier.LOW_MEMORY -> {
                details.clear()
                monthCache.clear()
                progress.clear()
            }
        }
    }

    /**
     * The calendar's caches against their caps, for the diagnostics dump.
     *
     * [details] is bounded by construction - one entry per candidate show - so
     * its ceiling is the candidate set's, which is [MAX_CALENDAR_SHOWS] of
     * tier-2 PLUS the priority shows (they are exempt from that cap, see
     * [calendarCandidates]). Reporting the bare constant here read "300/300"
     * for a set of 300+priority, i.e. it hid exactly the shows the cap was
     * dropping - so the priority size is printed beside it as well.
     */
    override fun cacheStats(): String =
        "calendar: months=${monthCache.size}/$MAX_CACHED_MONTHS" +
            " details=${details.size}/$MAX_DETAIL_ENTRIES" +
            " priority=${priorityIds.size}" +
            " candidates=$calendarCandidatesCount resolved=$calendarResolvedCount" +
            " capped=$calendarCappedCount" +
            " progress=${progress.size}/$MAX_CACHED_MONTHS" +
            " bingecat watched=$bingecatWatchedCount" +
            " watchlist=$bingecatWatchlistCount admitted=$bingecatAdmittedCount"

    /** Drops every per-profile fact this session gathered. */
    private fun forgetEverything() {
        showSetPartial = false
        // Batch A1: cancel in-flight work and bump both generations so nothing
        // built for the profile being left can publish, tint, or cache onto the
        // incoming one.
        calendarGeneration += 1
        buildJob?.cancel()
        buildJob = null
        watchedJob?.cancel()
        watchedJob = null
        animeHeldEntries.clear()
        calendarAnimeReads = null
        calendarAnimeGeneration = -1
        calendarProfileId = null
        calendarCeiling = null
        showSetFailed = false
        // A show-set read already running belongs to the profile being left, and
        // must not adopt its result onto the incoming one.
        showSetGeneration += 1
        showIds = emptyList()
        priorityIds = emptyList()
        bingeCatSnapshot = null
        bingecatWatchedCount = 0
        bingecatWatchlistCount = 0
        bingecatAdmittedCount = 0
        calendarCandidatesCount = 0
        calendarResolvedCount = 0
        calendarCappedCount = 0
        showsLoadedAt = 0L
        details.clear()
        monthCache.clear()
        progress.clear()
        _uiState.value = LibraryCalendarUiState()
    }

    /**
     * The tracked-show set, from all five sources, with no caught-up filter.
     *
     * This is the union the principle asks for: this profile's own history (its
     * completed series rows and its resume rows), Simkl's library (the completed
     * and partially-watched show sets the watched markers already load - NOT the
     * rail's unaired-flagged subset), MDBList's started shows, Trakt's watched
     * shows, and BingeCat's watched shows. Every read fails soft: a tracker that
     * is down contributes nothing and the calendar shows the rest. No source is
     * required, none can veto another, and with none of them connected the local
     * history alone still fills the month.
     *
     * The five lists are then interleaved by [calendarCandidates] rather than
     * concatenated, so a long local history cannot consume the whole resolution
     * allowance and leave the tracker-sourced - i.e. currently airing - shows
     * out of the calendar entirely.
     *
     * One thing that tail must NEVER drop is a show Upcoming can advertise. That
     * is the priority list below (see [calendarPriorityIds]), and it is exempt
     * from [MAX_CALENDAR_SHOWS]. Reported as "Bad Monkey's season 2 premiere is
     * Dec 1 in Upcoming and nowhere in the calendar": the show was tracked, both
     * placement paths would have dated it Dec 1, and it was simply never handed
     * to the month builder because it sat past the round-robin cut.
     */
    /** Batch H: Simkl plan-to-watch, MDBList and Trakt watchlists, plus BingeCat movies. */
    private suspend fun loadCalendarWatchlistReads(): CalendarWatchlistReads {
        val app = getApplication<Application>()
        val appContext = app.applicationContext
        val simklReady = simklRepository.isConfigured() && simklRepository.hasToken()
        val traktReady = traktRepository.isConfigured() && traktRepository.hasToken()
        return coroutineScope {
            val simkl = async {
                if (!simklReady) return@async emptyList<String>()
                runCatchingCancellable {
                    simklRepository.getWatchlistRead().items.mapNotNull { item ->
                        val imdb = item.imdbId?.trim()?.takeIf { it.isNotEmpty() }
                        val tmdb = item.tmdbId?.takeIf { it > 0 }
                        val id = imdb ?: tmdb?.let { "tmdb:$it" } ?: return@mapNotNull null
                        if (item.mediaType.lowercase().contains("movie")) "$MOVIE_PREFIX$id" else id
                    }
                }.getOrElse { error ->
                    Log.w(TAG, "simkl watchlist unavailable: ${error.message}")
                    emptyList()
                }
            }
            val mdbList = async {
                if (!MdbListClient.isConfigured(appContext)) return@async emptyList<String>()
                runCatchingCancellable { MdbListClient.getWatchlist(appContext) }
                    .getOrNull()
                    .orEmpty()
                    .mapNotNull { entry ->
                        val imdb = entry.imdbId?.trim()?.takeIf { it.isNotEmpty() }
                        val tmdb = entry.tmdbId?.takeIf { it > 0 }
                        val id = imdb ?: tmdb?.let { "tmdb:$it" } ?: return@mapNotNull null
                        if (entry.mediaType.lowercase().contains("movie")) "$MOVIE_PREFIX$id" else id
                    }
            }
            val trakt = async {
                if (!traktReady) return@async emptyList<String>()
                runCatchingCancellable { traktRepository.watchlist() }
                    .getOrNull()
                    .orEmpty()
                    .mapNotNull { entry ->
                        val ids = entry.media.ids
                        val imdb = ids?.imdb?.trim()?.takeIf { it.isNotEmpty() }
                        val tmdb = ids?.tmdb?.takeIf { it > 0 }
                        val id = imdb ?: tmdb?.let { "tmdb:$it" } ?: return@mapNotNull null
                        if (entry.isMovie) "$MOVIE_PREFIX$id" else id
                    }
            }
            val bingeCatMovies = async {
                if (!bingeCatRepository.isReady()) return@async emptyList<String>()
                runCatchingCancellable { bingeCatRepository.snapshot() }
                    .getOrNull()
                    ?.let { snapshot -> snapshot.watchlist + snapshot.saved }
                    .orEmpty()
                    .mapNotNull { row ->
                        if (!row.isMovie) return@mapNotNull null
                        val imdb = row.imdbId?.trim()?.takeIf { it.isNotEmpty() }
                        val tmdb = row.tmdbId?.takeIf { it > 0 }
                        val id = imdb ?: tmdb?.let { "tmdb:$it" } ?: return@mapNotNull null
                        "$MOVIE_PREFIX$id"
                    }
            }
            CalendarWatchlistReads(
                simkl = simkl.await().distinct(),
                mdbList = mdbList.await().distinct(),
                trakt = trakt.await().distinct(),
                bingeCatMovies = bingeCatMovies.await().distinct()
            )
        }
    }

    private suspend fun loadShowIds(): Int {
        val generation = showSetGeneration + 1
        showSetGeneration = generation
        val calendarGenerationAtStart = calendarGeneration
        val profileIdAtStart =
            ProfileManager.activeProfile.value?.id.orEmpty()
        val ceilingAtStart = tmdbRepository.kidsMaxAge()
        // A new read decides this again: the failure arm must not outlive the
        // read that set it (spec 2026-11-30, audit L5).
        showSetFailed = false
        val legs = CalendarLegLedger()

        val simklReady = simklRepository.isConfigured() && simklRepository.hasToken()
        val traktReady = traktRepository.isConfigured() && traktRepository.hasToken()

        // Six reads, ONE per network/Disk answer, launched TOGETHER and each
        // bounded by [CALENDAR_LEG_TIMEOUT_MS] (spec 2026-11-29, audit G17).
        //
        // They used to be five straight-line awaits. Every leg fails soft, but a
        // leg that HANGS rather than throwing held the whole set: four of the
        // five transports (Simkl, Trakt, BingeCat via BaseHttpClient; MDBList
        // self-bounds at 6s) set connect/read/timeouts per READ and no
        // `callTimeout`, deliberately, because that client also serves
        // downloads - so a trickling server or a long paginated walk could stall
        // a leg indefinitely in aggregate. Now the set costs the SLOWEST leg
        // instead of their sum, and a stalled leg costs its own shows and nothing
        // else. The whole set's worst case is one timeout, not an unbounded wait.
        //
        // Structured under viewModelScope: all three callers already run this
        // inside `viewModelScope.launch`, whose SupervisorJob means one child
        // cannot cancel its siblings - and each leg's own `runCatchingCancellable`
        // makes that belt-and-braces anyway. Fail-soft is unchanged: a leg that
        // throws, answers null, or times out contributes nothing (see
        // [calendarLeg]), and no leg can veto another.
        val reads = coroutineScope {
            // Read once: the completed rows feed the tracked set AND the local
            // caught-up half, which is the same rows Upcoming's own builder reads.
            val history = async {
                calendarLeg("local history shows", legs) {
                    val dao = historyDao()
                    dao.getCompletedSeriesRows() to dao.getResumeRowsForLauncher()
                }
            }

            // The four Simkl calls stay SEQUENTIAL inside this child on purpose:
            // they walk the same library paged the same way, and the timeout is
            // the budget for the walk, not for one page of it.
            val simkl = async {
                if (!simklReady) return@async emptyList()
                calendarLeg("simkl shows", legs) {
                    runCatchingCancellable {
                        buildList {
                            // Null is "the all-shows read could not answer",
                            // which for a calendar leg is the same as an empty
                            // one: the leg contributes nothing and its own
                            // failure is logged above. Only the badge path has
                            // to tell the two apart.
                            addAll(simklRepository.getCompletedShowImdbIds().orEmpty())
                            addAll(simklRepository.getPartiallyWatchedShowImdbIds().orEmpty())
                            addAll(simklRepository.getCompletedShowTmdbKeys().orEmpty())
                            addAll(simklRepository.getPartiallyWatchedShowTmdbKeys().orEmpty())
                        }
                    }.getOrElse { error ->
                        Log.w(TAG, "simkl shows unavailable: ${error.message}")
                        // The walk swallowed its own failure to keep the leg's
                        // empty answer, so the count is told here: without this
                        // the leg "answers" nothing and a fully-offline
                        // profile can never report it (spec 2026-11-30, L5).
                        legs.failed()
                        emptyList()
                    }
                }.orEmpty()
            }

            // Upcoming's caught-up list is a SECOND Simkl read, so it gets its own
            // child and its own timeout rather than riding the library walk.
            val simklPriority = async {
                if (!simklReady) return@async emptyList<CalendarPriorityShow>()
                calendarLeg("simkl priority shows", legs) {
                    simklPriorityShowsOrNull { simklRepository.getCaughtUpUnreleasedShows() }
                }.orEmpty()
            }

            val mdbList = async {
                calendarLeg("mdblist shows", legs) {
                    // The answer-or-null read, not getWatchedSnapshot: the latter
                    // turns "could not ask" into an empty snapshot, which is the
                    // conflation this count exists to undo (spec 2026-11-30, L5).
                    MdbListClient.watchedSnapshotOrNull(appContext)
                }
            }

            val trakt = async {
                if (!traktReady) return@async null
                calendarLeg("trakt shows", legs) { traktRepository.watchedSnapshot() }
            }

            // BingeCat: read ONCE for both halves of this function (the show set
            // below and the watched tinting later), so one build reads one
            // timeline - it is cached for 30 minutes now (F1), but only that
            // shared read makes the two halves agree. `isReady()` (configured,
            // token, mapped profile) and the `history:read` scope are enforced
            // inside `watchedHistorySnapshot()`, which also discards a partly-read
            // timeline rather than reporting a show as caught up from a failed
            // page. Not ready / no scope / failed page -> null -> BingeCat simply
            // contributes nothing.
            //
            // The readiness check is repeated HERE only for the failure count
            // (spec 2026-11-30, audit L5): a BingeCat that is not ready answers
            // null exactly like one whose page failed, and an unattempted leg
            // must not count as a failure - that is the copy this change exists
            // to keep off an unconnected profile. The scope gate stays inside.
            val bingeCat = async {
                if (!bingeCatRepository.isReady()) return@async null
                calendarLeg("bingecat shows", legs) {
                    // The existing snapshot serves the watchlist/saved rows;
                    // the history walk still serves watched shows and tinting.
                    val lists = bingeCatRepository.snapshot()
                    val watched = bingeCatRepository.watchedHistorySnapshot()
                    if (lists == null && watched == null) {
                        null
                    } else {
                        BingeCatCalendarRead(watched = watched, lists = lists)
                    }
                }
            }

            // Batch G2: the anime legs (AniList, Kitsu, MAL) are read ONCE
            // here, inside the same per-leg timeout and alongside the other
            // cold-open legs - not three sequential reads outside the block.
            val anime = async {
                calendarLeg("anime shows", legs) {
                    loadCalendarAnimeReads(legs)
                }
            }

            // Batch H: watchlist/plan-to-watch reads join the same bounded,
            // concurrent block. BingeCat's cover is already folded into its own
            // leg; the other three bring both show premieres and movie digital
            // release dates.
            val watchlists = async {
                calendarLeg("watchlist shows", legs) {
                    loadCalendarWatchlistReads()
                }
            }

            // All eight are already running; awaiting them in this order costs
            // nothing and keeps the unpack below untyped-by-position.
            CalendarShowSetReads(
                history = history.await(),
                simkl = simkl.await(),
                simklPriority = simklPriority.await(),
                mdbList = mdbList.await(),
                trakt = trakt.await(),
                bingeCat = bingeCat.await(),
                anime = anime.await(),
                watchlists = watchlists.await()
            )
        }

        val historyRows = reads.history
        val completedRows = historyRows?.first.orEmpty()
        val local =
            (
                completedRows
                    .filterNot { it.type.lowercase().contains("movie") }
                    .map { it.parentId } +
                    historyRows?.second.orEmpty()
                        .filterNot { it.type.lowercase().contains("movie") }
                        .map { it.parentId }
            ).filter { parent -> parent.isNotBlank() }

        val watchlistReads = reads.watchlists
        fun showsOnly(ids: List<String>): List<String> =
            ids.filterNot { id -> id.startsWith(MOVIE_PREFIX) }
        val watchlistMovies = buildList {
            addAll(watchlistReads?.simkl.orEmpty().filter { it.startsWith(MOVIE_PREFIX) })
            addAll(watchlistReads?.mdbList.orEmpty().filter { it.startsWith(MOVIE_PREFIX) })
            addAll(watchlistReads?.trakt.orEmpty().filter { it.startsWith(MOVIE_PREFIX) })
            addAll(watchlistReads?.bingeCatMovies.orEmpty())
        }.distinct()

        val simkl = reads.simkl + showsOnly(watchlistReads?.simkl.orEmpty())

        val mdbListSnapshot = reads.mdbList

        val mdbList = mdbListSnapshot
            ?.startedShowKeys
            ?.toList()
            .orEmpty() + showsOnly(watchlistReads?.mdbList.orEmpty())

        val traktSnapshot = reads.trakt

        val trakt = traktSnapshot
            ?.shows
            ?.mapNotNull { row -> preferredId(row.idKeys) }
            .orEmpty() + showsOnly(watchlistReads?.trakt.orEmpty())

        val bingeCatSnapshot = reads.bingeCat?.watched
        val bingeCatLists = reads.bingeCat?.lists

        // A BingeCat parent id is ALREADY the id form this calendar speaks (IMDb
        // first, else `tmdb:<n>` - see bingeCatShowKey), so no mapping: the same
        // string the fold built indexes the show set and the detail lookup.
        // The leg's tail is watched shows plus watchlist/saved shows, deduped
        // here before the cross-source fold.
        val bingecat = bingeCatCalendarShowIds(bingeCatSnapshot, bingeCatLists)

        // Upcoming's caught-up candidates, in the order Upcoming builds them:
        // Simkl first (uncapped at source, unaired-first), then the local /
        // MDBList / Trakt / BingeCat halves under their own work caps. These are
        // exactly the shows whose next episode the rail can advertise, so the
        // calendar must carry every one of them however long the tracked tail
        // is. Every read fails soft: a source that is down contributes no
        // priority at all, never an empty calendar.
        // Built before the MDBList leg so its shows can be passed to it as
        // `known` - Upcoming builds the same two legs in this order, and the
        // calendar must carry the same shows the rail advertises (spec
        // 2026-11-29: the leg now counts shows, not snapshot key forms).
        val localCaughtUp = localCaughtUpCandidates(
            rows = completedRows,
            max = MAX_LOCAL_CAUGHT_UP_UPCOMING_ITEMS
        )

        // The tracker legs, in Upcoming's own order (local, MDBList, Trakt,
        // BingeCat), each skipping the shows the earlier ones already admitted
        // (spec 2026-11-29): a leg's cap must not be spent on a show the rail
        // will already carry.
        val mdbListCaughtUp = mdbListCaughtUpCandidates(
            startedShowKeys = mdbListSnapshot?.startedShowKeys.orEmpty(),
            episodeKeys = mdbListSnapshot?.episodeKeys.orEmpty(),
            max = MAX_MDBLIST_CAUGHT_UP_UPCOMING_ITEMS,
            aliases = mdbListSnapshot?.showIdAliases.orEmpty(),
            known = upNextIdentities(localCaughtUp)
        )

        val traktCaughtUp = traktCaughtUpCandidates(
            snapshot = traktSnapshot ?: TraktWatchedSnapshot(),
            max = MAX_TRAKT_CAUGHT_UP_UPCOMING_ITEMS,
            known = upNextIdentities(localCaughtUp + mdbListCaughtUp)
        )

        val bingeCatCaughtUp =
            bingeCatSnapshot
                ?.let { snapshot ->
                    bingeCatCaughtUpCandidates(
                        snapshot = snapshot,
                        max = MAX_BINGECAT_CAUGHT_UP_UPCOMING_ITEMS,
                        known = upNextIdentities(
                            localCaughtUp + mdbListCaughtUp + traktCaughtUp
                        )
                    )
                }
                .orEmpty()

        // The anime legs are resolved LAST so they can see every earlier leg:
        // they are the only legs that pay a TMDB search per entry, so a slot
        // spent on an already-admitted show also costs a request. Computed last,
        // placed first in the concatenation below - membership grows, priority
        // order does not change.
        val animeReads = reads.anime ?: CalendarAnimeReads(emptyMap())
        val animeCaughtUp = animeCaughtUpCandidates(
            known = upNextIdentities(
                localCaughtUp + mdbListCaughtUp + traktCaughtUp + bingeCatCaughtUp
            ),
            ledger = legs,
            reads = animeReads
        )

        val caughtUp = caughtUpPriorityShows(
            // The anime legs join the same priority set (spec 2026-11-13, F2): a
            // COMPLETED anime on AniList/Kitsu is a caught-up show whose next
            // episode the calendar must carry. Dormant with no username, and a
            // failed read contributes nothing rather than emptying the months.
            // In-progress anime first (spec 2026-11-29, F3): a tracker-only
            // CURRENT show has no local resume row, so priority membership is
            // the only way it reaches the month - and priority ids are exempt
            // from MAX_CALENDAR_SHOWS, which is why this belongs here rather
            // than as a sixth source list.
            animeInProgressCandidates(ledger = legs, reads = animeReads) +
                animeCaughtUp +
                localCaughtUp +
                mdbListCaughtUp +
                traktCaughtUp +
                bingeCatCaughtUp
        )

        val simklPriority = reads.simklPriority

        // A newer read (a profile switch, another open) owns the set now; this
        // one's answer is stale by definition and must not land on top of it.
        // That includes the BingeCat snapshot: it belongs to the profile being
        // left, and tinting the incoming profile's months from it would leak one
        // profile's plays onto another's calendar.
        if (generation != showSetGeneration) return generation

        // One spelling per show, before EITHER counting function runs (spec
        // 2026-11-29, audit G15). One show can arrive as `tt…` from Simkl or local
        // history and as `tmdb:<n>` from Trakt, and `calendarCandidates` dedupes by
        // exact string - so the twin spent two of the 300 tier-2 slots, and near
        // the cap it pushed a real show past the round-robin cut. The month still
        // displayed one row; the SLOT was the bug.
        //
        // Runs here, between the reads and the counts, because that is the only
        // place that can see all six inputs at once: `calendarPriorityIds` and
        // `calendarCandidates` below both take the folded lists, so the priority
        // set and the tail agree on one spelling per show.
        val folded = foldCalendarSpellings(
            sources = listOf(local, simkl, mdbList, trakt, bingecat, watchlistMovies),
            priority = simklPriority + caughtUp,
            generation = calendarGenerationAtStart
        )

        // The fold resolves every distinct spelling through TMDB, so a profile
        // switch or another open during it owns the set now.
        if (
            generation != showSetGeneration ||
            calendarGenerationAtStart != calendarGeneration ||
            ProfileManager.activeProfile.value?.id.orEmpty() != profileIdAtStart
        ) {
            return generation
        }

        priorityIds = calendarPriorityIds(folded.priority)

        // Held for [mergeWatched], which must not re-page the feed (F8).
        this.bingeCatSnapshot = bingeCatSnapshot
        this.calendarAnimeReads = reads.anime
        this.calendarAnimeGeneration = calendarGenerationAtStart
        calendarProfileId = profileIdAtStart
        calendarCeiling = ceilingAtStart

        showIds = calendarCandidates(
            sources = folded.sources,
            cap = MAX_CALENDAR_SHOWS,
            priority = priorityIds
        )
        calendarCandidatesCount = folded.candidateCount
        calendarResolvedCount = showIds.size
        calendarCappedCount = (folded.candidateCount - showIds.size).coerceAtLeast(0)
        bingecatWatchedCount = bingeCatSnapshot?.shows?.size ?: 0
        bingecatWatchlistCount = bingeCatWatchlistShowIds(bingeCatLists).size
        bingecatAdmittedCount = folded.sources.getOrNull(4)?.count { id -> id in showIds } ?: 0
        // Empty AND unanswered: the pane says it could not load the shows rather
        // than asking a connected viewer to connect a tracker. The local leg
        // counts like any other, so a profile whose own history read failed is
        // also "could not ask" rather than "nothing tracked" (spec 2026-11-30,
        // audit L5).
        showSetFailed = showIds.isEmpty() && legs.allAttemptedFailed()
        showSetPartial = legs.someAttemptedFailed() && !showSetFailed
        showsLoadedAt = System.currentTimeMillis()
        return generation
    }

    /**
     * The priority input and the five source lists with one spelling per show
     * (spec 2026-11-29, audit G15).
     *
     * Every distinct spelling is resolved through [detailFor], which already speaks
     * every form the calendar uses (`tmdb:<n>`, `tt…`, bare int) and already caches
     * its answers in [details] - so the lookups this performs are the ones the
     * month build would have made anyway, made earlier rather than extra. Each twin
     * is asked about ONCE, and the shared cache means the month build's own
     * `detailFor` for the surviving spelling is a hit.
     *
     * A `Result.failure` (TMDB error, timeout) and a `success(null)` (unresolvable
     * id) both arrive here as "no canonical key", and both mean the same thing: this
     * spelling keeps its own slot. Dropping the show or guessing its twin would cost
     * a real show, and the existing failure-is-not-an-answer contract already retries
     * the lookup on the next month build.
     *
     * Resolution is bounded by [CALENDAR_CONCURRENCY], the same permit count the
     * month build uses, so a 300-show set does not open 300 requests at once.
     */
    private suspend fun foldCalendarSpellings(
        sources: List<List<String>>,
        priority: List<CalendarPriorityShow>,
        generation: Int = calendarGeneration
    ): FoldedCalendarSpellings {
        val wanted = LinkedHashSet<String>()
        priority.forEach { show ->
            show.id.trim().takeIf { it.isNotEmpty() }?.let { wanted += it }
        }
        sources.forEach { source ->
            source.forEach { id ->
                id.trim().takeIf { it.isNotEmpty() }?.let { wanted += it }
            }
        }
        if (wanted.isEmpty()) return FoldedCalendarSpellings(sources, priority, 0)

        // Batch G1: cap BEFORE detail lookups. The raw candidate pool is
        // selected through the same source-fair cap first, so a 2,000-show
        // library does not resolve its 2,000-show tail through TMDB before the
        // month ever paints. Priority ids stay exempt (they are added above)
        // and the selected ids are the only ones this fold resolves and the
        // only ones the final candidate cap can see.
        val allWanted = LinkedHashSet<String>()
        priority.forEach { show ->
            show.id.trim().takeIf { it.isNotEmpty() }?.let { allWanted += it }
        }
        sources.forEach { source ->
            source.forEach { id ->
                id.trim().takeIf { it.isNotEmpty() }?.let { allWanted += it }
            }
        }
        val candidateCount = allWanted.size
        val selected = calendarCandidates(
            sources = sources.map { source -> source.map { it.trim() } },
            cap = MAX_CALENDAR_SHOWS,
            priority = priority.map { show -> show.id.trim() }.filter { it.isNotEmpty() }
        ).toCollection(LinkedHashSet())

        val semaphore = Semaphore(CALENDAR_CONCURRENCY)
        val canonical = HashMap<String, String>(selected.size * 2)
        for ((id, detail) in resolveCalendarTwinKeys(selected, semaphore, generation)) {
            val number = detail?.id?.takeIf { it > 0 }
            if (number != null) {
                // Batch H: movies live in their own TMDB namespace, so a movie
                // and a series sharing a numeric id can never fold together.
                canonical[id] =
                    if (id.startsWith(MOVIE_PREFIX, ignoreCase = true)) {
                        "${MOVIE_PREFIX}tmdb:$number"
                    } else {
                        "tmdb:$number"
                    }
            }
        }

        // ONE map for the whole set: a twin usually arrives from two different
        // sources, so folding each list on its own would leave the pair alive
        // across them. Priority ids are scanned first, so the priority list keeps
        // the spelling it already had and the tail folds onto it.
        val representatives = calendarSpellingRepresentatives(wanted.toList()) { id ->
            canonical[id]
        }
        return FoldedCalendarSpellings(
            sources = sources.map { source ->
                foldCalendarIds(source.filter { it.trim() in selected }, representatives)
            },
            priority = foldCalendarPriorityShows(priority, representatives),
            candidateCount = candidateCount
        )
    }

    /** One bounded detail lookup per spelling, as (spelling, detail) pairs. */
    private suspend fun resolveCalendarTwinKeys(
        ids: Collection<String>,
        semaphore: Semaphore,
        generation: Int = calendarGeneration
    ): List<Pair<String, TmdbDetail?>> = coroutineScope {
        ids.map { id ->
            async {
                semaphore.withPermit {
                    // getOrNull() collapses `failure` and `success(null)` into the
                    // one answer that matters here: nothing was proven.
                    id to detailFor(id, generation).getOrNull()
                }
            }
        }.awaitAll()
    }

    /** The folded inputs a show-set load hands to the two counting functions. */
    private data class FoldedCalendarSpellings(
        val sources: List<List<String>>,
        val priority: List<CalendarPriorityShow>,
        val candidateCount: Int = 0
    )

    /**
     * The six show-set reads, as they land (spec 2026-11-29, audit G17).
     *
     * A holder rather than six locals so the `coroutineScope` block above can
     * launch everything first and await afterwards - a straight-line sequence of
     * `val x = async { ... }; x.await()` would serialise the legs back into the
     * sum this spec exists to remove.
     */
    private data class CalendarShowSetReads(
        val history: Pair<List<CompletedSeriesRow>, List<WatchHistoryEntity>>?,
        val simkl: List<String>,
        val simklPriority: List<CalendarPriorityShow>,
        val mdbList: MdbListWatchedSnapshot?,
        val trakt: TraktWatchedSnapshot?,
        val bingeCat: BingeCatCalendarRead?,
        val anime: CalendarAnimeReads?,
        val watchlists: CalendarWatchlistReads?
    )

    /**
     * Batch H: the watchlist/plan-to-watch reads of Simkl, MDBList, Trakt and
     * BingeCat's saved movie rows. Shows enter the calendar as shows; movies are
     * prefixed `movie:` so their TMDB detail is read on the movie namespace and
     * their one event is the digital release day.
     */
    private data class CalendarWatchlistReads(
        val simkl: List<String> = emptyList(),
        val mdbList: List<String> = emptyList(),
        val trakt: List<String> = emptyList(),
        val bingeCatMovies: List<String> = emptyList()
    )

    /** One bounded BingeCat leg's answer: the watched timeline and the saved lists snapshot. */
    private data class BingeCatCalendarRead(
        val watched: BingeCatWatchedSnapshot?,
        val lists: BingeCatSnapshot?
    )

    /**
     * One show-set read, bounded by [CALENDAR_LEG_TIMEOUT_MS] (spec 2026-11-29,
     * audit G17).
     *
     * The timeout sits OUTSIDE `runCatchingCancellable` deliberately: that helper
     * rethrows `CancellationException`, so a timeout raised inside it would escape
     * as a cancellation. Here it lands on `withTimeoutOrNull`, which turns it into
     * a plain null - an empty leg, never a swallowed cancellation. `answered` is
     * what tells the two nulls apart: a leg that answered nothing (a failed read,
     * which logs itself where it knows how) is not a timeout and says nothing here.
     *
     * A cancellation from ABOVE - a profile switch, the ViewModel clearing, a
     * superseded load - is not caught at all: it is not this helper's timeout, so
     * it propagates and the leg ends as cancelled, exactly as before.
     *
     * [ledger] records the leg as attempted as it starts and as failed if it
     * answers nothing, which is the count [CalendarLegLedger.allAttemptedFailed]
     * reads for the pane's "could not load" copy (spec 2026-11-30, audit L5).
     * Legs that gate themselves off before calling this are never attempted, so
     * an unconnected tracker is not a failure.
     */
    private suspend fun <T> calendarLeg(
        name: String,
        ledger: CalendarLegLedger,
        read: suspend () -> T
    ): T? {
        ledger.attempted()
        var answered = false
        val value = withTimeoutOrNull(CALENDAR_LEG_TIMEOUT_MS) {
            runCatchingCancellable { read() }.getOrNull().also { answered = true }
        }
        if (!answered) {
            // One line per timed-out leg, naming it and the budget: a field paste
            // then says WHICH source stalled, which is the difference between a
            // tracker's problem and the calendar's.
            Log.w(TAG, "$name timed out after ${CALENDAR_LEG_TIMEOUT_MS}ms")
        }
        // No answer is a failure whether the leg timed out or the read itself
        // came back null: both mean this leg contributed nothing it can stand
        // behind.
        if (value == null) ledger.failed()
        return value
    }

    /**
     * This profile's watch history.
     *
     * Resolved PER READ, never captured in a field: every profile has its own
     * history file, and switching profiles retires (closes) the previous
     * instance a few seconds later. A DAO captured at construction therefore
     * answers every read after a switch with "attempt to re-open an
     * already-closed object", which the soft-failure wrapping below turns into
     * an empty read - so a profile's own shows silently vanished from its
     * calendar while the account-level trackers kept filling someone else's.
     */
    private fun historyDao() =
        WatchHistoryDatabase.getInstanceScoped(appContext).watchHistoryDao()

    /** The id a Trakt row is addressed by here: IMDb first, then TMDB. */
    private fun preferredId(idKeys: Set<String>): String? =
        idKeys.firstOrNull { it.startsWith("tt") }
            ?: idKeys.firstOrNull { it.startsWith("tmdb:") }

    /**
     * Builds (or republishes) one month.
     *
     * A cached month is published immediately and only its watched state is
     * re-read - that is what makes paging back instant while a mark made in the
     * meantime still tints. An uncached month shows whatever an earlier,
     * interrupted visit to it already resolved (see [MonthProgress]) and then
     * fills the rest in AS EACH SHOW LANDS: a hundred TMDB round trips no longer
     * stand between the viewer and an empty grid. The month being LEFT is
     * dropped at once (rather than staying up under a spinner) so a slow build
     * can never show October's episodes under a November header.
     *
     * A month that lost shows to a failed lookup is not in [monthCache] at all
     * (see [resolveMonth]), so it takes this path again on the next open and
     * retries only the candidates [MonthProgress] has not resolved - which is
     * what makes the retry invisible for the rows that did land: they are
     * republished from [MonthProgress] before the first request goes out.
     */
    private fun loadMonth(month: YearMonth, landingDay: LocalDate?) {
        buildJob?.cancel()
        val generation = calendarGeneration

        val cached = monthCache[month]
        if (cached != null) {
            publish(cached, landingDay, generation = generation)
            launchFullWatched()
            return
        }

        val build = progress.getOrPut(month) { MonthProgress() }
        trimProgress(keep = month)
        val selectedWhenStarted = _uiState.value.selected

        // A resumed build already has days from the interrupted attempt. Seed
        // the incremental sorted view with all of them, or the final publish
        // would hand back only the days this attempt touched.
        build.dirtyDays.addAll(build.days.keys)
        _uiState.value = _uiState.value.copy(
            month = month,
            days = build.sortedDaysForPublish(),
            selected = landingDayFor(month, landingDay, build.days),
            loading = build.days.isEmpty(),
            hasShows = showIds.isNotEmpty(),
            showSetFailed = showSetFailed,
            showSetPartial = showSetPartial,
            resolved = false,
            partial = build.failed > 0
        )

        buildJob = viewModelScope.launch {
            resolveMonth(month, build, landingDay, selectedWhenStarted, generation)
        }
    }

    /**
     * Resolves one month, show by show, publishing as it goes.
     *
     * A cancelled build (the viewer paged away) leaves [MonthProgress] holding
     * everything it had resolved; the next visit picks up from there.
     */
    private suspend fun resolveMonth(
        month: YearMonth,
        build: MonthProgress,
        landingDay: LocalDate?,
        selectedWhenStarted: LocalDate,
        generation: Int
    ) {
        if (generation != calendarGeneration) return
        val ceiling = calendarCeiling
        val today = _uiState.value.today
        val remaining = showIds.filterNot { it in build.resolved }
        // Only this attempt's failures decide whether the month may be cached;
        // a previous attempt's count is spent (its candidates are in
        // [remaining] above and are tried again here).
        build.failed = 0
        // A resumed attempt gets a fresh snapshot: history may have changed
        // between visits, and this cache lives only for the attempt below.
        build.localWatched = null
        val semaphore = Semaphore(CALENDAR_CONCURRENCY)
        // The hidden set cannot change during one month build, and rebuilding
        // it inside calendarShowFor meant normalizing every hidden entry once
        // per candidate (up to 300 times). Read it once and pass it in.
        val hiddenKeys = HiddenTitles.keys(appContext)

        coroutineScope {
            remaining.map { id ->
                async {
                    semaphore.withPermit {
                        // A thrown failure is the same statement as a failed
                        // lookup: this candidate has no answer yet, so it must
                        // not count as resolved (see noteResolved).
                        val show = runCatchingCancellable {
                            calendarShowFor(id, month, hiddenKeys, generation, ceiling)
                        }.fold(onSuccess = { it }, onFailure = { Result.failure(it) })
                        noteResolved(month, build, id, show, generation, today)
                    }
                }
            }.awaitAll()
        }

        if (generation != calendarGeneration) return
        val built = CalendarMonth(
            month = month,
            days = build.sortedDaysForPublish()
        )
        // Cache a month only if every candidate answered. A build that lost
        // shows to a failed read is PUBLISHED (the rows that did land are on
        // screen) but not remembered as complete: [MonthProgress] stays, so the
        // next open resumes past the shows that resolved and asks again for the
        // ones that did not. Caching it here is what made one cold-build blip
        // permanent for the session, because the cached-month fast path in
        // [loadMonth] returns before any retry can happen.
        if (generation != calendarGeneration) return
        if (build.failed == 0) {
            monthCache[month] = built
            trimMonthCache(keep = month)
            progress.remove(month)
        }

        // The viewer may have walked the grid while this was landing; their day
        // wins over the one the month would have chosen for them.
        val moved = _uiState.value.selected
            .takeIf { _uiState.value.month == month && it != selectedWhenStarted }
        publish(built, landingDay, keepSelection = moved)
        if (generation == calendarGeneration) {
            _uiState.value = _uiState.value.copy(
                partial = build.failed > 0,
                retrying = false
            )
        }
        // Terminal pass: it REPLACES the set with the full five-source union, so
        // an un-mark made while the build ran is not masked by anything Pass A
        // unioned in (see [publishWatched]).
        watchedJob?.cancel()
        refreshWatched()
    }

    /**
     * Files one candidate's answer and paints the month if it gained anything -
     * or at most every [PARTIAL_PUBLISH_MS], so a hundred misses do not compose
     * a hundred times.
     *
     * Only an ANSWERED candidate is resolved: a [Result] failure means the
     * lookup did not complete (a TMDB error, a timeout), which is not the same
     * statement as "this show has nothing in this month". It used to be treated
     * as one - a repeat was marked resolved too - so a show that failed during a
     * cold build was never asked about again for the life of the process.
     */
    private fun noteResolved(
        month: YearMonth,
        build: MonthProgress,
        candidateId: String,
        result: Result<CalendarShow?>,
        generation: Int = calendarGeneration,
        today: LocalDate = _uiState.value.today
    ) {
        // Batch A1: a stale build must not count a resolved row, tint, or paint
        // into the incoming profile's state.
        if (generation != calendarGeneration) return
        if (result.isFailure) {
            build.failed++
            return
        }

        build.resolved += candidateId
        val show = result.getOrNull()
        // One show, folded once - however many candidate ids named it (see
        // MonthProgress.shows). A repeat is still marked resolved so it is not
        // asked about again.
        if (show != null && build.shows.add(show.showId)) {
            for ((day, episodes) in calendarEpisodesFor(month, show, today)) {
                build.days.getOrPut(day) { ArrayList() } += episodes
                build.dirtyDays += day
            }
        }
        if (generation != calendarGeneration || _uiState.value.month != month) return

        val now = System.currentTimeMillis()
        // Every landed show used to publish immediately, which meant a cold
        // month re-sorted every day, copied the whole UI state and restarted
        // the local-watched Room read once per show (up to 300 times). The
        // 180ms gate is the same one the no-show misses already used: the grid
        // still fills while the month builds, at a bounded cadence, instead of
        // once per answer.
        if (now - build.lastPublishedAt < PARTIAL_PUBLISH_MS) return
        build.lastPublishedAt = now
        _uiState.value = _uiState.value.copy(
            days = build.sortedDaysForPublish(),
            loading = false,
            hasShows = showIds.isNotEmpty(),
            showSetFailed = showSetFailed,
            showSetPartial = showSetPartial,
            resolved = false,
            partial = build.failed > 0
        )
        // Ride the publish gate: the rows that just landed get their local
        // badges now, instead of waiting for the last show of the month.
        launchLocalWatched(month, build, generation)
    }

    /** Puts a built month on screen, with the day the viewer should be on. */
    private fun publish(
        month: CalendarMonth,
        landingDay: LocalDate?,
        keepSelection: LocalDate? = null,
        generation: Int = calendarGeneration,
        partial: Boolean = false
    ) {
        // Batch A1: the generation check sits at the publish site, so no caller
        // can bypass it. A month built for the outgoing profile never paints.
        if (generation != calendarGeneration) return
        _uiState.value = _uiState.value.copy(
            month = month.month,
            days = month.days,
            selected = landingDayFor(month.month, landingDay, month.days, keepSelection),
            hasShows = showIds.isNotEmpty(),
            showSetFailed = showSetFailed,
            showSetPartial = showSetPartial,
            loading = false,
            resolved = true,
            partial = partial,
            retrying = false
        )
    }

    /** Which day a month opens on: the viewer's own, else today, else the rule. */
    private fun landingDayFor(
        month: YearMonth,
        landingDay: LocalDate?,
        days: Map<LocalDate, List<CalendarEpisode>>,
        keepSelection: LocalDate? = null
    ): LocalDate {
        val today = _uiState.value.today
        return when {
            keepSelection != null && YearMonth.from(keepSelection) == month -> keepSelection
            landingDay != null && YearMonth.from(landingDay) == month -> landingDay
            landingDay != null && landingDay == today -> today
            else -> calendarLanding(month, days, today).day
        }
    }

    /**
     * Every tracked show that has something in [month], resolved for it.
     *
     * Shapes are resolved in parallel ([CALENDAR_CONCURRENCY]) and each show is
     * one detail lookup plus the season payloads [seasonsCoveringMonth] says can
     * matter - so opening October does not walk a show's whole run, and the
     * TMDB season cache carries the result into the next month that needs it.
     * Shows are de-duplicated by their TMDB id, because the same show reaches
     * here under an IMDb id from one source and a TMDB id from another.
     */
    private suspend fun calendarShowFor(
        candidateId: String,
        month: YearMonth,
        hiddenKeys: Set<String>,
        generation: Int = calendarGeneration,
        kidsCeiling: Int? = calendarCeiling
    ): Result<CalendarShow?> {
        // A failed detail is a failure, not "this show has nothing": it has to
        // reach [noteResolved] as one so the month is retried (see [detailFor]).
        val detail = detailFor(candidateId, generation)
            .getOrElse { return Result.failure(it) }
            ?: return Result.success(null)

        // The same ceiling every other search/rail row passes: an above-ceiling
        // show never reaches the calendar through a kids profile's BingeCat
        // watchlist or any other source. Stamped for the build (Batch A1/A3).
        if (generation != calendarGeneration) return Result.failure(IllegalStateException("stale calendar generation"))
        val isMovieCandidate = candidateId.startsWith(MOVIE_PREFIX, ignoreCase = true)
        val mediaType = if (isMovieCandidate) "movie" else "series"
        val rawCandidateId =
            if (isMovieCandidate) candidateId.substring(MOVIE_PREFIX.length) else candidateId
        if (
            kidsCeiling != null &&
            !KidsMode.allowed(
                kidsCeiling,
                detail.certificationUsOnly(
                    isMovie = isMovieCandidate,
                    region = AppRegion.selected(appContext)
                )
            )
        ) {
            return Result.success(null)
        }

        val imdbId = rawCandidateId
            .takeIf { it.startsWith("tt", ignoreCase = true) }
            ?.lowercase()
            ?: runCatchingCancellable {
                tmdbRepository.resolveImdbId(detail.id, mediaType)
            }.getOrNull()

        val title = detail.name?.takeIf { it.isNotBlank() }
            ?: detail.title?.takeIf { it.isNotBlank() }
            ?: candidateId

        // A hidden title leaves the calendar too.
        //
        // The screen filters hidden rows out of all four grid views, and the
        // calendar pane had no such filter anywhere in its path - so hiding a
        // show emptied its posters and left every episode it airs on the
        // month, which is the leak the Upcoming rail already closes
        // (Home C3). Asked HERE because this is the one place the whole show is
        // in hand: the ids the sources name it by, the title it resolves to and
        // its first-air year are all available before any season payload is
        // requested, so a hidden show costs no further TMDB reads either. The
        // check is the app's own rule ([HiddenTitles.hides]), id spellings
        // first and the name/year pair as the cross-namespace fallback.
        if (
            HiddenTitles.hides(
                hiddenKeys,
                mediaType,
                title,
                (if (isMovieCandidate) detail.releaseDate else detail.firstAirDate)
                    ?.take(4)
                    ?.toIntOrNull(),
                rawCandidateId,
                "tmdb:${detail.id}",
                imdbId
            )
        ) {
            return Result.success(null)
        }

        // Batch H: a watchlist movie's one calendar event is its US digital
        // release day. Hide Unreleased keeps future ones off the calendar, and
        // the event is never playable before that day (tap opens Detail only).
        if (isMovieCandidate) {
            val today = LocalDate.now()
            val digitalDate = detail.nextDigitalReleaseDate(today)
                ?: return Result.success(null)
            if (
                com.kennyb1201.kbstream.data.settings.AppPreferences
                    .getHomeRailHideUpcoming(appContext) &&
                digitalDate.isAfter(today)
            ) {
                return Result.success(null)
            }
            return Result.success(
                CalendarShow(
                    showId = "${MOVIE_PREFIX}tmdb:${detail.id}",
                    openId = "$MOVIE_PREFIX${imdbId ?: detail.id}",
                    title = title,
                    poster = detail.posterPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { TmdbRepository.POSTER_BASE + it },
                    backdrop = detail.backdropPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { TmdbRepository.BACKDROP_BASE + it },
                    isMovie = true,
                    digitalReleaseDate = digitalDate
                )
            )
        }

        val seasonNumbers = seasonsCoveringMonth(detail.seasons, month)

        // Seasons concurrently, assembled in [seasonNumbers] order.
        //
        // A month usually covers one season and rarely more than two, so this is
        // a small fan-out inside the month build's own permit - and the
        // assembly is by the INPUT order, never by completion order, so nothing
        // downstream (the premiere/finale numbering, the payload order the
        // calendar sorts itself) can observe the change.
        val fetchedSeasons = coroutineScope {
            seasonNumbers.map { season ->
                async {
                    season to runCatchingCancellable {
                        tmdbRepository.getSeasonEpisodes(detail.id, season, imdbId ?: candidateId)
                    }
                }
            }.awaitAll()
        }
        // Batch B2: a failed season fetch is NOT an empty season. Return a
        // failure so the show stays unresolved and the month is not cached as
        // complete; the next open retries exactly this show.
        fetchedSeasons.firstOrNull { (_, result) -> result.isFailure }?.let { (_, result) ->
            return Result.failure(result.exceptionOrNull() ?: IllegalStateException("season fetch failed"))
        }
        val ordered = LinkedHashMap<Int, List<ResolvedEpisode>>()
        for ((season, result) in fetchedSeasons) {
            // Stored as the payload sent it: the premiere/finale badges read
            // a season's NUMBERING, and [calendarEpisodesFor] sorts by
            // episode number itself rather than trusting this order.
            val episodes = result.getOrDefault(emptyList())
            if (episodes.isNotEmpty()) ordered[season] = episodes
        }
        val seasons = ordered

        // The detail's next_episode_to_air is a second, independent statement
        // about the schedule - the one the Home Upcoming rail builds its card
        // from. A returning show's premiere is announced there before TMDB's
        // season payload DATES it, so without this the rail already knew a date
        // the calendar could not place. Always carried; the month builder skips
        // it only when a payload row could date that episode (see
        // CalendarShow.nextEpisode).
        val announced = announcedNextEpisode(detail.nextEpisodeToAir)

        if (seasons.isEmpty() && announced == null) return Result.success(null)

        // The second source corrects TMDB's dates exactly as the Upcoming rail
        // does; without it the calendar and the rail could label one episode
        // with two different days.
        val sourceDates = imdbId
            ?.let { id ->
                runCatchingCancellable { airDateRepository.episodeAirDates(id) }.getOrNull()
            }
            .orEmpty()

        return Result.success(
            CalendarShow(
                showId = "tmdb:${detail.id}",
                // Detail is routed by the id the app already opens titles with:
                // an IMDb id when there is one, else the TMDB number.
                openId = imdbId ?: detail.id.toString(),
                title = title,
                poster = detail.posterPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { TmdbRepository.POSTER_BASE + it },
                backdrop = detail.backdropPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { TmdbRepository.BACKDROP_BASE + it },
                seasons = seasons,
                sourceDates = sourceDates,
                nextEpisode = announced,
                // The finale veto's other half (see CalendarShow): what TMDB
                // says each of these seasons is, so the payload's last row can
                // tell "the season is over" from "TMDB has not finished
                // adding it".
                declaredEpisodeCounts = seasonNumbers
                    .mapNotNull { number ->
                        detail.episodeCountForSeason(number)?.let { count -> number to count }
                    }
                    .toMap()
            )
        )
    }

    /**
     * The detail pointer as an episode to place, or null when there is nothing
     * to place: no pointer, or no episode number.
     *
     * The duplicate check is NOT here, because presence is the wrong test: a
     * season payload lists an announced episode long before it dates it (and a
     * season list cached before the dates went in keeps the undated row for a
     * week), so a payload that merely names the episode used to cancel the one
     * statement that knew the date - Bad Monkey's Dec 1 premiere. The pointer
     * is always carried and [calendarEpisodesFor] places it only when no
     * payload row could DATE that episode, which is where the dates are known.
     */
    private fun announcedNextEpisode(
        next: TmdbEpisodeAirInfo?
    ): CalendarNextEpisode? {
        val season = next?.seasonNumber?.takeIf { it > 0 } ?: return null
        val number = next.episodeNumber?.takeIf { it > 0 } ?: return null

        return CalendarNextEpisode(
            season = season,
            episode = ResolvedEpisode(
                // Never played from here - the calendar only needs the number,
                // the title and the date; the id is the season/episode pair so
                // it is at least a stable, readable value.
                streamId = "s${season}e$number",
                episodeNumber = number,
                name = next.name?.takeIf { it.isNotBlank() },
                overview = null,
                thumbnail = null,
                runtimeMinutes = null,
                airDate = next.airDate,
                voteAverage = null
            )
        )
    }

    /**
     * One cached TMDB series detail, with a FAILED lookup kept apart from a
     * detail that answered.
     *
     * Only a detail that came back is stored. A miss used to be remembered for
     * the session too ("a miss (null) is remembered for the session"), which is
     * how one failed read during a cold month build silenced that show for the
     * rest of the process: the null was cached, [noteResolved] marked the
     * candidate resolved on the strength of it, and the cached month kept the
     * gap. A failure is not an answer, so it is neither cached nor resolved -
     * the next build asks again, and the repository's own detail cache is what
     * keeps that from being a second network read when the failure was the
     * exception rather than the rule.
     */
    private suspend fun detailFor(
        candidateId: String,
        generation: Int = calendarGeneration
    ): Result<TmdbDetail?> {
        // Batch A1/A3: no detail read or cache write from a superseded profile /
        // hidden-set generation may land in the new session's details map.
        if (generation != calendarGeneration) {
            return Result.failure(IllegalStateException("stale calendar generation"))
        }
        details[candidateId]?.let { return Result.success(it) }

        val isMovie = candidateId.startsWith(MOVIE_PREFIX, ignoreCase = true)
        val rawId =
            if (isMovie) candidateId.substring(MOVIE_PREFIX.length) else candidateId
        val detailType = if (isMovie) "movie" else "series"
        val resolved = runCatchingCancellable {
            when {
                rawId.startsWith("tmdb:", ignoreCase = true) ->
                    rawId.substringAfter(':')
                        .toIntOrNull()
                        ?.let { tmdbRepository.getDetailByTmdbId(it, detailType) }

                rawId.startsWith("tt", ignoreCase = true) ->
                    tmdbRepository.fetchEnrichedMetaCached(rawId, detailType)

                rawId.toIntOrNull() != null ->
                    tmdbRepository.getDetailByTmdbId(rawId.toInt(), detailType)

                else -> null
            }
        }

        if (generation == calendarGeneration) {
            resolved.getOrNull()?.let { detail -> cacheDetail(candidateId, detail) }
        }
        return resolved
    }

    /** Batch G1: bounded session detail cache, least-recently-used evicted first. */
    private fun cacheDetail(candidateId: String, detail: TmdbDetail?) {
        details[candidateId] = detail
        while (details.size > MAX_DETAIL_ENTRIES) {
            val iterator = details.entries.iterator()
            if (!iterator.hasNext()) break
            iterator.next()
            iterator.remove()
        }
    }

    /**
     * The watched union for the shows on screen, per show.
     *
     * The same sources the rails merge - this profile's completed rows, Simkl,
     * MDBList, Trakt, BingeCat, and since spec 2026-11-29 (audit G12) the anime
     * legs (AniList, Kitsu, MAL) - read through the same repositories, with every
     * read failing soft. Only the shows in the month are asked about, so a page
     * of the calendar costs a handful of cached reads rather than one per show in
     * the library.
     *
     * The anime leg is what makes a tracker-independent calendar: before it, an
     * anime tracked only on AniList/Kitsu/MAL was on screen (the priority legs put
     * it there) with its episodes never tinted, while the same show tracked on
     * Simkl tinted on every watched episode.
     */
    private suspend fun mergeWatched(
        showIds: Set<String>
    ): Map<String, Set<Pair<Int, Int>>> {
        val local = localWatchedRows()

        val mdbList = runCatchingCancellable {
            MdbListClient.getWatchedSnapshot(appContext)
        }.getOrNull() ?: MdbListWatchedSnapshot()

        val trakt = if (
            traktRepository.isConfigured() &&
            traktRepository.hasToken()
        ) {
            runCatchingCancellable { traktRepository.watchedSnapshot() }
                .getOrNull()
                ?: TraktWatchedSnapshot()
        } else {
            TraktWatchedSnapshot()
        }

        // The anime legs' pairs, read ONCE for this pass - outside the per-show
        // loop below and never once per show (spec 2026-11-29, audit G12 F1). A
        // leg with no username, a private list or a failed read contributes
        // nothing here and never empties the tint.
        val anime = animeWatchedPairs()

        val simklReady = simklRepository.isConfigured() && simklRepository.hasToken()
        // One pass over the account-wide keys, then a lookup per id spelling.
        // Scanning the set per show per spelling was O(shows × keys).
        val mdbListByShow = mdbListEpisodePairsByShow(mdbList.episodeKeys)
        val out = HashMap<String, Set<Pair<Int, Int>>>()

        // The id resolution for every on-screen show, concurrently and bounded -
        // the shape TagViewModel uses for the same resolve (8 permits). Only this
        // step is parallelized: the per-show union below stays sequential, and so
        // do Simkl's per-show reads, so the tracker traffic is exactly what it
        // was before.
        val keysByShow = coroutineScope {
            val permits = Semaphore(KEYS_RESOLVE_CONCURRENCY)
            showIds.map { showId ->
                async { showId to permits.withPermit { keysFor(showId) } }
            }.awaitAll().toMap()
        }

        for (showId in showIds) {
            val keys = keysByShow[showId].orEmpty()
            val pairs = LinkedHashSet<Pair<Int, Int>>()

            keys.forEach { key ->
                local[key]?.let(pairs::addAll)
                mdbListByShow[key]?.let(pairs::addAll)
            }

            if (trakt.shows.isNotEmpty()) {
                pairs += trakt.watchedEpisodesFor(keys)
            }

            // BingeCat's plays, from the snapshot the show-set read already
            // fetched - NOT a second call to the feed, which is the one tracker
            // read here with no cache behind it. A null snapshot simply leaves
            // this pass's tinting to the other sources, the same fail-soft shape
            // as a Trakt snapshot that never arrived.
            bingeCatSnapshot?.let { snapshot ->
                pairs += snapshot.watchedEpisodesFor(keys)
            }

            // The anime legs (G12): the title join resolved each entry to a
            // `tmdb:<n>` parent id, which is matched under the show's own
            // spelling and its canonical form - a bare `123` show and
            // `tmdb:123` are the same show everywhere else in this function.
            anime[showId.lowercase()]?.let(pairs::addAll)
            TraktIdKeys.canonical(showId)?.let { canonical ->
                if (canonical != showId.lowercase()) anime[canonical]?.let(pairs::addAll)
            }

            if (simklReady) {
                val imdb = keys.firstOrNull { it.startsWith("tt") }
                val tmdb = showId.substringAfter(':', "").toIntOrNull()
                if (imdb != null) {
                    runCatchingCancellable {
                        simklRepository.getWatchedEpisodesForShowByImdb(imdb, tmdb)
                    }.getOrNull()?.let(pairs::addAll)
                }
            }

            if (pairs.isNotEmpty()) out[showId] = pairs
        }

        return out
    }

    /** Every canonical id form one show answers to, for the source lookups. */
    private suspend fun keysFor(showId: String): Set<String> {
        val keys = linkedSetOf(showId.lowercase())
        val tmdbId = showId.substringAfter(':', "").toIntOrNull()
        if (tmdbId != null) {
            runCatchingCancellable {
                tmdbRepository.resolveImdbId(tmdbId, "series")
            }.getOrNull()
                ?.let { imdb -> TraktIdKeys.canonical(imdb)?.let(keys::add) }
        }
        return keys
    }

    /**
     * This profile's completed series rows, as canonical parent id -> pairs.
     *
     * Canonicalized through [TraktIdKeys] for the same reason the watched union
     * is: a row filed under a bare TMDB number and a candidate named by an IMDb
     * id are the same show, and only one spelling of each can be compared.
     */
    private suspend fun localWatchedRows(): Map<String, Set<Pair<Int, Int>>> {
        val rows = runCatchingCancellable { historyDao().getCompletedSeriesRows() }
            .getOrNull()
            .orEmpty()

        val out = HashMap<String, MutableSet<Pair<Int, Int>>>()
        for (row in rows) {
            if (row.type.lowercase().contains("movie")) continue
            val key = TraktIdKeys.canonical(row.parentId) ?: continue
            val season = row.season ?: continue
            val episode = com.kennyb1201.kbstream.data.namedEpisodeNumber(row.episode)
                ?: continue
            out.getOrPut(key) { HashSet() }.add(season to episode)
        }
        return out
    }

    private companion object {
        const val TAG = "KB_CALENDAR"

        /** Batch G2: the anime legs in their fixed admission order. */
        val ANIME_SOURCE_ORDER = listOf("anilist", "kitsu", "mal")

        /** How long the tracked-show set is trusted before it is re-read. */
        const val SHOW_SET_TTL_MS = 30L * 60L * 1000L

        /**
         * Parallel TMDB/TVmaze resolutions per month build.
         *
         * Raised from 4 on 2026-11-04, which is the deferral the October speedup
         * spec left open ("if a later field pass shows cold builds still
         * permit-starved, raise it then"): Calendar was still slow on current
         * builds with the month build unchanged in shape, and the cold month's
         * tail is where the four permits were visible - a show costs a detail, an
         * optional IMDb resolve, its season payloads and a TVmaze correction, so
         * four at a time left most of a 300-show month queued behind the slowest
         * one.
         *
         * 8, not 12: Home's catalog cap is 12, but a calendar show costs more per
         * permit than a catalog row (discover is one call), and the October
         * caution was the shared TMDB/TVmaze rate budget rather than CPU. 8 halves
         * the permit-starved tail while staying inside the budget the app already
         * manages; 12 is the documented follow-up with the `calendar:` line as
         * evidence, not part of this change. Nothing else moves with the number:
         * same per-show calls in the same order, same partial-publish throttle,
         * same cache, same watched passes.
         */
        const val CALENDAR_CONCURRENCY = 8

        /**
         * Concurrent id resolutions for the watched union.
         *
         * The same bound TagViewModel resolves IMDb ids under
         * (imdbResolveSemaphore, 8 permits): the lookup is disk-cached, so the
         * wins are on a cold read, and 8 keeps a month's worth of shows from
         * opening that many TMDB requests at once.
         */
        const val KEYS_RESOLVE_CONCURRENCY = 8

        /**
         * How long ONE show-set read may take (spec 2026-11-29, audit G17).
         *
         * 15s is grounded, not picked: it is 2.5x MDBList's own 6s call cap, so
         * it cannot fire before the tightest transport bound the app already
         * has; it is half of one 30s BaseHttpClient read gap, so a leg that is
         * genuinely answering - even slowly - is not cut off mid-read; and it
         * covers Simkl's four sequential calls plus one auth refresh retry, where
         * a healthy leg is a few small JSON documents and normally answers in
         * 1-2s. The set as a whole now costs the SLOWEST leg, so the worst case
         * is this number, not their sum.
         *
         * The measurement that would refine it: per-leg timings on a cold
         * calendar open (the existing perf block and NetworkTraceInterceptor). If
         * the slowest healthy leg ever exceeds ~5s, raise it; if every leg sits
         * under 1s, 10s would do.
         */
        const val CALENDAR_LEG_TIMEOUT_MS = 15_000L

        /**
         * Bound on how many shows one month build will resolve FROM THE
         * TRACKED TAIL - not on the total.
         *
         * The candidate order is source-fair (see [calendarCandidates]), so
         * this only ever trims a library with hundreds of tracked shows, and
         * pages after the first cost no new detail lookups (they are cached for
         * the session).
         *
         * It deliberately does NOT bound the set Upcoming can advertise: those
         * shows are added ahead of this cap and are exempt from it, because
         * trimming one of them made the calendar and the rail disagree about a
         * show's existence (Bad Monkey, Dec 1, reported 2026-10-25). Raising
         * this number would move the cut, not fix it - the next library past the
         * new number hits the same bug. The priority set is bounded instead by
         * what the sources hand over: Simkl's caught-up list (finite, unaired
         * first) plus three 25-capped local halves, while THIS tail is every
         * finished show ever tracked.
         */
        const val MAX_CALENDAR_SHOWS = 300

        /** Batch G1: ceiling on the session detail cache (LRU). */
        const val MAX_DETAIL_ENTRIES = 1024
        const val MOVIE_PREFIX = "movie:"

        /** Quiet gap between two partial month publishes, in milliseconds. */
        const val PARTIAL_PUBLISH_MS = 180L

        /** Built months (and interrupted builds) the session keeps. */
        const val MAX_CACHED_MONTHS = 4
    }
}
