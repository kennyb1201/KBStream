package com.kennyb1201.kbstream.data.bingecat

/**
 * The watched-history walk's paging policy (spec 2026-11-30, F1-F3).
 *
 * The walk used to be a loop inside
 * [BingeCatRepository.watchedHistorySnapshot]: one page fetch per iteration,
 * and a page that did not answer abandoned the whole walk. The pages that had
 * already landed were thrown away and nothing was stored, so on a 429-prone
 * account every caller past the failure backoff paid the first pages again and
 * died on the same rate limit. The 07:24 field paste measured it: ten walks and
 * 297 pages in 39 minutes with `historyCached=0`, and a snapshot 39 minutes
 * stale.
 *
 * Two rules fix that, in this order:
 *
 * - [walk] retries a failed page (two retries, 1s then 2s) so a network flake
 *   on page 2 of 30 no longer voids 29 landed pages (F1);
 * - when the walk still cannot finish, its place is kept in memory - the items
 *   it landed, the cursor of the page that did not answer, the page count, and
 *   the guards (mapping, profile, token) plus the time its first page landed.
 *   The next attempt for the same guards starts there instead of at page 0
 *   (F2).
 *
 * The partial is NEVER served as the timeline: a call during the backoff still
 * gets the last COMPLETE walk or null (m24). It is only a starting point for
 * the next attempt.
 *
 * Since 2026-12-10 (F5) that place is also on DISK, with the pages it holds: a
 * process that dies between two attempts - the field case on a TV box - used to
 * come back at page zero and buy the same forty-nine pages into the same 429.
 * The place is still a starting point only, and it is dropped the moment its own
 * cursor stops answering, so a stale record cannot pin the walk.
 *
 * The loop lives here rather than in the repository so it can be driven by a
 * JVM test: everything Android-shaped is a lambda ([fetchPage], [isParked],
 * [delayFor]), and the leg counters it spends are the same
 * [BingeCatLegMeter] lines the diagnostics paste reads.
 */
internal class BingeCatHistoryWalk(
    /** The ceiling on a logical walk, across its attempts ([BingeCatRepository] passes its own). */
    private val maxPages: Int,
    /**
     * The delay before each retry of a page that did not answer. The list's
     * size is the number of retries allowed: two, 1s then 2s, so a walk a
     * caller is waiting on gains at most three seconds from a flake.
     */
    private val retryDelaysMs: List<Long> = DEFAULT_RETRY_DELAYS_MS
) {

    /**
     * Where an interrupted walk stopped (F2).
     *
     * Held in memory only: a process restart drops it and the next process
     * starts from page 0. Cold start already pays a walk, and persisting up to
     * ~5,000 items on every failed attempt would be a large write for a rare
     * case. The pages that DID land are still written to disk in a small
     * prefix record (see `BingeCatRepository.persistWatchedPrefix`), so the
     * thing a cold start pays is the pages it never landed, not all of them.
     */
    internal data class Resume(
        /**
         * The rows landed so far, in page order.
         *
         * A place restored from DISK carries the folded shows re-expanded into
         * rows ([bingeCatHistoryItems]) rather than the page rows the feed sent:
         * the prefix record is the only thing that survives a process, and a fold
         * of those rows produces the same picture back. Both shapes are mixed in
         * one list, which is safe because the only reader of [items] folds them
         * ([bingeCatWatchedSnapshot]) and never reads a row's own fields.
         */
        val items: List<BingeCatHistoryItem>,
        /**
         * The page to request next: the one that did not answer, or (on a
         * stalled cursor) the page whose cursor did not move.
         */
        val cursor: String?,
        /** Pages this logical walk has landed, across its attempts. */
        val pagesFetched: Int,
        /**
         * When the walk's FIRST page landed. Not a resume limit any more (see
         * [walk]): the place is finished whenever the guards match. Serving it
         * still runs from this stamp, because that IS the age of its newest row.
         */
        val firstLandedAtMs: Long,
        val mappedId: Long,
        val profileId: String?,
        val tokenFingerprint: String?
    ) {
        /** Whether this partial belongs to the walk [walk] is about to run. */
        fun matches(mapped: Long, profile: String?, token: String?): Boolean =
            mappedId == mapped && profileId == profile && tokenFingerprint == token
    }

    internal sealed interface Outcome {
        /** The API said there is no next page: [items] is the whole timeline. */
        data class Complete(val items: List<BingeCatHistoryItem>) : Outcome

        /** A page did not answer, after the retries or because the read park is armed. */
        data object Failed : Outcome

        /** Every page answered, but the walk could not reach its end (stall or ceiling). */
        data object Truncated : Outcome
    }

    /** The partial walk the next attempt may resume from; null when there is none. */
    @Volatile
    internal var resume: Resume? = null
        private set

    /**
     * Pages the last run landed, across its attempts (2026-12-08, F2). Read by
     * the walk's outcome line, which is what makes `historyCached=0`
     * attributable: three walks dying at page 35 and one walk of 105 pages are
     * the same leg counters and different facts.
     */
    @Volatile
    internal var lastRunPages: Int = 0
        private set

    /** Whether the last run started from a held place rather than at page 0. */
    @Volatile
    internal var lastRunResumed: Boolean = false
        private set

    /** Drops the partial walk - a landed local write, or a session/profile change. */
    fun forget() {
        resume = null
    }

    /**
     * Hands this walk a place kept by an earlier process (2026-12-10, F5).
     *
     * The place used to live only in memory, so a device that restarted paid the
     * first pages again on every launch: `pages=49 outcome=failed resumed=0` on
     * an account whose walk cannot reach its end inside one budget window. The
     * guards travel with the place it is given here - [BingeCatRepository] only
     * seeds one whose mapping, profile and token are this caller's - and [walk]
     * drops it anyway the moment the first resumed page stops answering.
     */
    fun seed(place: Resume?) {
        resume = place
    }

    /**
     * Walks the profile's watched timeline, resuming this walk's own partial
     * whenever its guards match.
     *
     * NO AGE LIMIT ON RESUMING (2026-12-10, F4). The place used to live in the
     * same window as the data it holds, which is right for SERVING it and wrong
     * for FINISHING it: a walk on a rate-limited account takes tens of minutes
     * and dies at page 42 of 50, so its own first page is already older than the
     * window by the time the park lapses - and the next attempt started at page
     * zero, bought the same 42 pages again and died on the same 429. That is the
     * `pages=42 outcome=failed resumed=0` in the 2026-12-10 paste, on a build
     * whose resume had just been repaired for exactly this report.
     *
     * Continuing is always cheaper than starting over: the place is in memory, so
     * it cannot outlive the process, and it is fenced by mapping, profile and
     * token. What it must not do is ANSWER an old read - that stays bounded by the
     * serving windows ([BingeCatRepository.watchedHistoryPartial] and the
     * timeline), which is the rule m24 is about.
     *
     * The leg counters are recorded here rather than by the caller: they are
     * the measurement this fix is judged by, so a page is counted once, when it
     * answers - never per attempt and never per retry.
     */
    suspend fun walk(
        mappedId: Long,
        profileId: String?,
        tokenFingerprint: String?,
        nowMs: Long,
        /** F5 (smoothness round 2): stop when reaching entries already in this snapshot. */
        knownSnapshot: BingeCatWatchedSnapshot? = null,
        fetchPage: suspend (cursor: String?) -> BingeCatHistoryFeed?,
        isParked: () -> Boolean,
        delayFor: suspend (Long) -> Unit,
        /**
         * Stands the walk aside while the viewer is moving, at a page boundary
         * (2026-12-10, F3). Defaults to no wait so the pure tests drive the
         * policy with no clock at all.
         *
         * A page is a network read, a JSON parse of a hundred rows and a merge
         * into a snapshot of thousands - exactly the neighbour that makes a hero
         * switch or a step's frame wait, and the 2026-12-10 audit lists this walk
         * as one of the passes that must not compete with the viewer. The walk
         * already parks on a 429 ([BingeCatWalkGate]); this is the other reason
         * to wait, and unlike that one it costs the account nothing.
         *
         * Between pages, never inside one: a page that has started is finished,
         * so a held glide delays the NEXT page and never a half-read cursor.
         */
        standAside: suspend () -> Unit = {}
    ): Outcome {
        // Guards only, no clock (see the doc above): a place that belongs to this
        // account, mapping and profile is always worth finishing.
        val carried = resume?.takeIf { held ->
            held.matches(mappedId, profileId, tokenFingerprint)
        }
        // A partial that is somebody else's is not a place to start from: its
        // items would answer for another account.
        if (carried == null) resume = null
        lastRunPages = 0
        lastRunResumed = carried != null

        val items = carried?.items.orEmpty().toMutableList()
        var cursor = carried?.cursor
        var pages = carried?.pagesFetched ?: 0
        val firstLandedAt = carried?.firstLandedAtMs ?: nowMs
        var walked = false
        // m24: true until the API says there is no next page. A cursor that
        // stopped moving, or the ceiling, both leave the tail unread - and this
        // snapshot decides which cards show as watched.
        var truncated = true

        fun hold() {
            lastRunPages = pages
            // A walk that landed nothing has no place to keep: its next attempt
            // is a fresh start anyway, so the staleness clock does not begin.
            resume = if (pages == 0) {
                null
            } else {
                Resume(
                    items = items.toList(),
                    cursor = cursor,
                    pagesFetched = pages,
                    firstLandedAtMs = firstLandedAt,
                    mappedId = mappedId,
                    profileId = profileId,
                    tokenFingerprint = tokenFingerprint
                )
            }
        }

        // The first page of a run goes at once; every later one waits
        // [PAGE_PAUSE_MS]. A resumed run pays the pause too, because its first
        // page is still a request.
        var pagesThisRun = 0

        while (pages < maxPages) {
            if (pagesThisRun > 0) delayFor(PAGE_PAUSE_MS)
            pagesThisRun += 1
            // The viewer's frames outrank a history page (2026-12-10, F3).
            standAside()
            if (!walked) {
                // Counted once per attempt that reaches the network, not once
                // per retry, and not at all when a full resume hits the ceiling.
                BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_WALK)
                walked = true
            }
            val body = fetchWithRetry(cursor, fetchPage, isParked, delayFor)
            if (body == null) {
                // A place whose FIRST page does not answer is not a place any
                // more (2026-12-10, F5): a cursor the server has forgotten, or a
                // place restored from a record written days ago, would pin this
                // account's walk on the same page for ever. Dropped only when the
                // failure is not a park - a 429 is about the account's budget, not
                // about the cursor, and its pages are still worth finishing.
                val deadCursor = carried != null && pages == carried.pagesFetched && !isParked()
                // Not the walk: keep its place, and let the caller arm the
                // backoff so the next caller does not spend the same pages into
                // the same failure.
                hold()
                if (deadCursor) resume = null
                return Outcome.Failed
            }
            // Only a page that answered counts; a retried page counts once.
            BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_PAGES)
            items += body.items
            pages += 1

            // F5 (smoothness round 2): delta-walk from the head. Once a page
            // reaches entries the kept snapshot already holds, the rest of the
            // timeline is already known - merge the kept shows and stop.
            if (
                knownSnapshot != null &&
                body.items.any { item -> isKnownHistoryItem(item, knownSnapshot) }
            ) {
                items += bingeCatHistoryItems(knownSnapshot)
                truncated = false
                break
            }

            val next = body.nextCursor?.takeIf { it.isNotBlank() }
            if (next == null) {
                truncated = false
                break
            }
            // A cursor that does not move would spin the loop on the same page.
            // The landed pages are kept, and the next attempt re-requests this
            // cursor: if it moves then, the walk completes. Do not "fix" this
            // by looping - a server that repeats a cursor is not a page.
            if (next == cursor) {
                hold()
                return Outcome.Truncated
            }
            cursor = next
        }

        if (truncated) {
            // The page ceiling, or the stall above. m24: the same rule as the
            // other walks - a truncated history is not the history, so it is
            // refused rather than served as complete, and never cached.
            hold()
            return Outcome.Truncated
        }

        // Complete: the existing save path takes it, and this walk's place goes.
        resume = null
        lastRunPages = pages
        return Outcome.Complete(items)
    }

    /** Whether [item]'s show and episodes are already in [known]. */
    private fun isKnownHistoryItem(
        item: BingeCatHistoryItem,
        known: BingeCatWatchedSnapshot
    ): Boolean {
        if (item.type == "movie" || item.kind == "movie") return false
        val media = item.show ?: return false
        val parentId = bingeCatShowKey(media) ?: return false
        val episodes = item.episodes.mapNotNull { play ->
            val season = play.season
            val number = play.number
            if (season != null && season > 0 && number != null && number > 0) {
                season to number
            } else {
                null
            }
        }
        if (episodes.isEmpty()) return false
        val knownShow = known.shows.firstOrNull { show -> show.parentId == parentId } ?: return false
        return episodes.all { pair -> pair in knownShow.episodes }
    }

    /**
     * One page, retried twice on a failure the read park did not cause.
     *
     * A null with the park armed is a 429 the server already asked us to
     * honour: the attempt stops without spending the retry's request. A null
     * with the park at 0 is the transient case (network flake, timeout, 5xx,
     * no token) and is the only one the retry serves. The park is re-checked
     * after the wait, because another leg can arm it while this one sleeps.
     */
    private suspend fun fetchWithRetry(
        cursor: String?,
        fetchPage: suspend (String?) -> BingeCatHistoryFeed?,
        isParked: () -> Boolean,
        delayFor: suspend (Long) -> Unit
    ): BingeCatHistoryFeed? {
        var retry = 0
        while (true) {
            val body = fetchPage(cursor)
            if (body != null) return body
            if (isParked()) return null
            val waitMs = retryDelaysMs.getOrNull(retry) ?: return null
            retry += 1
            delayFor(waitMs)
            if (isParked()) return null
        }
    }

    private companion object {
        /** Two retries: 1s, then 2s (F1). */
        val DEFAULT_RETRY_DELAYS_MS = listOf(1_000L, 2_000L)

        /**
         * How long the walk waits between pages (2026-12-13, F4).
         *
         * The 17:28 paste is why: `bingecat walk: pages=55 outcome=failed
         * parked=1` with `last_error=429`, on an account whose history is
         * bigger than 55 pages. The walk asked for all 55 back to back - there
         * was no wait between pages, only a wait after one failed - and the
         * server refused the rest, so the walk never finished and BingeCat
         * answered nothing (`served=none`).
         *
         * A second and a half per page keeps the rate under a per-minute
         * ceiling: 55 pages become about 80 seconds of background work instead
         * of a few seconds that earn a refusal. It is the same kind of wait
         * [standAside] already makes, and it costs the account nothing - a
         * pause is not a request. The resume and the place on disk are
         * unchanged, so a run that is cut short still continues where it
         * stopped.
         */
        const val PAGE_PAUSE_MS = 1_500L
    }
}
