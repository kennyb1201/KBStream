package com.kennyb1201.kbstream.data.sports

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.settings.AppPreferences
import java.net.URLEncoder
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * TheSportsDB's free V1 API, read into the hub's own models (spec 2026-11-13).
 *
 * One rule, and the rest follows from it: **ESPN keeps live scores; TheSportsDB
 * adds the leagues ESPN lacks, their fixtures and tables, and badges where ESPN
 * has none.** There is no livescore leg here - the free key has no endpoint for
 * one, and the paid V2 path is explicitly out of scope - so nothing in this file
 * is ever polled on the hub's 30-second beat. Its work is a fixture list and a
 * table per league, cached until the viewer's next midnight and for six hours
 * respectively (see [theSportsDbNextDayStartMs] and [TABLE_TTL_MS]); a full
 * refresh is a handful of calls once, then quiet for hours.
 *
 * **The key.** The public test key `123` is the built-in default: TheSportsDB
 * publishes it in its own docs, it is shared by design, and it is not a secret, so
 * it ships as [THESPORTSDB_TEST_KEY]. A viewer who buys a dedicated key pastes it
 * in Settings (SYNCED_API_KEYS, per profile, encrypted - the Anime Skip client id
 * is the pattern), and [keyFor] prefers it. A paid key is never baked into the
 * build.
 *
 * **The rate limit** is 30 requests/minute on the shared key. A 429 is answered
 * with whatever is cached and no retry for at least a minute (the endpoint sends
 * `Retry-After`, and its own docs say wait another minute) - so a burst can cost
 * freshness, never a blank Hub. Failures never blank anything: the cached list is
 * returned even when stale, exactly as [EspnSportsRepository] does.
 *
 * **The endpoints this build actually uses**, checked against live answers on
 * 2026-11-14 rather than assumed from the docs: `eventsnextleague` (fixtures) and
 * `eventsround` (the whole matchday the next fixture names), `lookuptable` (the
 * table), `searchteams` (a badge by team name). Two V1 endpoints the spec listed
 * are deliberately NOT called: `eventslast` answers an empty string on the free
 * key (verified), and `lookup_all_teams` ignored its id and returned the same
 * English League 1 clubs for two different leagues - so results stay ESPN's and a
 * missing badge is looked up one team at a time.
 */
class TheSportsDbClient(
    private val client: OkHttpClient = defaultClient(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {

    private data class Cached<T>(val expiresAtMs: Long, val value: T)

    /**
     * One cache per endpoint family, keyed by `<key>:<league id>` - the key is
     * part of the identity because a personal key and the test key must never
     * answer for each other. [_activeKey] flushes everything when the key in the
     * pref store changes, which is what a paste in Settings does mid-session.
     */
    private val fixtures =
        java.util.concurrent.ConcurrentHashMap<String, Cached<List<SportsGame>>>()
    private val tables =
        java.util.concurrent.ConcurrentHashMap<String, Cached<List<StandingGroup>>>()
    private val badges =
        java.util.concurrent.ConcurrentHashMap<String, Cached<String?>>()
    private val failed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val tableFailed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var activeKey: String? = null

    /**
     * Wall-clock millis before which no request is sent at all: set by a 429 to
     * the endpoint's own `Retry-After` (a minute when it sends none). Reads
     * inside the window answer their cache and never the network.
     */
    private var blockedUntilMs = 0L

    /** When the last 429 was seen, for the hub's diagnostics only. */
    var lastRateLimitedAtMs: Long = 0L
        private set

    /** Whether the last fixtures attempt for [leagueId] failed. */
    fun lastFetchFailed(leagueId: String): Boolean = leagueId in failed

    /** Whether the last table attempt for [leagueId] failed. */
    fun lastStandingsFetchFailed(leagueId: String): Boolean = leagueId in tableFailed

    /** True while a 429 cool-down holds requests back. */
    fun isRateLimited(nowMs: Long = clock()): Boolean = nowMs < blockedUntilMs

    /**
     * The league's fixtures, earliest first: the thin slice `eventsnextleague`
     * answers, widened to the whole matchday through `eventsround` when the
     * payload names a round (the free key's next-fixtures answer is often a single
     * event, and one card is not a fixtures tab).
     *
     * Cached until the viewer's next local midnight - EXCEPT while the list has
     * something happening in it (spec audit 2026-11-18, Sports M4). A fixed
     * midnight expiry meant a TSDB game in progress was frozen at the first read
     * of the day: the hub's 30s live poll re-read this cache, got the same list,
     * and the score never moved while the tick stayed armed all day. A live
     * fixture now earns the poll's own cadence, one about to kick off a minute,
     * and everything else keeps the midnight rollover that makes "tomorrow"
     * appear without polling.
     */
    suspend fun fixtures(key: String, leagueId: String, force: Boolean = false): List<SportsGame> {
        syncKey(key)
        val cacheKey = "$key:$leagueId"
        val cached = fixtures[cacheKey]
        val now = clock()
        val pastStart = cached?.value?.any { game ->
            game.state == GameState.UPCOMING && game.dateMs > 0L && game.dateMs <= now
        } == true
        if (!force && cached != null && now < cached.expiresAtMs && !pastStart) return cached.value
        if (now < blockedUntilMs) {
            failed += leagueId
            return cached?.value.orEmpty()
        }

        val nextBody = httpGet(key, "eventsnextleague.php?id=$leagueId", "fixtures $leagueId")
        // The STRICT parse: a body that is not an events document takes the
        // failure path below instead of being cached as an empty slate for a day.
        val next = nextBody?.let { body -> strictEvents(body, "tsdb:$leagueId") }
        if (next == null) {
            failed += leagueId
            return cached?.value.orEmpty()
        }
        val round = nextBody.let { body -> body?.let(::theSportsDbRound) }
        var roundEventCount = 0
        val roundBody = if (round == null) {
            null
        } else {
            httpGet(
                key,
                "eventsround.php?id=$leagueId&r=${round.round}&s=${round.season}",
                "round $leagueId ${round.round}"
            )
        }
        val roundGames = roundBody?.let { body -> strictEvents(body, "tsdb:$leagueId") }.orEmpty()
        roundEventCount = roundBody?.let(::theSportsDbEventsCount) ?: 0
        val roundFailed = round != null && roundBody == null
        val merged = (next + roundGames).distinctBy { it.id }.sortedBy { it.dateMs }
        // An events array whose rows ALL fail to parse is a FAILURE, not an empty
        // matchday (2026-12-01, audit finding 3). Before this guard the body was
        // cached as an empty slate with the midnight TTL, the failure flag was
        // CLEARED, and the tab said "No games today" for the rest of the day - the
        // hub's empty-vs-failed split reads both of those (`fixtures.isEmpty() &&
        // lastFetchFailed(...)`). The ESPN side has had the same guard since its
        // own A1 report (`parseScoreboardOrNull`).
        //
        // Judged on the MERGED list, not inside [strictEvents], for two reasons:
        // the round follow-up is a real rescue (a next-body whose events all lack
        // kickoffs still names a round whose answer parses fine), and a round read
        // that loses SOME rows is not a failure - only an answer that produced no
        // game at all, from a feed that sent events, is.
        val nextEventCount = nextBody?.let(::theSportsDbEventsCount) ?: 0
        if (merged.isEmpty() && (nextEventCount > 0 || roundEventCount > 0)) {
            failed += leagueId
            return cached?.value.orEmpty()
        }
        if (roundFailed) failed += leagueId else failed -= leagueId
        val ttl = if (roundFailed) {
            FIXTURES_KICKOFF_TTL_MS
        } else {
            fixturesTtlMs(merged, now, theSportsDbNextDayStartMs(now, zone()))
        }
        fixtures[cacheKey] = Cached(
            expiresAtMs = now + ttl,
            value = merged
        )
        return merged
    }

    /**
     * How long a fixtures list may be trusted: [FIXTURES_LIVE_TTL_MS] while a
     * game is being played, a minute for one inside the kickoff window, and
     * otherwise the viewer's next local midnight (never below the live cadence,
     * so a read a second before midnight cannot pin the list for a second).
     */
    private fun fixturesTtlMs(games: List<SportsGame>, nowMs: Long, dayEndMs: Long): Long = when {
        games.any { it.state == GameState.LIVE } -> FIXTURES_LIVE_TTL_MS
        games.any {
            it.state == GameState.UPCOMING &&
                it.dateMs > 0L &&
                (it.dateMs <= nowMs || it.dateMs <= nowMs + FIXTURES_KICKOFF_WINDOW_MS)
        } -> FIXTURES_KICKOFF_TTL_MS
        else -> (dayEndMs - nowMs).coerceAtLeast(FIXTURES_LIVE_TTL_MS)
    }

    /**
     * The league's table, cached for six hours (`STANDINGS_TTL_MS` in the ESPN
     * repository - a table moves at most once a day).
     *
     * Empty when the league has no table: `lookuptable` answers `{"table":""}` and
     * [theSportsDbTable] answers nothing, which the hub draws as no table rather
     * than an empty one that reads as last place (spec F4). The free key caps the
     * table at its top five rows; the client returns what the endpoint sends
     * rather than inventing the rest.
     */
    suspend fun standings(
        key: String,
        league: SportsLeague,
        force: Boolean = false,
    ): List<StandingGroup> {
        syncKey(key)
        val leagueId = league.theSportsDbId ?: return emptyList()
        val cacheKey = "$key:$leagueId"
        val cached = tables[cacheKey]
        val now = clock()
        if (!force && cached != null && now < cached.expiresAtMs) return cached.value
        if (now < blockedUntilMs) {
            tableFailed += leagueId
            return cached?.value.orEmpty()
        }

        val body = httpGet(key, "lookuptable.php?l=$leagueId", "table $leagueId")
        // The raw row count, read before the parse: a table whose rows all lack a
        // team name parses to an empty table, and that must not be cached as "this
        // league has no table" for six hours (2026-12-01, audit finding 3). The
        // standings twin of the fixtures guard in [fixtures].
        val tableRows = body?.let(::theSportsDbTableRowCount) ?: 0
        val parsedBody = body?.let { payload ->
            val hasTable = runCatching { JSONObject(payload).has("table") }.getOrNull()
            if (hasTable == true) {
                theSportsDbTable(payload, league.label, league.path)
            } else {
                null
            }
        }
        if (parsedBody == null) {
            tableFailed += leagueId
            return cached?.value.orEmpty()
        }
        if (parsedBody.isEmpty() && tableRows > 0) {
            // Rows were sent and none could be read: the table is broken, not
            // absent. Same failure path as a body that is not a table document,
            // so the hub shows its error state over the last good table instead
            // of a table that vanished.
            tableFailed += leagueId
            return cached?.value.orEmpty()
        }
        tableFailed -= leagueId
        tables[cacheKey] = Cached(now + TABLE_TTL_MS, parsedBody)
        return parsedBody
    }

    /**
     * One TSDB team's next fixtures, on the team endpoint rather than an ESPN
     * team path. Results may be cached with the fixtures cache.
     */
    suspend fun teamSchedule(key: String, teamId: String): List<SportsGame> {
        syncKey(key)
        val team = teamId.trim()
        if (team.isEmpty()) return emptyList()
        val cacheKey = "team:$key:$team"
        val cached = fixtures[cacheKey]
        val now = clock()
        if (cached != null && now < cached.expiresAtMs) return cached.value
        if (now < blockedUntilMs) {
            failed += cacheKey
            return cached?.value.orEmpty()
        }
        val body = httpGet(key, "eventsnext.php?id=" + URLEncoder.encode(team, "UTF-8"), "team $team")
        val games = body?.let { payload -> strictEvents(payload, "tsdb:team:$team") }
        if (games == null) {
            failed += cacheKey
            return cached?.value.orEmpty()
        }
        failed -= cacheKey
        fixtures[cacheKey] = Cached(
            expiresAtMs = now + fixturesTtlMs(games, now, theSportsDbNextDayStartMs(now, zone())),
            value = games
        )
        return games
    }

    fun lastTeamScheduleFailed(teamId: String, key: String): Boolean =
        "team:$key:${teamId.trim()}" in failed

    /**
     * [games] with TheSportsDB's badge filled in where the feed carried none
     * (spec F3).
     *
     * Only sides with no logo are looked up - ESPN's own crest always wins, so a
     * team that already has one cannot flicker between sources - and only one
     * team name costs one call, cached for the day. When nothing is missing this
     * makes no request at all, which is the common case: the fixture payload
     * already carries the two badges, and an image URL costs no API call.
     */
    /**
     * Batch C1: cache-only badge fill for the scoreboard path.
     *
     * Runs no network and never waits on the TSDB 429 cool-down: the fetch
     * path only applies badges already cached today, so badge lookup can never
     * gate building or matching the slate.
     */
    fun cachedBadges(key: String, games: List<SportsGame>): List<SportsGame> {
        if (games.isEmpty()) return games
        syncKey(key)
        val found = HashMap<String, String>()
        games.forEach { game ->
            listOf(game.away, game.home).forEach { side ->
                if (side.logoUrl.isNullOrBlank()) {
                    val badgeKey = theSportsDbBadgeKey(side.displayName)
                    val cached = badges[badgeCacheKey(key, badgeKey)]
                    if (cached != null && clock() < cached.expiresAtMs) {
                        cached.value?.let { found[badgeKey] = it }
                    }
                }
            }
        }
        if (found.isEmpty()) return games
        return theSportsDbFillBadges(games, found)
    }

    /**
     * Batch C1: async badge fill, off the match path.
     *
     * Answers cache-only immediately while a 429 cool-down holds the shared key,
     * so a rate-limited TSDB never turns into a match stall. Bounded per round
     * so the shared 30/min budget is not burst.
     */
    suspend fun refreshBadges(key: String, games: List<SportsGame>): List<SportsGame> {
        if (games.isEmpty()) return games
        syncKey(key)
        if (clock() < blockedUntilMs) return cachedBadges(key, games)
        val missing = ArrayList<String>()
        val found = HashMap<String, String>()
        games.forEach { game ->
            listOf(game.away, game.home).forEach { side ->
                if (side.logoUrl.isNullOrBlank()) {
                    val badgeKey = theSportsDbBadgeKey(side.displayName)
                    val cacheKey = badgeCacheKey(key, badgeKey)
                    val cached = badges[cacheKey]
                    if (cached != null && clock() < cached.expiresAtMs) {
                        cached.value?.let { found[badgeKey] = it }
                    } else if (!badges.containsKey(cacheKey)) {
                        missing += badgeKey
                    }
                }
            }
        }
        if (missing.isEmpty()) {
            return if (found.isEmpty()) games else theSportsDbFillBadges(games, found)
        }

        // Batch E7: bounded per round so badge fill cannot burst the shared
        // 30/min TSDB budget or stall sections; the rest fill on later calls.
        missing.distinct().take(MAX_BADGE_LOOKUPS_PER_ROUND).forEach { badgeKey ->
            val cacheKey = badgeCacheKey(key, badgeKey)
            if (clock() < blockedUntilMs) return@forEach
            val body = httpGet(
                key,
                "searchteams.php?t=" + URLEncoder.encode(badgeKey, "UTF-8"),
                "badge $badgeKey",
                quiet = true
            )
            val badge = body?.let(::theSportsDbTeamBadge)
            // A miss is cached too: a team TheSportsDB cannot name must not cost
            // a request on every beat.
            val now = clock()
            badges[cacheKey] = Cached(
                expiresAtMs = theSportsDbNextDayStartMs(now, zone()),
                value = badge
            )
            badge?.let { found[badgeKey] = it }
        }
        return theSportsDbFillBadges(games, found)
    }

    /** Kept for callers/tests: the same async fill. */
    suspend fun withBadges(key: String, games: List<SportsGame>): List<SportsGame> =
        refreshBadges(key, games)

    /** The cache identity of one badge lookup; the name is already normalised. */
    private fun badgeCacheKey(key: String, badgeKey: String) = "$key:badge:$badgeKey"

    /**
     * Drops every cache entry when the key changes.
     *
     * A paste in Settings has to take effect immediately: the test key's cached
     * fixture list must not answer for the viewer's own key (different limits,
     * different freshness). Cheap because it only runs when the key actually
     * changed.
     */
    private fun syncKey(key: String) {
        if (activeKey == key) return
        synchronized(this) {
            if (activeKey == key) return
            activeKey = key
            fixtures.clear()
            tables.clear()
            badges.clear()
            failed.clear()
            tableFailed.clear()
        }
    }

    /**
     * One V1 request, or null on any failure.
     *
     * A 429 is the one status handled by name: it arms [blockedUntilMs] from the
     * response's own `Retry-After` (never less than a minute), so the next call
     * inside the window does not spend the shared key's budget on a request that
     * is already known to be refused.
     */
    private suspend fun httpGet(
        key: String,
        path: String,
        what: String,
        quiet: Boolean = false
    ): String? {
        if (clock() < blockedUntilMs) return null
        val url = THESPORTSDB_BASE + key + "/" + path
        return try {
            suspendCancellableCoroutine { cont ->
                val request = Request.Builder().url(url).get().build()
                val call = client.newCall(request)
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : okhttp3.Callback {
                    override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                        if (!quiet) Log.w(TAG, "$what failed: ${e.message}")
                        if (cont.isActive) cont.resume(null)
                    }

                    override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                        response.use {
                            val result = when {
                                response.code == 429 -> {
                                    val retryAfterMs = response.header("Retry-After")
                                        ?.trim()
                                        ?.toLongOrNull()
                                        ?.times(1_000L)
                                        ?: RETRY_AFTER_MS
                                    lastRateLimitedAtMs = clock()
                                    blockedUntilMs = clock() +
                                        retryAfterMs.coerceAtLeast(RETRY_AFTER_MS)
                                    if (!quiet) {
                                        Log.w(TAG, "$what -> HTTP 429, backing off ${retryAfterMs}ms")
                                    }
                                    null
                                }
                                !response.isSuccessful -> {
                                    if (!quiet) Log.w(TAG, "$what -> HTTP ${response.code}")
                                    null
                                }
                                else -> response.body.string()
                            }
                            if (cont.isActive) cont.resume(result)
                        }
                    }
                })
            }
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            if (!quiet) Log.w(TAG, "$what failed: ${error.message}")
            null
        }
    }

    companion object {
        private const val TAG = "THESPORTSDB"

        /** A table moves at most daily; held for a quarter of a day, like ESPN's. */
        internal const val TABLE_TTL_MS = 6L * 60L * 60_000L

        /** The wait after a 429 when the endpoint sends no `Retry-After`. */
        internal const val RETRY_AFTER_MS = 60L * 1_000L

        /** Batch E7: maximum badge lookups one fill call may spend. */
        internal const val MAX_BADGE_LOOKUPS_PER_ROUND = 6

        /**
         * How long a fixture list holding a LIVE game is trusted: the hub's own
         * 30s live tick (Sports M4). Without it the list was frozen at the first
         * read of the day and the poll re-read the same cache.
         */
        internal const val FIXTURES_LIVE_TTL_MS = 30L * 1_000L

        /** A fixture this close to kickoff gets the short TTL too. */
        internal const val FIXTURES_KICKOFF_WINDOW_MS = 15L * 60_000L

        /** ...at a minute, which is the kickoff-grace scale the reminders use. */
        internal const val FIXTURES_KICKOFF_TTL_MS = 60L * 1_000L

        /**
         * The key every request uses: the viewer's own when they pasted one, the
         * published test key otherwise. Read per call rather than at
         * construction, so a paste in Settings takes effect on the next refresh.
         */
        fun keyFor(context: Context): String =
            AppPreferences.getTheSportsDbKey(context).ifBlank { THESPORTSDB_TEST_KEY }

        private fun defaultClient(): OkHttpClient = BaseHttpClient.derived {
            connectTimeout(15L, TimeUnit.SECONDS)
            readTimeout(15L, TimeUnit.SECONDS)
        }

        @Volatile
        private var sharedInstance: TheSportsDbClient? = null

        /**
         * The one client the app shares: the cache IS the client, and the hub is
         * opened and closed many times a session - a second instance would refetch
         * the same fixture list on every entry.
         */
        fun shared(): TheSportsDbClient =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: TheSportsDbClient().also { sharedInstance = it }
            }
    }
}

/**
 * The events a V1 body carries, or null when the body is not an events document
 * at all (an error page, a truncated answer).
 *
 * The distinction is the whole "never blanks" rule: `{"events":""}` is a real
 * answer about an empty matchday and is cached as one; `error code: 1015` is a
 * failure and must leave the previous cache in place.
 *
 * THE THIRD CASE is deliberately not decided here (2026-12-01, audit finding 3):
 * an events array whose rows ALL fail to parse answers an empty game list, and
 * this function cannot tell that from an empty matchday without knowing what the
 * caller still has to try - the round follow-up can rescue exactly such a body.
 * So the caller compares the parsed games with the raw count
 * ([theSportsDbEventsCount]) once everything has been merged, and an answer that
 * produced no game at all from a feed that sent events is a failure, never a
 * cached empty slate.
 */
private fun strictEvents(body: String, leaguePath: String): List<SportsGame>? {
    val hasEvents = runCatching { JSONObject(body).has("events") }.getOrNull() ?: return null
    if (!hasEvents) return null
    return theSportsDbGames(body, leaguePath)
}
