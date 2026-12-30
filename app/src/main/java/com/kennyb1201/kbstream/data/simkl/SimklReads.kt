package com.kennyb1201.kbstream.data.simkl

import android.util.Log
import com.kennyb1201.kbstream.data.reporting.UpcomingDiagTrace
import com.kennyb1201.kbstream.data.runCatchingCancellable

/*
 * Read endpoints for [SimklRepository]: live playback sessions, the
 * watching-shows feed, library totals for the connect screen, the account
 * identity, and the "is this show finished" rule used by the watched-marker
 * resolution.
 *
 * These live outside SimklRepository.kt only to keep that file readable.
 * The repository keeps same-named members that delegate here, so callers are
 * unchanged.
 */

/**
 * Upcoming-rail diagnostics. On, the repository says why a following show was
 * kept off Continue Watching and the Home rail reports what it made of each
 * caught-up candidate - enough to tell a show that never qualifies from one
 * whose next episode TMDB has no date for. One line per show per feed build
 * (the feed itself is cached), so the cost is a log write, not a request.
 * Flip to false to silence.
 */
internal const val UPCOMING_DIAGNOSTICS =
    true

suspend fun SimklRepository.getPlaybackItemsImpl(
    accessToken: String =
        trackedAccessToken()
): List<SimklPlaybackItem> {

    require(
        clientId.isNotBlank()
    ) {
        "SIMKL_CLIENT_ID is missing"
    }

    val sessions =
        api.getPlayback(
            authorization =
                trackedAuthHeaderFor(
                    accessToken
                ),

            extended =
                "full"
        )

    /*
     * F1: this is the ONE place a successful session fetch happens, so it is
     * also where the deletes recorded while the read leg was parked are
     * replayed - the fetch that finally gets through is the call that carries
     * the list they need, and no timer or worker has to be added for it. The
     * answer drops whatever the replay just deleted: a paused session the
     * server has already been told to close must not reach Continue Watching
     * for one more build.
     */
    val replayed =
        replayPendingPlaybackDeletes(sessions)

    return if (replayed.isEmpty()) {
        sessions
    } else {
        sessions.filterNot { item -> item.id?.let { it in replayed } == true }
    }
}

suspend fun SimklRepository.getWatchingShowsImpl(
    accessToken: String =
        trackedAccessToken()
): SimklWatchingShowsResponse {

    require(
        clientId.isNotBlank()
    ) {
        "SIMKL_CLIENT_ID is missing"
    }

    return api.getWatchingShows(
        authorization =
            trackedAuthHeaderFor(
                accessToken
            ),

        dateFrom =
            null,

        extended =
            "full"
    )
}

/**
 * The account's COMPLETED shows, slim: the per-show tallies Continue Watching
 * gates on. Mirrors [getWatchingShowsImpl] (one page at a time - the caller
 * pages until an empty page, see SimklRepository.getContinueWatching).
 *
 * Continue Watching needs this list because Simkl does NOT reliably move a
 * show back to "watching" when a new season airs: finishing a season sets the
 * status to "completed", and it can stay there while episodes air. Reading
 * only the watching list therefore hid exactly the returning show this fix is
 * about - see the candidate rule, which was already written for it.
 */
suspend fun SimklRepository.getCompletedShowsImpl(
    accessToken: String =
        trackedAccessToken(),
    page: Int = 1
): SimklWatchingShowsResponse {

    require(
        clientId.isNotBlank()
    ) {
        "SIMKL_CLIENT_ID is missing"
    }

    return api.getCompletedShows(
        authorization =
            trackedAuthHeaderFor(
                accessToken
            ),

        dateFrom =
            null,

        extended =
            "full",

        page =
            page
    )
}

/**
 * Library totals for the connect screen: how many distinct shows and
 * movies the Simkl account has any watch history for. Shows come from
 * the cached all-shows library (the same source Continue Watching
 * resolves against) and movies from the cached completed-movie key pair
 * (F3), so a warm visit is free. Returns null on failure so the UI can
 * simply hide the counters.
 */
suspend fun SimklRepository.getWatchedCountsImpl(
    forceRefresh: Boolean = false
): SimklWatchedCounts? {
    val accessToken =
        runCatching { trackedAccessToken() }.getOrNull()
            ?: return null

    // Series counts only WATCHING + COMPLETED shows: the all-items
    // endpoint returns every list (including plantowatch / hold /
    // dropped), and "SERIES WATCHED" over-counts when it includes
    // shows never actually watched. Matches what Simkl's own site
    // reports as watched.
    //
    // F3 (spec 2026-11-30): this read used to force-refresh BOTH legs on every
    // screen visit - the only read in the app that deliberately bypassed a
    // healthy cache - so a warm Library still paid for the two heaviest calls
    // there are (all shows with episodes, all movies). It now serves the shared
    // all-shows blob and the cached completed-movie key pair at their normal
    // TTLs. `forceRefresh` is the explicit Refresh tap's request and only that:
    // it reaches both legs, so the pair stays a coherent moment when it matters.
    //
    // F1: the park gates BOTH legs here. null is "could not ask", which the UI
    // already omits; forceRefresh is a caller's wish for a coherent pair, not a
    // licence to ignore a 429.
    if (readsAreParked()) return null

    // F2 (spec 2026-12-01, the daily budget): this used to answer null the
    // moment its leg was refused. The 2026-12-03 14:48 paste is what that
    // costs: `simkl reads: free · library spent=178/160 BLOCKED` beside
    // `counts=0`, on a day the account had spent past its read stop - so the
    // page whose whole job is to prove the link holds something read as an
    // empty account, while the 12 h library blob and the completed-movie keys
    // were on disk the whole time.
    //
    // A refusal now falls THROUGH to the two legs rather than returning: both
    // stop at the same read-budget boundary the counters do (and LIBRARY's one
    // request is what COUNTS reserves none of), so each answers its own memory
    // or 12 h disk copy and the pass spends nothing. BOTH legs or nothing
    // still holds - a leg with no copy at all is `null`, and the screen omits
    // the pair rather than printing a half-answer.
    //
    // The leg meter records only an ALLOWED pass: a cache answer is not a
    // fetch, and `counts=0` beside a visible pair is the paste's proof that it
    // was free (the same rule the parked paths state).
    val countsAllowed = SimklDailyBudget.allows(SimklBudgetLeg.COUNTS)
    if (countsAllowed) {
        // F0: one counts read that got past the park. Its cache hits still
        // count: the leg line is how a paste tells "the screen asked and paid
        // nothing" from "the screen was never opened".
        SimklLegMeter.record(
            SimklLegMeter.COUNTS
        )
    }

    val watchedShowStatuses = setOf("watching", "completed")
    val shows =
        runCatchingCancellable {
            getAllShowItemsCached(
                accessToken = accessToken,
                forceRefresh = forceRefresh
            )
        }.getOrNull()?.shows
            ?.count { it.status?.lowercase()?.trim() in watchedShowStatuses }

    // The movie count is the cached key set's size (F3.1): the pair the watched
    // badges already resolve against, at 15 min / 12 h, instead of a direct
    // all-movies call. Null from it means the pair could not be read at all,
    // which keeps the both-legs-or-nothing rule below honest.
    val movies =
        runCatchingCancellable {
            getCompletedMovieKeysOrNull(
                accessToken = accessToken,
                forceRefresh = forceRefresh
            )
        }.getOrNull()?.size

    // BOTH legs, or nothing. A single failed call used to be substituted with 0,
    // so the connect screen could read "0 series watched" over an account with
    // hundreds - the half-answer shape TraktRepository.traktWatchedCounts was
    // written to forbid. Null means "could not ask", which the UI omits.
    //
    // F6 (2026-12-03): "could not ask" now has one more answer before it - the
    // totals this account last produced, from their own tiny row. That is the
    // page's third source and the only one a spent day cannot refuse: the two
    // legs above need the 12 h library blob and the movie pair, a cold process
    // may hold neither, and then the one screen that proves the link works read
    // as an empty account (the 16:39 paste: `counts=0 lib=0 mov=0`). The
    // snapshot is account-stamped like those blobs, so a re-link as someone
    // else cannot inherit it; it is a TOTAL that moves by one per watch, not a
    // state machine, so an old one is still true about a library of hundreds.
    if (shows == null || movies == null) {
        return watchedCountsSnapshot(accessToken)
    }
    val counts =
        SimklWatchedCounts(
            series = shows,
            movies = movies
        )
    saveWatchedCountsSnapshot(
        accessToken = accessToken,
        counts = counts
    )
    return counts
}

/**
 * The connected account's identity for the connect screen ("Signed in
 * as …"). Best-effort: null on any failure so the UI simply omits the
 * line. No caching — the call is cheap and correctness here matters
 * more than latency (this is how the user verifies WHICH profile's
 * Simkl they are looking at).
 */
/**
 * The name the Settings row shows (spec 2026-11-14, F1): cached first, then the
 * existing `users/settings` read, then the cache again.
 *
 * The read is the one the connect screen already makes - no new endpoint, no new
 * auth - and the cache is what keeps entering Settings from costing a Simkl call
 * every time. A failed read returns null and the row keeps today's plain
 * "Simkl"; a name is never invented and no id or email is ever shown. `name`
 * first, `slug` as the fallback, because that is the order Simkl itself draws
 * an account in.
 */
suspend fun SimklRepository.accountDisplayNameImpl(): String? {
    accountName()?.let { return it }
    if (!hasToken()) return null
    val user = getAccountInfoImpl() ?: return null
    val name = user.name?.trim()?.takeIf { it.isNotBlank() }
        ?: user.slug?.trim()?.takeIf { it.isNotBlank() }
        ?: return null
    saveAccountName(name)
    return name
}

suspend fun SimklRepository.getAccountInfoImpl(): SimklUser? {
    // F2 (spec 2026-12-01, the daily budget): at 40% of the read budget the
    // settings read stops - null is the existing "could not ask" answer, and
    // the Settings row falls back to the disk-cached name (or its plain
    // "Simkl").
    if (!SimklDailyBudget.allows(SimklBudgetLeg.SETTINGS)) return null

    val accessToken =
        runCatching { trackedAccessToken() }.getOrNull()
            ?: return null

    return runCatchingCancellable {
        api.getUserSettings(
            authorization = trackedAuthHeaderFor(accessToken)
        ).user
    }.getOrNull()
}

/**
 * The pure decision rules behind the watched markers, kept out of
 * [SimklRepository] so they can be unit-tested without an Android context.
 */
object ShowCompletionRules {

    private val FINISHED_STATUSES =
        setOf("completed", "ended", "canceled")

    /**
     * The completed CHECKMARK rule.
     *
     * Simkl's own episode tally decides whenever it has one: every episode of
     * the show watched means finished. Watching every AIRED episode of a show
     * that is still airing is "caught up", not "completed" — the old
     * aired-total rule returned true there, which painted the finished
     * checkmark over shows the user was still in the middle of and hid the
     * eye marker from a show marked up to the current progress. The tally
     * also outranks the show's list status, because unmarking part of a show
     * (or a tracker that keeps a stale "completed" status) leaves a
     * completed status over an incomplete tally — that is not finished
     * either.
     *
     * With no tally to go on, the show's status and a waiting next episode
     * are all there is: a finished status with nothing left to watch counts
     * as finished, a listed next episode does not.
     */
    fun isFullyWatched(
        status: String?,
        watchedEpisodesCount: Int?,
        totalEpisodesCount: Int?,
        nextToWatch: String?
    ): Boolean {

        val watched =
            watchedEpisodesCount ?: 0

        val total =
            totalEpisodesCount ?: 0

        if (
            total > 0
        ) {
            return watched >= total
        }

        if (
            !nextToWatch.isNullOrBlank()
        ) {
            return false
        }

        val normalizedStatus =
            status
                ?.trim()
                ?.lowercase()

        return normalizedStatus in FINISHED_STATUSES
    }

    /**
     * Continue Watching's INCLUSION rule for a watching-feed show: is this
     * show worth a rail card because the user has something left to watch?
     *
     * The show's list status must not veto this on its own. Marking a series
     * watched whole-show sets Simkl's status to "completed", and unmarking a
     * season removes the episodes WITHOUT resetting that status - so keying
     * the rail off the status alone kept a show the user had just made
     * resumable again hidden from Continue Watching forever.
     *
     * The episode tally is the authority whenever it exists: nothing aired
     * left to watch means nothing to resume (the caught-up show stays off).
     * Only with no tally at all does the status fall back to deciding, and
     * only a genuinely finished show with nothing queued next is excluded.
     *
     * Two exclusions are unconditional. "dropped": the user took it off
     * their list, so it never belongs on the rail. And NEVER STARTED: a show
     * the account has no watched episode for is not something to continue, no
     * matter what its list status says. That gate is what keeps a title that
     * merely sits on the tracker's list off Continue Watching - reported as a
     * kids show leaking onto another profile's rail reading "Next Up S1E1"
     * with no watch history anywhere, which is exactly what the season walk
     * resolves for a show nobody has watched (its first aired episode).
     * "Started" is the account's own tally, or an episode the tracker records
     * as last watched for a show whose tally it has not filled in.
     */
    fun isContinueWatchingCandidate(
        status: String?,
        watchedEpisodesCount: Int?,
        totalEpisodesCount: Int?,
        notAiredEpisodesCount: Int?,
        nextToWatch: String?,
        lastWatched: String? = null
    ): Boolean {

        val normalizedStatus =
            status
                ?.trim()
                ?.lowercase()

        // Deliberately off the user's list: never a rail card. Hold is the
        // same deliberate pause (spec 2026-12-16, F2).
        if (
            normalizedStatus == "dropped" ||
            normalizedStatus == "hold"
        ) {
            return false
        }

        // Nothing to continue: the account has never watched an episode of
        // this show. A tracker list membership is not a watch. Without this
        // the show resolved to its first aired episode and printed
        // "Up Next - S1E1" over a title the viewer had never opened.
        val started =
            (watchedEpisodesCount ?: 0) > 0 ||
                !lastWatched.isNullOrBlank()

        if (
            !started
        ) {
            return false
        }

        val watched =
            watchedEpisodesCount ?: 0

        val total =
            totalEpisodesCount ?: 0

        val notAired =
            notAiredEpisodesCount ?: 0

        val airedTotal =
            if (total > 0) {
                total - notAired
            } else {
                0
            }

        // The tally decides when it exists: every aired episode watched
        // means there is nothing to resume.
        if (
            airedTotal > 0
        ) {
            return watched < airedTotal
        }

        // No tally, but Simkl is queueing an episode to watch next.
        if (
            !nextToWatch.isNullOrBlank()
        ) {
            return true
        }

        return normalizedStatus !in FINISHED_STATUSES
    }

    /**
     * Continue Watching's rule: true when every AIRED episode is watched,
     * even though more episodes may still be coming. The rail uses this to
     * keep a caught-up show off it (there is nothing to resume), while the
     * badge rule above stays strict - a caught-up show is still "started,
     * not finished", so it shows the eye marker.
     */
    fun isCaughtUpOnAiredEpisodes(
        watchedEpisodesCount: Int?,
        totalEpisodesCount: Int?,
        notAiredEpisodesCount: Int?
    ): Boolean {

        val watched =
            watchedEpisodesCount ?: 0

        val total =
            totalEpisodesCount ?: 0

        val notAired =
            notAiredEpisodesCount ?: 0

        val airedTotal =
            if (total > 0) {
                total - notAired
            } else {
                0
            }

        return airedTotal > 0 &&
            watched >= airedTotal
    }

    /**
     * A paused tracker session this far along is not a resume point.
     *
     * The player itself treats 95% as finished ([FINISHED_PLAYBACK_PERCENT]
     * mirrors NativePlayerActivity's COMPLETION_THRESHOLD_RATIO): an episode
     * played to that point is marked complete locally, so a tracker session
     * still reporting it - and Simkl marks watched on a stop at 80%, so a
     * session that late which is still OPEN was never closed - is a leftover
     * record rather than somewhere to resume. This is the card that showed an
     * episode the user never started as "99% watched".
     */
    fun isFinishedPlaybackSession(
        progressPercent: Float?
    ): Boolean =
        (progressPercent ?: 0f) >=
            FINISHED_PLAYBACK_PERCENT

    /** Progress at/above which a tracker playback session counts as finished. */
    const val FINISHED_PLAYBACK_PERCENT =
        95f

    /**
     * The show statuses a caught-up Upcoming card may come from.
     *
     * "completed" has to be one of them. A show the user has finished
     * everything aired of reads as COMPLETED on the tracker, and that status
     * does NOT reliably flip back to "watching" when a new season starts
     * airing: observed on Chad Powers (S2 first aired 2026-09-03, the show
     * still read COMPLETED over a month later). The assumption this comment
     * used to record - that Simkl moves it back to "watching" once the new
     * season's first episode AIRS - is disproved by that case, which is why
     * Continue Watching reads the `completed` list directly (see
     * SimklRepository.getContinueWatching) instead of waiting on the watching
     * feed. A finished-and-staying-finished show is still kept out - by TMDB,
     * which has no dated next episode for it - and the statuses that mean "not
     * following" stay out below this list.
     */
    private val UPCOMING_FOLLOWED_STATUSES =
        setOf("watching", "completed")

    /**
     * The Upcoming rail's candidate rule: a show the account is CAUGHT UP
     * on - nothing aired left to watch - and still following.
     *
     * Caught-up shows are deliberately kept off Continue Watching (there is
     * nothing to resume), so this rail is the only place their next episode
     * can surface: a returning show's new season, and the next episode of one
     * still airing, alike.
     *
     * Simkl's own unaired tally is deliberately NOT part of the rule any
     * more. It used to be, and it silently vetoed the mid-season half of the
     * rail: a show whose current season the tracker's episode list has not
     * caught up with - or whose announced next season it does not carry yet -
     * reports NOTHING unaired even though TMDB has the next episode dated, so
     * only shows with a season the tracker already knew about ever got a card.
     * That is the "Upcoming shows new seasons but never the coming episode"
     * report, and it can look profile-specific: a profile whose cards come
     * from local history (no tracker connected) never consults the tally at
     * all, so its rail is TMDB-driven to begin with while a tracked profile's
     * is not.
     *
     * TMDB is the authority on whether there IS a dated next episode, and it
     * is asked for every candidate: one cached detail lookup each, and
     * whatever comes back dateless is dropped by the schedule builder.
     */
    fun isCaughtUpUpcomingCandidate(
        status: String?,
        watchedEpisodesCount: Int?,
        totalEpisodesCount: Int?,
        notAiredEpisodesCount: Int?
    ): Boolean {

        // Only shows the user is still following. "dropped" is off the list
        // on purpose, "hold" is a deliberate pause, and anything never
        // started is not caught up on anything.
        if (
            status
                ?.trim()
                ?.lowercase() !in UPCOMING_FOLLOWED_STATUSES
        ) {
            return false
        }

        return isCaughtUpOnAiredEpisodes(
            watchedEpisodesCount =
                watchedEpisodesCount,

            totalEpisodesCount =
                totalEpisodesCount,

            notAiredEpisodesCount =
                notAiredEpisodesCount
        )
    }
}

internal fun SimklRepository.isCaughtUpOnAiredEpisodes(
    item: SimklWatchingShowItem
): Boolean =
    ShowCompletionRules.isCaughtUpOnAiredEpisodes(
        watchedEpisodesCount =
            item.watchedEpisodesCount,

        totalEpisodesCount =
            item.totalEpisodesCount,

        notAiredEpisodesCount =
            item.notAiredEpisodesCount
    )

internal fun SimklRepository.isShowFullyWatched(
    item: SimklWatchingShowItem
): Boolean =
    ShowCompletionRules.isFullyWatched(
        status =
            item.status,

        watchedEpisodesCount =
            item.watchedEpisodesCount,

        totalEpisodesCount =
            item.totalEpisodesCount,

        nextToWatch =
            item.nextToWatch
    )

internal fun SimklRepository.isContinueWatchingCandidate(
    item: SimklWatchingShowItem
): Boolean =
    ShowCompletionRules.isContinueWatchingCandidate(
        status =
            item.status,

        watchedEpisodesCount =
            item.watchedEpisodesCount,

        totalEpisodesCount =
            item.totalEpisodesCount,

        notAiredEpisodesCount =
            item.notAiredEpisodesCount,

        nextToWatch =
            item.nextToWatch,

        lastWatched =
            item.lastWatched
    )

/**
 * The Upcoming rail's candidates: every show the account is caught up on.
 * Continue Watching has nothing to resume for these, so this rail is the only
 * place their next episode can surface - a returning show's new season and the
 * next episode of one still airing alike.
 *
 * (The name kept from when this was gated on the tracker's own unaired tally;
 * whether a show really has something coming is TMDB's answer, not the
 * tally's - see [ShowCompletionRules.isCaughtUpUpcomingCandidate].)
 *
 * Returned in the same wire shape the Continue Watching feed uses, so the
 * rail enriches them through the exact path it already has (TMDB detail,
 * artwork, next-episode-to-air) instead of a second one. These cards are
 * Upcoming-only: a caught-up show is never a Continue Watching card.
 *
 * Costs no request of its own - the all-shows library is the blob the
 * watched-state resolution already reads, cached for 15 minutes in memory
 * and half a day on disk.
 *
 * One exception, and it is the fix for the reported miss: a blob that predates
 * this device's last watched write (or was minted too soon after it to have
 * picked the write up) is refreshed instead of served, because a pre-finish
 * tally filters a caught-up show out of the rail entirely. See
 * [isShowLibraryBlobTrustworthy].
 */
suspend fun SimklRepository.getCaughtUpUnreleasedShowsImpl():
    List<SimklContinueWatchingItem> {

    if (
        clientId.isBlank()
    ) {
        return emptyList()
    }

    val accessToken =
        runCatching {
            trackedAccessToken()
        }.getOrNull()
            ?.takeIf {
                it.isNotBlank()
            }
            ?: return emptyList()

    /*
     * F1: never decide "caught up" from a blob older than the last watched
     * write.
     *
     * A caught-up show with no local history row reaches Upcoming through this
     * leg alone, and this leg's only input is the cached all-shows library. When
     * that blob predates the viewer's last finish it still carries the pre-finish
     * tally - MobLand finished its last aired episode, the blob still said 17 of
     * 18 aired watched, and the show was filtered out of the rail with no log
     * line to say so. The write path drops the blob on a successful push, but a
     * finish with no push (offline, a failed push, a local-only mark) drops
     * nothing, and a fetch that raced Simkl's own apply is newer than the write
     * while still carrying the old counts.
     *
     * So the guard is read time, not write time: if what the read WOULD serve
     * cannot be trusted ([isShowLibraryBlobTrustworthy]), refresh it now - after
     * the write has had time to land on Simkl's side - and only then filter. A
     * blob that is already newer than the last write is served from cache,
     * untouched: the TTLs and the "no fetch on an idle Home load" rule are
     * unchanged (F1c).
     */
    val blobBefore =
        showLibraryStamp(
            accessToken
        )

    val lastWriteAt =
        lastWatchedWriteAt()

    val refreshed =
        !isShowLibraryBlobTrustworthy(
            blobUpdatedAt = blobBefore.updatedAt,
            lastWatchedWriteAt = lastWriteAt
        )

    val body =
        runCatchingCancellable {
            getAllShowItemsCached(
                accessToken =
                    accessToken,

                forceRefresh =
                    refreshed
            )
        }.getOrNull()
            ?: return emptyList()

    val caughtUp = body.shows
        .asSequence()
        .filter { item ->

            val show =
                item.show
                    ?: return@filter false

            // An id the rail can navigate and ask TMDB about.
            val hasId =
                !show.ids
                    ?.imdb
                    .isNullOrBlank() ||
                    (show.ids?.tmdb ?: 0) > 0

            hasId &&
                ShowCompletionRules.isCaughtUpUpcomingCandidate(
                    status =
                        item.status,

                    watchedEpisodesCount =
                        item.watchedEpisodesCount,

                    totalEpisodesCount =
                        item.totalEpisodesCount,

                    notAiredEpisodesCount =
                        item.notAiredEpisodesCount
                )
        }
        // The rail looks only a capped number of candidates up on TMDB, so
        // this order decides which shows can reach it at all: whatever the
        // tracker already knows has something coming first, then the most
        // recently watched. It must never be the tracker's library order -
        // that is what buried a profile's airing shows behind older finished
        // ones in a big library.
        .sortedWith(
            compareByDescending<SimklWatchingShowDetailedItem> { item ->
                (item.notAiredEpisodesCount ?: 0) > 0
            }.thenByDescending { item ->
                // Simkl timestamps are ISO-8601, so lexical order is
                // chronological order.
                item.lastWatchedAt ?: ""
            }
        )
        .mapNotNull { item ->

            val show =
                item.show
                    ?: return@mapNotNull null

            val imdbId =
                show.ids
                    ?.imdb
                    ?.takeIf {
                        it.isNotBlank()
                    }

            SimklContinueWatchingItem(
                id =
                    "caught-up-" +
                        (
                            show.ids
                                ?.simkl
                                ?.toString()
                                ?: imdbId
                                ?: show.ids
                                    ?.tmdb
                                    ?.toString()
                                ?: return@mapNotNull null
                            ),

                imdbId =
                    imdbId,

                tmdbId =
                    show.ids
                        ?.tmdb,

                simklId =
                    show.ids
                        ?.simkl,

                title =
                    show.title
                        ?: "Untitled show",

                year =
                    show.year,

                // No poster here on purpose: the rail's builder replaces
                // this from the TMDB detail it has to fetch anyway (the
                // next-episode-to-air that decides whether the show even
                // belongs on the rail), so a Simkl poster path would only be
                // a second source of the same artwork.
                posterUrl =
                    null,

                lastWatchedAt =
                    item.lastWatchedAt,

                // No paused session behind these: the rail only needs the
                // show, its next episode comes from TMDB.
                progress =
                    null,

                upNextText =
                    null,

                mediaType =
                    "series",

                source =
                    "watching",

                season =
                    null,

                episode =
                    null,

                watchedEpisodes =
                    item.watchedEpisodesCount,

                totalEpisodes =
                    item.totalEpisodesCount,

                notAiredEpisodes =
                    item.notAiredEpisodesCount
            )
        }
        .toList()

    /*
     * F2: what this leg decided, and on what evidence.
     *
     * The reported miss cost a logcat dump and a tree walk to prove: the show
     * never reached the build, and nothing here said why. One line per load,
     * next to the local leg's own - the blob's age, whether the load served the
     * cache or forced the refresh above, and the parent ids that survived the
     * filter.
     */
    if (
        UPCOMING_DIAGNOSTICS
    ) {
        val now =
            System.currentTimeMillis()

        val blobLine =
            "caught-up blob source=" +
                blobBefore.source + " ageMs=" +
                (blobBefore.updatedAt?.let { now - it } ?: -1L) +
                " lastWriteAgeMs=" +
                (lastWriteAt.takeIf { it > 0L }?.let { now - it } ?: -1L) +
                " refreshed=" + refreshed +
                " candidates=" + caughtUp.size + " " +
                caughtUp.joinToString {
                    "'${it.imdbId ?: it.tmdbId ?: it.simklId ?: "?"}'"
                }

        Log.d("UPCOMING_DIAG", blobLine)
        UpcomingDiagTrace.note(blobLine)
    }

    return caughtUp
}

internal fun SimklRepository.isShowFullyWatched(
    item: SimklWatchingShowDetailedItem
): Boolean =
    ShowCompletionRules.isFullyWatched(
        status =
            item.status,

        watchedEpisodesCount =
            item.watchedEpisodesCount,

        totalEpisodesCount =
            item.totalEpisodesCount,

        nextToWatch =
            item.nextToWatch
    )

/**
 * The disk-cache key a Simkl blob lives under, kept out of [SimklRepository]
 * so the rule can be unit-tested without an Android context.
 *
 * Simkl auth is per-PROFILE while the disk cache table is shared, so a key has
 * to name BOTH the profile that owns the slot and the Simkl account the blob
 * was fetched with. The profile half alone is not enough: a fetch that STARTED
 * under the profile the user just left resolves its access token BEFORE the
 * switch but reads the active profile AFTER it, so it wrote the outgoing
 * profile's library into the incoming profile's slot for up to 12h - and that
 * library is what the Upcoming rail's caught-up cards are built from, so the
 * symptom was the previous profile's Upcoming coming back on the new one,
 * cleared by a force-close (memory) but not always (the poisoned disk blob).
 *
 * The token half is a hash rather than the token itself because these keys
 * are plain text in the cache table: the blob is worthless without a valid
 * token, so there is no reason to leave a working credential sitting in it.
 * Two profiles deliberately sharing one Simkl account still resolve to the
 * same blob, which is correct - it is the same library.
 */
internal object SimklCacheKeys {

    /** How many bytes of the digest the key carries: 12 hex chars. */
    private const val DISCRIMINATOR_BYTES =
        6

    /**
     * The account half of a key: a stable, fixed-width hash of the access
     * token. Stability matters as much as uniqueness - a value that changed
     * between runs would miss the blob the previous run wrote and re-fetch
     * the whole library on every launch.
     */
    fun discriminator(accessToken: String): String =
        runCatching {
            java.security.MessageDigest
                .getInstance("SHA-256")
                .digest(
                    accessToken.toByteArray()
                )
                .take(DISCRIMINATOR_BYTES)
                .joinToString("") { byte -> "%02x".format(byte) }
        }.getOrElse {
            // A JVM without SHA-256 is not a real one; degrade to a stable
            // per-token value rather than throwing out of a cache lookup.
            accessToken.hashCode().toString(16)
        }

    /**
     * [profileScopedBase] as resolved by the active profile, stamped with the
     * Simkl account the blob belongs to.
     */
    fun scoped(profileScopedBase: String, accessToken: String): String =
        profileScopedBase + '#' + discriminator(accessToken)

    /**
     * Whether a Continue Watching fetch that STARTED under the given identity
     * may still publish its result.
     *
     * A fetch reads the feed, awaits the network, and only then writes it into
     * the shared memory slot and the disk blob. In between, the feed can be
     * invalidated - the player's completion push does exactly that on every
     * finished episode. Writing then would stamp the PRE-completion list with a
     * fresh timestamp and serve it for the whole Continue Watching TTL, which is
     * what kept a finished show on the rail for three minutes after the viewer
     * went home: the resume refresh issued before the push landed re-cached the
     * list the push had just invalidated, and the next read (the one the
     * completion itself asked for) hit that fresh copy and skipped the network.
     *
     * The fetch may publish only when neither identity it started under has
     * moved. The owner is the active profile - publishing under the wrong one
     * leaks another profile's rail. The
     * epoch is bumped by every clear of the feed, so a fetch whose result was
     * made stale by an invalidation is refused however fast it returns.
     */
    fun mayPublishContinueWatchingFetch(
        fetchedOwner: String,
        currentOwner: String,
        fetchedEpoch: Long,
        currentEpoch: Long
    ): Boolean =
        fetchedOwner == currentOwner &&
            fetchedEpoch == currentEpoch

    private const val BLOB_PREFIX = "simkl-blob-1|"

    /**
     * B3: a profile-keyed Simkl blob carries the fingerprint of the token that
     * fetched it. The profile key alone cannot tell two Simkl accounts apart, and
     * a token rotation/reconnect must not serve the old account's payload.
     */
    fun encodeTokenBlob(accessToken: String, payloadJson: String): String =
        BLOB_PREFIX + discriminator(accessToken) + "|" + payloadJson

    /** Returns the payload only when the stored fingerprint matches [accessToken]. */
    fun decodeTokenBlob(accessToken: String, stored: String): String? {
        if (!stored.startsWith(BLOB_PREFIX)) return null
        val rest = stored.removePrefix(BLOB_PREFIX)
        val separator = rest.indexOf('|')
        if (separator <= 0) return null
        val storedFingerprint = rest.substring(0, separator)
        if (storedFingerprint != discriminator(accessToken)) return null
        return rest.substring(separator + 1)
    }
}
